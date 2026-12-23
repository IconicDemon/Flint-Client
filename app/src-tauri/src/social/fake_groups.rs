//! Test only: the fake server's group chats and invites (Backend 20261220008600 as groups.rs expects it): the
//! `flint_group_*` and `flint_invite_*` RPCs, and the Store's `group_*` routes with what each member's hub hears.
use super::*;

pub struct FakeMember {
    pub uuid: String,
    pub role: String,
    /// Messages after this id are theirs to see.
    pub visible_from: i64,
    pub last_read: i64,
    pub muted: bool,
    pub joined: u64,
}

pub struct FakeGroup {
    pub name: String,
    pub icon: Option<String>,
    pub created: i64,
    pub members: Vec<FakeMember>,
}

pub struct FakeGroupMessage {
    pub id: i64,
    pub group: String,
    pub from: Option<String>,
    pub kind: String,
    pub body: String,
    pub sensitive: bool,
    pub at: i64,
    pub system: Value,
    pub client_id: Option<String>,
    pub attachment: Option<String>,
}

/// An invite used: who invited, why it doesn't count (if it doesn't), and the seconds played.
pub struct FakeInvite {
    pub inviter: String,
    pub rejected: Option<String>,
    pub played: u64,
}

const ALPHABET: &[u8] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

fn uuid_v4() -> String {
    random_hex(16)
}

impl World {
    pub fn member<'a>(&'a self, group: &str, uuid: &str) -> Option<&'a FakeMember> {
        self.groups.get(group)?.members.iter().find(|m| m.uuid == uuid)
    }

    fn group_name_ok(name: &str) -> Option<String> {
        let name = name.split_whitespace().collect::<Vec<_>>().join(" ");
        (1..=32).contains(&name.chars().count()).then_some(name)
    }

    fn group_message_json(&self, m: &FakeGroupMessage) -> Value {
        let attachment = m.attachment.as_ref().map(|id| self.attachment_json(id)).unwrap_or(Value::Null);
        let from_name = m.from.as_ref().and_then(|f| self.players.get(f)).map(|p| p.name.clone());
        json!({ "id": m.id, "group": dashed(&m.group), "from": m.from.as_ref().map(|f| dashed(f)), "from_name": from_name, "kind": m.kind, "body": m.body,
                "sensitive": m.sensitive, "at": rfc3339(m.at), "system": m.system, "attachment": attachment })
    }

    pub fn group_json(&self, id: &str, viewer: &str) -> Value {
        let Some(group) = self.groups.get(id) else { return Value::Null };
        let Some(me) = group.members.iter().find(|m| m.uuid == viewer) else { return Value::Null };
        let mut members: Vec<&FakeMember> = group.members.iter().collect();
        members.sort_by_key(|m| (m.role != "owner", m.role != "admin", m.joined, m.uuid.clone()));
        let members: Vec<Value> = members
            .iter()
            .map(|m| json!({ "uuid": dashed(&m.uuid), "name": self.players.get(&m.uuid).map(|p| p.name.clone()), "role": m.role, "read_up_to": m.last_read }))
            .collect();
        let mine: Vec<&FakeGroupMessage> = self.group_messages.iter().filter(|x| x.group == id && x.id > me.visible_from).collect();
        let unread = mine.iter().filter(|x| x.id > me.last_read && x.kind == "text" && x.from.as_deref() != Some(viewer)).count().min(100);
        let last = mine.last().map(|x| self.group_message_json(x)).unwrap_or(Value::Null);
        json!({ "id": dashed(id), "name": group.name, "icon": group.icon, "created_at": rfc3339(group.created), "role": me.role, "muted": me.muted,
                "members": members, "unread": unread, "last": last })
    }

    fn system_line(&mut self, group: &str, by: &str, event: &str, uuids: &[String], name: Option<&str>) -> Value {
        let names: Vec<String> = uuids.iter().filter_map(|u| self.players.get(u).map(|p| p.name.clone())).collect();
        let mut system = json!({ "event": event, "by": dashed(by), "by_name": self.players.get(by).map(|p| p.name.clone()),
                                 "uuids": uuids.iter().map(|u| dashed(u)).collect::<Vec<_>>(), "names": names });
        if let Some(name) = name {
            system["name"] = json!(name);
        }
        let id = self.id();
        let message = FakeGroupMessage { id, group: group.into(), from: None, kind: "system".into(), body: String::new(), sensitive: false, at: now(), system, client_id: None, attachment: None };
        let value = self.group_message_json(&message);
        self.group_messages.push(message);
        value
    }

    fn uuids(args: &Value, key: &str) -> Vec<String> {
        let mut out: Vec<String> = Vec::new();
        for uuid in args[key].as_array().into_iter().flatten().filter_map(|v| v.as_str().and_then(crate::store::canonical)) {
            if !out.contains(&uuid) {
                out.push(uuid);
            }
        }
        out
    }

    fn invite_code(&mut self, uuid: &str) -> String {
        if let Some(code) = self.invite_codes.get(uuid) {
            return code.clone();
        }
        let hex = random_hex(8);
        let code: String = hex.as_bytes().chunks(2).map(|b| ALPHABET[(u8::from_str_radix(std::str::from_utf8(b).unwrap(), 16).unwrap() as usize) % ALPHABET.len()] as char).collect();
        self.invite_codes.insert(uuid.into(), code.clone());
        code
    }

    /// Where `uuid` stands as an inviter, as the live `invite` event says it: {"count", "tiers": [{"at", "merit", "state"}]}.
    fn invite_summary(&self, uuid: &str) -> Value {
        let view = self.invite_view(uuid);
        let tiers: Vec<Value> = view["tiers"].as_array().into_iter().flatten().map(|t| json!({ "at": t["tier"], "merit": t["merit"], "state": t["state"] })).collect();
        json!({ "count": view["counted"], "tiers": tiers })
    }

    /// The Store's outbox, taken at once: tells the inviter of `invitee` what happened (`state`), and where they stand.
    fn invite_note(&mut self, invitee: &str, state: &str) {
        if !self.invites_on {
            return;
        }
        let Some(inviter) = self.invites.get(invitee).map(|i| i.inviter.clone()) else { return };
        let mut event = json!({ "type": "invite", "uuid": dashed(invitee), "name": self.players.get(invitee).map(|p| p.name.clone()), "state": state });
        if let (Some(e), Value::Object(summary)) = (event.as_object_mut(), self.invite_summary(&inviter)) {
            e.extend(summary);
        }
        self.push(&inviter, event);
    }

    /// The Store's `invite_claim` route: the claim, then the inviter hears of it.
    pub(super) fn invite_store_claim(&mut self, args: &Value) -> Value {
        let me = self.sessions.get(args["p_token"].as_str().unwrap_or_default()).map(|s| s.0.clone()).unwrap_or_default();
        let answer = self.rpc("flint_invite_claim", args);
        if answer["ok"] == true {
            self.invite_note(&me, if answer["counts"] == true { "joined" } else { "not_counted" });
        }
        answer
    }

    fn invite_view(&self, uuid: &str) -> Value {
        let counted = self.invites.values().filter(|i| i.inviter == uuid && i.rejected.is_none() && i.played >= 3600).count();
        let invited: Vec<Value> = self
            .invites
            .iter()
            .filter(|(_, i)| i.inviter == uuid)
            .map(|(who, i)| {
                let state = if i.rejected.is_some() { "not_counted" } else if i.played >= 3600 { "counted" } else { "playing" };
                json!({ "uuid": dashed(who), "name": self.players.get(who).map(|p| p.name.clone()), "at": rfc3339(now()), "state": state, "played_seconds": i.played.min(3600), "reason": i.rejected })
            })
            .collect();
        let tiers: Vec<Value> = [1u32, 3, 5]
            .iter()
            .map(|t| {
                let state = if self.invite_redeemed.contains(&(uuid.to_owned(), *t)) { "claimed" } else if counted >= *t as usize { "ready" } else { "locked" };
                let cosmetic = if *t == 3 { json!({ "id": "invite-cape", "name": "Invite Cape" }) } else { Value::Null };
                let merit = match t {
                    1 => 100,
                    3 => 350,
                    _ => 550,
                };
                json!({ "tier": t, "merit": merit, "cosmetic": cosmetic, "state": state })
            })
            .collect();
        let code = self.invite_codes.get(uuid).cloned().unwrap_or_default();
        let by = self.invites.get(uuid).map(|i| json!({ "uuid": dashed(&i.inviter), "name": self.players.get(&i.inviter).map(|p| p.name.clone()) }));
        ok(json!({ "enabled": self.invites_on, "code": code, "link": format!("https://flintclient.com/invite/{code}"), "needed_seconds": 3600, "claim_days": 7,
                   "counted": counted, "invited": invited, "tiers": tiers, "can_enter_code": !self.invites.contains_key(uuid), "invited_by": by }))
    }

    /// The group and invite RPCs (`me`: the session's player).
    pub(super) fn group_rpc(&mut self, name: &str, me: &str, args: &Value) -> Value {
        if self.groups_missing && name.starts_with("flint_group_") {
            return json!({ "code": "PGRST202" });
        }
        let group = args["p_group"].as_str().and_then(crate::store::canonical).unwrap_or_default();
        let role = self.member(&group, me).map(|m| m.role.clone());
        let manager = matches!(role.as_deref(), Some("owner" | "admin"));
        let off = self.groups_off && name != "flint_group_list" && name != "flint_group_leave" && name.starts_with("flint_group_");
        if off {
            return no("disabled");
        }
        match name {
            "flint_group_list" => {
                if self.groups_off {
                    return ok(json!({ "enabled": false, "groups": [] }));
                }
                let mut ids: Vec<String> = self.groups.iter().filter(|(_, g)| g.members.iter().any(|m| m.uuid == me)).map(|(id, _)| id.clone()).collect();
                let last = |id: &String| self.group_messages.iter().filter(|m| &m.group == id).map(|m| m.id).max().unwrap_or(0);
                ids.sort_by_key(|id| std::cmp::Reverse(last(id)));
                let groups: Vec<Value> = ids.iter().map(|id| self.group_json(id, me)).collect();
                ok(json!({ "enabled": true, "groups": groups }))
            }
            "flint_group_create" => {
                let Some(name) = args["p_name"].as_str().and_then(Self::group_name_ok) else { return no("invalid") };
                let others: Vec<String> = Self::uuids(args, "p_members").into_iter().filter(|u| u != me).collect();
                if let Some(stranger) = others.iter().find(|u| !self.are_friends(me, u)) {
                    return json!({ "ok": false, "error": "not_friends", "uuid": dashed(stranger) });
                }
                if others.len() < 2 {
                    return no("too_few");
                }
                if others.len() + 1 > 20 {
                    return no("too_many");
                }
                let id = uuid_v4();
                let from = self.next_id;
                let mut members = vec![FakeMember { uuid: me.into(), role: "owner".into(), visible_from: from, last_read: 0, muted: false, joined: 0 }];
                for (i, uuid) in others.iter().enumerate() {
                    members.push(FakeMember { uuid: uuid.clone(), role: "member".into(), visible_from: from, last_read: 0, muted: false, joined: i as u64 + 1 });
                }
                let icon = args["p_icon"].as_str().map(str::to_owned);
                self.groups.insert(id.clone(), FakeGroup { name, icon, created: now(), members });
                let message = self.system_line(&id, me, "created", &others, None);
                ok(json!({ "group": self.group_json(&id, me), "message": message }))
            }
            "flint_group_update" => {
                if !manager {
                    return no(if role.is_some() { "forbidden" } else { "not_found" });
                }
                let mut message = Value::Null;
                if let Some(name) = args["p_name"].as_str() {
                    let Some(name) = Self::group_name_ok(name) else { return no("invalid") };
                    self.groups.get_mut(&group).unwrap().name = name.clone();
                    message = self.system_line(&group, me, "renamed", &[], Some(&name));
                }
                if let Some(icon) = args["p_icon"].as_str() {
                    self.groups.get_mut(&group).unwrap().icon = Some(icon.into());
                }
                let mut answer = json!({ "group": self.group_json(&group, me) });
                if !message.is_null() {
                    answer["message"] = message;
                }
                ok(answer)
            }
            "flint_group_add" => {
                if !manager {
                    return no(if role.is_some() { "forbidden" } else { "not_found" });
                }
                let new: Vec<String> = Self::uuids(args, "p_members").into_iter().filter(|u| self.member(&group, u).is_none()).collect();
                if let Some(stranger) = new.iter().find(|u| !self.are_friends(me, u)) {
                    return json!({ "ok": false, "error": "not_friends", "uuid": dashed(stranger) });
                }
                if self.groups[&group].members.len() + new.len() > 20 {
                    return no("too_many");
                }
                if new.is_empty() {
                    return ok(json!({ "group": self.group_json(&group, me), "added": [] }));
                }
                let from = self.next_id;
                let joined = self.groups[&group].members.len() as u64;
                for (i, uuid) in new.iter().enumerate() {
                    self.groups.get_mut(&group).unwrap().members.push(FakeMember { uuid: uuid.clone(), role: "member".into(), visible_from: from, last_read: 0, muted: false, joined: joined + i as u64 });
                }
                let message = self.system_line(&group, me, "added", &new, None);
                ok(json!({ "group": self.group_json(&group, me), "added": new.iter().map(|u| dashed(u)).collect::<Vec<_>>(), "message": message }))
            }
            "flint_group_remove" => {
                let member = args["p_member"].as_str().and_then(crate::store::canonical).unwrap_or_default();
                let target = self.member(&group, &member).map(|m| m.role.clone());
                match (role.as_deref(), target.as_deref()) {
                    (None, _) | (_, None) => return no("not_found"),
                    (Some("owner"), Some(_)) if member != me => {}
                    (Some("admin"), Some("member")) => {}
                    _ => return no("forbidden"),
                }
                self.groups.get_mut(&group).unwrap().members.retain(|m| m.uuid != member);
                let message = self.system_line(&group, me, "removed", &[member], None);
                ok(json!({ "group": self.group_json(&group, me), "message": message }))
            }
            "flint_group_role" => {
                let member = args["p_member"].as_str().and_then(crate::store::canonical).unwrap_or_default();
                let wanted = args["p_role"].as_str().unwrap_or_default().to_owned();
                if role.as_deref() != Some("owner") {
                    return no(if role.is_some() { "forbidden" } else { "not_found" });
                }
                if self.member(&group, &member).is_none() || member == me || !["admin", "member", "owner"].contains(&wanted.as_str()) {
                    return no("invalid");
                }
                let entry = self.groups.get_mut(&group).unwrap();
                if wanted == "owner" {
                    for m in entry.members.iter_mut().filter(|m| m.uuid == me) {
                        m.role = "admin".into();
                    }
                }
                for m in entry.members.iter_mut().filter(|m| m.uuid == member) {
                    m.role = wanted.clone();
                }
                ok(json!({ "group": self.group_json(&group, me) }))
            }
            "flint_group_leave" => {
                if role.is_none() {
                    return no("not_found");
                }
                let entry = self.groups.get_mut(&group).unwrap();
                entry.members.retain(|m| m.uuid != me);
                if entry.members.is_empty() {
                    self.groups.remove(&group);
                    self.group_messages.retain(|m| m.group != group);
                    return ok(json!({ "deleted": true }));
                }
                if role.as_deref() == Some("owner") {
                    let next = entry.members.iter().filter(|m| m.role == "admin").min_by_key(|m| m.joined).or_else(|| entry.members.iter().min_by_key(|m| m.joined)).map(|m| m.uuid.clone());
                    for m in entry.members.iter_mut().filter(|m| Some(&m.uuid) == next.as_ref()) {
                        m.role = "owner".into();
                    }
                }
                let message = self.system_line(&group, me, "left", &[], None);
                ok(json!({ "deleted": false, "message": message }))
            }
            "flint_group_mute" => {
                if role.is_none() {
                    return no("not_found");
                }
                let muted = args["p_muted"].as_bool().unwrap_or(false);
                for m in self.groups.get_mut(&group).unwrap().members.iter_mut().filter(|m| m.uuid == me) {
                    m.muted = muted;
                }
                ok(json!({ "group": self.group_json(&group, me) }))
            }
            "flint_group_history" => {
                let Some(from) = self.member(&group, me).map(|m| m.visible_from) else { return no("not_found") };
                let before = args["p_before"].as_i64().unwrap_or(i64::MAX);
                let limit = args["p_limit"].as_u64().unwrap_or(50) as usize;
                let mine: Vec<&FakeGroupMessage> = self.group_messages.iter().filter(|m| m.group == group && m.id > from && m.id < before).collect();
                let page: Vec<Value> = mine[mine.len().saturating_sub(limit)..].iter().map(|m| self.group_message_json(m)).collect();
                ok(json!({ "messages": page }))
            }
            "flint_group_send" => {
                if role.is_none() {
                    return no("not_found");
                }
                let client_id = args["p_client_id"].as_str().map(str::to_owned);
                if let Some(stored) = client_id.as_ref().and_then(|cid| self.group_messages.iter().find(|m| m.from.as_deref() == Some(me) && m.client_id.as_ref() == Some(cid))) {
                    let mut value = self.group_message_json(stored);
                    value["client_id"] = json!(stored.client_id);
                    return ok(json!({ "message": value }));
                }
                let body = args["p_body"].as_str().unwrap_or_default().chars().filter(|c| !c.is_control() || *c == '\n').collect::<String>().trim().to_owned();
                let attachment = args["p_attachment"].as_str().map(str::to_owned);
                if let Some(id) = &attachment {
                    match self.attachments.get_mut(id) {
                        Some(a) if a.owner == me && a.to == group && !a.used && !a.deleted => a.used = true,
                        _ => return no("attachment_not_found"),
                    }
                }
                if body.is_empty() && attachment.is_none() {
                    return no("empty");
                }
                if body.chars().count() > 1000 {
                    return no("too_long");
                }
                let sensitive = args["p_sensitive"].as_bool() == Some(true) || (body.contains('@') && body.contains('.'));
                let id = self.id();
                let message = FakeGroupMessage { id, group: group.clone(), from: Some(me.into()), kind: "text".into(), body, sensitive, at: now(), system: Value::Null, client_id, attachment };
                let mut value = self.group_message_json(&message);
                value["client_id"] = json!(message.client_id);
                self.group_messages.push(message);
                for m in self.groups.get_mut(&group).unwrap().members.iter_mut().filter(|m| m.uuid == me) {
                    m.last_read = id;
                }
                ok(json!({ "message": value }))
            }
            "flint_group_read" => {
                if role.is_none() {
                    return no("not_found");
                }
                let newest = self.group_messages.iter().filter(|m| m.group == group).map(|m| m.id).max().unwrap_or(0);
                let up_to = args["p_up_to"].as_i64().unwrap_or(0).min(newest);
                let mut up = 0;
                for m in self.groups.get_mut(&group).unwrap().members.iter_mut().filter(|m| m.uuid == me) {
                    m.last_read = m.last_read.max(up_to);
                    up = m.last_read;
                }
                ok(json!({ "up_to": up }))
            }
            "flint_group_message_delete" => {
                let id = args["p_message"].as_i64().unwrap_or(-1);
                let Some(message) = self.group_messages.iter().find(|m| m.id == id) else { return no("not_found") };
                let group = message.group.clone();
                let role = self.member(&group, me).map(|m| m.role.clone());
                let allowed = message.kind == "text" && (message.from.as_deref() == Some(me) || matches!(role.as_deref(), Some("owner" | "admin")));
                if role.is_none() || !allowed {
                    return no("not_found");
                }
                self.group_messages.retain(|m| m.id != id);
                ok(json!({}))
            }
            "flint_invite_mine" => {
                self.invite_code(me);
                if let Some(device) = args["p_device"].as_str() {
                    self.devices.push((me.into(), device.to_ascii_lowercase()));
                }
                self.invite_view(me)
            }
            "flint_invite_claim" => {
                if !self.invites_on {
                    return no("disabled");
                }
                if let Some(device) = args["p_device"].as_str() {
                    self.devices.push((me.into(), device.to_ascii_lowercase()));
                }
                let code = args["p_code"].as_str().unwrap_or_default().to_ascii_uppercase();
                let Some(inviter) = self.invite_codes.iter().find(|(_, c)| **c == code).map(|(u, _)| u.clone()) else { return no("invalid_code") };
                if inviter == me {
                    return no("own_code");
                }
                if self.invites.contains_key(me) {
                    return no("already_invited");
                }
                let shared = self.devices.iter().filter(|(u, _)| u == me).any(|(_, d)| self.devices.iter().any(|(u2, d2)| *u2 == inviter && d2 == d));
                let rejected = shared.then(|| "same_device".to_owned());
                self.invites.insert(me.into(), FakeInvite { inviter: inviter.clone(), rejected: rejected.clone(), played: 0 });
                let mut answer = json!({ "counts": rejected.is_none(), "inviter": { "uuid": dashed(&inviter), "name": self.players.get(&inviter).map(|p| p.name.clone()) } });
                if let Some(reason) = rejected {
                    answer["reason"] = json!(reason);
                }
                ok(answer)
            }
            "flint_invite_redeem" => {
                if !self.invites_on {
                    return no("disabled");
                }
                let tier = args["p_tier"].as_u64().unwrap_or(0) as u32;
                if ![1, 3, 5].contains(&tier) {
                    return no("invalid");
                }
                if self.invite_redeemed.contains(&(me.to_owned(), tier)) {
                    return no("already_claimed");
                }
                let counted = self.invites.values().filter(|i| i.inviter == me && i.rejected.is_none() && i.played >= 3600).count();
                if counted < tier as usize {
                    return no("locked");
                }
                self.invite_redeemed.insert((me.to_owned(), tier));
                let merit = match tier {
                    1 => 100,
                    3 => 350,
                    _ => 550,
                };
                let cosmetic = if tier == 3 { json!({ "id": "invite-cape", "name": "Invite Cape" }) } else { Value::Null };
                ok(json!({ "tier": tier, "merit": merit, "cosmetic": cosmetic }))
            }
            _ => json!({ "code": "PGRST202" }),
        }
    }

    fn members_of(&self, group: &str) -> Vec<String> {
        self.groups.get(group).map(|g| g.members.iter().map(|m| m.uuid.clone()).collect()).unwrap_or_default()
    }

    /// Every member hears the group as they see it, then `message`.
    fn push_group_state(&mut self, group: &str, message: &Value) {
        for member in self.members_of(group) {
            let state = self.group_json(group, &member);
            self.push(&member, json!({ "type": "group", "group": state }));
            if !message.is_null() {
                self.push(&member, json!({ "type": "group_message", "message": message }));
            }
        }
    }

    /// The Store's `group_*` route: the RPC, then what each member's hub hears.
    pub(super) fn group_store_write(&mut self, action: &str, args: &Value) -> Value {
        if self.store_groups_missing {
            return json!({ "code": "PGRST202" });
        }
        let me = self.sessions.get(args["p_token"].as_str().unwrap_or_default()).map(|s| s.0.clone()).unwrap_or_default();
        let group = args["p_group"].as_str().and_then(crate::store::canonical).unwrap_or_default();
        let deleted_group = (action == "group_message_delete").then(|| self.group_messages.iter().find(|m| Some(m.id) == args["p_message"].as_i64()).map(|m| m.group.clone())).flatten();
        let before = self.members_of(&group);
        let answer = self.rpc(&format!("flint_{action}"), args);
        if answer["ok"] != true {
            return answer;
        }
        match action {
            "group_create" => {
                let id = answer["group"]["id"].as_str().and_then(crate::store::canonical).unwrap_or_default();
                self.push_group_state(&id, &answer["message"]);
            }
            "group_update" | "group_add" | "group_role" => self.push_group_state(&group, &answer["message"]),
            "group_remove" => {
                self.push_group_state(&group, &answer["message"]);
                for gone in before.iter().filter(|u| self.member(&group, u).is_none()).cloned().collect::<Vec<_>>() {
                    self.push(&gone, json!({ "type": "group_gone", "id": dashed(&group) }));
                }
            }
            "group_leave" => {
                if answer["deleted"] != true {
                    self.push_group_state(&group, &answer["message"]);
                }
                self.push(&me, json!({ "type": "group_gone", "id": dashed(&group) }));
            }
            "group_mute" => self.push(&me, json!({ "type": "group", "group": answer["group"] })),
            "group_send" => {
                let message = answer["message"].clone();
                for member in self.members_of(&group) {
                    let mut event = message.clone();
                    if member != me {
                        event.as_object_mut().unwrap().remove("client_id");
                    }
                    self.push(&member, json!({ "type": "group_message", "message": event }));
                }
            }
            "group_read" => {
                for member in self.members_of(&group) {
                    self.push(&member, json!({ "type": "group_read", "group": dashed(&group), "by": dashed(&me), "up_to": answer["up_to"] }));
                }
            }
            "group_message_delete" => {
                if let Some(group) = deleted_group {
                    for member in self.members_of(&group) {
                        self.push(&member, json!({ "type": "group_message_deleted", "group": dashed(&group), "id": args["p_message"] }));
                    }
                }
            }
            _ => {}
        }
        answer
    }

    /// Adds play time to an invited player (the game's heartbeat, server side).
    /// `invitee` plays `seconds` more: their inviter hears `progress`, or `counted` once it's an hour (as the backend's
    /// outbox and the Store's drain do).
    pub fn invite_played(&mut self, invitee: &str, seconds: u64) {
        let Some(invite) = self.invites.get_mut(invitee) else { return };
        let before = invite.played;
        invite.played += seconds;
        if invite.rejected.is_some() || before >= 3600 {
            return;
        }
        let state = if invite.played >= 3600 { "counted" } else { "progress" };
        self.invite_note(invitee, state);
    }
}
