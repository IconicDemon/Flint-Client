//! Sharing one of a profile's logs or crash reports as a link, for asking for help: only when the player asks, after the
//! launcher's confirm says the log becomes public. The text is redacted first (sign-in tokens, session ids, e-mail and IP
//! addresses, the home folder and Windows user name, players' UUIDs; see `redact.rs`) and the signed-in players' Minecraft
//! names are replaced as well, then it is posted to mclo.gs, the log host Minecraft players and support servers use.

use crate::core::*;
use serde_json::{json, Value};
use std::time::Duration;
use tauri::{AppHandle, Manager};

/// mclo.gs's paste API (https://mclo.gs/api): a form with the log as `content`.
const ENDPOINT: &str = "https://api.mclo.gs/1/log";
/// The links mclo.gs answers with; anything else isn't shown as a link.
const LINK_PREFIX: &str = "https://mclo.gs/";
/// mclo.gs keeps at most this many lines of a log (and 10 MB); a longer log keeps its end, where the crash is.
const MAX_LINES: usize = 25_000;
/// Read at most this much from the end of the file (under mclo.gs's 10 MB, with room for redaction marks).
const READ_BYTES: u64 = 8 * 1024 * 1024;
const TIMEOUT: Duration = Duration::from_secs(30);

/// The last `MAX_LINES` lines of `text`, and whether lines were left out.
fn keep_end(text: &str) -> (String, bool) {
    let lines: Vec<&str> = text.lines().collect();
    if lines.len() <= MAX_LINES {
        return (text.to_owned(), false);
    }
    (lines[lines.len() - MAX_LINES..].join("\n"), true)
}

/// What is uploaded for `raw` (a log's text, log4j XML already rendered): redacted for this computer and these players, then
/// cut to its end when it is too long. Returns the text and whether the start was left out.
pub fn prepare(raw: &str, redactor: &crate::redact::Redactor, cut_at_read: bool) -> (String, bool) {
    let (text, cut) = keep_end(&redactor.apply(raw));
    (text, cut || cut_at_read)
}

/// The link from mclo.gs's answer: `{"success": true, "url": "https://mclo.gs/abc"}`, or its error.
fn link_from(answer: &Value) -> CmdResult<String> {
    if answer["success"].as_bool() == Some(true) {
        if let Some(url) = answer["url"].as_str().filter(|u| u.starts_with(LINK_PREFIX) && u.len() > LINK_PREFIX.len()) {
            return Ok(url.to_owned());
        }
        return Err("mclo.gs answered without a link. Try again later.".into());
    }
    Err(match answer["error"].as_str() {
        Some(error) => format!("mclo.gs didn't take the log: {error}"),
        None => "mclo.gs didn't take the log. Try again later.".into(),
    })
}

/// Reads and redacts one of a profile's logs for upload.
fn read_for_upload(state: &AppState, profile_id: &str, folder: &str, name: &str) -> CmdResult<(String, bool)> {
    crate::data::find_profile(state, profile_id)?;
    if folder != "logs" && folder != "crash-reports" {
        return Err("Unknown log folder".into());
    }
    let name = crate::content::safe_name(name)?;
    if name.ends_with(".gz") {
        return Err("This log is compressed. Open its folder and share the file itself.".into());
    }
    let path = state.paths.profile_dir(profile_id).join(folder).join(name);
    let size = std::fs::metadata(&path).map_err(|_| "This log no longer exists.".to_string())?.len();
    let text = crate::diagnostics::read_tail(&path, READ_BYTES).map_err(|e| format!("Could not read the log: {e}"))?;
    let text = if text.contains("<log4j:Event") { crate::diagnostics::render_log4j(&text) } else { text };
    if text.trim().is_empty() {
        return Err("This log is empty.".into());
    }
    let accounts = crate::auth::load_accounts(state).accounts;
    let redactor = crate::redact::Redactor::local()
        .with_players(accounts.iter().map(|a| a.uuid.clone()))
        .with_player_names(accounts.iter().map(|a| a.username.clone()));
    Ok(prepare(&text, &redactor, size > READ_BYTES))
}

/// Uploads a profile's log (`folder` is `logs` or `crash-reports`) to mclo.gs and answers `{ url, shortened }`.
#[tauri::command]
pub async fn profile_log_share(app: AppHandle, profile_id: String, folder: String, name: String) -> CmdResult<Value> {
    let (content, shortened) = crate::data::blocking(&app, move |state| read_for_upload(state, &profile_id, &folder, &name)).await??;
    let state = app.state::<AppState>();
    let response = state
        .http
        .post(ENDPOINT)
        .form(&[("content", content.as_str())])
        .timeout(TIMEOUT)
        .send()
        .await
        .map_err(|e| format!("Couldn't reach mclo.gs: {}", friendly_network(&e)))?;
    let status = response.status();
    let answer: Value = response.json().await.map_err(|_| format!("mclo.gs answered with an error (HTTP {}). Try again later.", status.as_u16()))?;
    Ok(json!({ "url": link_from(&answer)?, "shortened": shortened }))
}

/// The file name a saved copy is offered under: Flint and the profile in front, so it stands out in Downloads.
fn saved_name(profile: &str, name: &str) -> String {
    let profile: String = profile.chars().filter(|c| !matches!(c, '<' | '>' | ':' | '"' | '/' | '\\' | '|' | '?' | '*') && !c.is_control()).collect();
    let profile = profile.trim().trim_end_matches('.');
    if profile.is_empty() { format!("Flint {name}") } else { format!("Flint {profile} {name}") }
}

/// Saves a copy of one of a profile's logs where the player picks (the system's save dialog), redacted exactly as a
/// shared log is, for sending to support by hand: nothing leaves the computer. None when the player cancels.
#[tauri::command]
pub async fn profile_log_save(app: AppHandle, window: tauri::Window, profile_id: String, folder: String, name: String) -> CmdResult<Option<Value>> {
    let (id, from, file) = (profile_id.clone(), folder.clone(), name.clone());
    let (content, shortened, profile) = crate::data::blocking(&app, move |state| {
        let profile = crate::data::find_profile(state, &id)?.name;
        read_for_upload(state, &id, &from, &file).map(|(text, cut)| (text, cut, profile))
    })
    .await??;
    let folder_hint = app.path().download_dir().ok();
    let suggested = saved_name(&profile, &name);
    let picked = tokio::task::spawn_blocking(move || {
        let mut dialog = rfd::FileDialog::new().set_title("Save a copy of the log").set_file_name(suggested).add_filter("Log", &["log", "txt"]).set_parent(&window);
        if let Some(folder) = folder_hint {
            dialog = dialog.set_directory(folder);
        }
        dialog.save_file()
    })
    .await
    .map_err(|e| e.to_string())?;
    let Some(path) = picked else { return Ok(None) };
    std::fs::write(&path, content.as_bytes()).map_err(|e| format!("Couldn't save the copy: {e}"))?;
    Ok(Some(json!({ "path": path.display().to_string(), "shortened": shortened })))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::redact::Redactor;

    #[test]
    fn the_upload_hides_players_and_secrets() {
        let redactor = Redactor::new(Some(r"C:\Users\alex"), Some("alex")).with_player_names(["Steve_42".to_string()]);
        let log = "[Render thread/INFO]: Setting user: Steve_42\n[main/INFO]: --accessToken eyJabc.def.ghi C:\\Users\\alex\\AppData\nSteve_420 joined\n";
        let (text, shortened) = prepare(log, &redactor, false);
        assert!(!shortened);
        assert!(text.contains("Setting user: [player]"), "{text}");
        assert!(!text.contains("eyJabc"), "{text}");
        assert!(!text.contains(r"C:\Users\alex"), "{text}");
        // Only the whole name is replaced.
        assert!(text.contains("Steve_420 joined"), "{text}");
    }

    #[test]
    fn a_long_log_keeps_its_end() {
        let log: String = (0..MAX_LINES + 10).map(|i| format!("line {i}\n")).collect();
        let (text, shortened) = prepare(&log, &Redactor::new(None, None), false);
        assert!(shortened);
        assert_eq!(text.lines().count(), MAX_LINES);
        assert_eq!(text.lines().next(), Some("line 10"));
        assert!(prepare("short", &Redactor::new(None, None), true).1, "a file cut when read is shortened too");
    }

    #[test]
    fn a_saved_copy_is_named_for_flint_and_the_profile() {
        assert_eq!(saved_name("Daemon", "latest.log"), "Flint Daemon latest.log");
        assert_eq!(saved_name("PvP: 1.8 / *best*", "latest.log"), "Flint PvP 1.8  best latest.log");
        assert_eq!(saved_name("...", "crash.txt"), "Flint crash.txt");
    }

    #[test]
    fn only_a_mclogs_link_is_returned() {
        assert_eq!(link_from(&json!({ "success": true, "id": "abc", "url": "https://mclo.gs/abc" })).unwrap(), "https://mclo.gs/abc");
        assert!(link_from(&json!({ "success": true, "url": "https://evil.example/abc" })).is_err());
        assert!(link_from(&json!({ "success": false, "error": "Required POST argument 'content' is empty." })).unwrap_err().contains("is empty"));
        assert!(link_from(&json!({})).is_err());
    }
}
