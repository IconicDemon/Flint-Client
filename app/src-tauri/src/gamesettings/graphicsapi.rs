//! Graphics API before a launch (Minecraft 26.2 and newer, which have `preferredGraphicsBackend`).
//!
//! Flint starts these versions on Vulkan, which draws the same frames faster and steadier than OpenGL, and switches by
//! itself: a profile with a shader mod (Iris, Oculus) runs on OpenGL, because shader packs don't apply on Vulkan, and
//! goes back to Vulkan once the shader mod is gone. A choice the player makes stays theirs: "Prefer OpenGL" (set in
//! Flint's game settings or in the game) is never changed, and when Minecraft itself switches Vulkan back to Default
//! after a start that didn't finish (a driver without Vulkan), Flint leaves it there instead of trying again.
//!
//! From 26.4, Minecraft's own Default tries Vulkan first (`PreferredGraphicsApi.getBackendsToTry`; 26.2 and 26.3 try OpenGL
//! first), so Flint leaves Default alone there and writes only "opengl" for a shader mod. 26.4 also resets the graphics API to
//! Default as it loads a file an older Minecraft saved (its options fix 5117, `OptionsForceDefaultGraphicsApiFix`), which
//! would undo a shader profile's OpenGL at its first 26.4 start: that start gets `--graphicsBackend opengl` instead.
//!
//! Linux is the exception, like a Mac: a computer without a working Vulkan driver gets Mesa's lavapipe there, which draws
//! every frame on the CPU without failing, so Minecraft never falls back to OpenGL by itself. Flint never picks Vulkan on
//! Linux (26.2, 26.3), takes back a Vulkan it chose itself earlier, and on 26.4 (whose Default tries Vulkan first) writes
//! "opengl". The player's own Vulkan, picked in the game after Flint's choice, stays.
//!
//! What Flint last chose is kept beside options.txt in `.flint-graphics` ("vulkan", "opengl-shaders", "opengl-mac" or
//! "opengl-linux"), so its own choices can be told apart from the player's.

use super::options_txt::OptionsDoc;
use crate::core::AppState;
use std::path::Path;

const KEY: &str = "preferredGraphicsBackend";
const MARKER: &str = ".flint-graphics";
const FIRST_VERSION: &str = "26.2";
/// The first version whose Default tries Vulkan before OpenGL.
const DEFAULT_IS_VULKAN: &str = "26.4";
/// 26.4's options fix that sets the graphics API back to Default in a file saved before this data version.
const FORCE_DEFAULT_FIX: i64 = 5117;

/// What Flint writes now, if anything: `current` is options.txt's value without quotes (None when absent),
/// `last` what Flint itself chose before, `default_vulkan` whether this version's Default tries Vulkan first (26.4+).
pub(crate) fn decide(current: Option<&str>, shaders: bool, last: Option<&str>, default_vulkan: bool) -> Option<&'static str> {
    if default_vulkan {
        return match (current, shaders) {
            // Back from the shader mod's OpenGL; the player's own OpenGL stays.
            (Some("opengl"), false) if last == Some("opengl-shaders") => Some("vulkan"),
            (Some("opengl"), _) => None,
            // Default and Vulkan both start on Vulkan here, where shader packs don't apply.
            (_, true) => Some("opengl"),
            // Default already is Vulkan first.
            (_, false) => None,
        };
    }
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

/// Linux: never Vulkan from Flint (see the module notes). A shader mod still gets OpenGL as everywhere; otherwise 26.2 and 26.3
/// decide as a Mac does (their Default is OpenGL first), and 26.4+ (Default tries Vulkan first) gets "opengl" unless the
/// options already say OpenGL or hold the player's own Vulkan (one Flint didn't write).
pub(crate) fn decide_for_linux(current: Option<&str>, shaders: bool, last: Option<&str>, default_vulkan: bool) -> Option<&'static str> {
    if shaders {
        return decide(current, true, last, default_vulkan);
    }
    if !default_vulkan {
        return decide_for_mac(current, last);
    }
    match current {
        Some("opengl") => None,
        Some("vulkan") if last != Some("vulkan") => None,
        _ => Some("opengl"),
    }
}

/// The system a launch decides for.
#[derive(Clone, Copy, PartialEq, Debug)]
pub(crate) enum Os {
    Mac,
    Linux,
    Other,
}

impl Os {
    fn this() -> Os {
        if cfg!(target_os = "macos") {
            Os::Mac
        } else if cfg!(target_os = "linux") {
            Os::Linux
        } else {
            Os::Other
        }
    }
}

/// What Flint writes on `os` (see `decide`, `decide_for_mac`, `decide_for_linux`).
pub(crate) fn choose(os: Os, current: Option<&str>, shaders: bool, last: Option<&str>, default_vulkan: bool) -> Option<&'static str> {
    match os {
        // A Mac with a shader mod on 26.4+ needs OpenGL like any other computer (its Default tries Vulkan first there too).
        Os::Mac if !(default_vulkan && shaders) => decide_for_mac(current, last),
        Os::Linux => decide_for_linux(current, shaders, last, default_vulkan),
        _ => decide(current, shaders, last, default_vulkan),
    }
}

/// The marker note kept when Flint writes `value` on `os`.
fn note(os: Os, value: &str, shaders: bool) -> &'static str {
    match value {
        "vulkan" => "vulkan",
        _ if os == Os::Mac => "opengl-mac",
        _ if os == Os::Linux && !shaders => "opengl-linux",
        _ => "opengl-shaders",
    }
}

/// Whether a launch must force OpenGL on the command line: a profile that needs OpenGL (`opengl`: a shader mod, or Linux
/// with OpenGL in its options) on 26.4 or newer whose options.txt an older Minecraft saved, where 26.4's options fix would
/// reset the graphics API to Default (Vulkan first) as it loads the file.
pub(crate) fn force_opengl(opengl: bool, default_vulkan: bool, file_data_version: Option<i64>) -> bool {
    // A file without a version line is upgraded from the oldest data version, so the fix runs on it too.
    opengl && default_vulkan && file_data_version.is_none_or(|v| v < FORCE_DEFAULT_FIX)
}

/// Call before the game starts, after the profile's mods are in place. Returns arguments the game must also get
/// (`--graphicsBackend opengl`, see `force_opengl`); usually none.
pub fn before_launch(state: &AppState, game_dir: &Path, game_version: &str) -> Vec<String> {
    if crate::fabricver::compare(game_version, FIRST_VERSION) == std::cmp::Ordering::Less {
        return Vec::new();
    }
    let default_vulkan = crate::fabricver::compare(game_version, DEFAULT_IS_VULKAN) != std::cmp::Ordering::Less;
    let path = game_dir.join("options.txt");
    let marker = game_dir.join(MARKER);
    let mut doc = match std::fs::read(&path) {
        Ok(bytes) => match OptionsDoc::parse(&bytes) {
            Ok(doc) => doc,
            Err(_) => return Vec::new(), // a file Flint can't read safely is left as it is
        },
        Err(_) => match super::versions::resolve(&state.paths.game(), game_version).data_version {
            Some(data_version) => OptionsDoc::new_file(data_version),
            None => return Vec::new(),
        },
    };
    let file_version = doc.data_version();
    let current = doc.get(KEY).map(|v| v.trim().trim_matches('"').to_owned());
    let last = std::fs::read_to_string(&marker).ok().map(|s| s.trim().to_owned());
    let shaders = has_shader_mod(&game_dir.join("mods"), game_version);
    let os = Os::this();
    let choice = choose(os, current.as_deref(), shaders, last.as_deref(), default_vulkan);
    // On Linux, the OpenGL the file will hold (Flint's or the player's) must survive 26.4's reset to Default as a shader
    // profile's does.
    let linux_opengl = os == Os::Linux && choice.or(current.as_deref()) == Some("opengl");
    let extra = if force_opengl(shaders || linux_opengl, default_vulkan, file_version) {
        vec!["--graphicsBackend".to_owned(), "opengl".to_owned()]
    } else {
        Vec::new()
    };
    let Some(value) = choice else { return extra };
    doc.set(KEY, &format!("\"{value}\""));
    if crate::core::write_atomic(&path, doc.to_string().as_bytes()).is_ok() {
        let _ = std::fs::write(&marker, note(os, value, shaders));
    }
    extra
}

#[cfg(test)]
mod tests {
    use super::{choose, decide_for_linux, decide_for_mac, force_opengl, note, Os};

    /// 26.2 and 26.3, whose Default tries OpenGL first.
    fn decide(current: Option<&str>, shaders: bool, last: Option<&str>) -> Option<&'static str> {
        super::decide(current, shaders, last, false)
    }

    #[test]
    fn on_26_4_default_is_vulkan_already_and_shaders_get_opengl() {
        let decide = |current, shaders, last| super::decide(current, shaders, last, true);
        assert_eq!(decide(None, false, None), None, "no file: Minecraft's Default tries Vulkan first");
        assert_eq!(decide(Some("default"), false, None), None);
        assert_eq!(decide(Some("default"), false, Some("vulkan")), None);
        assert_eq!(decide(Some("vulkan"), false, None), None);
        assert_eq!(decide(None, true, None), Some("opengl"), "a shader mod needs OpenGL even on Default");
        assert_eq!(decide(Some("default"), true, Some("vulkan")), Some("opengl"));
        assert_eq!(decide(Some("vulkan"), true, None), Some("opengl"));
        assert_eq!(decide(Some("opengl"), true, None), None);
        assert_eq!(decide(Some("opengl"), false, Some("opengl-shaders")), Some("vulkan"), "back once the shader mod is gone");
        assert_eq!(decide(Some("opengl"), false, None), None, "the player's OpenGL");
    }

    #[test]
    fn a_shader_profile_s_first_26_4_start_from_an_older_file_forces_opengl() {
        // 26.4's options fix 5117 would reset the file's graphics API to Default (Vulkan first) as it loads it.
        assert!(force_opengl(true, true, Some(5023)), "a file 26.3 saved");
        assert!(!force_opengl(true, true, Some(5136)), "a file 26.4 saved keeps Flint's OpenGL");
        assert!(force_opengl(true, true, None), "a file without a version line is upgraded too");
        assert!(!force_opengl(false, true, Some(5023)), "no shader mod: Minecraft's reset to Default is left to it");
        assert!(!force_opengl(true, false, Some(4903)), "26.2 and 26.3 have no such fix");
    }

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

    #[test]
    fn linux_never_gets_vulkan_from_flint_on_26_2_and_26_3() {
        let decide = |current, shaders, last| decide_for_linux(current, shaders, last, false);
        assert_eq!(decide(None, false, None), None, "no options.txt: Minecraft's Default (OpenGL first)");
        assert_eq!(decide(Some("default"), false, None), None);
        assert_eq!(decide(Some("vulkan"), false, Some("vulkan")), Some("opengl"), "Flint's own Vulkan is taken back");
        assert_eq!(decide(Some("vulkan"), false, None), None, "the player's own Vulkan stays");
        assert_eq!(decide(Some("vulkan"), false, Some("opengl-linux")), None, "Vulkan picked after Flint's OpenGL");
        assert_eq!(decide(Some("opengl"), false, Some("opengl-shaders")), None, "no Vulkan back after the shader mod");
        // A shader mod gets OpenGL as on every computer.
        assert_eq!(decide(Some("vulkan"), true, None), Some("opengl"));
        assert_eq!(decide(Some("default"), true, None), None, "Default is OpenGL already");
        assert_eq!(decide(Some("opengl"), true, None), None);
    }

    #[test]
    fn linux_26_4_starts_on_opengl_unless_the_player_chose_vulkan() {
        let decide = |current, shaders, last| decide_for_linux(current, shaders, last, true);
        assert_eq!(decide(None, false, None), Some("opengl"), "Default would try Vulkan first (lavapipe on a CPU)");
        assert_eq!(decide(Some("default"), false, None), Some("opengl"));
        assert_eq!(decide(Some("default"), false, Some("opengl-linux")), Some("opengl"), "26.4's reset to Default is undone");
        assert_eq!(decide(Some("vulkan"), false, Some("vulkan")), Some("opengl"), "Flint's own Vulkan from 26.3 is taken back");
        assert_eq!(decide(Some("vulkan"), false, None), None, "the player's own Vulkan stays");
        assert_eq!(decide(Some("vulkan"), false, Some("opengl-linux")), None, "Vulkan picked after Flint's OpenGL");
        assert_eq!(decide(Some("opengl"), false, None), None);
        assert_eq!(decide(Some("opengl"), false, Some("opengl-shaders")), None, "no Vulkan back after the shader mod");
        assert_eq!(decide(None, true, None), Some("opengl"));
        assert_eq!(decide(Some("vulkan"), true, None), Some("opengl"), "shaders need OpenGL even on the player's Vulkan");
        assert_eq!(decide(Some("opengl"), true, None), None);
    }

    /// Each system × 26.2/26.3 (Default tries OpenGL first) and 26.4 (Vulkan first) × shader mod or not, from a new profile
    /// (no options.txt) and from one where Flint chose Vulkan before.
    #[test]
    fn every_system_and_version_decides_as_designed() {
        use Os::*;
        type Case = (Os, bool, bool, Option<&'static str>, Option<&'static str>, Option<&'static str>);
        let cases: &[Case] = &[
            // system, 26.4, shader mod, options.txt, Flint's last choice → what Flint writes
            (Other, false, false, None, None, Some("vulkan")),
            (Other, false, false, Some("vulkan"), Some("vulkan"), None),
            (Other, false, true, Some("vulkan"), Some("vulkan"), Some("opengl")),
            (Other, false, true, None, None, None),
            (Other, true, false, None, None, None),
            (Other, true, false, Some("vulkan"), Some("vulkan"), None),
            (Other, true, true, None, None, Some("opengl")),
            (Other, true, true, Some("vulkan"), Some("vulkan"), Some("opengl")),
            (Mac, false, false, None, None, None),
            (Mac, false, false, Some("vulkan"), Some("vulkan"), Some("opengl")),
            (Mac, false, true, None, None, None),
            (Mac, false, true, Some("vulkan"), Some("vulkan"), Some("opengl")),
            (Mac, true, false, None, None, None),
            (Mac, true, false, Some("vulkan"), Some("vulkan"), Some("opengl")),
            (Mac, true, true, None, None, Some("opengl")),
            (Mac, true, true, Some("vulkan"), None, Some("opengl")),
            (Linux, false, false, None, None, None),
            (Linux, false, false, Some("vulkan"), Some("vulkan"), Some("opengl")),
            (Linux, false, true, None, None, None),
            (Linux, false, true, Some("vulkan"), Some("vulkan"), Some("opengl")),
            (Linux, true, false, None, None, Some("opengl")),
            (Linux, true, false, Some("vulkan"), Some("vulkan"), Some("opengl")),
            (Linux, true, true, None, None, Some("opengl")),
            (Linux, true, true, Some("vulkan"), None, Some("opengl")),
        ];
        for &(os, v264, shaders, current, last, want) in cases {
            assert_eq!(choose(os, current, shaders, last, v264), want, "{os:?} 26.4={v264} shaders={shaders} {current:?} {last:?}");
        }
        // Linux never gets Vulkan from Flint, whatever the file and the last choice.
        for v264 in [false, true] {
            for shaders in [false, true] {
                for current in [None, Some("default"), Some("vulkan"), Some("opengl")] {
                    for last in [None, Some("vulkan"), Some("opengl-shaders"), Some("opengl-linux")] {
                        assert_ne!(choose(Linux, current, shaders, last, v264), Some("vulkan"), "{v264} {shaders} {current:?} {last:?}");
                    }
                }
            }
        }
    }

    #[test]
    fn linux_opengl_on_26_4_from_an_older_file_is_forced_too() {
        // The caller passes `shaders || Linux with OpenGL in the file`: the same 26.4 reset would undo Linux's OpenGL.
        assert!(force_opengl(true, true, Some(5023)));
        assert!(!force_opengl(true, false, Some(5023)), "26.2 and 26.3 have no such fix");
        assert!(!force_opengl(false, true, Some(5023)), "the player's Vulkan, or another system without shaders");
    }

    #[test]
    fn markers_tell_flint_s_linux_opengl_apart() {
        assert_eq!(note(Os::Linux, "opengl", false), "opengl-linux");
        assert_eq!(note(Os::Linux, "opengl", true), "opengl-shaders");
        assert_eq!(note(Os::Mac, "opengl", true), "opengl-mac");
        assert_eq!(note(Os::Other, "opengl", true), "opengl-shaders");
        assert_eq!(note(Os::Other, "vulkan", false), "vulkan");
    }
}
