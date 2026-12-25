//! Home's Quick Play (1.0.9): the worlds and servers the player was last in, across their profiles, each one click from
//! starting that profile straight into it. Worlds come from each profile's saves (the time of the world's level.dat) and
//! only on Minecraft 1.20 and newer, which can open a world from the command line; servers come from the game's own logs
//! ("Connecting to host, port", written by every version from 1.8.9 to today) and are named as the profile's server list
//! names them. Nothing is written anywhere: the list is read fresh each time Home asks.

use crate::core::*;
use crate::partners::play::Join;
use serde_json::{json, Value};
use std::io::Read;
use std::path::Path;
use tauri::{AppHandle, State};

/// How many entries Home is given (it shows three).
const RECENT_MAX: usize = 6;
/// The newest log files read per profile, and the most of one that is read.
const LOG_FILES: usize = 8;
const LOG_MAX: u64 = 24 * 1024 * 1024;

/// A server address from a log line `... Connecting to play.example.net, 25565`.
pub fn connecting_to(line: &str) -> Option<(String, u16)> {
    let at = line.find("Connecting to ")?;
    let (host, port) = line[at + 14..].trim_end().rsplit_once(", ")?;
    let port: u16 = port.split_whitespace().next()?.parse().ok()?;
    let host = host.trim().trim_end_matches('.');
    let ok = !host.is_empty() && host.len() <= 253 && host.bytes().all(|b| b.is_ascii_alphanumeric() || b".-_:[]".contains(&b));
    (ok && port > 0).then(|| (host.to_ascii_lowercase(), port))
}

/// `host` or `host:port` (Minecraft's default port left out), as the server list and Quick Play write an address.
fn address(host: &str, port: u16) -> String {
    let host = if host.contains(':') && !host.starts_with('[') { format!("[{host}]") } else { host.to_owned() };
    if port == 25565 { host } else { format!("{host}:{port}") }
}

/// The address the player typed or picked, split into host and port.
fn split_address(text: &str) -> Option<(String, u16)> {
    let text = text.trim();
    let (host, port) = match text.strip_prefix('[') {
        Some(rest) => {
            let (h, tail) = rest.split_once(']')?;
            (h.to_owned(), tail.strip_prefix(':').map(|p| p.parse().ok()).unwrap_or(Some(25565))?)
        }
        None => match text.rsplit_once(':') {
            Some((h, p)) if !h.contains(':') => (h.to_owned(), p.parse().ok()?),
            _ => (text.to_owned(), 25565),
        },
    };
    let ok = !host.is_empty() && host.len() <= 253 && host.bytes().all(|b| b.is_ascii_alphanumeric() || b".-_:".contains(&b));
    (ok && port > 0).then_some((host, port))
}

/// Every "Connecting to" in a log's text, in order.
fn connects_in(text: &str) -> Vec<(String, u16)> {
    text.lines().filter(|l| l.contains("Connecting to ")).filter_map(connecting_to).collect()
}

/// The servers a profile's logs show it joined, newest first, each once: (host, port, when in Unix seconds). A log's time
/// is when it was last written (its game's end); its earlier joins are counted a second apart before it, so the order
/// within a session holds.
fn logged_servers(dir: &Path) -> Vec<(String, u16, u64)> {
    let logs = dir.join("logs");
    let Ok(read) = std::fs::read_dir(&logs) else { return Vec::new() };
    let mut files: Vec<(u64, std::path::PathBuf)> = read
        .flatten()
        .filter(|e| {
            let name = e.file_name().to_string_lossy().to_string();
            name == "latest.log" || name.ends_with(".log.gz")
        })
        .filter_map(|e| {
            let meta = e.metadata().ok()?;
            let when = meta.modified().ok()?.duration_since(std::time::UNIX_EPOCH).ok()?.as_secs();
            (meta.len() <= LOG_MAX).then(|| (when, e.path()))
        })
        .collect();
    files.sort_by_key(|a| std::cmp::Reverse(a.0));
    let mut out: Vec<(String, u16, u64)> = Vec::new();
    for (when, path) in files.into_iter().take(LOG_FILES) {
        let gz = path.extension().is_some_and(|e| e == "gz");
        let mut bytes = Vec::new();
        let read = match std::fs::File::open(&path) {
            Ok(file) if gz => flate2::read::GzDecoder::new(file).take(LOG_MAX * 4).read_to_end(&mut bytes),
            Ok(file) => file.take(LOG_MAX).read_to_end(&mut bytes),
            Err(e) => Err(e),
        };
        if read.is_err() {
            continue;
        }
        // A log with a broken character is still read for its lines.
        let joins = connects_in(&String::from_utf8_lossy(&bytes));
        let count = joins.len() as u64;
        for (i, (host, port)) in joins.into_iter().enumerate() {
            out.push((host, port, when.saturating_sub(count - 1 - i as u64)));
        }
    }
    out.sort_by_key(|a| std::cmp::Reverse(a.2));
    let mut seen = std::collections::HashSet::new();
    out.retain(|(host, port, _)| seen.insert(address(host, *port)));
    out
}

/// Whether Minecraft `version` can open a world from the command line (Quick Play, 1.20 and newer).
fn opens_worlds(version: &str) -> bool {
    crate::partners::rules::compare_versions(version, "1.20").is_ge()
}

fn recent(state: &AppState) -> Vec<Value> {
    let profiles = crate::data::load_profiles(state).profiles;
    let mut out: Vec<Value> = Vec::new();
    for p in profiles.iter().filter(|p| p.installed) {
        let base = |kind: &str, name: &str, target: &str, detail: &str, icon: Option<String>, when: u64| {
            json!({
                "key": format!("{}:{kind}:{target}", p.id),
                "kind": kind,
                "profileId": p.id,
                "profileName": p.name,
                "version": p.game_version,
                "loader": p.loader,
                "name": name,
                "target": target,
                "detail": detail,
                "icon": icon,
                "lastPlayed": when,
            })
        };
        if opens_worlds(&p.game_version) {
            for w in crate::content::worlds(state, &p.id).into_iter().take(RECENT_MAX) {
                let (Some(folder), Some(when)) = (w["id"].as_str(), w["lastPlayed"].as_u64()) else { continue };
                if when == 0 {
                    continue;
                }
                let icon = w["icon"].as_str().map(str::to_owned);
                out.push(base("world", folder, folder, "", icon, when));
            }
        }
        let dir = state.paths.profile_dir(&p.id);
        let listed = crate::gamesettings::serverlist::entries(&dir);
        for (host, port, when) in logged_servers(&dir).into_iter().take(RECENT_MAX) {
            let addr = address(&host, port);
            let entry = listed.iter().find(|(_, ip, _)| crate::gamesettings::serverlist::same_address(ip, &addr));
            let name = entry.map(|(name, _, _)| name.clone()).unwrap_or_else(|| addr.clone());
            let icon = entry.and_then(|(_, _, icon)| icon.clone());
            out.push(base("server", &name, &addr, &addr, icon, when));
        }
    }
    out.sort_by(|a, b| b["lastPlayed"].as_u64().cmp(&a["lastPlayed"].as_u64()));
    out.truncate(RECENT_MAX);
    out
}

/// The worlds and servers the player was last in, newest first (at most six; Home shows three).
#[tauri::command]
pub async fn quick_play_recent(app: AppHandle) -> CmdResult<Vec<Value>> {
    crate::data::blocking(&app, recent).await
}

/// Starts the profile straight into the world (by folder name) or server (by address) Quick Play listed.
#[tauri::command]
pub async fn quick_play_launch(app: AppHandle, state: State<'_, AppState>, profile_id: String, kind: String, target: String) -> CmdResult<()> {
    let profile = crate::data::find_profile(&state, &profile_id)?;
    if state.running.lock().unwrap().contains_key(&profile_id) {
        return Err("Minecraft is already running in this profile.".into());
    }
    match kind.as_str() {
        "world" => {
            if !opens_worlds(&profile.game_version) {
                return Err(format!("Minecraft {} can't open a world straight away. Press Play and pick it in Singleplayer.", profile.game_version));
            }
            let plain = !target.is_empty() && target.len() <= 255 && !target.contains(['/', '\\']) && target != "." && target != "..";
            let saves = state.paths.profile_dir(&profile_id).join("saves");
            if !plain || !saves.join(&target).join("level.dat").is_file() {
                return Err("That world isn't in this profile any more.".into());
            }
            crate::game::launch_quick(&app, &state, &profile_id, crate::game::Joining::World(&target)).await
        }
        "server" => {
            let (host, port) = split_address(&target).ok_or("That server address isn't one Flint can join.")?;
            let join = Join { name: target.clone(), host, port, address: target.clone() };
            crate::game::launch_quick(&app, &state, &profile_id, crate::game::Joining::Server(&join)).await
        }
        _ => Err("Quick Play can open a world or a server.".into()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_log_line_gives_the_server_joined() {
        assert_eq!(connecting_to("[12:01:33] [Render thread/INFO]: Connecting to Play.Example.net, 25565"), Some(("play.example.net".into(), 25565)));
        assert_eq!(connecting_to("[12:01:33] [Client thread/INFO]: Connecting to mc.example.org, 25570"), Some(("mc.example.org".into(), 25570)));
        assert_eq!(connecting_to("[12:01:33] [Render thread/INFO]: Connecting to 2001:db8::1, 25565"), Some(("2001:db8::1".into(), 25565)));
        assert_eq!(connecting_to("[12:01:33] [main/INFO]: Connecting to the realms server"), None);
        assert_eq!(connecting_to("Connecting to evil<script>, 25565"), None);
        assert_eq!(connecting_to("Connecting to host, 0"), None);
    }

    #[test]
    fn addresses_are_written_as_the_server_list_writes_them() {
        assert_eq!(address("play.example.net", 25565), "play.example.net");
        assert_eq!(address("play.example.net", 25570), "play.example.net:25570");
        assert_eq!(address("2001:db8::1", 25570), "[2001:db8::1]:25570");
        assert_eq!(split_address("play.example.net"), Some(("play.example.net".into(), 25565)));
        assert_eq!(split_address("play.example.net:25570"), Some(("play.example.net".into(), 25570)));
        assert_eq!(split_address("[2001:db8::1]:25570"), Some(("2001:db8::1".into(), 25570)));
        assert_eq!(split_address("a b"), None);
        assert_eq!(split_address("host:99999"), None);
    }

    #[test]
    fn the_logs_give_servers_newest_first_each_once() {
        let dir = TestDir::new();
        let logs = dir.0.as_path().join("logs");
        std::fs::create_dir_all(&logs).unwrap();
        std::fs::write(logs.join("latest.log"), "[10:00:00] [Render thread/INFO]: Connecting to a.example.net, 25565\n[10:30:00] [Render thread/INFO]: Connecting to b.example.net, 25570\n").unwrap();
        let mut gz = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::default());
        std::io::Write::write_all(&mut gz, b"[09:00:00] [Client thread/INFO]: Connecting to c.example.net, 25565\n[09:10:00] [Client thread/INFO]: Connecting to a.example.net, 25565\n").unwrap();
        let gz_path = logs.join("2026-12-19-1.log.gz");
        std::fs::write(&gz_path, gz.finish().unwrap()).unwrap();
        let old = std::time::SystemTime::now() - std::time::Duration::from_secs(86_400);
        std::fs::File::options().write(true).open(&gz_path).unwrap().set_modified(old).unwrap();
        let shown: Vec<String> = logged_servers(dir.0.as_path()).into_iter().map(|(h, p, _)| address(&h, p)).collect();
        assert_eq!(shown, ["b.example.net:25570", "a.example.net", "c.example.net"]);
    }

    #[test]
    fn worlds_open_straight_away_from_1_20() {
        assert!(opens_worlds("1.20"));
        assert!(opens_worlds("1.21.11"));
        assert!(opens_worlds("26.4"));
        assert!(!opens_worlds("1.19.4"));
        assert!(!opens_worlds("1.8.9"));
    }
}
