//! Friends chat attachments: one file per message, up to 5 MB (the contract: FlintQA `chat-attachments-api.md`).
//!
//! - **Checked here first, as the server checks** ([`check_bytes`]): by content, never by extension alone. Pictures (PNG,
//!   JPEG, GIF, WebP magic), MP4 (`ftyp` first, a `moov`, top-level boxes that add up to the file), `.txt`/`.log` (UTF-8 without NUL), schematics (`.litematic`,
//!   `.schem`, `.schematic`, `.nbt`: gzip whose data starts with an NBT compound, `0A`; `.mcstructure`: `0A` itself) and
//!   resource packs (a ZIP with `pack.mcmeta` at its root and no code inside: no `.class .jar .exe .dll .bat .cmd .ps1 .sh
//!   .vbs .scr` entry and no `META-INF/MANIFEST.MF`). An executable's or script's extension is refused at once, unread; so
//!   is anything else. The server checks everything again; this is only for a fast, clear answer.
//! - **Uploaded from memory** (the file is read once, checked, then sent: what was checked is what goes), to the Store's
//!   `POST /api/v1/social/attachments/` with the Friends session token, then sent as a message (`flint_message_send` with
//!   `p_attachment`, through the same write path as text). Progress goes out at most ten times a second
//!   (`social:upload` in the app, `uploads` for a game); Cancel stops the upload. A session the Store refuses is signed in
//!   again once, as the RPCs do.
//! - **Downloaded on demand**: a fresh 5-minute link each time (never kept), fetched without the token, at most 5 MB, into
//!   `<data>/friends/files/<project>/<attachment id>` (the oldest go past 200 MB). A link that ran out is asked again once.
//! - Only attachments of messages Friends has seen (a chat, a push, a history page) can be fetched: their id names the
//!   file, so nothing a game sends ever names a path here.
use super::*;
use futures_util::future::{AbortHandle, Abortable};
use std::collections::VecDeque;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;

/// 5 MB, the server's `social_attachment_max_bytes`.
pub const MAX_FILE: u64 = 5_242_880;
/// A download may be this much over 5 MB (a server allowing a little more one day) before Flint stops reading.
const DOWNLOAD_SLACK: u64 = 64 * 1024;
/// The downloaded files kept on this computer, all projects together.
pub const CACHE_LIMIT: u64 = 200 * 1024 * 1024;
/// Files remembered by id (for downloads), per account.
const KNOWN_FILES: usize = 4000;
/// The Store's attachment routes: `POST …/` uploads, `POST …/<id>/url/` signs a link to `GET …/<id>/file/?exp=…&sig=…`.
const UPLOAD_PATH: &str = "api/v1/social/attachments/";
/// 5 MB on a slow connection.
const UPLOAD_TIMEOUT: Duration = Duration::from_secs(300);
const DOWNLOAD_TIMEOUT: Duration = Duration::from_secs(120);
/// Progress goes out at most this often (and on every change of state).
pub const PROGRESS_EVERY: Duration = Duration::from_millis(100);
/// A game's `friends` hears of progress at most this often (each answer is the whole friends list).
const GAME_PROGRESS_EVERY: Duration = Duration::from_millis(250);
/// A finished upload stays in the list this long (a game shows "sent" or the error).
pub const FINISHED_SHOWN: Duration = Duration::from_secs(10);
/// A Store without the attachment routes (not deployed yet): files stay off this long before a send asks again, so
/// nothing retries in a loop and nobody is told twice.
pub const UNAVAILABLE_FOR: Duration = Duration::from_secs(10 * 60);
/// The codes the attachment routes answer (the contract); any other 404/405/501 means the routes aren't there.
const CONTRACT_CODES: [&str; 8] = ["too_large", "blocked_type", "rate_limited", "not_friends", "storage_error", "unauthorized", "attachment_not_found", "link_expired"];
const CHUNK: usize = 64 * 1024;
/// The longest name kept (the server's own trim).
const MAX_NAME: usize = 100;
/// Refused at once, without reading the file: programs, installers and scripts on Windows, macOS and Linux, and every
/// jar. The content check refuses them anyway; this list also keeps such a name off anything saved (see [`saved_name`]).
pub const BLOCKED_EXTENSIONS: [&str; 46] = [
    "exe", "msi", "bat", "cmd", "ps1", "sh", "vbs", "scr", "dll", "app", "dmg", "apk", "jar", // the first set
    "command", "tool", "pkg", "mpkg", "scpt", "scptd", "applescript", "terminal", "workflow", "action", // macOS
    "run", "bin", "appimage", "deb", "rpm", "desktop", // Linux
    "lnk", "url", "reg", "hta", "js", "jse", "wsf", "msp", "cpl", "com", "pif", "ps1xml", "psm1", // Windows
    "py", "pyw", "rb", "pl", // script languages
];
/// What a resource pack may never hold.
const PACK_BLOCKED: [&str; 15] = [".class", ".jar", ".exe", ".dll", ".bat", ".cmd", ".ps1", ".sh", ".vbs", ".scr", ".command", ".scpt", ".py", ".js", ".lnk"];
/// What the file picker offers.
pub const PICKER_EXTENSIONS: [&str; 14] = ["png", "jpg", "jpeg", "gif", "webp", "mp4", "txt", "log", "litematic", "schem", "schematic", "nbt", "mcstructure", "zip"];

// ---------- what the server sends ----------

/// A message's file (`ATT`). `deleted`: the file is gone (the message deleted, removed after a report, or past 90 days).
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Attachment {
    pub id: String,
    pub name: String,
    /// image, video, text, schematic or resource_pack.
    pub kind: String,
    #[serde(rename = "type")]
    pub mime: String,
    pub size: u64,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub deleted: bool,
}

/// An attachment id as the server writes them (a UUID), lowercase; nothing else ever names a cached file.
pub fn attachment_id(id: &str) -> Option<String> {
    let ok = (id.len() == 36 && crate::store::is_uuid(id)) || (id.len() == 32 && id.bytes().all(|b| b.is_ascii_hexdigit()));
    ok.then(|| id.to_ascii_lowercase())
}

/// A file name as the server keeps it: no control or path characters, at most 100 characters; None when nothing is left.
pub fn clean_name(name: &str) -> Option<String> {
    let kept: String = name.chars().filter(|c| !c.is_control() && !matches!(c, '/' | '\\' | ':' | '*' | '?' | '"' | '<' | '>' | '|')).take(MAX_NAME).collect();
    let kept = kept.trim().trim_end_matches(['.', ' ']).to_owned();
    (!kept.is_empty() && kept != "." && kept != "..").then_some(kept)
}

/// A file name safe to create on any system: [`clean_name`], and never one of Windows' reserved device names.
pub fn safe_file_name(name: &str) -> String {
    let name = clean_name(name).unwrap_or_else(|| "file".into());
    let stem = name.split('.').next().unwrap_or_default().to_ascii_uppercase();
    let reserved = matches!(stem.as_str(), "CON" | "PRN" | "AUX" | "NUL") || ((stem.starts_with("COM") || stem.starts_with("LPT")) && stem.len() == 4 && stem.as_bytes()[3].is_ascii_digit());
    if reserved {
        format!("_{name}")
    } else {
        name
    }
}

fn clean_type(value: &Value) -> String {
    let text: String = value.as_str().unwrap_or_default().trim().to_ascii_lowercase().chars().filter(|c| c.is_ascii_alphanumeric() || "/.+-;= _".contains(*c)).take(100).collect();
    if text.contains('/') {
        text
    } else {
        "application/octet-stream".into()
    }
}

fn dimension(value: &Value) -> Option<u32> {
    value.as_u64().filter(|v| (1..=65_535).contains(v)).map(|v| v as u32)
}

pub fn parse_attachment(value: &Value) -> Option<Attachment> {
    if !value.is_object() {
        return None;
    }
    let kind = value["kind"].as_str().filter(|k| (1..=24).contains(&k.len()) && k.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'_'))?;
    Some(Attachment {
        id: attachment_id(value["id"].as_str()?)?,
        name: clean_name(value["name"].as_str().unwrap_or_default()).unwrap_or_else(|| "file".into()),
        kind: kind.to_owned(),
        mime: clean_type(&value["type"]),
        size: value["size"].as_u64().unwrap_or(0),
        width: dimension(&value["width"]),
        height: dimension(&value["height"]),
        deleted: value["deleted"].as_bool().unwrap_or(false),
    })
}

// ---------- checking a file ----------

/// What a file was found to be.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Verdict {
    pub kind: &'static str,
    pub mime: &'static str,
}

fn extension(name: &str) -> String {
    Path::new(name).extension().and_then(|e| e.to_str()).unwrap_or_default().to_ascii_lowercase()
}

/// An extension refused without reading the file.
pub fn blocked_name(name: &str) -> bool {
    BLOCKED_EXTENSIONS.contains(&extension(name).as_str())
}

/// The extensions a file judged `kind` / `mime` may carry, the first one given when its own doesn't fit; empty for a
/// kind this app doesn't know.
pub fn allowed_extensions(kind: &str, mime: &str) -> &'static [&'static str] {
    let mime = mime.split(';').next().unwrap_or_default().trim();
    match (kind, mime) {
        ("image", "image/png") => &["png"],
        ("image", "image/jpeg") => &["jpg", "jpeg"],
        ("image", "image/gif") => &["gif"],
        ("image", "image/webp") => &["webp"],
        ("video", _) => &["mp4"],
        ("resource_pack", _) => &["zip"],
        ("text", _) => &["txt", "log"],
        ("schematic", _) => &["nbt", "litematic", "schem", "schematic", "mcstructure"],
        _ => &[],
    }
}

/// `stem.ext` within the server's 100 characters (the stem cut short), never a Windows device name.
fn with_extension(stem: &str, ext: &str) -> String {
    let stem = stem.trim().trim_end_matches(['.', ' ']);
    let stem: String = if stem.is_empty() { "file".into() } else { stem.chars().take(MAX_NAME - ext.len() - 1).collect() };
    safe_file_name(&format!("{stem}.{ext}"))
}

/// The name a file is sent with and saved under: [`safe_file_name`] with no leading dots (no hidden files), ending in an
/// extension that fits what its content was judged to be. A picture called `x.command` is `x.png`, `x.png.command` is
/// `x.png`, a JPEG called `photo.png` is `photo.jpg`; names that already fit stay as they are. A kind this app doesn't
/// know keeps its name unless it would run, which gets `.download` added.
pub fn saved_name(name: &str, kind: &str, mime: &str) -> String {
    // Separators go first, so "../../evil.png" can't leave dots in front once they're gone.
    let name = safe_file_name(clean_name(name).unwrap_or_default().trim_start_matches(|c: char| c == '.' || c.is_whitespace()));
    let ext = extension(&name);
    let allowed = allowed_extensions(kind, mime);
    if allowed.is_empty() {
        return if BLOCKED_EXTENSIONS.contains(&ext.as_str()) { with_extension(&name, "download") } else { name };
    }
    if allowed.contains(&ext.as_str()) {
        return name;
    }
    let stem = match name.rfind('.') {
        Some(at) if at > 0 && !ext.is_empty() => &name[..at],
        _ => name.as_str(),
    };
    let inner = extension(stem);
    match allowed.iter().find(|a| **a == inner) {
        Some(_) => safe_file_name(stem),
        None => with_extension(stem, allowed[0]),
    }
}

/// What a downloaded file really is, judged as the server judges a file to send (by its bytes; text and schematics also
/// by the extension its kind allows): its kind and type. A kind this app doesn't know yet keeps the server's word. None
/// when the bytes aren't what any kind allows: such a file is never saved or handed to a game.
pub fn received_verdict(attachment: &Attachment, bytes: &[u8]) -> Option<(String, String)> {
    let allowed = allowed_extensions(&attachment.kind, &attachment.mime);
    if allowed.is_empty() {
        return Some((attachment.kind.clone(), attachment.mime.clone()));
    }
    let own = extension(&attachment.name);
    let probe = if allowed.contains(&own.as_str()) { own } else { allowed[0].to_owned() };
    check_bytes(&format!("file.{probe}"), bytes).ok().map(|v| (v.kind.to_owned(), v.mime.to_owned()))
}

/// The file's content, as the server will judge it: what it is, or the code it is refused with (`empty`, `too_large`,
/// `blocked_type`).
pub fn check_bytes(name: &str, bytes: &[u8]) -> Result<Verdict, &'static str> {
    if blocked_name(name) {
        return Err("blocked_type");
    }
    if bytes.is_empty() {
        return Err("empty");
    }
    if bytes.len() as u64 > MAX_FILE {
        return Err("too_large");
    }
    let verdict = |kind, mime| Ok(Verdict { kind, mime });
    if bytes.starts_with(&[0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A]) {
        return verdict("image", "image/png");
    }
    if bytes.starts_with(&[0xFF, 0xD8, 0xFF]) {
        return verdict("image", "image/jpeg");
    }
    if bytes.starts_with(b"GIF87a") || bytes.starts_with(b"GIF89a") {
        return verdict("image", "image/gif");
    }
    if bytes.len() >= 12 && &bytes[..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        return verdict("image", "image/webp");
    }
    if bytes.len() >= 12 && &bytes[4..8] == b"ftyp" {
        return if mp4_boxes(bytes) { verdict("video", "video/mp4") } else { Err("blocked_type") };
    }
    if bytes.starts_with(b"PK\x03\x04") || bytes.starts_with(b"PK\x05\x06") {
        return if resource_pack(bytes) { verdict("resource_pack", "application/zip") } else { Err("blocked_type") };
    }
    match extension(name).as_str() {
        "txt" | "log" if !bytes.contains(&0) && std::str::from_utf8(bytes).is_ok() => verdict("text", "text/plain"),
        "litematic" | "schem" | "schematic" | "nbt" if gzip_nbt(bytes) => verdict("schematic", "application/octet-stream"),
        "mcstructure" if bytes[0] == 0x0A => verdict("schematic", "application/octet-stream"),
        _ => Err("blocked_type"),
    }
}

/// An MP4 as the server takes one: `ftyp` first, a `moov` somewhere, and top-level boxes whose sizes add up to the
/// file exactly (a 64-bit size when the 32-bit one is 1; 0 runs to the end).
fn mp4_boxes(bytes: &[u8]) -> bool {
    let mut at = 0;
    let mut moov = false;
    while at < bytes.len() {
        let Some(head) = bytes.get(at..at + 8) else { return false };
        let kind = &head[4..8];
        if at == 0 && kind != b"ftyp" {
            return false;
        }
        let left = bytes.len() - at;
        let size = match u32::from_be_bytes([head[0], head[1], head[2], head[3]]) {
            0 => left,
            1 => match bytes.get(at + 8..at + 16) {
                Some(large) => usize::try_from(u64::from_be_bytes(large.try_into().unwrap_or_default())).unwrap_or(usize::MAX),
                None => return false,
            },
            n => n as usize,
        };
        if size < 8 || size > left {
            return false;
        }
        moov |= kind == b"moov";
        at += size;
    }
    moov
}

/// Gzip whose data starts with an NBT compound tag.
fn gzip_nbt(bytes: &[u8]) -> bool {
    if !bytes.starts_with(&[0x1F, 0x8B]) {
        return false;
    }
    let mut first = [0u8; 1];
    matches!(flate2::read::GzDecoder::new(bytes).read(&mut first), Ok(1)) && first[0] == 0x0A
}

/// A resource pack: `pack.mcmeta` at the root, and no code (a renamed mod or jar) anywhere inside. Only the ZIP's central
/// directory is read.
fn resource_pack(bytes: &[u8]) -> bool {
    let Ok(archive) = zip::ZipArchive::new(std::io::Cursor::new(bytes)) else { return false };
    let mut pack = false;
    for name in archive.file_names() {
        let lower = name.replace('\\', "/").to_ascii_lowercase();
        if lower == "pack.mcmeta" {
            pack = true;
        }
        let file = lower.rsplit('/').next().unwrap_or_default();
        if lower == "meta-inf/manifest.mf" || lower.ends_with("/meta-inf/manifest.mf") || PACK_BLOCKED.iter().any(|ext| file.ends_with(ext)) {
            return false;
        }
    }
    pack
}

/// A file the player picked or dropped, checked: `kind` and `type` when it can be sent, else `error` (`too_large`,
/// `blocked_type`, `empty`, `unreadable`). `size` when known.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CheckedFile {
    pub path: String,
    pub name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub size: Option<u64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub kind: Option<String>,
    #[serde(rename = "type", skip_serializing_if = "Option::is_none")]
    pub mime: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub error: Option<String>,
}

/// Checks the file at `path` (absolute): its name first, its size, then its content. The bytes come back when it can
/// be sent, so what was checked is what is uploaded. Blocking (reads up to 5 MB).
pub fn check_path(path: &Path) -> (CheckedFile, Option<Vec<u8>>) {
    let name = path.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let mut out = CheckedFile { path: path.display().to_string(), name: clean_name(&name).unwrap_or_else(|| "file".into()), size: None, kind: None, mime: None, error: None };
    let fail = |mut out: CheckedFile, code: &str| {
        out.error = Some(code.into());
        (out, None)
    };
    if !path.is_absolute() || name.is_empty() {
        return fail(out, "unreadable");
    }
    if blocked_name(&name) {
        return fail(out, "blocked_type");
    }
    let Ok(meta) = std::fs::metadata(path) else { return fail(out, "unreadable") };
    if !meta.is_file() {
        return fail(out, "unreadable");
    }
    out.size = Some(meta.len());
    if meta.len() > MAX_FILE {
        return fail(out, "too_large");
    }
    // Read with a cap: a file that grew since is still never read past 5 MB.
    let mut bytes = Vec::with_capacity(meta.len() as usize);
    let read = std::fs::File::open(path).and_then(|file| file.take(MAX_FILE + 1).read_to_end(&mut bytes));
    if read.is_err() {
        return fail(out, "unreadable");
    }
    out.size = Some(bytes.len() as u64);
    match check_bytes(&name, &bytes) {
        Ok(verdict) => {
            out.name = saved_name(&out.name, verdict.kind, verdict.mime);
            out.kind = Some(verdict.kind.into());
            out.mime = Some(verdict.mime.into());
            (out, Some(bytes))
        }
        Err(code) => fail(out, code),
    }
}

/// `X-Flint-Filename`: the name percent-encoded (UTF-8, everything but unreserved characters).
pub fn percent_encode(name: &str) -> String {
    let mut out = String::with_capacity(name.len() * 3);
    for byte in name.bytes() {
        if byte.is_ascii_alphanumeric() || matches!(byte, b'-' | b'_' | b'.' | b'~') {
            out.push(byte as char);
        } else {
            out.push_str(&format!("%{byte:02X}"));
        }
    }
    out
}

// ---------- uploads ----------

#[derive(Serialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum UploadState {
    Uploading,
    Sending,
    Failed,
    Done,
}

/// One upload as the window (`social:upload`) and a game (`uploads`) see it.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct UploadView {
    pub client_id: String,
    pub to: String,
    pub name: String,
    pub size: u64,
    pub sent: u64,
    pub state: UploadState,
    pub error: Option<String>,
    pub message_id: Option<i64>,
    /// To a group (`to` is the group's id), groups.rs.
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub group: bool,
}

/// A file to send: checked, read, and who it goes to with what text.
pub struct UploadJob {
    pub client_id: String,
    pub to: String,
    pub body: String,
    pub sensitive: bool,
    pub file: CheckedFile,
    pub bytes: Arc<Vec<u8>>,
    /// `to` is a group (uploaded with `X-Flint-Group`, sent with `flint_group_send`).
    pub group: bool,
}

struct Upload {
    view: UploadView,
    abort: Option<AbortHandle>,
    /// What the file uploaded as, for a retry after the message failed (it isn't uploaded again).
    uploaded: Option<(String, Attachment)>,
    /// A game's file waiting for its turn ([`run_uploads`]).
    queued: bool,
    started: Instant,
    finished: Option<Instant>,
    emitted: Option<Instant>,
}

impl Upload {
    fn new(job: &UploadJob, queued: bool) -> Self {
        Self {
            view: UploadView { client_id: job.client_id.clone(), to: job.to.clone(), name: job.file.name.clone(), size: job.bytes.len() as u64, sent: 0, state: UploadState::Uploading, error: None, message_id: None, group: job.group },
            abort: None,
            uploaded: None,
            queued,
            started: Instant::now(),
            finished: None,
            emitted: None,
        }
    }

    /// On its way (queued or running): another send with its id waits.
    fn running(&self) -> bool {
        self.finished.is_none()
    }

    /// Kept after it ended: a file uploaded for a message that then failed is kept for its retry (the server keeps an
    /// unsent upload for an hour), anything else for a minute.
    fn kept(&self) -> bool {
        let keep = if self.uploaded.is_some() && self.view.state == UploadState::Failed { Duration::from_secs(1800) } else { Duration::from_secs(60) };
        self.finished.is_none_or(|at| at.elapsed() < keep)
    }
}

/// Where downloads and saves go, set by the app at start-up (tests use their own folders).
#[derive(Clone)]
pub struct Files {
    /// `<data>/friends/files`: a folder per project in it.
    pub cache: PathBuf,
    /// The player's Downloads folder (a game's "Save").
    pub downloads: Option<PathBuf>,
    /// Shows a saved file in the system's file manager.
    pub reveal: Option<Reveal>,
}

type Reveal = Arc<dyn Fn(&Path) + Send + Sync>;

type UploadOut = Arc<dyn Fn(&UploadView) + Send + Sync>;

#[derive(Default)]
pub struct Attachments {
    uploads: Mutex<HashMap<String, Upload>>,
    /// A game's files, sent in the background ([`run_uploads`]).
    queue: Mutex<VecDeque<UploadJob>>,
    queued: Notify,
    files: Mutex<Option<Files>>,
    out: Mutex<Option<UploadOut>>,
    /// When a game last heard of progress.
    game_told: Mutex<Option<Instant>>,
    /// Files are off until then: the Store answered that it has no attachment routes.
    off_until: Mutex<Option<Instant>>,
}

impl Inner {
    /// Remembers the files of `messages` by id, so they can be fetched.
    pub(crate) fn remember_files(&mut self, messages: &[Message]) {
        for attachment in messages.iter().filter_map(|m| m.attachment.as_ref()) {
            if self.files.len() >= KNOWN_FILES && !self.files.contains_key(&attachment.id) {
                self.files.clear();
            }
            self.files.insert(attachment.id.clone(), attachment.clone());
        }
    }
}

/// What a Store attachments answer means: Ok for an `ok: true` 2xx, else the failure as the contract names it.
pub fn store_failure(status: u16, body: &Value) -> Result<(), Fail> {
    if (200..=299).contains(&status) && body["ok"] == true {
        return Ok(());
    }
    let said = body["error"].as_str().map(|_| code_of(&body["error"]));
    // No such route (a Store without attachments yet): 404, 405 or 501 without one of the contract's own codes.
    if matches!(status, 404 | 405 | 501) && !said.as_deref().is_some_and(|code| CONTRACT_CODES.contains(&code)) {
        return Err(Fail::Unavailable);
    }
    let code = match (said, status) {
        (Some(code), _) => code,
        (None, 401) => "unauthorized".into(),
        (None, 403) => "not_friends".into(),
        (None, 413) => "too_large".into(),
        (None, 415) => "blocked_type".into(),
        (None, 429) => "rate_limited".into(),
        (None, 503) => "storage_error".into(),
        (None, 408 | 500..=599) => return Err(Fail::Offline),
        (None, _) => return Err(Fail::Invalid),
    };
    Err(match code.as_str() {
        "unauthorized" | "expired" => Fail::Expired,
        _ => Fail::Refused(code),
    })
}

/// Reads an answer of at most `limit` bytes.
async fn read_limited(response: reqwest::Response, limit: u64) -> Result<Vec<u8>, Fail> {
    if response.content_length().is_some_and(|n| n > limit) {
        return Err(Fail::Refused("too_large".into()));
    }
    let mut out = Vec::new();
    let mut stream = response.bytes_stream();
    while let Some(chunk) = stream.next().await {
        let chunk = chunk.map_err(|_| Fail::Offline)?;
        if (out.len() + chunk.len()) as u64 > limit {
            return Err(Fail::Refused("too_large".into()));
        }
        out.extend_from_slice(&chunk);
    }
    Ok(out)
}

impl Social {
    /// Where files go (the app at start-up; tests).
    pub fn set_files(&self, files: Files) {
        *self.attach.files.lock().unwrap() = Some(files);
    }

    /// Where upload progress goes (the app's window).
    pub fn set_upload_out(&self, out: impl Fn(&UploadView) + Send + Sync + 'static) {
        *self.attach.out.lock().unwrap() = Some(Arc::new(out));
    }

    /// False while the Store is known to have no attachment routes (for [`UNAVAILABLE_FOR`] after it said so): the app
    /// hides its attach button, and sends answer `unavailable` at once, without asking the Store.
    pub fn files_available(&self) -> bool {
        self.attach.off_until.lock().unwrap().is_none_or(|until| Instant::now() >= until)
    }

    /// Notes a Store answer: `unavailable` turns files off for a while.
    fn note_unavailable<T>(&self, result: Result<T, Fail>) -> Result<T, Fail> {
        if matches!(result, Err(Fail::Unavailable)) {
            *self.attach.off_until.lock().unwrap() = Some(Instant::now() + UNAVAILABLE_FOR);
        }
        result
    }

    /// `unavailable` at once while files are off.
    pub fn require_files(&self) -> Result<(), Fail> {
        if self.files_available() { Ok(()) } else { Err(Fail::Unavailable) }
    }

    fn cache_dir(&self) -> Result<PathBuf, Fail> {
        let files = self.attach.files.lock().unwrap().clone().ok_or(Fail::NotConfigured)?;
        Ok(files.cache.join(self.project_key()))
    }

    /// Uploads on their way, and those that ended in the last 10 s, oldest first.
    pub fn upload_views(&self) -> Vec<UploadView> {
        let mut uploads = self.attach.uploads.lock().unwrap();
        uploads.retain(|_, u| u.kept());
        let mut shown: Vec<&Upload> = uploads.values().filter(|u| u.finished.is_none_or(|at| at.elapsed() < FINISHED_SHOWN)).collect();
        shown.sort_by_key(|u| u.started);
        shown.into_iter().map(|u| u.view.clone()).collect()
    }

    /// Tells the window (and, less often for progress, a game) how an upload is doing.
    fn tell(&self, client_id: &str, progress_only: bool) {
        let view = {
            let mut uploads = self.attach.uploads.lock().unwrap();
            let Some(upload) = uploads.get_mut(client_id) else { return };
            if progress_only && upload.emitted.is_some_and(|at| at.elapsed() < PROGRESS_EVERY) {
                return;
            }
            upload.emitted = Some(Instant::now());
            upload.view.clone()
        };
        if let Some(out) = self.attach.out.lock().unwrap().clone() {
            out(&view);
        }
        let mut told = self.attach.game_told.lock().unwrap();
        if !progress_only || told.is_none_or(|at| at.elapsed() >= GAME_PROGRESS_EVERY) {
            *told = Some(Instant::now());
            drop(told);
            self.changed();
        }
    }

    fn update_upload(&self, client_id: &str, change: impl FnOnce(&mut Upload)) {
        if let Some(upload) = self.attach.uploads.lock().unwrap().get_mut(client_id) {
            change(upload);
        }
    }

    fn finish_upload(&self, client_id: &str, result: &Result<Message, Fail>) {
        self.finish_upload_as(client_id, result.as_ref().map(|m| m.id));
    }

    /// [`Social::finish_upload`] by the sent message's id (a friend's or a group's).
    fn finish_upload_as(&self, client_id: &str, result: Result<i64, &Fail>) {
        self.update_upload(client_id, |u| {
            u.abort = None;
            u.finished = Some(Instant::now());
            match result {
                Ok(id) => {
                    u.view.state = UploadState::Done;
                    u.view.sent = u.view.size;
                    u.view.message_id = Some(id);
                    u.view.error = None;
                }
                Err(failure) => {
                    u.view.state = UploadState::Failed;
                    u.view.error = Some(failure.code());
                }
            }
        });
        self.tell(client_id, false);
    }

    /// Registers a send (a retry with the same id takes the place of the one that failed): refused while that id is still
    /// on its way. Answers what was uploaded already for that id, file and friend.
    /// `dequeued`: a game's queued file starting now (its own entry is replaced).
    fn begin_upload(&self, job: &UploadJob, dequeued: bool) -> Result<Option<Attachment>, Fail> {
        let mut uploads = self.attach.uploads.lock().unwrap();
        uploads.retain(|_, u| u.kept());
        let reuse = match uploads.get(&job.client_id) {
            Some(u) if u.running() && !(dequeued && u.queued) => return Err(Fail::Refused("busy".into())),
            // The same file to the same friend, uploaded by the try that failed.
            Some(u) => u.uploaded.as_ref().filter(|(path, a)| *path == job.file.path && u.view.to == job.to && a.size == job.bytes.len() as u64).map(|(_, a)| a.clone()),
            None => None,
        };
        let mut upload = Upload::new(job, false);
        if let Some(attachment) = &reuse {
            upload.view.sent = upload.view.size;
            upload.view.state = UploadState::Sending;
            upload.uploaded = Some((job.file.path.clone(), attachment.clone()));
        }
        uploads.insert(job.client_id.clone(), upload);
        Ok(reuse)
    }

    /// Stops an upload on its way (not a message already being sent). True when there was one to stop.
    pub fn cancel_upload(&self, client_id: &str) -> bool {
        let handle = self.attach.uploads.lock().unwrap().get_mut(client_id).and_then(|u| u.abort.take());
        match handle {
            Some(handle) => {
                handle.abort();
                true
            }
            None => {
                // Queued for a game and not started: it never starts.
                let mut queue = self.attach.queue.lock().unwrap();
                let before = queue.len();
                queue.retain(|job| job.client_id != client_id);
                let dropped = queue.len() != before;
                drop(queue);
                if dropped {
                    self.finish_upload(client_id, &Err(Fail::Refused("cancelled".into())));
                }
                dropped
            }
        }
    }

    /// Uploads the file (or reuses what a failed try uploaded), then sends it as a message. Progress and the end go to
    /// [`Social::set_upload_out`]; Cancel during the upload ends it as `cancelled`.
    pub async fn send_file(&self, mc: &dyn Minecraft, job: UploadJob) -> Result<Message, Fail> {
        self.send_job(mc, job, false).await
    }

    async fn send_job(&self, mc: &dyn Minecraft, job: UploadJob, dequeued: bool) -> Result<Message, Fail> {
        if let Err(failure) = self.require_files() {
            if dequeued {
                self.finish_upload(&job.client_id, &Err(failure.clone()));
            }
            return Err(failure);
        }
        let reuse = self.begin_upload(&job, dequeued)?;
        self.tell(&job.client_id, false);
        let result = self.upload_and_send(mc, &job, reuse).await;
        self.finish_upload(&job.client_id, &result);
        result
    }

    async fn upload_and_send(&self, mc: &dyn Minecraft, job: &UploadJob, reuse: Option<Attachment>) -> Result<Message, Fail> {
        let attachment = self.upload_or_reuse(mc, job, reuse).await?;
        self.send_with(mc, &job.to, &job.body, job.sensitive, Some(&job.client_id), Some(&attachment)).await
    }

    /// The file uploaded (Cancel stops it), or what a failed try uploaded.
    async fn upload_or_reuse(&self, mc: &dyn Minecraft, job: &UploadJob, reuse: Option<Attachment>) -> Result<Attachment, Fail> {
        Ok(match reuse {
            Some(attachment) => attachment,
            None => {
                let (handle, registration) = AbortHandle::new_pair();
                self.update_upload(&job.client_id, |u| u.abort = Some(handle));
                let attachment = match Abortable::new(self.upload(mc, job), registration).await {
                    Ok(result) => self.note_unavailable(result)?,
                    Err(_) => return Err(Fail::Refused("cancelled".into())),
                };
                let path = job.file.path.clone();
                self.update_upload(&job.client_id, |u| {
                    u.abort = None;
                    u.uploaded = Some((path, attachment.clone()));
                    u.view.sent = u.view.size;
                    u.view.state = UploadState::Sending;
                });
                self.tell(&job.client_id, false);
                attachment
            }
        })
    }

    /// A file to a group: uploaded (with progress, as [`Social::send_file`]), then sent with `flint_group_send`.
    pub async fn send_group_file(&self, mc: &dyn Minecraft, job: UploadJob) -> Result<super::groups::GroupMessage, Fail> {
        self.send_group_job(mc, job, false).await
    }

    async fn send_group_job(&self, mc: &dyn Minecraft, job: UploadJob, dequeued: bool) -> Result<super::groups::GroupMessage, Fail> {
        if let Err(failure) = self.require_files() {
            if dequeued {
                self.finish_upload_as(&job.client_id, Err(&failure));
            }
            return Err(failure);
        }
        let reuse = self.begin_upload(&job, dequeued)?;
        self.tell(&job.client_id, false);
        let result = match self.upload_or_reuse(mc, &job, reuse).await {
            Ok(attachment) => self.group_send_with(mc, &job.to, &job.body, job.sensitive, Some(&job.client_id), Some(&attachment)).await,
            Err(failure) => Err(failure),
        };
        self.finish_upload_as(&job.client_id, result.as_ref().map(|m| m.id));
        result
    }

    /// The upload with the session, signed in again once if the Store says it ended; progress while it goes.
    async fn upload(&self, mc: &dyn Minecraft, job: &UploadJob) -> Result<Attachment, Fail> {
        let sent = Arc::new(AtomicU64::new(0));
        let mut attempt = 0;
        loop {
            let (who, token) = self.session(mc).await?;
            sent.store(0, Ordering::Relaxed);
            let request = self.upload_once(&token, job, sent.clone());
            tokio::pin!(request);
            let mut ticker = tokio::time::interval(PROGRESS_EVERY);
            let result = loop {
                tokio::select! {
                    result = &mut request => break result,
                    _ = ticker.tick() => {
                        let now = sent.load(Ordering::Relaxed).min(job.bytes.len() as u64);
                        let mut moved = false;
                        self.update_upload(&job.client_id, |u| {
                            moved = u.view.sent != now;
                            u.view.sent = now;
                        });
                        if moved {
                            self.tell(&job.client_id, true);
                        }
                    }
                }
            };
            match result {
                Err(Fail::Expired) if attempt == 0 => {
                    attempt += 1;
                    self.drop_session(mc, &who, &token)?;
                }
                other => return other,
            }
        }
    }

    async fn upload_once(&self, token: &str, job: &UploadJob, sent: Arc<AtomicU64>) -> Result<Attachment, Fail> {
        let store = self.live.store.as_ref().ok_or(Fail::NotConfigured)?;
        let data = job.bytes.clone();
        let length = data.len() as u64;
        // The file in 64 KiB pieces: each one counted as the connection takes it.
        let pieces = futures_util::stream::unfold(0usize, move |at| {
            let data = data.clone();
            let sent = sent.clone();
            async move {
                if at >= data.len() {
                    return None;
                }
                let end = (at + CHUNK).min(data.len());
                sent.store(end as u64, Ordering::Relaxed);
                Some((Ok::<Vec<u8>, std::io::Error>(data[at..end].to_vec()), end))
            }
        });
        let response = crate::store::with_access(self.http.post(store.api(UPLOAD_PATH)), store)
            .timeout(UPLOAD_TIMEOUT)
            .bearer_auth(token)
            .header("Accept", "application/json")
            .header("Content-Type", "application/octet-stream")
            .header("Content-Length", length)
            .header(if job.group { "X-Flint-Group" } else { "X-Flint-To" }, live::dashed(&job.to))
            .header("X-Flint-Filename", percent_encode(&job.file.name))
            .body(reqwest::Body::wrap_stream(pieces))
            .send()
            .await
            .map_err(|_| Fail::Offline)?;
        let status = response.status().as_u16();
        let body: Value = serde_json::from_slice(&read_capped(response).await?).unwrap_or(Value::Null);
        store_failure(status, &body)?;
        parse_attachment(&body["attachment"]).ok_or(Fail::Invalid)
    }

    // ---------- a game's files, in the background ----------

    /// Queues a game's file to send in the background ([`run_uploads`]); it shows in `uploads` at once.
    pub fn queue_upload(&self, job: UploadJob) -> Result<(), Fail> {
        {
            let mut uploads = self.attach.uploads.lock().unwrap();
            if uploads.get(&job.client_id).is_some_and(Upload::running) {
                return Err(Fail::Refused("busy".into()));
            }
            uploads.insert(job.client_id.clone(), Upload::new(&job, true));
        }
        self.attach.queue.lock().unwrap().push_back(job);
        self.changed();
        self.attach.queued.notify_one();
        Ok(())
    }

    /// The next queued file, if any.
    fn next_upload(&self) -> Option<UploadJob> {
        self.attach.queue.lock().unwrap().pop_front()
    }

    /// Sends every queued file now (tests; the app's task runs [`run_uploads`]).
    #[cfg(test)]
    pub async fn send_queued(&self, mc: &dyn Minecraft) -> Vec<Result<Message, Fail>> {
        let mut out = Vec::new();
        while let Some(job) = self.next_upload() {
            if job.group {
                // A group's file: its end shows in `uploads` (the answer here is a friend's message).
                let _ = self.send_group_job(mc, job, true).await;
                continue;
            }
            out.push(self.send_job(mc, job, true).await);
        }
        out
    }

    // ---------- downloads ----------

    /// A file Friends has seen in a message, by id.
    pub fn known_attachment(&self, id: &str) -> Option<Attachment> {
        let id = attachment_id(id)?;
        self.inner.lock().unwrap().files.get(&id).cloned()
    }

    /// A fresh download link (5 minutes), with the session.
    async fn link(&self, mc: &dyn Minecraft, id: &str) -> Result<Url, Fail> {
        let store = self.live.store.as_ref().ok_or(Fail::NotConfigured)?;
        let mut attempt = 0;
        loop {
            let (who, token) = self.session(mc).await?;
            let response = crate::store::with_access(self.http.post(store.api(&format!("{UPLOAD_PATH}{id}/url/"))), store)
                .timeout(REQUEST_TIMEOUT)
                .bearer_auth(&token)
                .header("Accept", "application/json")
                .send()
                .await
                .map_err(|_| Fail::Offline)?;
            let status = response.status().as_u16();
            let body: Value = serde_json::from_slice(&read_capped(response).await?).unwrap_or(Value::Null);
            match store_failure(status, &body) {
                Err(Fail::Expired) if attempt == 0 => {
                    attempt += 1;
                    self.drop_session(mc, &who, &token)?;
                }
                Err(failure) => return Err(failure),
                Ok(()) => {
                    // Only the Store itself serves the files (the bucket has no address of its own).
                    let url = body["url"].as_str().and_then(|u| Url::parse(u).ok()).filter(|u| u.origin() == store.store.origin()).ok_or(Fail::Invalid)?;
                    return Ok(url);
                }
            }
        }
    }

    /// The file behind a link (no token: the link is the permission), at most 5 MB.
    async fn fetch(&self, url: Url) -> Result<Vec<u8>, Fail> {
        let store = self.live.store.as_ref().ok_or(Fail::NotConfigured)?;
        let response = crate::store::with_access(self.http.get(url), store).timeout(DOWNLOAD_TIMEOUT).send().await.map_err(|_| Fail::Offline)?;
        let status = response.status().as_u16();
        if (200..=299).contains(&status) {
            return read_limited(response, MAX_FILE + DOWNLOAD_SLACK).await;
        }
        let body: Value = serde_json::from_slice(&read_capped(response).await.unwrap_or_default()).unwrap_or(Value::Null);
        Err(match store_failure(status, &body) {
            // A link with no `error` that isn't found: the file is gone.
            Err(Fail::Unavailable) => Fail::Refused("attachment_not_found".into()),
            Err(failure) => failure,
            Ok(()) => Fail::Invalid,
        })
    }

    /// The file on this computer: from the cache, else downloaded into it (a link that ran out is asked again once).
    pub async fn attachment_file(&self, mc: &dyn Minecraft, id: &str) -> Result<(PathBuf, Attachment), Fail> {
        let not_found = || Fail::Refused("attachment_not_found".into());
        let attachment = self.known_attachment(id).ok_or_else(not_found)?;
        if attachment.deleted {
            return Err(not_found());
        }
        let dir = self.cache_dir()?;
        let path = dir.join(&attachment.id);
        if std::fs::metadata(&path).is_ok_and(|m| m.is_file() && m.len() > 0) {
            // Kept longer: the newest used last.
            if let Ok(file) = std::fs::File::options().write(true).open(&path) {
                let _ = file.set_modified(std::time::SystemTime::now());
            }
            return Ok((path, attachment));
        }
        let mut attempt = 0;
        let bytes = loop {
            let url = self.link(mc, &attachment.id).await?;
            match self.fetch(url).await {
                Err(Fail::Refused(code)) if code == "link_expired" && attempt == 0 => attempt += 1,
                other => break other?,
            }
        };
        let written = path.clone();
        let root = self.attach.files.lock().unwrap().as_ref().map(|f| f.cache.clone());
        tokio::task::spawn_blocking(move || -> Result<(), Fail> {
            crate::core::write_atomic(&written, &bytes).map_err(|_| Fail::Refused("unreadable".into()))?;
            if let Some(root) = root {
                evict(&root, CACHE_LIMIT, &written);
            }
            Ok(())
        })
        .await
        .map_err(|_| Fail::Invalid)??;
        Ok((path, attachment))
    }

    /// The file for a game: its path, type, name and size; a WebP as a PNG copy beside it (the game reads PNG, JPEG and
    /// GIF), at most 2048 px a side.
    /// Its bytes are judged first ([`received_verdict`]): a file that isn't what any kind allows never reaches a game, and
    /// its name always ends in an extension that fits ([`saved_name`]).
    pub async fn game_attachment(&self, mc: &dyn Minecraft, id: &str) -> Result<Value, Fail> {
        let (path, attachment) = self.attachment_file(mc, id).await?;
        let (read, judged) = (path.clone(), attachment.clone());
        let (kind, mime, size) = tokio::task::spawn_blocking(move || -> Result<(String, String, u64), Fail> {
            let bytes = std::fs::read(&read).map_err(|_| Fail::Refused("unreadable".into()))?;
            let (kind, mime) = received_verdict(&judged, &bytes).ok_or(Fail::Refused("blocked_type".into()))?;
            Ok((kind, mime, bytes.len() as u64))
        })
        .await
        .map_err(|_| Fail::Invalid)??;
        if mime != "image/webp" {
            let name = saved_name(&attachment.name, &kind, &mime);
            return Ok(json!({ "path": path.display().to_string(), "type": mime, "name": name, "size": size }));
        }
        let png = path.with_file_name(format!("{}.png", attachment.id));
        let made = png.clone();
        let size = tokio::task::spawn_blocking(move || -> Result<u64, Fail> {
            if let Some(meta) = std::fs::metadata(&made).ok().filter(|m| m.len() > 0) {
                return Ok(meta.len());
            }
            let bytes = std::fs::read(&path).map_err(|_| Fail::Refused("unreadable".into()))?;
            let png = crate::partners::game::webp_to_png(&bytes, 2048, 2048).ok_or(Fail::Refused("unreadable".into()))?;
            crate::core::write_atomic(&made, &png).map_err(|_| Fail::Refused("unreadable".into()))?;
            Ok(png.len() as u64)
        })
        .await
        .map_err(|_| Fail::Invalid)??;
        let name = saved_name(&attachment.name, "image", "image/png");
        Ok(json!({ "path": png.display().to_string(), "type": "image/png", "name": name, "size": size }))
    }

    /// Saves the file into the player's Downloads folder (a new name beside one already there, never over it) and shows
    /// it in the file manager. Answers where it went. Saved under [`saved_name`] for what its bytes really are
    /// ([`received_verdict`]); a file that is none of the kinds allowed is refused (`blocked_type`).
    pub async fn save_to_downloads(&self, mc: &dyn Minecraft, id: &str) -> Result<String, Fail> {
        let (path, attachment) = self.attachment_file(mc, id).await?;
        let files = self.attach.files.lock().unwrap().clone().ok_or(Fail::NotConfigured)?;
        let folder = files.downloads.clone().ok_or(Fail::Refused("unreadable".into()))?;
        let saved = tokio::task::spawn_blocking(move || -> Result<PathBuf, Fail> {
            let bytes = std::fs::read(&path).map_err(|_| Fail::Refused("unreadable".into()))?;
            let (kind, mime) = received_verdict(&attachment, &bytes).ok_or(Fail::Refused("blocked_type".into()))?;
            write_unique(&bytes, &folder, &saved_name(&attachment.name, &kind, &mime))
        })
        .await
        .map_err(|_| Fail::Invalid)??;
        if let Some(reveal) = files.reveal {
            reveal(&saved);
        }
        Ok(saved.display().to_string())
    }
}

/// Writes `bytes` into `folder` as `name`, or `name (1)`, `name (2)`… when taken; never over a file.
pub fn write_unique(bytes: &[u8], folder: &Path, name: &str) -> Result<PathBuf, Fail> {
    std::fs::create_dir_all(folder).map_err(|_| Fail::Refused("unreadable".into()))?;
    let (stem, ext) = match name.rfind('.').filter(|at| *at > 0) {
        Some(at) => (&name[..at], &name[at..]),
        None => (name, ""),
    };
    for n in 0..1000 {
        let candidate = if n == 0 { folder.join(name) } else { folder.join(format!("{stem} ({n}){ext}")) };
        match std::fs::OpenOptions::new().write(true).create_new(true).open(&candidate) {
            Ok(mut file) => {
                use std::io::Write;
                if file.write_all(bytes).is_err() {
                    drop(file);
                    let _ = std::fs::remove_file(&candidate);
                    return Err(Fail::Refused("unreadable".into()));
                }
                return Ok(candidate);
            }
            Err(e) if e.kind() == std::io::ErrorKind::AlreadyExists => continue,
            Err(_) => return Err(Fail::Refused("unreadable".into())),
        }
    }
    Err(Fail::Refused("unreadable".into()))
}

/// Keeps the files under `root` (every project's folder) within `limit` bytes: the least recently used go first, never
/// `keep`.
pub fn evict(root: &Path, limit: u64, keep: &Path) {
    let mut files: Vec<(std::time::SystemTime, u64, PathBuf)> = Vec::new();
    let Ok(projects) = std::fs::read_dir(root) else { return };
    for project in projects.flatten().filter(|e| e.file_type().is_ok_and(|t| t.is_dir())) {
        let Ok(entries) = std::fs::read_dir(project.path()) else { continue };
        for entry in entries.flatten() {
            let Ok(meta) = entry.metadata() else { continue };
            if meta.is_file() {
                files.push((meta.modified().unwrap_or(std::time::UNIX_EPOCH), meta.len(), entry.path()));
            }
        }
    }
    let mut total: u64 = files.iter().map(|f| f.1).sum();
    if total <= limit {
        return;
    }
    files.sort_by_key(|f| f.0);
    for (_, size, path) in files {
        if total <= limit {
            break;
        }
        if path == keep {
            continue;
        }
        if std::fs::remove_file(&path).is_ok() {
            total = total.saturating_sub(size);
        }
    }
}

/// Sends a game's queued files, one at a time, for as long as the app runs (once, at start-up).
pub async fn run_uploads(social: &Social, mc: &dyn Minecraft) {
    loop {
        match social.next_upload() {
            Some(job) if job.group => {
                let _ = social.send_group_job(mc, job, true).await;
            }
            Some(job) => {
                let _ = social.send_job(mc, job, true).await;
            }
            None => social.attach.queued.notified().await,
        }
    }
}

/// A job for the file at `path` to `to`, checked now: the file's refusal (`too_large`, `blocked_type`, `empty`,
/// `unreadable`) or the arguments' (`not_friends`, `too_long`, `invalid`). Blocking (reads the file).
pub fn prepare_upload(to: &str, path: &str, body: &str, sensitive: bool, client_id: &str) -> Result<UploadJob, Fail> {
    let to = canonical(to).ok_or(Fail::Refused("not_friends".into()))?;
    let body = body.trim();
    if body.chars().count() > MAX_BODY {
        return Err(Fail::Refused("too_long".into()));
    }
    // The sender's id for it (a UUID), kept for its retries.
    let client_id = client_id.to_ascii_lowercase();
    if !crate::store::is_uuid(&client_id) {
        return Err(Fail::Refused("invalid".into()));
    }
    let (file, bytes) = check_path(Path::new(path));
    match (file.error.clone(), bytes) {
        (None, Some(bytes)) => Ok(UploadJob { client_id, to, body: body.to_owned(), sensitive, file, bytes: Arc::new(bytes), group: false }),
        (error, _) => Err(Fail::Refused(error.unwrap_or_else(|| "unreadable".into()))),
    }
}

/// [`prepare_upload`] off the async threads.
pub async fn prepare(to: String, path: String, body: String, sensitive: bool, client_id: String) -> Result<UploadJob, Fail> {
    tokio::task::spawn_blocking(move || prepare_upload(&to, &path, &body, sensitive, &client_id)).await.map_err(|_| Fail::Invalid)?
}

/// [`prepare_upload`] for a file to a group (`group`: its id).
pub fn prepare_group_upload(group: &str, path: &str, body: &str, sensitive: bool, client_id: &str) -> Result<UploadJob, Fail> {
    let mut job = prepare_upload(group, path, body, sensitive, client_id).map_err(|f| if f == Fail::Refused("not_friends".into()) { Fail::Refused("not_found".into()) } else { f })?;
    job.group = true;
    Ok(job)
}

/// [`prepare_group_upload`] off the async threads.
pub async fn prepare_group(group: String, path: String, body: String, sensitive: bool, client_id: String) -> Result<UploadJob, Fail> {
    tokio::task::spawn_blocking(move || prepare_group_upload(&group, &path, &body, sensitive, &client_id)).await.map_err(|_| Fail::Invalid)?
}

// ---------- in the app ----------

/// Files dropped on the chat (at most 10), checked.
#[tauri::command]
pub async fn social_attach_check(paths: Vec<String>) -> CmdResult<Vec<CheckedFile>> {
    tauri::async_runtime::spawn_blocking(move || paths.iter().take(10).map(|p| check_path(Path::new(p)).0).collect())
        .await
        .map_err(|e| e.to_string())
}

/// The system's open dialog for one file to send, checked. None when cancelled.
#[tauri::command]
pub async fn social_attach_pick(window: tauri::Window) -> CmdResult<Option<CheckedFile>> {
    let picked = tauri::async_runtime::spawn_blocking(move || {
        rfd::FileDialog::new().set_title("Send a file").add_filter("Pictures, videos, schematics, packs and text", &PICKER_EXTENSIONS).set_parent(&window).pick_file()
    })
    .await
    .map_err(|_| "Could not open the file picker".to_owned())?;
    let Some(path) = picked else { return Ok(None) };
    let checked = tauri::async_runtime::spawn_blocking(move || check_path(&path).0).await.map_err(|e| e.to_string())?;
    Ok(Some(checked))
}

/// Sends the file at `path` to `to` with `body` (may be empty): uploaded with progress (`social:upload`), then sent. The
/// same `clientId` on a retry: a file already uploaded isn't uploaded again, and the message is never stored twice.
#[tauri::command]
pub async fn social_attach_send(app: AppHandle, state: State<'_, AppState>, to: String, path: String, body: Option<String>, client_id: String, sensitive: Option<bool>) -> CmdResult<Message> {
    let social = &state.social;
    let job = prepare(to, path, body.unwrap_or_default(), sensitive.unwrap_or(false), client_id).await.map_err(|f| f.code())?;
    let message = social.send_file(&interactive(&app), job).await.map_err(|f| f.code())?;
    publish(&app, social);
    Ok(message)
}

/// False while the Store is known to have no attachment routes yet (it said so in the last 10 minutes): the chat hides its
/// attach button. True until a send finds out.
#[tauri::command]
pub fn social_attach_available(state: State<'_, AppState>) -> bool {
    state.social.files_available()
}

/// Stops an upload on its way. True when there was one.
#[tauri::command]
pub fn social_attach_cancel(state: State<'_, AppState>, client_id: String) -> bool {
    state.social.cancel_upload(&client_id)
}

/// A message's file as raw bytes (a picture shown in the chat, a text preview), downloaded first if needed.
#[tauri::command]
pub async fn social_attachment_bytes(app: AppHandle, state: State<'_, AppState>, id: String) -> CmdResult<tauri::ipc::Response> {
    let (path, _) = state.social.attachment_file(&interactive(&app), &id).await.map_err(|f| f.code())?;
    let bytes = tokio::fs::read(&path).await.map_err(|_| "unreadable".to_owned())?;
    Ok(tauri::ipc::Response::new(bytes))
}

/// Saves a message's file where the player chooses (the system's save dialog, starting in Downloads with the file's
/// name). None when cancelled.
#[tauri::command]
pub async fn social_attachment_save(app: AppHandle, window: tauri::Window, state: State<'_, AppState>, id: String) -> CmdResult<Option<String>> {
    let (path, attachment) = state.social.attachment_file(&interactive(&app), &id).await.map_err(|f| f.code())?;
    let bytes = tokio::fs::read(&path).await.map_err(|_| "unreadable".to_owned())?;
    let (kind, mime) = received_verdict(&attachment, &bytes).ok_or_else(|| "blocked_type".to_owned())?;
    let folder = app.path().download_dir().ok();
    let name = saved_name(&attachment.name, &kind, &mime);
    let picked = tauri::async_runtime::spawn_blocking(move || {
        let mut dialog = rfd::FileDialog::new().set_title("Save file").set_file_name(name).set_parent(&window);
        if let Some(folder) = folder {
            dialog = dialog.set_directory(folder);
        }
        dialog.save_file()
    })
    .await
    .map_err(|_| "Could not open the save dialog".to_owned())?;
    let Some(target) = picked else { return Ok(None) };
    tokio::fs::write(&target, &bytes).await.map_err(|_| "unreadable".to_owned())?;
    Ok(Some(target.display().to_string()))
}

/// The app's side at start-up: where files go, where progress goes, and the task that sends a game's files.
pub fn start(app: &AppHandle) {
    let state = app.state::<AppState>();
    let opener = app.clone();
    state.social.set_files(Files {
        cache: state.paths.root.join("friends").join("files"),
        downloads: app.path().download_dir().ok(),
        reveal: Some(Arc::new(move |path: &Path| {
            use tauri_plugin_opener::OpenerExt;
            let _ = opener.opener().reveal_item_in_dir(path);
        })),
    });
    let window = app.clone();
    state.social.set_upload_out(move |view| {
        let _ = window.emit("social:upload", view);
    });
    let uploads = app.clone();
    tauri::async_runtime::spawn(async move {
        let state = uploads.state::<AppState>();
        run_uploads(&state.social, &interactive(&uploads)).await;
    });
}
