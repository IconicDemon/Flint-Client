//! Graphics API before a launch (Minecraft 26.2 and newer, which have `preferredGraphicsBackend`).
//!
//! Flint starts these versions on Vulkan, which draws the same frames faster and steadier than OpenGL, and switches by
//! itself: a profile with a shader mod (Iris, Oculus) runs on OpenGL, because shader packs don't apply on Vulkan, and
//! goes back to Vulkan once the shader mod is gone. A choice the player makes stays theirs: "Prefer OpenGL" (set in
//! Flint's game settings or in the game) is never changed, and when Minecraft itself switches Vulkan back to Default
//! after a start that didn't finish (a driver without Vulkan), Flint leaves it there instead of trying again.
//!
//! What Flint last chose is kept beside options.txt in `.flint-graphics` ("vulkan" or "opengl-shaders"), so its own
//! choices can be told apart from the player's.

use super::options_txt::OptionsDoc;
use crate::core::AppState;
use std::path::Path;

const KEY: &str = "preferredGraphicsBackend";
const MARKER: &str = ".flint-graphics";
const FIRST_VERSION: &str = "26.2";

/// What Flint writes now, if anything: `current` is options.txt's value without quotes (None when absent),
/// `last` what Flint itself chose before.
pub(crate) fn decide(current: Option<&str>, shaders: bool, last: Option<&str>) -> Option<&'static str> {
    match (current, shaders) {
        // Shaders need OpenGL; a Default with shaders already is OpenGL, so nothing to write.
        (Some("vulkan"), true) => Some("opengl"),
        (Some("opengl"), false) if last == Some("opengl-shaders") => Some("vulkan"),
        (Some("opengl"), _) | (Some("vulkan"), false) => None,
        (_, true) => None,
        // Default after Flint chose Vulkan: Minecraft fell back (or the player picked Default). Leave it.
        (Some("default"), false) if last == Some("vulkan") => None,
        (_, false) => Some("vulkan"),
    }
}

fn has_shader_mod(mods: &Path, game_version: &str) -> bool {
    let ids = crate::perfcore::mod_ids_for(&crate::perfcore::scan_mods(mods), game_version);
    ids.contains("iris") || ids.contains("oculus")
}

/// macOS has no native Vulkan driver, so Flint never picks Vulkan on a Mac (Minecraft's Default there is OpenGL) and takes
/// back a Vulkan it chose itself earlier. The player's own Vulkan choice is left alone.
pub(crate) fn decide_for_mac(current: Option<&str>, last: Option<&str>) -> Option<&'static str> {
    (current == Some("vulkan") && last == Some("vulkan")).then_some("opengl")
}

/// Call before the game starts, after the profile's mods are in place.
pub fn before_launch(state: &AppState, game_dir: &Path, game_version: &str) {
    if crate::fabricver::compare(game_version, FIRST_VERSION) == std::cmp::Ordering::Less {
        return;
    }
    let path = game_dir.join("options.txt");
    let marker = game_dir.join(MARKER);
    let mut doc = match std::fs::read(&path) {
        Ok(bytes) => match OptionsDoc::parse(&bytes) {
            Ok(doc) => doc,
            Err(_) => return, // a file Flint can't read safely is left as it is
        },
        Err(_) => match super::versions::resolve(&state.paths.game(), game_version).data_version {
            Some(data_version) => OptionsDoc::new_file(data_version),
            None => return,
        },
    };
    let current = doc.get(KEY).map(|v| v.trim().trim_matches('"').to_owned());
    let last = std::fs::read_to_string(&marker).ok().map(|s| s.trim().to_owned());
    let shaders = has_shader_mod(&game_dir.join("mods"), game_version);
    let mac = cfg!(target_os = "macos");
    let choice = if mac { decide_for_mac(current.as_deref(), last.as_deref()) } else { decide(current.as_deref(), shaders, last.as_deref()) };
    let Some(value) = choice else { return };
    doc.set(KEY, &format!("\"{value}\""));
    if crate::core::write_atomic(&path, doc.to_string().as_bytes()).is_ok() {
        let note = match value {
            "vulkan" => "vulkan",
            _ if mac => "opengl-mac",
            _ => "opengl-shaders",
        };
        let _ = std::fs::write(&marker, note);
    }
}

#[cfg(test)]
mod tests {
    use super::{decide, decide_for_mac};

    #[test]
    fn a_mac_never_gets_vulkan_from_flint() {
        assert_eq!(decide_for_mac(None, None), None, "no options.txt: Minecraft's Default (OpenGL)");
        assert_eq!(decide_for_mac(Some("default"), None), None);
        assert_eq!(decide_for_mac(Some("vulkan"), Some("vulkan")), Some("opengl"), "Flint's own Vulkan is taken back");
        assert_eq!(decide_for_mac(Some("vulkan"), None), None, "the player's own Vulkan stays");
    }

    #[test]
    fn a_profile_without_shaders_starts_on_vulkan() {
        assert_eq!(decide(None, false, None), Some("vulkan"));
        assert_eq!(decide(Some("default"), false, None), Some("vulkan"));
    }

    #[test]
    fn shaders_get_opengl_and_vulkan_comes_back_without_them() {
        assert_eq!(decide(Some("vulkan"), true, Some("vulkan")), Some("opengl"));
        assert_eq!(decide(Some("default"), true, None), None, "Default is OpenGL already");
        assert_eq!(decide(Some("opengl"), false, Some("opengl-shaders")), Some("vulkan"));
    }

    #[test]
    fn the_players_choice_and_minecrafts_fallback_are_kept() {
        assert_eq!(decide(Some("opengl"), false, None), None, "the player's OpenGL");
        assert_eq!(decide(Some("opengl"), false, Some("vulkan")), None, "OpenGL picked after Flint chose Vulkan");
        assert_eq!(decide(Some("default"), false, Some("vulkan")), None, "Minecraft fell back after a failed start");
        assert_eq!(decide(Some("vulkan"), false, Some("vulkan")), None);
    }
}
