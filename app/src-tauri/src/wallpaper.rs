//! The in-game menu's old wallpapers, removed in 1.0.9. Flint used to bundle 70 pictures and copy a different one into the
//! game folder for every launch; Flint Live is now the only menu background, so nothing is bundled, picked or copied. What
//! earlier versions left behind is removed on launch, so no stale picture stays in a profile or the data folder.

use std::path::Path;

/// Files earlier versions put in a profile's game folder: the picture (1.0.5's first builds used a JPEG) and an animated
/// one's frames.
const OLD_GAME_FILES: [&str; 3] = ["config/flint/menu-wallpaper.png", "config/flint/menu-wallpaper-frames.png", "config/flint/menu-wallpaper.jpg"];
/// The shuffle order earlier versions kept in Flint's data folder.
const OLD_STATE_FILE: &str = "menu-wallpapers.json";

/// Removes what earlier versions left for the menu wallpaper in `game_dir` and `data_root`. Missing files are fine; nothing
/// here ever stops a launch.
pub fn remove_old(data_root: &Path, game_dir: &Path) {
    for file in OLD_GAME_FILES {
        let _ = std::fs::remove_file(game_dir.join(file));
    }
    let _ = std::fs::remove_file(data_root.join(OLD_STATE_FILE));
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_old_wallpapers_are_removed_and_none_is_bundled() {
        let dir = std::env::temp_dir().join(format!("flint-old-wallpaper-test-{}", std::process::id()));
        let game = dir.join("game");
        std::fs::create_dir_all(game.join("config/flint")).unwrap();
        for file in OLD_GAME_FILES {
            std::fs::write(game.join(file), b"old").unwrap();
        }
        std::fs::write(dir.join(OLD_STATE_FILE), b"{}").unwrap();
        std::fs::write(game.join("config/flint/keep.json"), b"{}").unwrap();
        remove_old(&dir, &game);
        for file in OLD_GAME_FILES {
            assert!(!game.join(file).exists(), "{file} removed");
        }
        assert!(!dir.join(OLD_STATE_FILE).exists(), "the shuffle order removed");
        assert!(game.join("config/flint/keep.json").exists(), "nothing else touched");
        // A second launch (nothing left) is fine.
        remove_old(&dir, &game);
        let _ = std::fs::remove_dir_all(&dir);

        // The pictures are no longer in the repository or the bundle.
        let manifest = Path::new(env!("CARGO_MANIFEST_DIR"));
        assert!(!manifest.join("resources").join("wallpapers").exists(), "no bundled wallpapers");
        let conf = std::fs::read_to_string(manifest.join("tauri.conf.json")).unwrap();
        assert!(!conf.contains("wallpapers"), "tauri.conf.json bundles no wallpapers");
    }
}
