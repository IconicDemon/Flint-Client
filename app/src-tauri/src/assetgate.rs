//! A first Play starts the game while Minecraft's assets (sounds, textures, languages: most of a first download) are still
//! downloading. The libraries, the client jar, the natives and Java come first, as before; once they are in place Java
//! starts, and the asset objects still missing download beside the game's own start-up (the JVM, Fabric, the mixins and
//! Minecraft's bootstrap, which read no assets). Flint's runtime in the game waits at its entry point, in Minecraft's
//! constructor before the window and before anything reads an asset (game-runtime AssetGate.java), until this launch's
//! gate file says the assets are all in place.
//!
//! The gate file is this launch's own: its name and its first word are a token made for the launch, so a file left by an
//! earlier launch never opens the gate. The launcher rewrites it every couple of seconds while it downloads (`wait`); a game
//! that sees it go quiet for a minute (Flint was closed or crashed) closes before its window opens, and the next Play
//! downloads what is missing. A failed download writes `fail`, the game closes, and the player sees the download's error
//! with Retry, as before. Launches whose assets are complete (every launch after the first) have no gate at all.

use serde_json::Value;
use std::path::{Path, PathBuf};
use std::time::Duration;

/// Settings → "assetsBesideStart" (no switch in the app; settings.json false turns it off): on by default. Shipping it off
/// again is this one line.
pub const DEFAULT_ON: bool = true;

/// How often the gate file is rewritten while the assets download; the game gives up after a minute without one.
pub const HEARTBEAT: Duration = Duration::from_secs(2);

const PREFIX: &str = ".flint-assets-";
const SUFFIX: &str = ".gate";

/// Whether this launch may start the game beside its asset download: the setting, and Flint's runtime in the game (the
/// only code that waits at the gate).
pub fn wanted(settings: &Value, profile: &crate::data::Profile, runtime_enabled: bool) -> bool {
    setting_on(settings) && runtime_enabled && crate::runtime::supports(profile)
}

pub fn setting_on(settings: &Value) -> bool {
    settings["assetsBesideStart"].as_bool().unwrap_or(DEFAULT_ON)
}

/// Indexes from before 1.7 ("virtual", "map_to_resources") have the game read copies laid out by name, made after the
/// download: those launches stay one after the other.
pub fn legacy_index(index: &Value) -> bool {
    index["virtual"].as_bool() == Some(true) || index["map_to_resources"].as_bool() == Some(true)
}

/// This launch's gate (see the module notes).
#[derive(Clone)]
pub struct Gate {
    path: PathBuf,
    token: String,
}

impl Gate {
    /// Makes this launch's gate file in the profile's folder (`wait`), first removing any an earlier launch left there:
    /// only one game runs in a profile's folder at a time.
    pub fn open(game_dir: &Path) -> std::io::Result<Gate> {
        for entry in std::fs::read_dir(game_dir)?.flatten() {
            let name = entry.file_name().to_string_lossy().into_owned();
            if name.starts_with(PREFIX) && name.ends_with(SUFFIX) {
                let _ = std::fs::remove_file(entry.path());
            }
        }
        let token = crate::core::random_hex(16);
        let gate = Gate { path: game_dir.join(format!("{PREFIX}{token}{SUFFIX}")), token };
        gate.write("wait")?;
        Ok(gate)
    }

    /// The Java options that name the gate to the game.
    pub fn jvm_args(&self) -> [String; 2] {
        [format!("-Dflint.assetGate={}", self.path.display()), format!("-Dflint.assetGateToken={}", self.token)]
    }

    /// Still downloading: the game keeps waiting while this comes at least once a minute.
    pub fn heartbeat(&self) {
        let _ = self.write("wait");
    }

    /// Every asset is in place: the game goes on.
    pub fn done(&self) {
        self.write_hard("done");
    }

    /// The download failed: the game closes before its window opens.
    pub fn fail(&self, reason: &str) {
        let reason: String = reason.chars().map(|c| if c.is_control() { ' ' } else { c }).take(300).collect();
        self.write_hard(&format!("fail {reason}"));
    }

    /// Once the game has gone past the gate (or ended), the file has done its work.
    pub fn remove(&self) {
        let _ = std::fs::remove_file(&self.path);
    }

    /// Written whole each time; a game that reads it mid-write sees no token of its own and simply reads again.
    fn write(&self, state: &str) -> std::io::Result<()> {
        std::fs::write(&self.path, format!("{} {state}\n", self.token))
    }

    /// A final answer is retried for a few seconds (a scanner holding the file a moment), then left to the heartbeat's end.
    fn write_hard(&self, state: &str) {
        for _ in 0..50 {
            if self.write(state).is_ok() {
                return;
            }
            std::thread::sleep(Duration::from_millis(100));
        }
        eprintln!("[flint] couldn't write the asset gate ({state}); the game closes on its own within a minute");
    }

    #[cfg(test)]
    fn path(&self) -> &Path {
        &self.path
    }
}

/// Measurement builds only: the gate kept closed this much longer after the assets are in place (FLINT_BENCH_GATE_HOLD_MS),
/// also when nothing is left to download, so a test can see that nothing in the game reads an asset before the gate opens.
pub fn bench_hold() -> Option<Duration> {
    bench_ms("FLINT_BENCH_GATE_HOLD_MS")
}

/// Measurement builds only: the asset download starts this much later (FLINT_BENCH_GATE_DELAY_MS), as on a slow link.
pub fn bench_delay() -> Option<Duration> {
    bench_ms("FLINT_BENCH_GATE_DELAY_MS")
}

/// Measurement builds only: the asset download fails halfway (FLINT_BENCH_GATE_FAIL=1), as when the network drops.
pub fn bench_fail() -> bool {
    cfg!(feature = "perf") && std::env::var("FLINT_BENCH_GATE_FAIL").is_ok_and(|v| v == "1")
}

fn bench_ms(name: &str) -> Option<Duration> {
    if !cfg!(feature = "perf") {
        return None;
    }
    std::env::var(name).ok()?.parse::<u64>().ok().filter(|ms| *ms > 0).map(Duration::from_millis)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn the_setting_decides_and_starts_as_this_build_ships_it() {
        assert_eq!(setting_on(&json!({})), DEFAULT_ON);
        assert!(setting_on(&json!({ "assetsBesideStart": true })));
        assert!(!setting_on(&json!({ "assetsBesideStart": false })));
    }

    #[test]
    fn indexes_from_before_1_7_stay_one_after_the_other() {
        assert!(legacy_index(&json!({ "virtual": true, "objects": {} })));
        assert!(legacy_index(&json!({ "map_to_resources": true, "objects": {} })));
        assert!(!legacy_index(&json!({ "objects": {} })));
    }

    #[test]
    fn each_launch_has_its_own_gate_and_an_old_one_is_gone() {
        let dir = std::env::temp_dir().join(format!("flint-gate-test-{}", crate::core::random_hex(6)));
        std::fs::create_dir_all(&dir).unwrap();
        let stale = dir.join(".flint-assets-0123.gate");
        std::fs::write(&stale, "0123 done\n").unwrap();
        std::fs::write(dir.join("options.txt"), "x").unwrap();
        let gate = Gate::open(&dir).unwrap();
        assert!(!stale.exists(), "an earlier launch's gate never opens this one");
        assert!(dir.join("options.txt").exists(), "nothing else in the folder is touched");
        let text = std::fs::read_to_string(gate.path()).unwrap();
        let (token, state) = text.trim().split_once(' ').unwrap();
        assert_eq!(state, "wait");
        assert_eq!(token.len(), 32);
        let [path_arg, token_arg] = gate.jvm_args();
        assert_eq!(path_arg, format!("-Dflint.assetGate={}", gate.path().display()));
        assert_eq!(token_arg, format!("-Dflint.assetGateToken={token}"));
        let other = Gate::open(&dir).unwrap();
        assert!(!gate.path().exists(), "a new launch removes the last one's file");
        assert_ne!(other.token, gate.token);
        other.fail("Could not reach Mojang\nline two");
        assert_eq!(std::fs::read_to_string(other.path()).unwrap(), format!("{} fail Could not reach Mojang line two\n", other.token));
        other.done();
        assert_eq!(std::fs::read_to_string(other.path()).unwrap(), format!("{} done\n", other.token));
        other.remove();
        assert!(!other.path().exists());
        let _ = std::fs::remove_dir_all(&dir);
    }
}
