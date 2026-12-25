//! World invites in Friends chat (1.0.9). The contract is FlintQA `redesign-109/invite-message.md`; this file is its Rust
//! side: building and reading an invite's body, sending it to friends, and joining one.
//!
//! - No new backend: an invite is an ordinary friend message sent with [`Social::send`], one per friend. Its body is a
//!   readable first line (what 1.0.8 and older show), `\n`, then [`MARKER`] and the payload: JSON, base64url without padding.
//! - The payload ([`Invite`]): `kind` (`invite` or `closed`), `id`, `world`, `address`, `mc`, `expires` (Unix seconds) and
//!   `friendsOnly`. The host is the message's `from`, which the server sets; nothing reads a host from the payload.
//! - The server blurs a message (`sensitive`) with 13-19 digits in a row (spaces or dashes between them allowed) or anything
//!   like an e-mail address. The payload is base64url (no `@`, digits only by chance), line 1 leaves out a world name with 8
//!   or more digits in a row or an `@` and an address with 8 or more digits, and every built body is checked once more
//!   ([`looks_sensitive`]) before it goes.
//! - Sending (`invite_send` in the app, game link `hostInvite`): the friends named (`to`) or all of them (`all`), at most
//!   [`MAX_RECIPIENTS`]; someone not on the Friends list is answered `not_friends` and nothing is sent to them. Each
//!   friend's result comes back (`sent` with the message's id, or `error` with Friends' code).
//! - Joining (`invite_join` in the app, game link `inviteJoin`): the message is read again from the launcher's own copy of
//!   the chat (the latest page of the history is fetched once when it isn't there), never from the caller. An expired
//!   invite, or one followed by a `closed` with the same id from the same friend, answers `closed`. An address that leads to
//!   a private or local network is refused (as partner servers are). Then a running game on that Minecraft version is told to
//!   connect ([`Joins`]: the game asks with `inviteWait`), or the newest-played profile on that version starts and joins it
//!   (`game::launch_joining`: Quick Play on 1.20 and newer, `--server` before), or the answer is `no_profile` with `mc`.
//! - Arriving (1.0.9): a friend's message that is an invite or a closed note (from Friends' push or sync, as the app hears it)
//!   is kept for the games ([`Joins::note_message`], the newest [`INCOMING_CAP`]); a game's `inviteWait` with `since` gets
//!   those after `since` with its join, so the game shows a toast with Join (which asks `inviteJoin`, as the app's card does).
use crate::core::{AppState, CmdResult};
use crate::social::{Fail, Message, Minecraft, Social};
use base64::Engine;
use serde::Serialize;
use serde_json::{json, Value};
use std::collections::{HashMap, HashSet, VecDeque};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};
use tauri::{AppHandle, Manager};

/// What the last line of an invite's body starts with.
pub const MARKER: &str = "flint:invite:1:";
/// The longest world name, in characters.
pub const MAX_WORLD: usize = 48;
/// The most friends one send reaches (`all` beyond it: the rest are answered `skipped`).
pub const MAX_RECIPIENTS: usize = 100;
/// How long a game link `hostInvite` may take (one message after another, each a round trip to Friends).
pub const SEND_TIMEOUT: Duration = Duration::from_secs(120);
/// A join waiting for its game is dropped after this (a game that asks much later doesn't suddenly leave its world).
const PENDING_TTL: Duration = Duration::from_secs(120);
/// A game that asked `inviteWait` this recently still listens (it waits up to 25 s, then asks again).
const LISTENING: Duration = Duration::from_secs(40);
/// The invites and closed notes kept for the games (the newest).
pub const INCOMING_CAP: usize = 16;
/// The server's limit on a message, in characters.
const MAX_BODY: usize = crate::social::MAX_BODY;
const B64: base64::engine::GeneralPurpose = base64::engine::general_purpose::URL_SAFE_NO_PAD;

#[derive(Serialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub enum Kind {
    Invite,
    Closed,
}

/// An invite's payload, in the contract's field order (the JSON that goes into the body).
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Invite {
    pub kind: Kind,
    pub id: String,
    pub world: String,
    pub address: String,
    pub mc: String,
    pub expires: i64,
    pub friends_only: bool,
}

/// An id as the contract allows it: 8 to 64 of `A-Z a-z 0-9 - _`.
pub fn is_id(id: &str) -> bool {
    (8..=64).contains(&id.len()) && id.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

/// A Minecraft version as the contract allows it: `^[0-9]+(\.[0-9]+){1,2}$`.
pub fn is_mc(mc: &str) -> bool {
    let parts: Vec<&str> = mc.split('.').collect();
    (2..=3).contains(&parts.len()) && parts.iter().all(|p| !p.is_empty() && p.bytes().all(|b| b.is_ascii_digit()))
}

/// An address as the contract allows it, split: `host` (1 to 253 of `a-z 0-9 . -`) or `host:port` (1 to 65535). The port
/// is 25565 when none is written.
pub fn split_address(address: &str) -> Option<(&str, u16)> {
    let (host, port) = match address.split_once(':') {
        Some((host, port)) => {
            if !(1..=5).contains(&port.len()) || !port.bytes().all(|b| b.is_ascii_digit()) {
                return None;
            }
            let port: u32 = port.parse().ok()?;
            if !(1..=65_535).contains(&port) {
                return None;
            }
            (host, port as u16)
        }
        None => (address, 25_565),
    };
    let host_ok = (1..=253).contains(&host.len()) && host.bytes().all(|b| matches!(b, b'a'..=b'z' | b'0'..=b'9' | b'.' | b'-'));
    host_ok.then_some((host, port))
}

/// A world name as the sender puts it in: Minecraft's formatting codes (`§` and the character after it) and control
/// characters out, spaces at the ends trimmed, at most [`MAX_WORLD`] characters. None when nothing is left.
pub fn clean_world(raw: &str) -> Option<String> {
    let mut out = String::with_capacity(raw.len());
    let mut chars = raw.chars();
    while let Some(c) = chars.next() {
        if c == '\u{a7}' {
            chars.next();
        } else if !c.is_control() {
            out.push(c);
        }
    }
    let out: String = out.trim().chars().take(MAX_WORLD).collect();
    let out = out.trim_end().to_owned();
    (!out.is_empty()).then_some(out)
}

/// The most digits in a row in `text`, counted as the server's sensitive filter counts them: spaces and dashes between
/// digits don't end a run (any digit Unicode knows counts, so this never counts fewer than the server).
pub fn digit_run(text: &str) -> usize {
    let (mut best, mut run) = (0, 0);
    for c in text.chars() {
        if c.is_numeric() {
            run += 1;
            best = best.max(run);
        } else if c != ' ' && c != '-' {
            run = 0;
        }
    }
    best
}

/// Whether the server would blur this body: 13 or more digits in a row, or an `@` (an e-mail look-alike).
pub fn looks_sensitive(body: &str) -> bool {
    digit_run(body) >= 13 || body.contains('@')
}

/// A world name line 1 leaves out: 8 or more digits in a row, or an `@`.
fn risky_name(world: &str) -> bool {
    digit_run(world) >= 8 || world.contains('@')
}

/// Line 1, what 1.0.8 and older show (`Join my Minecraft world "Skyblock" (26.3) on Flint 1.0.9 or newer, or in
/// Multiplayer: abacus-ability.us.e4mc.link`; `I closed my Minecraft world "Skyblock".`).
pub fn readable(invite: &Invite) -> String {
    let world = (!risky_name(&invite.world)).then_some(invite.world.as_str());
    match invite.kind {
        Kind::Invite => {
            let mut line = match world {
                Some(world) => format!("Join my Minecraft world \"{world}\" ({}) on Flint 1.0.9 or newer", invite.mc),
                None => format!("Join my Minecraft world ({}) on Flint 1.0.9 or newer", invite.mc),
            };
            if digit_run(&invite.address) < 8 {
                line.push_str(", or in Multiplayer: ");
                line.push_str(&invite.address);
            } else {
                line.push('.');
            }
            line
        }
        Kind::Closed => match world {
            Some(world) => format!("I closed my Minecraft world \"{world}\"."),
            None => "I closed my Minecraft world.".to_owned(),
        },
    }
}

/// Whether every field is as the contract says (what a receiver checks, plus `expires` in seconds for a sender).
fn valid(invite: &Invite) -> bool {
    is_id(&invite.id)
        && !invite.world.trim().is_empty()
        && invite.world.chars().count() <= MAX_WORLD
        && split_address(&invite.address).is_some()
        && is_mc(&invite.mc)
}

/// The body for `invite`: line 1, `\n`, [`MARKER`] and the payload. Refused (`bad request`) when a field isn't as the
/// contract says or `expires` isn't Unix seconds (10 digits); never a body the server would blur or cut. The payload's JSON
/// takes a space after its `{` when that's what keeps the base64 clear of a digit run (JSON allows it; never seen, but
/// guaranteed).
pub fn body(invite: &Invite) -> CmdResult<String> {
    if !valid(invite) || !(1_000_000_000..=9_999_999_999).contains(&invite.expires) {
        return Err("bad request".into());
    }
    let line = readable(invite);
    let json = serde_json::to_string(invite).map_err(|_| "internal error".to_owned())?;
    for pad in 0..8 {
        let payload = format!("{{{}{}", " ".repeat(pad), &json[1..]);
        let body = format!("{line}\n{MARKER}{}", B64.encode(payload.as_bytes()));
        if body.chars().count() > MAX_BODY {
            return Err("too_long".into());
        }
        if !looks_sensitive(&body) {
            return Ok(body);
        }
    }
    Err("sensitive".into())
}

/// The payload after [`MARKER`], checked as the contract's section 3 says. None: not an invite (shown as text).
pub fn parse_payload(encoded: &str) -> Option<Invite> {
    // base64url only: padding (`=`), spaces or anything else make it text.
    if encoded.is_empty() || !encoded.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_') {
        return None;
    }
    let bytes = B64.decode(encoded).ok()?;
    let value: Value = serde_json::from_slice(&bytes).ok()?;
    let object = value.as_object()?;
    let text = |key: &str| object.get(key).and_then(Value::as_str);
    let kind = match text("kind")? {
        "invite" => Kind::Invite,
        "closed" => Kind::Closed,
        _ => return None,
    };
    let invite = Invite {
        kind,
        id: text("id")?.to_owned(),
        world: text("world")?.to_owned(),
        address: text("address")?.to_owned(),
        mc: text("mc")?.to_owned(),
        expires: object.get("expires")?.as_i64()?,
        friends_only: object.get("friendsOnly")?.as_bool()?,
    };
    valid(&invite).then_some(invite)
}

/// A message's body read as an invite: only when its LAST line starts with [`MARKER`] and the payload checks out.
pub fn parse(body: &str) -> Option<Invite> {
    let last = body.rsplit('\n').next()?;
    parse_payload(last.strip_prefix(MARKER)?)
}

/// Who an invite goes to.
#[derive(Debug, Clone, PartialEq)]
pub enum Recipients {
    /// Every friend on the Friends list (at most [`MAX_RECIPIENTS`]).
    All,
    /// These friends (32 lowercase hex each, no repeats).
    Some(Vec<String>),
}

/// A send as asked (`invite_send`, `hostInvite`), checked.
#[derive(Debug, Clone, PartialEq)]
pub struct SendRequest {
    pub to: Recipients,
    pub invite: Invite,
}

impl SendRequest {
    /// The request as checked: `to` (UUIDs, at most [`MAX_RECIPIENTS`]) or `all`, never both or neither; the world cleaned
    /// ([`clean_world`]), the address in lower case; every field as the contract says. Anything else is `bad request`.
    #[allow(clippy::too_many_arguments)]
    pub fn checked(to: Option<Vec<String>>, all: bool, kind: &str, id: String, world: &str, address: &str, mc: String, expires: i64, friends_only: bool) -> CmdResult<Self> {
        let bad = || "bad request".to_owned();
        let to = match (to, all) {
            (None, true) => Recipients::All,
            (Some(list), false) if !list.is_empty() && list.len() <= MAX_RECIPIENTS => {
                let mut seen = HashSet::new();
                let mut out = Vec::new();
                for uuid in list {
                    let uuid = crate::store::canonical(&uuid).ok_or_else(bad)?;
                    if seen.insert(uuid.clone()) {
                        out.push(uuid);
                    }
                }
                Recipients::Some(out)
            }
            _ => return Err(bad()),
        };
        let kind = match kind {
            "invite" => Kind::Invite,
            "closed" => Kind::Closed,
            _ => return Err(bad()),
        };
        let invite = Invite { kind, id, world: clean_world(world).ok_or_else(bad)?, address: address.trim().to_ascii_lowercase(), mc, expires, friends_only };
        // The body is built once here too, so a request that can't make one is refused before anything is sent.
        body(&invite)?;
        Ok(Self { to, invite })
    }
}

/// Sends the invite to each friend asked, one message each, through Friends' own send. Answers each friend's result:
/// `{"results": [{"to", "status": "sent", "messageId"} | {"to", "status": "error", "error"} | {"to", "status": "skipped"}],
/// "sent", "failed", "skipped"}`.
pub async fn send_all(social: &Social, mc: &dyn Minecraft, request: &SendRequest) -> Result<Value, Fail> {
    let body = body(&request.invite).map_err(Fail::Refused)?;
    let snapshot = social.game_snapshot(None);
    if snapshot.account.is_none() {
        return Err(Fail::SignedOut);
    }
    let friends: Vec<String> = snapshot.friends.iter().map(|f| f.uuid.clone()).collect();
    let wanted: Vec<String> = match &request.to {
        Recipients::All => friends.clone(),
        Recipients::Some(list) => list.clone(),
    };
    let (mut results, mut sent, mut failed, mut skipped) = (Vec::new(), 0, 0, 0);
    for (i, to) in wanted.iter().enumerate() {
        if i >= MAX_RECIPIENTS {
            skipped += 1;
            results.push(json!({ "to": to, "status": "skipped" }));
            continue;
        }
        if !friends.contains(to) {
            failed += 1;
            results.push(json!({ "to": to, "status": "error", "error": "not_friends" }));
            continue;
        }
        match social.send(mc, to, &body, false, None).await {
            Ok(message) => {
                sent += 1;
                results.push(json!({ "to": to, "status": "sent", "messageId": message.id }));
            }
            Err(failure) => {
                failed += 1;
                results.push(json!({ "to": to, "status": "error", "error": failure.code() }));
            }
        }
    }
    let what = if request.invite.kind == Kind::Invite { "an invite" } else { "a closed note" };
    eprintln!("[flint] invites: sent {what} to {sent} friend(s), {failed} failed, {skipped} skipped");
    Ok(json!({ "results": results, "sent": sent, "failed": failed, "skipped": skipped }))
}

/// The invite of message `message_id` from `from` in `messages` (one chat, oldest first), checked at `now` (Unix
/// seconds): `not_found` (no such message from that friend), `invalid` (not an invite), `closed` (a closed note itself,
/// expired, or followed by a `closed` with the same id from the same friend).
pub fn find_invite(messages: &[Message], from: &str, message_id: i64, now: i64) -> Result<Invite, &'static str> {
    let message = messages.iter().find(|m| m.id == message_id && m.from == from).ok_or("not_found")?;
    let invite = parse(&message.body).ok_or("invalid")?;
    if invite.kind == Kind::Closed || invite.expires <= now {
        return Err("closed");
    }
    let closed_later = messages
        .iter()
        .filter(|m| m.from == from && m.id > message_id)
        .filter_map(|m| parse(&m.body))
        .any(|later| later.kind == Kind::Closed && later.id == invite.id);
    if closed_later {
        return Err("closed");
    }
    Ok(invite)
}

/// The invite `from` sent as message `message_id`, read from this launcher's own copy of the chat with the latest page of
/// its history fetched first (a `closed` sent a moment ago, or a chat never opened since Flint started; offline, the copy
/// as it is). Codes as [`find_invite`], and `signed_out`, or `invalid` for a `from` that isn't a UUID.
pub async fn checked_invite(social: &Social, mc: &dyn Minecraft, from: &str, message_id: i64) -> Result<Invite, String> {
    let from = crate::store::canonical(from).ok_or("invalid")?;
    if social.account().is_none() {
        return Err(Fail::SignedOut.code());
    }
    let latest = social.history(mc, &from, None, Some(100)).await;
    let mut chat: std::collections::BTreeMap<i64, Message> =
        social.game_snapshot(Some(&from)).conversations.remove(&from).map(|c| c.messages).unwrap_or_default().into_iter().map(|m| (m.id, m)).collect();
    for message in latest.unwrap_or_default() {
        chat.insert(message.id, message);
    }
    let messages: Vec<Message> = chat.into_values().collect();
    find_invite(&messages, &from, message_id, crate::core::now_secs() as i64).map_err(str::to_owned)
}

/// Where a join goes: a game on that version (told through [`Joins`]), a profile to start, or none.
#[derive(Debug, Clone, PartialEq)]
pub enum Target {
    Game(String),
    Launch(String),
    NoProfile,
}

/// The game or profile for Minecraft `mc`: a running game on it (the newest-played one when several run), else the
/// newest-played profile on it (one never played comes after every played one), else none.
pub fn pick(profiles: &[crate::data::Profile], mc: &str, running: &HashSet<String>) -> Target {
    let newest = |list: Vec<&crate::data::Profile>| list.into_iter().max_by_key(|p| p.last_played.unwrap_or(0)).map(|p| p.id.clone());
    let on: Vec<&crate::data::Profile> = profiles.iter().filter(|p| p.game_version == mc).collect();
    if let Some(id) = newest(on.iter().copied().filter(|p| running.contains(&p.id)).collect()) {
        return Target::Game(id);
    }
    match newest(on) {
        Some(id) => Target::Launch(id),
        None => Target::NoProfile,
    }
}

/// Joins waiting for their game: the launcher puts one in for a running game's profile ([`Joins::push`]) and the game
/// takes it with the game link's `inviteWait` ([`Joins::wait`]), a long poll.
pub struct Joins {
    slots: Mutex<HashMap<String, Slot>>,
    incoming: Mutex<Incoming>,
    changed: tokio::sync::watch::Sender<u64>,
}

/// Invites and closed notes friends sent, numbered as they came (one count per app run).
#[derive(Default)]
struct Incoming {
    seq: u64,
    items: VecDeque<(u64, Value)>,
}

#[derive(Default)]
struct Slot {
    pending: Option<(Value, Instant)>,
    seen: Option<Instant>,
    waiting: usize,
}

impl Default for Joins {
    fn default() -> Self {
        Self { slots: Mutex::default(), incoming: Mutex::default(), changed: tokio::sync::watch::channel(0).0 }
    }
}

/// One `inviteWait` while it waits.
struct Waiter<'a> {
    joins: &'a Joins,
    profile: String,
}

impl Drop for Waiter<'_> {
    fn drop(&mut self) {
        if let Some(slot) = self.joins.slots.lock().unwrap().get_mut(&self.profile) {
            slot.waiting = slot.waiting.saturating_sub(1);
            slot.seen = Some(Instant::now());
        }
    }
}

impl Joins {
    /// A join for the game of `profile` (it replaces one not taken yet). Answers whether that game listens now.
    pub fn push(&self, profile: &str, join: Value) -> bool {
        let listening = {
            let mut slots = self.slots.lock().unwrap();
            let slot = slots.entry(profile.to_owned()).or_default();
            slot.pending = Some((join, Instant::now()));
            slot.waiting > 0 || slot.seen.is_some_and(|t| t.elapsed() < LISTENING)
        };
        self.changed.send_modify(|n| *n += 1);
        listening
    }

    fn take(&self, profile: &str) -> Option<Value> {
        let mut slots = self.slots.lock().unwrap();
        let slot = slots.entry(profile.to_owned()).or_default();
        slot.seen = Some(Instant::now());
        match slot.pending.take() {
            Some((join, at)) if at.elapsed() < PENDING_TTL => Some(join),
            _ => None,
        }
    }

    /// The join for `profile`'s game: at once when one waits, else the first put in within `wait`, else none.
    #[cfg(test)]
    pub async fn wait(&self, profile: &str, wait: Duration) -> Option<Value> {
        self.wait_for(profile, wait, None).await.0
    }

    /// A game's `inviteWait`: its join and the invites and closed notes that came after `since` (none without `since`),
    /// at once when there is either, else the first within `wait`; with the count to send back as `since` next time. A
    /// `since` past the count is from before the app restarted: everything kept is new to that game.
    pub async fn wait_for(&self, profile: &str, wait: Duration, since: Option<u64>) -> (Option<Value>, Vec<Value>, u64) {
        let deadline = tokio::time::Instant::now() + wait;
        self.slots.lock().unwrap().entry(profile.to_owned()).or_default().waiting += 1;
        let _waiter = Waiter { joins: self, profile: profile.to_owned() };
        let mut changed = self.changed.subscribe();
        loop {
            changed.mark_unchanged();
            let join = self.take(profile);
            let (items, seq) = self.incoming_after(since);
            if join.is_some() || !items.is_empty() {
                return (join, items, seq);
            }
            match tokio::time::timeout_at(deadline, changed.changed()).await {
                Ok(Ok(())) => continue,
                _ => {
                    let join = self.take(profile);
                    let (items, seq) = self.incoming_after(since);
                    return (join, items, seq);
                }
            }
        }
    }

    fn incoming_after(&self, since: Option<u64>) -> (Vec<Value>, u64) {
        let incoming = self.incoming.lock().unwrap();
        let Some(since) = since else { return (Vec::new(), incoming.seq) };
        let since = if since > incoming.seq { 0 } else { since };
        (incoming.items.iter().filter(|(n, _)| *n > since).map(|(_, v)| v.clone()).collect(), incoming.seq)
    }

    /// A friend's message as it arrives (`name`: theirs): an open invite or a closed note is kept for the games and wakes
    /// those waiting. Answers whether it was one. An expired invite or one with an unusable address is left out.
    pub fn note_message(&self, name: &str, message: &Message, now: i64) -> bool {
        let Some(invite) = parse(&message.body) else { return false };
        let item = match invite.kind {
            Kind::Invite => {
                if invite.expires <= now || split_address(&invite.address).is_none() {
                    return false;
                }
                json!({
                    "kind": "invite", "from": message.from, "fromName": name, "messageId": message.id, "id": invite.id,
                    "world": invite.world, "address": invite.address, "mc": invite.mc, "expires": invite.expires,
                    "friendsOnly": invite.friends_only,
                })
            }
            Kind::Closed => json!({ "kind": "closed", "from": message.from, "id": invite.id }),
        };
        {
            let mut incoming = self.incoming.lock().unwrap();
            incoming.seq += 1;
            let seq = incoming.seq;
            incoming.items.push_back((seq, item));
            while incoming.items.len() > INCOMING_CAP {
                incoming.items.pop_front();
            }
        }
        self.changed.send_modify(|n| *n += 1);
        true
    }
}

/// The launcher's joins (one per app run).
pub fn joins() -> &'static Joins {
    static JOINS: OnceLock<Joins> = OnceLock::new();
    JOINS.get_or_init(Joins::default)
}

fn refused(code: &str) -> Value {
    json!({ "ok": false, "error": code })
}

/// Friends answers a game only for Flint's active account: `playing` (32 lowercase hex) must be it.
fn gate(state: &AppState, playing: Option<&str>) -> Result<(), String> {
    let Some(playing) = playing else { return Ok(()) };
    let active = crate::auth::active_account(state);
    match crate::social::game::gate(active.as_ref().map(|a| (a.uuid.as_str(), a.is_offline())), playing) {
        crate::social::game::Gate::Ready => Ok(()),
        crate::social::game::Gate::OtherAccount => Err("account".into()),
        crate::social::game::Gate::SignedOut { .. } => Err(Fail::SignedOut.code()),
    }
}

/// Sends an invite or closed note (the app's Friends page, or a game playing as `playing`); the app's chat shows them.
pub async fn app_send(app: &AppHandle, playing: Option<&str>, request: SendRequest) -> CmdResult<Value> {
    let state = app.state::<AppState>();
    gate(&state, playing)?;
    let answer = send_all(&state.social, &crate::social::interactive(app), &request).await.map_err(|f| f.code());
    crate::social::publish(app, &state.social);
    answer
}

/// Joins the invite `from` sent as message `message_id` (see the module notes). Answers `{"ok": true, "via": "game" |
/// "launch", "profile", "profileName", "world", "mc", "address", "listening"?}` or `{"ok": false, "error", "mc"?,
/// "message"?}`. `wait`: a start waits for the game (the app's Join shows its failure); else it goes on in the background
/// (the game link answers at once; a failed start shows on the launcher's Home as any other).
pub async fn app_join(app: &AppHandle, playing: Option<&str>, from: &str, message_id: i64, wait: bool) -> Value {
    let state = app.state::<AppState>();
    if let Err(code) = gate(&state, playing) {
        return refused(&code);
    }
    let invite = match checked_invite(&state.social, &crate::social::interactive(app), from, message_id).await {
        Ok(invite) => invite,
        Err(code) => return refused(&code),
    };
    let Some((host, port)) = split_address(&invite.address) else { return refused("invalid") };
    let loopback = crate::partners::rules::allow_loopback();
    let host = match crate::partners::rules::check_host(host, loopback) {
        Ok(host) => host,
        Err(crate::partners::rules::HostProblem::Private) => return refused("private"),
        Err(_) => return refused("invalid"),
    };
    if crate::partners::rules::resolves_publicly(&host, port, loopback).await.is_err() {
        return refused("private");
    }
    let from = crate::store::canonical(from).unwrap_or_default();
    let snapshot = state.social.game_snapshot(None);
    let host_name = snapshot.friends.iter().find(|f| f.uuid == from).map(|f| f.name.clone()).unwrap_or_default();
    let profiles = crate::data::load_profiles(&state).profiles;
    let running: HashSet<String> = state.running.lock().unwrap().keys().cloned().collect();
    let name_of = |id: &str| profiles.iter().find(|p| p.id == id).map(|p| p.name.clone()).unwrap_or_default();
    let reply = |via: &str, id: &str| {
        json!({ "ok": true, "via": via, "profile": id, "profileName": name_of(id), "world": invite.world, "mc": invite.mc, "address": invite.address })
    };
    match pick(&profiles, &invite.mc, &running) {
        Target::Game(id) => {
            let join = json!({ "address": invite.address, "world": invite.world, "mc": invite.mc, "id": invite.id, "from": from, "fromName": host_name, "messageId": message_id });
            let listening = joins().push(&id, join);
            eprintln!("[flint] invites: told the running game to join a friend's world (listening: {listening})");
            let mut answer = reply("game", &id);
            answer["listening"] = json!(listening);
            answer
        }
        Target::Launch(id) => {
            let server_name = crate::partners::rules::server_name(&if host_name.is_empty() { invite.world.clone() } else { format!("{} ({host_name})", invite.world) })
                .unwrap_or_else(|| "Friend's world".to_owned());
            let join = crate::partners::play::Join { name: server_name, host: host.clone(), port, address: crate::partners::rules::address(&host, port) };
            eprintln!("[flint] invites: starting a profile on Minecraft {} to join a friend's world", invite.mc);
            if wait {
                match crate::game::launch_joining(app, &state, &id, &join).await {
                    Ok(_) => reply("launch", &id),
                    Err(message) => json!({ "ok": false, "error": "launch", "message": message }),
                }
            } else {
                let task = app.clone();
                let profile = id.clone();
                tauri::async_runtime::spawn(async move {
                    let state = task.state::<AppState>();
                    if let Err(message) = crate::game::launch_joining(&task, &state, &profile, &join).await {
                        eprintln!("[flint] invites: the profile didn't start: {message}");
                    }
                });
                reply("launch", &id)
            }
        }
        Target::NoProfile => json!({ "ok": false, "error": "no_profile", "mc": invite.mc }),
    }
}

/// The app's Friends chat sends an invite or closed note (`invite_send`). Arguments as the game link's `hostInvite`:
/// `to` (friends' UUIDs) or `all`, `kind`, `id`, `world`, `address`, `mc`, `expires` (Unix seconds), `friendsOnly`.
#[tauri::command]
#[allow(clippy::too_many_arguments)]
pub async fn invite_send(
    app: AppHandle,
    to: Option<Vec<String>>,
    all: Option<bool>,
    kind: String,
    id: String,
    world: String,
    address: String,
    mc: String,
    expires: i64,
    friends_only: Option<bool>,
) -> CmdResult<Value> {
    let request = SendRequest::checked(to, all.unwrap_or(false), &kind, id, &world, &address, mc, expires, friends_only.unwrap_or(false))?;
    app_send(&app, None, request).await
}

/// The app's Join on an invite card (`invite_join { from, messageId }`): see [`app_join`]; it waits for a start.
#[tauri::command]
pub async fn invite_join(app: AppHandle, from: String, message_id: i64) -> CmdResult<Value> {
    Ok(app_join(&app, None, &from, message_id, true).await)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn example() -> Invite {
        Invite {
            kind: Kind::Invite,
            id: "k3Jd9aQ2xP".into(),
            world: "Skyblock".into(),
            address: "abacus-ability.us.e4mc.link".into(),
            mc: "26.3".into(),
            expires: 1_797_771_600,
            friends_only: true,
        }
    }

    const EXAMPLE_JSON: &str = r#"{"kind":"invite","id":"k3Jd9aQ2xP","world":"Skyblock","address":"abacus-ability.us.e4mc.link","mc":"26.3","expires":1797771600,"friendsOnly":true}"#;

    fn encode(json: &str) -> String {
        B64.encode(json.as_bytes())
    }

    fn message(id: i64, from: &str, body: &str) -> Message {
        Message { id, from: from.into(), to: ME.into(), body: body.into(), sensitive: false, at: None, read: false, client_id: None, attachment: None }
    }

    const HOST: &str = "ec561538f3fd461daff5086b22154bce";
    const ME: &str = "8667ba71b85a4004af54457a9734eed7";

    #[test]
    fn the_payload_is_the_contract_s_json_in_its_field_order() {
        assert_eq!(serde_json::to_string(&example()).unwrap(), EXAMPLE_JSON);
    }

    #[test]
    fn the_contract_s_valid_vector_is_an_invite() {
        let body = format!("Join my Minecraft world \"Skyblock\" (26.3): abacus-ability.us.e4mc.link\n{MARKER}{}", encode(EXAMPLE_JSON));
        assert_eq!(parse(&body), Some(example()));
    }

    #[test]
    fn the_contract_s_invalid_vectors_are_text() {
        let good = encode(EXAMPLE_JSON);
        // The marker on the first line only.
        assert_eq!(parse(&format!("{MARKER}{good}\nJoin my Minecraft world")), None);
        // An address with a path, a version with a command, a payload that isn't an object.
        assert_eq!(parse(&format!("x\n{MARKER}{}", encode(&EXAMPLE_JSON.replace("abacus-ability.us.e4mc.link", "evil.com/path")))), None);
        assert_eq!(parse(&format!("x\n{MARKER}{}", encode(&EXAMPLE_JSON.replace("\"26.3\"", "\"26.3; rm\"")))), None);
        assert_eq!(parse(&format!("x\n{MARKER}{}", encode("[]"))), None);
        // Padding present.
        let padded = base64::engine::general_purpose::URL_SAFE.encode(EXAMPLE_JSON.as_bytes());
        assert!(padded.ends_with('='), "this payload's length needs padding: {padded}");
        assert_eq!(parse(&format!("x\n{MARKER}{padded}")), None);
    }

    #[test]
    fn every_field_is_checked_as_the_contract_says() {
        let with = |from: &str, to: &str| parse(&format!("x\n{MARKER}{}", encode(&EXAMPLE_JSON.replace(from, to))));
        assert!(with("\"kind\":\"invite\"", "\"kind\":\"closed\"").is_some_and(|i| i.kind == Kind::Closed));
        assert_eq!(with("\"kind\":\"invite\"", "\"kind\":\"party\""), None);
        assert_eq!(with("\"id\":\"k3Jd9aQ2xP\"", "\"id\":\"short\""), None);
        assert_eq!(with("\"id\":\"k3Jd9aQ2xP\"", "\"id\":\"k3Jd9a Q2xP\""), None);
        assert_eq!(with("\"world\":\"Skyblock\"", "\"world\":\"\""), None);
        assert_eq!(with("\"world\":\"Skyblock\"", &format!("\"world\":\"{}\"", "w".repeat(49))), None);
        assert!(with("\"world\":\"Skyblock\"", &format!("\"world\":\"{}\"", "w".repeat(48))).is_some());
        assert_eq!(with("abacus-ability.us.e4mc.link", "Abacus.e4mc.link"), None, "lower case only");
        assert!(with("abacus-ability.us.e4mc.link", "play.example.net:25570").is_some());
        assert_eq!(with("abacus-ability.us.e4mc.link", "play.example.net:0"), None);
        assert_eq!(with("abacus-ability.us.e4mc.link", "play.example.net:65536"), None);
        assert_eq!(with("abacus-ability.us.e4mc.link", "play.example.net:"), None);
        assert_eq!(with("abacus-ability.us.e4mc.link", "user@play.example.net"), None);
        assert!(with("\"26.3\"", "\"1.21.11\"").is_some());
        assert!(with("\"26.3\"", "\"1.8.9\"").is_some());
        assert_eq!(with("\"26.3\"", "\"26\""), None);
        assert_eq!(with("\"26.3\"", "\"1.21.11.1\""), None);
        assert_eq!(with("\"26.3\"", "\"26.3-rc1\""), None);
        assert_eq!(with("1797771600", "\"1797771600\""), None, "a number, not text");
        assert_eq!(with("1797771600", "1797771600.5"), None);
        assert_eq!(with("\"friendsOnly\":true", "\"friendsOnly\":1"), None);
        assert_eq!(with(",\"friendsOnly\":true", ""), None, "every field is there");
        // Not the last line, or not starting the line: text.
        let good = encode(EXAMPLE_JSON);
        assert_eq!(parse(&format!("x\n{MARKER}{good}\n")), None);
        assert_eq!(parse(&format!("x\n {MARKER}{good}")), None);
        assert_eq!(parse(&format!("x\n{MARKER}{good} ")), None);
        assert_eq!(parse(&format!("x\n{MARKER}")), None);
        assert_eq!(parse("Join my world!"), None);
    }

    #[test]
    fn a_built_body_reads_back_and_its_first_line_is_readable() {
        let body = body(&example()).unwrap();
        let (line, marker) = body.split_once('\n').unwrap();
        assert_eq!(line, "Join my Minecraft world \"Skyblock\" (26.3) on Flint 1.0.9 or newer, or in Multiplayer: abacus-ability.us.e4mc.link");
        assert_eq!(marker, format!("{MARKER}{}", encode(EXAMPLE_JSON)));
        assert_eq!(parse(&body), Some(example()));
        let closed = Invite { kind: Kind::Closed, ..example() };
        let closed_body = super::body(&closed).unwrap();
        assert!(closed_body.starts_with("I closed my Minecraft world \"Skyblock\".\n"), "{closed_body}");
        assert_eq!(parse(&closed_body), Some(closed));
    }

    #[test]
    fn line_one_leaves_out_names_and_addresses_the_server_would_blur() {
        let named = |world: &str, address: &str| readable(&Invite { world: world.into(), address: address.into(), ..example() });
        assert_eq!(named("1234567890123", "abacus-ability.us.e4mc.link"), "Join my Minecraft world (26.3) on Flint 1.0.9 or newer, or in Multiplayer: abacus-ability.us.e4mc.link");
        assert_eq!(named("a@b.co", "abacus-ability.us.e4mc.link"), "Join my Minecraft world (26.3) on Flint 1.0.9 or newer, or in Multiplayer: abacus-ability.us.e4mc.link");
        assert_eq!(named("1234 5678", "x.e4mc.link"), "Join my Minecraft world (26.3) on Flint 1.0.9 or newer, or in Multiplayer: x.e4mc.link", "spaces between digits still count");
        assert_eq!(named("Base 1234567", "x.e4mc.link"), "Join my Minecraft world \"Base 1234567\" (26.3) on Flint 1.0.9 or newer, or in Multiplayer: x.e4mc.link");
        assert_eq!(named("Skyblock", "12345678.e4mc.link"), "Join my Minecraft world \"Skyblock\" (26.3) on Flint 1.0.9 or newer.");
        let closed = |world: &str| readable(&Invite { kind: Kind::Closed, world: world.into(), ..example() });
        assert_eq!(closed("me@home"), "I closed my Minecraft world.");
    }

    #[test]
    fn a_built_body_never_has_13_digits_in_a_row_or_an_at_outside_its_payload() {
        // Worlds and addresses made to trip the filter, and many ids and times (their base64 differs each time).
        let worlds = ["1234567890123", "a@b.co", "1234 5678 9012 3456", "12-34-56-78-90-12-34", "Skyblock", "§aGreen §lWorld", "٣٣٣٣٣٣٣٣٣٣٣٣٣", "9999999 9999999"];
        let addresses = ["abacus-ability.us.e4mc.link", "1234567890123.e4mc.link", "12345678-90123.e4mc.link:25565", "play.example.net:25570"];
        let mut checked = 0;
        for (w, world) in worlds.iter().enumerate() {
            for (a, address) in addresses.iter().enumerate() {
                for n in 0..40u32 {
                    let id = format!("{:0>8}", format!("{w}{a}{n}9876543210").chars().take(12).collect::<String>());
                    let request = SendRequest::checked(Some(vec![HOST.into()]), false, "invite", id, world, address, "1.21.11".into(), 1_797_771_600 + i64::from(n) * 7_919, n % 2 == 0).unwrap();
                    let body = body(&request.invite).unwrap();
                    assert!(digit_run(&body) < 13, "{body}");
                    assert!(!body.contains('@'), "{body}");
                    let (line, last) = body.rsplit_once('\n').unwrap();
                    assert!(!line.contains('\n') && last.starts_with(MARKER));
                    assert!(body.chars().count() <= MAX_BODY);
                    assert_eq!(parse(&body).map(|i| i.world), Some(request.invite.world.clone()));
                    checked += 1;
                }
            }
        }
        assert_eq!(checked, 8 * 4 * 40);
        // A digit run the base64 itself would carry is moved off by the JSON's spacing (and still reads back).
        assert_eq!(digit_run("ab12 34-5678 90123x"), 13);
        assert!(looks_sensitive("x 1234-5678-9012-3456 y"));
        assert!(!looks_sensitive("x 123456789012 y"));
    }

    #[test]
    fn senders_are_checked_before_anything_goes() {
        let ok = |to: Option<Vec<String>>, all: bool| SendRequest::checked(to, all, "invite", "k3Jd9aQ2xP".into(), "Skyblock", "abacus-ability.us.e4mc.link", "26.3".into(), 1_797_771_600, true);
        assert_eq!(ok(None, true).unwrap().to, Recipients::All);
        let dashed = "ec561538-f3fd-461d-aff5-086b22154bce".to_owned();
        assert_eq!(ok(Some(vec![dashed.clone(), HOST.into()]), false).unwrap().to, Recipients::Some(vec![HOST.into()]), "one copy, Flint's form");
        assert!(ok(Some(vec![HOST.into()]), true).is_err(), "never both");
        assert!(ok(None, false).is_err(), "never neither");
        assert!(ok(Some(vec![]), false).is_err());
        assert!(ok(Some(vec!["Notch".into()]), false).is_err());
        assert!(ok(Some((0..101).map(|i| format!("{i:032x}")).collect()), false).is_err());
        let field = |kind: &str, id: &str, world: &str, address: &str, mc: &str, expires: i64| {
            SendRequest::checked(None, true, kind, id.into(), world, address, mc.into(), expires, false).map(|r| r.invite)
        };
        assert_eq!(field("party", "k3Jd9aQ2xP", "W", "a.b", "26.3", 1_797_771_600), Err("bad request".into()));
        assert_eq!(field("invite", "k3J", "W", "a.b", "26.3", 1_797_771_600), Err("bad request".into()));
        assert_eq!(field("invite", "k3Jd9aQ2xP", "§a§l", "a.b", "26.3", 1_797_771_600), Err("bad request".into()), "nothing left of the name");
        assert_eq!(field("invite", "k3Jd9aQ2xP", "W", "a.b/c", "26.3", 1_797_771_600), Err("bad request".into()));
        assert_eq!(field("invite", "k3Jd9aQ2xP", "W", "a.b", "26.3 ", 1_797_771_600), Err("bad request".into()));
        assert_eq!(field("invite", "k3Jd9aQ2xP", "W", "a.b", "26.3", 1_797_771_600_000), Err("bad request".into()), "seconds, never milliseconds");
        let cleaned = field("invite", "k3Jd9aQ2xP", " §6Gold\u{7} Rush\n ", "Abacus-Ability.US.e4mc.link", "26.3", 1_797_771_600).unwrap();
        assert_eq!((cleaned.world.as_str(), cleaned.address.as_str()), ("Gold Rush", "abacus-ability.us.e4mc.link"));
        let long = field("invite", "k3Jd9aQ2xP", &"w".repeat(80), "a.b", "26.3", 1_797_771_600).unwrap();
        assert_eq!(long.world.chars().count(), MAX_WORLD);
    }

    #[test]
    fn a_join_reads_the_invite_from_the_chat_and_honours_closed_and_expired() {
        let now = 1_797_000_000;
        let invite = body(&example()).unwrap();
        let other_id = body(&Invite { id: "zzzzzzzz".into(), kind: Kind::Closed, ..example() }).unwrap();
        let closed = body(&Invite { kind: Kind::Closed, ..example() }).unwrap();
        let chat = vec![message(10, HOST, &invite), message(11, HOST, "see you there"), message(12, HOST, &other_id)];
        assert_eq!(find_invite(&chat, HOST, 10, now), Ok(example()));
        assert_eq!(find_invite(&chat, HOST, 11, now), Err("invalid"));
        assert_eq!(find_invite(&chat, HOST, 12, now), Err("closed"), "a closed note has no Join");
        assert_eq!(find_invite(&chat, HOST, 99, now), Err("not_found"));
        assert_eq!(find_invite(&chat, ME, 10, now), Err("not_found"), "only the friend who sent it");
        assert_eq!(find_invite(&chat, HOST, 10, 1_797_771_600), Err("closed"), "expired");
        let mut later = chat.clone();
        later.push(message(13, HOST, &closed));
        assert_eq!(find_invite(&later, HOST, 10, now), Err("closed"));
        // A closed note from someone else, or from before the invite, doesn't close it.
        let mut mine = chat.clone();
        mine.push(Message { from: ME.into(), to: HOST.into(), ..message(14, ME, &closed) });
        assert_eq!(find_invite(&mine, HOST, 10, now), Ok(example()));
        let mut before = vec![message(9, HOST, &closed)];
        before.extend(chat);
        assert_eq!(find_invite(&before, HOST, 10, now), Ok(example()));
    }

    #[test]
    fn a_join_goes_to_a_running_game_on_that_version_else_the_newest_played_profile() {
        let profile = |id: &str, version: &str, last: Option<u64>| crate::data::Profile { id: id.into(), name: id.into(), game_version: version.into(), loader: "fabric".into(), last_played: last, ..Default::default() };
        let profiles = vec![profile("old", "26.3", Some(100)), profile("new", "26.3", Some(200)), profile("never", "26.3", None), profile("legacy", "1.8.9", Some(300))];
        let none = HashSet::new();
        assert_eq!(pick(&profiles, "26.3", &none), Target::Launch("new".into()));
        assert_eq!(pick(&profiles, "26.3", &HashSet::from(["old".to_owned()])), Target::Game("old".into()));
        assert_eq!(pick(&profiles, "26.3", &HashSet::from(["legacy".to_owned()])), Target::Launch("new".into()), "a game on another version isn't it");
        assert_eq!(pick(&profiles, "1.8.9", &none), Target::Launch("legacy".into()));
        assert_eq!(pick(&profiles, "1.21.11", &none), Target::NoProfile);
        assert_eq!(pick(&[profile("never", "26.3", None)], "26.3", &none), Target::Launch("never".into()));
    }

    #[tokio::test]
    async fn a_running_game_takes_its_join_once_and_a_late_one_waits_for_it() {
        let joins = Joins::default();
        assert_eq!(joins.wait("p", Duration::ZERO).await, None);
        assert!(joins.push("p", json!({ "address": "a.e4mc.link" })), "it asked a moment ago: listening");
        assert!(!joins.push("q", json!({ "address": "b.e4mc.link" })), "never asked");
        assert_eq!(joins.wait("p", Duration::ZERO).await, Some(json!({ "address": "a.e4mc.link" })));
        assert_eq!(joins.wait("p", Duration::from_millis(20)).await, None, "taken once");
        // A game waiting hears of a join at once.
        let joins = std::sync::Arc::new(joins);
        let waiting = {
            let joins = joins.clone();
            tokio::spawn(async move { joins.wait("p", Duration::from_secs(10)).await })
        };
        tokio::time::sleep(Duration::from_millis(50)).await;
        assert!(joins.push("p", json!({ "address": "c.e4mc.link" })), "a game waits now");
        let got = tokio::time::timeout(Duration::from_secs(2), waiting).await.expect("answered at once").unwrap();
        assert_eq!(got, Some(json!({ "address": "c.e4mc.link" })));
        assert_eq!(joins.wait("q", Duration::ZERO).await, Some(json!({ "address": "b.e4mc.link" })), "another profile's join stays its own");
    }

    #[tokio::test]
    async fn arriving_invites_reach_a_waiting_game_with_its_count_and_old_ones_never_come_back() {
        let joins = std::sync::Arc::new(Joins::default());
        let now = 1_797_000_000;
        let body = |json: &str| format!("Join my world\n{MARKER}{}", encode(json));
        let msg = |id: i64, json: &str| message(id, HOST, &body(json));
        // Without since: no invites, only the count (a game starting never toasts what came before it).
        assert_eq!(joins.wait_for("p", Duration::ZERO, None).await, (None, vec![], 0));
        assert!(!joins.note_message("Alex", &message(5, HOST, "just text"), now), "plain text isn't kept");
        let expired = EXAMPLE_JSON.replace("1797771600", "1796000000");
        assert!(!joins.note_message("Alex", &msg(6, &expired), now), "an expired invite isn't kept");
        let waiting = {
            let joins = joins.clone();
            tokio::spawn(async move { joins.wait_for("p", Duration::from_secs(10), Some(0)).await })
        };
        tokio::time::sleep(Duration::from_millis(50)).await;
        assert!(joins.note_message("Alex", &msg(7, EXAMPLE_JSON), now));
        let (join, items, seq) = tokio::time::timeout(Duration::from_secs(2), waiting).await.expect("woken at once").unwrap();
        assert_eq!((join, seq), (None, 1));
        assert_eq!(items.len(), 1);
        let item = &items[0];
        assert_eq!((item["kind"].as_str(), item["fromName"].as_str(), item["messageId"].as_i64()), (Some("invite"), Some("Alex"), Some(7)));
        assert_eq!((item["address"].as_str(), item["mc"].as_str(), item["expires"].as_i64()), (Some("abacus-ability.us.e4mc.link"), Some("26.3"), Some(1_797_771_600)));
        assert_eq!(item["from"].as_str(), Some(HOST));
        // Seen: not again; a closed note with the same id comes after it.
        assert_eq!(joins.wait_for("p", Duration::ZERO, Some(seq)).await, (None, vec![], 1));
        assert!(joins.note_message("Alex", &msg(8, &EXAMPLE_JSON.replace("\"invite\"", "\"closed\"")), now));
        let (_, items, seq) = joins.wait_for("p", Duration::ZERO, Some(1)).await;
        assert_eq!((items.len(), items[0]["kind"].as_str(), items[0]["id"].as_str(), seq), (1, Some("closed"), Some("k3Jd9aQ2xP"), 2));
        // A since from before the app restarted: all kept are new.
        assert_eq!(joins.wait_for("p", Duration::ZERO, Some(99)).await.1.len(), 2);
        // Only the newest are kept.
        for id in 0..40 {
            joins.note_message("Alex", &msg(100 + id, EXAMPLE_JSON), now);
        }
        assert_eq!(joins.wait_for("p", Duration::ZERO, Some(0)).await.1.len(), INCOMING_CAP);
        // A join and invites come back together.
        joins.push("p", json!({ "address": "a.e4mc.link" }));
        let (join, items, _) = joins.wait_for("p", Duration::ZERO, Some(42)).await;
        assert_eq!(join, Some(json!({ "address": "a.e4mc.link" })));
        assert_eq!(items.len(), 0);
    }

    /// A launcher's Minecraft side for the fake Friends server: one account and its token.
    struct Mc {
        who: crate::social::Identity,
        token: &'static str,
    }

    impl Minecraft for Mc {
        fn account(&self) -> Option<crate::social::Identity> {
            Some(self.who.clone())
        }
        fn access_token<'a>(&'a self, _uuid: &'a str) -> crate::social::TokenFuture<'a> {
            let token = self.token.to_owned();
            Box::pin(async move { Some(token) })
        }
    }

    #[tokio::test]
    async fn an_invite_goes_through_friends_chat_unblurred_and_the_guest_reads_it_from_its_own_copy() {
        use crate::social::fake::{Fake, KEY};
        let fake = Fake::start().await;
        fake.with(|w| {
            w.add_mojang_account("mc-token-me", ME, "Steve");
            w.add_mojang_account("mc-token-host", HOST, "Alex");
        });
        let launcher = || {
            let mut endpoints = crate::social::Endpoints::new(&fake.url(), KEY).unwrap();
            endpoints.mojang = url::Url::parse(&fake.url()).unwrap();
            Social::new(crate::core::build_clients().0, Some(endpoints))
        };
        let (host, guest) = (launcher(), launcher());
        let host_mc = Mc { who: crate::social::Identity { uuid: HOST.into(), name: "Alex".into() }, token: "mc-token-host" };
        let guest_mc = Mc { who: crate::social::Identity { uuid: ME.into(), name: "Steve".into() }, token: "mc-token-me" };
        // Both sign in; then friends: the guest asks, the host asks back (accepted), and each syncs once.
        host.connect(&host_mc).await.unwrap();
        guest.connect(&guest_mc).await.unwrap();
        assert_eq!(guest.request(&guest_mc, "Alex").await, Ok("sent".into()));
        assert_eq!(host.request(&host_mc, "Steve").await, Ok("accepted".into()));
        host.step(&host_mc).await;
        guest.step(&guest_mc).await;
        assert_eq!(host.game_snapshot(None).friends.len(), 1);

        let stranger = "0123456789abcdef0123456789abcdef".to_owned();
        let world = "1234567890123 @ home";
        let invite = SendRequest::checked(Some(vec![ME.into(), stranger.clone()]), false, "invite", "k3Jd9aQ2xP".into(), world, "abacus-ability.us.e4mc.link", "26.3".into(), crate::core::now_secs() as i64 + 3_600, true).unwrap();
        let sent = send_all(&host, &host_mc, &invite).await.unwrap();
        assert_eq!((sent["sent"].as_u64(), sent["failed"].as_u64(), sent["skipped"].as_u64()), (Some(1), Some(1), Some(0)), "{sent}");
        assert_eq!(sent["results"][1], json!({ "to": stranger, "status": "error", "error": "not_friends" }), "never sent to someone who isn't a friend");
        let message_id = sent["results"][0]["messageId"].as_i64().unwrap();
        fake.with(|w| {
            let stored: Vec<&crate::social::fake::FakeMessage> = w.messages.iter().collect();
            assert_eq!(stored.len(), 1, "one message, to the friend only");
            assert!(!stored[0].sensitive, "not blurred: {}", stored[0].body);
            assert!(stored[0].body.starts_with("Join my Minecraft world (26.3) on Flint 1.0.9 or newer, or in Multiplayer: abacus-ability.us.e4mc.link\n"), "{}", stored[0].body);
        });

        // The guest's Join reads it from its own copy (fetched: its chat was never opened).
        let read = checked_invite(&guest, &guest_mc, HOST, message_id).await.unwrap();
        assert_eq!((read.world.as_str(), read.address.as_str(), read.mc.as_str()), (world, "abacus-ability.us.e4mc.link", "26.3"));
        assert_eq!(checked_invite(&guest, &guest_mc, HOST, message_id + 1).await, Err("not_found".into()));
        assert_eq!(checked_invite(&guest, &guest_mc, ME, message_id).await, Err("not_found".into()), "never the player's own message as another's");

        // "all" reaches every friend; then the host closes the world and the same Join answers closed at once.
        let all = SendRequest::checked(None, true, "invite", "second00".into(), "Other", "x.e4mc.link", "26.3".into(), crate::core::now_secs() as i64 + 3_600, false).unwrap();
        assert_eq!(send_all(&host, &host_mc, &all).await.unwrap()["sent"], 1);
        let closed = SendRequest { invite: Invite { kind: Kind::Closed, ..invite.invite.clone() }, to: Recipients::Some(vec![ME.into()]) };
        assert_eq!(send_all(&host, &host_mc, &closed).await.unwrap()["sent"], 1);
        assert_eq!(checked_invite(&guest, &guest_mc, HOST, message_id).await, Err("closed".into()));
        fake.with(|w| assert!(w.messages.iter().all(|m| !m.sensitive && !m.body.contains('@')), "nothing blurred"));
    }

    #[test]
    fn world_names_are_cleaned_as_the_sender_cleans_them() {
        assert_eq!(clean_world("§aSky§rblock"), Some("Skyblock".into()));
        assert_eq!(clean_world("  My\tWorld\n "), Some("MyWorld".into()));
        assert_eq!(clean_world("§"), None);
        assert_eq!(clean_world(&format!("{} x", "a".repeat(47))), Some("a".repeat(47)), "cut at 48, then trimmed");
    }
}
