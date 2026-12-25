//! Flint Performance Core, the launcher's half: what a launch passes to Java, the per-launch config
//! the in-game runtime (`game-runtime/`) reads, and a check of the jars in a profile's `mods` folder.
//!
//! Settings → "Automatic Optimization" is its one switch. Off, a launch passes Java exactly the
//! flags Flint 0.4.0 did (`JvmPolicy::Legacy`). On, versions that run on Java 25 or newer also get
//! compact object headers (`JvmPolicy::CompactHeaders`), the one change benchmarks supported; see
//! `choose_policy`.
//!
//! Hardware detection is local and kept in memory for the app run: no GPU queries, no identifiers,
//! no network. The only file written is the per-launch config in the profile's `config` folder.

use crate::core::*;
use crate::data::Profile;
use serde::Serialize;
use serde_json::{json, Value};
use std::collections::{BTreeMap, HashMap, HashSet};
use std::path::Path;
use std::sync::OnceLock;

/// The runtime's config, in the profile's `config` folder (the game's `FabricLoader.getConfigDir()`).
pub const CONFIG_FILE: &str = "flint-performance.json";
const CONFIG_SCHEMA: u32 = 1;
/// A `fabric.mod.json` larger than this isn't read (real ones are a few KB).
const MAX_MOD_JSON: u64 = 1024 * 1024;

/// Settings → "Automatic Optimization" (on unless turned off). Off: Flint 0.4.0's Java flags, and
/// the runtime's optimization modules switched off. The runtime's lifecycle fixes and the mod checks
/// don't depend on it.
pub fn automatic_optimization_enabled(state: &AppState) -> bool {
    crate::data::load_settings(state)["automaticOptimization"].as_bool().unwrap_or(true)
}

// ---------- hardware ----------

#[derive(Serialize, Clone, Debug, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct HardwareInfo {
    pub memory_mb: Option<u64>,
    pub logical_cpus: Option<u32>,
    /// Physical cores of each kind (Apple silicon's performance and efficiency cores); None where
    /// the system doesn't report them.
    pub performance_cores: Option<u32>,
    pub efficiency_cores: Option<u32>,
    pub arch: String,
    pub os: String,
}

/// macOS keys read in one `sysctl -n` call. The perflevel keys are last because a Mac without them
/// (one kind of core, or an older macOS) simply leaves them out of the output.
const SYSCTL_KEYS: [&str; 4] = ["hw.memsize", "hw.logicalcpu", "hw.perflevel0.physicalcpu", "hw.perflevel1.physicalcpu"];

static HARDWARE: OnceLock<HardwareInfo> = OnceLock::new();

/// This computer's memory and processors, detected on first use and kept for the app run.
pub fn hardware() -> &'static HardwareInfo {
    HARDWARE.get_or_init(detect_hardware)
}

fn detect_hardware() -> HardwareInfo {
    let mut info = if cfg!(target_os = "macos") {
        crate::data::sysctl(&SYSCTL_KEYS).map(|out| parse_sysctl(&out)).unwrap_or_default()
    } else {
        HardwareInfo { memory_mb: crate::data::total_memory().map(|bytes| bytes / (1024 * 1024)), ..Default::default() }
    };
    if info.logical_cpus.is_none() {
        info.logical_cpus = std::thread::available_parallelism().ok().and_then(|n| u32::try_from(n.get()).ok());
    }
    info.arch = std::env::consts::ARCH.into();
    info.os = std::env::consts::OS.into();
    info
}

/// Reads `sysctl -n` output for `SYSCTL_KEYS`: one value per line, in order, with missing keys
/// left out at the end.
fn parse_sysctl(output: &str) -> HardwareInfo {
    let mut lines = output.lines().map(str::trim);
    let mut next = || lines.next().and_then(|line| line.parse::<u64>().ok());
    let memory = next();
    let count = |n: Option<u64>| n.and_then(|n| u32::try_from(n).ok()).filter(|&n| n > 0);
    HardwareInfo {
        memory_mb: memory.map(|bytes| bytes / (1024 * 1024)).filter(|&mb| mb > 0),
        logical_cpus: count(next()),
        performance_cores: count(next()),
        efficiency_cores: count(next()),
        ..Default::default()
    }
}

// ---------- Java ----------

/// Which Java flags (garbage collector and the like) a launch uses. Recorded in the runtime's
/// config as `jvm.policy`: "legacy" or "compactHeaders".
#[derive(Serialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub enum JvmPolicy {
    /// Flint 0.4.0's flags (`gc_args`).
    Legacy,
    /// `Legacy` plus compact object headers (`COMPACT_HEADERS`).
    CompactHeaders,
}

/// Compact object headers (JEP 519, a product flag since Java 25; Mojang's own launch settings for
/// 26.x turn it on too) shrink Java's object headers to 64 bits, from 96 or 128. Measured on one
/// MacBook Air (Apple M2, 16 GB, plugged in, Low Power Mode off; Minecraft 26.3, Java 25.0.1,
/// Sodium and the rest of the performance set, two to four runs per configuration) on top of
/// `gc_args`: frame rate and frame-time percentiles unchanged within run-to-run spread; the heap left
/// after young collections while standing, turning and travelling 5% smaller at the median
/// (647 → 615 MB) and 4% at p90 on the performance set, 3% and 1% with Flint's runtime added. Mojang's
/// complete 26.x set (ZGC, a 2 GB starting heap, pre-touched memory, string deduplication) was
/// measured the same way and rejected: it was slower and its peak memory was about 1.1 GB higher
/// (3.5 vs 2.4 GB).
const COMPACT_HEADERS: &str = "-XX:+UseCompactObjectHeaders";
/// The first Java with `COMPACT_HEADERS` as a product flag. Java 24 had it only as an experimental
/// option, and older Javas don't know it and refuse to start.
const COMPACT_HEADERS_JAVA: u64 = 25;

/// The policy for a launch: `CompactHeaders` when Automatic Optimization is on and the version
/// needs Java 25 or newer (`javaVersion.majorVersion` in its vanilla metadata; Fabric's profile
/// doesn't carry it), `Legacy` otherwise. Flint runs such a version with its own Java of at least
/// that version, or with a custom Java that `game::java_runtime` turns down when it reports an older
/// one. A custom Java whose version can't be read is still accepted; if it were older than 25 the
/// game couldn't run on it with or without the flag. 1.21.11 (Java 21), older versions and metadata
/// without a Java version keep `Legacy`.
///
/// `hardware` isn't used by any rule yet: the measurements come from a single machine, which is no
/// evidence for hardware-specific choices.
#[cfg(test)]
pub fn choose_policy(automatic: bool, hardware: &HardwareInfo, version_json: &Value) -> JvmPolicy {
    choose_policy_for_java(automatic, hardware, version_json["javaVersion"]["majorVersion"].as_u64())
}

/// `choose_policy` for the Java the game will run on (its major version), which for Flint's lines before 26.x is Java 25
/// rather than the version file's (`runtime::JAVA_FOR_LINE`).
pub fn choose_policy_for_java(automatic: bool, _hardware: &HardwareInfo, java: Option<u64>) -> JvmPolicy {
    if automatic && java.is_some_and(|major| major >= COMPACT_HEADERS_JAVA) {
        JvmPolicy::CompactHeaders
    } else {
        JvmPolicy::Legacy
    }
}

/// Flint 0.4.0's garbage-collector settings: the G1 set the official Minecraft Launcher passed by
/// default before 26.x, and still passes on Windows older than 10 version 1803 (26.x metadata,
/// `default-user-jvm`). Compared with the JVM's defaults (a 200 ms pause goal), they ask G1 for
/// short pauses (50 ms), keep a larger young generation for Minecraft's many short-lived objects
/// and hold back headroom so collections don't fall behind, which is what causes long stalls.
/// G1 itself is the default collector on Java 9+, and is selected explicitly for Java 8. Since 1.0.6 two more, which
/// every Java from 8 to 25 takes with G1: reference processing on all GC threads (shorter pauses with Minecraft's many
/// weak and soft references), and a mod's `System.gc()` as a concurrent cycle instead of a full, stop-the-world one
/// (a multi-hundred-millisecond freeze each time).
fn gc_args() -> Vec<String> {
    [
        "-XX:+UnlockExperimentalVMOptions",
        "-XX:+UseG1GC",
        "-XX:G1NewSizePercent=20",
        "-XX:G1ReservePercent=20",
        "-XX:MaxGCPauseMillis=50",
        "-XX:G1HeapRegionSize=32M",
        "-XX:+ParallelRefProcEnabled",
        "-XX:+ExplicitGCInvokesConcurrent",
    ]
    .map(str::to_owned)
    .to_vec()
}

/// The policy a launch on `java` (the major version of the Java actually started; None: unknown) may use: compact headers
/// only on a Java that knows them (an older Java refuses to start with the flag).
pub fn policy_for_java(policy: JvmPolicy, java: Option<u64>) -> JvmPolicy {
    if policy == JvmPolicy::CompactHeaders && !java.is_some_and(|major| major >= COMPACT_HEADERS_JAVA) {
        JvmPolicy::Legacy
    } else {
        policy
    }
}

/// Options Java 24 and newer wants for Minecraft and its libraries, which older Minecraft versions' launch files don't
/// pass (26.x's pass the first): native code (LWJGL, the audio and window libraries) may be loaded without a warning per
/// library (JEP 472), and `sun.misc.Unsafe`'s memory access, which Netty, LWJGL and many mods use, is allowed as before
/// instead of warned about (JEP 498). Nothing for an older Java, which wouldn't know the second option.
pub fn modern_java_args(java: Option<u64>, already: &[String]) -> Vec<String> {
    if !java.is_some_and(|major| major >= 24) {
        return Vec::new();
    }
    ["--enable-native-access=ALL-UNNAMED", "--sun-misc-unsafe-memory-access=allow"]
        .into_iter()
        .filter(|flag| {
            let name = flag.split('=').next().unwrap_or(flag);
            !already.iter().any(|a| a.split('=').next() == Some(name))
        })
        .map(str::to_owned)
        .collect()
}

/// The policy's Java flags, apart from the heap size (see `heap_args`).
pub fn tuning_args(policy: JvmPolicy) -> Vec<String> {
    tuning_args_with(policy, &[])
}

/// The garbage collectors the player can choose instead of G1 in Settings → Java and memory's extra arguments,
/// by the flag that selects each. Java refuses to start with two collectors ("Multiple garbage collectors
/// selected", checked with Java 25.0.4), so a launch where the player chose one leaves `gc_args` out.
pub const OTHER_COLLECTORS: &[(&str, &str)] =
    &[("-XX:+UseZGC", "ZGC"), ("-XX:+UseShenandoahGC", "Shenandoah"), ("-XX:+UseParallelGC", "the Parallel collector"), ("-XX:+UseSerialGC", "the Serial collector")];

/// The collector the player's extra Java arguments choose instead of G1, if any (its name).
pub fn chosen_collector(extra: &[String]) -> Option<&'static str> {
    OTHER_COLLECTORS.iter().find(|(flag, _)| extra.iter().any(|a| a == flag)).map(|(_, name)| *name)
}

/// `tuning_args` for a launch with the player's extra Java arguments: Flint's G1 settings are left out when those
/// choose another collector. Compact object headers stay (they work with every collector).
pub fn tuning_args_with(policy: JvmPolicy, extra: &[String]) -> Vec<String> {
    tuning_args_for(policy, extra, MemoryCleaner::Official, None)
}

/// Settings → Java and memory → Memory cleaner, for Minecraft 1.21.x (the setting `memoryCleaner`): which garbage collector
/// Java frees memory with while the game runs. Only Java's flags change, never the game.
/// - `Official`: G1 with `gc_args`, what the official Minecraft Launcher passes for 1.21.x.
/// - `Smooth`: Generational ZGC, the collector Mojang's own settings choose for 26.x (`default-user-jvm`): its pauses are a
///   fraction of a millisecond where G1's are several, and on 1.21.x they came every two or three seconds (QA, 1.21.11).
///
/// Same Java, same heap (`-Xmx`, and no `-Xms`, as the official launcher), the same other flags.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum MemoryCleaner {
    Official,
    Smooth,
}

/// What a missing or unknown `memoryCleaner` value reads as, and what a player who never picked a cleaner gets
/// ([cleaner_for_launch]).
pub const DEFAULT_MEMORY_CLEANER: MemoryCleaner = MemoryCleaner::Official;

/// The smallest heap (`-Xmx`, MB) Smooth runs with: 4 GB, the size it was measured at (QA, 1.21.x: no allocation stalls, no
/// growth over ten minutes). A smaller heap launches with Official whatever is chosen, so a case that wasn't measured (ZGC
/// running short of free heap) can't reach a player. Kept equal to SMOOTH_MIN_HEAP_MB in app/src/lib/settings.tsx.
pub const SMOOTH_MIN_HEAP_MB: u64 = 4096;

impl MemoryCleaner {
    /// From settings.json's `memoryCleaner` ("smooth" or "official"); anything else is the default.
    pub fn from_setting(value: Option<&str>) -> Self {
        match value {
            Some("smooth") => MemoryCleaner::Smooth,
            Some("official") => MemoryCleaner::Official,
            _ => DEFAULT_MEMORY_CLEANER,
        }
    }

    /// The cleaner a launch of `game_version` on Java `java` (its major version; None: not known) with a heap of `heap_mb` runs
    /// with: the chosen one on Minecraft 1.21.x on Java 21 or newer with at least [SMOOTH_MIN_HEAP_MB], else Official (26.x has
    /// Mojang's own settings, which `recommended_jvm` passes whatever this says; older versions run Java 17 or 8, where
    /// Generational ZGC doesn't exist).
    pub fn for_launch(self, game_version: &str, java: Option<u64>, heap_mb: u64) -> Self {
        if self == MemoryCleaner::Smooth && is_line_121(game_version) && java.is_none_or(|major| major >= 21) && heap_mb >= SMOOTH_MIN_HEAP_MB {
            MemoryCleaner::Smooth
        } else {
            MemoryCleaner::Official
        }
    }
}

/// The player's own Memory cleaner choice from settings.json (`memoryCleaner`, marked as picked by `memoryCleanerChosen`), or
/// None while they never picked one (Flint's settings file stores the default too, so the value alone doesn't tell).
pub fn chosen_cleaner(settings: &Value) -> Option<MemoryCleaner> {
    (settings["memoryCleanerChosen"].as_bool() == Some(true)).then(|| MemoryCleaner::from_setting(settings["memoryCleaner"].as_str()))
}

/// The cleaner a launch runs with, and why in a few words for the launch log. The player's own choice goes through
/// [MemoryCleaner::for_launch] as always; a player who never picked one gets Official (G1), on every computer.
///
/// 1.0.7 made Smooth (Generational ZGC) the default on 1.21.x where the computer had the memory for it (12 GB, a 4 GB heap and
/// 2 GB more free), and players then reported random freezes of a second or more. Measured for 1.0.8 (QA 1.21.11 with Sodium,
/// 2 GB heap, ZGC and G1 alternated twice on the same build, 6.5 minutes each, bots in animated capes, new ground every minute,
/// on a busy shared PC): G1 with [gc_args] never went over 66 ms a frame (1 frame over 50 ms in 26 minutes of play) and never
/// stalled; ZGC reached 110 ms (6 frames over 50 ms), stalled allocating 103 times (up to 122 ms, once on the render thread)
/// and kept the whole 2048 MB committed against G1's 1280-1344 MB. ZGC's 1% lows were better (81-117 FPS against G1's 70-88, at
/// about 155 FPS, from G1's short young pauses), but a stall grows with a fuller heap or a busier computer (1.0.7's own QA saw
/// a 1.1 s frame with ZGC and 1.5 GB free) and its extra memory is what pushes an ordinary PC into paging. G1 is the safe
/// default for every PC, so 1.21.x is back on it, as up to 1.0.6; Smooth stays the player's choice in Settings.
/// 26.x has Mojang's own settings and older versions run Java 17 or 8, so this changes nothing there.
pub fn cleaner_for_launch(chosen: Option<MemoryCleaner>, game_version: &str, java: Option<u64>, heap_mb: u64) -> (MemoryCleaner, String) {
    let name = |c: MemoryCleaner| if c == MemoryCleaner::Smooth { "ZGC" } else { "G1" };
    if let Some(choice) = chosen {
        let cleaner = choice.for_launch(game_version, java, heap_mb);
        let why = if cleaner == choice { "the player's choice" } else { "the player's choice of ZGC needs 1.21.x, Java 21+ and 4 GB set" };
        return (cleaner, format!("{} ({why})", name(cleaner)));
    }
    if !is_line_121(game_version) {
        // 26.x runs Mojang's own set (`recommended_jvm`), older versions Flint's G1 set.
        return (MemoryCleaner::Official, "the version's own (not Minecraft 1.21.x)".into());
    }
    (MemoryCleaner::Official, "G1 (default)".into())
}

fn is_line_121(game_version: &str) -> bool {
    game_version == "1.21" || game_version.starts_with("1.21.") || game_version.starts_with("1.21-")
}

/// Generational ZGC's flags on Java `java`: Java 21 and 22 need `ZGenerational` to have the generational mode; from 23 it is
/// the only one (24 removed the flag, and a Java started with it would warn).
fn smooth_gc_args(java: Option<u64>) -> Vec<String> {
    let mut args = vec!["-XX:+UseZGC".to_owned()];
    if java.is_none_or(|major| major < 23) {
        args.push("-XX:+ZGenerational".to_owned());
    }
    args
}

/// `tuning_args_with` with the memory cleaner: Smooth replaces the G1 set with Generational ZGC's flags. A collector the
/// player chose in the extra arguments always wins: another one leaves Flint's out (Java refuses two), and G1 named there
/// keeps Flint's G1 set (Official).
pub fn tuning_args_for(policy: JvmPolicy, extra: &[String], cleaner: MemoryCleaner, java: Option<u64>) -> Vec<String> {
    let mut args = if chosen_collector(extra).is_some() {
        Vec::new()
    } else if cleaner == MemoryCleaner::Smooth && !extra.iter().any(|a| a == "-XX:+UseG1GC") {
        smooth_gc_args(java)
    } else {
        gc_args()
    };
    if policy == JvmPolicy::CompactHeaders {
        args.push(COMPACT_HEADERS.to_owned());
    }
    args
}

/// The heap flag: `-Xmx` with the profile's memory, as Flint has always set it, whatever the policy.
pub fn heap_args(memory_mb: u64) -> Vec<String> {
    vec![format!("-Xmx{memory_mb}M")]
}

// ---------- the runtime's config ----------

/// What a launch decided, recorded for the in-game runtime.
pub struct LaunchTuning {
    pub automatic: bool,
    pub policy: JvmPolicy,
    pub heap_max_mb: u64,
}

/// Developer use only, never shown in the app: `FLINT_DEV_FRAMESTATS=1` for the launcher makes the
/// runtime log frame statistics.
pub fn frame_stats_log_requested() -> bool {
    std::env::var("FLINT_DEV_FRAMESTATS").is_ok_and(|v| v == "1")
}

/// The config file's contents (schema 1). `modules` holds per-module on/off overrides; empty means
/// each module's own default.
pub fn runtime_config(profile: &Profile, tuning: &LaunchTuning, hardware: &HardwareInfo, frame_stats_log: bool) -> Value {
    json!({
        "schema": CONFIG_SCHEMA,
        "writtenBy": format!("Flint {}", env!("CARGO_PKG_VERSION")),
        "automaticOptimization": tuning.automatic,
        "profile": { "gameVersion": profile.game_version, "loader": profile.loader },
        "hardware": hardware,
        "jvm": { "policy": tuning.policy, "heapMaxMb": tuning.heap_max_mb },
        "modules": {},
        "dev": { "frameStatsLog": frame_stats_log },
    })
}

/// The launcher's themes (Settings › Appearance, `app/src/lib/settings.tsx` THEMES), as the in-game runtime names them too.
pub const THEMES: [&str; 7] = ["ember", "icecream", "moss", "bloodstone", "raspberry", "dusk", "aurora"];
/// The fonts the app and the game share (`app/src/lib/settings.tsx` FONTS). A pick in either place must be one of these.
pub const FONTS: [&str; 3] = ["default", "minecraft", "grotesk"];

/// The theme the app's settings choose, as the app reads it (lib/settings.tsx THEME_ALIASES): one of [THEMES]; Obsidian,
/// remade as Ice Cream, and the older names that read as it (`mono`, `slate`, `frost`) → Ice Cream; else Ember (the default).
pub fn ui_theme(settings: &Value) -> &'static str {
    match settings["theme"].as_str().unwrap_or_default() {
        "obsidian" | "mono" | "slate" | "frost" => "icecream",
        theme => THEMES.into_iter().find(|t| *t == theme).unwrap_or("ember"),
    }
}

/// The font the app's settings choose (Settings › Appearance › Font, lib/settings.tsx FONTS), as the app reads it:
/// `minecraft`, `grotesk` (Space Grotesk) or `default` (Flint's own). A settings file from before fontVersion 2 named
/// Minecraft's `pixel`. Gothic (1.0.5 to 1.0.7, retired in 1.0.8) and Sora (1.0.8, replaced by Space Grotesk in 1.0.9) read
/// as `default`, as the app reads them. The game keeps the value with
/// its menu theme but draws its own screens in Minecraft's font whatever it is.
pub fn ui_font(settings: &Value) -> &'static str {
    // A player who never picked a font keeps Flint's in-game look of 1.0.4 and earlier: Minecraft's font in the menus.
    if settings["fontChosen"].as_bool() != Some(true) {
        return "minecraft";
    }
    let font = settings["font"].as_str().unwrap_or_default();
    // fontVersion 2 came with 1.0.5; before it, only `pixel` meant Minecraft's font and everything else was Flint's own.
    if settings["fontVersion"].as_i64() == Some(2) {
        match font {
            "minecraft" => "minecraft",
            "grotesk" => "grotesk",
            _ => "default",
        }
    } else if font == "pixel" {
        "minecraft"
    } else {
        "default"
    }
}

/// New UI or Old UI per part (1.9.1 "New vs Old"): the app's `look` setting, each part "new" or "old", for the game's
/// `ui.look`. A part missing, or set to anything else, is "new". Keys: LOOK_PARTS.
pub fn ui_look(settings: &Value) -> Value {
    let mut out = serde_json::Map::new();
    for part in LOOK_PARTS {
        let pick = settings.get("look").and_then(|l| l.get(part)).and_then(Value::as_str);
        // The title background has a third choice while the winter event runs: the winter background (the game drops it
        // back to Flint Live once the event is over).
        let value = match pick {
            Some("old") => "old",
            Some("winter") if *part == "background" => "winter",
            _ => "new",
        };
        out.insert((*part).into(), json!(value));
    }
    Value::Object(out)
}

/// The parts of Flint that can go back to the Old UI, as the app's `look` setting and the game's `ui.look` name them.
pub const LOOK_PARTS: &[&str] = &["rshift", "title", "background", "pause", "font", "logo", "toasts", "cosmetics"];

/// The player's theme and font for the in-game runtime's config (`ui.theme`, `ui.font`): the game draws Flint's menus in
/// them from the first frame.
pub fn with_ui_theme(mut config: Value, settings: &Value) -> Value {
    if let Some(fields) = config.as_object_mut() {
        fields.insert("ui".into(), json!({ "theme": ui_theme(settings), "font": ui_font(settings), "look": ui_look(settings) }));
    }
    config
}

/// Writes the config into a profile's game folder (atomically), or removes it when the runtime
/// isn't installed there. Never stops a launch.
pub fn sync_runtime_config(game_dir: &Path, config: Option<&Value>) -> CmdResult<()> {
    let path = game_dir.join("config").join(CONFIG_FILE);
    match config {
        Some(config) => {
            // Module switches and developer flags someone set by hand for diagnosis survive the
            // rewrite at each Play (a flag the launcher turns on itself stays on).
            let mut config = config.clone();
            let old = read_json_opt::<Value>(&path).unwrap_or_default();
            for section in ["modules", "dev"] {
                let Some(kept) = old[section].as_object() else { continue };
                let Some(target) = config.get_mut(section).and_then(Value::as_object_mut) else { continue };
                for (key, on) in kept.iter().filter(|(_, on)| on.as_bool() == Some(true) || (section == "modules" && on.is_boolean())) {
                    if target.get(key).and_then(Value::as_bool) != Some(true) {
                        target.insert(key.clone(), on.clone());
                    }
                }
            }
            // A `config` folder Flint can't write to (locked, owned by another user) didn't stop a
            // launch before this file existed. The runtime then reads the previous launch's copy, or
            // its defaults when there is none.
            if let Err(e) = write_json(&path, &config) {
                eprintln!("[flint] couldn't save {CONFIG_FILE} for the game: {e}");
            }
            Ok(())
        }
        None => {
            // Nothing reads it without the runtime, so a copy that can't be removed doesn't stop a launch.
            let _ = std::fs::remove_file(&path);
            Ok(())
        }
    }
}

// ---------- mod audit ----------

/// What a jar in the `mods` folder declares in its `fabric.mod.json`.
#[derive(Clone, Debug, Default, PartialEq, Serialize, serde::Deserialize)]
pub struct ModJar {
    pub file: String,
    pub id: String,
    /// Its display name (`name`), or its id.
    pub name: String,
    pub version: String,
    /// Other mod ids this jar stands in for.
    pub provides: Vec<String>,
    /// Mod id → version predicate (a string or a list of them) this mod can't run with.
    pub breaks: BTreeMap<String, Value>,
    /// The `depends.minecraft` predicate (a string or a list of them), if any.
    pub minecraft: Value,
    /// The other mods it requires (`depends`), by id, leaving out what Fabric Loader itself provides.
    pub depends: Vec<String>,
    /// Mod ids the jars bundled inside it provide (Fabric API is about 70 of them): Fabric loads those too.
    pub nested: Vec<String>,
    /// Its whole `depends` (id → predicate), Fabric Loader, Minecraft and Java included: what Repair checks versions against.
    pub requires: BTreeMap<String, Value>,
    /// The Java major version it needs (0: not known): the newer of what its own classes are compiled for (`class_java`; a
    /// jar built for a newer Java than the launch's fails to load, UnsupportedClassVersionError, whatever its
    /// `fabric.mod.json` says) and what its own or a bundled jar's `depends.java` asks for (Fabric refuses to start below it).
    pub java: u64,
}

impl ModJar {
    pub(crate) fn ids(&self) -> impl Iterator<Item = &str> {
        std::iter::once(self.id.as_str()).chain(self.provides.iter().map(String::as_str).filter(|p| *p != self.id))
    }
}

/// The Fabric mods Fabric Loader would load from `dir`: its top-level `.jar` files (not
/// `.disabled` ones, hidden files or subfolders, which Fabric skips too), sorted by file name.
/// Jars that aren't readable Fabric mods are left out.
pub fn scan_mods(dir: &Path) -> Vec<ModJar> {
    let Ok(entries) = std::fs::read_dir(dir) else { return Vec::new() };
    let mut names: Vec<String> = entries
        .flatten()
        .filter_map(|e| e.file_name().into_string().ok())
        .filter(|name| name.ends_with(".jar") && !name.starts_with('.'))
        .collect();
    names.sort();
    // Each jar with its size and modification time, and what an earlier scan found in it as it is now.
    let mut found: Vec<(String, std::path::PathBuf, Stamp, Option<Option<ModJar>>)> = Vec::with_capacity(names.len());
    for name in names {
        let path = dir.join(&name);
        let Some(meta) = std::fs::metadata(&path).ok().filter(std::fs::Metadata::is_file) else { continue };
        found.push((name, path, (meta.len(), meta.modified().ok()), None));
    }
    // The first scan of this folder in this run of Flint starts from what the last run found (`SCAN_RECORD`): a Play after
    // reopening Flint opens only the jars that changed since, instead of every jar again.
    let first_in_run = SCAN_LOADED.lock().unwrap_or_else(|e| e.into_inner()).insert(dir.to_path_buf());
    let mut on_record = None;
    if first_in_run {
        let record = read_scan_record(dir);
        on_record = Some(record.len());
        let mut scanned = SCANNED.lock().unwrap_or_else(|e| e.into_inner());
        for (name, path, _, _) in &found {
            if let (Some(entry), false) = (record.get(name), scanned.contains_key(path)) {
                scanned.insert(path.clone(), entry.clone());
            }
        }
    }
    {
        let scanned = SCANNED.lock().unwrap_or_else(|e| e.into_inner());
        for (_, path, stamp, known) in &mut found {
            *known = scanned.get(&*path).filter(|(seen, _)| *seen == *stamp).map(|(_, jar)| jar.clone());
        }
    }
    // The rest are opened several at a time: the first scan of a session reads every jar (its index, its fabric.mod.json and
    // the jars bundled in it), and with 50 mods read one after another that held Play for 0.9 to 1.3 s before Java started.
    let unread: Vec<(&Path, &str)> = found.iter().filter(|f| f.3.is_none()).map(|(name, path, _, _)| (path.as_path(), name.as_str())).collect();
    let read = read_jars(&unread);
    let mut read = read.into_iter();
    let mut learned = Vec::new();
    let mut out = Vec::with_capacity(found.len());
    let mut record: HashMap<String, JarStamp> = HashMap::with_capacity(found.len());
    for (name, path, stamp, known) in found {
        let jar = match known {
            Some(jar) => jar,
            None => {
                let jar = read.next().flatten();
                // Only a stamp that can tell a later change is worth remembering by.
                if stamp.1.is_some() {
                    learned.push((path, (stamp, jar.clone())));
                }
                jar
            }
        };
        if stamp.1.is_some() {
            record.insert(name, (stamp, jar.clone()));
        }
        out.extend(jar);
    }
    // Written when this scan learned something, or when the jars on record aren't the folder's (one was removed).
    if !learned.is_empty() || on_record.is_some_and(|count| count != record.len()) {
        SCANNED.lock().unwrap_or_else(|e| e.into_inner()).extend(learned);
        write_scan_record(dir, &record);
    }
    out
}

/// What the last scan of a mods folder found, kept in the folder (`.flint-scan.json`: hidden, so Fabric, exports and the
/// folder's listings pass it by) for the next run of Flint, by jar file name with its size and modification time. Written
/// by the Flint version that read the jars: another version reads them again (what a scan takes from a jar may change).
const SCAN_RECORD: &str = ".flint-scan.json";

/// The Flint version and the way it reads jars, as the record names them: `/2` reads `depends.java` into `ModJar::java`, so
/// a record a 1.0.5 build without it wrote is read again.
const SCAN_FORMAT: &str = concat!(env!("CARGO_PKG_VERSION"), "/2");

#[derive(Serialize, serde::Deserialize)]
struct ScanRecord {
    flint: String,
    jars: Vec<(String, u64, u128, Option<ModJar>)>,
}

fn read_scan_record(dir: &Path) -> HashMap<String, JarStamp> {
    let Some(record) = read_json_opt::<ScanRecord>(&dir.join(SCAN_RECORD)) else { return HashMap::new() };
    if record.flint != SCAN_FORMAT {
        return HashMap::new();
    }
    record
        .jars
        .into_iter()
        .map(|(name, size, nanos, jar)| {
            let modified = std::time::UNIX_EPOCH.checked_add(std::time::Duration::from_nanos(u64::try_from(nanos).unwrap_or(u64::MAX)));
            (name, ((size, modified), jar))
        })
        .collect()
}

fn write_scan_record(dir: &Path, found: &HashMap<String, JarStamp>) {
    let mut jars: Vec<(String, u64, u128, Option<ModJar>)> = found
        .iter()
        .filter_map(|(name, ((size, modified), jar))| {
            let nanos = modified.as_ref()?.duration_since(std::time::UNIX_EPOCH).ok()?.as_nanos();
            Some((name.clone(), *size, nanos, jar.clone()))
        })
        .collect();
    jars.sort_by(|a, b| a.0.cmp(&b.0));
    // One writer at a time (a launch and Home may scan the same folder at once; both would use one temporary file).
    static WRITING: std::sync::Mutex<()> = std::sync::Mutex::new(());
    let _held = WRITING.lock().unwrap_or_else(|e| e.into_inner());
    // Only a cache: a folder that can't be written to just means the jars are read again next run.
    let _ = write_json(&dir.join(SCAN_RECORD), &ScanRecord { flint: SCAN_FORMAT.to_owned(), jars });
}

/// The mods folders whose `SCAN_RECORD` this run already read.
static SCAN_LOADED: std::sync::LazyLock<std::sync::Mutex<HashSet<std::path::PathBuf>>> = std::sync::LazyLock::new(Default::default);

/// A jar's size and modification time.
type Stamp = (u64, Option<std::time::SystemTime>);

/// The most jars one scan opens at once: enough to use the cores while the player waits, few enough that the jars bundled
/// inside them (read into memory, 32 MiB at most each) stay a small amount of memory.
const SCAN_THREADS: usize = 6;

/// Reads each jar (`read_jar`), in order, on up to [SCAN_THREADS] threads; one jar (or none) is read right here.
fn read_jars(jars: &[(&Path, &str)]) -> Vec<Option<ModJar>> {
    let threads = std::thread::available_parallelism().map_or(2, std::num::NonZeroUsize::get).clamp(2, SCAN_THREADS).min(jars.len());
    if threads <= 1 {
        return jars.iter().map(|(path, name)| read_jar(path, (*name).to_owned())).collect();
    }
    let next = std::sync::atomic::AtomicUsize::new(0);
    let mut out: Vec<Option<ModJar>> = vec![None; jars.len()];
    std::thread::scope(|scope| {
        let workers: Vec<_> = (0..threads)
            .map(|_| {
                scope.spawn(|| {
                    let mut mine = Vec::new();
                    loop {
                        let i = next.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                        let Some((path, name)) = jars.get(i) else { break };
                        mine.push((i, read_jar(path, (*name).to_owned())));
                    }
                    mine
                })
            })
            .collect();
        for worker in workers {
            // A panic while reading a jar goes on to the caller, as it did when the jars were read here one by one.
            for (i, jar) in worker.join().unwrap_or_else(|panic| std::panic::resume_unwind(panic)) {
                out[i] = jar;
            }
        }
    });
    out
}

/// What each jar scanned so far declares, by path, with the size and modification time it had: a launch checks the
/// mods folder twice and Home checks it again, and a jar is only opened again once it changed.
static SCANNED: std::sync::LazyLock<std::sync::Mutex<HashMap<std::path::PathBuf, JarStamp>>> = std::sync::LazyLock::new(Default::default);
type JarStamp = (Stamp, Option<ModJar>);

/// Ids Fabric Loader provides itself: never missing.
const BUILT_IN: [&str; 5] = ["minecraft", "java", "fabricloader", "fabric-loader", "mixinextras"];
/// The largest bundled jar read for its ids, and how many bundled jars one mod may contribute.
const MAX_NESTED_JAR: u64 = 32 * 1024 * 1024;
const MAX_NESTED: usize = 400;

fn read_entry<R: std::io::Read + std::io::Seek>(archive: &mut zip::ZipArchive<R>, name: &str, max: u64) -> Option<Vec<u8>> {
    use std::io::Read;
    let entry = archive.by_name(name).ok()?;
    if entry.size() > max {
        return None;
    }
    let mut bytes = Vec::new();
    // The declared size can lie; never read past the limit.
    entry.take(max + 1).read_to_end(&mut bytes).ok()?;
    (bytes.len() as u64 <= max).then_some(bytes)
}

/// A mod jar's metadata, with the ids of the jars bundled in it (Fabric's jar-in-jar), followed a few levels deep.
fn read_jar(path: &Path, file: String) -> Option<ModJar> {
    let archive = std::fs::File::open(path).ok()?;
    // Buffered: reading a jar's index unbuffered is one system call per entry.
    let mut archive = zip::ZipArchive::new(std::io::BufReader::new(archive)).ok()?;
    let bytes = read_entry(&mut archive, "fabric.mod.json", MAX_MOD_JSON)?;
    let mut jar = parse_mod_json(file, &bytes)?;
    let mut nested = Vec::new();
    // The Java its own and its bundled jars' `depends.java` ask for: C2ME 0.4.0 for 1.21.1 bundles a natives-math module that
    // declares `java >=25`, and Fabric refuses to start on Java 21 (QA r22, the "aged" pack).
    let mut declared = java_floor(jar.requires.get("java"));
    bundled_ids(&mut archive, &bytes, 0, &mut nested, &mut declared);
    jar.nested = nested;
    jar.java = class_java(&mut archive).max(declared);
    Some(jar)
}

/// The Java a jar's classes need: its first class file's major version less 44 (52 is Java 8, 65 Java 21, 69 Java 25).
/// `module-info` and the copies under `META-INF/` (multi-release classes only a newer Java loads) are skipped. 0: no class
/// file, or one that can't be read.
fn class_java<R: std::io::Read + std::io::Seek>(archive: &mut zip::ZipArchive<R>) -> u64 {
    use std::io::Read;
    let Some(name) = archive.file_names().find(|n| n.ends_with(".class") && !n.starts_with("META-INF/") && !n.ends_with("module-info.class")).map(str::to_owned) else {
        return 0;
    };
    let Ok(entry) = archive.by_name(&name) else { return 0 };
    let mut head = [0u8; 8];
    if entry.take(8).read_exact(&mut head).is_err() || head[..4] != [0xCA, 0xFE, 0xBA, 0xBE] {
        return 0;
    }
    u64::from(u16::from_be_bytes([head[6], head[7]])).saturating_sub(44)
}

/// The oldest Java major version a `depends.java` predicate accepts (`">=25"` → 25), when that is newer than Java 8: what a
/// launch must run on for Fabric to start the mod. 0: none given, Java 8 is enough, or no version from 8 to 40 matches.
fn java_floor(predicate: Option<&Value>) -> u64 {
    let Some(predicate) = predicate.filter(|p| !p.is_null()) else { return 0 };
    (8..=40).find(|major: &u64| crate::fabricver::matches(predicate, &major.to_string()) == Some(true)).filter(|major| *major > 8).unwrap_or(0)
}

/// The newest Java any of these mods is built for or declares (`ModJar::java`; 0: none known).
pub fn java_needed(mods: &[ModJar]) -> u64 {
    mods.iter().map(|m| m.java).max().unwrap_or(0)
}

fn bundled_ids<R: std::io::Read + std::io::Seek>(archive: &mut zip::ZipArchive<R>, mod_json: &[u8], depth: usize, out: &mut Vec<String>, java: &mut u64) {
    let Ok(json) = serde_json::from_slice::<Value>(mod_json.strip_prefix(b"\xEF\xBB\xBF").unwrap_or(mod_json)) else { return };
    for file in json["jars"].as_array().into_iter().flatten().filter_map(|j| j["file"].as_str()) {
        if depth >= 3 || out.len() >= MAX_NESTED {
            return;
        }
        let Some(inner) = read_entry(archive, file, MAX_NESTED_JAR) else { continue };
        let Ok(mut inner) = zip::ZipArchive::new(std::io::Cursor::new(inner)) else { continue };
        let Some(inner_json) = read_entry(&mut inner, "fabric.mod.json", MAX_MOD_JSON) else { continue };
        if let Some(inner_jar) = parse_mod_json(String::new(), &inner_json) {
            out.extend(inner_jar.ids().map(str::to_owned));
            *java = (*java).max(java_floor(inner_jar.requires.get("java")));
        }
        bundled_ids(&mut inner, &inner_json, depth + 1, out, java);
    }
}

fn parse_mod_json(file: String, bytes: &[u8]) -> Option<ModJar> {
    let bytes = bytes.strip_prefix(b"\xEF\xBB\xBF").unwrap_or(bytes);
    let json: Value = serde_json::from_slice(bytes).ok()?;
    // Server-only mods aren't loaded on the client, so they can't clash with anything there.
    if json["environment"] == "server" {
        return None;
    }
    let id = json["id"].as_str().filter(|id| !id.is_empty())?.to_owned();
    Some(ModJar {
        file,
        name: json["name"].as_str().map(str::trim).filter(|n| !n.is_empty()).unwrap_or(&id).to_owned(),
        id,
        version: json["version"].as_str().unwrap_or_default().to_owned(),
        provides: json["provides"].as_array().into_iter().flatten().filter_map(Value::as_str).map(str::to_owned).collect(),
        breaks: json["breaks"].as_object().map(|o| o.iter().map(|(k, v)| (k.clone(), v.clone())).collect()).unwrap_or_default(),
        minecraft: json["depends"]["minecraft"].clone(),
        depends: json["depends"].as_object().map(|o| o.keys().filter(|k| !BUILT_IN.contains(&k.as_str())).cloned().collect()).unwrap_or_default(),
        nested: Vec::new(),
        requires: json["depends"].as_object().map(|o| o.iter().map(|(k, v)| (k.clone(), v.clone())).collect()).unwrap_or_default(),
        java: 0,
    })
}

/// Whether a jar plainly says it is built for this Minecraft version: a `depends.minecraft` entry
/// such as `26.3`, `~26.3`, `>=26.3` or `26.3.x`. Ranges written any other way (`>=26.1`, `*`) count
/// as no, so Flint installs its own copy beside it as 0.4.0 did; Fabric then loads the one that fits.
pub fn declares_minecraft(jar: &ModJar, version: &str) -> bool {
    let fits = |p: &str| {
        let p = p.trim().trim_start_matches(['~', '^', '=', '>', '<']).trim();
        p == version || p.strip_prefix(version).is_some_and(|rest| rest.starts_with(['.', '-', '+']))
    };
    match &jar.minecraft {
        Value::String(p) => fits(p),
        Value::Array(list) => list.iter().filter_map(Value::as_str).any(fits),
        _ => false,
    }
}

/// Mod ids declared by jars that are built for this Minecraft version (see `declares_minecraft`).
pub fn mod_ids_for(mods: &[ModJar], version: &str) -> HashSet<String> {
    mods.iter().filter(|m| declares_minecraft(m, version)).flat_map(ModJar::ids).map(str::to_owned).collect()
}

/// Every mod id the jars declare, directly or through `provides`.
#[cfg(test)]
pub fn mod_ids(mods: &[ModJar]) -> HashSet<String> {
    mods.iter().flat_map(ModJar::ids).map(str::to_owned).collect()
}

/// A `breaks` predicate that rules out every version of the other mod.
fn breaks_every_version(predicate: &Value) -> bool {
    match predicate {
        Value::String(s) => s.trim() == "*",
        Value::Array(list) => list.iter().any(|p| p.as_str().is_some_and(|s| s.trim() == "*")),
        _ => false,
    }
}

/// Pairs of jars claiming the same mod id (directly or through `provides`), naming both files.
/// Not a reason to stop a launch: Fabric Loader keeps one of them (the newest) and silently
/// ignores the other, and the game starts as it did before Flint checked.
pub fn duplicate_mods(mods: &[ModJar]) -> Vec<String> {
    let mut duplicates = Vec::new();
    let mut owners: HashMap<&str, &ModJar> = HashMap::new();
    let mut reported: HashSet<(&str, &str)> = HashSet::new();
    for jar in mods {
        for id in jar.ids() {
            match owners.get(id) {
                Some(first) if first.file == jar.file => {}
                Some(first) => {
                    if reported.insert((first.file.as_str(), jar.file.as_str())) {
                        duplicates.push(format!("{} and {} are the same mod ({id}); Fabric loads only one of them", first.file, jar.file));
                    }
                }
                None => {
                    owners.insert(id, jar);
                }
            }
        }
    }
    duplicates
}

/// A mod id some jars require that no jar provides (directly, through `provides`, or bundled inside another), with
/// the names of the mods that need it. Fabric refuses to start then, so this stops a launch it would refuse anyway.
#[derive(Debug, PartialEq)]
pub struct Missing {
    pub id: String,
    pub needed_by: Vec<String>,
}

pub fn missing_dependencies(mods: &[ModJar]) -> Vec<Missing> {
    let present: HashSet<&str> = mods.iter().flat_map(|m| m.ids().chain(m.nested.iter().map(String::as_str))).collect();
    let mut missing: BTreeMap<&str, Vec<String>> = BTreeMap::new();
    for jar in mods {
        for id in jar.depends.iter().filter(|id| !present.contains(id.as_str())) {
            let names = missing.entry(id).or_default();
            if !names.contains(&jar.name) {
                names.push(jar.name.clone());
            }
        }
    }
    missing
        .into_iter()
        .map(|(id, mut needed_by)| {
            needed_by.sort();
            Missing { id: id.to_owned(), needed_by }
        })
        .collect()
}

/// Two mods Fabric won't start together: `declarer`'s `breaks` entry for `id` matches `other`'s version (`breaks`), or
/// its `depends` entry for `id` doesn't (`!breaks`).
#[derive(Clone, Debug, PartialEq)]
pub struct Clash {
    pub declarer: ModJar,
    pub other: ModJar,
    pub id: String,
    pub predicate: Value,
    pub breaks: bool,
}

impl Clash {
    /// Whether `other` itself requires the declarer: then switching the declarer off leaves `other` without it, and the fix
    /// is another version of the declarer (Sodium 0.9.3 rules out Iris 1.11.7, which requires Sodium).
    pub fn other_needs_declarer(&self) -> bool {
        self.breaks && self.declarer.ids().any(|id| self.other.requires.contains_key(id))
    }

    /// What clashes, naming both mods with their versions: "Sodium 0.9.3+mc26.3 doesn't work with Iris 1.11.7+mc26.3 (Sodium
    /// rules out Iris 1.12.0 or older)", "X 1.0 needs Y 2.0 or newer, but Y is 1.5". `files`: the jars' file names too.
    pub fn summary(&self, files: bool) -> String {
        let (d, o) = (&self.declarer, &self.other);
        let named = |m: &ModJar| {
            let version = if m.version.is_empty() { String::new() } else { format!(" {}", m.version) };
            if files {
                format!("{}{version} ({})", m.name, m.file)
            } else {
                format!("{}{version}", m.name)
            }
        };
        if self.breaks {
            let which = if breaks_every_version(&self.predicate) { "any version".to_owned() } else { crate::fabricver::describe(&self.predicate) };
            format!("{} doesn't work with {} ({} rules out {} {which})", named(d), named(o), d.name, o.name)
        } else {
            format!("{} needs {} {}, but this profile has {}", named(d), o.name, crate::fabricver::describe(&self.predicate), named(o))
        }
    }

    /// The clash before a launch, in plain words: both mods (and their files), and what to do.
    pub fn message(&self) -> String {
        let (d, o) = (&self.declarer, &self.other);
        let todo = if self.other_needs_declarer() {
            format!("Press Repair to use the {} version {} is made for, or remove {}.", d.name, o.name, o.name)
        } else if self.breaks {
            "Remove or switch off one of them.".to_owned()
        } else {
            "Press Repair, or update or remove one of them.".to_owned()
        };
        format!("{}, and Minecraft won't start with both. {todo}", self.summary(true))
    }
}

/// What putting `incoming` jars into a mods folder holding `present` would make Fabric refuse: the clashes (`clashes`)
/// that involve an incoming jar. `replaced`: files of `present` that go out as the incoming ones come in (older versions).
/// Clashes already there between mods that stay are not the incoming jars' doing, and aren't counted.
pub fn incoming_clashes(present: &[ModJar], replaced: &[String], incoming: &[ModJar]) -> Vec<Clash> {
    let mut set: Vec<ModJar> = present.iter().filter(|m| !replaced.contains(&m.file) && !incoming.iter().any(|i| i.file == m.file)).cloned().collect();
    set.extend(incoming.iter().cloned());
    let new = |file: &str| incoming.iter().any(|i| i.file == file);
    clashes(&set).into_iter().filter(|c| new(&c.declarer.file) || new(&c.other.file)).collect()
}

/// One jar's `fabric.mod.json` (and the ids bundled in it), as `scan_mods` reads it, under the file name `file`.
pub fn read_mod_jar(path: &Path, file: &str) -> Option<ModJar> {
    read_jar(path, file.to_owned())
}

/// Every pair of present mods Fabric is sure to refuse to start together, by Fabric's own version rules (`fabricver`:
/// semver with `+build` ignored, `<`, `<=`, `>`, `>=`, `=`, `~`, `^`, `x` wildcards, space-separated terms that must all
/// hold). A `breaks` entry clashes when it matches the version of every other jar providing that id (`"*"` matches any),
/// a `depends` entry when it matches none of them. Left to Fabric: a declarer another jar also provides (Fabric may load
/// that one, see `duplicate_mods`), an id also bundled inside a jar (its version isn't read), a missing dependency
/// (`missing_dependencies`), Minecraft, Java and the loader, and any version or predicate Flint can't read.
pub fn clashes(mods: &[ModJar]) -> Vec<Clash> {
    let providers = |id: &str, jar: &ModJar| mods.iter().filter(|o| o.file != jar.file && o.ids().any(|other| other == id)).collect::<Vec<_>>();
    let bundled = |id: &str| mods.iter().any(|m| m.nested.iter().any(|n| n == id));
    let mut out = Vec::new();
    for jar in mods {
        // Fabric may load another jar with this id instead (see `duplicate_mods`), and then this
        // jar's `breaks` and `depends` never apply; only a launch Fabric is sure to refuse is stopped.
        if !providers(&jar.id, jar).is_empty() {
            continue;
        }
        for (id, predicate) in &jar.breaks {
            if jar.ids().any(|own| own == id) {
                continue;
            }
            let others = providers(id, jar);
            let Some(first) = others.first() else { continue };
            let hit = breaks_every_version(predicate) || (!bundled(id) && others.iter().all(|o| crate::fabricver::matches(predicate, &o.version) == Some(true)));
            if hit {
                out.push(Clash { declarer: jar.clone(), other: (*first).clone(), id: id.clone(), predicate: predicate.clone(), breaks: true });
            }
        }
        for (id, predicate) in &jar.requires {
            if BUILT_IN.contains(&id.as_str()) || jar.ids().any(|own| own == id) || bundled(id) {
                continue;
            }
            let others = providers(id, jar);
            let Some(first) = others.first() else { continue };
            if others.iter().all(|o| crate::fabricver::matches(predicate, &o.version) == Some(false)) {
                out.push(Clash { declarer: jar.clone(), other: (*first).clone(), id: id.clone(), predicate: predicate.clone(), breaks: false });
            }
        }
    }
    out
}

/// Mods that can't run together (`clashes`), as messages for the player. Fabric refuses to start then; Flint says so
/// first, naming both mods and what to do, instead of leaving the player with Fabric's error window.
pub fn mod_conflicts(mods: &[ModJar]) -> Vec<String> {
    clashes(mods).iter().map(Clash::message).collect()
}

/// Mods whose older builds crash at start on the Fabric Loader Flint starts (0.19.5 or newer; a pinned older one is
/// raised, `game.rs loader_at_least_runtime`), though their `fabric.mod.json` allows it: (mod id, the first version that
/// runs). Not Enough Crashes before 4.3.0 deobfuscates crash logs with Fabric Loader 0.14's bundled tiny-mappings-parser
/// (`net.fabricmc.mapping.reader.v2.TinyVisitor`), which Loader 0.15 removed, and still declares `fabricloader >=0.12.0`;
/// its mixin into `Main` then throws NoClassDefFoundError before the window opens (QA r21m-119-compat-many-1, Fabulously
/// Optimized 4.0.0-beta.12 for 1.19, NEC 4.1.6+1.19). Read from the jars of every Fabric build on Modrinth since 1.18.2:
/// 4.1.6 to 4.2.1 (1.18.2 to 1.19.3) reference that class; 4.3.0+1.19.3 and every later build (5.0.0+1.19.2 too) don't.
const TOO_OLD_FOR_LOADER: [(&str, &str); 1] = [("notenoughcrashes", "4.3.0")];

/// The jars of `mods` that [TOO_OLD_FOR_LOADER] names as older than the first build that runs. Left out: a mod with
/// another copy present that isn't too old (Fabric may load that one), and a jar whose version Flint can't read.
pub fn too_old_for_loader(mods: &[ModJar]) -> Vec<&ModJar> {
    use crate::fabricver::Version;
    let old = |m: &ModJar| {
        TOO_OLD_FOR_LOADER.iter().any(|(id, first)| m.id == *id && Version::parse(&m.version).zip(Version::parse(first)).is_some_and(|(v, f)| v < f))
    };
    mods.iter().filter(|m| old(m) && mods.iter().filter(|o| o.id == m.id).all(old)).collect()
}

/// [too_old_for_loader] as messages for the player; `loader`: the Fabric Loader line the game starts on ("0.19").
pub fn too_old_messages(mods: &[ModJar], loader: &str) -> Vec<String> {
    too_old_for_loader(mods)
        .into_iter()
        .map(|m| format!("{} {} ({}) is too old for Fabric Loader {loader} (it crashes at start). Update it or turn it off: Repair turns it off.", m.name, m.version, m.file))
        .collect()
}

/// Dynamic FPS's settings file in a profile (`config/`).
const DYNAMIC_FPS_CONFIG: &str = "dynamic_fps.json";

/// Every settings file Flint ever wrote for Dynamic FPS on its own (the player never chose them): before 1.0.5 an unfocused
/// window at 60 FPS; 1.0.5 and 1.0.6 a visible window unlimited; 1.0.7 the same with idle off. Since 1.0.8 Flint writes none:
/// every mod starts with its own defaults unless the player chose otherwise (owner, 1.0.8), as on plain Fabric or any other
/// launcher. Dynamic FPS writes the file itself whenever the player saves a change in its screen, so a file still exactly one
/// of these was never the player's.
pub(crate) fn dynamic_fps_flint_presets() -> [Value; 3] {
    let visible = json!({ "frame_rate_target": -1, "volume_multipliers": {} });
    [
        json!({ "states": { "unfocused": { "frame_rate_target": 60, "volume_multipliers": {} } } }),
        json!({ "states": { "hovered": visible.clone(), "unfocused": visible.clone() } }),
        json!({ "idle": { "timeout": 0 }, "states": { "hovered": visible.clone(), "unfocused": visible } }),
    ]
}

/// Before a launch: gives Dynamic FPS its own defaults back where an earlier Flint wrote its settings file and the player never
/// changed it (the file goes; Dynamic FPS runs on its built-in defaults and writes the file again only when the player saves
/// a change). A file the player's choices are in is never touched. Whether it removed one.
pub fn restore_dynamic_fps_own_defaults(game_dir: &Path) -> bool {
    let path = game_dir.join("config").join(DYNAMIC_FPS_CONFIG);
    read_json_opt::<Value>(&path).is_some_and(|written| dynamic_fps_flint_presets().contains(&written)) && std::fs::remove_file(&path).is_ok()
}

/// Writes a minimal mod jar containing `mod_json` as its `fabric.mod.json`, for tests.
#[cfg(test)]
pub fn test_jar(dir: &Path, name: &str, mod_json: &str) {
    use std::io::Write;
    std::fs::create_dir_all(dir).unwrap();
    let mut zip = zip::ZipWriter::new(std::fs::File::create(dir.join(name)).unwrap());
    zip.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
    zip.write_all(mod_json.as_bytes()).unwrap();
    zip.finish().unwrap();
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Version metadata needing `component` (Mojang's Java runtime) of the given major version.
    fn needs_java(component: &str, major: u64) -> Value {
        json!({ "javaVersion": { "component": component, "majorVersion": major }, "arguments": { "jvm": [], "game": [] } })
    }

    const LEGACY: [&str; 8] = [
        "-XX:+UnlockExperimentalVMOptions",
        "-XX:+UseG1GC",
        "-XX:G1NewSizePercent=20",
        "-XX:G1ReservePercent=20",
        "-XX:MaxGCPauseMillis=50",
        "-XX:G1HeapRegionSize=32M",
        "-XX:+ParallelRefProcEnabled",
        "-XX:+ExplicitGCInvokesConcurrent",
    ];

    #[test]
    fn automatic_optimization_is_on_unless_turned_off() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        assert!(automatic_optimization_enabled(&state), "no settings file");
        write_json(&state.paths.settings(), &json!({ "memoryMb": 4096 })).unwrap();
        assert!(automatic_optimization_enabled(&state), "settings saved before the switch existed");
        write_json(&state.paths.settings(), &json!({ "automaticOptimization": "no" })).unwrap();
        assert!(automatic_optimization_enabled(&state), "a value that isn't a boolean is ignored");
        write_json(&state.paths.settings(), &json!({ "automaticOptimization": false })).unwrap();
        assert!(!automatic_optimization_enabled(&state));
        write_json(&state.paths.settings(), &json!({ "automaticOptimization": true })).unwrap();
        assert!(automatic_optimization_enabled(&state));
    }

    #[test]
    fn sysctl_output_is_read_in_key_order() {
        // An Apple M2 with 16 GB.
        let m2 = parse_sysctl("17179869184\n8\n4\n4\n");
        assert_eq!((m2.memory_mb, m2.logical_cpus, m2.performance_cores, m2.efficiency_cores), (Some(16384), Some(8), Some(4), Some(4)));
        // One kind of core: sysctl leaves the missing perflevel1 out.
        let one_kind = parse_sysctl("8589934592\n4\n4\n");
        assert_eq!((one_kind.memory_mb, one_kind.logical_cpus, one_kind.performance_cores, one_kind.efficiency_cores), (Some(8192), Some(4), Some(4), None));
        let old_macos = parse_sysctl("8589934592\n4\n");
        assert_eq!((old_macos.performance_cores, old_macos.efficiency_cores), (None, None));
        let garbage = parse_sysctl("sysctl: unknown oid\n\n");
        assert_eq!(garbage, HardwareInfo::default());
        assert_eq!(parse_sysctl(""), HardwareInfo::default());
        assert_eq!(parse_sysctl("0\n0\n").logical_cpus, None, "zero isn't a real count");
    }

    #[test]
    fn detected_hardware_names_this_system() {
        let info = hardware();
        assert_eq!(info.os, std::env::consts::OS);
        assert_eq!(info.arch, std::env::consts::ARCH);
        assert!(info.logical_cpus.is_some_and(|n| n > 0));
        assert!(std::ptr::eq(info, hardware()), "detected once per run");
    }

    #[test]
    fn compact_headers_need_automatic_optimization_and_java_25() {
        let mac = HardwareInfo { memory_mb: Some(16384), logical_cpus: Some(8), performance_cores: Some(4), efficiency_cores: Some(4), arch: "aarch64".into(), os: "macos".into() };
        let java_25 = needs_java("java-runtime-epsilon", 25);
        let java_21 = needs_java("java-runtime-delta", 21);
        let java_8 = json!({ "javaVersion": { "component": "jre-legacy", "majorVersion": 8 }, "minecraftArguments": "--username ${auth_player_name}" });
        let no_java = json!({ "arguments": { "jvm": [], "game": [] } });
        // Hardware plays no part yet.
        for hardware in [mac, HardwareInfo::default()] {
            assert_eq!(choose_policy(true, &hardware, &java_25), JvmPolicy::CompactHeaders, "26.x");
            assert_eq!(choose_policy(true, &hardware, &needs_java("future-runtime", 26)), JvmPolicy::CompactHeaders, "a later Java");
            assert_eq!(choose_policy(true, &hardware, &java_21), JvmPolicy::Legacy, "1.21.11: Java 21 refuses the flag");
            assert_eq!(choose_policy(true, &hardware, &java_8), JvmPolicy::Legacy, "1.8.9");
            assert_eq!(choose_policy(true, &hardware, &no_java), JvmPolicy::Legacy, "no Java version in the metadata");
            assert_eq!(choose_policy(true, &hardware, &json!({ "javaVersion": { "majorVersion": "25" } })), JvmPolicy::Legacy, "not a number");
            for version in [&java_25, &java_21, &java_8, &no_java] {
                assert_eq!(choose_policy(false, &hardware, version), JvmPolicy::Legacy, "switched off: as Flint 0.4.0");
            }
        }
    }

    #[test]
    fn legacy_tuning_is_flint_0_4_0s_g1_set() {
        assert_eq!(tuning_args(JvmPolicy::Legacy), LEGACY);
        let unlock = LEGACY.iter().position(|a| *a == "-XX:+UnlockExperimentalVMOptions").unwrap();
        let experimental = LEGACY.iter().position(|a| a.starts_with("-XX:G1NewSizePercent")).unwrap();
        assert!(unlock < experimental, "experimental options must be unlocked first");
    }

    #[test]
    fn compact_headers_add_one_flag_to_the_g1_set() {
        let args = tuning_args(JvmPolicy::CompactHeaders);
        assert_eq!(args[..LEGACY.len()], LEGACY);
        assert_eq!(args[LEGACY.len()..], ["-XX:+UseCompactObjectHeaders"]);
    }

    #[test]
    fn compact_headers_follow_the_java_actually_started() {
        let hardware = HardwareInfo::default();
        // 1.21.x on Flint's Java 25 gets them; its own Java 21 (or an unknown custom Java) doesn't.
        assert_eq!(choose_policy_for_java(true, &hardware, Some(25)), JvmPolicy::CompactHeaders);
        assert_eq!(choose_policy_for_java(true, &hardware, Some(21)), JvmPolicy::Legacy);
        assert_eq!(choose_policy_for_java(false, &hardware, Some(25)), JvmPolicy::Legacy, "Automatic Optimization off");
        assert_eq!(policy_for_java(JvmPolicy::CompactHeaders, Some(21)), JvmPolicy::Legacy, "Java 21 would refuse the flag");
        assert_eq!(policy_for_java(JvmPolicy::CompactHeaders, None), JvmPolicy::Legacy);
        assert_eq!(policy_for_java(JvmPolicy::CompactHeaders, Some(25)), JvmPolicy::CompactHeaders);
        assert_eq!(policy_for_java(JvmPolicy::Legacy, Some(25)), JvmPolicy::Legacy);
    }

    #[test]
    fn java_24_and_newer_gets_its_native_and_unsafe_options_once() {
        assert!(modern_java_args(Some(21), &[]).is_empty(), "Java 21 doesn't know the Unsafe option");
        assert!(modern_java_args(None, &[]).is_empty());
        assert_eq!(modern_java_args(Some(25), &[]), ["--enable-native-access=ALL-UNNAMED", "--sun-misc-unsafe-memory-access=allow"]);
        let from_26_x = ["-Xmx4G".to_owned(), "--enable-native-access=ALL-UNNAMED".to_owned()];
        assert_eq!(modern_java_args(Some(25), &from_26_x), ["--sun-misc-unsafe-memory-access=allow"], "26.x passes the first itself");
        let player = ["--sun-misc-unsafe-memory-access=warn".to_owned()];
        assert_eq!(modern_java_args(Some(25), &player), ["--enable-native-access=ALL-UNNAMED"], "the player's own choice stands");
    }

    #[test]
    fn the_heap_flag_is_flints_maximum() {
        assert_eq!(heap_args(4096), ["-Xmx4096M"], "as Flint 0.4.0");
        assert_eq!(heap_args(1024), ["-Xmx1024M"]);
    }

    fn fabric_26_3() -> Profile {
        Profile { id: "aaaaaaaaaaaa".into(), name: "Test".into(), game_version: "26.3".into(), loader: "fabric".into(), ..Default::default() }
    }

    #[test]
    fn the_players_theme_goes_to_the_game() {
        for theme in THEMES {
            assert_eq!(ui_theme(&json!({ "theme": theme })), theme);
        }
        assert_eq!(ui_theme(&json!({ "theme": "frost" })), "icecream", "older names, as the app reads them");
        assert_eq!(ui_theme(&json!({ "theme": "obsidian" })), "icecream", "Obsidian was remade as Ice Cream");
        assert_eq!(ui_theme(&json!({ "theme": "raspberry" })), "raspberry", "Raspberry (1.0.9) goes to the game");
        assert_eq!(ui_theme(&json!({ "theme": "plaid" })), "ember");
        assert_eq!(ui_theme(&json!({})), "ember", "the default");
        let config = with_ui_theme(json!({ "schema": 1 }), &json!({ "theme": "dusk" }));
        assert_eq!(config, json!({ "schema": 1, "ui": { "theme": "dusk", "font": "minecraft", "look": looks(&[]) } }), "no font picked: Minecraft's, as before 1.0.5");
    }

    #[test]
    fn the_players_font_goes_to_the_game() {
        assert_eq!(ui_font(&json!({ "fontChosen": true, "font": "minecraft", "fontVersion": 2 })), "minecraft");
        assert_eq!(ui_font(&json!({ "fontChosen": true, "font": "default", "fontVersion": 2 })), "default");
        assert_eq!(ui_font(&json!({})), "minecraft", "never picked: the menus keep Minecraft's font, as before 1.0.5");
        assert_eq!(ui_font(&json!({ "font": "default", "fontVersion": 2 })), "minecraft", "the launcher default alone does not change the game");
        assert_eq!(ui_font(&json!({ "fontChosen": true, "font": "pixel" })), "minecraft", "the older name, as the app reads it");
        assert_eq!(ui_font(&json!({ "fontChosen": true, "font": "minecraft" })), "default", "before fontVersion 2 only pixel was Minecraft's");
        assert_eq!(ui_font(&json!({ "fontChosen": true, "font": "comic", "fontVersion": 2 })), "default");
        assert_eq!(ui_font(&json!({ "fontChosen": true, "font": "grotesk", "fontVersion": 2 })), "grotesk", "the Space Grotesk setting reaches the game");
        assert_eq!(ui_font(&json!({ "font": "grotesk", "fontVersion": 2 })), "minecraft", "Space Grotesk not picked yet keeps Minecraft's font");
        assert_eq!(ui_font(&json!({ "fontChosen": true, "font": "grotesk" })), "default", "Space Grotesk is a fontVersion-2 setting only");
        assert_eq!(ui_font(&json!({ "fontChosen": true, "font": "sora", "fontVersion": 2 })), "default", "Sora (retired in 1.0.9) falls back to Flint's own");
        assert_eq!(ui_font(&json!({ "fontChosen": true, "font": "gothic", "fontVersion": 2 })), "default", "Gothic (retired in 1.0.8) falls back to Flint's own");
        let config = with_ui_theme(json!({}), &json!({ "theme": "moss", "font": "minecraft", "fontVersion": 2 }));
        assert_eq!((&config["ui"]["theme"], &config["ui"]["font"]), (&json!("moss"), &json!("minecraft")));
        let grotesk = with_ui_theme(json!({}), &json!({ "fontChosen": true, "theme": "dusk", "font": "grotesk", "fontVersion": 2 }));
        assert_eq!((&grotesk["ui"]["theme"], &grotesk["ui"]["font"]), (&json!("dusk"), &json!("grotesk")));
    }

    /// The game's `ui.look`: every part in LOOK_PARTS "new", except those given.
    fn looks(picks: &[(&str, &str)]) -> Value {
        let mut out = serde_json::Map::new();
        for part in LOOK_PARTS {
            let value = picks.iter().find(|(p, _)| p == part).map_or("new", |(_, v)| *v);
            out.insert((*part).into(), json!(value));
        }
        Value::Object(out)
    }

    #[test]
    fn the_players_look_picks_go_to_the_game() {
        assert_eq!(ui_look(&json!({})), looks(&[]), "never picked: the New UI everywhere");
        let picked = json!({ "look": { "rshift": "old", "pause": "old", "title": "sideways" } });
        assert_eq!(ui_look(&picked), looks(&[("rshift", "old"), ("pause", "old")]), "anything but old is the New UI");
        let winter = json!({ "look": { "background": "winter", "title": "winter" } });
        assert_eq!(ui_look(&winter), looks(&[("background", "winter")]), "winter is a background choice only");
        let config = with_ui_theme(json!({}), &json!({ "theme": "moss", "look": { "background": "old" } }));
        assert_eq!(config["ui"]["look"], looks(&[("background", "old")]));
    }

    #[test]
    fn the_players_look_goes_to_the_game_part_by_part() {
        let all_new = json!({ "rshift": "new", "title": "new", "background": "new", "pause": "new", "font": "new", "logo": "new", "toasts": "new", "cosmetics": "new" });
        assert_eq!(ui_look(&json!({})), all_new, "never picked: the New UI everywhere");
        assert_eq!(ui_look(&json!({ "look": "old" })), all_new, "a look that is not an object is the New UI");
        assert_eq!(ui_look(&json!({ "look": null })), all_new);
        assert_eq!(
            ui_look(&json!({ "look": { "rshift": "old", "title": "OLD", "background": true, "pause": "new", "font": "old", "hud": "old" } })),
            json!({ "rshift": "old", "title": "new", "background": "new", "pause": "new", "font": "old", "logo": "new", "toasts": "new", "cosmetics": "new" }),
            "only an exact \"old\" is the Old UI; unknown parts are not passed on"
        );
        let all_old = json!({ "look": { "rshift": "old", "title": "old", "background": "old", "pause": "old", "font": "old", "logo": "old", "toasts": "old", "cosmetics": "old" } });
        assert_eq!(ui_look(&all_old), all_old["look"]);
        assert_eq!(ui_look(&json!({ "look": { "background": "winter" } }))["background"], "winter", "the winter title background");
        assert_eq!(ui_look(&json!({ "look": { "rshift": "winter", "pause": "winter" } })), all_new, "winter is the title background's choice only");
        assert_eq!(LOOK_PARTS, &["rshift", "title", "background", "pause", "font", "logo", "toasts", "cosmetics"], "the game's LookChoice.Part keys; the app's lib/look.ts lists all but cosmetics (New UI only)");
        // The launch config carries it beside the theme and font, as the game's LookChoice.parse reads it.
        let config = with_ui_theme(json!({ "schema": 1 }), &json!({ "theme": "moss", "look": { "pause": "old" } }));
        assert_eq!(config["ui"]["look"]["pause"], "old");
        assert_eq!(config["ui"]["look"]["rshift"], "new");
        assert_eq!(config["ui"]["theme"], "moss");
    }

    #[test]
    fn the_runtime_config_records_the_launch() {
        let hardware = HardwareInfo { memory_mb: Some(16384), logical_cpus: Some(8), performance_cores: Some(4), efficiency_cores: Some(4), arch: "aarch64".into(), os: "macos".into() };
        let tuning = LaunchTuning { automatic: true, policy: JvmPolicy::Legacy, heap_max_mb: 4096 };
        let config = runtime_config(&fabric_26_3(), &tuning, &hardware, false);
        assert_eq!(
            config,
            json!({
                "schema": 1,
                "writtenBy": format!("Flint {}", env!("CARGO_PKG_VERSION")),
                "automaticOptimization": true,
                "profile": { "gameVersion": "26.3", "loader": "fabric" },
                "hardware": { "memoryMb": 16384, "logicalCpus": 8, "performanceCores": 4, "efficiencyCores": 4, "arch": "aarch64", "os": "macos" },
                "jvm": { "policy": "legacy", "heapMaxMb": 4096 },
                "modules": {},
                "dev": { "frameStatsLog": false },
            })
        );
        let compact = runtime_config(&fabric_26_3(), &LaunchTuning { automatic: true, policy: JvmPolicy::CompactHeaders, heap_max_mb: 4096 }, &hardware, false);
        assert_eq!(compact["jvm"], json!({ "policy": "compactHeaders", "heapMaxMb": 4096 }));
        let off = runtime_config(&fabric_26_3(), &LaunchTuning { automatic: false, policy: JvmPolicy::Legacy, heap_max_mb: 2048 }, &HardwareInfo::default(), true);
        assert_eq!(off["automaticOptimization"], false);
        assert_eq!(off["jvm"], json!({ "policy": "legacy", "heapMaxMb": 2048 }));
        assert_eq!(off["hardware"]["performanceCores"], Value::Null, "unknown values are written as null");
        assert_eq!(off["dev"]["frameStatsLog"], true);
    }

    #[test]
    fn the_runtime_config_is_written_and_removed() {
        let dir = TestDir::new();
        let path = dir.0.join("config").join(CONFIG_FILE);
        let config = json!({ "schema": 1, "automaticOptimization": false });
        sync_runtime_config(&dir.0, Some(&config)).unwrap();
        assert_eq!(read_json_opt::<Value>(&path), Some(config));
        assert!(!dir.0.join("config").join(format!("{CONFIG_FILE}.tmp")).exists(), "written atomically");
        std::fs::write(dir.0.join("config/flintclient.json"), "{}").unwrap();
        sync_runtime_config(&dir.0, None).unwrap();
        assert!(!path.exists());
        assert!(dir.0.join("config/flintclient.json").exists(), "the runtime's own config is left alone");
        sync_runtime_config(&dir.0, None).unwrap();

        // A `config` that can't hold the file doesn't stop the launch.
        let blocked = TestDir::new();
        std::fs::write(blocked.0.join("config"), b"not a folder").unwrap();
        assert!(sync_runtime_config(&blocked.0, Some(&json!({ "schema": 1 }))).is_ok());
    }

    #[test]
    fn mods_are_read_from_their_fabric_mod_json() {
        let dir = TestDir::new();
        test_jar(&dir.0, "sodium-a.jar", r#"{"schemaVersion":1,"id":"sodium","version":"0.9.2+mc26.3","provides":["indium"],"breaks":{"embeddium":"*","iris":"<=1.11.2"}}"#);
        test_jar(&dir.0, "lithium-a.jar", "\u{feff}{\"id\":\"lithium\",\"version\":\"0.26.2\"}");
        let mods = scan_mods(&dir.0);
        assert_eq!(mods.iter().map(|m| m.file.as_str()).collect::<Vec<_>>(), ["lithium-a.jar", "sodium-a.jar"], "sorted by file name");
        assert_eq!(mods[0].id, "lithium", "a byte-order mark is tolerated");
        let sodium = &mods[1];
        assert_eq!((sodium.id.as_str(), sodium.version.as_str()), ("sodium", "0.9.2+mc26.3"));
        assert_eq!(sodium.provides, ["indium"]);
        assert_eq!(sodium.breaks["embeddium"], "*");
        assert_eq!(sodium.breaks["iris"], "<=1.11.2");
        assert_eq!(mod_ids(&mods), ["sodium", "indium", "lithium"].map(str::to_owned).into_iter().collect::<HashSet<_>>());
    }

    #[test]
    fn a_jar_is_read_again_once_it_changed() {
        use std::io::Write;
        let dir = TestDir::new();
        // Stored, not compressed, so the id can be changed in place below.
        let mut zip = zip::ZipWriter::new(std::fs::File::create(dir.0.join("a.jar")).unwrap());
        zip.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Stored)).unwrap();
        zip.write_all(br#"{"id":"first","version":"1"}"#).unwrap();
        zip.finish().unwrap();
        assert_eq!(scan_mods(&dir.0)[0].id, "first");
        // Kept: the same jar isn't opened again (proved by damaging it with its stamp unchanged).
        let path = dir.0.join("a.jar");
        let stamp = std::fs::metadata(&path).unwrap().modified().unwrap();
        let mut bytes = std::fs::read(&path).unwrap();
        let at = bytes.windows(5).position(|w| w == b"first").unwrap();
        bytes[at..at + 5].copy_from_slice(b"FIRST");
        std::fs::write(&path, &bytes).unwrap();
        std::fs::File::options().write(true).open(&path).unwrap().set_modified(stamp).unwrap();
        assert_eq!(scan_mods(&dir.0)[0].id, "first");
        // Replaced (another size or time): read again.
        test_jar(&dir.0, "a.jar", r#"{"id":"second","version":"22"}"#);
        assert_eq!(scan_mods(&dir.0)[0].id, "second");
        std::fs::remove_file(&path).unwrap();
        assert!(scan_mods(&dir.0).is_empty());
    }

    /// Forgets this folder's scans in memory, as a new run of Flint starts.
    fn new_run(dir: &Path) {
        SCAN_LOADED.lock().unwrap().remove(dir);
        SCANNED.lock().unwrap().retain(|path, _| !path.starts_with(dir));
    }

    #[test]
    fn the_next_run_of_flint_reads_only_jars_that_changed() {
        use std::io::Write;
        let dir = TestDir::new();
        let mut zip = zip::ZipWriter::new(std::fs::File::create(dir.0.join("a.jar")).unwrap());
        zip.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Stored)).unwrap();
        zip.write_all(br#"{"id":"first","version":"1"}"#).unwrap();
        zip.finish().unwrap();
        test_jar(&dir.0, "b.jar", r#"{"id":"other","version":"1"}"#);
        assert_eq!(scan_mods(&dir.0).len(), 2);
        assert!(dir.0.join(SCAN_RECORD).is_file(), "what the scan found is kept for the next run");
        // A new run: the record stands in for the jar while its stamp is the same (proved by damaging it, stamp unchanged).
        new_run(&dir.0);
        let path = dir.0.join("a.jar");
        let stamp = std::fs::metadata(&path).unwrap().modified().unwrap();
        let mut bytes = std::fs::read(&path).unwrap();
        let at = bytes.windows(5).position(|w| w == b"first").unwrap();
        bytes[at..at + 5].copy_from_slice(b"FIRST");
        std::fs::write(&path, &bytes).unwrap();
        std::fs::File::options().write(true).open(&path).unwrap().set_modified(stamp).unwrap();
        let mods = scan_mods(&dir.0);
        assert_eq!(mods.iter().map(|m| m.id.as_str()).collect::<Vec<_>>(), ["first", "other"]);
        // Changed since the record: read again, in the next run too.
        test_jar(&dir.0, "a.jar", r#"{"id":"second","version":"22"}"#);
        new_run(&dir.0);
        assert_eq!(scan_mods(&dir.0)[0].id, "second");
        new_run(&dir.0);
        assert_eq!(scan_mods(&dir.0)[0].id, "second", "the record learned the new jar");
        // A record written by another Flint version is not trusted.
        let mut record: ScanRecord = read_json_opt(&dir.0.join(SCAN_RECORD)).unwrap();
        // ("1.0.5" alone: a 1.0.5 build that didn't read `depends.java` yet.)
        assert_eq!(record.flint, SCAN_FORMAT);
        record.flint = env!("CARGO_PKG_VERSION").into();
        for jar in &mut record.jars {
            if let Some(found) = &mut jar.3 {
                found.id = "stale".into();
            }
        }
        write_json(&dir.0.join(SCAN_RECORD), &record).unwrap();
        new_run(&dir.0);
        assert!(scan_mods(&dir.0).iter().all(|m| m.id != "stale"));
        // A removed jar leaves the record too.
        std::fs::remove_file(dir.0.join("b.jar")).unwrap();
        new_run(&dir.0);
        assert_eq!(scan_mods(&dir.0).len(), 1);
        assert_eq!(read_json_opt::<ScanRecord>(&dir.0.join(SCAN_RECORD)).unwrap().jars.len(), 1);
    }

    #[test]
    fn the_default_cleaner_is_g1_on_every_computer_and_a_choice_is_kept() {
        use MemoryCleaner::{Official, Smooth};
        let default = |version: &str, java: Option<u64>, heap: u64| cleaner_for_launch(None, version, java, heap).0;
        // Never picked: G1 on every line, whatever the heap (1.0.7's ZGC default stalled the render thread, QA 1.21.11).
        for version in ["1.21.1", "1.21.10", "1.21.11", "26.4", "26.3", "26.1.2", "1.19.2", "1.19", "1.8.9", "1.20.6"] {
            for heap in [2048, 4096, 8192] {
                assert_eq!(default(version, Some(21), heap), Official, "{version} {heap}");
            }
        }
        assert_eq!(default("1.21.11", Some(25), 16384), Official);
        // The player's own choice is kept.
        assert_eq!(cleaner_for_launch(Some(Official), "1.21.11", Some(21), 4096).0, Official);
        assert_eq!(cleaner_for_launch(Some(Smooth), "1.21.11", Some(21), 4096).0, Smooth, "Smooth chosen: as before");
        assert_eq!(cleaner_for_launch(Some(Smooth), "1.21.11", Some(21), 2048).0, Official, "…still with 4 GB set");
        assert_eq!(cleaner_for_launch(Some(Smooth), "1.21.11", Some(20), 4096).0, Official, "…and Java 21");
        assert_eq!(cleaner_for_launch(Some(Smooth), "1.19.2", Some(17), 4096).0, Official);
        // The launch log says which and why.
        assert_eq!(cleaner_for_launch(None, "1.21.11", Some(21), 4096).1, "G1 (default)");
        assert_eq!(cleaner_for_launch(None, "26.4", Some(25), 4096).1, "the version's own (not Minecraft 1.21.x)");
        assert_eq!(cleaner_for_launch(Some(Official), "1.21.11", Some(21), 4096).1, "G1 (the player's choice)");
        assert_eq!(cleaner_for_launch(Some(Smooth), "1.21.11", Some(21), 4096).1, "ZGC (the player's choice)");
    }

    #[test]
    fn a_picked_cleaner_is_told_apart_from_the_stored_default() {
        // Flint's settings file stores memoryCleaner even when the player never touched it: only the mark makes it a choice.
        assert_eq!(chosen_cleaner(&json!({})), None);
        assert_eq!(chosen_cleaner(&json!({ "memoryCleaner": "official" })), None);
        assert_eq!(chosen_cleaner(&json!({ "memoryCleaner": "official", "memoryCleanerChosen": true })), Some(MemoryCleaner::Official));
        assert_eq!(chosen_cleaner(&json!({ "memoryCleaner": "smooth", "memoryCleanerChosen": true })), Some(MemoryCleaner::Smooth));
        assert_eq!(chosen_cleaner(&json!({ "memoryCleaner": "smooth", "memoryCleanerChosen": false })), None);
    }

    #[test]
    fn dynamic_fps_starts_with_its_own_defaults_and_keeps_the_players_choices() {
        let dir = TestDir::new();
        let config = dir.0.join("config").join(DYNAMIC_FPS_CONFIG);
        // No file: nothing is written (Dynamic FPS runs on its own defaults).
        assert!(!restore_dynamic_fps_own_defaults(&dir.0));
        assert!(!config.exists());
        std::fs::create_dir_all(config.parent().unwrap()).unwrap();
        // What every earlier Flint wrote, never changed since (pretty, as Flint wrote it, or compact): removed, so Dynamic FPS
        // is back on its own defaults (hovered 60 FPS, unfocused 1 FPS, idle and battery rules), as in any other launcher.
        let visible = json!({ "frame_rate_target": -1, "volume_multipliers": {} });
        let v106 = serde_json::to_vec_pretty(&json!({ "states": { "hovered": visible, "unfocused": visible } })).unwrap();
        let v107 = serde_json::to_vec_pretty(&json!({ "idle": { "timeout": 0 }, "states": { "hovered": visible, "unfocused": visible } })).unwrap();
        for old in [
            &br#"{"states":{"unfocused":{"frame_rate_target":60,"volume_multipliers":{}}}}"#[..],
            &v106[..],
            &v107[..],
            br#"{"states":{"unfocused":{"frame_rate_target":-1,"volume_multipliers":{}},"hovered":{"volume_multipliers":{},"frame_rate_target":-1}}}"#,
        ] {
            std::fs::write(&config, old).unwrap();
            assert!(restore_dynamic_fps_own_defaults(&dir.0));
            assert!(!config.exists());
        }
        // The player's own settings (Dynamic FPS writes the file when they change one) are never touched.
        for own in [
            &br#"{"states":{"unfocused":{"frame_rate_target":1}}}"#[..],
            br#"{"states":{"unfocused":{"frame_rate_target":60}}}"#,
            br#"{"idle":{"timeout":300},"states":{"hovered":{"frame_rate_target":-1,"volume_multipliers":{}},"unfocused":{"frame_rate_target":-1,"volume_multipliers":{}}}}"#,
            br#"{"states":{"hovered":{"frame_rate_target":-1,"volume_multipliers":{}},"unfocused":{"frame_rate_target":30,"volume_multipliers":{}}}}"#,
            b"not json",
        ] {
            std::fs::write(&config, own).unwrap();
            assert!(!restore_dynamic_fps_own_defaults(&dir.0));
            assert_eq!(std::fs::read(&config).unwrap(), own);
        }
    }

    #[test]
    fn many_jars_read_at_once_come_back_whole_and_in_order() {
        let dir = TestDir::new();
        for i in 0..40 {
            test_jar(&dir.0, &format!("mod-{i:02}.jar"), &format!(r#"{{"id":"mod{i}","version":"{i}","depends":{{"dep{i}":"*"}}}}"#));
        }
        // Unreadable ones among them are left out, wherever they fall.
        std::fs::write(dir.0.join("mod-05x.jar"), b"not a zip").unwrap();
        let ids = |mods: Vec<ModJar>| mods.into_iter().map(|m| (m.file, m.id, m.depends)).collect::<Vec<_>>();
        let want: Vec<_> = (0..40).map(|i| (format!("mod-{i:02}.jar"), format!("mod{i}"), vec![format!("dep{i}")])).collect();
        assert_eq!(ids(scan_mods(&dir.0)), want);
        // Again from memory, and with one jar changed among the remembered ones.
        assert_eq!(ids(scan_mods(&dir.0)), want);
        test_jar(&dir.0, "mod-17.jar", r#"{"id":"changed","version":"2"}"#);
        let mut changed = want.clone();
        changed[17] = ("mod-17.jar".into(), "changed".into(), Vec::new());
        assert_eq!(ids(scan_mods(&dir.0)), changed);
        // One jar to read takes no other thread; none at all reads nothing.
        assert_eq!(read_jars(&[]).len(), 0);
        let one = dir.0.join("mod-03.jar");
        assert_eq!(read_jars(&[(one.as_path(), "mod-03.jar")])[0].as_ref().map(|m| m.id.as_str()), Some("mod3"));
    }

    #[test]
    fn only_jars_fabric_would_load_are_scanned() {
        let dir = TestDir::new();
        let json = |id: &str| format!(r#"{{"id":"{id}","version":"1"}}"#);
        test_jar(&dir.0, "on.jar", &json("on"));
        test_jar(&dir.0, "off.jar.disabled", &json("off"));
        test_jar(&dir.0, ".hidden.jar", &json("hidden"));
        test_jar(&dir.0, "Upper.JAR", &json("upper"));
        test_jar(&dir.0.join(".flint-replaced"), "old.jar", &json("old"));
        test_jar(&dir.0.join("sub"), "nested.jar", &json("nested"));
        test_jar(&dir.0, "server.jar", r#"{"id":"server","version":"1","environment":"server"}"#);
        test_jar(&dir.0, "client.jar", r#"{"id":"client","version":"1","environment":"client"}"#);
        // Broken or foreign jars are skipped, not errors.
        std::fs::write(dir.0.join("random-bytes.jar"), b"not a zip at all").unwrap();
        test_jar(&dir.0, "no-id.jar", r#"{"version":"1"}"#);
        test_jar(&dir.0, "bad-json.jar", r#"{"id": "#);
        test_jar(&dir.0, "huge.jar", &format!(r#"{{"id":"huge","pad":"{}"}}"#, "x".repeat(MAX_MOD_JSON as usize)));
        let mut quilt = zip::ZipWriter::new(std::fs::File::create(dir.0.join("quilt.jar")).unwrap());
        quilt.start_file("quilt.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
        quilt.finish().unwrap();
        std::fs::create_dir_all(dir.0.join("folder.jar")).unwrap();
        let ids: Vec<String> = scan_mods(&dir.0).into_iter().map(|m| m.id).collect();
        assert_eq!(ids, ["client", "on"]);
        assert!(scan_mods(&dir.0.join("missing")).is_empty());
    }

    fn jar(file: &str, id: &str, provides: &[&str], breaks: Value) -> ModJar {
        ModJar {
            file: file.into(),
            id: id.into(),
            name: id.into(),
            version: "1.0".into(),
            provides: provides.iter().map(|p| p.to_string()).collect(),
            breaks: breaks.as_object().map(|o| o.iter().map(|(k, v)| (k.clone(), v.clone())).collect()).unwrap_or_default(),
            ..Default::default()
        }
    }

    #[test]
    fn only_jars_built_for_the_profiles_version_count_as_present() {
        let built_for = |minecraft: Value| ModJar { minecraft, ..jar("sodium.jar", "sodium", &[], json!({})) };
        for fits in [json!("26.3"), json!("~26.3"), json!(">=26.3"), json!("26.3.x"), json!(["1.21.11", "~26.3"]), json!("26.3-beta.1")] {
            assert!(declares_minecraft(&built_for(fits.clone()), "26.3"), "{fits}");
        }
        // Another version, an open range or no statement: Flint installs its own copy as 0.4.0 did.
        for other in [json!("~26.1"), json!(">=26.1"), json!("*"), json!("26.30"), Value::Null, json!(5)] {
            assert!(!declares_minecraft(&built_for(other.clone()), "26.3"), "{other}");
        }
        let mods = [built_for(json!("~26.1")), ModJar { file: "lithium.jar".into(), ..built_for(json!("~26.3")) }.with_id("lithium")];
        assert_eq!(mod_ids_for(&mods, "26.3"), ["lithium".to_owned()].into());
    }

    /// A jar with `mod_json` and, inside it, bundled jars (each a `fabric.mod.json`), as Fabric API ships its modules.
    fn bundle(dir: &Path, name: &str, mod_json: &str, inner: &[(&str, &str)]) {
        use std::io::Write;
        std::fs::create_dir_all(dir).unwrap();
        let mut zip = zip::ZipWriter::new(std::fs::File::create(dir.join(name)).unwrap());
        zip.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
        zip.write_all(mod_json.as_bytes()).unwrap();
        for (file, json) in inner {
            let mut bytes = Vec::new();
            let mut nested = zip::ZipWriter::new(std::io::Cursor::new(&mut bytes));
            nested.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
            nested.write_all(json.as_bytes()).unwrap();
            nested.finish().unwrap();
            zip.start_file(*file, zip::write::SimpleFileOptions::default()).unwrap();
            zip.write_all(&bytes).unwrap();
        }
        zip.finish().unwrap();
    }

    #[test]
    fn a_missing_requirement_is_named_and_bundled_mods_count_as_present() {
        let dir = TestDir::new();
        let mods = dir.0.join("mods");
        test_jar(&mods, "apple.jar", r#"{"id":"appleskin","name":"AppleSkin","depends":{"fabric-api":"*","minecraft":"~26.3","fabricloader":">=0.16","java":">=21"}}"#);
        test_jar(&mods, "map.jar", r#"{"id":"minimap","name":"Minimap","depends":{"fabric-resource-loader-v0":"*","cloth-config2":"*"}}"#);
        let missing = missing_dependencies(&scan_mods(&mods));
        let ids: Vec<&str> = missing.iter().map(|m| m.id.as_str()).collect();
        assert_eq!(ids, ["cloth-config2", "fabric-api", "fabric-resource-loader-v0"], "Fabric Loader's own ids never count as missing");
        assert_eq!(missing[1].needed_by, ["AppleSkin"]);
        // Fabric API provides its modules as bundled jars, and Cloth Config its old id through `provides`.
        bundle(&mods, "fabric-api.jar", r#"{"id":"fabric-api","provides":["fabric"],"jars":[{"file":"META-INF/jars/loader.jar"}]}"#, &[("META-INF/jars/loader.jar", r#"{"id":"fabric-resource-loader-v0"}"#)]);
        test_jar(&mods, "cloth.jar", r#"{"id":"cloth-config","provides":["cloth-config2"]}"#);
        assert_eq!(missing_dependencies(&scan_mods(&mods)), []);
        // A switched-off library is missing too: Fabric doesn't load `.disabled` files.
        std::fs::rename(mods.join("cloth.jar"), mods.join("cloth.jar.disabled")).unwrap();
        assert_eq!(missing_dependencies(&scan_mods(&mods)).iter().map(|m| m.id.as_str()).collect::<Vec<_>>(), ["cloth-config2"]);
    }

    /// Reads real mods folders named in FLINT_MODS_DIRS (separated by ';'), read only: what each would be missing.
    #[test]
    #[ignore]
    fn real_mods_folders() {
        for dir in std::env::var("FLINT_MODS_DIRS").unwrap_or_default().split(';').filter(|d| !d.is_empty()) {
            let jars = scan_mods(Path::new(dir));
            let missing = missing_dependencies(&jars);
            println!("{dir}: {} mods, missing {:?}", jars.len(), missing.iter().map(|m| (m.id.as_str(), m.needed_by.len())).collect::<Vec<_>>());
        }
    }

    impl ModJar {
        fn with_id(mut self, id: &str) -> Self {
            self.id = id.into();
            self
        }
    }

    #[test]
    fn module_switches_set_by_hand_survive_the_next_launch() {
        let dir = TestDir::new();
        let path = dir.0.join("config").join(CONFIG_FILE);
        write_json(&path, &json!({ "schema": 1, "modules": { "atlasBatching": false, "junk": "yes" } })).unwrap();
        sync_runtime_config(&dir.0, Some(&json!({ "schema": 1, "modules": {} }))).unwrap();
        let written: Value = read_json_opt(&path).unwrap();
        assert_eq!(written["modules"], json!({ "atlasBatching": false }), "booleans are kept, anything else is dropped");

        // Developer flags turned on by hand stay on; the launcher's own values are kept otherwise.
        write_json(&path, &json!({ "schema": 1, "modules": {}, "dev": { "fontTiming": true, "gpuResources": false } })).unwrap();
        sync_runtime_config(&dir.0, Some(&json!({ "schema": 1, "modules": {}, "dev": { "frameStatsLog": false } }))).unwrap();
        let written: Value = read_json_opt(&path).unwrap();
        assert_eq!(written["dev"], json!({ "frameStatsLog": false, "fontTiming": true }));
    }

    #[test]
    fn duplicate_mod_ids_are_reported_with_both_files() {
        let fine = [jar("sodium.jar", "sodium", &["indium"], json!({})), jar("lithium.jar", "lithium", &["lithium"], json!({})), jar("multi.jar", "multi", &["alias", "alias"], json!({}))];
        assert!(duplicate_mods(&fine).is_empty(), "providing your own id (or one id twice) is not a duplicate");

        let twice = [jar("sodium-0.9.1.jar", "sodium", &[], json!({})), jar("sodium-0.9.2.jar", "sodium", &[], json!({}))];
        let duplicates = duplicate_mods(&twice);
        assert_eq!(duplicates.len(), 1);
        assert!(duplicates[0].contains("sodium-0.9.1.jar") && duplicates[0].contains("sodium-0.9.2.jar") && duplicates[0].contains("(sodium)"), "{}", duplicates[0]);
        assert!(mod_conflicts(&twice).is_empty(), "Fabric loads one copy, so this doesn't stop a launch");

        let provided = [jar("indium.jar", "indium", &[], json!({})), jar("sodium.jar", "sodium", &["indium"], json!({}))];
        let duplicates = duplicate_mods(&provided);
        assert_eq!(duplicates.len(), 1);
        assert!(duplicates[0].contains("indium.jar") && duplicates[0].contains("sodium.jar") && duplicates[0].contains("(indium)"), "{}", duplicates[0]);

        // Two copies sharing an id and a provided id are one duplicate, not two.
        let copies = [jar("a.jar", "sodium", &["indium"], json!({})), jar("b.jar", "sodium", &["indium"], json!({}))];
        assert_eq!(duplicate_mods(&copies).len(), 1);
    }

    #[test]
    fn not_enough_crashes_before_4_3_is_too_old_for_the_loader() {
        let nec = |file: &str, version: &str| ModJar { name: "Not Enough Crashes".into(), version: version.into(), ..jar(file, "notenoughcrashes", &[], json!({})) };
        // Every Fabric build on Modrinth that references Loader 0.14's TinyVisitor, and the first ones that don't.
        for old in ["4.1.6+1.19", "4.1.8+1.19.2", "4.2.0+1.19.3", "4.2.1+1.19.2", "3.7.2+1.17.1", "4.3.0-beta.1"] {
            assert_eq!(too_old_for_loader(&[nec("nec.jar", old)]).len(), 1, "{old}");
        }
        for fine in ["4.3.0+1.19.3", "4.4.9+1.21.11", "5.0.0+1.19.2", "4.5.1+26.3", "unknown"] {
            assert!(too_old_for_loader(&[nec("nec.jar", fine)]).is_empty(), "{fine}");
        }
        let messages = too_old_messages(&[nec("notenoughcrashes-4.1.6+1.19-fabric.jar", "4.1.6+1.19"), jar("sodium.jar", "sodium", &[], json!({}))], "0.19");
        assert_eq!(messages, ["Not Enough Crashes 4.1.6+1.19 (notenoughcrashes-4.1.6+1.19-fabric.jar) is too old for Fabric Loader 0.19 (it crashes at start). Update it or turn it off: Repair turns it off."]);
        // A newer copy beside it: Fabric may load that one, so nothing is said.
        assert!(too_old_for_loader(&[nec("a.jar", "4.1.6+1.19"), nec("b.jar", "5.0.0+1.19.2")]).is_empty());
        // Another mod's 4.1.6 isn't Not Enough Crashes.
        assert!(too_old_for_loader(&[ModJar { version: "4.1.6".into(), ..jar("x.jar", "notenoughanimations", &[], json!({})) }]).is_empty());
    }

    #[test]
    fn breaks_for_every_version_is_reported() {
        let breaking = jar("culling.jar", "entityculling", &[], json!({ "tlskincape": "*" }));
        assert!(mod_conflicts(std::slice::from_ref(&breaking)).is_empty(), "the other mod isn't there");
        let problems = mod_conflicts(&[breaking.clone(), jar("skins.jar", "tlskincape", &[], json!({}))]);
        assert_eq!(problems.len(), 1);
        assert!(problems[0].contains("culling.jar") && problems[0].contains("skins.jar"), "{}", problems[0]);
        // Also through `provides`, and with "*" inside a list.
        let listed = jar("lithium.jar", "lithium", &[], json!({ "optifabric": [">=1.0", "*"] }));
        assert_eq!(mod_conflicts(&[listed, jar("bridge.jar", "bridge", &["optifabric"], json!({}))]).len(), 1);
        // A range only clashes when the version present is in it (hydrogen 1.0 isn't "<=0.3").
        let ranged = jar("ferritecore.jar", "ferritecore", &[], json!({ "hydrogen": "<=0.3" }));
        assert!(mod_conflicts(&[ranged, jar("hydrogen.jar", "hydrogen", &[], json!({}))]).is_empty());
        // A mod never conflicts with itself.
        assert!(mod_conflicts(&[jar("odd.jar", "odd", &["alias"], json!({ "alias": "*", "odd": "*" }))]).is_empty());
        // With a second copy of the breaking mod, Fabric can load that copy and start.
        let other_copy = jar("culling-old.jar", "entityculling", &[], json!({}));
        assert!(mod_conflicts(&[breaking.clone(), other_copy, jar("skins.jar", "tlskincape", &[], json!({}))]).is_empty());
        let provider = jar("bundle.jar", "bundle", &["entityculling"], json!({}));
        assert!(mod_conflicts(&[breaking, provider, jar("skins.jar", "tlskincape", &[], json!({}))]).is_empty(), "another jar providing its id can stand in too");
    }

    /// Sodium and Iris as their real `fabric.mod.json` files declare them (trimmed to what Flint reads; Sodium 0.9.3+mc26.3
    /// breaks iris "<=1.12.0", 0.9.2 "<=1.11.2", 0.8.14+mc1.21.11 "<=1.10.7"; Iris depends on sodium ["0.9.x"] or ["0.8.x"]).
    fn sodium(version: &str, breaks_iris: &str) -> ModJar {
        ModJar {
            name: "Sodium".into(),
            version: version.into(),
            requires: [("minecraft".to_owned(), json!("26.3")), ("fabricloader".to_owned(), json!(">=0.16.0"))].into_iter().collect(),
            ..jar(&format!("sodium-fabric-{version}.jar"), "sodium", &["indium"], json!({ "embeddium": "*", "optifabric": "*", "iris": breaks_iris }))
        }
    }

    fn iris(version: &str, wants_sodium: &str) -> ModJar {
        ModJar {
            name: "Iris".into(),
            version: version.into(),
            requires: [("sodium".to_owned(), json!([wants_sodium])), ("fabricloader".to_owned(), json!(">=0.12.3"))].into_iter().collect(),
            ..jar(&format!("iris-fabric-{version}.jar"), "iris", &[], json!({}))
        }
    }

    #[test]
    fn version_ranges_in_breaks_and_depends_are_judged() {
        // QA r21m: Sodium 0.9.3 (breaks iris <=1.12.0) with Iris 1.11.7, the newest Iris for 26.3. Fabric refused to start.
        let broken = [sodium("0.9.3+mc26.3", "<=1.12.0"), iris("1.11.7+mc26.3", "0.9.x")];
        let found = clashes(&broken);
        assert_eq!(found.len(), 1, "{found:?}");
        assert!(found[0].breaks && found[0].declarer.id == "sodium" && found[0].other.id == "iris" && found[0].other_needs_declarer());
        let problems = mod_conflicts(&broken);
        assert_eq!(problems.len(), 1);
        let text = &problems[0];
        for part in ["Sodium 0.9.3+mc26.3", "Iris 1.11.7+mc26.3", "sodium-fabric-0.9.3+mc26.3.jar", "iris-fabric-1.11.7+mc26.3.jar", "1.12.0 or older", "Repair", "won't start"] {
            assert!(text.contains(part), "{part} missing from: {text}");
        }
        // Sodium 0.9.2 (breaks iris <=1.11.2) with Iris 1.11.7: what Iris is made for, fine.
        assert!(mod_conflicts(&[sodium("0.9.2+mc26.3", "<=1.11.2"), iris("1.11.7+mc26.3", "0.9.x")]).is_empty());
        // A newer Iris outside the range: fine too.
        assert!(mod_conflicts(&[sodium("0.9.3+mc26.3", "<=1.12.0"), iris("1.12.1+mc26.3", "0.9.x")]).is_empty());
        // 1.21.11's pair (Sodium 0.8.14, Iris 1.10.8): no change.
        let pair_12111 = [
            sodium("0.8.14+mc1.21.11", "<=1.10.7"),
            iris("1.10.8+mc1.21.11", "0.8.x"),
        ];
        assert!(mod_conflicts(&pair_12111).is_empty(), "{:?}", mod_conflicts(&pair_12111));

        // `depends` ranges: Iris needing Sodium 0.9.x with Sodium 0.10.0 present.
        let wrong_dep = [sodium("0.10.0+mc26.3", "<=1.0"), iris("1.11.7+mc26.3", "0.9.x")];
        let found = clashes(&wrong_dep);
        assert_eq!(found.len(), 1, "{found:?}");
        assert!(!found[0].breaks && found[0].declarer.id == "iris" && found[0].other.id == "sodium");
        assert!(found[0].message().contains("needs Sodium 0.9.x"), "{}", found[0].message());
        // Through `provides` (Sodium provides indium), and only a version Flint can read.
        let wants_indium = ModJar { requires: [("indium".to_owned(), json!(">=1.0.30"))].into_iter().collect(), ..jar("x.jar", "x", &[], json!({})) };
        assert_eq!(clashes(&[sodium("0.9.3+mc26.3", "<=1.0"), wants_indium.clone()]).len(), 1, "indium is Sodium's version, 0.9.3");
        let unreadable = ModJar { version: "${version}".into(), ..sodium("0.9.3+mc26.3", "<=1.0") };
        assert!(clashes(&[unreadable, wants_indium]).is_empty(), "an unreadable version is Fabric's to judge");
        // Missing dependencies are `missing_dependencies`' to name, and an id also bundled in a jar is left to Fabric.
        assert!(clashes(&[iris("1.11.7+mc26.3", "0.9.x")]).is_empty());
        let bundles_sodium = ModJar { nested: vec!["sodium".into()], ..jar("pack.jar", "pack", &[], json!({})) };
        assert!(clashes(&[sodium("0.10.0+mc26.3", "<=1.0"), iris("1.11.7+mc26.3", "0.9.x"), bundles_sodium]).is_empty());
        // Two copies of Sodium (one fits): Fabric may load the one that fits.
        let two = [sodium("0.9.3+mc26.3", "<=1.12.0"), ModJar { file: "sodium-old.jar".into(), ..sodium("0.9.2+mc26.3", "<=1.11.2") }, iris("1.11.7+mc26.3", "0.9.x")];
        assert!(clashes(&two).is_empty(), "{:?}", clashes(&two));
    }

    #[test]
    fn incoming_jars_are_checked_against_what_stays() {
        let present = [sodium("0.9.2+mc26.3", "<=1.11.2"), iris("1.11.7+mc26.3", "0.9.x")];
        // An update of Sodium to 0.9.3 (its old file goes out) clashes with Iris.
        let update = sodium("0.9.3+mc26.3", "<=1.12.0");
        let found = incoming_clashes(&present, &[present[0].file.clone()], std::slice::from_ref(&update));
        assert_eq!(found.len(), 1);
        assert_eq!(found[0].summary(false), "Sodium 0.9.3+mc26.3 doesn't work with Iris 1.11.7+mc26.3 (Sodium rules out Iris 1.12.0 or older)");
        // Sodium 0.9.2 replacing 0.9.3 next to Iris: fine. A clash among mods that stay isn't the incoming jar's doing.
        let broken = [sodium("0.9.3+mc26.3", "<=1.12.0"), iris("1.11.7+mc26.3", "0.9.x")];
        assert!(incoming_clashes(&broken, &[broken[0].file.clone()], &[sodium("0.9.2+mc26.3", "<=1.11.2")]).is_empty());
        assert!(incoming_clashes(&broken, &[], &[jar("other.jar", "other", &[], json!({}))]).is_empty());
    }

    #[test]
    fn the_real_performance_mods_declare_the_expected_ids() {
        // fabric.mod.json contents of the jars Flint's performance set installs for 26.3 (trimmed to
        // the fields Flint reads), checked against the real files.
        let dir = TestDir::new();
        test_jar(&dir.0, "sodium-fabric-0.9.2+mc26.3.jar", r#"{"id":"sodium","version":"0.9.2+mc26.3","provides":["indium"],"breaks":{"embeddium":"*","optifabric":"*","iris":"<=1.11.2"}}"#);
        test_jar(&dir.0, "lithium-fabric-0.26.2+mc26.3.jar", r#"{"id":"lithium","version":"0.26.2+mc26.3","breaks":{"optifabric":"*"}}"#);
        test_jar(&dir.0, "ferritecore-9.0.0-fabric.jar", r#"{"id":"ferritecore","version":"9.0.0","breaks":{"hydrogen":"<=0.3"}}"#);
        test_jar(&dir.0, "ImmediatelyFast-Fabric-1.17.1+26.3.jar", r#"{"id":"immediatelyfast","version":"1.17.1+26.3"}"#);
        test_jar(&dir.0, "entityculling-fabric-1.11.3-mc26.3.jar", r#"{"id":"entityculling","version":"1.11.3","breaks":{"tlskincape":"*"}}"#);
        test_jar(&dir.0, "dynamic-fps-3.11.10+minecraft-26.3.0-fabric.jar", r#"{"id":"dynamic_fps","version":"3.11.10","conflicts":{"optifabric":"*"}}"#);
        test_jar(&dir.0, "fabric-api-0.163.0+26.3.jar", r#"{"id":"fabric-api","version":"0.163.0+26.3"}"#);
        let mods = scan_mods(&dir.0);
        assert_eq!(mods.len(), 7);
        assert!(mod_conflicts(&mods).is_empty(), "the set works together");
        let ids = mod_ids(&mods);
        for id in ["sodium", "lithium", "ferritecore", "immediatelyfast", "entityculling", "dynamic_fps", "fabric-api"] {
            assert!(ids.contains(id), "{id}");
        }
    }

    #[test]
    fn a_jar_says_which_java_its_classes_need() {
        use std::io::Write;
        let dir = TestDir::new();
        let class_jar = |name: &str, class_major: u16, extra: &[(&str, u16)]| {
            let mut zip = zip::ZipWriter::new(std::fs::File::create(dir.0.join(name)).unwrap());
            let opts = zip::write::SimpleFileOptions::default();
            zip.start_file("fabric.mod.json", opts).unwrap();
            zip.write_all(format!(r#"{{"id":"{}"}}"#, name.trim_end_matches(".jar")).as_bytes()).unwrap();
            // Multi-release copies and module-info come first here: they're skipped.
            for (entry, major) in extra.iter().copied().chain([("dev/mod/Main.class", class_major)]) {
                zip.start_file(entry, opts).unwrap();
                zip.write_all(&[0xCA, 0xFE, 0xBA, 0xBE, 0, 0]).unwrap();
                zip.write_all(&major.to_be_bytes()).unwrap();
            }
            zip.finish().unwrap();
        };
        // Argentum 1.0.2 and Sarcio 1.1.1 for 1.8.9 are built for Java 25 (69), Ksyxis for Java 8 (52).
        class_jar("argentum.jar", 69, &[("module-info.class", 69)]);
        class_jar("ksyxis.jar", 52, &[("META-INF/versions/21/dev/mod/Main.class", 65)]);
        test_jar(&dir.0, "noclasses.jar", r#"{"id":"noclasses"}"#);
        let mods = scan_mods(&dir.0);
        let java = |id: &str| mods.iter().find(|m| m.id == id).unwrap().java;
        assert_eq!((java("argentum"), java("ksyxis"), java("noclasses")), (25, 8, 0));
        assert_eq!(java_needed(&mods), 25);
        assert_eq!(java_needed(&mods[1..]), 8);
        assert_eq!(java_needed(&[]), 0);
    }

    #[test]
    fn declared_java_counts_inside_bundled_jars_too() {
        use std::io::Write;
        assert_eq!(java_floor(Some(&json!(">=25"))), 25);
        assert_eq!(java_floor(Some(&json!(">=17"))), 17);
        assert_eq!(java_floor(Some(&json!([">=21", ">=25"]))), 21, "any of them");
        assert_eq!(java_floor(Some(&json!("*"))), 0, "Java 8 is enough");
        assert_eq!(java_floor(Some(&json!(">=1.8"))), 0);
        assert_eq!(java_floor(None), 0);
        assert_eq!(java_floor(Some(&json!("not a version"))), 0);

        let dir = TestDir::new();
        // C2ME 0.4.0-alpha.0.30 for 1.21.1 (the "aged" pack): its own classes are Java 21, its bundled natives-math module
        // declares java >=25, and Fabric refuses it on Java 21.
        let inner = {
            let mut zip = zip::ZipWriter::new(std::io::Cursor::new(Vec::new()));
            zip.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
            zip.write_all(br#"{"id":"c2me-opts-natives-math","version":"0.4.0","depends":{"java":">=25"}}"#).unwrap();
            zip.finish().unwrap().into_inner()
        };
        let mut zip = zip::ZipWriter::new(std::fs::File::create(dir.0.join("c2me.jar")).unwrap());
        let opts = zip::write::SimpleFileOptions::default();
        zip.start_file("fabric.mod.json", opts).unwrap();
        zip.write_all(br#"{"id":"c2me","version":"0.4.0","depends":{"java":">=21"},"jars":[{"file":"META-INF/jars/natives-math.jar"}]}"#).unwrap();
        zip.start_file("META-INF/jars/natives-math.jar", opts).unwrap();
        zip.write_all(&inner).unwrap();
        zip.start_file("dev/c2me/Main.class", opts).unwrap();
        zip.write_all(&[0xCA, 0xFE, 0xBA, 0xBE, 0, 0, 0, 65]).unwrap();
        zip.finish().unwrap();
        test_jar(&dir.0, "sodium.jar", r#"{"id":"sodium","depends":{"java":">=17"}}"#);
        let mods = scan_mods(&dir.0);
        let java = |id: &str| mods.iter().find(|m| m.id == id).unwrap().java;
        assert_eq!((java("c2me"), java("sodium")), (25, 17));
        // On 1.21.1 (Java 21) the launch goes to Mojang's Java 25.
        assert_eq!(crate::runtime::java_for_mods(21, java_needed(&mods)).map(|c| c.major), Some(25));
    }
}
