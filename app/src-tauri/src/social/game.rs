//! Friends in the game: what the game link (`gamelink.rs`) gives a game Flint started, so its Friends screen shows the same
//! friends, requests and chats as the app's Friends page. Everything stays the launcher's: the game asks, Flint answers from
//! its own state ([`Social`]) and runs the same actions the app's page runs. The game never sees a Friends session token.
//!
//! - **Only for the account the game plays as**, and only when that is Flint's active account ([`gate`]): a game playing as
//!   another account gets `account`; a launcher signed out, or on its test identity, answers "signed out".
//! - **Trimmed for the game** ([`view`]): no conversations except the one the game has open (its latest
//!   [`GAME_MESSAGES`]), lists capped, nothing the app keeps for itself (`focus`, `account`). A game's open chat counts as an
//!   open chat for the sync's pacing (and wakes it when it opens).
//! - **At once** ([`app_view`]): every answer carries the state's `revision`; a game that sends it back as `since` with a
//!   `waitMs` is answered as soon as the state differs (a pushed message, a request, a sync), or after the wait (at most
//!   [`MAX_WAIT`]), so it hears of a change within milliseconds instead of at its next poll. A game from before this asks
//!   without `since` and is answered at once, as before.
//! - **Actions** ([`GameAction`], [`act`]): the app page's own, through the same `Social` methods, which check every
//!   argument (names, ids, UUIDs, message length) before anything is sent. Failures answer `Fail::code()`, the codes the
//!   app's page translates; the game translates the same ones.
//! - **Files** (attachments.rs): messages carry their `attachment`; each friend has their `last` message (a preview for
//!   the list); `uploads` lists the files on their way (the app's and the games'), and those that ended in the last 10 s.
//!   `attach` checks a file at once and sends it in the background, `cancelUpload` stops it, `attachment` gives the
//!   game a message's file on this computer (a WebP as a PNG), `saveAttachment` saves it into Downloads and shows it.
use super::attachments::UploadView;
use super::groups::{GroupMember, GroupMessage, GroupSystem, GroupsView};
use super::*;

/// The most friends sent to a game (the server allows 200).
pub const GAME_FRIENDS: usize = 300;
/// The most requests sent each way.
pub const GAME_REQUESTS: usize = 100;
/// The latest messages of the open chat sent with each answer.
pub const GAME_MESSAGES: usize = 50;
/// A page of older messages.
pub const GAME_HISTORY: u32 = 30;
/// The longest a game's `friends` waits for a change.
pub const MAX_WAIT: Duration = Duration::from_secs(25);

/// The characters of the last message a game's list shows.
pub const LAST_PREVIEW: usize = 120;

/// A friend as a game shows them.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GameFriend {
    pub uuid: String,
    pub name: String,
    pub status: String,
    pub in_game: bool,
    pub last_seen: Option<i64>,
    pub pinned: bool,
    pub unread: u32,
    /// The newest message Flint has with them (none: none known yet).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last: Option<GameLast>,
}

/// A conversation's newest message, for the list: its first 120 characters (none when private), and its file's kind.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GameLast {
    pub id: i64,
    /// The player sent it.
    pub mine: bool,
    pub body: String,
    pub sensitive: bool,
    /// The file's kind (image, video, text, schematic, resource_pack), or null.
    pub attachment: Option<String>,
    pub at: Option<i64>,
}

impl GameLast {
    fn of(message: &Message, me: &str) -> Self {
        Self {
            id: message.id,
            mine: message.from == me,
            body: if message.sensitive { String::new() } else { message.body.chars().take(LAST_PREVIEW).collect() },
            sensitive: message.sensitive,
            attachment: message.attachment.as_ref().map(|a| a.kind.clone()),
            at: message.at,
        }
    }
}

/// The chat the game has open.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GameChat {
    pub with: String,
    /// Oldest first.
    pub messages: Vec<Message>,
    /// Flint fetched the latest page of this chat's history (otherwise the game asks for it once).
    pub loaded: bool,
    /// Flint holds older messages than these (the game asks for them with `history`).
    pub more: bool,
}

/// A group as a game's list shows it (groups.rs).
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GameGroup {
    pub id: String,
    pub name: String,
    /// An emoji, `color:#rrggbb`, or empty.
    pub icon: String,
    pub role: String,
    pub muted: bool,
    pub members: Vec<GroupMember>,
    pub unread: u32,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last: Option<GameGroupLast>,
}

/// A group's newest message, for the list.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GameGroupLast {
    pub id: i64,
    pub mine: bool,
    /// The sender's name (none for a system line).
    pub name: Option<String>,
    /// text or system.
    pub kind: String,
    pub body: String,
    pub sensitive: bool,
    pub attachment: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub system: Option<GroupSystem>,
    pub at: Option<i64>,
}

impl GameGroupLast {
    fn of(message: &GroupMessage, me: &str) -> Self {
        Self {
            id: message.id,
            mine: message.from.as_deref() == Some(me),
            name: message.from_name.clone(),
            kind: message.kind.clone(),
            body: if message.sensitive { String::new() } else { message.body.chars().take(LAST_PREVIEW).collect() },
            sensitive: message.sensitive,
            attachment: message.attachment.as_ref().map(|a| a.kind.clone()),
            system: message.system.clone(),
            at: message.at,
        }
    }
}

/// The group chat the game has open.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GameGroupChat {
    pub group: String,
    /// Oldest first.
    pub messages: Vec<GroupMessage>,
    pub loaded: bool,
    pub more: bool,
}

/// What a game's Friends screen shows.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GameFriends {
    pub configured: bool,
    pub phase: Phase,
    /// Signed out because Flint's active account is its test identity (no Minecraft account to prove).
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub test_identity: bool,
    pub me: Option<Me>,
    pub friends: Vec<GameFriend>,
    pub incoming: Vec<FriendRequest>,
    pub outgoing: Vec<FriendRequest>,
    pub offline: bool,
    pub stale: bool,
    pub error: Option<String>,
    pub synced_at: Option<u64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub chat: Option<GameChat>,
    /// Friends typing to the player now.
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub typing: Vec<String>,
    /// Files on their way, and those that ended in the last 10 s.
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub uploads: Vec<UploadView>,
    /// Group chats, when the server has them on (a game from before this ignores them).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub groups: Option<Vec<GameGroup>>,
    /// The group chat the game has open (its `chat` is the group's id).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub group_chat: Option<GameGroupChat>,
    /// The invite meter's revision (groups.rs `invites_rev`): a new one means the meter moved. Friends' `revision`
    /// moves with it, so a game waiting on Friends hears of it at once. Only for the account the game plays as.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub invites_rev: Option<u64>,
    /// Where that account stands: {"count", "tiers": [{"at", "merit", "state"}]} (none: invites off, or not known yet).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub invites: Option<super::groups::InviteSummary>,
}

impl GameFriends {
    fn empty(configured: bool, phase: Phase) -> Self {
        Self {
            configured,
            phase,
            test_identity: false,
            me: None,
            friends: Vec::new(),
            incoming: Vec::new(),
            outgoing: Vec::new(),
            offline: false,
            stale: false,
            error: None,
            synced_at: None,
            chat: None,
            typing: Vec::new(),
            uploads: Vec::new(),
            groups: None,
            group_chat: None,
            invites_rev: None,
            invites: None,
        }
    }

    /// Flint has no Microsoft account active (none, or its test identity).
    pub fn signed_out(configured: bool, test_identity: bool) -> Self {
        Self { test_identity, ..Self::empty(configured, if configured { Phase::SignedOut } else { Phase::Unavailable }) }
    }
}

/// Whether a game playing as `playing` (32 lowercase hex) may have Friends now, given Flint's active account (its UUID in
/// any spelling, and whether it is the test identity).
#[derive(Debug, PartialEq)]
pub enum Gate {
    /// The game plays as Flint's active Microsoft account.
    Ready,
    /// Flint has no account active, or its test identity: Friends is signed out.
    SignedOut { test_identity: bool },
    /// Flint's active account is another one.
    OtherAccount,
}

pub fn gate(active: Option<(&str, bool)>, playing: &str) -> Gate {
    match active {
        None => Gate::SignedOut { test_identity: false },
        Some((uuid, test)) if canonical(uuid).as_deref() == Some(playing) => {
            if test {
                Gate::SignedOut { test_identity: true }
            } else {
                Gate::Ready
            }
        }
        Some(_) => Gate::OtherAccount,
    }
}

/// The snapshot as a game playing as `playing` sees it, with the chat `chat` if it has one open. A snapshot still for
/// another account (Flint switched a moment ago and hasn't synced yet) shows as connecting, never that account's friends.
#[cfg(test)]
pub fn view(snapshot: &Snapshot, playing: &str, chat: Option<&str>) -> GameFriends {
    let lasts: HashMap<String, Message> = snapshot.conversations.iter().filter_map(|(k, c)| c.messages.last().map(|m| (k.clone(), m.clone()))).collect();
    view_with(snapshot, playing, chat, &lasts)
}

/// [`view`] with each friend's newest message given (a game's snapshot carries only its open chat).
pub fn view_with(snapshot: &Snapshot, playing: &str, chat: Option<&str>, lasts: &HashMap<String, Message>) -> GameFriends {
    if snapshot.account.as_deref() != Some(playing) {
        let phase = if !snapshot.configured { Phase::Unavailable } else { Phase::Connecting };
        return GameFriends::empty(snapshot.configured, phase);
    }
    let friends = snapshot
        .friends
        .iter()
        .take(GAME_FRIENDS)
        .map(|f| GameFriend {
            uuid: f.uuid.clone(),
            name: f.name.clone(),
            status: f.status.clone(),
            in_game: f.in_game,
            last_seen: f.last_seen,
            pinned: f.pinned,
            unread: f.unread,
            last: lasts.get(&f.uuid).map(|m| GameLast::of(m, playing)),
        })
        .collect();
    let asked = chat.and_then(canonical);
    let chat = asked.clone().filter(|with| snapshot.friends.iter().any(|f| &f.uuid == with)).map(|with| {
        let conversation = snapshot.conversations.get(&with);
        let all = conversation.map(|c| c.messages.as_slice()).unwrap_or_default();
        let skip = all.len().saturating_sub(GAME_MESSAGES);
        GameChat { messages: all[skip..].to_vec(), loaded: conversation.is_some_and(|c| c.loaded), more: skip > 0, with }
    });
    let groups = snapshot.groups.enabled.then(|| {
        snapshot
            .groups
            .list
            .iter()
            .map(|g| GameGroup {
                id: g.id.clone(),
                name: g.name.clone(),
                icon: g.icon.clone(),
                role: g.role.clone(),
                muted: g.muted,
                members: g.members.clone(),
                unread: g.unread,
                last: g.last.as_ref().map(|m| GameGroupLast::of(m, playing)),
            })
            .collect::<Vec<_>>()
    });
    let group_chat = asked.filter(|id| snapshot.groups.enabled && snapshot.groups.list.iter().any(|g| &g.id == id)).map(|group| {
        let kept = snapshot.groups.chats.get(&group);
        let all = kept.map(|c| c.messages.as_slice()).unwrap_or_default();
        let skip = all.len().saturating_sub(GAME_MESSAGES);
        GameGroupChat { messages: all[skip..].to_vec(), loaded: kept.is_some_and(|c| c.loaded), more: skip > 0, group }
    });
    GameFriends {
        configured: snapshot.configured,
        phase: snapshot.phase,
        test_identity: false,
        me: snapshot.me.clone(),
        friends,
        incoming: snapshot.incoming.iter().take(GAME_REQUESTS).cloned().collect(),
        outgoing: snapshot.outgoing.iter().take(GAME_REQUESTS).cloned().collect(),
        offline: snapshot.offline,
        stale: snapshot.stale,
        error: snapshot.error.clone(),
        synced_at: snapshot.synced_at,
        chat,
        typing: snapshot.typing.clone(),
        uploads: Vec::new(),
        groups,
        group_chat,
        invites_rev: None,
        invites: None,
    }
}

/// What a game asks Friends to do: the app page's own actions (`{"kind": "send", "to": …}`).
#[derive(Deserialize, Debug, Clone, PartialEq)]
#[serde(tag = "kind", rename_all = "camelCase")]
pub enum GameAction {
    /// Retry: signs in now if needed, then syncs.
    Connect,
    Request {
        name: String,
    },
    Respond {
        id: Value,
        accept: bool,
    },
    Cancel {
        id: Value,
    },
    Remove {
        uuid: String,
    },
    Pin {
        uuid: String,
        pinned: bool,
    },
    Send {
        to: String,
        body: String,
        #[serde(default)]
        sensitive: bool,
        /// The game's id for this message, the same on every retry.
        #[serde(default, rename = "clientId")]
        client_id: Option<String>,
    },
    History {
        with: String,
        /// Older than this message id; none: the latest page.
        #[serde(default)]
        before: Option<i64>,
    },
    Read {
        with: String,
        #[serde(rename = "upTo")]
        up_to: i64,
    },
    Settings {
        #[serde(default)]
        status: Option<String>,
        #[serde(default, rename = "allowRequests")]
        allow_requests: Option<bool>,
        /// `friends` or `nobody`: only for a server whose `me` has `lastSeen`.
        #[serde(default, rename = "lastSeen")]
        last_seen: Option<String>,
        /// `everyone`, `friends` or `nobody`: only for a server whose `me` has `gifts`.
        #[serde(default)]
        gifts: Option<String>,
    },
    Search {
        query: String,
    },
    /// The player is typing to `to` (sent only while live, at most every 3 s).
    Typing {
        to: String,
    },
    /// Sends the file at `path` (absolute) to `to`: checked at once (its refusal answers), then uploaded and sent in the
    /// background (`uploads`). `body` may be empty.
    Attach {
        to: String,
        path: String,
        #[serde(default)]
        body: String,
        #[serde(default)]
        sensitive: bool,
        /// The game's id for it (a UUID), the same on a retry.
        #[serde(rename = "clientId")]
        client_id: String,
    },
    /// Stops a file on its way.
    CancelUpload {
        #[serde(rename = "clientId")]
        client_id: String,
    },
    /// A message's file on this computer (downloaded first if needed).
    Attachment {
        id: String,
    },
    /// Saves a message's file into Downloads and shows it in the file manager.
    SaveAttachment {
        id: String,
    },
    /// A message to a group (groups.rs).
    GroupSend {
        group: String,
        body: String,
        #[serde(default)]
        sensitive: bool,
        #[serde(default, rename = "clientId")]
        client_id: Option<String>,
    },
    /// Older messages of a group (none: the latest page).
    GroupHistory {
        group: String,
        #[serde(default)]
        before: Option<i64>,
    },
    GroupRead {
        group: String,
        #[serde(rename = "upTo")]
        up_to: i64,
    },
    /// A file to a group, as `attach`.
    GroupAttach {
        group: String,
        path: String,
        #[serde(default)]
        body: String,
        #[serde(default)]
        sensitive: bool,
        #[serde(rename = "clientId")]
        client_id: String,
    },
    /// The player's invite code, who used it and the rewards (groups.rs `InviteView`).
    Invites,
    /// Takes a reached tier's reward (1, 3 or 5).
    InviteRedeem {
        tier: u32,
    },
}

impl GameAction {
    /// Whether it changes what the app's Friends page shows (the page is told at once).
    pub fn changes_view(&self) -> bool {
        !matches!(
            self,
            GameAction::Search { .. }
                | GameAction::History { before: Some(_), .. }
                | GameAction::GroupHistory { before: Some(_), .. }
                | GameAction::Typing { .. }
                | GameAction::CancelUpload { .. }
                | GameAction::Attachment { .. }
                | GameAction::SaveAttachment { .. }
                | GameAction::Invites
        )
    }

    /// Downloading a file may take longer than an RPC.
    pub fn downloads(&self) -> bool {
        matches!(self, GameAction::Attachment { .. } | GameAction::SaveAttachment { .. })
    }
}

/// Runs one action as the app's page would, and answers what the game needs from it.
pub async fn act(social: &Social, mc: &dyn Minecraft, action: GameAction) -> Result<Value, Fail> {
    Ok(match action {
        GameAction::Connect => {
            social.retry_now();
            let result = social.connect(mc).await;
            social.wake.notify_one();
            match result {
                Ok(()) | Err(Fail::SignedOut | Fail::NotConfigured | Fail::Unavailable | Fail::Offline) => json!({}),
                Err(failure) => return Err(failure),
            }
        }
        GameAction::Request { name } => json!({ "result": social.request(mc, &name).await? }),
        GameAction::Respond { id, accept } => {
            social.respond(mc, &id, accept).await?;
            json!({})
        }
        GameAction::Cancel { id } => {
            social.cancel(mc, &id).await?;
            json!({})
        }
        GameAction::Remove { uuid } => {
            social.remove(mc, &uuid).await?;
            json!({})
        }
        GameAction::Pin { uuid, pinned } => {
            social.pin(mc, &uuid, pinned).await?;
            json!({})
        }
        GameAction::Send { to, body, sensitive, client_id } => json!({ "message": social.send(mc, &to, &body, sensitive, client_id.as_deref()).await? }),
        GameAction::History { with, before } => {
            let messages = social.history(mc, &with, before, Some(GAME_HISTORY)).await?;
            json!({ "complete": messages.len() < GAME_HISTORY as usize, "messages": messages })
        }
        GameAction::Read { with, up_to } => {
            social.read(mc, &with, up_to).await?;
            json!({})
        }
        GameAction::Settings { status, allow_requests, last_seen, gifts } => {
            json!({ "me": social.settings(mc, status.as_deref(), allow_requests, last_seen.as_deref(), gifts.as_deref()).await? })
        }
        GameAction::Search { query } => json!({ "players": social.search(mc, &query).await? }),
        GameAction::Typing { to } => json!({ "sent": social.typing(&to) }),
        GameAction::Attach { to, path, body, sensitive, client_id } => {
            // A Store without the attachment routes yet: `unavailable` at once (nothing is queued).
            social.require_files()?;
            let job = super::attachments::prepare(to, path, body, sensitive, client_id).await?;
            let answer = json!({ "started": true, "name": job.file.name, "size": job.bytes.len(), "kind": job.file.kind });
            social.queue_upload(job)?;
            answer
        }
        GameAction::CancelUpload { client_id } => {
            social.cancel_upload(&client_id.to_ascii_lowercase());
            json!({})
        }
        GameAction::Attachment { id } => social.game_attachment(mc, &id).await?,
        GameAction::SaveAttachment { id } => json!({ "path": social.save_to_downloads(mc, &id).await? }),
        GameAction::GroupSend { group, body, sensitive, client_id } => json!({ "message": social.group_send(mc, &group, &body, sensitive, client_id.as_deref()).await? }),
        GameAction::GroupHistory { group, before } => {
            let messages = social.group_history(mc, &group, before, Some(GAME_HISTORY)).await?;
            json!({ "complete": messages.len() < GAME_HISTORY as usize, "messages": messages })
        }
        GameAction::GroupRead { group, up_to } => {
            social.group_read(mc, &group, up_to).await?;
            json!({})
        }
        GameAction::GroupAttach { group, path, body, sensitive, client_id } => {
            social.require_files()?;
            let job = super::attachments::prepare_group(group, path, body, sensitive, client_id).await?;
            let answer = json!({ "started": true, "name": job.file.name, "size": job.bytes.len(), "kind": job.file.kind });
            social.queue_upload(job)?;
            answer
        }
        // The game has no install mark of its own: the app's Friends page sends it (same_device checks use that).
        GameAction::Invites => json!({ "invites": social.invites(mc, None).await? }),
        GameAction::InviteRedeem { tier } => social.invite_redeem(mc, tier).await?,
    })
}

impl Social {
    /// [`Social::snapshot`] with only `chat`'s conversation (a game asks often; the others aren't copied for it).
    pub fn game_snapshot(&self, chat: Option<&str>) -> Snapshot {
        let chat = chat.and_then(canonical);
        let inner = self.inner.lock().unwrap();
        let now = Instant::now();
        let mut typing: Vec<String> = inner.typing.iter().filter(|(_, until)| **until > now).map(|(uuid, _)| uuid.clone()).collect();
        typing.sort();
        Snapshot {
            configured: self.configured(),
            phase: if self.configured() { inner.phase } else { Phase::Unavailable },
            account: inner.account.as_ref().map(|a| a.uuid.clone()),
            me: inner.me.clone(),
            friends: inner.friends.clone(),
            incoming: inner.incoming.clone(),
            outgoing: inner.outgoing.clone(),
            conversations: chat
                .clone()
                .and_then(|with| inner.conversations.get(&with).map(|c| (with, c.clone())))
                .into_iter()
                .collect(),
            offline: inner.offline,
            error: inner.error.clone(),
            synced_at: inner.synced_at,
            focus: None,
            stale: inner.stale,
            live: self.live_up(),
            typing,
            groups: GroupsView {
                enabled: inner.groups.enabled,
                list: inner.groups.list.clone(),
                chats: chat.as_ref().and_then(|id| inner.groups.chats.get(id).map(|c| (id.clone(), c.clone()))).into_iter().collect(),
            },
        }
    }

    /// The account the state is for now.
    pub fn account(&self) -> Option<String> {
        self.inner.lock().unwrap().account.as_ref().map(|a| a.uuid.clone())
    }

    /// The game's answer for `playing` with its open chat, as of now, with the revision it is (read first: a change
    /// between the two makes the game ask again, never miss one).
    pub fn game_answer(&self, playing: &str, chat: Option<&str>) -> (GameFriends, u64) {
        let revision = self.revision();
        let snapshot = self.game_snapshot(chat);
        let mut answer = view_with(&snapshot, playing, chat, &self.last_messages());
        if snapshot.account.as_deref() == Some(playing) {
            answer.uploads = self.upload_views();
            answer.invites_rev = Some(self.invites_rev());
            answer.invites = self.invite_summary();
        }
        (answer, revision)
    }

    /// Each conversation's newest message (one copy each).
    pub fn last_messages(&self) -> HashMap<String, Message> {
        let inner = self.inner.lock().unwrap();
        inner.conversations.iter().filter_map(|(k, c)| c.messages.last().map(|m| (k.clone(), m.clone()))).collect()
    }
}

// ---------- in the app ----------

fn app_gate(state: &AppState, playing: &str) -> Gate {
    let active = crate::auth::active_account(state);
    gate(active.as_ref().map(|a| (a.uuid.as_str(), a.is_offline())), playing)
}

/// The `friends` answer for a game playing as `playing` (32 lowercase hex), with its open chat. With `wait` (the revision
/// the game has, and how long it may wait), answered once the state differs from that revision, or after the wait.
pub async fn app_view(app: &AppHandle, playing: &str, chat: Option<&str>, wait: Option<(u64, Duration)>) -> CmdResult<Value> {
    let state = app.state::<AppState>();
    let social = &state.social;
    let gate = app_gate(&state, playing);
    if gate == Gate::OtherAccount {
        return Err("account".into());
    }
    if gate == Gate::Ready {
        let switched = social.account().as_deref() != Some(playing);
        // An open chat in the game counts as one in the app; a switch is followed at once.
        if social.game_chat(chat) || switched {
            social.wake.notify_one();
        }
    }
    if let Some((since, wait)) = wait {
        social.changed_since(since, wait.min(MAX_WAIT)).await;
    }
    // Looked at again: the account may have changed while it waited.
    let (view, revision) = match app_gate(&state, playing) {
        Gate::OtherAccount => return Err("account".into()),
        Gate::SignedOut { test_identity } => (GameFriends::signed_out(social.configured(), test_identity), social.revision()),
        Gate::Ready => social.game_answer(playing, chat),
    };
    let mut answer = serde_json::to_value(view).map_err(|_| "internal error".to_owned())?;
    answer["revision"] = json!(revision);
    Ok(answer)
}

/// Runs a game's action for `playing`, as the app's page runs it; the page is told what changed.
pub async fn app_act(app: &AppHandle, playing: &str, action: GameAction) -> CmdResult<Value> {
    let state = app.state::<AppState>();
    match app_gate(&state, playing) {
        Gate::OtherAccount => return Err("account".into()),
        Gate::SignedOut { .. } => return Err(Fail::SignedOut.code()),
        Gate::Ready => {}
    }
    let changes = action.changes_view();
    let answer = act(&state.social, &interactive(app), action).await.map_err(|f| f.code())?;
    if changes {
        publish(app, &state.social);
    }
    Ok(answer)
}
