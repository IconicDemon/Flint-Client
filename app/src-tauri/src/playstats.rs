//! Play sessions for the Playtime view: when each game session started, in which profile, and for how long. Kept on this
//! computer only (`play-sessions.json` in Flint's data folder), newest last, the most recent `MAX_SESSIONS`. A profile's
//! total stays in its own `play_seconds`, which counts sessions from before this file existed too.

use crate::core::*;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};
use tauri::AppHandle;

const FILE: &str = "play-sessions.json";
/// About two years of daily play; the oldest go first.
const MAX_SESSIONS: usize = 2000;
/// Shorter runs (a crash on start, a quick check) aren't play.
const MIN_SECONDS: u64 = 20;

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Session {
    pub profile_id: String,
    /// Unix seconds.
    pub started: u64,
    pub seconds: u64,
}

#[derive(Default, Serialize, Deserialize)]
struct SessionsFile {
    #[serde(default)]
    sessions: Vec<Session>,
}

fn path(root: &Path) -> PathBuf {
    root.join(FILE)
}

/// Adds a session to `root`'s list (the oldest dropped past `MAX_SESSIONS`); runs shorter than `MIN_SECONDS` are skipped.
fn append(root: &Path, session: Session) -> CmdResult<()> {
    if session.seconds < MIN_SECONDS {
        return Ok(());
    }
    let mut file: SessionsFile = read_json(&path(root));
    file.sessions.push(session);
    let over = file.sessions.len().saturating_sub(MAX_SESSIONS);
    file.sessions.drain(..over);
    write_json(&path(root), &file)
}

/// Records a finished game session. A failure is only logged: the profile's total is kept separately.
pub fn record(state: &AppState, profile_id: &str, started: std::time::SystemTime, seconds: u64) {
    let started = started.duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    let session = Session { profile_id: profile_id.to_owned(), started, seconds };
    if let Err(error) = append(&state.paths.root, session) {
        eprintln!("[flint] the play session wasn't recorded: {error}");
    }
}

#[tauri::command]
pub async fn play_sessions(app: AppHandle) -> CmdResult<Vec<Session>> {
    crate::data::blocking(&app, |state| read_json::<SessionsFile>(&path(&state.paths.root)).sessions).await
}

#[cfg(test)]
mod tests {
    use super::*;

    fn session(id: &str, started: u64, seconds: u64) -> Session {
        Session { profile_id: id.into(), started, seconds }
    }

    #[test]
    fn sessions_are_kept_in_order_and_short_runs_skipped() {
        let dir = TestDir::new();
        append(&dir.0, session("a", 100, 600)).unwrap();
        append(&dir.0, session("a", 200, 5)).unwrap();
        append(&dir.0, session("b", 300, 3600)).unwrap();
        let file: SessionsFile = read_json(&path(&dir.0));
        assert_eq!(file.sessions, vec![session("a", 100, 600), session("b", 300, 3600)]);
    }

    #[test]
    fn the_oldest_sessions_go_first() {
        let dir = TestDir::new();
        let full = SessionsFile { sessions: (0..MAX_SESSIONS as u64).map(|i| session("a", i, 60)).collect() };
        write_json(&path(&dir.0), &full).unwrap();
        append(&dir.0, session("b", 99_999, 60)).unwrap();
        let file: SessionsFile = read_json(&path(&dir.0));
        assert_eq!(file.sessions.len(), MAX_SESSIONS);
        assert_eq!(file.sessions[0].started, 1);
        assert_eq!(file.sessions.last().unwrap().profile_id, "b");
    }
}
