//! Friends group chats and invite rewards (1.0.9), on Backend 20261220008600 and the Store's `group_*` routes.
//!
//! - **Groups** (2 to 20 friends, a name and an icon: an emoji or `color:#rrggbb`) are kept beside the friends sync:
//!   `flint_group_list` after a sync step (every 30 s, every 5 minutes while the push socket is live, and at once after a
//!   push that couldn't be placed), and the open group's latest page with each step while the socket is down. Pushes
//!   (`group`, `group_gone`, `group_message`, `group_read`, `group_message_deleted`) are applied at once.
//! - **Off until the server says on**: a server without the functions (PGRST202) or with `social_groups_enabled` off answers
//!   `enabled: false`, and nothing of groups shows in the app or a game; it's asked again every 10 minutes.
//! - Writes go through the Store's `group_*` routes (every member hears at once), else the RPCs directly. A Store without the
//!   group routes doesn't turn the friends routes off (live.rs).
//! - Messages are the DMs' (text up to 1000, the same blur, a file up to 5 MB through attachments.rs with `X-Flint-Group`),
//!   plus system lines (`system`: who created, added, removed, renamed, left, made admin). A member sees messages from when
//!   they joined.
//! - **Invites**: `flint_invite_mine` answers the player's code and link, who used it and the rewards at 1, 3 and 5 friends
//!   who played an hour. Each call carries this install's mark (a hash of a random id kept in `friends/device`), so two
//!   accounts on one computer never count for each other; the server adds the network.
use super::*;
use crate::social::live::dashed;
use sha2::{Digest, Sha256};

pub const GROUP_MAX_MEMBERS: usize = 20;
/// Friends picked to make a group (the player is the third).
pub const GROUP_MIN_PICKED: usize = 2;
pub const GROUP_NAME_MAX: usize = 32;
/// The most recent messages kept per group.
pub const GROUP_CAP: usize = 200;
pub const ROLES: [&str; 3] = ["owner", "admin", "member"];
pub const INVITE_TIERS: [u32; 3] = [1, 3, 5];
const LIST_EVERY: Duration = Duration::from_secs(30);
const LIST_EVERY_LIVE: Duration = Duration::from_secs(300);
/// The invite summary is looked at again after this without the socket (pushes keep it current while it is up).
const INVITES_EVERY: Duration = Duration::from_secs(60);
const INVITES_EVERY_LIVE: Duration = Duration::from_secs(900);
/// The server has groups off (or lacks them): asked again after this.
pub const OFF_RECHECK: Duration = Duration::from_secs(600);

// ---------- what the server sends ----------

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GroupMember {
    pub uuid: String,
    pub name: String,
    /// owner, admin or member.
    pub role: String,
    /// The newest message they read (0: none).
    pub read_up_to: i64,
}

/// What a system line says happened: `created`, `added`, `removed`, `left`, `renamed`, `icon`, `admin`, `member`, `owner`
/// (a newer server may say more; the interface shows those plainly).
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GroupSystem {
    pub event: String,
    pub by: Option<String>,
    pub by_name: Option<String>,
    pub uuids: Vec<String>,
    pub names: Vec<String>,
    /// A rename's new name.
    pub name: Option<String>,
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GroupMessage {
    pub id: i64,
    pub group: String,
    /// None for a system line (and a sender whose player is gone).
    pub from: Option<String>,
    pub from_name: Option<String>,
    /// text or system.
    pub kind: String,
    pub body: String,
    pub sensitive: bool,
    pub at: Option<i64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub system: Option<GroupSystem>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub client_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub attachment: Option<Attachment>,
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Group {
    pub id: String,
    pub name: String,
    /// An emoji, `color:#rrggbb`, or empty (the interface picks a colour from the id).
    pub icon: String,
    /// The player's role in it.
    pub role: String,
    pub muted: bool,
    /// Owner first, then admins, then by when they joined.
    pub members: Vec<GroupMember>,
    pub unread: u32,
    pub last: Option<GroupMessage>,
    pub created_at: Option<i64>,
}

#[derive(Serialize, Clone, Debug, PartialEq, Default)]
#[serde(rename_all = "camelCase")]
pub struct GroupChat {
    /// Oldest first, the most recent `GROUP_CAP`.
    pub messages: Vec<GroupMessage>,
    /// The latest page was fetched.
    pub loaded: bool,
}

/// Groups as the snapshot carries them.
#[derive(Serialize, Clone, Debug, PartialEq, Default)]
#[serde(rename_all = "camelCase")]
pub struct GroupsView {
    /// The server has groups on (the interface shows nothing of them otherwise).
    pub enabled: bool,
    /// Most recently active first.
    pub list: Vec<Group>,
    /// By group id.
    pub chats: BTreeMap<String, GroupChat>,
}

/// [`GroupsView`] for the window: only the open group's chat.
#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct GroupsWindow<'a> {
    enabled: bool,
    list: &'a [Group],
    chats: BTreeMap<&'a str, &'a GroupChat>,
}

impl GroupsView {
    pub fn window(&self, focus: Option<&str>) -> GroupsWindow<'_> {
        GroupsWindow {
            enabled: self.enabled,
            list: &self.list,
            chats: focus.and_then(|f| self.chats.get_key_value(f)).map(|(k, v)| (k.as_str(), v)).into_iter().collect(),
        }
    }
}

fn int_of(value: &Value) -> Option<i64> {
    value.as_i64().or_else(|| value.as_str().and_then(|s| s.parse().ok()))
}

fn word_of(value: &Value, max: usize) -> Option<String> {
    let word: String = value.as_str()?.chars().filter(|c| c.is_ascii_alphanumeric() || *c == '_').take(max).collect();
    (!word.is_empty()).then_some(word)
}

/// A group name as the server takes it: trimmed, one line, 1 to 32 characters.
pub fn clean_group_name(name: &str) -> Option<String> {
    let name: String = name.chars().map(|c| if c.is_control() { ' ' } else { c }).collect();
    let name = name.split_whitespace().collect::<Vec<_>>().join(" ");
    (1..=GROUP_NAME_MAX).contains(&name.chars().count()).then_some(name)
}

/// An icon as the server takes it: `color:#rrggbb`, or 1 to 8 characters none of them ASCII (an emoji).
pub fn clean_icon(icon: &str) -> Option<String> {
    let icon = icon.trim();
    let lower = icon.to_ascii_lowercase();
    if let Some(hex) = lower.strip_prefix("color:#") {
        return (hex.len() == 6 && hex.bytes().all(|b| b.is_ascii_hexdigit())).then_some(lower);
    }
    let count = icon.chars().count();
    ((1..=8).contains(&count) && icon.chars().all(|c| c as u32 > 127)).then(|| icon.to_owned())
}

fn parse_member(value: &Value) -> Option<GroupMember> {
    Some(GroupMember {
        uuid: uuid_of(&value["uuid"])?,
        name: name_of(&value["name"]).unwrap_or_else(|| "?".into()),
        role: status_of(&value["role"], &ROLES, "member"),
        read_up_to: int_of(&value["read_up_to"]).unwrap_or(0).max(0),
    })
}

fn parse_system(value: &Value) -> Option<GroupSystem> {
    Some(GroupSystem {
        event: word_of(&value["event"], 24)?,
        by: uuid_of(&value["by"]),
        by_name: name_of(&value["by_name"]),
        uuids: list(&value["uuids"], uuid_of, GROUP_MAX_MEMBERS),
        names: list(&value["names"], name_of, GROUP_MAX_MEMBERS),
        name: value["name"].as_str().and_then(clean_group_name),
    })
}

pub fn parse_group_message(value: &Value) -> Option<GroupMessage> {
    let kind = status_of(&value["kind"], &["text", "system"], "text");
    let attachment = attachments::parse_attachment(&value["attachment"]);
    let system = if kind == "system" { Some(parse_system(&value["system"])?) } else { None };
    let body = match value["body"].as_str() {
        Some(body) => body,
        None if attachment.is_some() || system.is_some() => "",
        None => return None,
    };
    Some(GroupMessage {
        id: int_of(&value["id"])?,
        group: uuid_of(&value["group"])?,
        from: uuid_of(&value["from"]),
        from_name: name_of(&value["from_name"]),
        kind,
        body: clip(body, MAX_BODY),
        sensitive: value["sensitive"].as_bool().unwrap_or(false),
        at: millis(&value["at"]),
        system,
        client_id: value["client_id"].as_str().filter(|id| id.len() == 36 && id.bytes().all(|b| b.is_ascii_hexdigit() || b == b'-')).map(str::to_ascii_lowercase),
        attachment,
    })
}

pub fn parse_group(value: &Value) -> Option<Group> {
    Some(Group {
        id: uuid_of(&value["id"])?,
        name: value["name"].as_str().and_then(clean_group_name)?,
        icon: value["icon"].as_str().and_then(clean_icon).unwrap_or_default(),
        role: status_of(&value["role"], &ROLES, "member"),
        muted: value["muted"].as_bool().unwrap_or(false),
        members: list(&value["members"], parse_member, GROUP_MAX_MEMBERS + 5),
        unread: value["unread"].as_u64().unwrap_or(0).min(999) as u32,
        last: parse_group_message(&value["last"]),
        created_at: millis(&value["created_at"]),
    })
}

// ---------- the state ----------

#[derive(Default)]
pub(crate) struct Groups {
    pub(crate) enabled: bool,
    pub(crate) list: Vec<Group>,
    pub(crate) chats: HashMap<String, GroupChat>,
    /// Listed at least once for this account: what a list finds after that is news.
    listed: bool,
    listed_at: Option<Instant>,
    /// The server had groups off: not asked again until then.
    off_until: Option<Instant>,
    /// A push couldn't be placed: listed again at the next step.
    stale: bool,
    /// Where the player stands with invites (none: off, or not looked at yet), and when it was last looked at.
    pub(crate) invites: Option<InviteSummary>,
    invites_at: Option<Instant>,
}

fn last_id(group: &Group) -> i64 {
    group.last.as_ref().map_or(0, |m| m.id)
}

impl Groups {
    fn find(&self, id: &str) -> Option<usize> {
        self.list.iter().position(|g| g.id == id)
    }

    /// Most recently active first (message ids grow across groups), then by name.
    fn sort(&mut self) {
        self.list.sort_by(|a, b| last_id(b).cmp(&last_id(a)).then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase())));
    }

    /// Adds or replaces a group. An answer older than a push already placed keeps the push's last message and unread.
    fn put(&mut self, mut group: Group) {
        match self.find(&group.id) {
            Some(at) => {
                let old = &self.list[at];
                if last_id(old) > last_id(&group) {
                    group.last = old.last.clone();
                    group.unread = group.unread.max(old.unread);
                }
                self.list[at] = group;
            }
            None => self.list.push(group),
        }
        self.sort();
    }

    fn remove(&mut self, id: &str) -> bool {
        let before = self.list.len();
        self.list.retain(|g| g.id != id);
        self.chats.remove(id);
        before != self.list.len()
    }

    fn turn_off(&mut self) {
        self.enabled = false;
        self.list.clear();
        self.chats.clear();
        self.stale = false;
        self.off_until = Some(Instant::now() + OFF_RECHECK);
        self.listed_at = Some(Instant::now());
    }

    pub(crate) fn view(&self) -> GroupsView {
        GroupsView {
            enabled: self.enabled,
            list: self.list.clone(),
            chats: self.chats.iter().map(|(k, v)| (k.clone(), v.clone())).collect(),
        }
    }

    /// The unread count from what is kept: the others' text messages after `up_to`.
    fn unread_after(&self, group: &str, up_to: i64, me: &str) -> u32 {
        self.chats.get(group).map_or(0, |c| c.messages.iter().filter(|m| m.id > up_to && m.kind == "text" && m.from.as_deref() != Some(me)).count() as u32)
    }
}

impl Inner {
    fn remember_group_files(&mut self, messages: &[GroupMessage]) {
        for attachment in messages.iter().filter_map(|m| m.attachment.as_ref()) {
            if self.files.len() >= 4000 && !self.files.contains_key(&attachment.id) {
                self.files.clear();
            }
            self.files.insert(attachment.id.clone(), attachment.clone());
        }
    }

    /// Places messages in their group's chat (without repeats, oldest first, the most recent `GROUP_CAP`), and moves the
    /// group's last message on. With `announce`: the others' new text messages in a group not muted, as events (and unread).
    fn place_group_messages(&mut self, messages: &[GroupMessage], announce: bool) -> Vec<SocialEvent> {
        let Some(me) = self.me_uuid().map(str::to_owned) else { return Vec::new() };
        self.remember_group_files(messages);
        let mut events = Vec::new();
        for message in messages {
            let Some(at) = self.groups.find(&message.group) else { continue };
            let newest = last_id(&self.groups.list[at]).max(self.groups.chats.get(&message.group).and_then(|c| c.messages.last()).map_or(0, |m| m.id));
            let chat = self.groups.chats.entry(message.group.clone()).or_default();
            let fresh = match chat.messages.binary_search_by_key(&message.id, |m| m.id) {
                Ok(i) => {
                    chat.messages[i] = message.clone();
                    false
                }
                Err(i) => {
                    chat.messages.insert(i, message.clone());
                    true
                }
            };
            let extra = chat.messages.len().saturating_sub(GROUP_CAP);
            chat.messages.drain(..extra);
            let group = &mut self.groups.list[at];
            if message.id >= last_id(group) {
                group.last = Some(message.clone());
            }
            let mine = message.from.as_deref() == Some(me.as_str());
            if mine && message.id > newest {
                // The server marks the sender's own message read.
                group.unread = 0;
                if let Some(member) = group.members.iter_mut().find(|m| m.uuid == me) {
                    member.read_up_to = member.read_up_to.max(message.id);
                }
            }
            if announce && fresh && !mine && message.kind == "text" && message.id > newest {
                group.unread = group.unread.saturating_add(1);
                if !group.muted {
                    let name = message.from_name.clone().or_else(|| group.members.iter().find(|m| Some(&m.uuid) == message.from.as_ref()).map(|m| m.name.clone())).unwrap_or_default();
                    events.push(SocialEvent::GroupMessage { group: group.id.clone(), title: group.name.clone(), name, message: Box::new(message.clone()) });
                }
            }
        }
        self.groups.sort();
        events
    }

    /// A group push (live.rs): placed, or the list is asked for again.
    /// A pushed invite change: the summary moves, the page hears it, and a game's meter (`invitesRev`) unless it is only
    /// playtime with nothing else changed.
    pub(crate) fn apply_invite(&mut self, news: InviteNews, out: &mut live::Applied) {
        let moved = news.summary.as_ref().is_some_and(|s| self.groups.invites.as_ref() != Some(s));
        if let Some(summary) = &news.summary {
            self.groups.invites = Some(summary.clone());
        }
        if moved || news.state != "progress" {
            out.invites = true;
            out.changed = true;
        }
        let (count, tiers) = news.summary.map(|s| (Some(s.count), s.tiers)).unwrap_or_default();
        out.events.push(SocialEvent::Invite { uuid: news.uuid, name: news.name, state: news.state, count, tiers });
    }

    pub(crate) fn apply_group(&mut self, event: live::LiveEvent, me: &str, out: &mut live::Applied) {
        use live::LiveEvent as E;
        if !self.groups.listed {
            // Groups are on at the server after all: list them.
            self.groups.stale = true;
            self.groups.off_until = None;
            out.resync = true;
            return;
        }
        match event {
            E::Group(group) => {
                self.groups.enabled = true;
                self.groups.put(group);
                out.changed = true;
            }
            E::GroupGone { id } => out.changed = self.groups.remove(&id),
            E::GroupMessage(message) => {
                if self.groups.find(&message.group).is_none() {
                    self.groups.stale = true;
                    out.resync = true;
                    return;
                }
                let mut events = self.place_group_messages(std::slice::from_ref(&message), true);
                out.events.append(&mut events);
                out.changed = true;
            }
            E::GroupRead { group, by, up_to } => {
                let unread = self.groups.unread_after(&group, up_to, me);
                let Some(at) = self.groups.find(&group) else { return };
                let entry = &mut self.groups.list[at];
                if let Some(member) = entry.members.iter_mut().find(|m| m.uuid == by) {
                    member.read_up_to = member.read_up_to.max(up_to);
                }
                if by == me {
                    entry.unread = if last_id(entry) <= up_to { 0 } else { unread.min(entry.unread) };
                }
                out.changed = true;
            }
            E::GroupMessageDeleted { group, id } => {
                let Some(at) = self.groups.find(&group) else { return };
                if let Some(chat) = self.groups.chats.get_mut(&group) {
                    chat.messages.retain(|m| m.id != id);
                }
                let previous = self.groups.chats.get(&group).and_then(|c| c.messages.last().cloned());
                let entry = &mut self.groups.list[at];
                if last_id(entry) == id {
                    entry.last = previous;
                    if entry.last.is_none() {
                        self.groups.stale = true;
                        out.resync = true;
                    }
                }
                out.changed = true;
            }
            _ => {}
        }
    }
}

/// A group's id as the server takes it.
fn group_of(id: &str) -> Result<String, Fail> {
    canonical(id).ok_or(Fail::Refused("not_found".into()))
}

/// Friends picked for a group: their UUIDs, without repeats or the player.
fn picked(members: &[String], me: Option<&str>) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    for uuid in members.iter().filter_map(|m| canonical(m)) {
        if Some(uuid.as_str()) != me && !out.contains(&uuid) {
            out.push(uuid);
        }
    }
    out
}

// ---------- invites ----------

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Invited {
    pub uuid: String,
    pub name: String,
    pub at: Option<i64>,
    /// playing (not an hour yet), counted, or not_counted (`reason`: same_device, same_network).
    pub state: String,
    pub played_seconds: u64,
    pub reason: Option<String>,
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct InviteCosmetic {
    pub id: String,
    pub name: String,
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct InviteTier {
    /// 1, 3 or 5 friends.
    pub tier: u32,
    pub merit: u64,
    pub cosmetic: Option<InviteCosmetic>,
    /// locked, ready or claimed.
    pub state: String,
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct InviteView {
    /// The server has invite rewards on (the card shows nothing otherwise).
    pub enabled: bool,
    pub code: String,
    pub link: String,
    pub needed_seconds: u64,
    pub claim_days: u64,
    /// Friends who count (played an hour).
    pub counted: u32,
    pub invited: Vec<Invited>,
    pub tiers: Vec<InviteTier>,
    /// The player may still enter someone's code (new, and hasn't).
    pub can_enter_code: bool,
    pub invited_by: Option<String>,
}

fn is_code(code: &str) -> bool {
    code.len() == 8 && code.bytes().all(|b| matches!(b, b'A'..=b'H' | b'J'..=b'N' | b'P'..=b'Z' | b'2'..=b'9'))
}

/// A code as typed or pasted (a whole link too): the 8 characters, upper case. None when it can't be one.
pub fn clean_code(text: &str) -> Option<String> {
    let last = text.trim().trim_end_matches('/').rsplit('/').next().unwrap_or_default();
    let code: String = last.chars().filter(|c| c.is_ascii_alphanumeric()).collect::<String>().to_ascii_uppercase();
    is_code(&code).then_some(code)
}

pub fn parse_invites(value: &Value) -> Option<InviteView> {
    let code = value["code"].as_str().filter(|c| is_code(c))?.to_owned();
    // Only Flint's own address: anything else shows the code alone.
    let link = value["link"].as_str().filter(|l| l.starts_with("https://") && l.ends_with(&code) && l.len() < 200 && !l.contains(char::is_whitespace)).unwrap_or_default().to_owned();
    let invited = list(
        &value["invited"],
        |v| {
            Some(Invited {
                uuid: uuid_of(&v["uuid"])?,
                name: name_of(&v["name"])?,
                at: millis(&v["at"]),
                state: status_of(&v["state"], &["playing", "counted", "not_counted"], "playing"),
                played_seconds: v["played_seconds"].as_u64().unwrap_or(0),
                reason: word_of(&v["reason"], 24),
            })
        },
        50,
    );
    let tiers = list(
        &value["tiers"],
        |v| {
            let tier = v["tier"].as_u64().filter(|t| INVITE_TIERS.contains(&(*t as u32)))? as u32;
            let cosmetic = match (v["cosmetic"]["id"].as_str(), v["cosmetic"]["name"].as_str()) {
                (Some(id), Some(name)) if !id.is_empty() => Some(InviteCosmetic { id: clip(id, 64), name: clip(name, 64) }),
                _ => None,
            };
            Some(InviteTier { tier, merit: v["merit"].as_u64().unwrap_or(0), cosmetic, state: status_of(&v["state"], &["locked", "ready", "claimed"], "locked") })
        },
        3,
    );
    Some(InviteView {
        enabled: value["enabled"].as_bool().unwrap_or(false),
        code,
        link,
        needed_seconds: value["needed_seconds"].as_u64().unwrap_or(3600),
        claim_days: value["claim_days"].as_u64().unwrap_or(7),
        counted: value["counted"].as_u64().unwrap_or(0).min(999) as u32,
        invited,
        tiers,
        can_enter_code: value["can_enter_code"].as_bool().unwrap_or(false),
        invited_by: name_of(&value["invited_by"]["name"]),
    })
}

/// One step of the invite meter: at 1, 3 or 5 friends, its Merit, and locked, ready or claimed.
#[derive(Serialize, Clone, Debug, PartialEq)]
pub struct InviteStep {
    pub at: u32,
    pub merit: u64,
    pub state: String,
}

/// Where the inviter stands: the friends who count, and the three steps. What the live `invite` event carries and the
/// game's `friends` answer has as `invites`: {"count", "tiers": [{"at", "merit", "state"}]}.
#[derive(Serialize, Clone, Debug, PartialEq)]
pub struct InviteSummary {
    pub count: u32,
    pub tiers: Vec<InviteStep>,
}

impl InviteSummary {
    /// The view's summary; none when invites are off.
    pub fn of_view(view: &InviteView) -> Option<Self> {
        view.enabled.then(|| Self {
            count: view.counted,
            tiers: view.tiers.iter().map(|t| InviteStep { at: t.tier, merit: t.merit, state: t.state.clone() }).collect(),
        })
    }
}

/// `count` and `tiers` as the server sends them (steps in order, each once); none without a count.
pub fn parse_invite_summary(value: &Value) -> Option<InviteSummary> {
    let count = value["count"].as_u64()?.min(999) as u32;
    let mut tiers = list(
        &value["tiers"],
        |v| {
            let at = v["at"].as_u64().filter(|t| INVITE_TIERS.contains(&(*t as u32)))? as u32;
            Some(InviteStep { at, merit: v["merit"].as_u64().unwrap_or(0), state: status_of(&v["state"], &["locked", "ready", "claimed"], "locked") })
        },
        3,
    );
    tiers.sort_by_key(|t| t.at);
    tiers.dedup_by_key(|t| t.at);
    Some(InviteSummary { count, tiers })
}

/// A live `invite` event: a friend the player invited joined, played (`progress`), counts, or can't count, and where the
/// player stands now.
#[derive(Clone, Debug, PartialEq)]
pub struct InviteNews {
    pub uuid: String,
    pub name: String,
    pub state: String,
    pub summary: Option<InviteSummary>,
}

pub const INVITE_NEWS: [&str; 4] = ["joined", "progress", "counted", "not_counted"];

pub fn parse_invite_news(value: &Value) -> Option<InviteNews> {
    Some(InviteNews {
        uuid: uuid_of(&value["uuid"])?,
        name: name_of(&value["name"])?,
        state: value["state"].as_str().filter(|s| INVITE_NEWS.contains(s))?.to_owned(),
        summary: parse_invite_summary(value),
    })
}

/// This install's mark for invites: a hash of a random id kept in `folder/device` (made the first time). Never the id
/// itself, and nothing about the computer.
pub fn device_mark(folder: &std::path::Path) -> Option<String> {
    let file = folder.join("device");
    let id = match std::fs::read_to_string(&file) {
        Ok(id) if id.trim().len() == 32 && id.trim().bytes().all(|b| b.is_ascii_hexdigit()) => id.trim().to_owned(),
        _ => {
            let id = crate::core::random_hex(16);
            std::fs::create_dir_all(folder).ok()?;
            std::fs::write(&file, &id).ok()?;
            id
        }
    };
    let digest = Sha256::digest(format!("flint-invite-device:{id}").as_bytes());
    Some(digest.iter().map(|b| format!("{b:02x}")).collect())
}

// ---------- the actions ----------

impl Social {
    pub fn groups_enabled(&self) -> bool {
        self.inner.lock().unwrap().groups.enabled
    }

    /// One group, as kept.
    #[cfg(test)]
    pub fn group(&self, id: &str) -> Option<Group> {
        let id = canonical(id)?;
        let inner = self.inner.lock().unwrap();
        inner.groups.find(&id).map(|at| inner.groups.list[at].clone())
    }

    /// After a sync step: the list when it's due, and the open group's latest page while the socket is down.
    pub(crate) async fn groups_step(&self, mc: &dyn Minecraft) -> Vec<SocialEvent> {
        let (list_due, open) = {
            let inner = self.inner.lock().unwrap();
            if !inner.synced || inner.phase != Phase::Ready {
                return Vec::new();
            }
            let g = &inner.groups;
            let now = Instant::now();
            let every = if self.live_up() { LIST_EVERY_LIVE } else { LIST_EVERY };
            let off = g.off_until.is_some_and(|until| until > now);
            let due = !off && (g.stale || g.listed_at.is_none_or(|at| now.duration_since(at) >= every));
            // The app's open chat, else a game's.
            let game = self.live.game_chat.lock().unwrap().as_ref().filter(|(_, at)| at.elapsed() < live::GAME_CHAT_HOLD).map(|(c, _)| c.clone());
            let focus = self.focus.lock().unwrap().clone().filter(|f| g.find(f).is_some()).or(game);
            let open = focus.filter(|f| g.enabled && !self.live_up() && g.find(f).is_some());
            (due, open)
        };
        let mut events = Vec::new();
        if list_due {
            if let Ok(mut found) = self.refresh_groups(mc).await {
                events.append(&mut found);
            }
        }
        if self.invites_due() {
            // Marked first, so a failure waits for the next interval too.
            self.inner.lock().unwrap().groups.invites_at = Some(Instant::now());
            let _ = self.invites(mc, None).await;
        }
        if let Some(group) = open {
            if let Ok(found) = self.group_page(mc, &group, None, None, true).await {
                events.extend(found.1);
            }
        }
        events
    }

    /// The invite summary is looked at: the first time for this account, then now and then (more often without pushes).
    fn invites_due(&self) -> bool {
        let every = if self.live_up() { INVITES_EVERY_LIVE } else { INVITES_EVERY };
        self.inner.lock().unwrap().groups.invites_at.is_none_or(|at| at.elapsed() >= every)
    }

    /// The invite meter's revision: bumped whenever the summary or an invite changes (a game's `friends` answer has it
    /// as `invitesRev`, and a game waiting on Friends hears of it at once). Grows for as long as the app runs.
    pub fn invites_rev(&self) -> u64 {
        self.live.invites_rev.load(std::sync::atomic::Ordering::Relaxed)
    }

    pub fn invite_summary(&self) -> Option<InviteSummary> {
        self.inner.lock().unwrap().groups.invites.clone()
    }

    /// The meter moved: its revision, then Friends' (which wakes a game waiting on it).
    pub(crate) fn bump_invites(&self) {
        self.live.invites_rev.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
        self.changed();
    }

    /// Keeps `summary` for the account `who` (bumped when it differs from what was kept).
    fn keep_invites(&self, who: &Identity, summary: Option<InviteSummary>) {
        let moved = {
            let mut inner = self.inner.lock().unwrap();
            if inner.me_uuid() != Some(who.uuid.as_str()) {
                return;
            }
            inner.groups.invites_at = Some(Instant::now());
            let moved = inner.groups.invites != summary;
            inner.groups.invites = summary;
            moved
        };
        if moved {
            self.bump_invites();
        }
    }

    /// `flint_group_list`: the groups as the server has them (events for what is new since the last list).
    pub async fn refresh_groups(&self, mc: &dyn Minecraft) -> Result<Vec<SocialEvent>, Fail> {
        let result = self.authed(mc, "flint_group_list", |token| json!({ "p_token": token })).await;
        let mut inner = self.inner.lock().unwrap();
        let (who, body) = match result {
            Ok(answer) => answer,
            Err(Fail::Unavailable) => {
                inner.groups.turn_off();
                return Err(Fail::Unavailable);
            }
            Err(failure) => {
                // Asked again at the next interval, not at every step.
                inner.groups.listed_at = Some(Instant::now());
                return Err(failure);
            }
        };
        if inner.me_uuid() != Some(who.uuid.as_str()) {
            return Ok(Vec::new());
        }
        if body["enabled"] != true {
            inner.groups.turn_off();
            return Ok(Vec::new());
        }
        let answer = list(&body["groups"], parse_group, 200);
        let announce = inner.groups.listed;
        let before: HashMap<String, i64> = inner.groups.list.iter().map(|g| (g.id.clone(), last_id(g).max(inner.groups.chats.get(&g.id).and_then(|c| c.messages.last()).map_or(0, |m| m.id)))).collect();
        let keep: HashSet<String> = answer.iter().map(|g| g.id.clone()).collect();
        inner.groups.list.retain(|g| keep.contains(&g.id));
        inner.groups.chats.retain(|id, _| keep.contains(id));
        let mut events = Vec::new();
        let me = who.uuid.clone();
        for group in answer {
            let known = before.get(&group.id).copied();
            let last = group.last.clone();
            inner.groups.put(group.clone());
            if let Some(message) = last {
                // A chat that is kept gets the message; a new message from someone else (since the last list) is news.
                let news = announce && known.is_some_and(|k| message.id > k) && message.kind == "text" && message.from.as_deref() != Some(me.as_str());
                if inner.groups.chats.contains_key(&group.id) {
                    inner.place_group_messages(std::slice::from_ref(&message), false);
                }
                if news && !group.muted {
                    let name = message.from_name.clone().unwrap_or_default();
                    events.push(SocialEvent::GroupMessage { group: group.id.clone(), title: group.name.clone(), name, message: Box::new(message) });
                }
            }
        }
        let g = &mut inner.groups;
        g.enabled = true;
        g.listed = true;
        g.stale = false;
        g.off_until = None;
        g.listed_at = Some(Instant::now());
        g.sort();
        Ok(events)
    }

    /// A write's answer placed: its `group` (as the player sees it) and `message` (a system line, or the message sent).
    fn take_group_answer(&self, who: &Identity, body: &Value) -> Option<Group> {
        let mut inner = self.inner.lock().unwrap();
        if inner.me_uuid() != Some(who.uuid.as_str()) {
            return None;
        }
        let group = parse_group(&body["group"]);
        if let Some(group) = &group {
            inner.groups.enabled = true;
            inner.groups.put(group.clone());
        }
        if let Some(message) = parse_group_message(&body["message"]) {
            inner.place_group_messages(&[message], false);
        }
        group
    }

    /// Makes a group with at least two friends (`members`, the player is its owner); `icon`: an emoji or `color:#rrggbb`.
    pub async fn create_group(&self, mc: &dyn Minecraft, name: &str, members: &[String], icon: Option<&str>) -> Result<Group, Fail> {
        let name = clean_group_name(name).ok_or(Fail::Refused("invalid".into()))?;
        let icon = match icon.map(str::trim).filter(|i| !i.is_empty()) {
            Some(icon) => Some(clean_icon(icon).ok_or(Fail::Refused("invalid".into()))?),
            None => None,
        };
        let me = mc.account().map(|a| a.uuid);
        let members = picked(members, me.as_deref());
        if members.len() < GROUP_MIN_PICKED {
            return Err(Fail::Refused("too_few".into()));
        }
        if members.len() + 1 > GROUP_MAX_MEMBERS {
            return Err(Fail::Refused("too_many".into()));
        }
        let dashed_members: Vec<String> = members.iter().map(|m| dashed(m)).collect();
        let (who, body) = self
            .authed(mc, "flint_group_create", |token| {
                let mut args = json!({ "p_token": token, "p_name": name, "p_members": dashed_members });
                if let Some(icon) = &icon {
                    args["p_icon"] = json!(icon);
                }
                args
            })
            .await?;
        self.take_group_answer(&who, &body).ok_or(Fail::Invalid)
    }

    /// Renames the group or changes its icon (owner and admins).
    pub async fn update_group(&self, mc: &dyn Minecraft, group: &str, name: Option<&str>, icon: Option<&str>) -> Result<Group, Fail> {
        let group = group_of(group)?;
        let name = match name {
            Some(name) => Some(clean_group_name(name).ok_or(Fail::Refused("invalid".into()))?),
            None => None,
        };
        let icon = match icon {
            Some(icon) => Some(clean_icon(icon).ok_or(Fail::Refused("invalid".into()))?),
            None => None,
        };
        if name.is_none() && icon.is_none() {
            return Err(Fail::Refused("invalid".into()));
        }
        let (who, body) = self
            .authed(mc, "flint_group_update", |token| {
                let mut args = json!({ "p_token": token, "p_group": dashed(&group) });
                if let Some(name) = &name {
                    args["p_name"] = json!(name);
                }
                if let Some(icon) = &icon {
                    args["p_icon"] = json!(icon);
                }
                args
            })
            .await?;
        self.take_group_answer(&who, &body).ok_or(Fail::Invalid)
    }

    /// Adds friends to the group (owner and admins).
    pub async fn add_to_group(&self, mc: &dyn Minecraft, group: &str, members: &[String]) -> Result<Group, Fail> {
        let group = group_of(group)?;
        let me = mc.account().map(|a| a.uuid);
        let members: Vec<String> = picked(members, me.as_deref()).iter().map(|m| dashed(m)).collect();
        if members.is_empty() {
            return Err(Fail::Refused("invalid".into()));
        }
        let (who, body) = self.authed(mc, "flint_group_add", |token| json!({ "p_token": token, "p_group": dashed(&group), "p_members": members })).await?;
        self.take_group_answer(&who, &body).ok_or(Fail::Invalid)
    }

    /// Removes someone from the group (owner and admins; an admin can't remove the owner or another admin).
    pub async fn remove_from_group(&self, mc: &dyn Minecraft, group: &str, member: &str) -> Result<Group, Fail> {
        let group = group_of(group)?;
        let member = canonical(member).ok_or(Fail::Refused("not_found".into()))?;
        let (who, body) = self.authed(mc, "flint_group_remove", |token| json!({ "p_token": token, "p_group": dashed(&group), "p_member": dashed(&member) })).await?;
        self.take_group_answer(&who, &body).ok_or(Fail::Invalid)
    }

    /// Makes someone an admin or a member again, or hands the group on (`owner`): the owner only.
    pub async fn set_group_role(&self, mc: &dyn Minecraft, group: &str, member: &str, role: &str) -> Result<Group, Fail> {
        let group = group_of(group)?;
        let member = canonical(member).ok_or(Fail::Refused("not_found".into()))?;
        if !ROLES.contains(&role) {
            return Err(Fail::Refused("invalid".into()));
        }
        let (who, body) = self.authed(mc, "flint_group_role", |token| json!({ "p_token": token, "p_group": dashed(&group), "p_member": dashed(&member), "p_role": role })).await?;
        self.take_group_answer(&who, &body).ok_or(Fail::Invalid)
    }

    /// Leaves the group (an owner leaving hands it on; the last one out ends it).
    pub async fn leave_group(&self, mc: &dyn Minecraft, group: &str) -> Result<(), Fail> {
        let group = group_of(group)?;
        let (who, _) = self.authed(mc, "flint_group_leave", |token| json!({ "p_token": token, "p_group": dashed(&group) })).await?;
        let mut inner = self.inner.lock().unwrap();
        if inner.me_uuid() == Some(who.uuid.as_str()) {
            inner.groups.remove(&group);
        }
        Ok(())
    }

    /// Mutes the group (no notices; its unread count stays).
    pub async fn mute_group(&self, mc: &dyn Minecraft, group: &str, muted: bool) -> Result<Group, Fail> {
        let group = group_of(group)?;
        let (who, body) = self.authed(mc, "flint_group_mute", |token| json!({ "p_token": token, "p_group": dashed(&group), "p_muted": muted })).await?;
        self.take_group_answer(&who, &body).ok_or(Fail::Invalid)
    }

    /// A page of the group's messages (before `before`, oldest first); the latest page also fills the chat. `announce`:
    /// what is new in it is news (a poll while the socket is down).
    async fn group_page(&self, mc: &dyn Minecraft, group: &str, before: Option<i64>, limit: Option<u32>, announce: bool) -> Result<(Vec<GroupMessage>, Vec<SocialEvent>), Fail> {
        let group = group_of(group)?;
        let limit = limit.unwrap_or(50).clamp(1, 100);
        let (who, body) = self
            .authed(mc, "flint_group_history", |token| {
                let mut args = json!({ "p_token": token, "p_group": dashed(&group), "p_limit": limit });
                if let Some(before) = before {
                    args["p_before"] = json!(before);
                }
                args
            })
            .await?;
        let mut messages: Vec<GroupMessage> = list(&body["messages"], parse_group_message, 200).into_iter().filter(|m| m.group == group).collect();
        messages.sort_by_key(|m| m.id);
        let mut inner = self.inner.lock().unwrap();
        let mut events = Vec::new();
        if inner.me_uuid() == Some(who.uuid.as_str()) {
            if before.is_none() {
                events = inner.place_group_messages(&messages, announce);
                if inner.groups.find(&group).is_some() {
                    inner.groups.chats.entry(group).or_default().loaded = true;
                }
            } else {
                inner.remember_group_files(&messages);
            }
        }
        Ok((messages, events))
    }

    pub async fn group_history(&self, mc: &dyn Minecraft, group: &str, before: Option<i64>, limit: Option<u32>) -> Result<Vec<GroupMessage>, Fail> {
        self.group_page(mc, group, before, limit, false).await.map(|(messages, _)| messages)
    }

    pub async fn group_send(&self, mc: &dyn Minecraft, group: &str, body: &str, sensitive: bool, client_id: Option<&str>) -> Result<GroupMessage, Fail> {
        self.group_send_with(mc, group, body, sensitive, client_id, None).await
    }

    /// Sends a message to the group, with a file already uploaded (`p_attachment`, the text may then be empty).
    pub async fn group_send_with(&self, mc: &dyn Minecraft, group: &str, body: &str, sensitive: bool, client_id: Option<&str>, attachment: Option<&Attachment>) -> Result<GroupMessage, Fail> {
        let group = group_of(group)?;
        let body = body.trim();
        if body.is_empty() && attachment.is_none() {
            return Err(Fail::Refused("empty".into()));
        }
        if body.chars().count() > MAX_BODY {
            return Err(Fail::Refused("too_long".into()));
        }
        let client_id = client_id.filter(|id| id.len() == 36 && id.bytes().all(|b| b.is_ascii_hexdigit() || b == b'-')).map(str::to_ascii_lowercase);
        let (who, answer) = self
            .authed(mc, "flint_group_send", |token| {
                let mut args = json!({ "p_token": token, "p_group": dashed(&group), "p_body": body, "p_sensitive": sensitive });
                if let Some(id) = &client_id {
                    args["p_client_id"] = json!(id);
                }
                if let Some(file) = attachment {
                    args["p_attachment"] = json!(file.id);
                }
                args
            })
            .await?;
        let mut message = parse_group_message(&answer["message"]).filter(|m| m.group == group && m.from.as_deref() == Some(who.uuid.as_str())).ok_or(Fail::Invalid)?;
        if message.attachment.is_none() {
            message.attachment = attachment.cloned();
        }
        let mut inner = self.inner.lock().unwrap();
        if inner.me_uuid() == Some(who.uuid.as_str()) {
            inner.place_group_messages(std::slice::from_ref(&message), false);
        }
        Ok(message)
    }

    /// Marks the group read up to `up_to`.
    pub async fn group_read(&self, mc: &dyn Minecraft, group: &str, up_to: i64) -> Result<(), Fail> {
        let group = group_of(group)?;
        let (who, body) = self.authed(mc, "flint_group_read", |token| json!({ "p_token": token, "p_group": dashed(&group), "p_up_to": up_to })).await?;
        let up_to = int_of(&body["up_to"]).unwrap_or(up_to);
        let mut inner = self.inner.lock().unwrap();
        if inner.me_uuid() != Some(who.uuid.as_str()) {
            return Ok(());
        }
        let unread = inner.groups.unread_after(&group, up_to, &who.uuid);
        if let Some(at) = inner.groups.find(&group) {
            let entry = &mut inner.groups.list[at];
            entry.unread = if last_id(entry) <= up_to { 0 } else { unread };
            if let Some(member) = entry.members.iter_mut().find(|m| m.uuid == who.uuid) {
                member.read_up_to = member.read_up_to.max(up_to);
            }
        }
        Ok(())
    }

    /// Deletes a message: the sender's own, or anyone's for the owner and admins.
    pub async fn delete_group_message(&self, mc: &dyn Minecraft, id: i64) -> Result<(), Fail> {
        let (who, _) = self.authed(mc, "flint_group_message_delete", |token| json!({ "p_token": token, "p_message": id })).await?;
        let mut inner = self.inner.lock().unwrap();
        if inner.me_uuid() == Some(who.uuid.as_str()) {
            let mut applied = live::Applied::default();
            let group = inner.groups.chats.iter().find(|(_, c)| c.messages.iter().any(|m| m.id == id)).map(|(g, _)| g.clone());
            if let Some(group) = group {
                let me = who.uuid.clone();
                inner.apply_group(live::LiveEvent::GroupMessageDeleted { group, id }, &me, &mut applied);
            }
        }
        Ok(())
    }

    // ---------- invites ----------

    /// The player's invite code, who used it and the rewards (`device`: [`device_mark`]).
    pub async fn invites(&self, mc: &dyn Minecraft, device: Option<&str>) -> Result<InviteView, Fail> {
        let (who, body) = self
            .authed(mc, "flint_invite_mine", |token| {
                let mut args = json!({ "p_token": token });
                if let Some(device) = device {
                    args["p_device"] = json!(device);
                }
                args
            })
            .await?;
        let view = parse_invites(&body).ok_or(Fail::Invalid)?;
        self.keep_invites(&who, InviteSummary::of_view(&view));
        Ok(view)
    }

    /// Enters a friend's code (a new player, within the first days). Answers whether it counts, and the friend's name.
    pub async fn invite_claim(&self, mc: &dyn Minecraft, code: &str, device: Option<&str>) -> Result<Value, Fail> {
        let code = clean_code(code).ok_or(Fail::Refused("invalid_code".into()))?;
        let (_, body) = self
            .authed(mc, "flint_invite_claim", |token| {
                let mut args = json!({ "p_token": token, "p_code": code });
                if let Some(device) = device {
                    args["p_device"] = json!(device);
                }
                args
            })
            .await?;
        // The player's own invite view changed (who invited them): a game looks again.
        self.bump_invites();
        Ok(json!({ "counts": body["counts"] == true, "reason": word_of(&body["reason"], 24), "inviter": name_of(&body["inviter"]["name"]) }))
    }

    /// Takes a tier's reward (Merit, and the cosmetic at the tier that has one) once enough friends count.
    pub async fn invite_redeem(&self, mc: &dyn Minecraft, tier: u32) -> Result<Value, Fail> {
        if !INVITE_TIERS.contains(&tier) {
            return Err(Fail::Refused("invalid".into()));
        }
        let (who, body) = self.authed(mc, "flint_invite_redeem", |token| json!({ "p_token": token, "p_tier": tier })).await?;
        // That step is claimed now (the next look at the view confirms it).
        let summary = self.invite_summary().map(|mut s| {
            for step in s.tiers.iter_mut().filter(|t| t.at == tier) {
                step.state = "claimed".into();
            }
            s
        });
        if summary.is_some() {
            self.keep_invites(&who, summary);
        } else {
            self.bump_invites();
        }
        let cosmetic = body["cosmetic"]["name"].as_str().map(|n| clip(n, 64));
        Ok(json!({ "tier": tier, "merit": body["merit"].as_u64().unwrap_or(0), "cosmetic": cosmetic }))
    }
}

// ---------- in the app ----------

fn device(state: &AppState) -> Option<String> {
    device_mark(&state.paths.root.join("friends"))
}

#[tauri::command]
pub async fn social_groups_refresh(app: AppHandle, state: State<'_, AppState>) -> CmdResult<bool> {
    let social = &state.social;
    let result = social.refresh_groups(&interactive(&app)).await;
    publish(&app, social);
    match result {
        Ok(_) | Err(Fail::Unavailable | Fail::Offline | Fail::SignedOut | Fail::NotConfigured) => Ok(social.groups_enabled()),
        Err(failure) => Err(failure.code()),
    }
}

#[tauri::command]
pub async fn social_group_create(app: AppHandle, state: State<'_, AppState>, name: String, members: Vec<String>, icon: Option<String>) -> CmdResult<Group> {
    let group = state.social.create_group(&interactive(&app), &name, &members, icon.as_deref()).await.map_err(|f| f.code())?;
    publish(&app, &state.social);
    Ok(group)
}

#[tauri::command]
pub async fn social_group_update(app: AppHandle, state: State<'_, AppState>, group: String, name: Option<String>, icon: Option<String>) -> CmdResult<Group> {
    let group = state.social.update_group(&interactive(&app), &group, name.as_deref(), icon.as_deref()).await.map_err(|f| f.code())?;
    publish(&app, &state.social);
    Ok(group)
}

#[tauri::command]
pub async fn social_group_add(app: AppHandle, state: State<'_, AppState>, group: String, members: Vec<String>) -> CmdResult<Group> {
    let group = state.social.add_to_group(&interactive(&app), &group, &members).await.map_err(|f| f.code())?;
    publish(&app, &state.social);
    Ok(group)
}

#[tauri::command]
pub async fn social_group_remove(app: AppHandle, state: State<'_, AppState>, group: String, member: String) -> CmdResult<Group> {
    let group = state.social.remove_from_group(&interactive(&app), &group, &member).await.map_err(|f| f.code())?;
    publish(&app, &state.social);
    Ok(group)
}

#[tauri::command]
pub async fn social_group_role(app: AppHandle, state: State<'_, AppState>, group: String, member: String, role: String) -> CmdResult<Group> {
    let group = state.social.set_group_role(&interactive(&app), &group, &member, &role).await.map_err(|f| f.code())?;
    publish(&app, &state.social);
    Ok(group)
}

#[tauri::command]
pub async fn social_group_leave(app: AppHandle, state: State<'_, AppState>, group: String) -> CmdResult<()> {
    state.social.leave_group(&interactive(&app), &group).await.map_err(|f| f.code())?;
    publish(&app, &state.social);
    Ok(())
}

#[tauri::command]
pub async fn social_group_mute(app: AppHandle, state: State<'_, AppState>, group: String, muted: bool) -> CmdResult<Group> {
    let group = state.social.mute_group(&interactive(&app), &group, muted).await.map_err(|f| f.code())?;
    publish(&app, &state.social);
    Ok(group)
}

#[tauri::command]
pub async fn social_group_history(app: AppHandle, state: State<'_, AppState>, group: String, before: Option<i64>, limit: Option<u32>) -> CmdResult<Vec<GroupMessage>> {
    let messages = state.social.group_history(&interactive(&app), &group, before, limit).await.map_err(|f| f.code())?;
    if before.is_none() {
        publish(&app, &state.social);
    }
    Ok(messages)
}

#[tauri::command]
pub async fn social_group_send(app: AppHandle, state: State<'_, AppState>, group: String, body: String, sensitive: bool, client_id: Option<String>) -> CmdResult<GroupMessage> {
    let message = state.social.group_send(&interactive(&app), &group, &body, sensitive, client_id.as_deref()).await.map_err(|f| f.code())?;
    publish(&app, &state.social);
    Ok(message)
}

#[tauri::command]
pub async fn social_group_attach_send(app: AppHandle, state: State<'_, AppState>, group: String, path: String, body: Option<String>, client_id: String, sensitive: Option<bool>) -> CmdResult<GroupMessage> {
    let social = &state.social;
    let job = attachments::prepare_group(group, path, body.unwrap_or_default(), sensitive.unwrap_or(false), client_id).await.map_err(|f| f.code())?;
    let message = social.send_group_file(&interactive(&app), job).await.map_err(|f| f.code())?;
    publish(&app, social);
    Ok(message)
}

#[tauri::command]
pub async fn social_group_read(app: AppHandle, state: State<'_, AppState>, group: String, up_to: i64) -> CmdResult<()> {
    state.social.group_read(&interactive(&app), &group, up_to).await.map_err(|f| f.code())?;
    publish(&app, &state.social);
    Ok(())
}

#[tauri::command]
pub async fn social_group_message_delete(app: AppHandle, state: State<'_, AppState>, id: i64) -> CmdResult<()> {
    state.social.delete_group_message(&interactive(&app), id).await.map_err(|f| f.code())?;
    publish(&app, &state.social);
    Ok(())
}

#[tauri::command]
pub async fn social_invites(app: AppHandle, state: State<'_, AppState>) -> CmdResult<InviteView> {
    let mark = device(&state);
    state.social.invites(&interactive(&app), mark.as_deref()).await.map_err(|f| f.code())
}

#[tauri::command]
pub async fn social_invite_claim(app: AppHandle, state: State<'_, AppState>, code: String) -> CmdResult<Value> {
    let mark = device(&state);
    state.social.invite_claim(&interactive(&app), &code, mark.as_deref()).await.map_err(|f| f.code())
}

#[tauri::command]
pub async fn social_invite_redeem(app: AppHandle, state: State<'_, AppState>, tier: u32) -> CmdResult<Value> {
    state.social.invite_redeem(&interactive(&app), tier).await.map_err(|f| f.code())
}
