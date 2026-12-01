//! "Support a creator" (Store contract "Creator referral links" > "Launcher contract", release-105/round16/contracts.md).
//! The player types a creator's code (or handle, or an old code/handle: an alias); `GET /api/v1/referral/?ref=<typed>`
//! answers `200 { ok: true, creator: { code, name, username } }` (`code` is always the creator's current code) or
//! `404 { ok: false }`. The launcher keeps `{ code, name, username, savedAt }` for 30 days: a new code replaces it (last
//! touch), Remove clears it. While one is kept, every Store page the launcher opens in the browser gets `ref=<code>` (the
//! browser then remembers it and card checkout credits that creator), and a launcher card checkout would send it as
//! `creatorCode`. Until the Store deploys the endpoint every lookup is a 404 or offline: both are told plainly, nothing breaks.
use super::*;

/// How long a supported creator is kept: 30 days, as the Store's `flint_ref` cookie.
pub const LAPSE_SECS: u64 = 30 * 24 * 3600;
const FILE: &str = "supported-creator.json";

/// The creator the player supports.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Supported {
    pub code: String,
    pub name: String,
    #[serde(default)]
    pub username: String,
    /// When it was chosen (seconds since 1970); it lapses [`LAPSE_SECS`] later.
    pub saved_at: u64,
}

/// What a typed code came to.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(tag = "status", rename_all = "camelCase")]
pub enum Support {
    /// The creator, now saved.
    Supported(Supported),
    /// The shape can't be a code or handle (never sent).
    Invalid,
    /// 404: no active creator by that code or handle.
    NotFound,
    /// 429: too many lookups from this network for now.
    Limited,
    /// No answer (offline, or the Store unreachable).
    Offline,
    /// Any other answer (the Store hasn't this lookup yet, or failed).
    Unavailable,
}

fn now_secs() -> u64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0)
}

/// A typed code or handle as sent: trimmed, 3-20 letters, digits or underscores; `None` for anything else.
pub fn normalize_ref(raw: &str) -> Option<String> {
    let t = raw.trim();
    (3..=20).contains(&t.len()).then_some(()).filter(|_| t.chars().all(|c| c.is_ascii_alphanumeric() || c == '_')).map(|_| t.to_owned())
}

/// The Store's answer to a lookup as a [`Support`] (`saved_at` is `now`).
pub fn parse_lookup(status: u16, body: &Value, now: u64) -> Support {
    match status {
        200 if body["ok"] == true => {
            let creator = &body["creator"];
            let code = creator["code"].as_str().unwrap_or_default();
            let name = creator["name"].as_str().map(str::trim).unwrap_or_default();
            let username = creator["username"].as_str().unwrap_or_default();
            let code_ok = (3..=16).contains(&code.len()) && code.chars().all(|c| c.is_ascii_alphanumeric());
            if !code_ok || name.is_empty() || name.chars().count() > 64 || username.len() > 40 {
                return Support::Unavailable;
            }
            Support::Supported(Supported { code: code.to_ascii_uppercase(), name: name.to_owned(), username: username.to_owned(), saved_at: now })
        }
        // The lookup's own "credits no one" is JSON (`{ok: false}`); a 404 page without it is a Store that doesn't have the
        // lookup yet (deployed after this launcher), which must not tell the player their creator doesn't exist.
        404 if body["ok"] == false => Support::NotFound,
        400 => Support::Invalid,
        429 => Support::Limited,
        _ => Support::Unavailable,
    }
}

fn path(state: &AppState) -> std::path::PathBuf {
    state.paths.root.join(FILE)
}

/// The kept creator, unless it has lapsed (then it is forgotten) or the file is unreadable.
pub fn current_at(file: &std::path::Path, now: u64) -> Option<Supported> {
    let bytes = std::fs::read(file).ok()?;
    let kept: Supported = serde_json::from_slice(&bytes).ok()?;
    if now.saturating_sub(kept.saved_at) >= LAPSE_SECS || kept.saved_at > now + 24 * 3600 || normalize_ref(&kept.code).is_none() {
        let _ = std::fs::remove_file(file);
        return None;
    }
    Some(kept)
}

/// The creator the player supports now, if any.
pub fn current(state: &AppState) -> Option<Supported> {
    current_at(&path(state), now_secs())
}

/// `url` with `ref=<code>` added when it is a page of the Store this launcher uses (or the production Store) and has no
/// `ref` of its own; anything else as it was.
pub fn tag_url(url: &str, store_base: &str, code: Option<&str>) -> String {
    let Some(code) = code else { return url.to_owned() };
    let Ok(mut parsed) = Url::parse(url) else { return url.to_owned() };
    let store = Url::parse(store_base).ok();
    let same = |u: &Url| u.scheme() == parsed.scheme() && u.host_str() == parsed.host_str() && u.port_or_known_default() == parsed.port_or_known_default();
    let is_store = store.as_ref().is_some_and(same) || (parsed.scheme() == "https" && parsed.host_str() == Some("store.flintclient.com"));
    if !is_store || parsed.query_pairs().any(|(k, _)| k == "ref") {
        return url.to_owned();
    }
    parsed.query_pairs_mut().append_pair("ref", code);
    parsed.to_string()
}

/// [`tag_url`] with the creator the player supports now and this launcher's Store.
pub fn tag(state: &AppState, url: &str) -> String {
    match current(state) {
        Some(s) => tag_url(url, &state.store.endpoints.store_base(), Some(&s.code)),
        None => url.to_owned(),
    }
}

/// The creator the player supports, if any (lapsed ones are forgotten).
#[tauri::command]
pub fn store_supported_creator(state: State<'_, AppState>) -> Option<Supported> {
    current(&state)
}

/// Looks up the typed code or handle at the Store and, when it names an active creator, keeps that creator (replacing any
/// other: last touch).
#[tauri::command]
pub async fn store_support_creator(state: State<'_, AppState>, code: String) -> CmdResult<Support> {
    let Some(typed) = normalize_ref(&code) else {
        return Ok(Support::Invalid);
    };
    let query: String = url::form_urlencoded::Serializer::new(String::new()).append_pair("ref", &typed).finish();
    let reply = match send(&state, Method::GET, &format!("/api/v1/referral/?{query}"), None, None, None).await {
        Ok(raw) => parse_lookup(raw.status, &raw.body, now_secs()),
        Err(Failure::Offline) => Support::Offline,
        Err(_) => Support::Unavailable,
    };
    if let Support::Supported(s) = &reply {
        crate::core::write_json(&path(&state), s)?;
    }
    Ok(reply)
}

/// Stops supporting a creator.
#[tauri::command]
pub fn store_forget_supported_creator(state: State<'_, AppState>) -> CmdResult<()> {
    match std::fs::remove_file(path(&state)) {
        Ok(()) => Ok(()),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(()),
        Err(_) => Err("Could not remove the supported creator".into()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn a_typed_code_or_handle_is_trimmed_and_checked_before_it_is_sent() {
        assert_eq!(normalize_ref("  NOVA10 "), Some("NOVA10".into()));
        assert_eq!(normalize_ref("nova_cape"), Some("nova_cape".into()));
        assert_eq!(normalize_ref("ab"), None);
        assert_eq!(normalize_ref("has space"), None);
        assert_eq!(normalize_ref("a-b-c"), None);
        assert_eq!(normalize_ref(&"x".repeat(21)), None);
    }

    #[test]
    fn the_stores_answers_map_to_what_the_player_sees() {
        let found = parse_lookup(200, &json!({ "ok": true, "creator": { "code": "nova10", "name": " Nova ", "username": "nova" } }), 7);
        assert_eq!(found, Support::Supported(Supported { code: "NOVA10".into(), name: "Nova".into(), username: "nova".into(), saved_at: 7 }));
        assert_eq!(parse_lookup(404, &json!({ "ok": false }), 7), Support::NotFound);
        assert_eq!(parse_lookup(404, &Value::Null, 7), Support::Unavailable, "a Store without the lookup (an HTML 404) isn't \"not found\"");
        assert_eq!(parse_lookup(429, &json!({}), 7), Support::Limited);
        assert_eq!(parse_lookup(400, &json!({}), 7), Support::Invalid);
        assert_eq!(parse_lookup(500, &json!({}), 7), Support::Unavailable);
        assert_eq!(parse_lookup(200, &json!({ "ok": true, "creator": { "code": "x", "name": "Nova" } }), 7), Support::Unavailable);
        assert_eq!(parse_lookup(200, &json!({ "ok": false }), 7), Support::Unavailable);
        assert_eq!(parse_lookup(200, &json!({ "ok": true, "creator": { "code": "NOVA10", "name": "" } }), 7), Support::Unavailable);
    }

    #[test]
    fn a_kept_creator_lapses_after_30_days_and_bad_files_are_forgotten() {
        let dir = std::env::temp_dir().join(format!("flint-referral-{}", crate::core::random_hex(8)));
        std::fs::create_dir_all(&dir).unwrap();
        let file = dir.join(FILE);
        let kept = Supported { code: "NOVA10".into(), name: "Nova".into(), username: "nova".into(), saved_at: 1_000_000 };
        std::fs::write(&file, serde_json::to_vec(&kept).unwrap()).unwrap();
        assert_eq!(current_at(&file, 1_000_000 + LAPSE_SECS - 1), Some(kept.clone()));
        assert_eq!(current_at(&file, 1_000_000 + LAPSE_SECS), None);
        assert!(!file.exists(), "a lapsed creator is forgotten");
        std::fs::write(&file, b"not json").unwrap();
        assert_eq!(current_at(&file, 1_000_000), None);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn store_pages_get_the_ref_and_nothing_else_does() {
        let base = "https://store.flintclient.com";
        assert_eq!(tag_url("https://store.flintclient.com/cosmetics/frost/", base, Some("NOVA10")), "https://store.flintclient.com/cosmetics/frost/?ref=NOVA10");
        assert_eq!(tag_url("https://store.flintclient.com/gift/?to=abc", base, Some("NOVA10")), "https://store.flintclient.com/gift/?to=abc&ref=NOVA10");
        assert_eq!(tag_url("https://store.flintclient.com/?ref=OTHER", base, Some("NOVA10")), "https://store.flintclient.com/?ref=OTHER", "a link's own ref stays");
        assert_eq!(tag_url("https://modrinth.com/mod/sodium", base, Some("NOVA10")), "https://modrinth.com/mod/sodium");
        assert_eq!(tag_url("https://store.flintclient.com.evil.example/", base, Some("NOVA10")), "https://store.flintclient.com.evil.example/");
        assert_eq!(tag_url("https://store.flintclient.com/", base, None), "https://store.flintclient.com/");
        assert_eq!(tag_url("http://localhost:3214/cosmetics/", "http://localhost:3214", Some("NOVA10")), "http://localhost:3214/cosmetics/?ref=NOVA10");
        assert_eq!(tag_url("https://store.flintclient.com/x/", "http://localhost:3214", Some("NOVA10")), "https://store.flintclient.com/x/?ref=NOVA10");
    }
}
