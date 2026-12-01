//! The in-game menu's wallpaper: one of the pictures bundled with Flint (`resources/wallpapers/*.png`, installed beside the
//! app, never inside the exe), a different one for every game Flint starts. They are pixel art at their own grid (640 × 360
//! blocks, lossless), which the game enlarges by a whole factor, nearest-neighbour, so every block edge stays sharp.
//!
//! Each launch draws the next picture from a shuffle bag kept in the data folder (`menu-wallpapers.json`): a random order of
//! all of them, none shown twice until every one has been, and a new round never starts with the one just shown. Two games
//! running at once each draw their own, so they differ. The picture is copied into the profile's game folder
//! (`config/flint/menu-wallpaper.png`) during the launch's preparation, and its name goes in the runtime's config
//! (`ui.wallpaper`), which tells the game this launch has one. The game decodes it while Minecraft loads, so its first menu
//! frame already shows it. Nothing here ever stops a launch.

use rand::seq::SliceRandom;
use rand::Rng;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};

/// The bag's file in Flint's data folder.
const STATE_FILE: &str = "menu-wallpapers.json";
/// Where the picture goes in a profile's game folder (the game reads it from there).
pub const GAME_FILE: &str = "config/flint/menu-wallpaper.png";
/// Where Flint 1.0.5's first builds put it (a 2560 × 1440 JPEG): removed, so no stale picture stays in the folder.
const OLD_GAME_FILE: &str = "config/flint/menu-wallpaper.jpg";
/// The bundled pictures' extension.
const EXT: &str = ".png";

static RESOURCE_DIR: OnceLock<PathBuf> = OnceLock::new();
/// One draw at a time (two launches at once read and write the same bag).
static DRAW: Mutex<()> = Mutex::new(());

/// Tells this module where the app's resources are installed (Tauri's resource folder), at start-up.
pub fn set_resource_dir(dir: PathBuf) {
    let _ = RESOURCE_DIR.set(dir);
}

/// The folder holding the bundled pictures: the installed resources, or (a development build run from the repository, a
/// test) the repository's own copy.
fn wallpaper_dir() -> Option<PathBuf> {
    let installed = RESOURCE_DIR.get().map(|dir| dir.join("wallpapers"));
    let repo = cfg!(debug_assertions).then(|| Path::new(env!("CARGO_MANIFEST_DIR")).join("resources").join("wallpapers"));
    [installed, repo].into_iter().flatten().find(|dir| dir.is_dir())
}

/// The pictures' names (file names without `.png`), sorted.
fn list(dir: &Path) -> Vec<String> {
    let mut names: Vec<String> = std::fs::read_dir(dir)
        .map(|entries| {
            entries
                .flatten()
                .filter_map(|entry| {
                    let name = entry.file_name().into_string().ok()?;
                    let stem = name.strip_suffix(EXT)?;
                    (!stem.is_empty() && !stem.starts_with('.')).then(|| stem.to_owned())
                })
                .collect()
        })
        .unwrap_or_default();
    names.sort();
    names
}

/// The shuffle bag as saved: the pictures still to come this round, in order, and the last one shown.
#[derive(Debug, Default, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Bag {
    #[serde(default)]
    pub next: Vec<String>,
    #[serde(default)]
    pub last: Option<String>,
}

impl Bag {
    /// Takes the next picture of `names` (the pictures there are now): the bag's next one that still exists, or, when the
    /// round is over, the first of a new random order of all of them that isn't the one just shown. None when there are none.
    pub fn draw(&mut self, names: &[String], rng: &mut impl Rng) -> Option<String> {
        if names.is_empty() {
            return None;
        }
        // Pictures no longer bundled are dropped from the round (and any repeat, from a file edited by hand).
        let mut seen = std::collections::HashSet::new();
        self.next.retain(|name| names.contains(name) && seen.insert(name.clone()));
        if self.next.is_empty() {
            let mut order = names.to_vec();
            order.shuffle(rng);
            if order.len() > 1 && self.last.as_ref() == order.first() {
                let swap = rng.gen_range(1..order.len());
                order.swap(0, swap);
            }
            self.next = order;
        }
        let name = self.next.remove(0);
        self.last = Some(name.clone());
        Some(name)
    }
}

/// Picks this launch's picture and copies it into `game_dir`; its name, or None (no pictures bundled, or the copy failed: the
/// game then shows its own background). Logged, never an error.
pub fn prepare(data_root: &Path, game_dir: &Path) -> Option<String> {
    let dir = wallpaper_dir()?;
    let names = list(&dir);
    let name = {
        let _one_at_a_time = DRAW.lock().unwrap_or_else(|e| e.into_inner());
        let path = data_root.join(STATE_FILE);
        // A missing or unreadable bag starts a new round.
        let mut bag: Bag = crate::core::read_json_opt(&path).unwrap_or_default();
        let name = bag.draw(&names, &mut rand::thread_rng())?;
        if let Err(e) = crate::core::write_json(&path, &bag) {
            eprintln!("[flint] couldn't save the menu wallpaper order: {e}");
        }
        name
    };
    let _ = std::fs::remove_file(game_dir.join(OLD_GAME_FILE));
    let copied = std::fs::read(dir.join(format!("{name}{EXT}"))).map_err(|e| e.to_string()).and_then(|bytes| {
        let target = game_dir.join(GAME_FILE);
        if let Some(parent) = target.parent() {
            std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        }
        crate::core::write_atomic(&target, &bytes)
    });
    match copied {
        Ok(()) => Some(name),
        Err(e) => {
            eprintln!("[flint] couldn't give the game its menu wallpaper: {e}");
            None
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use rand::rngs::StdRng;
    use rand::SeedableRng;

    fn names(n: usize) -> Vec<String> {
        (0..n).map(|i| format!("{i:02}_picture")).collect()
    }

    #[test]
    fn a_round_shows_every_picture_once() {
        let all = names(70);
        let mut bag = Bag::default();
        let mut rng = StdRng::seed_from_u64(7);
        for _ in 0..5 {
            let mut round: Vec<String> = (0..70).map(|_| bag.draw(&all, &mut rng).unwrap()).collect();
            round.sort();
            assert_eq!(round, all, "each round is all 70, none twice");
        }
    }

    #[test]
    fn a_new_round_never_repeats_the_last_picture() {
        for seed in 0..300 {
            let all = names(3);
            let mut bag = Bag::default();
            let mut rng = StdRng::seed_from_u64(seed);
            let mut previous = None;
            for _ in 0..30 {
                let name = bag.draw(&all, &mut rng).unwrap();
                assert_ne!(Some(&name), previous.as_ref(), "seed {seed}: same picture twice in a row");
                previous = Some(name);
            }
        }
        // Two pictures alternate.
        let two = names(2);
        let mut bag = Bag::default();
        let mut rng = StdRng::seed_from_u64(1);
        let drawn: Vec<String> = (0..10).map(|_| bag.draw(&two, &mut rng).unwrap()).collect();
        assert!(drawn.windows(2).all(|w| w[0] != w[1]));
    }

    #[test]
    fn the_order_is_shuffled() {
        let all = names(70);
        let mut bag = Bag::default();
        let round: Vec<String> = (0..70).map(|_| bag.draw(&all, &mut StdRng::seed_from_u64(3)).unwrap()).collect();
        assert_ne!(round, all, "not in file order");
    }

    #[test]
    fn a_changed_list_is_followed() {
        let mut bag = Bag { next: vec!["gone".into(), "02_picture".into(), "02_picture".into(), "05_picture".into()], last: Some("gone".into()) };
        let all = names(4);
        let mut rng = StdRng::seed_from_u64(9);
        // The removed picture and the repeat are dropped; the rest of the round is kept.
        assert_eq!(bag.draw(&all, &mut rng).as_deref(), Some("02_picture"));
        assert_eq!(bag.next, Vec::<String>::new(), "05 is no longer bundled either");
        let next = bag.draw(&all, &mut rng).unwrap();
        assert!(all.contains(&next) && next != "02_picture");
        assert_eq!(Bag::default().draw(&[], &mut rng), None);
    }

    #[test]
    fn a_missing_or_broken_bag_starts_a_round() {
        let dir = std::env::temp_dir().join(format!("flint-wallpaper-test-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let game = dir.join("game");
        // A stale picture from an earlier build is removed.
        std::fs::create_dir_all(game.join("config/flint")).unwrap();
        std::fs::write(game.join(OLD_GAME_FILE), b"old").unwrap();
        // Missing.
        let first = prepare(&dir, &game).expect("the repository's pictures");
        assert!(game.join(GAME_FILE).is_file());
        assert!(!game.join(OLD_GAME_FILE).exists(), "the old JPEG is gone");
        // Broken.
        std::fs::write(dir.join(STATE_FILE), b"{ not json").unwrap();
        let second = prepare(&dir, &game).expect("a broken bag is replaced");
        let saved: Bag = crate::core::read_json_opt(&dir.join(STATE_FILE)).expect("saved again");
        assert_eq!(saved.last.as_deref(), Some(second.as_str()));
        // Two launches in a row differ.
        let third = prepare(&dir, &game).unwrap();
        assert_ne!(second, third);
        assert!(!first.is_empty());
        assert_eq!(std::fs::read(game.join(GAME_FILE)).unwrap(), std::fs::read(wallpaper_dir().unwrap().join(format!("{third}{EXT}"))).unwrap());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn every_bundled_picture_is_a_pixel_art_png() {
        let dir = wallpaper_dir().expect("the repository's pictures");
        let all = list(&dir);
        assert_eq!(all.len(), 70, "all 70 pictures");
        for name in &all {
            let bytes = std::fs::read(dir.join(format!("{name}{EXT}"))).unwrap();
            assert_eq!(&bytes[..8], b"\x89PNG\r\n\x1a\n", "{name} is a PNG");
            // IHDR: width and height, big-endian, at bytes 16..24: the 640 x 360 grid the game enlarges by whole factors.
            let w = u32::from_be_bytes(bytes[16..20].try_into().unwrap());
            let h = u32::from_be_bytes(bytes[20..24].try_into().unwrap());
            assert_eq!((w, h), (640, 360), "{name}");
        }
    }
}
