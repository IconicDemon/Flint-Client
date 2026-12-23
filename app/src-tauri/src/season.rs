//! Flint's seasonal looks (winter, Christmas, New Year): the shared contract's config (FlintQA/winter-26/theme/
//! SEASON-CONTRACT.md), kept equal to app/src/lib/season.ts and the game runtime.
//!
//! - `season_get` answers at once with the last good remote copy or the built-in dates, plus the QA preview
//!   (`FLINT_SEASON_PREVIEW`), so start-up never waits.
//! - `season_refresh` asks Flint's public `site-data` release for `season.json` (3 s at most): a good copy is kept as
//!   the last good one, a missing file (404) means the built-in dates, anything else keeps the last good copy.
//! - Each launch passes the effective config, the "Seasonal effects" setting and the preview to the game as `-D` options.

use std::time::Duration;

use base64::Engine;
use serde_json::{json, Value};
use tauri::State;

use crate::core::{read_json_opt, write_json, AppState, CmdResult};

/// Next to release-notes.json in the same public `site-data` release (crate::data::RELEASE_FEED).
pub(crate) const SEASON_FEED: &str = "https://github.com/IconicDemon/Flint-Client/releases/download/site-data/season.json";

const FETCH_TIMEOUT: Duration = Duration::from_secs(3);
const IDS: [&str; 3] = ["winter", "christmas", "newyear"];

/// The built-in dates: exactly the contract's default JSON.
pub fn default_config() -> Value {
    json!({ "v": 1, "enabled": true, "windows": [
        { "id": "winter", "from": "12-01T00:00", "until": "01-02T00:00" },
        { "id": "christmas", "from": "12-24T00:00", "until": "12-27T00:00" },
        { "id": "newyear", "from": "12-31T00:00", "until": "01-02T00:00" },
    ] })
}

/// `MM-DDTHH:mm` (or with `:ss` when `seconds`) that is a real day and time.
fn stamp_ok(text: &str, seconds: bool) -> bool {
    let b = text.as_bytes();
    let len_ok = b.len() == 11 || (seconds && b.len() == 14 && b[11] == b':');
    if !len_ok || b[2] != b'-' || b[5] != b'T' || b[8] != b':' {
        return false;
    }
    let num = |from: usize| text.get(from..from + 2).filter(|s| s.bytes().all(|c| c.is_ascii_digit())).and_then(|s| s.parse::<u32>().ok());
    let (Some(month), Some(day), Some(hour), Some(minute)) = (num(0), num(3), num(6), num(9)) else {
        return false;
    };
    let second_ok = b.len() == 11 || num(12).is_some_and(|s| s <= 59);
    let days = [31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31];
    (1..=12).contains(&month) && (1..=days[month as usize - 1]).contains(&day) && hour <= 23 && minute <= 59 && second_ok
}

/// A config of the contract's shape, checked field by field and rebuilt with only its known fields; else None.
pub fn valid_config(raw: &Value) -> Option<Value> {
    if raw["v"].as_u64() != Some(1) {
        return None;
    }
    let enabled = raw["enabled"].as_bool()?;
    let list = raw["windows"].as_array().filter(|l| l.len() <= 16)?;
    let mut windows = Vec::with_capacity(list.len());
    for w in list {
        let id = w["id"].as_str().filter(|id| IDS.contains(id))?;
        let from = w["from"].as_str().filter(|s| stamp_ok(s, false))?;
        let until = w["until"].as_str().filter(|s| stamp_ok(s, false) && *s != from)?;
        windows.push(json!({ "id": id, "from": from, "until": until }));
    }
    Some(json!({ "v": 1, "enabled": enabled, "windows": windows }))
}

/// `<id>[@MM-DDTHH:mm[:ss]]`, id one of the seasons or `off`.
pub fn valid_preview(text: &str) -> Option<String> {
    let text = text.trim();
    let (id, at) = match text.split_once('@') {
        Some((id, at)) => (id, Some(at)),
        None => (text, None),
    };
    let id_ok = id == "off" || IDS.contains(&id);
    (id_ok && at.is_none_or(|at| stamp_ok(at, true))).then(|| text.to_string())
}

/// The preview as the game reads it (the contract's `MM-DDTHH:mm`, seconds dropped).
fn game_preview(preview: &str) -> String {
    match preview.split_once('@') {
        Some((id, at)) if at.len() == 14 => format!("{id}@{}", &at[..11]),
        _ => preview.to_string(),
    }
}

pub fn encode(config: &Value) -> String {
    base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(serde_json::to_vec(config).unwrap_or_default())
}

fn preview_env() -> Option<String> {
    std::env::var("FLINT_SEASON_PREVIEW").ok().as_deref().and_then(valid_preview)
}

fn cache_path(state: &AppState) -> std::path::PathBuf {
    state.paths.cache().join("season.json")
}

/// The last good remote copy, else the built-in dates.
pub fn effective(state: &AppState) -> (Value, &'static str) {
    match read_json_opt::<Value>(&cache_path(state)).as_ref().and_then(valid_config) {
        Some(config) => (config, "cache"),
        None => (default_config(), "builtin"),
    }
}

/// Settings → Appearance → Seasonal effects (on unless turned off).
fn effects_on(settings: &Value) -> bool {
    settings["seasonalEffects"].as_bool().unwrap_or(true)
}

/// The game's options for this launch: the effective config, effects on/off, and the QA preview when it is set.
pub fn jvm_args(config: &Value, settings: &Value, preview: Option<&str>) -> Vec<String> {
    let mut args = vec![
        format!("-Dflint.season.config={}", encode(config)),
        format!("-Dflint.season.effects={}", if effects_on(settings) { "on" } else { "off" }),
    ];
    if let Some(preview) = preview {
        args.push(format!("-Dflint.season.preview={}", game_preview(preview)));
    }
    args
}

/// [jvm_args] for a launch from Flint's state.
pub fn launch_args(state: &AppState) -> Vec<String> {
    let (config, _) = effective(state);
    jvm_args(&config, &crate::data::load_settings(state), preview_env().as_deref())
}

#[tauri::command]
pub fn season_get(state: State<'_, AppState>) -> Value {
    let (config, source) = effective(&state);
    json!({ "config": config, "source": source, "preview": preview_env() })
}

/// What a fetched answer means: Some(config) to keep, None for "use the built-in dates" (404), Err to keep the last copy.
fn answer(status: u16, body: &str) -> Result<Option<Value>, ()> {
    match status {
        404 => Ok(None),
        200..=299 => serde_json::from_str::<Value>(body).ok().as_ref().and_then(valid_config).map(Some).ok_or(()),
        _ => Err(()),
    }
}

#[tauri::command]
pub async fn season_refresh(state: State<'_, AppState>) -> CmdResult<Value> {
    let fetched = tokio::time::timeout(FETCH_TIMEOUT, crate::core::get_body(&state.http, SEASON_FEED, Some("application/json"))).await;
    if let Ok(Ok((status, body))) = fetched {
        match answer(status.as_u16(), &body) {
            Ok(Some(config)) => {
                let _ = write_json(&cache_path(&state), &config);
                return Ok(json!({ "config": config, "source": "remote", "preview": preview_env() }));
            }
            Ok(None) => {
                let _ = std::fs::remove_file(cache_path(&state));
                return Ok(json!({ "config": default_config(), "source": "builtin", "preview": preview_env() }));
            }
            Err(()) => {}
        }
    }
    Ok(season_get(state))
}

// ---------- The Village loop's files ----------

/// Home's looping wallpapers (the winter Village video, and animated wallpapers), served from the files installed beside
/// Flint (`resources/season/`, `resources/wallpapers/live/`), never from the network. Byte ranges are answered, so the web
/// view seeks and loops a file like a local one with no re-download.
pub const MEDIA_SCHEME: &str = "flint-media";
/// The most one answer carries for an open-ended range; the player asks again for the rest.
const MEDIA_CHUNK: u64 = 4 * 1024 * 1024;

static MEDIA_DIRS: std::sync::OnceLock<[std::path::PathBuf; 2]> = std::sync::OnceLock::new();

pub fn set_resource_dir(resources: std::path::PathBuf) {
    let _ = MEDIA_DIRS.set([resources.join("season"), resources.join("wallpapers").join("live")]);
}

/// Whether `name` may be served: a plain loop file name (lowercase letters, digits, `-` and `_`, then `.mp4` or
/// `.webm`), so nothing but a loop in the two media folders can ever be named (no path, no other file).
pub fn media_name_ok(name: &str) -> bool {
    let Some((stem, ext)) = name.rsplit_once('.') else {
        return false;
    };
    matches!(ext, "mp4" | "webm") && (1..=64).contains(&stem.len()) && stem.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-' || b == b'_')
}

/// `bytes=a-b`, `bytes=a-` or `bytes=-n` against a file of `len` bytes: the first and last byte to send.
fn byte_range(header: &str, len: u64) -> Option<(u64, u64)> {
    let spec = header.trim().strip_prefix("bytes=")?;
    if spec.contains(',') || len == 0 {
        return None;
    }
    let (a, b) = spec.split_once('-')?;
    let (start, end) = match (a.trim(), b.trim()) {
        ("", n) => {
            let n: u64 = n.parse().ok()?;
            (len.saturating_sub(n), len - 1)
        }
        (a, "") => {
            let a: u64 = a.parse().ok()?;
            (a, (a + MEDIA_CHUNK - 1).min(len - 1))
        }
        (a, b) => (a.parse().ok()?, b.parse::<u64>().ok()?.min(len - 1)),
    };
    (start <= end && start < len).then_some((start, end))
}

/// The answer for `path` (`/village-loop.mp4`) and the request's Range header.
pub fn serve_media(path: &str, range: Option<&str>) -> tauri::http::Response<Vec<u8>> {
    use std::io::{Read, Seek, SeekFrom};
    let empty = |status: u16| tauri::http::Response::builder().status(status).body(Vec::new()).expect("static response is valid");
    let name = path.trim_start_matches('/');
    let Some(path) = MEDIA_DIRS.get().filter(|_| media_name_ok(name)).and_then(|dirs| dirs.iter().map(|dir| dir.join(name)).find(|p| p.is_file())) else {
        return empty(404);
    };
    let Ok(mut file) = std::fs::File::open(path) else {
        return empty(404);
    };
    let len = file.metadata().map(|m| m.len()).unwrap_or(0);
    let kind = if name.ends_with(".webm") { "video/webm" } else { "video/mp4" };
    let (start, end, partial) = match range {
        Some(header) => match byte_range(header, len) {
            Some((start, end)) => (start, end, true),
            None => {
                return tauri::http::Response::builder()
                    .status(416)
                    .header("Content-Range", format!("bytes */{len}"))
                    .body(Vec::new())
                    .expect("static response is valid")
            }
        },
        None => (0, len.saturating_sub(1), false),
    };
    let mut body = vec![0; (end + 1 - start) as usize];
    if len == 0 || file.seek(SeekFrom::Start(start)).is_err() || file.read_exact(&mut body).is_err() {
        return empty(500);
    }
    let mut response = tauri::http::Response::builder()
        .status(if partial { 206 } else { 200 })
        .header("Content-Type", kind)
        .header("Accept-Ranges", "bytes")
        .header("Content-Length", body.len().to_string())
        .header("Cache-Control", "max-age=31536000, immutable")
        // Linux fetches the loop into a blob: URL (WebKitGTK plays no <video> from a custom scheme).
        .header("Access-Control-Allow-Origin", "*");
    if partial {
        response = response.header("Content-Range", format!("bytes {start}-{end}/{len}"));
    }
    response.body(body).expect("static response is valid")
}

/// Linux: WebKitGTK plays no <video> from a custom scheme (and a fetch of one into a blob arrives damaged), so there
/// the loops are served on 127.0.0.1 by this small server: a random port and a random path token, the same four
/// files only, GET with byte ranges, one short-lived thread per connection. Started on first use.
static LOCAL_BASE: std::sync::OnceLock<Option<String>> = std::sync::OnceLock::new();

pub fn local_media_base() -> Option<String> {
    LOCAL_BASE
        .get_or_init(|| {
            use rand::Rng;
            let listener = std::net::TcpListener::bind(("127.0.0.1", 0)).ok()?;
            let port = listener.local_addr().ok()?.port();
            let token: String = rand::thread_rng().sample_iter(&rand::distributions::Alphanumeric).take(24).map(char::from).collect();
            let prefix = format!("/{token}/");
            std::thread::Builder::new()
                .name("flint-season-media".into())
                .spawn(move || {
                    for stream in listener.incoming().flatten() {
                        let prefix = prefix.clone();
                        let _ = std::thread::Builder::new().name("flint-season-media-conn".into()).spawn(move || answer_local(stream, &prefix));
                    }
                })
                .ok()?;
            Some(format!("http://127.0.0.1:{port}/{token}/"))
        })
        .clone()
}

fn answer_local(mut stream: std::net::TcpStream, prefix: &str) {
    use std::io::{Read, Write};
    let _ = stream.set_read_timeout(Some(std::time::Duration::from_secs(10)));
    let mut buf = Vec::with_capacity(2048);
    let mut chunk = [0u8; 2048];
    while !buf.windows(4).any(|w| w == b"\r\n\r\n") {
        match stream.read(&mut chunk) {
            Ok(0) | Err(_) => return,
            Ok(n) => buf.extend_from_slice(&chunk[..n]),
        }
        if buf.len() > 16 * 1024 {
            return;
        }
    }
    let head = String::from_utf8_lossy(&buf);
    let mut lines = head.split("\r\n");
    let mut first = lines.next().unwrap_or("").split_whitespace();
    let (method, target) = (first.next().unwrap_or(""), first.next().unwrap_or(""));
    let range = lines.find_map(|l| l.split_once(':').filter(|(k, _)| k.trim().eq_ignore_ascii_case("range")).map(|(_, v)| v.trim().to_owned()));
    let response = match target.strip_prefix(prefix) {
        Some(name) if method == "GET" || method == "HEAD" => serve_media(name, range.as_deref()),
        _ => tauri::http::Response::builder().status(404).body(Vec::new()).expect("static response is valid"),
    };
    let status = response.status();
    let mut out = format!("HTTP/1.1 {} {}\r\n", status.as_u16(), status.canonical_reason().unwrap_or(""));
    for (k, v) in response.headers() {
        if let Ok(v) = v.to_str() {
            out.push_str(&format!("{k}: {v}\r\n"));
        }
    }
    if !response.headers().contains_key("content-length") {
        out.push_str(&format!("Content-Length: {}\r\n", response.body().len()));
    }
    out.push_str("Connection: close\r\n\r\n");
    if stream.write_all(out.as_bytes()).is_ok() && method != "HEAD" {
        let _ = stream.write_all(response.body());
    }
    let _ = stream.flush();
}

/// Linux only: where Home plays the loop from (see `local_media_base`); None elsewhere.
#[tauri::command]
pub fn season_media_base() -> Option<String> {
    if cfg!(target_os = "linux") {
        local_media_base()
    } else {
        None
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn the_local_server_answers_ranges_and_only_with_its_token() {
        use std::io::{Read, Write};
        let dir = std::env::temp_dir().join(format!("flint-season-media-test-{}", std::process::id()));
        std::fs::create_dir_all(dir.join("season")).unwrap();
        let data: Vec<u8> = (0..300_000u32).map(|i| (i * 7 % 251) as u8).collect();
        std::fs::write(dir.join("season").join("village-loop-720.webm"), &data).unwrap();
        set_resource_dir(dir.clone());
        let base = local_media_base().unwrap();
        let get = |path: &str, range: Option<&str>| {
            let addr = base.trim_start_matches("http://").split('/').next().unwrap().to_owned();
            let mut s = std::net::TcpStream::connect(addr).unwrap();
            let extra = range.map(|r| format!("Range: {r}\r\n")).unwrap_or_default();
            write!(s, "GET {path} HTTP/1.1\r\nHost: x\r\n{extra}\r\n").unwrap();
            let mut out = Vec::new();
            s.read_to_end(&mut out).unwrap();
            let split = out.windows(4).position(|w| w == b"\r\n\r\n").unwrap();
            (String::from_utf8_lossy(&out[..split]).into_owned(), out[split + 4..].to_vec())
        };
        let path = format!("/{}village-loop-720.webm", base.splitn(4, '/').nth(3).unwrap());
        let (head, body) = get(&path, None);
        assert!(head.starts_with("HTTP/1.1 200"), "{head}");
        assert_eq!(body, data, "the whole file, byte for byte");
        let (head, body) = get(&path, Some("bytes=1000-1999"));
        assert!(head.starts_with("HTTP/1.1 206") && head.contains("bytes 1000-1999/300000"), "{head}");
        assert_eq!(body, data[1000..2000]);
        let (head, _) = get("/village-loop-720.webm", None);
        assert!(head.starts_with("HTTP/1.1 404"), "no token, no file: {head}");
        let _ = std::fs::remove_dir_all(dir);
    }

    use super::*;

    #[test]
    fn the_default_is_the_contracts_json_and_round_trips_base64url() {
        let text = r#"{"v":1,"enabled":true,"windows":[{"id":"winter","from":"12-01T00:00","until":"01-02T00:00"},{"id":"christmas","from":"12-24T00:00","until":"12-27T00:00"},{"id":"newyear","from":"12-31T00:00","until":"01-02T00:00"}]}"#;
        assert_eq!(default_config(), serde_json::from_str::<Value>(text).unwrap());
        let encoded = encode(&default_config());
        assert!(encoded.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_'), "URL-safe, no padding");
        let back = base64::engine::general_purpose::URL_SAFE_NO_PAD.decode(encoded).unwrap();
        assert_eq!(serde_json::from_slice::<Value>(&back).unwrap(), default_config());
    }

    #[test]
    fn winter_ends_with_january_first() {
        // Owner, 12-20: every winter look is gone once January 1 ends (it was Jan 15 10:00). The launcher and the game
        // decide on the player's clock from these dates; New Year ends at the same moment.
        let windows = default_config()["windows"].as_array().unwrap().clone();
        let until = |id: &str| windows.iter().find(|w| w["id"] == id).and_then(|w| w["until"].as_str()).map(str::to_owned);
        assert_eq!(until("winter").as_deref(), Some("01-02T00:00"));
        assert_eq!(until("newyear").as_deref(), Some("01-02T00:00"));
        assert_eq!(valid_config(&default_config()), Some(default_config()));
    }

    #[test]
    fn the_feed_sits_next_to_the_release_notes() {
        let base = |url: &str| url.rsplit_once('/').unwrap().0.to_string();
        assert_eq!(base(SEASON_FEED), base(crate::data::RELEASE_FEED));
        assert!(SEASON_FEED.ends_with("/season.json"));
    }

    #[test]
    fn configs_are_checked_field_by_field() {
        assert_eq!(valid_config(&default_config()), Some(default_config()));
        let mut extra = default_config();
        extra["more"] = json!(1);
        assert_eq!(valid_config(&extra), Some(default_config()), "unknown fields dropped");
        assert_eq!(valid_config(&json!({ "v": 1, "enabled": false, "windows": [] })), Some(json!({ "v": 1, "enabled": false, "windows": [] })));
        for bad in [
            json!(null),
            json!({ "v": 2, "enabled": true, "windows": [] }),
            json!({ "v": 1, "enabled": "yes", "windows": [] }),
            json!({ "v": 1, "enabled": true }),
            json!({ "v": 1, "enabled": true, "windows": [{ "id": "easter", "from": "04-01T00:00", "until": "04-02T00:00" }] }),
            json!({ "v": 1, "enabled": true, "windows": [{ "id": "winter", "from": "02-30T00:00", "until": "03-01T00:00" }] }),
            json!({ "v": 1, "enabled": true, "windows": [{ "id": "winter", "from": "12-01T24:00", "until": "01-01T00:00" }] }),
            json!({ "v": 1, "enabled": true, "windows": [{ "id": "winter", "from": "12-01T00:00", "until": "12-01T00:00" }] }),
            json!({ "v": 1, "enabled": true, "windows": [{ "id": "winter", "from": "12-01T00:00:00", "until": "12-02T00:00" }] }),
        ] {
            assert_eq!(valid_config(&bad), None, "{bad}");
        }
    }

    #[test]
    fn previews_are_checked_and_forwarded_in_the_contracts_form() {
        assert_eq!(valid_preview("christmas").as_deref(), Some("christmas"));
        assert_eq!(valid_preview("off").as_deref(), Some("off"));
        assert_eq!(valid_preview("newyear@12-31T23:59:50").as_deref(), Some("newyear@12-31T23:59:50"));
        assert_eq!(valid_preview("winter@01-15T10:00").as_deref(), Some("winter@01-15T10:00"));
        for bad in ["", "summer", "winter@13-01T00:00", "winter@12-01", "winter@12-01T00:00@x", "winter@12-31T23:59:60"] {
            assert_eq!(valid_preview(bad), None, "{bad}");
        }
        assert_eq!(game_preview("newyear@12-31T23:59:50"), "newyear@12-31T23:59");
        assert_eq!(game_preview("christmas"), "christmas");
    }

    #[test]
    fn the_game_gets_the_config_the_effects_switch_and_the_preview() {
        let config = default_config();
        let args = jvm_args(&config, &json!({}), None);
        assert_eq!(args, [format!("-Dflint.season.config={}", encode(&config)), "-Dflint.season.effects=on".to_string()]);
        assert_eq!(jvm_args(&config, &json!({ "seasonalEffects": false }), None)[1], "-Dflint.season.effects=off");
        assert_eq!(jvm_args(&config, &json!({ "seasonalEffects": true }), Some("newyear@12-31T23:59:50"))[2], "-Dflint.season.preview=newyear@12-31T23:59");
        assert!(args.iter().all(|a| !a.contains(' ')), "one argument each, nothing to quote");
    }

    #[test]
    fn media_ranges_are_answered_like_a_local_file() {
        let len = 10 * MEDIA_CHUNK;
        assert_eq!(byte_range("bytes=0-99", len), Some((0, 99)));
        assert_eq!(byte_range("bytes=0-", len), Some((0, MEDIA_CHUNK - 1)), "open-ended: one chunk");
        assert_eq!(byte_range("bytes=100-", 150), Some((100, 149)));
        assert_eq!(byte_range("bytes=-50", 150), Some((100, 149)));
        assert_eq!(byte_range("bytes=140-999", 150), Some((140, 149)));
        for bad in ["bytes=150-", "bytes=9-3", "items=0-1", "bytes=0-1,4-5", "bytes=x-"] {
            assert_eq!(byte_range(bad, 150), None, "{bad}");
        }
        assert_eq!(serve_media("/../secret.txt", None).status(), 404);
        assert_eq!(serve_media("/other.mp4", Some("bytes=0-1")).status(), 404);
    }

    #[test]
    fn only_plain_loop_names_can_be_served() {
        for ok in ["village-loop.mp4", "village-loop-720.webm", "aurora_night-1080.webm", "a.mp4"] {
            assert!(media_name_ok(ok), "{ok}");
        }
        for bad in ["../secret.mp4", "..\\secret.mp4", "season/village-loop.mp4", "Village.mp4", "loop.mp4.exe", "loop.png", ".mp4", "loop", "loop.MP4", "a b.mp4", "c:loop.mp4"] {
            assert!(!media_name_ok(bad), "{bad}");
        }
    }

    #[test]
    fn a_missing_file_means_the_built_in_dates_and_a_bad_answer_keeps_the_last_copy() {
        assert_eq!(answer(404, ""), Ok(None));
        assert_eq!(answer(200, &default_config().to_string()), Ok(Some(default_config())));
        assert_eq!(answer(200, r#"{"v":1,"enabled":false,"windows":[]}"#), Ok(Some(json!({ "v": 1, "enabled": false, "windows": [] }))), "kill switch");
        assert_eq!(answer(200, "<html>"), Err(()));
        assert_eq!(answer(500, ""), Err(()));
        assert_eq!(answer(403, ""), Err(()));
    }
}
