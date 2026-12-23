//! Play sessions for the Playtime view: when each game session started, in which profile, and for how long. Kept on this
//! computer only (`play-sessions.json` in Flint's data folder), newest last. This list is the one source of play time: the
//! profile card, the Playtime tiles and its rankings all add it up.
//!
//! Play from before 1.0.9 (only a total per profile, in its `play_seconds`) is carried in once, as one "earlier" entry per
//! profile, so nobody loses their hours on upgrade. Earlier entries count in the totals but not as sessions, and have no
//! day. Past `MAX_SESSIONS` the oldest sessions fold into their profile's earlier entry, so a total never shrinks.
//!
//! A session that can't be saved when its game closes (the list locked or unreadable for a while) goes to
//! `play-sessions.pending.jsonl`, one line each, and is folded in at the next good read. Fields this version doesn't know
//! (a newer Flint's) are kept as they are.

use crate::core::*;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use tauri::AppHandle;

/// One reader-writer of the list at a time: two games closing together (two profiles, or an Instant Swap's old and new
/// game) each load, add and save, and without this one save could overwrite the other's session.
static FILE_LOCK: Mutex<()> = Mutex::new(());
/// The "profiles couldn't be read" note is logged once, not on every read.
static UNREADABLE_LOGGED: AtomicBool = AtomicBool::new(false);

const FILE: &str = "play-sessions.json";
/// Sessions waiting to be folded into the list: one JSON line each, appended without reading anything.
const PENDING: &str = "play-sessions.pending.jsonl";
/// The start of the error a list from a newer Flint gives, for the UI to say so (instead of "couldn't be read").
pub const NEWER_ERROR: &str = "newer-flint:";
/// About two years of daily play; past that the oldest fold into their profile's earlier entry.
const MAX_SESSIONS: usize = 2000;
/// Shorter runs (a crash on start, a quick check) aren't play.
const MIN_SECONDS: u64 = 20;

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Session {
    pub profile_id: String,
    /// Unix seconds (0 for an earlier entry, which has no day).
    pub started: u64,
    pub seconds: u64,
    /// Play from before sessions were recorded (or folded in past `MAX_SESSIONS`): a total, not a session.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub earlier: bool,
    /// Fields from a newer Flint, kept so a downgrade's save doesn't drop them.
    #[serde(flatten)]
    pub extra: serde_json::Map<String, serde_json::Value>,
}

#[derive(Default, Serialize, Deserialize)]
struct SessionsFile {
    #[serde(default)]
    sessions: Vec<Session>,
    /// The profiles' totals from before 1.0.9 have been carried in (once, ever).
    #[serde(default)]
    migrated: bool,
    #[serde(flatten)]
    extra: serde_json::Map<String, serde_json::Value>,
}

fn path(root: &Path) -> PathBuf {
    root.join(FILE)
}

/// Adds `seconds` to `profile_id`'s earlier entry, making one if there is none.
fn add_earlier(sessions: &mut Vec<Session>, profile_id: &str, seconds: u64) {
    if seconds == 0 {
        return;
    }
    match sessions.iter_mut().find(|s| s.earlier && s.profile_id == profile_id) {
        Some(entry) => entry.seconds = entry.seconds.saturating_add(seconds),
        None => sessions.insert(0, Session { profile_id: profile_id.to_owned(), started: 0, seconds, earlier: true, ..Default::default() }),
    }
}

/// Carries each profile's total from before 1.0.9 in as its earlier entry: what its `play_seconds` holds beyond the sessions
/// already recorded for it. Runs once per file; `profiles` is each profile's id and `play_seconds`.
fn migrate(file: &mut SessionsFile, profiles: &[(String, u64)]) -> bool {
    if file.migrated {
        return false;
    }
    for (id, total) in profiles {
        let recorded: u64 = file.sessions.iter().filter(|s| &s.profile_id == id).map(|s| s.seconds).sum();
        add_earlier(&mut file.sessions, id, total.saturating_sub(recorded));
    }
    file.migrated = true;
    true
}

/// Each profile's id and stored total, or None when the profile list exists but can't be read or parsed right now (then
/// the carry-over waits for a later read instead of marking itself done with nothing carried). No file at all is a new
/// install: no profiles, nothing to carry.
fn profile_totals(profiles: &Path) -> Option<Vec<(String, u64)>> {
    let bytes = match std::fs::read(profiles) {
        Ok(bytes) => bytes,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Some(Vec::new()),
        Err(_) => return None,
    };
    let file: crate::data::ProfilesFile = serde_json::from_slice(&bytes).ok()?;
    Some(file.profiles.into_iter().map(|p| (p.id, p.play_seconds)).collect())
}

fn save(root: &Path, file: &SessionsFile) -> CmdResult<()> {
    let bytes = serde_json::to_vec_pretty(file).map_err(|e| e.to_string())?;
    write_atomic(&path(root), &bytes)
}

/// The list as stored.
/// - No file is a new install (an empty list).
/// - A file that can't be read right now (locked by another program, a disk error) is an error: nothing is saved over it.
/// - A JSON object with a `sessions` array that this version can't read (a newer Flint's, after a downgrade) is an error
///   too (`NEWER_ERROR`), never set aside: sessions wait in the pending file until the newer Flint is back.
/// - Anything else (bytes that aren't JSON, or JSON no Flint writes, such as null or []) is damaged and set aside as `play-sessions.json.bad-<unix seconds>[-n]` and logged; the
///   sessions still readable up to the damage are kept, and the carry-over then tops every profile back up to its total.
///   If the file can't be set aside, that is an error.
fn read_file(root: &Path) -> CmdResult<SessionsFile> {
    let at = path(root);
    let bytes = match std::fs::read(&at) {
        Ok(bytes) => bytes,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(SessionsFile::default()),
        Err(error) => return Err(format!("Your play sessions couldn't be read right now ({error}).")),
    };
    let parse = match serde_json::from_slice::<SessionsFile>(&bytes) {
        Ok(file) => return Ok(file),
        Err(parse) => parse,
    };
    if serde_json::from_slice::<serde_json::Value>(&bytes).is_ok_and(|v| v.get("sessions").is_some_and(|s| s.is_array())) {
        return Err(format!("{NEWER_ERROR} Your play sessions were saved by a newer Flint and can't be read by this one ({parse})."));
    }
    let aside = set_aside_name(root, FILE);
    std::fs::rename(&at, &aside).map_err(|error| format!("Your play sessions file is damaged and couldn't be set aside ({error})."))?;
    let sessions = salvage(&bytes);
    eprintln!("[flint] play-sessions.json couldn't be read ({parse}); it was kept as {} and {} sessions were recovered", aside.display(), sessions.len());
    Ok(SessionsFile { sessions, ..Default::default() })
}

/// A name no earlier set-aside file has: `<file>.bad-<unix seconds>`, then `-2`, `-3`... within one second.
fn set_aside_name(root: &Path, file: &str) -> PathBuf {
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    let mut name = root.join(format!("{file}.bad-{now}"));
    let mut n = 2;
    while name.exists() {
        name = root.join(format!("{file}.bad-{now}-{n}"));
        n += 1;
    }
    name
}

/// The sessions a damaged file still holds in order, up to the first one that doesn't read (a file cut short).
fn salvage(bytes: &[u8]) -> Vec<Session> {
    let text = String::from_utf8_lossy(bytes);
    let Some(start) = text.find("\"sessions\"").and_then(|at| text[at..].find('[').map(|open| at + open + 1)) else { return Vec::new() };
    let mut rest = &text[start..];
    let mut out = Vec::new();
    loop {
        rest = rest.trim_start_matches(|c: char| c.is_whitespace() || c == ',');
        let mut one = serde_json::Deserializer::from_str(rest).into_iter::<Session>();
        match one.next() {
            Some(Ok(session)) => {
                out.push(session);
                rest = &rest[one.byte_offset()..];
            }
            _ => return out,
        }
    }
}

/// Folds waiting sessions in (once each: one already in the list isn't added again), in order of `started`. None when
/// there is no pending file; else the lines that didn't read (kept by the caller, never dropped).
fn fold_pending(root: &Path, file: &mut SessionsFile) -> Option<Vec<String>> {
    let text = std::fs::read_to_string(root.join(PENDING)).ok()?;
    let mut unread = Vec::new();
    for line in text.lines().map(str::trim).filter(|line| !line.is_empty()) {
        let Ok(session) = serde_json::from_str::<Session>(line) else {
            unread.push(line.to_owned());
            continue;
        };
        let known = file.sessions.iter().any(|s| !s.earlier && s.profile_id == session.profile_id && s.started == session.started && s.seconds == session.seconds);
        if !known && session.seconds >= MIN_SECONDS {
            file.sessions.push(session);
        }
    }
    // Earlier entries first, then oldest to newest, before the oldest past MAX_SESSIONS fold away.
    file.sessions.sort_by_key(|s| (!s.earlier, s.started));
    trim(file);
    Some(unread)
}

/// The list, migrated first if it hasn't been and the profiles can be read (and saved then). Call with FILE_LOCK held.
/// Waiting sessions are folded in before the carry-over, which then doesn't count them twice.
fn load_locked(root: &Path, profiles: &Path) -> CmdResult<SessionsFile> {
    let mut file = read_file(root)?;
    if let Some(unread) = fold_pending(root, &mut file) {
        match save(root, &file) {
            // Lines that didn't read are kept beside it (`.pending.jsonl.bad-<unix>`) before the pending file goes.
            Ok(()) => {
                let kept = unread.is_empty() || std::fs::write(set_aside_name(root, PENDING), unread.join("\n") + "\n").is_ok();
                if kept {
                    let _ = std::fs::remove_file(root.join(PENDING));
                } else {
                    eprintln!("[flint] waiting play sessions that didn't read were left in {PENDING}");
                }
            }
            Err(error) => eprintln!("[flint] waiting play sessions weren't saved yet: {error}"),
        }
    }
    if !file.migrated {
        match profile_totals(profiles) {
            Some(totals) => {
                migrate(&mut file, &totals);
                if let Err(error) = save(root, &file) {
                    eprintln!("[flint] earlier play time wasn't saved: {error}");
                }
            }
            None => {
                if !UNREADABLE_LOGGED.swap(true, Ordering::Relaxed) {
                    eprintln!("[flint] the profile list couldn't be read, so earlier play time is carried over later");
                }
            }
        }
    }
    Ok(file)
}

/// Adds one finished session under the lock and saves it atomically (a temporary file renamed over the list).
fn record_at(root: &Path, profiles: &Path, session: Session) -> CmdResult<()> {
    let _guard = FILE_LOCK.lock().unwrap_or_else(|poisoned| poisoned.into_inner());
    let mut file = load_locked(root, profiles)?;
    append(&mut file, session);
    save(root, &file)
}

/// Adds a session (runs shorter than `MIN_SECONDS` are skipped); past `MAX_SESSIONS` the oldest fold into earlier entries.
fn append(file: &mut SessionsFile, session: Session) {
    if session.seconds < MIN_SECONDS {
        return;
    }
    file.sessions.push(session);
    trim(file);
}

/// Past `MAX_SESSIONS` the oldest sessions fold into their profile's earlier entry.
fn trim(file: &mut SessionsFile) {
    while file.sessions.iter().filter(|s| !s.earlier).count() > MAX_SESSIONS {
        let Some(oldest) = file.sessions.iter().position(|s| !s.earlier) else { break };
        let gone = file.sessions.remove(oldest);
        add_earlier(&mut file.sessions, &gone.profile_id, gone.seconds);
    }
}

/// Records a finished game session. Call it before the profile's `play_seconds` takes this session, so the one-time
/// migration (on a first run straight into a game) doesn't count it twice. A list that can't be saved is tried three
/// times, 300 ms apart; then the session waits in the pending file, so it is never lost.
pub async fn record(state: &AppState, profile_id: &str, started: std::time::SystemTime, seconds: u64) {
    let started = started.duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    let session = Session { profile_id: profile_id.to_owned(), started, seconds, ..Default::default() };
    let (root, profiles) = (&state.paths.root, state.paths.profiles());
    let mut last = String::new();
    for attempt in 0..3 {
        if attempt > 0 {
            tokio::time::sleep(std::time::Duration::from_millis(300)).await;
        }
        match record_at(root, &profiles, session.clone()) {
            Ok(()) => return,
            Err(error) => last = error,
        }
    }
    match record_pending(root, &session) {
        Ok(()) => eprintln!("[flint] the play session waits to be saved ({last})"),
        Err(error) => eprintln!("[flint] the play session wasn't recorded: {last}; {error}"),
    }
}

/// Appends a session to the pending file (no read, so a locked or damaged list doesn't stop it).
fn record_pending(root: &Path, session: &Session) -> CmdResult<()> {
    use std::io::Write;
    if session.seconds < MIN_SECONDS {
        return Ok(());
    }
    let _guard = FILE_LOCK.lock().unwrap_or_else(|poisoned| poisoned.into_inner());
    let line = serde_json::to_string(session).map_err(|e| e.to_string())?;
    let mut out = std::fs::OpenOptions::new().create(true).append(true).open(root.join(PENDING)).map_err(|e| e.to_string())?;
    // A newline first: it ends any line an earlier write left unfinished (a crash mid-write), so this one reads.
    out.write_all(format!("\n{line}\n").as_bytes()).map_err(|e| e.to_string())?;
    out.sync_all().map_err(|e| e.to_string())
}

#[tauri::command]
pub async fn play_sessions(app: AppHandle) -> CmdResult<Vec<Session>> {
    crate::data::blocking(&app, |state| {
        let _guard = FILE_LOCK.lock().unwrap_or_else(|poisoned| poisoned.into_inner());
        load_locked(&state.paths.root, &state.paths.profiles()).map(|file| file.sessions)
    })
    .await?
}

#[cfg(test)]
mod tests {
    use super::*;

    fn session(id: &str, started: u64, seconds: u64) -> Session {
        Session { profile_id: id.into(), started, seconds, ..Default::default() }
    }
    fn earlier(id: &str, seconds: u64) -> Session {
        Session { profile_id: id.into(), started: 0, seconds, earlier: true, ..Default::default() }
    }

    #[test]
    fn sessions_are_kept_in_order_and_short_runs_skipped() {
        let mut file = SessionsFile::default();
        append(&mut file, session("a", 100, 600));
        append(&mut file, session("a", 200, 5));
        append(&mut file, session("b", 300, 3600));
        assert_eq!(file.sessions, vec![session("a", 100, 600), session("b", 300, 3600)]);
    }

    #[test]
    fn the_oldest_sessions_fold_into_earlier_play() {
        let mut file = SessionsFile { sessions: (0..MAX_SESSIONS as u64).map(|i| session("a", i + 1, 60)).collect(), migrated: true, ..Default::default() };
        append(&mut file, session("b", 99_999, 60));
        let recorded: Vec<_> = file.sessions.iter().filter(|s| !s.earlier).collect();
        assert_eq!(recorded.len(), MAX_SESSIONS);
        assert_eq!(recorded[0].started, 2);
        assert_eq!(recorded.last().unwrap().profile_id, "b");
        // The dropped minute is still in a's total.
        assert_eq!(file.sessions.iter().find(|s| s.earlier), Some(&earlier("a", 60)));
        assert_eq!(file.sessions.iter().map(|s| s.seconds).sum::<u64>(), (MAX_SESSIONS as u64 + 1) * 60);
    }

    #[test]
    fn an_upgrade_from_1_0_8_keeps_every_hour_once() {
        // 1.0.8 had only totals: no file at all.
        let mut file = SessionsFile::default();
        assert!(migrate(&mut file, &[("a".into(), 15 * 3600), ("b".into(), 0)]));
        assert_eq!(file.sessions, vec![earlier("a", 15 * 3600)]);
        // Only once: a later run changes nothing, and a new session adds to it.
        assert!(!migrate(&mut file, &[("a".into(), 99 * 3600)]));
        append(&mut file, session("a", 1_000, 1_800));
        assert_eq!(file.sessions.iter().map(|s| s.seconds).sum::<u64>(), 15 * 3600 + 1_800);
    }

    #[test]
    fn migration_counts_only_what_sessions_dont_hold() {
        let mut file = SessionsFile { sessions: vec![session("a", 100, 3600)], migrated: false, ..Default::default() };
        migrate(&mut file, &[("a".into(), 5 * 3600), ("c".into(), 1_000)]);
        let total = |id: &str| file.sessions.iter().filter(|s| s.profile_id == id).map(|s| s.seconds).sum::<u64>();
        assert_eq!(total("a"), 5 * 3600);
        assert_eq!(total("c"), 1_000);
    }

    fn profiles_json(dir: &Path, totals: &[(&str, u64)]) -> PathBuf {
        let file = crate::data::ProfilesFile {
            profiles: totals.iter().map(|(id, s)| crate::data::Profile { id: (*id).into(), play_seconds: *s, ..Default::default() }).collect(),
            ..Default::default()
        };
        let at = dir.join("profiles.json");
        write_json(&at, &file).unwrap();
        at
    }

    #[test]
    fn sessions_ending_together_are_all_kept() {
        let dir = TestDir::new();
        let profiles = profiles_json(&dir.0, &[("a", 0), ("b", 0)]);
        // Eight games closing at once (two profiles, Instant Swaps): every session survives, none overwrites another.
        std::thread::scope(|scope| {
            for i in 0..8u64 {
                let (root, profiles) = (&dir.0, &profiles);
                scope.spawn(move || record_at(root, profiles, session(if i % 2 == 0 { "a" } else { "b" }, 1_000 + i, 600 + i)).unwrap());
            }
        });
        let file: SessionsFile = read_json(&path(&dir.0));
        let mut starts: Vec<u64> = file.sessions.iter().map(|s| s.started).collect();
        starts.sort();
        assert_eq!(starts, (1_000..1_008).collect::<Vec<_>>());
        assert!(file.migrated);
        // Nothing is left beside it from the atomic saves.
        let stray: Vec<_> = std::fs::read_dir(&dir.0).unwrap().flatten().map(|e| e.file_name().to_string_lossy().into_owned()).filter(|n| n.contains("tmp")).collect();
        assert!(stray.is_empty(), "{stray:?}");
    }

    #[test]
    fn an_unreadable_profile_list_waits_instead_of_losing_earlier_play() {
        let dir = TestDir::new();
        let profiles = dir.0.join("profiles.json");
        std::fs::write(&profiles, b"{ not json").unwrap();
        let file = load_locked(&dir.0, &profiles).unwrap();
        assert!(!file.migrated, "not marked done with nothing carried");
        assert!(file.sessions.is_empty());
        // A session recorded meanwhile is kept, and the carry-over still happens once the list reads again.
        record_at(&dir.0, &profiles, session("a", 500, 1_800)).unwrap();
        profiles_json(&dir.0, &[("a", 15 * 3600)]);
        let file = load_locked(&dir.0, &profiles).unwrap();
        assert!(file.migrated);
        assert_eq!(file.sessions.iter().map(|s| s.seconds).sum::<u64>(), 15 * 3600);
        assert_eq!(file.sessions.iter().filter(|s| s.earlier).count(), 1);
        // A new install (no profile list at all) has nothing to carry and is done.
        let fresh = TestDir::new();
        assert!(load_locked(&fresh.0, &fresh.0.join("profiles.json")).unwrap().migrated);
    }

    #[test]
    fn a_damaged_sessions_file_is_set_aside_never_overwritten() {
        let dir = TestDir::new();
        let profiles = profiles_json(&dir.0, &[("a", 3 * 3600)]);
        let garbage = b"{ \"sessions\": [ this is not json";
        std::fs::write(path(&dir.0), garbage).unwrap();
        // Reading it (what opening Playtime does) keeps the bad bytes, under a name of their own.
        let file = load_locked(&dir.0, &profiles).unwrap();
        let aside: Vec<_> = std::fs::read_dir(&dir.0)
            .unwrap()
            .filter_map(|e| e.ok())
            .filter(|e| e.file_name().to_string_lossy().starts_with("play-sessions.json.bad-"))
            .collect();
        assert_eq!(aside.len(), 1, "the damaged file is set aside");
        assert_eq!(std::fs::read(aside[0].path()).unwrap(), garbage, "byte for byte");
        // The fresh list carries the profile's total back in, and a new session saves next to the kept file.
        assert_eq!(file.sessions.iter().map(|s| s.seconds).sum::<u64>(), 3 * 3600);
        record_at(&dir.0, &profiles, session("a", 900, 600)).unwrap();
        assert_eq!(std::fs::read(aside[0].path()).unwrap(), garbage);
    }

    #[cfg(windows)]
    #[test]
    fn a_sessions_file_that_cant_be_read_is_an_error_and_is_not_saved_over() {
        use std::os::windows::fs::OpenOptionsExt;
        let dir = TestDir::new();
        let profiles = profiles_json(&dir.0, &[("a", 3600)]);
        record_at(&dir.0, &profiles, session("a", 100, 1_200)).unwrap();
        let before = std::fs::read(path(&dir.0)).unwrap();
        // Another program holds the file with no sharing (as an antivirus scan can): reads fail with a sharing violation.
        let held = std::fs::OpenOptions::new().read(true).share_mode(0).open(path(&dir.0)).unwrap();
        assert!(load_locked(&dir.0, &profiles).is_err());
        assert!(record_at(&dir.0, &profiles, session("a", 200, 1_200)).is_err());
        // What record() does then: the session waits beside the list.
        record_pending(&dir.0, &session("a", 200, 1_200)).unwrap();
        drop(held);
        assert_eq!(std::fs::read(path(&dir.0)).unwrap(), before, "untouched");
        // The next good read folds it in.
        let starts: Vec<u64> = load_locked(&dir.0, &profiles).unwrap().sessions.iter().filter(|s| !s.earlier).map(|s| s.started).collect();
        assert_eq!(starts, vec![100, 200]);
    }

    #[test]
    fn a_file_cut_short_keeps_the_sessions_before_the_damage() {
        let dir = TestDir::new();
        let profiles = profiles_json(&dir.0, &[("a", 3600)]);
        let cut = br#"{ "sessions": [ { "profileId": "a", "started": 5, "seconds": 600 }, { "profileId": "a", "started": 9, "seconds": 1200 }, { "profileId": "a", "sta"#;
        std::fs::write(path(&dir.0), cut).unwrap();
        let file = load_locked(&dir.0, &profiles).unwrap();
        let recorded: Vec<_> = file.sessions.iter().filter(|s| !s.earlier).map(|s| s.started).collect();
        assert_eq!(recorded, vec![5, 9]);
        // The carry-over tops the profile back up to its total, counting the recovered sessions once.
        assert_eq!(file.sessions.iter().map(|s| s.seconds).sum::<u64>(), 3600);
    }

    #[test]
    fn set_aside_files_never_overwrite_each_other() {
        let dir = TestDir::new();
        let first = set_aside_name(&dir.0, FILE);
        std::fs::write(&first, b"one").unwrap();
        let second = set_aside_name(&dir.0, FILE);
        assert_ne!(first, second);
        std::fs::write(&second, b"two").unwrap();
        assert_ne!(set_aside_name(&dir.0, FILE), second);
        assert_eq!(std::fs::read(&first).unwrap(), b"one");
    }

    #[test]
    fn a_newer_flints_list_is_never_set_aside_and_its_fields_are_kept() {
        let dir = TestDir::new();
        let profiles = profiles_json(&dir.0, &[("a", 0)]);
        // A retyped field this version can't read: an error, the file stays where it is, untouched.
        let retyped = br#"{ "sessions": [ { "profileId": "a", "started": "today", "seconds": 60 } ], "migrated": true }"#;
        std::fs::write(path(&dir.0), retyped).unwrap();
        assert!(load_locked(&dir.0, &profiles).is_err());
        assert!(record_at(&dir.0, &profiles, session("a", 100, 600)).is_err());
        assert_eq!(std::fs::read(path(&dir.0)).unwrap(), retyped);
        assert_eq!(std::fs::read_dir(&dir.0).unwrap().flatten().filter(|e| e.file_name().to_string_lossy().contains(".bad-")).count(), 0);
        // New fields only: read, and kept through a save.
        write_json(&path(&dir.0), &serde_json::json!({ "sessions": [{ "profileId": "a", "started": 5, "seconds": 60, "server": "mc.example" }], "migrated": true, "version": 3 })).unwrap();
        record_at(&dir.0, &profiles, session("a", 100, 600)).unwrap();
        let back: serde_json::Value = read_json(&path(&dir.0));
        assert_eq!(back["version"], 3);
        assert_eq!(back["sessions"][0]["server"], "mc.example");
        assert_eq!(back["sessions"][1]["started"], 100);
    }

    #[test]
    fn a_session_that_couldnt_be_saved_waits_and_is_folded_in_once() {
        let dir = TestDir::new();
        let profiles = profiles_json(&dir.0, &[("a", 0)]);
        record_at(&dir.0, &profiles, session("a", 100, 600)).unwrap();
        record_pending(&dir.0, &session("a", 200, 900)).unwrap();
        record_pending(&dir.0, &session("a", 300, 5)).unwrap();
        let file = load_locked(&dir.0, &profiles).unwrap();
        assert_eq!(file.sessions.iter().map(|s| s.started).collect::<Vec<_>>(), vec![100, 200]);
        assert!(!dir.0.join(PENDING).exists(), "folded and removed");
        let saved: SessionsFile = read_json(&path(&dir.0));
        assert_eq!(saved.sessions.len(), 2);
        // A pending file left behind (its removal failed) isn't counted twice.
        record_pending(&dir.0, &session("a", 200, 900)).unwrap();
        assert_eq!(load_locked(&dir.0, &profiles).unwrap().sessions.len(), 2);
    }

    #[test]
    fn a_line_left_unfinished_never_costs_the_next_session() {
        let dir = TestDir::new();
        let profiles = profiles_json(&dir.0, &[("a", 0)]);
        record_at(&dir.0, &profiles, session("a", 500, 600)).unwrap();
        // A write cut off by a power cut, then the next session waiting after it; and a line a newer build wrote.
        std::fs::write(dir.0.join(PENDING), b"{\"profileId\":\"a\",\"sta").unwrap();
        record_pending(&dir.0, &session("a", 900, 1_200)).unwrap();
        record_pending(&dir.0, &session("a", 100, 300)).unwrap();
        let mut pending = std::fs::OpenOptions::new().append(true).open(dir.0.join(PENDING)).unwrap();
        std::io::Write::write_all(&mut pending, b"{\"profileId\":\"a\",\"started\":\"later\",\"seconds\":60}\n").unwrap();
        drop(pending);
        let file = load_locked(&dir.0, &profiles).unwrap();
        // Both whole sessions are in, in order of start.
        assert_eq!(file.sessions.iter().map(|s| s.started).collect::<Vec<_>>(), vec![100, 500, 900]);
        // The two lines that didn't read are kept beside the list, not dropped.
        let kept: Vec<_> = std::fs::read_dir(&dir.0).unwrap().flatten().filter(|e| e.file_name().to_string_lossy().starts_with("play-sessions.pending.jsonl.bad-")).collect();
        assert_eq!(kept.len(), 1);
        let text = std::fs::read_to_string(kept[0].path()).unwrap();
        assert!(text.contains("\"sta\n") || text.lines().any(|l| l == "{\"profileId\":\"a\",\"sta"), "{text}");
        assert!(text.contains("\"later\""), "{text}");
        assert!(!dir.0.join(PENDING).exists());
    }

    #[test]
    fn only_a_list_with_sessions_counts_as_a_newer_flints() {
        let dir = TestDir::new();
        let profiles = profiles_json(&dir.0, &[("a", 600)]);
        // JSON no Flint writes is damaged: set aside, the list starts again with the profile's total.
        for (i, bytes) in [&b"null"[..], b"[]", b"\"x\"", b"{\"sessions\": 5}"].into_iter().enumerate() {
            std::fs::write(path(&dir.0), bytes).unwrap();
            let file = load_locked(&dir.0, &profiles).unwrap_or_else(|e| panic!("{i}: {e}"));
            assert_eq!(file.sessions.iter().map(|s| s.seconds).sum::<u64>(), 600, "{i}");
            std::fs::remove_file(path(&dir.0)).unwrap();
        }
        let aside = std::fs::read_dir(&dir.0).unwrap().flatten().filter(|e| e.file_name().to_string_lossy().starts_with("play-sessions.json.bad-")).count();
        assert_eq!(aside, 4);
        // An object with a sessions array this version can't read: newer, an error the UI can tell apart.
        std::fs::write(path(&dir.0), br#"{ "sessions": [ { "profileId": 7 } ] }"#).unwrap();
        assert!(load_locked(&dir.0, &profiles).err().is_some_and(|e| e.starts_with(NEWER_ERROR)));
    }

    #[test]
    fn a_waiting_session_before_the_carry_over_counts_once() {
        let dir = TestDir::new();
        // 1.0.8's total already holds the waiting session (play_seconds grows after record).
        let profiles = profiles_json(&dir.0, &[("a", 3600 + 900)]);
        record_pending(&dir.0, &session("a", 200, 900)).unwrap();
        let file = load_locked(&dir.0, &profiles).unwrap();
        assert_eq!(file.sessions.iter().map(|s| s.seconds).sum::<u64>(), 3600 + 900);
    }

    #[test]
    fn the_migration_is_saved_and_files_without_the_flag_still_read() {
        let dir = TestDir::new();
        write_json(&path(&dir.0), &serde_json::json!({ "sessions": [{ "profileId": "a", "started": 5, "seconds": 60 }] })).unwrap();
        let mut file: SessionsFile = read_json(&path(&dir.0));
        assert!(!file.migrated);
        migrate(&mut file, &[("a".into(), 600)]);
        write_json(&path(&dir.0), &file).unwrap();
        let back: SessionsFile = read_json(&path(&dir.0));
        assert!(back.migrated);
        assert_eq!(back.sessions, vec![earlier("a", 540), session("a", 5, 60)]);
    }
}
