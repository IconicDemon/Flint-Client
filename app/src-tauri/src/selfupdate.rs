//! The updater's fallback (Retry, 1.0.6): when the signed update bundle can't be installed (its signature check fails on
//! every try, as the published 1.0.5 bundle did, or the same failure comes back twice), Flint fetches the version's full
//! installer instead. Its address, size and SHA-256 come from Flint's public release feed (the same `release-notes.json`
//! Home's news reads, written by app/scripts/release-notes-feed.mjs). The file is downloaded from Flint's GitHub releases
//! only, must match the feed's SHA-256, and on Windows must carry a valid Authenticode signature by "Flint Client" before
//! it is run, the way the updater runs its own installer (passive, then Flint restarts). On Linux the running AppImage is
//! replaced the same way; a .deb install (or macOS) has no fallback here and the launcher points to the website instead.
use crate::core::{get_json, AppState, CmdResult};
use crate::jobs::{download_verified, Expected, Fetch};
use serde_json::{json, Value};
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use tauri::{AppHandle, State};

/// Where the full installers are published: `https://github.com/<repo>/releases/download/v<version>/<file>`.
const RELEASES: &str = "https://github.com/IconicDemon/Flint-Client/releases/download";
/// GitHub's release downloads redirect to its asset hosts, which the download client's redirect check allows.
const HOSTS: &[&str] = &["github.com"];
/// The Authenticode signer every Windows installer of Flint carries.
#[cfg_attr(not(windows), allow(dead_code))]
pub const SIGNER: &str = "Flint Client";
/// No installer is larger than this, whatever the feed says.
const MAX_BYTES: u64 = 600 * 1024 * 1024;

/// One full installer from the feed, checked.
#[derive(Debug, Clone, PartialEq)]
pub struct Installer {
    pub url: String,
    pub file_name: String,
    pub sha256: String,
    pub size: Option<u64>,
}

/// A plain release version: one to three digits, three times.
fn plain_version(v: &str) -> bool {
    let parts: Vec<&str> = v.split('.').collect();
    parts.len() == 3 && parts.iter().all(|p| (1..=3).contains(&p.len()) && p.bytes().all(|b| b.is_ascii_digit()))
}

/// The feed's installer for `version` on `platform` (`windows`, `linux_appimage`), refused unless every field is exactly
/// what the release script writes: the address is Flint's own release of that version, the name a plain file name, the
/// hash 64 hex digits.
pub fn installer_from_feed(feed: &Value, version: &str, platform: &str) -> CmdResult<Installer> {
    if !plain_version(version) {
        return Err("Not a Flint version".into());
    }
    if feed["schema"].as_u64() != Some(1) {
        return Err("The release feed can't be read by this version of Flint".into());
    }
    let entry = feed["versions"]
        .as_array()
        .and_then(|list| list.iter().find(|e| e["version"].as_str() == Some(version)))
        .ok_or_else(|| format!("The release feed has no Flint {version}"))?;
    let d = &entry["downloads"][platform];
    let file_name = d["file_name"].as_str().filter(|n| !n.is_empty() && n.len() <= 120 && n.bytes().all(|b| b.is_ascii_alphanumeric() || b"._-".contains(&b)) && !n.starts_with('.'));
    let Some(file_name) = file_name else {
        return Err(format!("The release feed has no installer of Flint {version} for this computer"));
    };
    let url = format!("{RELEASES}/v{version}/{file_name}");
    if d["url"].as_str() != Some(url.as_str()) {
        return Err("The release feed's download address isn't Flint's own".into());
    }
    let sha256 = d["sha256"].as_str().filter(|h| h.len() == 64 && h.bytes().all(|b| b.is_ascii_hexdigit())).ok_or("The release feed has no checksum for the installer")?;
    let size = d["size_bytes"].as_u64().filter(|s| *s > 0 && *s <= MAX_BYTES);
    Ok(Installer { url, file_name: file_name.to_owned(), sha256: sha256.to_ascii_lowercase(), size })
}

/// The feed's platform key for this copy of Flint, or None when it has no full-installer fallback (macOS; Linux outside
/// an AppImage).
fn platform() -> Option<&'static str> {
    if cfg!(windows) {
        Some("windows")
    } else if cfg!(target_os = "linux") && std::env::var_os("APPIMAGE").is_some() {
        Some("linux_appimage")
    } else {
        None
    }
}

/// What `Get-AuthenticodeSignature` reported (`Status|SimpleName`) means: only a valid signature by Flint Client passes.
#[cfg_attr(not(windows), allow(dead_code))]
pub fn signer_verdict(report: &str) -> CmdResult<()> {
    let line = report.lines().map(str::trim).find(|l| l.contains('|')).unwrap_or_default();
    let (status, signer) = line.split_once('|').unwrap_or(("", ""));
    if status != "Valid" {
        return Err(format!("The installer's signature isn't valid ({})", if status.is_empty() { "unsigned" } else { status }));
    }
    if signer != SIGNER {
        return Err("The installer isn't signed by Flint Client".into());
    }
    Ok(())
}

/// Checks the installer's Authenticode signature with Windows' own check (`Get-AuthenticodeSignature`, WinVerifyTrust).
#[cfg(windows)]
fn check_signer(path: &Path) -> CmdResult<()> {
    use std::os::windows::process::CommandExt;
    const CREATE_NO_WINDOW: u32 = 0x0800_0000;
    let root = std::env::var_os("SystemRoot").map(PathBuf::from).unwrap_or_else(|| PathBuf::from(r"C:\Windows"));
    let shell = root.join(r"System32\WindowsPowerShell\v1.0\powershell.exe");
    // The path goes in through the environment, never into the script's text.
    let script = "$s = Get-AuthenticodeSignature -LiteralPath $env:FLINT_INSTALLER; \"$($s.Status)|$(if ($s.SignerCertificate) { $s.SignerCertificate.GetNameInfo('SimpleName', $false) })\"";
    let out = std::process::Command::new(shell)
        .args(["-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script])
        .env("FLINT_INSTALLER", path)
        .creation_flags(CREATE_NO_WINDOW)
        .output()
        .map_err(|e| format!("The installer's signature couldn't be checked: {e}"))?;
    signer_verdict(&String::from_utf8_lossy(&out.stdout))
}

#[cfg(not(windows))]
fn check_signer(_path: &Path) -> CmdResult<()> {
    // The AppImage has no Authenticode; it is checked against the feed's SHA-256 only.
    Ok(())
}

/// The installer that passed every check, ready to run.
static READY: Mutex<Option<PathBuf>> = Mutex::new(None);

/// Downloads Flint `version`'s full installer from the feed and checks it (SHA-256, and the signer on Windows). Its
/// progress shows as a download job.
#[tauri::command]
pub async fn update_fallback_download(app: AppHandle, state: State<'_, AppState>, version: String) -> CmdResult<Value> {
    let Some(platform) = platform() else {
        return Err("No installer fallback on this computer".into());
    };
    let feed = get_json(&state.http, crate::data::RELEASE_FEED, "Flint's release feed").await?;
    let installer = installer_from_feed(&feed, &version, platform)?;
    let dir = state.paths.cache().join("updates");
    let target = dir.join(&installer.file_name);
    let (job, _) = state.jobs.create(&app, "update", None, &format!("Flint {version}"), 1);
    let fetch = Fetch { url: &installer.url, expected: Expected::Sha256(&installer.sha256), max_bytes: installer.size.unwrap_or(MAX_BYTES), allowed_hosts: HOSTS, quiet: false };
    let outcome = async {
        download_verified(&app, &state, &job, fetch, &target).await?;
        if let Err(e) = check_signer(&target) {
            let _ = std::fs::remove_file(&target);
            return Err(e);
        }
        Ok(json!({ "version": version }))
    }
    .await;
    state.jobs.finish(&app, &job, &outcome);
    if outcome.is_ok() {
        *READY.lock().unwrap() = Some(target);
    }
    outcome
}

/// Runs the checked installer the way the updater runs its own (passive install, then Flint restarts) and closes Flint.
#[tauri::command]
pub async fn update_fallback_install(app: AppHandle, state: State<'_, AppState>) -> CmdResult<()> {
    let path = READY.lock().unwrap().clone().ok_or("No installer is ready")?;
    // Checked again right before it runs: the file sat on disk since the download.
    check_signer(&path)?;
    if !path.starts_with(state.paths.cache().join("updates")) {
        return Err("No installer is ready".into());
    }
    run(&path)?;
    app.exit(0);
    // The installer replaces Flint's files: never stay open on them, even if an exit handler held the window.
    std::thread::spawn(|| {
        std::thread::sleep(std::time::Duration::from_secs(2));
        std::process::exit(0);
    });
    Ok(())
}

#[cfg(windows)]
fn run(path: &Path) -> CmdResult<()> {
    // As tauri-plugin-updater runs an NSIS update in passive mode: `/P /UPDATE`, and `/R` to start Flint afterwards.
    std::process::Command::new(path).args(["/P", "/UPDATE", "/R"]).spawn().map(|_| ()).map_err(|e| format!("The installer couldn't be started: {e}"))
}

#[cfg(not(windows))]
fn run(path: &Path) -> CmdResult<()> {
    use std::os::unix::fs::PermissionsExt;
    let current = std::env::var_os("APPIMAGE").map(PathBuf::from).ok_or("Flint isn't running from an AppImage")?;
    let next = current.with_extension("flint-new");
    std::fs::copy(path, &next).map_err(|e| format!("The new version couldn't be written: {e}"))?;
    std::fs::set_permissions(&next, std::fs::Permissions::from_mode(0o755)).map_err(|e| e.to_string())?;
    std::fs::rename(&next, &current).map_err(|e| {
        let _ = std::fs::remove_file(&next);
        format!("The new version couldn't replace this one: {e}")
    })?;
    std::process::Command::new(&current).spawn().map(|_| ()).map_err(|e| format!("The new version couldn't be started: {e}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    const HASH: &str = "3f1c0d5c9a1e2b7f8d4c6a0b9e8f7d6c5b4a39281706f5e4d3c2b1a09f8e7d6c";

    fn feed(entry: Value) -> Value {
        json!({ "schema": 1, "versions": [ { "version": "1.0.6", "date": "2026-12-06", "title": "x" }, entry ] })
    }

    fn windows(url: &str, name: &str, sha: &str) -> Value {
        json!({ "version": "1.0.5", "downloads": { "windows": { "url": url, "file_name": name, "size_bytes": 12345, "sha256": sha } } })
    }

    #[test]
    fn the_feeds_installer_is_found_and_checked() {
        let name = "Flint_Client_1.0.5_x64-setup.exe";
        let url = format!("{RELEASES}/v1.0.5/{name}");
        let got = installer_from_feed(&feed(windows(&url, name, &HASH.to_uppercase())), "1.0.5", "windows").unwrap();
        assert_eq!(got, Installer { url, file_name: name.into(), sha256: HASH.into(), size: Some(12345) });
    }

    #[test]
    fn anything_but_flints_own_release_is_refused() {
        let name = "Flint_Client_1.0.5_x64-setup.exe";
        let good = format!("{RELEASES}/v1.0.5/{name}");
        for (url, file, sha) in [
            ("https://evil.example/Flint_Client_1.0.5_x64-setup.exe", name, HASH),
            (&*format!("{RELEASES}/v1.0.4/{name}"), name, HASH),
            ("https://github.com/someone/else/releases/download/v1.0.5/Flint_Client_1.0.5_x64-setup.exe", name, HASH),
            (&*good, "../setup.exe", HASH),
            (&*good, name, "abc"),
            (&*good, name, ""),
        ] {
            assert!(installer_from_feed(&feed(windows(url, file, sha)), "1.0.5", "windows").is_err(), "{url} {file} {sha}");
        }
        // No such version, no such platform, a version that isn't plain, a feed of another schema.
        let ok = feed(windows(&good, name, HASH));
        assert!(installer_from_feed(&ok, "1.0.7", "windows").is_err());
        assert!(installer_from_feed(&ok, "1.0.5", "linux_appimage").is_err());
        assert!(installer_from_feed(&ok, "1.0.5/../x", "windows").is_err());
        assert!(installer_from_feed(&json!({ "schema": 2, "versions": ok["versions"] }), "1.0.5", "windows").is_err());
    }

    #[test]
    fn only_a_valid_flint_client_signature_passes() {
        assert!(signer_verdict("Valid|Flint Client\r\n").is_ok());
        assert!(signer_verdict("HashMismatch|Flint Client").is_err());
        assert!(signer_verdict("NotSigned|").is_err());
        assert!(signer_verdict("Valid|Someone Else").is_err());
        assert!(signer_verdict("").is_err());
    }

    /// A released installer when one is named (`FLINT_SIGNED_INSTALLER`, on the release machine): Windows' own check says
    /// Flint Client. An unsigned file never passes.
    #[cfg(windows)]
    #[test]
    fn a_released_installer_passes_the_signer_check() {
        if let Some(file) = std::env::var_os("FLINT_SIGNED_INSTALLER") {
            check_signer(Path::new(&file)).unwrap();
        }
        let unsigned = std::env::temp_dir().join("flint-selfupdate-unsigned.exe");
        std::fs::write(&unsigned, b"MZ not really").unwrap();
        assert!(check_signer(&unsigned).is_err());
        let _ = std::fs::remove_file(unsigned);
    }
}
