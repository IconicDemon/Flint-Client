//! Chat files (attachments.rs): the checks, then uploads, sends and downloads against the fake Store in `fake.rs`.
use super::attachments::*;
use super::fake::{dashed, Fake};
use super::tests::{social, TestMinecraft, ALEX, STEVE};
use super::*;
use crate::core::TestDir;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Arc;

const CLIENT: &str = "4b1d2f9c-1e2a-4c3b-8d4e-5f6a7b8c9d0e";
const OTHER: &str = "0c8f8c2e-6b0e-4d0e-9f43-0f6f3d8f6a11";

// ---------- files to check ----------

fn png(w: u32, h: u32) -> Vec<u8> {
    let mut out = Vec::new();
    {
        let mut encoder = png::Encoder::new(&mut out, w, h);
        encoder.set_color(png::ColorType::Rgba);
        encoder.set_depth(png::BitDepth::Eight);
        let mut writer = encoder.write_header().unwrap();
        writer.write_image_data(&vec![200u8; (w * h * 4) as usize]).unwrap();
    }
    out
}

fn webp(w: u32, h: u32) -> Vec<u8> {
    let mut out = Vec::new();
    image_webp::WebPEncoder::new(&mut out).encode(&vec![90u8; (w * h * 4) as usize], w, h, image_webp::ColorType::Rgba8).unwrap();
    out
}

fn gzip(data: &[u8]) -> Vec<u8> {
    let mut encoder = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::default());
    encoder.write_all(data).unwrap();
    encoder.finish().unwrap()
}

fn zip_of(entries: &[&str]) -> Vec<u8> {
    let mut writer = zip::ZipWriter::new(std::io::Cursor::new(Vec::new()));
    for name in entries {
        writer.start_file(*name, zip::write::SimpleFileOptions::default()).unwrap();
        writer.write_all(b"{\"pack\":{\"pack_format\":34,\"description\":\"x\"}}").unwrap();
    }
    writer.finish().unwrap().into_inner()
}

/// An MP4's top level: `ftyp`, `moov`, `mdat` (sizes that add up to the file).
fn mp4() -> Vec<u8> {
    let mut bytes = vec![0, 0, 0, 20];
    bytes.extend_from_slice(b"ftypisom\0\0\x02\0isom");
    bytes.extend_from_slice(&[0, 0, 0, 8]);
    bytes.extend_from_slice(b"moov");
    bytes.extend_from_slice(&[0, 0, 0, 16]);
    bytes.extend_from_slice(b"mdat");
    bytes.extend_from_slice(&[7; 8]);
    bytes
}

fn kind(name: &str, bytes: &[u8]) -> Result<(&'static str, &'static str), &'static str> {
    check_bytes(name, bytes).map(|v| (v.kind, v.mime))
}

#[test]
fn files_are_judged_by_their_content_as_the_server_judges_them() {
    // Pictures and video by their magic bytes, whatever they are called.
    assert_eq!(kind("shot.png", &png(2, 2)), Ok(("image", "image/png")));
    assert_eq!(kind("photo.jpg", &[0xFF, 0xD8, 0xFF, 0xE0, 1, 2, 3]), Ok(("image", "image/jpeg")));
    assert_eq!(kind("wave.gif", b"GIF89a....."), Ok(("image", "image/gif")));
    assert_eq!(kind("pic.webp", &webp(2, 2)), Ok(("image", "image/webp")));
    assert_eq!(kind("clip.mp4", &mp4()), Ok(("video", "video/mp4")));
    // MP4 as the server walks it: ftyp first, a moov, boxes that add up to the file.
    let mut no_moov = mp4();
    no_moov[24..28].copy_from_slice(b"free");
    assert_eq!(kind("clip.mp4", &no_moov), Err("blocked_type"), "no moov");
    let mut extra = mp4();
    extra.extend_from_slice(&[1, 2, 3]);
    assert_eq!(kind("clip.mp4", &extra), Err("blocked_type"), "bytes past the last box");
    assert_eq!(kind("clip.mp4", &mp4()[..40]), Err("blocked_type"), "a box cut short");
    let mut to_end = mp4();
    to_end[28..32].copy_from_slice(&[0, 0, 0, 0]);
    to_end.extend_from_slice(&[9; 100]);
    assert_eq!(kind("clip.mp4", &to_end), Ok(("video", "video/mp4")), "a last box of size 0 runs to the end");
    let mut large = mp4();
    large.splice(28..44, [0, 0, 0, 1].iter().chain(b"mdat").chain(&24u64.to_be_bytes()).chain(&[7; 8]).copied());
    assert_eq!(kind("clip.mp4", &large), Ok(("video", "video/mp4")), "a 64-bit box size");
    assert_eq!(kind("notes.txt", &png(1, 1)), Ok(("image", "image/png")), "content, not the name");

    // Text: UTF-8 without NUL, only as .txt or .log.
    assert_eq!(kind("latest.log", "[12:00] Done (3.2s)! For help, type \"help\" 😀".as_bytes()), Ok(("text", "text/plain")));
    assert_eq!(kind("notes.TXT", b"hello"), Ok(("text", "text/plain")));
    assert_eq!(kind("notes.txt", b"hel\0lo"), Err("blocked_type"), "a NUL byte");
    assert_eq!(kind("notes.txt", &[0x66, 0xFF, 0xFE]), Err("blocked_type"), "not UTF-8");
    assert_eq!(kind("notes.md", b"hello"), Err("blocked_type"), "text by another name");

    // Schematics: gzip holding an NBT compound; .mcstructure is NBT itself.
    for name in ["build.litematic", "house.schem", "old.schematic", "piece.nbt"] {
        assert_eq!(kind(name, &gzip(&[0x0A, 0, 4, b'r', b'o', b'o', b't'])), Ok(("schematic", "application/octet-stream")), "{name}");
    }
    assert_eq!(kind("build.litematic", &gzip(b"not nbt")), Err("blocked_type"));
    assert_eq!(kind("build.litematic", &[0x0A, 0, 0]), Err("blocked_type"), "not gzip");
    assert_eq!(kind("tower.mcstructure", &[0x0A, 0, 0, 0]), Ok(("schematic", "application/octet-stream")));
    assert_eq!(kind("tower.mcstructure", &[0x0B, 0, 0, 0]), Err("blocked_type"));

    // Resource packs: pack.mcmeta at the root and no code anywhere.
    assert_eq!(kind("Faithful.zip", &zip_of(&["pack.mcmeta", "pack.png", "assets/minecraft/textures/block/stone.png"])), Ok(("resource_pack", "application/zip")));
    assert_eq!(kind("pack.zip", &zip_of(&["assets/minecraft/textures/block/stone.png"])), Err("blocked_type"), "no pack.mcmeta");
    assert_eq!(kind("pack.zip", &zip_of(&["inner/pack.mcmeta"])), Err("blocked_type"), "pack.mcmeta not at the root");
    for code in ["a/B.class", "libs/x.jar", "run.EXE", "x.dll", "go.bat", "go.cmd", "go.ps1", "go.sh", "go.vbs", "go.scr"] {
        assert_eq!(kind("pack.zip", &zip_of(&["pack.mcmeta", code])), Err("blocked_type"), "{code}");
    }
    assert_eq!(kind("pack.zip", &zip_of(&["pack.mcmeta", "META-INF/MANIFEST.MF"])), Err("blocked_type"), "a renamed jar");
    assert_eq!(kind("pack.zip", b"PK\x03\x04 broken"), Err("blocked_type"));

    // Programs and scripts by name, at once; anything else is refused too.
    for name in ["setup.exe", "a.msi", "x.bat", "x.cmd", "x.ps1", "x.sh", "x.vbs", "x.scr", "x.dll", "x.app", "x.dmg", "x.apk", "mod.jar", "MOD.JAR"] {
        assert_eq!(kind(name, &png(1, 1)), Err("blocked_type"), "{name}");
        assert!(blocked_name(name));
    }
    assert_eq!(kind("doc.pdf", b"%PDF-1.7"), Err("blocked_type"));
    assert_eq!(kind("noext", b"hello"), Err("blocked_type"));
    assert_eq!(kind("empty.txt", b""), Err("empty"));
    let mut big = png(1, 1);
    big.resize(MAX_FILE as usize + 1, 0);
    assert_eq!(kind("big.png", &big), Err("too_large"));
    big.truncate(MAX_FILE as usize);
    assert_eq!(kind("big.png", &big), Ok(("image", "image/png")), "exactly 5 MB is allowed");
}

#[test]
fn a_file_on_disk_is_checked_by_name_size_and_content_and_read_once() {
    let dir = TestDir::new();
    let write = |name: &str, bytes: &[u8]| {
        let path = dir.0.join(name);
        std::fs::write(&path, bytes).unwrap();
        path
    };
    let (ok, bytes) = check_path(&write("shot.png", &png(4, 4)));
    assert_eq!((ok.kind.as_deref(), ok.mime.as_deref(), ok.error.as_deref()), (Some("image"), Some("image/png"), None));
    assert_eq!(ok.size, Some(bytes.as_ref().unwrap().len() as u64));
    assert_eq!(ok.name, "shot.png");

    let big = dir.0.join("big.png");
    std::fs::File::create(&big).unwrap().set_len(MAX_FILE + 1).unwrap();
    let (too_big, none) = check_path(&big);
    assert_eq!((too_big.error.as_deref(), too_big.size), (Some("too_large"), Some(MAX_FILE + 1)));
    assert!(none.is_none());

    assert_eq!(check_path(&write("tool.exe", b"MZ")).0.error.as_deref(), Some("blocked_type"));
    assert_eq!(check_path(&dir.0.join("missing.png")).0.error.as_deref(), Some("unreadable"));
    assert_eq!(check_path(&dir.0).0.error.as_deref(), Some("unreadable"), "a folder");
    assert_eq!(check_path(Path::new("shot.png")).0.error.as_deref(), Some("unreadable"), "only absolute paths");
    assert_eq!(check_path(&write("empty.txt", b"")).0.error.as_deref(), Some("empty"));

    let json = serde_json::to_value(&ok).unwrap();
    assert_eq!(json["type"], "image/png");
    assert!(json.get("error").is_none());
    let json = serde_json::to_value(&too_big).unwrap();
    assert!(json.get("kind").is_none() && json.get("type").is_none());
}

#[test]
fn names_and_attachments_from_the_server_are_cleaned() {
    assert_eq!(clean_name("  ../../evil\\name?.png  ").as_deref(), Some("....evilname.png"));
    assert_eq!(clean_name("a\u{0}b\u{7}c.txt").as_deref(), Some("abc.txt"));
    assert_eq!(clean_name("...").as_deref(), None);
    assert_eq!(clean_name(&"x".repeat(300)).unwrap().chars().count(), 100);
    assert_eq!(safe_file_name("con.txt"), "_con.txt");
    assert_eq!(safe_file_name("COM1"), "_COM1");
    assert_eq!(safe_file_name("console.txt"), "console.txt");
    assert_eq!(safe_file_name(""), "file");
    assert_eq!(percent_encode("café 😀.png"), "caf%C3%A9%20%F0%9F%98%80.png");
    assert_eq!(super::fake::percent_decode(&percent_encode("my build (2).litematic")), "my build (2).litematic");

    let id = "5d8a8b1e-3f0c-4b6a-9b1c-2d3e4f5a6b7c";
    let parsed = parse_attachment(&json!({ "id": id.to_uppercase(), "name": "a/b.png", "kind": "image", "type": "IMAGE/PNG", "size": 1234, "width": 64, "height": 0, "deleted": false })).unwrap();
    assert_eq!(parsed, Attachment { id: id.into(), name: "ab.png".into(), kind: "image".into(), mime: "image/png".into(), size: 1234, width: Some(64), height: None, deleted: false });
    let json = serde_json::to_value(&parsed).unwrap();
    assert_eq!(json, json!({ "id": id, "name": "ab.png", "kind": "image", "type": "image/png", "size": 1234, "width": 64, "height": null, "deleted": false }));
    assert!(parse_attachment(&json!({ "id": "../x", "kind": "image" })).is_none(), "an id that isn't a UUID never names a file");
    assert!(parse_attachment(&json!({ "id": id, "kind": "Image!" })).is_none());
    assert!(parse_attachment(&Value::Null).is_none());
    assert_eq!(parse_attachment(&json!({ "id": id, "kind": "model_3d" })).unwrap().kind, "model_3d", "a newer kind is kept, shown as a file");
    assert_eq!(parse_attachment(&json!({ "id": id, "kind": "text", "type": "text/plain; charset=utf-8" })).unwrap().mime, "text/plain; charset=utf-8");

    // A message with a file may have no text; one without either is no message.
    let base = json!({ "id": 7, "from": STEVE, "to": ALEX, "at": 1_700_000_000, "attachment": { "id": id, "name": "a.png", "kind": "image", "type": "image/png", "size": 5 } });
    let message = parse_message(&base).unwrap();
    assert_eq!(message.body, "");
    assert_eq!(message.attachment.as_ref().unwrap().id, id);
    let mut plain = base.clone();
    plain["attachment"] = Value::Null;
    assert!(parse_message(&plain).is_none(), "no text and no file");
    plain["body"] = json!("hi 👋");
    let plain = parse_message(&plain).unwrap();
    let json = serde_json::to_value(&plain).unwrap();
    assert!(json.get("attachment").is_none(), "omitted when there is none: {json}");
    assert_eq!(serde_json::to_value(&message).unwrap()["attachment"]["type"], "image/png");
}

#[test]
fn store_answers_map_to_the_contracts_codes() {
    let no = |code: &str| json!({ "ok": false, "error": code });
    assert_eq!(store_failure(201, &json!({ "ok": true })), Ok(()));
    for (status, code) in [(413, "too_large"), (415, "blocked_type"), (429, "rate_limited"), (403, "not_friends"), (503, "storage_error"), (404, "attachment_not_found"), (403, "link_expired")] {
        assert_eq!(store_failure(status, &no(code)), Err(Fail::Refused(code.into())), "{code}");
    }
    assert_eq!(store_failure(401, &no("unauthorized")), Err(Fail::Expired), "signed in again");
    // Without a body: by status.
    assert_eq!(store_failure(413, &Value::Null), Err(Fail::Refused("too_large".into())));
    assert_eq!(store_failure(415, &Value::Null), Err(Fail::Refused("blocked_type".into())));
    assert_eq!(store_failure(429, &Value::Null), Err(Fail::Refused("rate_limited".into())));
    assert_eq!(store_failure(503, &Value::Null), Err(Fail::Refused("storage_error".into())));
    assert_eq!(store_failure(401, &Value::Null), Err(Fail::Expired));
    // No such route yet (a Store without attachments): 404, 405 or 501, whatever page or code comes with it, unless it is
    // one of the contract's own codes.
    for status in [404, 405, 501] {
        assert_eq!(store_failure(status, &Value::Null), Err(Fail::Unavailable), "{status}");
        assert_eq!(store_failure(status, &no("not_found")), Err(Fail::Unavailable), "{status} not_found");
        assert_eq!(store_failure(status, &json!("<html>Not Found</html>")), Err(Fail::Unavailable), "{status} page");
    }
    assert_eq!(store_failure(404, &no("attachment_not_found")), Err(Fail::Refused("attachment_not_found".into())), "a real 404 of the routes");
    assert_eq!(store_failure(500, &Value::Null), Err(Fail::Offline));
    assert_eq!(store_failure(502, &Value::Null), Err(Fail::Offline));
    assert_eq!(store_failure(200, &json!({})), Err(Fail::Invalid));
}

#[test]
fn saving_never_overwrites_and_the_cache_drops_the_oldest_first() {
    let dir = TestDir::new();
    let bytes = b"abc";
    let out = dir.0.join("Downloads");
    assert_eq!(write_unique(bytes, &out, "build.litematic").unwrap(), out.join("build.litematic"));
    assert_eq!(write_unique(bytes, &out, "build.litematic").unwrap(), out.join("build (1).litematic"));
    assert_eq!(write_unique(bytes, &out, "build.litematic").unwrap(), out.join("build (2).litematic"));
    assert_eq!(write_unique(bytes, &out, "README").unwrap(), out.join("README"));
    assert_eq!(write_unique(bytes, &out, "README").unwrap(), out.join("README (1)"));
    assert_eq!(std::fs::read(out.join("README (1)")).unwrap(), bytes);

    let cache = dir.0.join("files");
    let project = cache.join("project");
    std::fs::create_dir_all(&project).unwrap();
    let now = std::time::SystemTime::now();
    for (i, name) in ["old", "mid", "new"].iter().enumerate() {
        let path = project.join(name);
        std::fs::write(&path, vec![0u8; 100]).unwrap();
        std::fs::File::options().write(true).open(&path).unwrap().set_modified(now - Duration::from_secs(300 - i as u64 * 100)).unwrap();
    }
    evict(&cache, 250, &project.join("old"));
    assert!(project.join("old").exists(), "the one just written stays");
    assert!(!project.join("mid").exists(), "the oldest other goes first");
    assert!(project.join("new").exists());
    evict(&cache, 1000, &project.join("new"));
    assert!(project.join("old").exists(), "under the limit nothing goes");
}

// ---------- against the fake Store ----------

struct FileRig {
    fake: Fake,
    steve: Social,
    steve_mc: TestMinecraft,
    alex: Social,
    alex_mc: TestMinecraft,
    dir: TestDir,
    events: Arc<Mutex<Vec<UploadView>>>,
    revealed: Arc<Mutex<Vec<PathBuf>>>,
}

impl FileRig {
    fn write(&self, name: &str, bytes: &[u8]) -> String {
        let path = self.dir.0.join("picked").join(name);
        std::fs::create_dir_all(path.parent().unwrap()).unwrap();
        std::fs::write(&path, bytes).unwrap();
        path.display().to_string()
    }

    fn events(&self) -> Vec<UploadView> {
        self.events.lock().unwrap().clone()
    }

    fn log(&self, line: &str) -> usize {
        self.fake.with(|w| w.count(line))
    }

    async fn send(&self, name: &str, bytes: &[u8], body: &str, client_id: &str) -> Result<Message, Fail> {
        let job = prepare_upload(ALEX, &self.write(name, bytes), body, false, client_id)?;
        self.steve.send_file(&self.steve_mc, job).await
    }
}

/// Steve and Alex, friends, each with the fake as their Store, their own cache and Downloads.
async fn rig() -> FileRig {
    let fake = Fake::start().await;
    fake.with(|w| {
        w.add_mojang_account("mc-token-steve", STEVE, "Steve");
        w.add_mojang_account("mc-token-alex", ALEX, "Alex");
    });
    let dir = TestDir::new();
    let events = Arc::new(Mutex::new(Vec::new()));
    let revealed = Arc::new(Mutex::new(Vec::new()));
    let make = |who: &str| {
        let social = social(&fake).with_store(fake.store());
        let revealed = revealed.clone();
        social.set_files(Files {
            cache: dir.0.join(format!("{who}-cache")),
            downloads: Some(dir.0.join(format!("{who}-downloads"))),
            reveal: Some(Arc::new(move |path: &Path| revealed.lock().unwrap().push(path.to_owned()))),
        });
        social
    };
    let steve = make("steve");
    let alex = make("alex");
    let sink = events.clone();
    steve.set_upload_out(move |view| sink.lock().unwrap().push(view.clone()));
    let rig = FileRig { steve, alex, steve_mc: TestMinecraft::new(STEVE, "Steve"), alex_mc: TestMinecraft::new(ALEX, "Alex"), fake, dir, events, revealed };
    rig.steve.step(&rig.steve_mc).await;
    rig.alex.step(&rig.alex_mc).await;
    rig.steve.request(&rig.steve_mc, "alex").await.unwrap();
    rig.alex.step(&rig.alex_mc).await;
    let id = rig.alex.snapshot().incoming[0].id.clone();
    rig.alex.respond(&rig.alex_mc, &id, true).await.unwrap();
    rig.steve.step(&rig.steve_mc).await;
    rig.alex.step(&rig.alex_mc).await;
    rig
}

#[tokio::test]
async fn a_picture_is_uploaded_with_progress_sent_and_fetched_by_the_friend() {
    let rig = rig().await;
    let picture = png(2, 3);
    let message = rig.send("café 😀.png", &picture, "  look 👀  ", CLIENT).await.unwrap();
    let attachment = message.attachment.clone().expect("the message has its file");
    assert_eq!((attachment.kind.as_str(), attachment.mime.as_str(), attachment.size, attachment.width, attachment.height), ("image", "image/png", picture.len() as u64, Some(2), Some(3)));
    assert_eq!(attachment.name, "café 😀.png");
    assert_eq!(message.body, "look 👀");
    assert_eq!(message.client_id.as_deref(), Some(CLIENT));
    rig.fake.with(|w| assert_eq!(w.uploads_seen, vec![("café 😀.png".to_owned(), picture.len())], "the name percent-encoded, the length sent"));

    // Progress: uploading, then sending, then done with the message; never more often than every 100 ms.
    let events = rig.events();
    assert_eq!(events.first().map(|e| e.state), Some(UploadState::Uploading));
    assert!(events.iter().any(|e| e.state == UploadState::Sending));
    let last = events.last().unwrap();
    assert_eq!((last.state, last.message_id, last.sent, last.size, last.error.clone()), (UploadState::Done, Some(message.id), last.size, picture.len() as u64, None));
    assert_eq!(last.to, ALEX);
    let json = serde_json::to_value(last).unwrap();
    assert_eq!(json, json!({ "clientId": CLIENT, "to": ALEX, "name": "café 😀.png", "size": picture.len(), "sent": picture.len(), "state": "done", "error": null, "messageId": message.id }));

    // Steve's own chat has it; Alex's sync brings it, and Alex fetches it.
    assert_eq!(rig.steve.snapshot().conversations[ALEX].messages.last().unwrap().attachment.as_ref(), Some(&attachment));
    rig.alex.step(&rig.alex_mc).await;
    let shown = rig.alex.snapshot().conversations[STEVE].messages.last().unwrap().clone();
    assert_eq!(shown.attachment.as_ref(), Some(&attachment));
    let (file, _) = rig.alex.attachment_file(&rig.alex_mc, &attachment.id).await.unwrap();
    assert_eq!(std::fs::read(&file).unwrap(), picture);
    assert!(file.starts_with(rig.dir.0.join("alex-cache")), "{}", file.display());
    assert_eq!(file.file_name().unwrap().to_str(), Some(attachment.id.as_str()));
    // Again: from the cache, without a new link.
    rig.alex.attachment_file(&rig.alex_mc, &attachment.id).await.unwrap();
    assert_eq!((rig.log("link ok"), rig.log("file ok")), (1, 1));
    // The sender can fetch it too.
    assert_eq!(std::fs::read(rig.steve.attachment_file(&rig.steve_mc, &attachment.id).await.unwrap().0).unwrap(), picture);
}

#[tokio::test]
async fn a_file_alone_is_a_message_and_an_empty_message_still_is_not() {
    let rig = rig().await;
    let message = rig.send("latest.log", b"[main/INFO]: Loading", "", CLIENT).await.unwrap();
    assert_eq!((message.body.as_str(), message.attachment.unwrap().kind.as_str()), ("", "text"));
    assert_eq!(rig.steve.send(&rig.steve_mc, ALEX, "   ", false, None).await, Err(Fail::Refused("empty".into())));
    assert_eq!(
        prepare_upload(ALEX, &rig.write("x.txt", b"x"), &"😀".repeat(MAX_BODY + 1), false, OTHER).err(),
        Some(Fail::Refused("too_long".into())),
        "1000 code points with a file too"
    );
    assert!(prepare_upload(ALEX, &rig.write("y.txt", b"y"), &"😀".repeat(MAX_BODY), false, OTHER).is_ok(), "1000 emoji are 1000 code points");
}

#[tokio::test]
async fn refusals_come_back_with_the_contracts_codes() {
    let rig = rig().await;
    let picture = png(1, 1);
    // Refused here, before anything is sent.
    for (name, bytes, code) in [("tool.exe", b"MZ".to_vec(), "blocked_type"), ("doc.pdf", b"%PDF".to_vec(), "blocked_type"), ("empty.png", Vec::new(), "empty")] {
        assert_eq!(prepare_upload(ALEX, &rig.write(name, &bytes), "", false, CLIENT).err(), Some(Fail::Refused(code.into())), "{name}");
    }
    assert_eq!(prepare_upload(ALEX, "relative.png", "", false, CLIENT).err(), Some(Fail::Refused("unreadable".into())));
    assert_eq!(prepare_upload("nobody", &rig.write("a.png", &picture), "", false, CLIENT).err(), Some(Fail::Refused("not_friends".into())));
    assert_eq!(prepare_upload(ALEX, &rig.write("a.png", &picture), "", false, "not-a-uuid").err(), Some(Fail::Refused("invalid".into())));
    assert_eq!(rig.log("upload ok") + rig.fake.with(|w| w.uploads_seen.len()), 0);

    // Refused by the Store.
    let stranger = prepare_upload("0123456789abcdef0123456789abcdef", &rig.write("a.png", &picture), "", false, CLIENT).unwrap();
    assert_eq!(rig.steve.send_file(&rig.steve_mc, stranger).await, Err(Fail::Refused("not_friends".into())));
    assert_eq!(rig.events().last().map(|e| (e.state, e.error.clone())), Some((UploadState::Failed, Some("not_friends".into()))));
    rig.fake.with(|w| w.attach_limited = true);
    assert_eq!(rig.send("a.png", &picture, "", OTHER).await, Err(Fail::Refused("rate_limited".into())));
    rig.fake.with(|w| (w.attach_limited, w.attach_down) = (false, true));
    assert_eq!(rig.send("a.png", &picture, "", "11111111-2222-4333-8444-555555555555").await, Err(Fail::Refused("storage_error".into())));
    rig.fake.with(|w| (w.attach_down, w.attach_missing) = (false, true));
    assert_eq!(rig.send("a.png", &picture, "", "21111111-2222-4333-8444-555555555555").await, Err(Fail::Unavailable), "a Store without the routes yet");
    assert_eq!(Fail::Unavailable.code(), "unavailable");
    assert!(rig.steve.snapshot().conversations.get(ALEX).is_none_or(|c| c.messages.is_empty()), "nothing was sent");
}

#[tokio::test]
async fn a_store_without_the_routes_turns_files_off_for_a_while_without_retrying() {
    use super::game::{act, GameAction};
    let rig = rig().await;
    let picture = png(1, 1);
    assert!(rig.steve.files_available(), "on until a send finds out");
    rig.fake.with(|w| w.attach_missing = true);
    assert_eq!(rig.send("a.png", &picture, "hi", CLIENT).await, Err(Fail::Unavailable));
    assert_eq!(rig.log("attachments 404"), 1, "asked once");
    assert!(!rig.steve.files_available(), "the app hides its attach button");
    assert_eq!(rig.events().last().map(|e| (e.state, e.error.clone())), Some((UploadState::Failed, Some("unavailable".into()))));

    // Sends answer at once now, without asking the Store again (no loop, nothing new to show).
    let events = rig.events().len();
    assert_eq!(rig.send("b.png", &picture, "", OTHER).await, Err(Fail::Unavailable));
    let attach = GameAction::Attach { to: dashed(ALEX), path: rig.write("c.png", &picture), body: String::new(), sensitive: false, client_id: "31111111-2222-4333-8444-555555555555".into() };
    assert_eq!(act(&rig.steve, &rig.steve_mc, attach).await, Err(Fail::Unavailable), "a game is told at once too");
    assert_eq!(rig.steve.upload_views().iter().filter(|u| u.client_id != CLIENT).count(), 0, "nothing queued");
    assert_eq!(rig.log("attachments 404"), 1, "still asked only once");
    assert_eq!(rig.events().len(), events, "no progress events");
    assert!(UNAVAILABLE_FOR >= Duration::from_secs(60), "asks again later, not in a loop");

    // Text still goes.
    rig.steve.send(&rig.steve_mc, ALEX, "text still works 👍", false, None).await.unwrap();
}

#[tokio::test]
async fn a_session_the_store_refuses_is_signed_in_again_once() {
    let rig = rig().await;
    rig.fake.with(|w| w.expire_sessions());
    let message = rig.send("a.png", &png(1, 1), "", CLIENT).await.unwrap();
    assert!(message.attachment.is_some());
    assert_eq!((rig.log("upload unauthorized"), rig.log("upload ok")), (1, 1));
}

#[tokio::test]
async fn cancel_stops_an_upload_on_its_way() {
    let rig = rig().await;
    rig.fake.with(|w| w.http_delay_ms = 3000);
    let job = prepare_upload(ALEX, &rig.write("a.png", &png(8, 8)), "", false, CLIENT).unwrap();
    let (result, stopped) = tokio::join!(rig.steve.send_file(&rig.steve_mc, job), async {
        tokio::time::sleep(Duration::from_millis(300)).await;
        rig.steve.cancel_upload(CLIENT)
    });
    assert!(stopped);
    assert_eq!(result, Err(Fail::Refused("cancelled".into())));
    assert_eq!(rig.events().last().map(|e| (e.state, e.error.clone())), Some((UploadState::Failed, Some("cancelled".into()))));
    assert!(!rig.steve.cancel_upload(CLIENT), "nothing left to stop");
    assert!(!rig.steve.cancel_upload(OTHER));
}

#[tokio::test]
async fn a_retry_after_the_message_failed_sends_the_file_already_uploaded() {
    let rig = rig().await;
    rig.fake.with(|w| w.limited.insert("flint_message_send".into()));
    assert_eq!(rig.send("a.png", &png(1, 1), "first", CLIENT).await, Err(Fail::Refused("rate_limited".into())));
    assert_eq!(rig.log("upload ok"), 1, "the upload went through");
    rig.fake.with(|w| w.limited.clear());
    let message = rig.send("a.png", &png(1, 1), "first", CLIENT).await.unwrap();
    assert!(message.attachment.is_some());
    assert_eq!(rig.log("upload ok"), 1, "not uploaded twice");
    // The same id again answers the message already stored.
    let again = rig.send("a.png", &png(1, 1), "first", CLIENT).await.unwrap();
    assert_eq!(again.id, message.id);
    rig.fake.with(|w| assert_eq!(w.messages.iter().filter(|m| m.attachment.is_some()).count(), 1));
}

#[tokio::test]
async fn a_link_that_ran_out_is_asked_again_once_and_a_gone_file_says_so() {
    let rig = rig().await;
    let picture = png(3, 3);
    let id = rig.send("a.png", &picture, "", CLIENT).await.unwrap().attachment.unwrap().id;
    rig.alex.step(&rig.alex_mc).await;
    rig.fake.with(|w| w.expire_links = 1);
    assert_eq!(std::fs::read(rig.alex.attachment_file(&rig.alex_mc, &id).await.unwrap().0).unwrap(), picture);
    assert_eq!((rig.log("file link_expired"), rig.log("link ok")), (1, 2));

    // Twice in a row: the second answer stands.
    let other = rig.send("b.png", &png(2, 2), "", OTHER).await.unwrap().attachment.unwrap().id;
    rig.alex.step(&rig.alex_mc).await;
    rig.fake.with(|w| w.expire_links = 2);
    assert_eq!(rig.alex.attachment_file(&rig.alex_mc, &other).await.err(), Some(Fail::Refused("link_expired".into())));

    // Unknown, not a file id, or deleted: not found, and nothing is asked.
    let links = rig.log("link ok") + rig.log("link attachment_not_found");
    for unknown in ["5d8a8b1e-3f0c-4b6a-9b1c-2d3e4f5a6b7c", "../../etc/passwd", ""] {
        assert_eq!(rig.alex.attachment_file(&rig.alex_mc, unknown).await.err(), Some(Fail::Refused("attachment_not_found".into())), "{unknown}");
    }
    rig.fake.with(|w| w.attachments.get_mut(&other).unwrap().deleted = true);
    rig.alex.history(&rig.alex_mc, STEVE, None, None).await.unwrap();
    assert!(rig.alex.known_attachment(&other).unwrap().deleted);
    assert_eq!(rig.alex.attachment_file(&rig.alex_mc, &other).await.err(), Some(Fail::Refused("attachment_not_found".into())));
    assert_eq!(rig.log("link ok") + rig.log("link attachment_not_found"), links);
}

// ---------- in the game ----------

#[tokio::test]
async fn a_game_sends_files_in_the_background_and_opens_and_saves_them() {
    use super::game::{act, view, GameAction};
    let rig = rig().await;
    let schematic = gzip(&[0x0A, 0, 0, 0]);
    let path = rig.write("tower.litematic", &schematic);
    let attach = |path: &str, client_id: &str| GameAction::Attach { to: dashed(ALEX), path: path.into(), body: String::new(), sensitive: false, client_id: client_id.into() };

    // Checked at once, sent in the background.
    let started = act(&rig.steve, &rig.steve_mc, attach(&path, CLIENT)).await.unwrap();
    assert_eq!(started, json!({ "started": true, "name": "tower.litematic", "size": schematic.len(), "kind": "schematic" }));
    let (queued, _) = rig.steve.game_answer(STEVE, None);
    assert_eq!(queued.uploads.iter().map(|u| (u.client_id.as_str(), u.state, u.sent)).collect::<Vec<_>>(), [(CLIENT, UploadState::Uploading, 0)]);
    assert_eq!(act(&rig.steve, &rig.steve_mc, attach(&path, CLIENT)).await, Err(Fail::Refused("busy".into())), "the same id while on its way");
    for (name, bytes, code) in [("x.exe", b"MZ".to_vec(), "blocked_type"), ("e.txt", Vec::new(), "empty")] {
        assert_eq!(act(&rig.steve, &rig.steve_mc, attach(&rig.write(name, &bytes), OTHER)).await, Err(Fail::Refused(code.into())), "{name}");
    }
    let sent = rig.steve.send_queued(&rig.steve_mc).await;
    let message = sent[0].clone().unwrap();
    let (done, _) = rig.steve.game_answer(STEVE, None);
    assert_eq!(done.uploads.iter().map(|u| (u.state, u.message_id)).collect::<Vec<_>>(), [(UploadState::Done, Some(message.id))]);
    let json = serde_json::to_value(&done).unwrap();
    assert_eq!(json["uploads"][0]["clientId"], CLIENT);
    assert_eq!(json["friends"][0]["last"], json!({ "id": message.id, "mine": true, "body": "", "sensitive": false, "attachment": "schematic", "at": message.at }));

    // Alex's game: the list's preview, then the file itself, then saved twice into Downloads.
    rig.steve.send(&rig.steve_mc, ALEX, &format!("{} end", "a".repeat(200)), false, None).await.unwrap();
    rig.steve.send(&rig.steve_mc, ALEX, "my card is 4111 1111 1111 1111", true, None).await.unwrap();
    rig.alex.step(&rig.alex_mc).await;
    let (list, _) = rig.alex.game_answer(ALEX, None);
    let last = list.friends[0].last.clone().unwrap();
    assert_eq!((last.mine, last.sensitive, last.body.as_str(), last.attachment), (false, true, "", None), "a private message's text never shows in the list");
    assert!(list.uploads.is_empty(), "Alex has no uploads");
    let full = view(&rig.alex.snapshot(), ALEX, None);
    assert_eq!(full.friends[0].last, list.friends[0].last, "the light snapshot's preview is the full one's");
    let id = message.attachment.unwrap().id;
    let opened = act(&rig.alex, &rig.alex_mc, GameAction::Attachment { id: id.clone() }).await.unwrap();
    assert_eq!((opened["type"].clone(), opened["name"].clone(), opened["size"].clone()), (json!("application/octet-stream"), json!("tower.litematic"), json!(schematic.len())));
    assert_eq!(std::fs::read(opened["path"].as_str().unwrap()).unwrap(), schematic);
    let downloads = rig.dir.0.join("alex-downloads");
    let first = act(&rig.alex, &rig.alex_mc, GameAction::SaveAttachment { id: id.clone() }).await.unwrap();
    let second = act(&rig.alex, &rig.alex_mc, GameAction::SaveAttachment { id: id.clone() }).await.unwrap();
    assert_eq!(first["path"], json!(downloads.join("tower.litematic").display().to_string()));
    assert_eq!(second["path"], json!(downloads.join("tower (1).litematic").display().to_string()));
    assert_eq!(rig.revealed.lock().unwrap().len(), 2, "each save is shown in the file manager");
    assert_eq!(act(&rig.alex, &rig.alex_mc, GameAction::Attachment { id: "nope".into() }).await, Err(Fail::Refused("attachment_not_found".into())));

    // A WebP comes to the game as a PNG.
    let picture = webp(5, 4);
    let job = prepare_upload(ALEX, &rig.write("pic.webp", &picture), "", false, OTHER).unwrap();
    let id = rig.steve.send_file(&rig.steve_mc, job).await.unwrap().attachment.unwrap().id;
    rig.alex.step(&rig.alex_mc).await;
    let opened = act(&rig.alex, &rig.alex_mc, GameAction::Attachment { id }).await.unwrap();
    assert_eq!((opened["type"].clone(), opened["name"].clone()), (json!("image/png"), json!("pic.png")));
    let decoder = png::Decoder::new(std::io::Cursor::new(std::fs::read(opened["path"].as_str().unwrap()).unwrap()));
    let info = decoder.read_info().unwrap().info().clone();
    assert_eq!((info.width, info.height), (5, 4));

    // A queued file is cancelled before it starts.
    let queued = "31111111-2222-4333-8444-555555555555";
    act(&rig.steve, &rig.steve_mc, attach(&rig.write("c.png", &png(1, 1)), queued)).await.unwrap();
    assert_eq!(act(&rig.steve, &rig.steve_mc, GameAction::CancelUpload { client_id: queued.to_uppercase() }).await.unwrap(), json!({}));
    assert!(rig.steve.send_queued(&rig.steve_mc).await.is_empty(), "it never starts");
    let (answer, _) = rig.steve.game_answer(STEVE, None);
    let cancelled = answer.uploads.iter().find(|u| u.client_id == queued).unwrap();
    assert_eq!((cancelled.state, cancelled.error.as_deref()), (UploadState::Failed, Some("cancelled")));
}

#[test]
fn a_games_file_actions_are_read_as_the_contract_names_them() {
    use super::game::GameAction;
    let read = |v: Value| serde_json::from_value::<GameAction>(v);
    assert_eq!(
        read(json!({ "kind": "attach", "to": ALEX, "path": "C:/x.png", "clientId": CLIENT })).unwrap(),
        GameAction::Attach { to: ALEX.into(), path: "C:/x.png".into(), body: String::new(), sensitive: false, client_id: CLIENT.into() }
    );
    assert!(read(json!({ "kind": "attach", "to": ALEX, "path": "C:/x.png" })).is_err(), "the game names its id");
    assert_eq!(read(json!({ "kind": "cancelUpload", "clientId": CLIENT })).unwrap(), GameAction::CancelUpload { client_id: CLIENT.into() });
    assert_eq!(read(json!({ "kind": "attachment", "id": "x" })).unwrap(), GameAction::Attachment { id: "x".into() });
    assert_eq!(read(json!({ "kind": "saveAttachment", "id": "x" })).unwrap(), GameAction::SaveAttachment { id: "x".into() });
    assert!(GameAction::Attach { to: ALEX.into(), path: "p".into(), body: String::new(), sensitive: false, client_id: CLIENT.into() }.changes_view());
    for quiet in [GameAction::CancelUpload { client_id: CLIENT.into() }, GameAction::Attachment { id: "x".into() }, GameAction::SaveAttachment { id: "x".into() }] {
        assert!(!quiet.changes_view(), "{quiet:?}");
    }
    assert!(GameAction::Attachment { id: "x".into() }.downloads());
    assert!(!GameAction::Typing { to: ALEX.into() }.downloads());
}

// ---------- names that never run ----------

#[test]
fn programs_and_scripts_of_every_system_are_refused_by_name_and_inside_packs() {
    for ext in [
        "command", "tool", "pkg", "mpkg", "scpt", "scptd", "applescript", "terminal", "workflow", "action", "run", "bin", "appimage", "deb", "rpm", "desktop", "lnk", "url",
        "reg", "hta", "js", "jse", "wsf", "msp", "cpl", "com", "pif", "ps1xml", "psm1", "py", "pyw", "rb", "pl",
    ] {
        let name = format!("x.{ext}");
        assert!(blocked_name(&name) && blocked_name(&name.to_uppercase()), "{name}");
        assert_eq!(kind(&name, &png(1, 1)), Err("blocked_type"), "{name}: refused before its content is read");
    }
    for script in ["run.command", "a.scpt", "go.py", "evil.js", "link.lnk"] {
        assert_eq!(kind("pack.zip", &zip_of(&["pack.mcmeta", script])), Err("blocked_type"), "{script}");
    }
    assert_eq!(kind("pack.zip", &zip_of(&["pack.mcmeta", "assets/minecraft/lang/en_us.json"])), Ok(("resource_pack", "application/zip")), "a .json is no .js");
}

#[test]
fn saved_and_sent_names_end_in_an_extension_that_fits_the_content() {
    // A picture named to run is a picture; a JPEG named .png is a .jpg.
    assert_eq!(saved_name("x.command", "image", "image/png"), "x.png");
    assert_eq!(saved_name("x.png.command", "image", "image/png"), "x.png");
    assert_eq!(saved_name("photo.png", "image", "image/jpeg"), "photo.jpg");
    assert_eq!(saved_name("notes.md", "text", "text/plain; charset=utf-8"), "notes.txt");
    // Names that already fit stay as they are (any case).
    for (name, kind, mime) in [
        ("screenshot.png", "image", "image/png"),
        ("photo.JPEG", "image", "image/jpeg"),
        ("clip.mp4", "video", "video/mp4"),
        ("world.schem", "schematic", "application/octet-stream"),
        ("my build (2).litematic", "schematic", "application/octet-stream"),
        ("pack.zip", "resource_pack", "application/zip"),
        ("latest.log", "text", "text/plain"),
    ] {
        assert_eq!(saved_name(name, kind, mime), name);
    }
    // No path, no hidden file, no device name, never past the server's 100 characters.
    assert_eq!(saved_name("../../evil.png", "image", "image/png"), "evil.png");
    assert_eq!(saved_name("..\\..\\evil.command", "image", "image/png"), "evil.png");
    assert_eq!(saved_name(".bashrc", "text", "text/plain"), "bashrc.txt");
    assert_eq!(saved_name("con.command", "image", "image/png"), "_con.png");
    assert_eq!(saved_name("", "video", "video/mp4"), "file.mp4");
    let long = saved_name(&format!("{}.command", "x".repeat(150)), "image", "image/png");
    assert!(long.ends_with(".png") && long.chars().count() <= 100, "{long}");
    // A kind this app doesn't know keeps its name, unless the name would run.
    assert_eq!(saved_name("model.glb", "model_3d", "model/gltf-binary"), "model.glb");
    assert_eq!(saved_name("model.command", "model_3d", "model/gltf-binary"), "model.command.download");
}

#[test]
fn a_downloaded_file_is_what_its_bytes_are() {
    let file = |name: &str, kind: &str, mime: &str| Attachment { id: "5d8a8b1e-3f0c-4b6a-9b1c-2d3e4f5a6b7c".into(), name: name.into(), kind: kind.into(), mime: mime.into(), size: 0, width: None, height: None, deleted: false };
    // A polyglot: a PNG's first bytes, then a shell script. It passes as a picture, so it is saved as one.
    let mut polyglot = png(1, 1);
    polyglot.extend_from_slice(b"\n#!/bin/sh\nopen -a Calculator\n");
    let named_to_run = file("x.command", "image", "image/png");
    let (kind, mime) = received_verdict(&named_to_run, &polyglot).unwrap();
    assert_eq!((kind.as_str(), mime.as_str()), ("image", "image/png"));
    assert_eq!(saved_name(&named_to_run.name, &kind, &mime), "x.png");
    // Bytes that are nothing allowed, whatever the server said: never saved.
    assert_eq!(received_verdict(&file("a.png", "image", "image/png"), b"#!/bin/sh\necho hi\n"), None);
    assert_eq!(received_verdict(&file("a.txt", "text", "text/plain"), b"MZ\0\0"), None, "a program called text");
    // The bytes decide over the server's word for the kinds this app knows.
    assert_eq!(received_verdict(&file("a.png", "image", "image/png"), &webp(2, 2)), Some(("image".into(), "image/webp".into())));
    assert_eq!(received_verdict(&file("latest.log", "text", "text/plain"), b"[12:00] hi\n"), Some(("text".into(), "text/plain".into())));
    assert_eq!(received_verdict(&file("tower.mcstructure", "schematic", "application/octet-stream"), &[0x0A, 0, 0, 0]).unwrap().0, "schematic");
    assert_eq!(received_verdict(&file("base", "schematic", "application/octet-stream"), &gzip(&[0x0A, 0, 0, 0])).unwrap().0, "schematic", "a schematic with no extension");
    // A newer kind keeps the server's word (its name is still kept from running).
    assert_eq!(received_verdict(&file("model.glb", "model_3d", "model/gltf-binary"), b"glTF"), Some(("model_3d".into(), "model/gltf-binary".into())));
}

#[test]
fn a_file_to_send_goes_with_a_name_that_fits_its_content() {
    let dir = TestDir::new();
    let write = |name: &str, bytes: &[u8]| {
        let path = dir.0.join(name);
        std::fs::write(&path, bytes).unwrap();
        path
    };
    let jpeg = [0xFF, 0xD8, 0xFF, 0xE0, 0, 0x10, b'J', b'F', b'I', b'F', 0];
    let (checked, _) = check_path(&write("photo.png", &jpeg));
    assert_eq!((checked.name.as_str(), checked.mime.as_deref()), ("photo.jpg", Some("image/jpeg")));
    assert_eq!(check_path(&write(".hidden.png", &png(1, 1))).0.name, "hidden.png");
    assert_eq!(check_path(&write("shot.png", &png(1, 1))).0.name, "shot.png");
    assert_eq!(check_path(&write("x.command", &png(1, 1))).0.error.as_deref(), Some("blocked_type"));
}

#[tokio::test]
async fn a_file_from_a_friend_is_saved_and_opened_under_a_name_that_never_runs() {
    use super::game::{act, GameAction};
    let rig = rig().await;
    let mut polyglot = png(2, 2);
    polyglot.extend_from_slice(b"\n#!/bin/sh\nopen -a Calculator\n");
    let id = rig.send("shot.png", &polyglot, "", CLIENT).await.unwrap().attachment.unwrap().id;
    // The server (or someone in the middle) names it to run.
    rig.fake.with(|w| w.attachments.get_mut(&id).unwrap().name = "shot.command".into());
    rig.alex.step(&rig.alex_mc).await;
    let saved = act(&rig.alex, &rig.alex_mc, GameAction::SaveAttachment { id: id.clone() }).await.unwrap();
    assert_eq!(saved["path"], json!(rig.dir.0.join("alex-downloads").join("shot.png").display().to_string()));
    let opened = act(&rig.alex, &rig.alex_mc, GameAction::Attachment { id: id.clone() }).await.unwrap();
    assert_eq!((opened["type"].clone(), opened["name"].clone()), (json!("image/png"), json!("shot.png")));

    // Bytes that are no kind at all, whatever the server calls them: neither saved nor opened.
    let other = rig.send("b.png", &png(1, 1), "", OTHER).await.unwrap().attachment.unwrap().id;
    rig.fake.with(|w| w.attachments.get_mut(&other).unwrap().bytes = b"#!/bin/sh\necho hi\n".to_vec());
    rig.alex.step(&rig.alex_mc).await;
    assert_eq!(act(&rig.alex, &rig.alex_mc, GameAction::SaveAttachment { id: other.clone() }).await, Err(Fail::Refused("blocked_type".into())));
    assert_eq!(act(&rig.alex, &rig.alex_mc, GameAction::Attachment { id: other }).await, Err(Fail::Refused("blocked_type".into())));
}

#[test]
fn the_apps_first_look_refuses_the_same_names_as_the_backend() {
    let ts = std::fs::read_to_string(concat!(env!("CARGO_MANIFEST_DIR"), "/../src/lib/attachments.ts")).unwrap();
    let at = ts.find("export const BLOCKED_EXTENSIONS = [").expect("the app's list");
    let list = &ts[at..at + ts[at..].find("] as const").unwrap()];
    let names: Vec<&str> = list.split('"').skip(1).step_by(2).collect();
    assert_eq!(names, BLOCKED_EXTENSIONS, "app/src/lib/attachments.ts and attachments.rs list the same extensions, in order");
}
