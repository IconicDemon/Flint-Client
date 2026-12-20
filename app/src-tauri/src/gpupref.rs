//! Settings → "Use the high-performance graphics card": the game on the discrete GPU of a hybrid-GPU PC.
//!
//! Windows runs an OpenGL game on the power-saving (integrated) GPU unless the exe has a preference, so Minecraft with
//! Sodium can run at a tenth of the frame rate a Vulkan renderer gets (Vulkan picks the discrete card itself). Before each
//! launch Flint sets Windows' own per-app preference (`HKCU\Software\Microsoft\DirectX\UserGpuPreferences`, the value
//! Settings → Display → Graphics writes) to "High performance" for the `java.exe` and `javaw.exe` it starts. A preference
//! the player set themselves is never changed: Flint writes only absent values, and records the ones it wrote (under its
//! own key, which the uninstaller also reads) so it can take them back when the setting is turned off, when that Java is
//! gone, or on uninstall. On by default on Windows.
//!
//! Linux: with two or more GPUs, PRIME render offload to the one that isn't driving the display (NVIDIA's offload trio on
//! the nvidia driver, else Mesa's `DRI_PRIME`). On by default, where it is a sure win and can't stop the game starting: an
//! integrated GPU drives the display and the other is a real discrete card (NVIDIA with its own GL library installed, or
//! an AMD card with its own memory); a player who turns the setting on themselves gets the offload to any second GPU.

use serde_json::Value;
use std::path::Path;

#[cfg_attr(not(windows), allow(dead_code))]
pub const PREFS_KEY: &str = r"Software\Microsoft\DirectX\UserGpuPreferences";
#[cfg_attr(not(windows), allow(dead_code))]
pub const HIGH_PERFORMANCE: &str = "GpuPreference=2;";
/// The settings key; absent means the platform default (on for Windows and Linux, off elsewhere).
pub const SETTING: &str = "fastGpu";

pub fn enabled(settings: &Value) -> bool {
    settings[SETTING].as_bool().unwrap_or(cfg!(any(windows, target_os = "linux")))
}

/// The player turned the setting on themselves (not just the default).
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
fn chosen(settings: &Value) -> bool {
    settings[SETTING].as_bool() == Some(true)
}

/// Flint's record of the preferences it wrote: one value per exe path, under the product's own key (staging keeps its own).
#[cfg_attr(not(windows), allow(dead_code))]
pub fn owned_key() -> String {
    format!(r"Software\{}\GpuPreferences", crate::channel::DATA_FOLDER)
}

/// The per-user registry, as much of it as this needs (a map in tests).
#[cfg_attr(not(windows), allow(dead_code))]
pub trait Registry {
    fn get(&self, key: &str, name: &str) -> Option<String>;
    fn set(&mut self, key: &str, name: &str, value: &str) -> std::io::Result<()>;
    fn remove(&mut self, key: &str, name: &str) -> std::io::Result<()>;
    fn names(&self, key: &str) -> Vec<String>;
}

/// The exes next to the launched Java (`javaw.exe` and `java.exe`), as Windows names them: backslashes throughout.
#[cfg_attr(not(windows), allow(dead_code))]
pub fn java_exes(java: &Path) -> Vec<String> {
    let Some(dir) = java.parent() else { return Vec::new() };
    ["javaw.exe", "java.exe"].iter().map(|exe| dir.join(exe).to_string_lossy().replace('/', "\\")).collect()
}

/// Brings the preferences in line with the setting before a launch of `java`. First every value Flint wrote whose Java is
/// gone (or all of them when the setting is off) is taken back, if it still says what Flint wrote; then, when on, each exe
/// of this Java without a preference gets "High performance". A value the player set (or changed) is left alone and stops
/// counting as Flint's. Returns the exes newly set.
#[cfg_attr(not(windows), allow(dead_code))]
pub fn apply(reg: &mut dyn Registry, owned_key: &str, java: &Path, on: bool, exists: impl Fn(&Path) -> bool) -> Vec<String> {
    for name in reg.names(owned_key) {
        if on && exists(Path::new(&name)) {
            continue;
        }
        if reg.get(PREFS_KEY, &name).as_deref() == Some(HIGH_PERFORMANCE) {
            let _ = reg.remove(PREFS_KEY, &name);
        }
        let _ = reg.remove(owned_key, &name);
    }
    if !on {
        return Vec::new();
    }
    let mut written = Vec::new();
    for exe in java_exes(java) {
        if !exists(Path::new(&exe)) {
            continue;
        }
        match reg.get(PREFS_KEY, &exe) {
            None => {
                // Recorded first, so a crash between the two never leaves a value Flint wrote but doesn't know about.
                if reg.set(owned_key, &exe, "1").is_ok() && reg.set(PREFS_KEY, &exe, HIGH_PERFORMANCE).is_ok() {
                    written.push(exe);
                } else {
                    let _ = reg.remove(owned_key, &exe);
                }
            }
            Some(value) if value == HIGH_PERFORMANCE => {}
            Some(_) => {
                let _ = reg.remove(owned_key, &exe);
            }
        }
    }
    written
}

#[cfg(windows)]
pub struct UserRegistry;

#[cfg(windows)]
impl Registry for UserRegistry {
    fn get(&self, key: &str, name: &str) -> Option<String> {
        windows_registry::CURRENT_USER.open(key).and_then(|k| k.get_string(name)).ok()
    }
    fn set(&mut self, key: &str, name: &str, value: &str) -> std::io::Result<()> {
        Ok(windows_registry::CURRENT_USER.create(key)?.set_string(name, value)?)
    }
    fn remove(&mut self, key: &str, name: &str) -> std::io::Result<()> {
        match windows_registry::CURRENT_USER.options().read().write().open(key).and_then(|k| k.remove_value(name)) {
            Ok(()) => Ok(()),
            Err(e) if [0x8007_0002_u32 as i32, 0x8007_0003_u32 as i32].contains(&e.code().0) => Ok(()),
            Err(e) => Err(e.into()),
        }
    }
    fn names(&self, key: &str) -> Vec<String> {
        let Ok(key) = windows_registry::CURRENT_USER.open(key) else { return Vec::new() };
        key.values().map(|values| values.map(|(name, _)| name).collect()).unwrap_or_default()
    }
}

/// Before a launch of `java`: the Windows preference, or the Linux offload variables on `command`.
pub fn prepare(settings: &Value, java: &Path, command: &mut tokio::process::Command) {
    let on = enabled(settings);
    #[cfg(windows)]
    {
        let written = apply(&mut UserRegistry, &owned_key(), java, on, Path::exists);
        if !written.is_empty() {
            eprintln!("[flint] the game will use the high-performance graphics card ({} set)", written.len());
        }
        let _ = command;
    }
    #[cfg(target_os = "linux")]
    {
        let _ = java;
        if on {
            let only_sure = !chosen(settings);
            let env = offload_env(&linux::cards(), |k| std::env::var_os(k).is_some(), only_sure, linux::nvidia_gl_installed);
            if !env.is_empty() {
                eprintln!("[flint] the game will use the discrete graphics card (PRIME offload: {})", env[0].0);
            }
            for (key, value) in env {
                command.env(key, value);
            }
        }
    }
    #[cfg(not(any(windows, target_os = "linux")))]
    {
        let _ = (on, java, command);
    }
}

/// A GPU from `/sys/class/drm` (used on Linux only).
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
#[derive(Debug, Clone, PartialEq)]
pub struct Card {
    /// PCI address, "0000:01:00.0".
    pub slot: String,
    /// Kernel driver: nvidia, amdgpu, i915, xe, nouveau, radeon…
    pub driver: String,
    /// Drives the display at boot (the integrated GPU on a hybrid laptop).
    pub boot_vga: bool,
    /// Its own memory in bytes as amdgpu reports it (`mem_info_vram_total`; an APU's is a small carve-out), 0 if unknown.
    pub vram: u64,
}

#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
const GIB: u64 = 1 << 30;

/// A GPU built into the processor: Intel's, or an AMD APU (amdgpu with under 2 GB of its own memory).
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
fn integrated(card: &Card) -> bool {
    matches!(card.driver.as_str(), "i915" | "xe") || (card.driver == "amdgpu" && card.vram > 0 && card.vram < 2 * GIB)
}

/// A sure discrete card next to the integrated `boot` one: NVIDIA on its own driver with its GL library installed (else
/// the offload would leave the game without OpenGL), or an AMD card with its own memory (any AMD card beside an Intel GPU).
/// NVIDIA on Mesa's nouveau is left out: on most NVIDIA cards it runs slower than the integrated GPU.
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
fn sure_discrete(card: &Card, boot: &Card, nvidia_gl: bool) -> bool {
    match card.driver.as_str() {
        "nvidia" => nvidia_gl,
        "amdgpu" | "radeon" => matches!(boot.driver.as_str(), "i915" | "xe") || card.vram >= 2 * GIB,
        _ => false,
    }
}

/// The offload variables for `cards`: none with fewer than two GPUs, or when the player already set any of them. With
/// `only_sure` (the default, not the player's own choice) only from an integrated GPU to a sure discrete card.
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
pub fn offload_env(cards: &[Card], already_set: impl Fn(&str) -> bool, only_sure: bool, nvidia_gl: impl Fn() -> bool) -> Vec<(&'static str, String)> {
    if cards.len() < 2 {
        return Vec::new();
    }
    let target = if only_sure {
        let Some(boot) = cards.iter().find(|c| c.boot_vga).filter(|b| integrated(b)) else { return Vec::new() };
        cards.iter().find(|c| !c.boot_vga && sure_discrete(c, boot, c.driver == "nvidia" && nvidia_gl()))
    } else {
        cards.iter().find(|c| !c.boot_vga)
    };
    let Some(target) = target else { return Vec::new() };
    let env: Vec<(&'static str, String)> = if target.driver == "nvidia" {
        vec![
            ("__NV_PRIME_RENDER_OFFLOAD", "1".into()),
            ("__GLX_VENDOR_LIBRARY_NAME", "nvidia".into()),
            ("__VK_LAYER_NV_optimus", "NVIDIA_only".into()),
            ("VK_LOADER_DRIVERS_SELECT", "*nvidia*".into()),
        ]
    } else {
        vec![("DRI_PRIME", format!("pci-{}", target.slot.replace([':', '.'], "_")))]
    };
    if env.iter().any(|(k, _)| already_set(k)) || already_set("DRI_PRIME") {
        return Vec::new();
    }
    env
}

#[cfg(target_os = "linux")]
mod linux {
    use super::Card;

    pub fn cards() -> Vec<Card> {
        let Ok(entries) = std::fs::read_dir("/sys/class/drm") else { return Vec::new() };
        let mut cards: Vec<Card> = entries
            .flatten()
            .filter(|e| e.file_name().to_str().is_some_and(|n| n.starts_with("card") && n[4..].chars().all(|c| c.is_ascii_digit()) && n.len() > 4))
            .filter_map(|e| {
                let device = e.path().join("device");
                let name = |p: std::path::PathBuf| std::fs::read_link(p).ok()?.file_name()?.to_str().map(str::to_owned);
                Some(Card {
                    slot: name(device.clone())?,
                    driver: name(device.join("driver")).unwrap_or_default(),
                    boot_vga: std::fs::read_to_string(device.join("boot_vga")).is_ok_and(|v| v.trim() == "1"),
                    vram: std::fs::read_to_string(device.join("mem_info_vram_total")).ok().and_then(|v| v.trim().parse().ok()).unwrap_or(0),
                })
            })
            .collect();
        cards.sort_by(|a, b| a.slot.cmp(&b.slot));
        cards.dedup_by(|a, b| a.slot == b.slot);
        cards
    }

    /// NVIDIA's own GL library (what `__GLX_VENDOR_LIBRARY_NAME=nvidia` loads) is installed: the usual library folders of
    /// Debian/Ubuntu, Fedora/openSUSE, Arch and NixOS.
    pub fn nvidia_gl_installed() -> bool {
        ["/usr/lib/x86_64-linux-gnu", "/usr/lib64", "/usr/lib", "/usr/lib/aarch64-linux-gnu", "/run/opengl-driver/lib"]
            .iter()
            .any(|dir| std::path::Path::new(dir).join("libGLX_nvidia.so.0").exists())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::{BTreeMap, HashSet};

    #[derive(Default)]
    struct Map(BTreeMap<(String, String), String>);

    impl Registry for Map {
        fn get(&self, key: &str, name: &str) -> Option<String> {
            self.0.get(&(key.to_owned(), name.to_owned())).cloned()
        }
        fn set(&mut self, key: &str, name: &str, value: &str) -> std::io::Result<()> {
            self.0.insert((key.to_owned(), name.to_owned()), value.to_owned());
            Ok(())
        }
        fn remove(&mut self, key: &str, name: &str) -> std::io::Result<()> {
            self.0.remove(&(key.to_owned(), name.to_owned()));
            Ok(())
        }
        fn names(&self, key: &str) -> Vec<String> {
            self.0.keys().filter(|(k, _)| k == key).map(|(_, n)| n.clone()).collect()
        }
    }

    const OWNED: &str = r"Software\Flint Test\GpuPreferences";
    const JAVA: &str = r"C:\rt\java-runtime-delta\bin/javaw.exe";
    const JAVAW: &str = r"C:\rt\java-runtime-delta\bin\javaw.exe";
    const JAVA_EXE: &str = r"C:\rt\java-runtime-delta\bin\java.exe";

    fn all_exist(_: &Path) -> bool {
        true
    }

    #[test]
    fn both_exes_of_the_launched_java_get_high_performance_and_are_recorded() {
        let mut reg = Map::default();
        assert_eq!(apply(&mut reg, OWNED, Path::new(JAVA), true, all_exist), [JAVAW, JAVA_EXE]);
        assert_eq!(reg.get(PREFS_KEY, JAVAW).as_deref(), Some("GpuPreference=2;"));
        assert_eq!(reg.get(PREFS_KEY, JAVA_EXE).as_deref(), Some("GpuPreference=2;"));
        assert_eq!(reg.names(OWNED), [JAVA_EXE, JAVAW]);
        assert!(apply(&mut reg, OWNED, Path::new(JAVA), true, all_exist).is_empty(), "the next launch has nothing to do");
        assert_eq!(reg.names(OWNED).len(), 2);
    }

    #[test]
    fn a_preference_the_player_set_is_never_changed_or_claimed() {
        let mut reg = Map::default();
        reg.set(PREFS_KEY, JAVAW, "GpuPreference=1;").unwrap();
        reg.set(PREFS_KEY, JAVA_EXE, "GpuPreference=2;").unwrap();
        assert!(apply(&mut reg, OWNED, Path::new(JAVA), true, all_exist).is_empty());
        assert_eq!(reg.get(PREFS_KEY, JAVAW).as_deref(), Some("GpuPreference=1;"));
        assert!(reg.names(OWNED).is_empty(), "the player's own values are not Flint's");
        // Turning the setting off takes back nothing it didn't write.
        apply(&mut reg, OWNED, Path::new(JAVA), false, all_exist);
        assert_eq!(reg.get(PREFS_KEY, JAVAW).as_deref(), Some("GpuPreference=1;"));
        assert_eq!(reg.get(PREFS_KEY, JAVA_EXE).as_deref(), Some("GpuPreference=2;"));
    }

    #[test]
    fn a_value_the_player_changed_after_flint_wrote_it_becomes_theirs() {
        let mut reg = Map::default();
        apply(&mut reg, OWNED, Path::new(JAVA), true, all_exist);
        reg.set(PREFS_KEY, JAVAW, "GpuPreference=1;").unwrap();
        apply(&mut reg, OWNED, Path::new(JAVA), true, all_exist);
        assert_eq!(reg.get(PREFS_KEY, JAVAW).as_deref(), Some("GpuPreference=1;"));
        assert_eq!(reg.names(OWNED), [JAVA_EXE]);
        apply(&mut reg, OWNED, Path::new(JAVA), false, all_exist);
        assert_eq!(reg.get(PREFS_KEY, JAVAW).as_deref(), Some("GpuPreference=1;"), "kept when turned off");
        assert_eq!(reg.get(PREFS_KEY, JAVA_EXE), None, "Flint's own taken back");
        assert!(reg.names(OWNED).is_empty());
    }

    #[test]
    fn turning_the_setting_off_takes_back_what_flint_wrote() {
        let mut reg = Map::default();
        apply(&mut reg, OWNED, Path::new(JAVA), true, all_exist);
        assert!(apply(&mut reg, OWNED, Path::new(JAVA), false, all_exist).is_empty());
        assert!(reg.0.is_empty());
    }

    #[test]
    fn values_for_a_java_that_is_gone_are_cleaned_up_and_missing_exes_skipped() {
        let mut reg = Map::default();
        let old = r"C:\rt\old\bin\javaw.exe";
        reg.set(OWNED, old, "1").unwrap();
        reg.set(PREFS_KEY, old, HIGH_PERFORMANCE).unwrap();
        let exists = |p: &Path| p.to_string_lossy() == JAVAW;
        assert_eq!(apply(&mut reg, OWNED, Path::new(JAVA), true, exists), [JAVAW], "java.exe missing: only javaw.exe");
        assert_eq!(reg.get(PREFS_KEY, old), None);
        assert_eq!(reg.names(OWNED), [JAVAW]);
    }

    /// The real per-user registry adapter, on a scratch key of its own (never Windows' graphics preferences).
    #[cfg(windows)]
    #[test]
    fn the_windows_registry_adapter_reads_writes_lists_and_removes() {
        let root = format!(r"Software\Flint Client Tests {}", std::process::id());
        let owned = format!(r"{root}\Owned");
        let exe = r"C:\x\javaw.exe";
        let mut reg = UserRegistry;
        reg.set(&root, exe, HIGH_PERFORMANCE).unwrap();
        reg.set(&owned, exe, "1").unwrap();
        assert_eq!(reg.get(&root, exe).as_deref(), Some(HIGH_PERFORMANCE));
        assert_eq!(reg.names(&owned), [exe]);
        reg.remove(&owned, exe).unwrap();
        reg.remove(&owned, exe).unwrap();
        assert!(reg.names(&owned).is_empty());
        assert_eq!(reg.get(&root, "absent"), None);
        windows_registry::CURRENT_USER.remove_tree(&root).unwrap();
        assert_eq!(reg.get(&root, exe), None, "scratch key removed");
    }

    fn card(slot: &str, driver: &str, boot_vga: bool) -> Card {
        Card { slot: slot.into(), driver: driver.into(), boot_vga, vram: 0 }
    }

    fn amd(slot: &str, boot_vga: bool, vram_gib: u64) -> Card {
        Card { vram: vram_gib * GIB, ..card(slot, "amdgpu", boot_vga) }
    }

    const ANY: bool = false;
    const SURE: bool = true;

    #[test]
    fn linux_offloads_to_the_gpu_that_isnt_driving_the_display_when_the_player_turns_it_on() {
        let none = |_: &str| false;
        let yes = || true;
        assert!(offload_env(&[card("0000:00:02.0", "i915", true)], none, ANY, yes).is_empty(), "one GPU: nothing");
        let nvidia = offload_env(&[card("0000:00:02.0", "i915", true), card("0000:01:00.0", "nvidia", false)], none, ANY, yes);
        let keys: HashSet<_> = nvidia.iter().map(|(k, _)| *k).collect();
        assert!(keys.contains("__NV_PRIME_RENDER_OFFLOAD") && keys.contains("__GLX_VENDOR_LIBRARY_NAME") && !keys.contains("DRI_PRIME"));
        let amd = offload_env(&[card("0000:00:02.0", "i915", true), card("0000:c1:00.0", "amdgpu", false)], none, ANY, yes);
        assert_eq!(amd, [("DRI_PRIME", "pci-0000_c1_00_0".to_owned())]);
        let nouveau = offload_env(&[card("0000:00:02.0", "i915", true), card("0000:01:00.0", "nouveau", false)], none, ANY, yes);
        assert_eq!(nouveau, [("DRI_PRIME", "pci-0000_01_00_0".to_owned())], "NVIDIA on Mesa offloads like any Mesa card");
        let theirs = |k: &str| k == "DRI_PRIME";
        assert!(offload_env(&[card("0000:00:02.0", "i915", true), card("0000:c1:00.0", "amdgpu", false)], theirs, ANY, yes).is_empty(), "the player's own variables win");
    }

    #[test]
    fn linux_by_default_offloads_only_from_an_integrated_gpu_to_a_sure_discrete_card() {
        let yes = || true;
        let none = |_: &str| false;
        let intel = card("0000:00:02.0", "i915", true);
        // Intel + NVIDIA laptop: the offload trio, if NVIDIA's GL library is there (else the game would have no OpenGL).
        let nvidia = card("0000:01:00.0", "nvidia", false);
        assert_eq!(offload_env(&[intel.clone(), nvidia.clone()], none, SURE, yes)[0].0, "__NV_PRIME_RENDER_OFFLOAD");
        assert!(offload_env(&[intel.clone(), nvidia.clone()], none, SURE, || false).is_empty(), "no NVIDIA GL library: no offload");
        // Intel + AMD: an AMD card beside an Intel GPU is discrete.
        assert_eq!(offload_env(&[intel.clone(), card("0000:03:00.0", "amdgpu", false)], none, SURE, yes), [("DRI_PRIME", "pci-0000_03_00_0".to_owned())]);
        assert_eq!(offload_env(&[card("0000:00:02.0", "xe", true), amd("0000:03:00.0", false, 8)], none, SURE, yes).len(), 1, "Intel's xe driver too");
        // AMD APU + AMD card: only by the card's own memory.
        let apu = amd("0000:06:00.0", true, 1);
        assert_eq!(offload_env(&[amd("0000:03:00.0", false, 8), apu.clone()], none, SURE, yes), [("DRI_PRIME", "pci-0000_03_00_0".to_owned())]);
        assert!(offload_env(&[amd("0000:03:00.0", false, 0), apu.clone()], none, SURE, yes).is_empty(), "unknown memory: not sure");
        assert_eq!(offload_env(&[apu.clone(), nvidia.clone()], none, SURE, yes).len(), 4, "AMD APU + NVIDIA");
        // Never: nouveau (slower than the integrated GPU on most cards), a discrete card driving the display (a desktop PC: the
        // second GPU is the weaker one), an unknown pair, or variables the player set.
        assert!(offload_env(&[intel.clone(), card("0000:01:00.0", "nouveau", false)], none, SURE, yes).is_empty());
        assert!(offload_env(&[amd("0000:03:00.0", true, 8), card("0000:00:02.0", "i915", false)], none, SURE, yes).is_empty());
        assert!(offload_env(&[card("0000:01:00.0", "nvidia", true), intel_not_boot()], none, SURE, yes).is_empty());
        assert!(offload_env(&[card("0000:00:02.0", "", true), card("0000:01:00.0", "nvidia", false)], none, SURE, yes).is_empty());
        assert!(offload_env(&[intel.clone(), nvidia.clone()], |k| k == "__NV_PRIME_RENDER_OFFLOAD", SURE, yes).is_empty());
        assert!(offload_env(&[intel, card("0000:03:00.0", "amdgpu", false)], |k| k == "DRI_PRIME", SURE, yes).is_empty());
    }

    fn intel_not_boot() -> Card {
        card("0000:00:02.0", "i915", false)
    }

    #[test]
    fn the_setting_is_on_by_default_on_windows_and_linux_and_the_players_own_choice_is_told_apart() {
        assert_eq!(enabled(&serde_json::json!({})), cfg!(any(windows, target_os = "linux")));
        assert!(!enabled(&serde_json::json!({ "fastGpu": false })));
        assert!(enabled(&serde_json::json!({ "fastGpu": true })));
        assert!(!chosen(&serde_json::json!({})), "the default is not the player's choice");
        assert!(chosen(&serde_json::json!({ "fastGpu": true })));
        assert!(owned_key().ends_with(r"\GpuPreferences") && owned_key().starts_with(r"Software\Flint Client"));
    }
}
