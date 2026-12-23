//! Group chats and invites (groups.rs) against the fake server in `fake_groups.rs`: three launchers, the RPCs, the Store's
//! routes with the live hub, files, the game's view, and invite rewards.
use super::fake::{dashed, Fake, KEY};
use super::groups::*;
use super::live::{LiveTiming, Out};
use super::*;
use crate::core::{build_clients, TestDir};
use std::path::Path;
use std::sync::Arc;

const STEVE: &str = "8667ba71b85a4004af54457a9734eed7";
const ALEX: &str = "ec561538f3fd461daff5086b22154bce";
const KAI: &str = "1f0e2d3c4b5a49788766554433221100";
const NOOR: &str = "a1b2c3d4e5f60718293a4b5c6d7e8f90";
const CLIENT: &str = "4b1d2f9c-1e2a-4c3b-8d4e-5f6a7b8c9d0e";

struct Mc {
    who: Identity,
    token: String,
}

impl Minecraft for Mc {
    fn account(&self) -> Option<Identity> {
        Some(self.who.clone())
    }
    fn access_token<'a>(&'a self, _uuid: &'a str) -> TokenFuture<'a> {
        let token = self.token.clone();
        Box::pin(async move { Some(token) })
    }
}

#[derive(Default)]
struct Recorder {
    events: Mutex<Vec<SocialEvent>>,
}

impl Out for Recorder {
    fn event(&self, event: &SocialEvent) {
        self.events.lock().unwrap().push(event.clone());
    }
    fn update(&self, _snapshot: &Snapshot) {}
}

impl Recorder {
    fn group_messages(&self) -> Vec<String> {
        self.events.lock().unwrap().iter().filter_map(|e| if let SocialEvent::GroupMessage { message, .. } = e { Some(message.body.clone()) } else { None }).collect()
    }
}

const FAST: LiveTiming = LiveTiming {
    connect: Duration::from_secs(2),
    ready: Duration::from_secs(2),
    ping: Duration::from_millis(300),
    pong: Duration::from_millis(300),
    first_retry: Duration::from_millis(50),
    max_retry: Duration::from_millis(400),
    missing_retry: Duration::from_secs(5),
    refused_retry: Duration::from_secs(10),
    busy_retry: Duration::from_millis(600),
    down_retry: Duration::from_millis(400),
    jitter: false,
};

struct Player {
    social: Arc<Social>,
    mc: Arc<Mc>,
    out: Arc<Recorder>,
    tasks: Vec<tokio::task::JoinHandle<()>>,
}

impl Drop for Player {
    fn drop(&mut self) {
        for task in &self.tasks {
            task.abort();
        }
    }
}

impl Player {
    fn new(fake: &Fake, uuid: &str, name: &str, store: bool) -> Self {
        fake.with(|w| w.add_mojang_account(&format!("mc-{name}"), uuid, name));
        let mut endpoints = Endpoints::new(&fake.url(), KEY).expect("a local project is usable");
        endpoints.mojang = Url::parse(&fake.url()).unwrap();
        let mut social = Social::new(build_clients().0, Some(endpoints));
        social.pacing = Pacing { min_gap: Duration::ZERO, resign_gap: Duration::ZERO };
        if store {
            social = social.with_store(fake.store());
        }
        let mc = Mc { who: Identity { uuid: uuid.into(), name: name.into() }, token: format!("mc-{name}") };
        Self { social: Arc::new(social), mc: Arc::new(mc), out: Arc::default(), tasks: Vec::new() }
    }

    async fn step(&self) -> Step {
        self.social.step(&*self.mc).await
    }

    fn start(&mut self) {
        let (social, mc, out) = (self.social.clone(), self.mc.clone(), self.out.clone());
        self.tasks.push(tokio::spawn(async move { run_sync(&social, &*mc, &*out).await }));
        let (social, out) = (self.social.clone(), self.out.clone());
        self.tasks.push(tokio::spawn(async move { live::run(&social, FAST, &*out).await }));
    }

    fn groups(&self) -> GroupsView {
        self.social.snapshot().groups
    }

    fn group(&self, id: &str) -> Group {
        self.social.group(id).expect("the group is kept")
    }
}

fn befriend(fake: &Fake, a: &str, b: &str) {
    let key = if a < b { (a.to_owned(), b.to_owned()) } else { (b.to_owned(), a.to_owned()) };
    fake.with(|w| w.friendships.insert(key, (0, Default::default())));
}

/// Steve, Alex and Kai (each signed in once), Steve friends with both; Noor signed in, nobody's friend.
async fn crew(store: bool) -> (Fake, Player, Player, Player, Player) {
    let fake = Fake::start().await;
    let (steve, alex, kai, noor) = (Player::new(&fake, STEVE, "Steve", store), Player::new(&fake, ALEX, "Alex", store), Player::new(&fake, KAI, "Kai", store), Player::new(&fake, NOOR, "Noor", store));
    for p in [&steve, &alex, &kai, &noor] {
        p.step().await;
    }
    befriend(&fake, STEVE, ALEX);
    befriend(&fake, STEVE, KAI);
    for p in [&steve, &alex, &kai] {
        p.step().await;
    }
    (fake, steve, alex, kai, noor)
}

async fn until(what: &str, mut check: impl FnMut() -> bool) {
    let started = Instant::now();
    while !check() {
        assert!(started.elapsed() < Duration::from_secs(5), "timed out waiting for {what}");
        tokio::time::sleep(Duration::from_millis(5)).await;
    }
}

#[test]
fn names_icons_and_codes_are_checked_as_the_server_checks_them() {
    assert_eq!(clean_group_name("  Night   crew \n"), Some("Night crew".into()));
    assert_eq!(clean_group_name("   "), None);
    assert_eq!(clean_group_name(&"x".repeat(33)), None);
    assert_eq!(clean_group_name(&"é".repeat(32)), Some("é".repeat(32)));
    assert_eq!(clean_icon("color:#FF8800"), Some("color:#ff8800".into()));
    assert_eq!(clean_icon("color:#ff88"), None);
    assert_eq!(clean_icon("🔥"), Some("🔥".into()));
    assert_eq!(clean_icon("👨‍👩‍👧"), Some("👨‍👩‍👧".into()));
    assert_eq!(clean_icon("A"), None, "plain letters aren't an icon");
    assert_eq!(clean_icon("🔥🔥🔥🔥🔥🔥🔥🔥🔥"), None, "nine is too many");
    assert_eq!(clean_code("abcd2345"), Some("ABCD2345".into()));
    assert_eq!(clean_code("https://flintclient.com/invite/ABCD2345/"), Some("ABCD2345".into()));
    assert_eq!(clean_code("ABCD-2345"), Some("ABCD2345".into()));
    assert_eq!(clean_code("ABCD1345"), None, "1 isn't in the alphabet");
    assert_eq!(clean_code("ABC"), None);
}

#[test]
fn a_group_from_the_server_is_read_carefully() {
    let value = json!({ "id": dashed(KAI), "name": " Crew\n", "icon": "javascript:alert(1)", "role": "boss", "muted": true, "unread": 5000,
                        "members": [{ "uuid": dashed(STEVE), "name": "Steve", "role": "owner", "read_up_to": 9 }, { "uuid": "nope", "name": "x" }],
                        "last": { "id": 4, "group": dashed(KAI), "kind": "system", "body": "", "system": { "event": "created", "by": dashed(STEVE), "uuids": [dashed(ALEX)], "names": ["Alex"] } } });
    let group = parse_group(&value).expect("a group");
    assert_eq!((group.id.as_str(), group.name.as_str(), group.icon.as_str(), group.role.as_str(), group.unread), (KAI, "Crew", "", "member", 999));
    assert_eq!(group.members.len(), 1, "a member without a UUID is left out");
    let last = group.last.unwrap();
    assert_eq!((last.kind.as_str(), last.system.as_ref().unwrap().event.as_str(), last.system.as_ref().unwrap().uuids.clone()), ("system", "created", vec![ALEX.to_owned()]));
    assert!(parse_group(&json!({ "id": dashed(KAI), "name": "" })).is_none());
    assert!(parse_group_message(&json!({ "id": 1, "group": dashed(KAI), "kind": "system", "body": "" })).is_none(), "a system line says what happened");
    assert!(parse_group_message(&json!({ "id": 1, "group": dashed(KAI), "from": dashed(ALEX) })).is_none(), "text needs a body");
    // Live frames.
    let frame = json!({ "type": "group_read", "group": dashed(KAI), "by": dashed(ALEX), "up_to": "12" }).to_string();
    assert_eq!(live::parse_event(&frame), Some(live::LiveEvent::GroupRead { group: KAI.into(), by: ALEX.into(), up_to: 12 }));
    let frame = json!({ "type": "group_gone", "id": dashed(KAI) }).to_string();
    assert_eq!(live::parse_event(&frame), Some(live::LiveEvent::GroupGone { id: KAI.into() }));
    assert_eq!(live::parse_event(&json!({ "type": "group", "group": null }).to_string()), None);
}

#[tokio::test]
async fn groups_stay_hidden_until_the_server_has_them_on() {
    let fake = Fake::start().await;
    let steve = Player::new(&fake, STEVE, "Steve", false);
    fake.with(|w| w.groups_missing = true);
    steve.step().await;
    assert_eq!(steve.social.snapshot().phase, Phase::Ready);
    assert!(!steve.groups().enabled, "no functions: off");
    // Asked again only after 10 minutes, not at every step.
    fake.with(|w| w.groups_missing = false);
    steve.step().await;
    assert_eq!(fake.with(|w| w.calls("flint_group_list")), 1);
    assert!(!steve.groups().enabled);
    // The switch off: off too.
    fake.with(|w| w.groups_off = true);
    let result = steve.social.refresh_groups(&*steve.mc).await;
    assert_eq!(result, Ok(Vec::new()));
    assert!(!steve.groups().enabled);
    assert_eq!(steve.social.create_group(&*steve.mc, "Crew", &[ALEX.into(), KAI.into()], None).await, Err(Fail::Refused("disabled".into())));
    fake.with(|w| w.groups_off = false);
    steve.social.refresh_groups(&*steve.mc).await.unwrap();
    let groups = steve.groups();
    assert!(groups.enabled);
    assert!(groups.list.is_empty());
    // The window's view carries the switch.
    let window = serde_json::to_value(steve.social.snapshot().window_view()).unwrap();
    assert_eq!(window["groups"], json!({ "enabled": true, "list": [], "chats": {} }));
}

#[tokio::test]
async fn a_group_is_made_with_friends_and_everyone_reads_it_over_the_rpcs() {
    let (fake, steve, alex, kai, _noor) = crew(false).await;
    let mc = &*steve.mc;
    // Checks before anything is sent: two friends at least, a name, an icon the server takes.
    assert_eq!(steve.social.create_group(mc, "Crew", &[ALEX.into()], None).await, Err(Fail::Refused("too_few".into())));
    assert_eq!(steve.social.create_group(mc, "Crew", &[ALEX.into(), ALEX.into(), STEVE.into()], None).await, Err(Fail::Refused("too_few".into())), "repeats and the player don't count");
    assert_eq!(steve.social.create_group(mc, "   ", &[ALEX.into(), KAI.into()], None).await, Err(Fail::Refused("invalid".into())));
    assert_eq!(steve.social.create_group(mc, "Crew", &[ALEX.into(), KAI.into()], Some("x")).await, Err(Fail::Refused("invalid".into())));
    // Only friends.
    assert_eq!(steve.social.create_group(mc, "Crew", &[ALEX.into(), NOOR.into()], None).await, Err(Fail::Refused("not_friends".into())));

    let group = steve.social.create_group(mc, "Night crew", &[dashed(ALEX), KAI.into()], Some("🔥")).await.unwrap();
    assert_eq!((group.name.as_str(), group.icon.as_str(), group.role.as_str(), group.members.len()), ("Night crew", "🔥", "owner", 3));
    assert_eq!(group.members[0].uuid, STEVE, "the owner first");
    let chat = &steve.groups().chats[&group.id];
    assert_eq!(chat.messages.len(), 1);
    assert_eq!(chat.messages[0].system.as_ref().unwrap().event, "created");

    // Alex's list has it: a new group isn't news, and a system line isn't unread.
    assert!(alex.social.refresh_groups(&*alex.mc).await.unwrap().is_empty());
    let seen = alex.group(&group.id);
    assert_eq!((seen.role.as_str(), seen.unread), ("member", 0));

    // Steve writes; Alex's next list finds it (a poll: no socket here), as news.
    let sent = steve.social.group_send(mc, &group.id, "  gg everyone  ", false, Some(CLIENT)).await.unwrap();
    assert_eq!((sent.body.as_str(), sent.client_id.as_deref(), sent.from.as_deref()), ("gg everyone", Some(CLIENT), Some(STEVE)));
    // The same id again answers the same message.
    let again = steve.social.group_send(mc, &group.id, "gg everyone", false, Some(CLIENT)).await.unwrap();
    assert_eq!(again.id, sent.id);
    let events = alex.social.refresh_groups(&*alex.mc).await.unwrap();
    assert!(matches!(&events[..], [SocialEvent::GroupMessage { group: g, title, name, message }] if g == &group.id && title == "Night crew" && name == "Steve" && message.body == "gg everyone"), "{events:?}");
    assert_eq!(alex.group(&group.id).unread, 1);
    // Opening it: the latest page, then read.
    let page = alex.social.group_history(&*alex.mc, &group.id, None, None).await.unwrap();
    assert_eq!(page.iter().map(|m| m.kind.as_str()).collect::<Vec<_>>(), ["system", "text"]);
    assert!(alex.groups().chats[&group.id].loaded);
    alex.social.group_read(&*alex.mc, &group.id, sent.id).await.unwrap();
    assert_eq!(alex.group(&group.id).unread, 0);

    // Kai mutes it: still listed and counted, never announced.
    kai.step().await;
    let muted = kai.social.mute_group(&*kai.mc, &group.id, true).await.unwrap();
    assert!(muted.muted);
    steve.social.group_send(mc, &group.id, "kai?", false, None).await.unwrap();
    let events = kai.social.refresh_groups(&*kai.mc).await.unwrap();
    assert!(events.is_empty(), "{events:?}");
    assert_eq!(kai.group(&group.id).unread, 2, "both of Steve's messages");

    // Renaming is the owner's and admins'; a member is refused.
    assert_eq!(alex.social.update_group(&*alex.mc, &group.id, Some("Mine"), None).await, Err(Fail::Refused("forbidden".into())));
    let renamed = steve.social.update_group(mc, &group.id, Some("Day crew"), Some("color:#22AA88")).await.unwrap();
    assert_eq!((renamed.name.as_str(), renamed.icon.as_str()), ("Day crew", "color:#22aa88"));
    // Kai leaves: gone from Kai's list; Steve hands nothing on (Steve stays owner).
    kai.social.leave_group(&*kai.mc, &group.id).await.unwrap();
    assert!(kai.groups().list.is_empty());
    steve.social.refresh_groups(mc).await.unwrap();
    assert_eq!(steve.group(&group.id).members.len(), 2);
    assert_eq!(fake.with(|w| w.count("store group_send ok")), 0, "no Store: the RPCs");
}

#[tokio::test]
async fn everyone_in_a_group_hears_at_once_through_the_store() {
    let (fake, mut steve, mut alex, mut kai, _noor) = crew(true).await;
    for p in [&mut steve, &mut alex, &mut kai] {
        p.start();
    }
    until("all three live", || steve.social.live_up() && alex.social.live_up() && kai.social.live_up()).await;
    until("groups listed", || steve.groups().enabled && alex.groups().enabled && kai.groups().enabled).await;

    let group = steve.social.create_group(&*steve.mc, "Squad", &[ALEX.into(), KAI.into()], None).await.unwrap();
    assert_eq!(fake.with(|w| w.count("store group_create ok")), 1, "through the Store");
    until("Alex and Kai have the group", || alex.social.group(&group.id).is_some() && kai.social.group(&group.id).is_some()).await;

    let sent = steve.social.group_send(&*steve.mc, &group.id, "first!", false, None).await.unwrap();
    until("Alex is told", || alex.out.group_messages() == ["first!"]).await;
    until("Kai is told", || kai.out.group_messages() == ["first!"]).await;
    assert!(steve.out.group_messages().is_empty(), "not the sender");
    assert_eq!(alex.group(&group.id).unread, 1);
    assert_eq!(alex.groups().chats[&group.id].messages.last().map(|m| m.id), Some(sent.id));
    assert_eq!(alex.groups().chats[&group.id].messages.last().and_then(|m| m.client_id.clone()), None, "only the sender gets the client id");

    // Alex reads: Alex's count is 0 everywhere, Steve sees how far Alex read.
    alex.social.group_read(&*alex.mc, &group.id, sent.id).await.unwrap();
    until("Steve sees the read", || steve.group(&group.id).members.iter().any(|m| m.uuid == ALEX && m.read_up_to == sent.id)).await;
    assert_eq!(alex.group(&group.id).unread, 0);

    // Steve deletes it: gone for everyone.
    steve.social.delete_group_message(&*steve.mc, sent.id).await.unwrap();
    until("gone for Kai", || kai.groups().chats.get(&group.id).is_none_or(|c| c.messages.iter().all(|m| m.id != sent.id))).await;

    // Steve removes Kai: Kai's list loses it, Alex sees two members.
    steve.social.remove_from_group(&*steve.mc, &group.id, KAI).await.unwrap();
    until("Kai is out", || kai.social.group(&group.id).is_none()).await;
    until("Alex sees two", || alex.group(&group.id).members.len() == 2).await;
    // Making Alex an admin: Alex hears it.
    steve.social.set_group_role(&*steve.mc, &group.id, ALEX, "admin").await.unwrap();
    until("Alex is an admin", || alex.group(&group.id).role == "admin").await;
}

#[tokio::test]
async fn a_store_without_group_routes_leaves_the_friend_routes_on() {
    let (fake, steve, _alex, _kai, _noor) = crew(true).await;
    fake.with(|w| w.store_groups_missing = true);
    steve.social.refresh_groups(&*steve.mc).await.unwrap();
    let group = steve.social.create_group(&*steve.mc, "Squad", &[ALEX.into(), KAI.into()], None).await.unwrap();
    assert_eq!(fake.with(|w| (w.count("store group_create 404"), w.count("flint_group_create ok"))), (1, 1), "the RPC directly");
    steve.social.send(&*steve.mc, ALEX, "still through the Store", false, None).await.unwrap();
    assert_eq!(fake.with(|w| w.count("store message_send ok")), 1, "the friends routes stay on");
    assert!(steve.social.group(&group.id).is_some());
}

#[tokio::test]
async fn a_file_goes_to_a_group_and_every_member_can_open_it() {
    let (_fake, steve, alex, _kai, noor) = crew(true).await;
    let dir = TestDir::new();
    for (who, p) in [("steve", &steve), ("alex", &alex), ("noor", &noor)] {
        p.social.set_files(attachments::Files { cache: dir.0.join(format!("{who}-cache")), downloads: None, reveal: None });
    }
    steve.social.refresh_groups(&*steve.mc).await.unwrap();
    let group = steve.social.create_group(&*steve.mc, "Builds", &[ALEX.into(), KAI.into()], None).await.unwrap();
    let path = dir.0.join("base.txt");
    std::fs::write(&path, b"a base at 120 64 -300\n").unwrap();
    let job = attachments::prepare_group_upload(&group.id, path.to_str().unwrap(), "coords", false, CLIENT).unwrap();
    assert!(job.group);
    let message = steve.social.send_group_file(&*steve.mc, job).await.unwrap();
    let file = message.attachment.clone().expect("the message has its file");
    assert_eq!((message.body.as_str(), file.kind.as_str()), ("coords", "text"));
    let views = steve.social.upload_views();
    assert_eq!(views.last().map(|v| (v.group, v.message_id)), Some((true, Some(message.id))));
    // Alex, a member, opens it; Noor, not one, can't.
    alex.social.refresh_groups(&*alex.mc).await.unwrap();
    alex.social.group_history(&*alex.mc, &group.id, None, None).await.unwrap();
    let (opened, _) = alex.social.attachment_file(&*alex.mc, &file.id).await.unwrap();
    assert_eq!(std::fs::read(Path::new(&opened)).unwrap(), b"a base at 120 64 -300\n");
    assert!(noor.social.attachment_file(&*noor.mc, &file.id).await.is_err());
}

#[tokio::test]
async fn a_game_sees_groups_and_writes_in_them() {
    let (_fake, steve, alex, _kai, _noor) = crew(false).await;
    // Off: a game sees no groups at all (and a game from before them sees nothing new).
    steve.social.refresh_groups(&*steve.mc).await.unwrap();
    let group = steve.social.create_group(&*steve.mc, "Squad", &[ALEX.into(), KAI.into()], Some("⚔️")).await.unwrap();
    let action: game::GameAction = serde_json::from_value(json!({ "kind": "groupSend", "group": group.id, "body": "from the game", "clientId": CLIENT })).unwrap();
    let answer = game::act(&steve.social, &*steve.mc, action).await.unwrap();
    assert_eq!(answer["message"]["body"], "from the game");
    let (view, _) = steve.social.game_answer(STEVE, Some(&group.id));
    let groups = view.groups.expect("groups on");
    assert_eq!((groups[0].name.as_str(), groups[0].icon.as_str(), groups[0].members.len()), ("Squad", "⚔️", 3));
    assert_eq!(groups[0].last.as_ref().map(|l| (l.mine, l.body.as_str())), Some((true, "from the game")));
    let chat = view.group_chat.expect("the open group's chat");
    assert_eq!(chat.messages.last().map(|m| m.body.as_str()), Some("from the game"));
    assert!(view.chat.is_none(), "a group isn't a friend's chat");
    let json = serde_json::to_value(&chat).unwrap();
    assert_eq!(json["group"], json!(group.id));
    // History and read from the game.
    alex.social.refresh_groups(&*alex.mc).await.unwrap();
    let action: game::GameAction = serde_json::from_value(json!({ "kind": "groupHistory", "group": group.id })).unwrap();
    let answer = game::act(&alex.social, &*alex.mc, action).await.unwrap();
    assert_eq!(answer["messages"].as_array().map(|m| m.len()), Some(2));
    let last = answer["messages"][1]["id"].as_i64().unwrap();
    let action: game::GameAction = serde_json::from_value(json!({ "kind": "groupRead", "group": group.id, "upTo": last })).unwrap();
    game::act(&alex.social, &*alex.mc, action).await.unwrap();
    assert_eq!(alex.group(&group.id).unread, 0);
    // Off at the server: nothing of groups in the game's answer.
    let off = Snapshot { account: Some(STEVE.into()), configured: true, ..Default::default() };
    let view = game::view(&off, STEVE, None);
    assert!(serde_json::to_value(&view).unwrap().get("groups").is_none());
}

#[tokio::test]
async fn invites_count_friends_who_play_an_hour_and_pay_each_tier_once() {
    let (fake, steve, alex, kai, noor) = crew(false).await;
    let dir = TestDir::new();
    let mark = device_mark(&dir.0.join("steve")).unwrap();
    assert_eq!(mark.len(), 64);
    assert_eq!(device_mark(&dir.0.join("steve")), Some(mark.clone()), "the same install, the same mark");
    assert_ne!(device_mark(&dir.0.join("alex")), Some(mark.clone()));

    // Off: the view says so (the card stays hidden), and a code can't be used.
    let view = steve.social.invites(&*steve.mc, Some(&mark)).await.unwrap();
    assert!(!view.enabled);
    assert_eq!(view.code.len(), 8);
    assert_eq!(view.link, format!("https://flintclient.com/invite/{}", view.code));
    assert_eq!(alex.social.invite_claim(&*alex.mc, &view.code, None).await, Err(Fail::Refused("disabled".into())));

    fake.with(|w| w.invites_on = true);
    assert_eq!(alex.social.invite_claim(&*alex.mc, "nope", None).await, Err(Fail::Refused("invalid_code".into())), "checked here");
    assert_eq!(steve.social.invite_claim(&*steve.mc, &view.code, None).await, Err(Fail::Refused("own_code".into())));
    let claimed = alex.social.invite_claim(&*alex.mc, &format!("https://flintclient.com/invite/{}", view.code.to_lowercase()), None).await.unwrap();
    assert_eq!(claimed, json!({ "counts": true, "reason": null, "inviter": "Steve" }));
    // Kai on Steve's computer: recorded, not counted.
    let claimed = kai.social.invite_claim(&*kai.mc, &view.code, Some(&mark)).await.unwrap();
    assert_eq!(claimed["counts"], false);
    assert_eq!(claimed["reason"], "same_device");
    noor.social.invite_claim(&*noor.mc, &view.code, None).await.unwrap();

    let view = steve.social.invites(&*steve.mc, Some(&mark)).await.unwrap();
    assert!(view.enabled);
    assert_eq!(view.counted, 0, "nobody has played an hour");
    assert_eq!(view.tiers.iter().map(|t| (t.tier, t.merit, t.state.as_str())).collect::<Vec<_>>(), [(1, 100, "locked"), (3, 350, "locked"), (5, 550, "locked")]);
    assert_eq!(view.tiers[1].cosmetic.as_ref().map(|c| c.name.as_str()), Some("Invite Cape"));
    assert_eq!(steve.social.invite_redeem(&*steve.mc, 1).await, Err(Fail::Refused("locked".into())));
    fake.with(|w| {
        w.invite_played(ALEX, 3600);
        w.invite_played(KAI, 7200);
        w.invite_played(NOOR, 1800);
    });
    let view = steve.social.invites(&*steve.mc, None).await.unwrap();
    assert_eq!(view.counted, 1);
    let states: Vec<(&str, &str)> = view.invited.iter().map(|i| (i.name.as_str(), i.state.as_str())).collect();
    assert!(states.contains(&("Alex", "counted")) && states.contains(&("Kai", "not_counted")) && states.contains(&("Noor", "playing")), "{states:?}");
    assert_eq!(view.tiers[0].state, "ready");
    assert_eq!(steve.social.invite_redeem(&*steve.mc, 1).await, Ok(json!({ "tier": 1, "merit": 100, "cosmetic": null })));
    assert_eq!(steve.social.invite_redeem(&*steve.mc, 1).await, Err(Fail::Refused("already_claimed".into())));
    assert_eq!(steve.social.invite_redeem(&*steve.mc, 2).await, Err(Fail::Refused("invalid".into())));
    assert_eq!(steve.social.invites(&*steve.mc, None).await.unwrap().tiers[0].state, "claimed");
    assert_eq!(alex.social.invites(&*alex.mc, None).await.unwrap().invited_by.as_deref(), Some("Steve"));
}

#[test]
fn an_invite_push_is_read_carefully() {
    let frame = json!({ "type": "invite", "uuid": dashed(ALEX), "name": "Alex", "state": "counted", "count": 1,
                        "tiers": [{ "at": 3, "merit": 350, "state": "locked" }, { "at": 1, "merit": 100, "state": "ready" }, { "at": 1, "merit": 9, "state": "ready" },
                                  { "at": 2, "merit": 1, "state": "ready" }, { "at": 5, "merit": 550, "state": "spent" }] })
    .to_string();
    let Some(live::LiveEvent::Invite(news)) = live::parse_event(&frame) else { panic!("an invite") };
    assert_eq!((news.uuid.as_str(), news.name.as_str(), news.state.as_str()), (ALEX, "Alex", "counted"));
    let summary = news.summary.expect("a summary");
    assert_eq!(summary.count, 1);
    let steps: Vec<(u32, u64, &str)> = summary.tiers.iter().map(|t| (t.at, t.merit, t.state.as_str())).collect();
    // In order, each step once, only 1 / 3 / 5, an unknown state read as locked.
    assert_eq!(steps, [(1, 100, "ready"), (3, 350, "locked")]);
    let frame = json!({ "type": "invite", "uuid": dashed(ALEX), "name": "Alex", "state": "counted", "count": 1,
                        "tiers": [{ "at": 1, "merit": 100, "state": "ready" }, { "at": 3, "merit": 350, "state": "locked" }, { "at": 5, "merit": 550, "state": "nope" }] })
    .to_string();
    let Some(live::LiveEvent::Invite(news)) = live::parse_event(&frame) else { panic!("an invite") };
    assert_eq!(news.summary.unwrap().tiers[2].state, "locked");
    // Without a count: the news alone. An unknown state or a bad player: not an invite push.
    let Some(live::LiveEvent::Invite(news)) = live::parse_event(&json!({ "type": "invite", "uuid": dashed(ALEX), "name": "Alex", "state": "joined" }).to_string()) else { panic!() };
    assert_eq!(news.summary, None);
    assert_eq!(live::parse_event(&json!({ "type": "invite", "uuid": dashed(ALEX), "name": "Alex", "state": "won" }).to_string()), None);
    assert_eq!(live::parse_event(&json!({ "type": "invite", "uuid": "x", "name": "Alex", "state": "joined" }).to_string()), None);
}

/// The inviter's card and a game's meter: 0 → 1 → 3 friends who count, each pushed through the Store's hub as it happens,
/// with no refresh; a game holding a `friends` wait hears of each step at once, with `invitesRev` and `invites`.
#[tokio::test]
async fn invite_changes_reach_the_inviter_and_a_waiting_game_at_once() {
    let (fake, mut steve, alex, kai, noor) = crew(true).await;
    fake.with(|w| w.invites_on = true);
    let code = steve.social.invites(&*steve.mc, None).await.unwrap().code;
    steve.start();
    until("Steve's socket", || steve.social.live_up()).await;
    let summary = |p: &Player| p.social.invite_summary();
    let counts = |p: &Player| summary(p).map(|s| s.count);
    let steps = |p: &Player| summary(p).map(|s| s.tiers.iter().map(|t| (t.at, t.merit, t.state.clone())).collect::<Vec<_>>()).unwrap_or_default();
    let news = |p: &Player| -> Vec<(String, String, Option<u32>)> {
        p.out.events.lock().unwrap().iter().filter_map(|e| if let SocialEvent::Invite { name, state, count, .. } = e { Some((name.clone(), state.clone(), *count)) } else { None }).collect()
    };
    assert_eq!(counts(&steve), Some(0));

    // A game waiting on Steve's Friends, as the in-game meter does.
    // Like the game: wait on Friends' revision; on each answer, a new invitesRev is the meter moving, else wait again.
    let waiting = |steve: &Player| {
        let (view, revision) = steve.social.game_answer(STEVE, None);
        let had = view.invites_rev.expect("Steve's own game gets invitesRev");
        let social = steve.social.clone();
        let task = tokio::spawn(async move {
            let started = Instant::now();
            let mut revision = revision;
            loop {
                social.changed_since(revision, Duration::from_secs(20)).await;
                let (view, now) = social.game_answer(STEVE, None);
                if view.invites_rev != Some(had) || started.elapsed() > Duration::from_secs(5) {
                    return (started.elapsed(), view);
                }
                revision = now;
            }
        });
        (had, task)
    };

    // 0: Alex enters Steve's code (through the Store): Steve hears "joined" at once; the count stays 0.
    let (rev, game) = waiting(&steve);
    alex.social.invite_claim(&*alex.mc, &code, None).await.unwrap();
    let (waited, view) = game.await.unwrap();
    assert!(waited < Duration::from_secs(1), "{waited:?}");
    assert!(view.invites_rev.unwrap() > rev, "joined moves the meter's revision");
    assert_eq!(news(&steve), [("Alex".to_owned(), "joined".to_owned(), Some(0))]);
    kai.social.invite_claim(&*kai.mc, &code, None).await.unwrap();
    noor.social.invite_claim(&*noor.mc, &code, None).await.unwrap();
    until("Kai and Noor joined", || news(&steve).len() == 3).await;

    // Playtime alone: the card hears it (minutes to go), the meter's revision stays.
    let rev = steve.social.invites_rev();
    fake.with(|w| w.invite_played(NOOR, 1800));
    until("Noor's progress", || news(&steve).len() == 4).await;
    assert_eq!(news(&steve)[3], ("Noor".to_owned(), "progress".to_owned(), Some(0)));
    assert_eq!(steve.social.invites_rev(), rev, "progress only: the meter didn't move");

    // 1: Alex plays an hour.
    let (rev, game) = waiting(&steve);
    fake.with(|w| w.invite_played(ALEX, 3600));
    let (waited, view) = game.await.unwrap();
    assert!(waited < Duration::from_secs(1), "{waited:?}");
    assert!(view.invites_rev.unwrap() > rev);
    let meter = view.invites.clone().expect("the summary in the game's answer");
    assert_eq!(meter.count, 1);
    assert_eq!(serde_json::to_value(&meter).unwrap(), json!({ "count": 1, "tiers": [
        { "at": 1, "merit": 100, "state": "ready" }, { "at": 3, "merit": 350, "state": "locked" }, { "at": 5, "merit": 550, "state": "locked" }] }));
    let answer = serde_json::to_value(&view).unwrap();
    assert!(answer["invitesRev"].is_u64() && answer["invites"]["count"] == 1, "{answer}");

    // 3: Kai and Noor play theirs.
    fake.with(|w| {
        w.invite_played(KAI, 3600);
        w.invite_played(NOOR, 1800);
    });
    until("three count", || counts(&steve) == Some(3)).await;
    assert_eq!(steps(&steve), [(1, 100, "ready".to_owned()), (3, 350, "ready".to_owned()), (5, 550, "locked".to_owned())]);
    let counted: Vec<Option<u32>> = news(&steve).into_iter().filter(|(_, s, _)| s == "counted").map(|(_, _, c)| c).collect();
    assert_eq!(counted, [Some(1), Some(2), Some(3)]);

    // Taking a step's reward: claimed at once, the meter moves.
    let rev = steve.social.invites_rev();
    steve.social.invite_redeem(&*steve.mc, 1).await.unwrap();
    assert_eq!(steps(&steve)[0].2, "claimed");
    assert!(steve.social.invites_rev() > rev);
    // Another account's game never sees Steve's meter.
    let (other, _) = steve.social.game_answer(ALEX, None);
    assert_eq!((other.invites_rev, other.invites), (None, None));
}
