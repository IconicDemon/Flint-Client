//! Restart now: a mod the in-game Library adds or takes out applies at the game's next start (owner, 1.0.5: an install never
//! starts a second game or swaps), and the Library's "Restart now" restarts Minecraft cleanly, back where the player was.
//! It is 1.0.4's Instant Swap sequential path, the one way it goes now:
//!
//! 1. The player presses Restart now ([`restart`]): the launcher checks the profile would start with its new mod set (else
//!    the player keeps playing and hears why), and the game's next [`status`] says `ready` (`sequential`).
//! 2. The game shows "Restarting Minecraft…", writes that frame for the still window (`swapstill.rs`), saves its options,
//!    saves and leaves its world or server, and hands over where it was, its window and GUI scale ([`go`]); then it quits.
//! 3. Once it has ended, the mods taken out are deleted, and the launcher starts the profile again
//!    ([`crate::game::launch_standby`]): its window hidden, at normal priority, it reads the old game's options, joins the
//!    same world or server, takes the old window's place and shape and only then shows itself. The still covers the gap:
//!    never a desktop, a black window or a loading screen.
//! 4. The new game is the profile's running game.

use crate::core::*;
use serde_json::{json, Value};
use std::collections::HashMap;
use std::sync::Mutex;
use std::time::Duration;
use tauri::{AppHandle, Manager};

/// Tells Flint's runtime that its game is the restarted one (hidden and silent until it is back where the player was).
pub const ENV_STANDBY: &str = "FLINT_SWAP_STANDBY";
/// How long a handed-over game is waited for to end before the new one starts anyway.
const OLD_GAME_ENDS: Duration = Duration::from_secs(90);

#[derive(Clone, Debug, PartialEq)]
pub enum Phase {
    /// The player asked for a restart: the game hands over at its next status.
    Restart,
    /// The new game couldn't start: said once to the game that asks.
    Failed(String),
    /// The old game handed over; the new game takes it from here.
    Go,
    /// The old game ended and the new one is the profile's game (its handover stays readable for it).
    Done,
}

#[derive(Debug)]
struct Swap {
    generation: u64,
    phase: Phase,
    /// The new game's link secret and process, once started.
    secret: Option<String>,
    pid: Option<u32>,
    kill: Option<tokio::sync::oneshot::Sender<()>>,
    /// Set once the new game is the profile's game: its end is then the profile's end, not a failed restart.
    taken: Option<std::sync::Arc<std::sync::atomic::AtomicBool>>,
    /// The new game is in the world and in front (its status says `taken`).
    joined: bool,
    /// Where the player was and the old window (from [`go`]), for the new game.
    handover: Option<Value>,
}

/// Every profile's restart, at most one each.
#[derive(Default)]
pub struct Swaps {
    swaps: Mutex<HashMap<String, Swap>>,
    changed: tokio::sync::Notify,
}

impl Swaps {
    fn with<T>(&self, profile: &str, f: impl FnOnce(&mut Swap) -> T) -> Option<T> {
        self.swaps.lock().unwrap().get_mut(profile).map(f)
    }

    /// Whether the profile's game is handing over to a new one (its end isn't the profile's end).
    pub fn handing_over(&self, profile: &str) -> bool {
        self.with(profile, |s| s.phase == Phase::Go).unwrap_or(false)
    }

    /// The new game of `generation` started: its secret, process and kill switch.
    pub fn started(
        &self,
        profile: &str,
        generation: u64,
        secret: String,
        pid: Option<u32>,
        kill: tokio::sync::oneshot::Sender<()>,
        taken: std::sync::Arc<std::sync::atomic::AtomicBool>,
    ) -> bool {
        self.with(profile, |s| {
            if s.generation != generation || s.phase != Phase::Go {
                return Err(kill);
            }
            s.secret = Some(secret);
            s.pid = pid;
            s.kill = Some(kill);
            s.taken = Some(taken);
            Ok(())
        })
        .map(|r| r.map_err(|kill| { let _ = kill.send(()); }).is_ok())
        .unwrap_or(false)
    }

    /// The new game of `generation` couldn't start or ended before it took over.
    pub fn failed(&self, profile: &str, generation: u64, reason: String) -> bool {
        let mut still_down = false;
        self.with(profile, |s| {
            if s.generation == generation && s.phase != Phase::Failed(reason.clone()) {
                eprintln!("[flint] restart: the new game couldn't start: {reason}");
                still_down = true;
                s.phase = Phase::Failed(reason);
                s.secret = None;
                s.pid = None;
                s.kill = None;
            }
        });
        self.changed.notify_waiters();
        still_down
    }

    /// The new game took over and the old one ended: the restart is done. The new game's process and kill switch.
    pub fn finish(&self, profile: &str, generation: u64) -> Option<(Option<u32>, Option<tokio::sync::oneshot::Sender<()>>)> {
        self.with(profile, |s| {
            if s.generation != generation || s.phase != Phase::Go {
                return None;
            }
            s.phase = Phase::Done;
            if let Some(taken) = &s.taken {
                taken.store(true, std::sync::atomic::Ordering::SeqCst);
            }
            Some((s.pid, s.kill.take()))
        })
        .flatten()
    }

    /// The restart of `generation` didn't go through after the handover (the new game couldn't start): forgotten.
    pub fn drop_swap(&self, profile: &str, generation: u64) {
        let mut swaps = self.swaps.lock().unwrap();
        if swaps.get(profile).is_some_and(|s| s.generation == generation) {
            swaps.remove(profile);
        }
    }

    /// The player asked for a restart (a new generation), unless one is already handing over. The generation, or None.
    fn ask(&self, profile: &str) -> Option<u64> {
        let mut map = self.swaps.lock().unwrap();
        let swap = map.entry(profile.to_owned()).or_insert(Swap { generation: 0, phase: Phase::Done, secret: None, pid: None, kill: None, taken: None, joined: false, handover: None });
        if swap.phase == Phase::Go {
            return None;
        }
        swap.generation += 1;
        swap.phase = Phase::Restart;
        swap.secret = None;
        swap.pid = None;
        swap.taken = None;
        swap.joined = false;
        swap.handover = None;
        if let Some(kill) = swap.kill.take() {
            let _ = kill.send(());
        }
        Some(swap.generation)
    }
}

fn swaps(app: &AppHandle) -> std::sync::Arc<Swaps> {
    app.state::<AppState>().game_link.swaps.clone()
}

/// The player pressed Restart now in the profile's running game (the in-game Library): what Fabric would refuse to start
/// with is said now, and the player keeps the game they have; else the game hands over at its next status.
pub fn restart(app: &AppHandle, profile: &str) -> CmdResult<Value> {
    let state = app.state::<AppState>();
    if !crate::content::livepacks::running(&state, profile) {
        return Err("Minecraft isn't running from Flint.".into());
    }
    crate::content::launch_preflight(&state, profile)?;
    crate::content::dependency_check(&state, profile)?;
    let all = swaps(app);
    let asked = all.ask(profile).is_some();
    all.changed.notify_waiters();
    if asked {
        eprintln!("[flint] restart: the player asked to restart Minecraft with the new mods");
    }
    Ok(json!({ "restarting": true }))
}

/// The game asks how its restart goes: `none` (nothing asked), `ready` (hand over now; always `sequential`: the new game
/// starts after this one ends), `failed` with the reason (keep playing), then `handing-over` and `taken`.
pub fn status(app: &AppHandle, profile: &str) -> Value {
    let all = swaps(app);
    let reply = all.with(profile, |s| match &s.phase {
        Phase::Restart => json!({ "state": "ready", "sequential": true, "titles": [] }),
        Phase::Failed(reason) => json!({ "state": "failed", "reason": reason, "titles": [] }),
        Phase::Go if s.joined => json!({ "state": "taken" }),
        Phase::Go => json!({ "state": "handing-over" }),
        Phase::Done => json!({ "state": "none" }),
    });
    // A failure is said once; the next Restart now tries again.
    if reply.as_ref().is_some_and(|r| r["state"] == "failed") {
        all.swaps.lock().unwrap().remove(profile);
    }
    reply.unwrap_or_else(|| json!({ "state": "none" }))
}

/// The new game is at its main menu.
pub fn ready(app: &AppHandle, profile: &str, secret: &str) -> Value {
    let all = swaps(app);
    let ok = all.with(profile, |s| s.secret.as_deref() == Some(secret));
    all.changed.notify_waiters();
    json!({ "ready": ok == Some(true) })
}

/// The longest the still waits for the old game to have ended before it fades anyway.
const OLD_WINDOW_GONE: Duration = Duration::from_secs(4);

/// The still fades only on proof: the new game reports at least this many frames presented in front, showing the world.
pub const FRAMES_FOR_STILL: u32 = 3;

/// The new game is in the world and showing in the old window's place: the still goes.
pub fn joined(app: &AppHandle, profile: &str, secret: &str, frames: u32) -> Value {
    let ok = swaps(app).with(profile, |s| {
        let mine = s.secret.as_deref() == Some(secret) && matches!(s.phase, Phase::Go | Phase::Done);
        if mine {
            s.joined = true;
        }
        mine
    });
    if ok == Some(true) && still_may_go(frames) {
        let (app, profile) = (app.clone(), profile.to_owned());
        tauri::async_runtime::spawn(async move {
            let until = tokio::time::Instant::now() + OLD_WINDOW_GONE;
            while tokio::time::Instant::now() < until && swaps(&app).with(&profile, |s| s.phase != Phase::Done).unwrap_or(false) {
                tokio::time::sleep(Duration::from_millis(50)).await;
            }
            crate::swapstill::close_soon(&app);
        });
    } else if ok == Some(true) {
        eprintln!("[flint] restart: the new game reported {frames} frames on screen; the still stays up");
    }
    json!({ "joined": ok == Some(true) })
}

/// The new game waits (at most `wait`) for the handover: the handover, or none yet.
pub async fn wait(app: &AppHandle, profile: &str, secret: &str, wait: Duration) -> Value {
    let all = swaps(app);
    let deadline = tokio::time::Instant::now() + wait;
    loop {
        let notified = all.changed.notified();
        let now = all.with(profile, |s| (s.secret.as_deref() == Some(secret), s.handover.clone()));
        match now {
            Some((true, Some(handover))) => return json!({ "go": handover }),
            Some((true, None)) => {}
            // Not this profile's new game any more: it quits.
            _ => return json!({ "go": null, "quit": true }),
        }
        if tokio::time::timeout_at(deadline, notified).await.is_err() {
            return json!({ "go": null });
        }
    }
}

/// The old game left its world or server and hands over (`handover`: where it was and its window). It quits next; once it
/// has ended, the profile starts again.
pub async fn go(app: &AppHandle, profile: &str, handover: Value) -> CmdResult<Value> {
    let all = swaps(app);
    let generation = all
        .with(profile, |s| match s.phase {
            Phase::Restart => {
                s.phase = Phase::Go;
                s.handover = Some(handover);
                Ok(s.generation)
            }
            _ => Err("not ready".to_owned()),
        })
        .ok_or("not ready")??;
    all.changed.notify_waiters();
    // The old game's last frame ("Restarting Minecraft…") stays on screen, where its window was, until the new game is in
    // front. The old game is about to end, so it waits for the still to be up.
    if let Some(window) = all.with(profile, |s| s.handover.as_ref().map(|h| h["window"].clone())).flatten().filter(|w| w["frame"] == true) {
        let shown = crate::swapstill::show(app, &app.state::<AppState>().paths.profile_dir(profile), &window);
        let _ = tokio::time::timeout(Duration::from_millis(1500), shown).await;
    }
    let (app, profile) = (app.clone(), profile.to_owned());
    tauri::async_runtime::spawn(async move {
        // The old game quits now; once it has ended its locked jars can go and the profile starts again.
        let state = app.state::<AppState>();
        let until = tokio::time::Instant::now() + OLD_GAME_ENDS;
        while state.running.lock().unwrap().contains_key(&profile) && tokio::time::Instant::now() < until {
            tokio::time::sleep(Duration::from_millis(100)).await;
        }
        crate::content::ingame::settle_pending(&state, &profile).await;
        if swaps(&app).with(&profile, |s| s.generation == generation && s.phase == Phase::Go) != Some(true) {
            return;
        }
        if let Err(reason) = crate::game::launch_standby(&app, &state, &profile, generation).await {
            eprintln!("[flint] restart: the new game couldn't start after the old one ended: {reason}");
            swaps(&app).drop_swap(&profile, generation);
            crate::swapstill::close(&app);
            crate::game::emit_ready(&app, &state, &profile);
            return;
        }
        crate::game::took_over(&app, &state, &profile, generation);
    });
    Ok(json!({ "sequential": true }))
}

/// The process creation flags of the restarted game: no console, normal priority (the player is waiting for it).
#[cfg_attr(not(windows), allow(dead_code))]
pub const URGENT_FLAGS: u32 = 0x0800_0000;

/// A copy of the mods folder without the mods waiting to be removed (hard links where the disk allows, else copies), for the
/// new game when one of them couldn't be deleted yet (the old game still had it locked). None when nothing waits.
pub fn mods_without_pending(game_dir: &std::path::Path, pending: &std::collections::HashSet<String>) -> CmdResult<Option<std::path::PathBuf>> {
    if pending.is_empty() {
        return Ok(None);
    }
    let mods = game_dir.join("mods");
    let target = game_dir.join(".flint-swap-mods");
    let _ = std::fs::remove_dir_all(&target);
    std::fs::create_dir_all(&target).map_err(err("Could not prepare the new game's mods"))?;
    for entry in std::fs::read_dir(&mods).map_err(err("Could not read the mods folder"))?.flatten() {
        let name = entry.file_name().to_string_lossy().into_owned();
        let path = entry.path();
        if !path.is_file() || !name.to_ascii_lowercase().ends_with(".jar") || name.starts_with('.') || pending.contains(&name) {
            continue;
        }
        let to = target.join(&name);
        if std::fs::hard_link(&path, &to).is_err() {
            std::fs::copy(&path, &to).map_err(err("Could not prepare the new game's mods"))?;
        }
    }
    // Fabric reads mod configs from `config`, not the mods folder, so nothing else is needed.
    Ok(Some(target))
}

/// Whether the new game's report proves it is on screen with pictures (else the still stays: never a white window).
pub fn still_may_go(frames: u32) -> bool {
    frames >= FRAMES_FOR_STILL
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_still_goes_only_on_proof_of_frames() {
        assert!(!still_may_go(0), "an older or silent game: the still stays");
        assert!(!still_may_go(2));
        assert!(still_may_go(3));
    }

    #[test]
    fn the_new_games_copy_leaves_out_the_mods_taken_out() {
        let dir = std::env::temp_dir().join(format!("flint-swap-{}", random_hex(4)));
        std::fs::create_dir_all(dir.join("mods")).unwrap();
        for name in ["appleskin.jar", "sodium.jar", "notes.txt", ".hidden.jar"] {
            std::fs::write(dir.join("mods").join(name), name).unwrap();
        }
        assert_eq!(mods_without_pending(&dir, &Default::default()).unwrap(), None, "nothing to leave out: the mods folder itself");
        let pending = std::collections::HashSet::from(["appleskin.jar".to_owned()]);
        let copy = mods_without_pending(&dir, &pending).unwrap().unwrap();
        let mut names: Vec<String> = std::fs::read_dir(&copy).unwrap().flatten().map(|e| e.file_name().to_string_lossy().into_owned()).collect();
        names.sort();
        assert_eq!(names, ["sodium.jar"]);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn a_restart_is_asked_once_and_never_over_a_handover() {
        let all = Swaps::default();
        assert_eq!(all.ask("p"), Some(1));
        assert_eq!(all.with("p", |s| s.phase.clone()), Some(Phase::Restart));
        assert_eq!(all.ask("p"), Some(2), "asked again before the game handed over: the same restart, a newer generation");
        all.with("p", |s| s.phase = Phase::Go);
        assert!(all.handing_over("p"));
        assert_eq!(all.ask("p"), None, "already handing over: nothing changes");
        assert!(all.finish("p", 2).is_some());
        assert_eq!(all.ask("p"), Some(3), "the restarted game can restart again");
    }

    #[test]
    fn the_restarted_game_starts_at_normal_priority_without_a_console() {
        assert_eq!(URGENT_FLAGS & 0x0800_0000, 0x0800_0000, "CREATE_NO_WINDOW");
        assert_eq!(URGENT_FLAGS & 0x4000, 0, "never BELOW_NORMAL: the player is waiting");
        assert_eq!(URGENT_FLAGS & 0x40, 0, "never IDLE");
    }
}
