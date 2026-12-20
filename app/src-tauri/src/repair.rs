//! Repair: why a profile didn't start, and the fix for it, applied.
//!
//! Diagnose: the last start's own words (Flint's launch log, which holds the game's console, Minecraft's latest.log, the
//! newest crash report, and the message Home showed), read for Fabric Loader's dependency messages (the format of its
//! `Messages.properties`: "Mod 'Flint Client' (flintclient) 1.0.4 requires version 0.19.5 or later of fabricloader, but
//! only the wrong version is present: 0.19.2!"), Mixin and crash-report names of a mod, and Java, memory and damaged-file
//! errors; and a quick check of every mod's `fabric.mod.json` (`depends`, `breaks`) against the loader, Minecraft, the
//! other mods and Flint's own runtime. Both become actions ([plan]): change the loader version (the same switch as Edit
//! profile, loader.rs), install a missing mod, update a mod made for another Minecraft version or one that crashed (Update's
//! own transaction), switch off what can't be fixed or clashes, adjust memory, use Flint's own (Mojang's) Java, re-check
//! the game's files. Then the check runs again, and what is left is said plainly.
//!
//! Other launchers show Fabric's message and leave the fix to the player; Flint applies it, says what
//! it did, and each change can be undone. Deterministic rules only: nothing here guesses. A failure the rules can't read is
//! shown as the log says it, with View logs and Ask Flint AI (the player confirms anything Flint AI suggests).

use crate::core::*;
use crate::data::{find_profile, load_settings, update_profile, Profile};
use crate::fabricver;
use crate::loader::{self, Requirement};
use crate::perfcore::ModJar;
use serde::Serialize;
use serde_json::{json, Value};
use std::collections::HashMap;
use tauri::{AppHandle, Emitter, Manager, State};

// ---------- reading the failure ----------

/// What the last start's logs say went wrong.
#[derive(Debug, Clone, PartialEq)]
pub enum Clue {
    /// Fabric: a mod requires a version of another mod (or of `fabricloader`, `minecraft`, `java`) that is missing or
    /// the wrong version. `wants` is the requirement as a predicate (from Fabric's words), `present` the version there.
    Requires { mod_name: String, mod_id: Option<String>, dep: String, wants: Option<String>, present: Option<String> },
    /// Fabric: a mod is incompatible with another one that is present.
    Breaks { mod_name: String, mod_id: Option<String>, dep: String },
    /// The crash names a mod: Mixin's "from mod x", or a crash report's "Suspected Mods".
    CrashIn { mod_id: String },
    JavaTooOld,
    OutOfMemory,
    HeapTooBig,
    DamagedFiles,
    /// Java itself couldn't be started (missing, damaged or not a Java at all): Mojang's Java for the version goes back in.
    JavaBroken,
    /// The game couldn't read a settings file: `options.txt` or a mod's file under `config/` (path relative to the profile).
    BrokenConfig { file: String },
    /// The graphics driver crashed or has no OpenGL Minecraft can use. Nothing in Flint fixes a driver: only explained.
    GraphicsDriver,
    /// A file the game needs is held by another program (often a Minecraft still running outside Flint).
    FileInUse,
    /// The version runs under Rosetta 2 on Apple silicon (Intel-only natives, 1.8.9's LWJGL 2) and this Mac doesn't have it.
    RosettaMissing,
}

/// A settings file under the profile the game failed to read, from one log line: `config/<name>` (also written with `\\`),
/// a plain relative path with a settings file's extension, never leaving `config/`.
fn config_path(line: &str) -> Option<String> {
    const EXT: [&str; 10] = ["json", "json5", "jsonc", "toml", "properties", "cfg", "conf", "yml", "yaml", "txt"];
    let bytes = line.as_bytes();
    let mut from = 0;
    while let Some(at) = line[from..].find("config").map(|i| i + from) {
        from = at + "config".len();
        let before_ok = at == 0 || !(bytes[at - 1].is_ascii_alphanumeric() || bytes[at - 1] == b'_' || bytes[at - 1] == b'-');
        let sep = bytes.get(from).copied();
        if !before_ok || !matches!(sep, Some(b'/' | b'\\')) {
            continue;
        }
        let rest: String = line[from + 1..].chars().take_while(|c| c.is_ascii_alphanumeric() || matches!(c, '.' | '_' | '-' | '/' | '\\')).collect();
        let rest = rest.replace('\\', "/");
        let rest = rest.trim_end_matches('.');
        let ext_ok = rest.rsplit_once('.').is_some_and(|(_, e)| EXT.contains(&e.to_ascii_lowercase().as_str()));
        if ext_ok && !rest.is_empty() && !rest.starts_with('/') && !rest.split('/').any(|p| p.is_empty() || p == "..") && rest.len() <= 160 {
            return Some(format!("config/{rest}"));
        }
    }
    None
}

/// Settings files the logs say couldn't be read: `options.txt` (Minecraft's "Failed to load options"), and a mod's config
/// file named on a parse error's line or the two lines after it.
fn broken_configs(text: &str) -> Vec<String> {
    const PARSE: [&str; 10] = [
        "JsonSyntaxException",
        "MalformedJsonException",
        "JsonParseException",
        "ParsingException",
        "Failed to load config",
        "Failed to read config",
        "Failed to parse config",
        "Could not load config",
        "Error loading config",
        "Error reading config",
    ];
    let mut found: Vec<String> = Vec::new();
    let lines: Vec<&str> = text.lines().collect();
    for (i, line) in lines.iter().enumerate() {
        let options = line.contains("Failed to load options") || (line.contains("options.txt") && (line.contains("Exception") || line.contains("Failed to")));
        if options && !found.iter().any(|f| f == "options.txt") {
            found.push("options.txt".into());
        }
        if PARSE.iter().any(|p| line.contains(p)) {
            if let Some(file) = lines[i..lines.len().min(i + 3)].iter().find_map(|l| config_path(l)) {
                if !found.contains(&file) {
                    found.push(file);
                }
            }
        }
    }
    found
}

/// `Mod 'Name' (id)`, `mod 'Name' (id)` or a bare `id`: (name, id).
fn mod_ref(text: &str) -> (String, Option<String>) {
    let t = text.trim();
    let t = t.strip_prefix("Mod ").or_else(|| t.strip_prefix("mod ")).unwrap_or(t);
    if let Some(rest) = t.strip_prefix('\'') {
        if let Some((name, after)) = rest.split_once("' (") {
            let id = after.split_once(')').map(|(id, _)| id.trim().to_owned());
            return (name.to_owned(), id);
        }
    }
    (t.to_owned(), Some(t.to_owned()).filter(|id| !id.contains(' ')))
}

/// One of Fabric's `resolution.depends.*` / `resolution.breaks.*` lines, as it logs them ("\t - Mod 'X' (x) 1.0
/// requires …") or as Flint shows them on Home ("X requires …").
fn fabric_line(line: &str) -> Option<Clue> {
    let line = line.trim().trim_start_matches("- ").trim();
    let line = line.strip_prefix("Fabric couldn't start this profile: ").unwrap_or(line);
    let (subject, rest, breaks) = match (line.find(" requires "), line.find(" is incompatible with ")) {
        (Some(r), _) => (&line[..r], &line[r + " requires ".len()..], false),
        (None, Some(b)) => (&line[..b], &line[b + " is incompatible with ".len()..], true),
        _ => return None,
    };
    // "Mod 'Flint Client' (flintclient) 1.0.4": the name, the id, and the version after them.
    let (mod_name, mod_id) = if subject.trim_start().starts_with("Mod '") {
        let (name, id) = mod_ref(subject);
        (name, id)
    } else {
        (subject.trim().to_owned(), None)
    };
    if mod_name.is_empty() || mod_name.len() > 120 {
        return None;
    }
    let (words, target) = rest.split_once(" of ")?;
    let (dep_text, tail) = match target.find(", ") {
        Some(i) => (&target[..i], &target[i + 2..]),
        None => (target.trim_end_matches(['!', '.', '…']), ""),
    };
    let (_, dep) = mod_ref(dep_text);
    let dep = dep?;
    if breaks {
        return Some(Clue::Breaks { mod_name, mod_id, dep });
    }
    let present = tail.split_once("present: ").map(|(_, v)| v.trim().trim_end_matches(['!', '.', '…']).split(", ").next().unwrap_or_default().to_owned()).filter(|v| !v.is_empty());
    Some(Clue::Requires { mod_name, mod_id, dep, wants: fabricver::from_fabric_words(words), present })
}

/// The mod ids a Mixin failure or a crash report names (not Minecraft, Java, Fabric Loader or Flint's runtime).
fn crash_mods(text: &str) -> Vec<String> {
    const NOT_A_MOD: [&str; 6] = ["minecraft", "java", "fabricloader", "flintclient", "mixinextras", "none"];
    let id_at = |s: &str| -> Option<String> {
        let id: String = s.chars().take_while(|c| c.is_ascii_alphanumeric() || *c == '_' || *c == '-').collect();
        (!id.is_empty() && !NOT_A_MOD.contains(&id.to_ascii_lowercase().as_str())).then_some(id)
    };
    let mut found: Vec<String> = Vec::new();
    let mut push = |id: String| {
        if !found.contains(&id) {
            found.push(id);
        }
    };
    let mut suspects = false;
    for line in text.lines() {
        if let Some(rest) = line.split("Mixin apply for mod ").nth(1) {
            if let Some(id) = id_at(rest) {
                push(id);
            }
        }
        if line.contains("Mixin") || line.contains("Injection") || line.contains("mixin") {
            for part in line.split(" from mod ").skip(1) {
                if let Some(id) = id_at(part) {
                    push(id);
                }
            }
        }
        let trimmed = line.trim();
        let list = trimmed.strip_prefix("Suspected Mods:").or_else(|| trimmed.strip_prefix("Suspected Mod:"));
        if let Some(list) = list {
            suspects = true;
            for part in list.split("), ") {
                if let Some(id) = part.rsplit_once('(').and_then(|(_, id)| id_at(id)) {
                    push(id);
                }
            }
            continue;
        }
        // A crash report lists one suspect per indented line under "Suspected Mods:".
        if suspects {
            if line.starts_with('\t') && trimmed.ends_with(')') && trimmed.contains(" (") {
                if let Some(id) = trimmed.rsplit_once('(').and_then(|(_, id)| id_at(id)) {
                    push(id);
                }
            } else {
                suspects = false;
            }
        }
    }
    // Fabric API sits in most mods' call stacks: it is a suspect only when it is the only one.
    if found.len() > 1 {
        found.retain(|id| !id.starts_with("fabric-") && id != "fabric");
    }
    found
}

/// Every clue in the logs, in order, without repeats.
pub fn read_clues(text: &str) -> Vec<Clue> {
    // The game couldn't start at all without Rosetta 2: nothing else in these words (older logs, Java's "Bad CPU type") is
    // this start's failure, and Java and its files are fine.
    if crate::rosetta::is_missing_error(text) {
        return vec![Clue::RosettaMissing];
    }
    let mut clues: Vec<Clue> = Vec::new();
    let mut add = |c: Clue| {
        if !clues.contains(&c) {
            clues.push(c);
        }
    };
    for line in text.lines() {
        if line.contains(" requires ") || line.contains(" is incompatible with ") {
            // Home's summary joins two reasons with "; ".
            for part in line.split("; ") {
                if let Some(c) = fabric_line(part) {
                    add(c);
                }
            }
        }
    }
    let has = |needle: &str| text.contains(needle);
    if has("UnsupportedClassVersionError") || has("compiled by a more recent version of the Java Runtime") {
        add(Clue::JavaTooOld);
    }
    if has("java.lang.OutOfMemoryError") {
        add(Clue::OutOfMemory);
    }
    if has("Could not reserve enough space for object heap") || has("Invalid maximum heap size") || has("Initial heap size set to a larger value") {
        add(Clue::HeapTooBig);
    }
    const DAMAGED: [&str; 8] = [
        "java.util.zip.ZipException",
        "invalid LOC header",
        "zip END header not found",
        "Could not find or load main class",
        "ClassNotFoundException: net.minecraft",
        "NoClassDefFoundError: net/minecraft",
        "NoClassDefFoundError: com/mojang",
        "java.util.zip.ZipError",
    ];
    if DAMAGED.iter().any(|n| has(n)) {
        add(Clue::DamagedFiles);
    }
    // The launcher's own words when Java didn't start, and Java's when its own files are damaged.
    const JAVA: [&str; 4] = ["Could not start Java", "Error: could not open `", "Error: could not find java.dll", "Error: missing `server' JVM"];
    if JAVA.iter().any(|n| has(n)) {
        add(Clue::JavaBroken);
    }
    for file in broken_configs(text) {
        add(Clue::BrokenConfig { file });
    }
    // A native crash inside a graphics driver (Java's hs_err file or the console names the driver's DLL), or no usable OpenGL.
    const DRIVERS: [&str; 14] = ["atio6axx", "atioglxx", "amdxc64", "nvoglv64", "nvoglv32", "ig9icd64", "ig9icd32", "ig7icd64", "ig75icd64", "ig8icd64", "igxelpicd64", "ig11icd", "libnvidia-glcore", "radeonsi_dri"];
    const NO_GL: [&str; 6] = ["GLFW error 65542", "GLFW error 65543", "WGL: The driver does not appear to support OpenGL", "Pixel format not accelerated", "GLX: No GLXFBConfigs returned", "Couldn't set pixel format"];
    let lower = text.to_ascii_lowercase();
    if ((has("EXCEPTION_ACCESS_VIOLATION") || has("SIGSEGV")) && DRIVERS.iter().any(|d| lower.contains(d))) || NO_GL.iter().any(|n| has(n)) {
        add(Clue::GraphicsDriver);
    }
    const IN_USE: [&str; 5] = ["being used by another process", "DirectoryLock$LockException", "session.lock: already locked", "OverlappingFileLockException", "The process cannot access the file"];
    if IN_USE.iter().any(|n| has(n)) {
        add(Clue::FileInUse);
    }
    for id in crash_mods(text) {
        add(Clue::CrashIn { mod_id: id });
    }
    clues
}

/// The last start's words: Home's message and details, Flint's launch log (the game's console), latest.log and the newest
/// crash report written since that launch.
fn last_start_text(state: &AppState, id: &str) -> (String, Option<(String, String)>) {
    let dir = state.paths.profile_dir(id);
    let mut text = String::new();
    if let Some(s) = state.profile_states.lock().unwrap().get(id) {
        for key in ["message", "detail"] {
            if let Some(m) = s[key].as_str() {
                text.push_str(m);
                text.push('\n');
            }
        }
    }
    let launch_log = dir.join("logs").join("flint-launch.log");
    for log in [launch_log.clone(), dir.join("logs").join("latest.log")] {
        if let Ok(t) = crate::diagnostics::read_tail(&log, 512 * 1024) {
            text.push_str(&crate::diagnostics::render_log4j(&t));
            text.push('\n');
        }
    }
    let since = std::fs::metadata(&launch_log)
        .ok()
        .and_then(|m| m.created().or_else(|_| m.modified()).ok())
        .map(|t| t - std::time::Duration::from_secs(5))
        .unwrap_or(std::time::SystemTime::UNIX_EPOCH);
    let crash = crate::diagnostics::new_crash_report(&dir, since);
    if let Some((_, report)) = &crash {
        text.push_str(report);
    }
    (text, crash)
}

// ---------- planning ----------

/// What Repair knows about the profile.
#[derive(Debug, Default, Clone)]
pub struct Input {
    pub game: String,
    pub loader: Option<String>,
    /// The loader versions the game version can have, newest first (empty when the meta couldn't be reached).
    pub loader_list: Vec<(String, bool)>,
    /// What Flint's runtime asks of the loader.
    pub flint: Option<Value>,
    /// The mods Fabric would load, Flint's runtime left out.
    pub mods: Vec<ModJar>,
    /// Mods Flint added as its performance set (file names): the first to go in a clash with the player's own.
    pub flint_added: Vec<String>,
    pub clues: Vec<Clue>,
    /// The heap the game starts with, the profile's own setting, the most this computer allows and the suggested size.
    pub memory_mb: u64,
    pub max_memory_mb: u64,
    pub recommended_mb: u64,
    pub custom_java: Option<String>,
}

#[derive(Debug, Clone, PartialEq)]
pub enum Action {
    SetLoader { from: Option<String>, to: String, reason: String },
    /// Update `file` to a build made for this profile; if its source has none, switch off `otherwise` (often itself).
    Update { file: String, name: String, reason: String, otherwise: Option<(String, String)> },
    Disable { file: String, name: String, reason: String },
    /// `file` rules out `for_file`, which requires it (Sodium 0.9.3 and Iris 1.11.7): the build of it that `for_file` names
    /// on Modrinth goes in instead (Sodium 0.9.2), as switching either off would leave the other short.
    UseVersion { file: String, name: String, for_file: String, for_name: String, reason: String },
    /// `file` is a mod Flint put in (its performance set) at a newer build than the player's `for_file` takes (Voxy takes
    /// Sodium 0.8.4 to 0.8.12, the set had 0.8.15): the newest build of it that `predicate` takes goes in instead, as the
    /// player's mod would have had it without Flint's set.
    UseMatching { file: String, name: String, predicate: Value, for_file: String, for_name: String, reason: String },
    Install { id: String, needed_by: String },
    Memory { from: u64, to: u64, reason: String },
    /// Settings has a custom Java the game can't run on: Flint's own (Mojang's Java for this version) instead.
    UseFlintJava { path: String },
    /// Re-check and put back the game's files (Minecraft, libraries, Java), hashing every one.
    CheckFiles,
    /// A settings file the game couldn't read: kept as `<file>.flint-backup`, so the game writes a fresh one.
    ResetConfig { file: String, reason: String },
    /// Install Rosetta 2 (Apple's `softwareupdate`, behind macOS's own password prompt), which the version runs under.
    InstallRosetta,
}

/// What Repair says about the graphics driver: nothing in Flint can fix one.
pub const DRIVER_ADVICE: &str = "The graphics driver crashed or can't run Minecraft's OpenGL. Flint can't fix a driver: update it from NVIDIA, AMD or Intel's website (or Windows Update), restart the computer, then press Play again.";
/// What Repair says when a file the game needs is held by another program.
pub const IN_USE_ADVICE: &str = "A file the game needs is in use by another program, often a Minecraft window that is still open. Close other Minecraft windows (or restart the computer), then press Play again.";

const BUILT_IN: [&str; 5] = ["minecraft", "java", "fabricloader", "fabric-loader", "mixinextras"];

fn ids(m: &ModJar) -> impl Iterator<Item = &str> {
    std::iter::once(m.id.as_str()).chain(m.provides.iter().map(String::as_str))
}

fn provider<'a>(mods: &'a [ModJar], id: &str) -> Option<&'a ModJar> {
    mods.iter().find(|m| ids(m).any(|i| i == id))
}

fn names(list: &[String]) -> String {
    match list {
        [] => "A mod".into(),
        [one] => one.clone(),
        [a, b] => format!("{a} and {b}"),
        [a, b, rest @ ..] => format!("{a}, {b} and {} more", rest.len()),
    }
}

/// The Minecraft version a mod's own version names: "2.5.2+mc1.20.1" → 1.20.1, "0.141.6+1.21.11" → 1.21.11.
fn named_minecraft(version: &str) -> Option<String> {
    let lower = version.to_ascii_lowercase();
    let at = lower.rfind("mc").map(|i| i + 2).or_else(|| lower.rfind('+').map(|i| i + 1))?;
    let tail: String = lower[at..].chars().take_while(|c| c.is_ascii_digit() || *c == '.').collect();
    let tail = tail.trim_end_matches('.');
    let parts: Vec<&str> = tail.split('.').collect();
    // A Minecraft release: 1.x(.y) or 2x.y(.z).
    let release = parts.len() >= 2 && parts.iter().all(|p| !p.is_empty() && p.parse::<u32>().is_ok()) && (parts[0] == "1" || parts[0].parse::<u32>().is_ok_and(|n| (25..100).contains(&n)));
    release.then(|| tail.to_owned())
}

/// Whether a version a mod names covers this game: the same release, or its line ("1.21" for 1.21.11).
fn same_line(named: &str, game: &str) -> bool {
    named == game || game.strip_prefix(named).is_some_and(|rest| rest.starts_with('.'))
}

/// The actions that fix what the logs and the mods say, and what can't be fixed (in plain words).
pub fn plan(input: &Input) -> (Vec<Action>, Vec<String>) {
    let mut actions: Vec<Action> = Vec::new();
    let mut unresolved: Vec<String> = Vec::new();
    let mods = &input.mods;
    let mut gone: Vec<String> = Vec::new();
    let push_disable = |actions: &mut Vec<Action>, gone: &mut Vec<String>, file: &str, name: &str, reason: String| {
        if !gone.iter().any(|g| g == file) {
            gone.push(file.to_owned());
            actions.push(Action::Disable { file: file.to_owned(), name: name.to_owned(), reason });
        }
    };

    // 1. Two copies of one mod: the newer stays.
    let mut seen: HashMap<&str, &ModJar> = HashMap::new();
    for m in mods {
        match seen.get(m.id.as_str()) {
            Some(first) if first.file != m.file => {
                let (keep, drop) = if fabricver::compare(&m.version, &first.version).is_gt() { (m, *first) } else { (*first, m) };
                push_disable(&mut actions, &mut gone, &drop.file, &drop.name, format!("a second copy of {} (kept {})", keep.name, if keep.version.is_empty() { keep.file.clone() } else { keep.version.clone() }));
                seen.insert(m.id.as_str(), keep);
            }
            _ => {
                seen.insert(m.id.as_str(), m);
            }
        }
    }

    // 1b. Mods too old for the loader the game starts on (Not Enough Crashes before 4.3.0 crashes at start on Loader
    //     0.15 and newer, `perfcore::too_old_for_loader`): switched off, as launch_preflight's message says.
    let staying: Vec<ModJar> = mods.iter().filter(|m| !gone.contains(&m.file)).cloned().collect();
    let started = crate::game::loader_at_least_runtime(&input.game, input.loader.as_deref().unwrap_or(crate::game::runtime_min_loader(&input.game)));
    let line = started.split('.').take(2).collect::<Vec<_>>().join(".");
    for m in crate::perfcore::too_old_for_loader(&staying) {
        push_disable(&mut actions, &mut gone, &m.file, &m.name, format!("{} is too old for Fabric Loader {line} (it crashes at start)", m.version));
    }

    // 2. Clashes (`breaks` that match a present mod): the player's own mod stays over Flint's performance set; otherwise
    //    the mod that says it doesn't work goes, unless other mods need it.
    let mut clashes: Vec<(String, String, String)> = Vec::new();
    for m in mods.iter().filter(|m| !gone.contains(&m.file)) {
        for (id, predicate) in &m.breaks {
            if BUILT_IN.contains(&id.as_str()) || ids(m).any(|own| own == id) {
                continue;
            }
            let Some(other) = mods.iter().filter(|m| !gone.contains(&m.file)).find(|o| o.file != m.file && ids(o).any(|i| i == id)) else { continue };
            if fabricver::matches(predicate, &other.version) == Some(true) {
                clashes.push((m.file.clone(), other.file.clone(), fabricver::describe(predicate)));
            }
        }
    }
    for clue in &input.clues {
        if let Clue::Breaks { mod_name, mod_id, dep } = clue {
            let declarer = mod_id.as_deref().and_then(|i| provider(mods, i)).or_else(|| mods.iter().find(|m| &m.name == mod_name));
            if let (Some(d), Some(other)) = (declarer, provider(mods, dep)) {
                if !clashes.iter().any(|(a, b, _)| *a == d.file && *b == other.file) {
                    clashes.push((d.file.clone(), other.file.clone(), "any version".into()));
                }
            }
        }
    }
    let mut changing: Vec<String> = Vec::new();
    for (declarer, other, why) in clashes {
        let (Some(d), Some(o)) = (mods.iter().find(|m| m.file == declarer), mods.iter().find(|m| m.file == other)) else { continue };
        if gone.contains(&d.file) || gone.contains(&o.file) {
            continue;
        }
        // The other mod requires this one: switching either off leaves the profile short, so the build of this one the
        // other names is put in instead.
        if ids(d).any(|i| o.requires.contains_key(i)) {
            if !changing.contains(&d.file) {
                changing.push(d.file.clone());
                let reason = format!("doesn't work with {} {} ({} rules out {} {why})", o.name, o.version, d.name, o.name);
                actions.push(Action::UseVersion { file: d.file.clone(), name: d.name.clone(), for_file: o.file.clone(), for_name: o.name.clone(), reason });
            }
            continue;
        }
        let needed = |m: &ModJar| mods.iter().any(|x| x.file != m.file && ids(m).any(|i| x.requires.contains_key(i)));
        let flint_added = |m: &ModJar| input.flint_added.contains(&m.file);
        let drop_other = flint_added(o) && !flint_added(d) || (!flint_added(d) && needed(d) && !needed(o));
        let (drop, keep) = if drop_other { (o, d) } else { (d, o) };
        push_disable(&mut actions, &mut gone, &drop.file, &drop.name, format!("doesn't work with {}", keep.name));
    }

    // 3. Mods made for another Minecraft version, or whose requirement of another mod's version fails.
    let mut updating: Vec<String> = Vec::new();
    let mut update = |actions: &mut Vec<Action>, m: &ModJar, reason: String, otherwise: Option<(String, String)>| {
        if !updating.contains(&m.file) {
            updating.push(m.file.clone());
            actions.push(Action::Update { file: m.file.clone(), name: m.name.clone(), reason, otherwise });
        }
    };
    for m in mods.iter().filter(|m| !gone.contains(&m.file) && !changing.contains(&m.file)) {
        if let Some(p) = m.requires.get("minecraft") {
            if fabricver::matches(p, &input.game) == Some(false) {
                update(&mut actions, m, format!("made for Minecraft {}", fabricver::describe(p)), Some((m.file.clone(), m.name.clone())));
                continue;
            }
        }
        // Many mods name their Minecraft in their version ("2.5.2+mc1.20.1") and leave depends.minecraft out: a build named
        // for another version is updated when its source has one for this version, and otherwise left as it is (it may
        // still run; a crash then names it).
        if let Some(named) = named_minecraft(&m.version).filter(|v| !same_line(v, &input.game)) {
            update(&mut actions, m, format!("made for Minecraft {named}"), None);
            continue;
        }
        for (dep, p) in &m.requires {
            if BUILT_IN.contains(&dep.as_str()) {
                continue;
            }
            let Some(other) = mods.iter().filter(|m| !gone.contains(&m.file)).find(|o| o.file != m.file && ids(o).any(|i| i == dep)) else { continue };
            if fabricver::matches(p, &other.version) == Some(false) {
                // An older build than it needs: update that one (or else this mod goes). A newer one: update this mod.
                let floor = fabricver::Version::parse(p.as_str().unwrap_or_default().trim_start_matches(">=").trim_start_matches('>'));
                let older = floor.zip(fabricver::Version::parse(&other.version)).is_some_and(|(f, v)| v < f);
                if older {
                    update(&mut actions, other, format!("{} needs {}", m.name, fabricver::describe(p)), Some((m.file.clone(), m.name.clone())));
                } else if input.flint_added.contains(&other.file) && !input.flint_added.contains(&m.file) {
                    // Flint's performance set brought a newer build than the player's mod takes: that build changes, never
                    // the player's mod.
                    if !actions.iter().any(|a| matches!(a, Action::UseMatching { file, .. } if *file == other.file)) {
                        let reason = format!("needs {} {}", other.name, fabricver::describe(p));
                        actions.push(Action::UseMatching { file: other.file.clone(), name: other.name.clone(), predicate: p.clone(), for_file: m.file.clone(), for_name: m.name.clone(), reason });
                    }
                } else {
                    update(&mut actions, m, format!("needs {} {}", other.name, fabricver::describe(p)), Some((m.file.clone(), m.name.clone())));
                }
            }
        }
    }
    for clue in &input.clues {
        match clue {
            Clue::Requires { mod_name, mod_id, dep, wants, .. } if dep == "minecraft" || dep == "java" => {
                let m = mod_id.as_deref().and_then(|i| provider(mods, i)).or_else(|| mods.iter().find(|m| &m.name == mod_name));
                if let Some(m) = m.filter(|m| !gone.contains(&m.file)) {
                    let what = if dep == "minecraft" { "Minecraft" } else { "Java" };
                    let wanted = wants.as_ref().map(|w| fabricver::describe(&json!(w))).unwrap_or_else(|| "another version".into());
                    update(&mut actions, m, format!("made for {what} {wanted}"), Some((m.file.clone(), m.name.clone())));
                } else if mod_id.as_deref() == Some("flintclient") || mod_name == loader::FLINT {
                    unresolved.push(format!("Flint Client's in-game menu needs {} {}. Turn off “Flint main menu in Minecraft” in Settings → Minecraft, or use another Minecraft version.", if dep == "java" { "Java" } else { "Minecraft" }, wants.as_deref().unwrap_or("another version")));
                }
            }
            Clue::CrashIn { mod_id } => {
                if let Some(m) = provider(mods, mod_id).filter(|m| !gone.contains(&m.file)) {
                    update(&mut actions, m, "crashed the game (the crash report names it)".into(), Some((m.file.clone(), m.name.clone())));
                }
            }
            _ => {}
        }
    }

    // 4. The loader: every requirement (Flint's runtime, the mods that stay, and Fabric's own message) must hold.
    let staying: Vec<ModJar> = mods.iter().filter(|m| !gone.contains(&m.file) && !updating.contains(&m.file)).cloned().collect();
    let mut reqs: Vec<Requirement> = loader::requirements_from(input.flint.clone(), &staying);
    for clue in &input.clues {
        if let Clue::Requires { mod_name, dep, wants: Some(w), .. } = clue {
            if (dep == "fabricloader" || dep == "fabric-loader") && !reqs.iter().any(|r| r.by == *mod_name) {
                reqs.push(Requirement { by: mod_name.clone(), flint: mod_name == loader::FLINT, predicate: json!(w), breaks: false });
            }
        }
    }
    if let Some(current) = &input.loader {
        if let Some(why) = loader::refusal(&reqs, current) {
            match loader::recommended(&input.loader_list, &reqs) {
                Some(to) => actions.insert(0, Action::SetLoader { from: Some(current.clone()), to, reason: why }),
                None if input.loader_list.is_empty() => unresolved.push(format!("{why}, and Fabric's version list couldn't be reached. Check your internet connection and try again.")),
                None => unresolved.push(format!("{why}, and no Fabric Loader for Minecraft {} fits every mod.", input.game)),
            }
        }
    }

    // 5. Mods others need that aren't there (after what this plan switches off).
    let present: Vec<ModJar> = mods.iter().filter(|m| !gone.contains(&m.file)).cloned().collect();
    let mut missing: Vec<(String, Vec<String>)> = crate::perfcore::missing_dependencies(&present).into_iter().map(|m| (m.id, m.needed_by)).collect();
    for clue in &input.clues {
        if let Clue::Requires { mod_name, dep, present: None, .. } = clue {
            let fabric = BUILT_IN.contains(&dep.as_str()) || dep == "flintclient";
            if !fabric && provider(&present, dep).is_none() && !present.iter().any(|m| m.nested.iter().any(|n| n == dep)) && !missing.iter().any(|(id, _)| id == dep) {
                missing.push((dep.clone(), vec![mod_name.clone()]));
            }
        }
    }
    for (id, needed_by) in missing {
        actions.push(Action::Install { id, needed_by: names(&needed_by) });
    }

    // 6. Java, memory and the game's files.
    for clue in &input.clues {
        match clue {
            Clue::JavaTooOld => match &input.custom_java {
                Some(path) => actions.push(Action::UseFlintJava { path: path.clone() }),
                None => actions.push(Action::CheckFiles),
            },
            Clue::OutOfMemory => {
                let to = (input.memory_mb + 1024).max(input.recommended_mb).min(input.max_memory_mb) / 512 * 512;
                if to > input.memory_mb {
                    actions.push(Action::Memory { from: input.memory_mb, to, reason: "Minecraft ran out of memory".into() });
                } else {
                    unresolved.push(format!("Minecraft ran out of memory, and {} MB is already the most this computer can give it. Remove some mods or lower the render distance.", input.memory_mb));
                }
            }
            Clue::HeapTooBig => {
                let to = input.recommended_mb.min(input.max_memory_mb);
                if to < input.memory_mb {
                    actions.push(Action::Memory { from: input.memory_mb, to, reason: "Java couldn't reserve that much memory".into() });
                }
            }
            Clue::DamagedFiles => actions.push(Action::CheckFiles),
            Clue::JavaBroken => match &input.custom_java {
                Some(path) => actions.push(Action::UseFlintJava { path: path.clone() }),
                None => actions.push(Action::CheckFiles),
            },
            Clue::BrokenConfig { file } => {
                let reason = if file == "options.txt" { "Minecraft couldn't read its settings file".to_owned() } else { format!("the game couldn't read {file}") };
                actions.push(Action::ResetConfig { file: file.clone(), reason });
            }
            Clue::GraphicsDriver if !unresolved.iter().any(|u| u == DRIVER_ADVICE) => unresolved.push(DRIVER_ADVICE.into()),
            Clue::FileInUse if !unresolved.iter().any(|u| u == IN_USE_ADVICE) => unresolved.push(IN_USE_ADVICE.into()),
            Clue::RosettaMissing => actions.push(Action::InstallRosetta),
            _ => {}
        }
    }
    let mut seen_java = false;
    actions.retain(|a| !matches!(a, Action::UseFlintJava { .. }) || !std::mem::replace(&mut seen_java, true));
    let mut seen_files = false;
    actions.retain(|a| !matches!(a, Action::CheckFiles) || !std::mem::replace(&mut seen_files, true));
    (actions, unresolved)
}

// ---------- applying ----------

/// One change Repair made, for the result card (repair-step events show the steps meanwhile).
#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Fix {
    pub kind: &'static str,
    pub name: String,
    pub from: Option<String>,
    pub to: Option<String>,
    pub reason: Option<String>,
    pub undo: Option<Value>,
}

fn step(app: &AppHandle, id: &str, step: &str) {
    let _ = app.emit("repair-step", json!({ "profileId": id, "step": step }));
}

fn gather(state: &AppState, profile: &Profile, loader_list: Vec<(String, bool)>, clues: Vec<Clue>) -> Input {
    let mods_dir = state.paths.profile_dir(&profile.id).join("mods");
    let mods: Vec<ModJar> = crate::perfcore::scan_mods(&mods_dir).into_iter().filter(|m| m.file != crate::runtime::FILE_NAME).collect();
    let settings = load_settings(state);
    let limits = crate::data::memory_limits(crate::data::memory());
    // Flint's record calls what Flint itself put in (the performance set, the Argentum renderer) "flint".
    let flint_added = crate::content::load(state, &profile.id).into_iter().filter(|e| e.kind == "mod" && e.source == "flint").map(|e| e.file_name).collect();
    Input {
        game: profile.game_version.clone(),
        loader: profile.loader_version.clone(),
        loader_list,
        flint: crate::runtime::requirement(state, profile, "fabricloader"),
        mods,
        flint_added,
        clues,
        memory_mb: crate::data::launch_memory_mb(profile, settings["memoryMb"].as_u64(), crate::data::DEFAULT_HEAP_MB, limits.max_mb),
        max_memory_mb: limits.max_mb,
        recommended_mb: limits.recommended_mb,
        custom_java: settings["javaPath"].as_str().map(str::trim).filter(|p| !p.is_empty()).map(str::to_owned),
    }
}

fn describe_left(action: &Action) -> String {
    match action {
        Action::SetLoader { to, reason, .. } => format!("{reason}: Fabric Loader {to} is needed."),
        Action::Update { name, reason, .. } => format!("{name}: {reason}."),
        Action::Disable { name, reason, .. } => format!("{name} {reason}."),
        Action::UseVersion { name, reason, .. } => format!("{name} {reason}."),
        Action::UseMatching { for_name, reason, .. } => format!("{for_name} {reason}."),
        Action::Install { id, needed_by } => format!("{needed_by} needs {id}, which isn't in this profile."),
        Action::Memory { reason, .. } => format!("{reason}."),
        Action::UseFlintJava { .. } => "The custom Java in Settings can't run this version.".into(),
        Action::CheckFiles => "Some of the game's files may be damaged.".into(),
        Action::ResetConfig { file, reason } => format!("{reason} ({file})."),
        Action::InstallRosetta => "This version needs Rosetta 2, which isn't installed on this Mac.".into(),
    }
}

/// `options.txt` or a plain relative path under `config/` (no `..`, no backslash or drive, no empty part).
fn settings_file(file: &str) -> bool {
    let plain = !file.contains('\\') && !file.contains(':') && !file.split('/').any(|p| p.is_empty() || p == "..");
    plain && (file == "options.txt" || file.starts_with("config/"))
}

/// Puts a settings file the game couldn't read aside as `<file>.flint-backup` (replacing an older backup), so the game
/// writes a fresh one. Only `options.txt` and files under `config/` of this profile. Returns the backup's name, or None
/// when the file isn't there (nothing to reset).
pub fn reset_config(profile_dir: &std::path::Path, file: &str) -> CmdResult<Option<String>> {
    if !settings_file(file) {
        return Err(format!("{file} isn't a settings file of this profile"));
    }
    let path = profile_dir.join(file);
    if !path.is_file() {
        return Ok(None);
    }
    let backup = format!("{file}.flint-backup");
    std::fs::rename(&path, profile_dir.join(&backup)).map_err(|e| format!("{file} couldn't be put aside: {e}"))?;
    Ok(Some(backup))
}

#[tauri::command]
pub async fn profile_repair(app: AppHandle, id: String) -> CmdResult<Value> {
    repair(&app, &id).await
}

async fn repair(app: &AppHandle, id: &str) -> CmdResult<Value> {
    let state = app.state::<AppState>();
    let profile = find_profile(&state, id)?;
    if crate::game::is_running(&state, id) {
        return Err("Close the game first, then repair.".into());
    }
    step(app, id, "read");
    let (text, crash) = last_start_text(&state, id);
    let clues = read_clues(&text);
    step(app, id, "check");
    let fabric = profile.loader == "fabric";
    let list = if fabric { crate::game::loader_versions(&state, &profile.game_version).await.unwrap_or_default() } else { Vec::new() };
    let input = gather(&state, &profile, list.clone(), clues.clone());
    // Vanilla has no mods or loader: only Java, memory and the game's files apply.
    let input = if fabric { input } else { Input { mods: Vec::new(), loader: None, flint: None, ..input } };
    let (actions, mut remaining) = plan(&input);
    eprintln!("[flint] repair {}: {} clue(s), {} action(s)", profile.game_version, clues.len(), actions.len());

    step(app, id, "fix");
    let mut fixed: Vec<Fix> = Vec::new();
    // Mods Flint installed whose file went missing (Play stops on them before Java starts): put back first.
    if fabric {
        match crate::content::reinstall_missing_for_repair(app, &state, id).await {
            Ok(back) => fixed.extend(back.into_iter().map(|title| Fix { kind: "installed", name: title, from: None, to: None, reason: Some("its file was missing from the mods folder".into()), undo: None })),
            Err(e) => remaining.push(format!("Some mods are missing from the mods folder and couldn't be put back: {e}")),
        }
    }
    let mut check_files = false;
    let mut updates: Vec<&Action> = Vec::new();
    let mut installs: Vec<(String, String)> = Vec::new();
    for action in &actions {
        match action {
            Action::SetLoader { from, to, reason } => match loader::set_loader(app, &state, id, to, false).await {
                Ok(_) => fixed.push(Fix { kind: "loader", name: "Fabric Loader".into(), from: from.clone(), to: Some(to.clone()), reason: Some(reason.clone()), undo: from.as_ref().map(|v| json!({ "kind": "loader", "version": v })) }),
                Err(e) => remaining.push(format!("{} Fabric Loader {to} couldn't be installed: {e}", describe_left(action))),
            },
            Action::Disable { file, name, reason } => match crate::content::content_set_enabled(app.state(), id.to_owned(), vec![file.clone()], false).await {
                Ok(()) => fixed.push(Fix { kind: "disabled", name: name.clone(), from: None, to: None, reason: Some(reason.clone()), undo: Some(json!({ "kind": "enable", "file": file })) }),
                Err(e) => remaining.push(format!("{} It couldn't be switched off: {e}", describe_left(action))),
            },
            Action::Update { .. } => updates.push(action),
            Action::UseVersion { file, name, for_file, for_name, reason } => match crate::content::use_required_build(app, &state, id, file, for_file).await {
                Ok(Some((title, from, to, project_id))) => fixed.push(Fix {
                    kind: "updated",
                    name: title,
                    from: Some(from),
                    to: Some(to),
                    reason: Some(format!("the version {for_name} is made for ({name} {reason})")),
                    undo: Some(json!({ "kind": "rollback", "projectId": project_id })),
                }),
                Ok(None) => remaining.push(format!("{} Remove {for_name} or {name}, or add the {name} version {for_name} is made for from the Library.", describe_left(action))),
                Err(e) => remaining.push(format!("{} The {name} version {for_name} is made for couldn't be put in: {e}", describe_left(action))),
            },
            Action::UseMatching { file, name, predicate, for_name, .. } => match crate::content::use_matching_build(app, &state, id, file, predicate, for_name).await {
                Ok(Some((title, from, to, project_id))) => fixed.push(Fix {
                    kind: "updated",
                    name: title,
                    from: Some(from),
                    to: Some(to),
                    reason: Some(format!("the build {for_name} takes (Flint had put in a newer one)")),
                    undo: Some(json!({ "kind": "rollback", "projectId": project_id })),
                }),
                Ok(None) => remaining.push(format!("{} Modrinth has no {name} build for this Minecraft that it takes: remove {for_name}, or add a {name} build it takes.", describe_left(action))),
                Err(e) => remaining.push(format!("{} The {name} build it takes couldn't be put in: {e}", describe_left(action))),
            },
            Action::Install { id: dep, needed_by } => installs.push((dep.clone(), needed_by.clone())),
            Action::Memory { from, to, reason } => {
                let before = profile.memory_mb;
                match update_profile(&state, id, |p| p.memory_mb = Some(*to)).await {
                    Ok(_) => fixed.push(Fix { kind: "memory", name: "Memory".into(), from: Some(format!("{} GB", *from as f64 / 1024.0)), to: Some(format!("{} GB", *to as f64 / 1024.0)), reason: Some(reason.clone()), undo: Some(json!({ "kind": "memory", "memoryMb": before })) }),
                    Err(e) => remaining.push(e),
                }
            }
            Action::UseFlintJava { path } => {
                let _guard = state.file_lock.lock().await;
                let mut settings = load_settings(&state);
                settings["javaPath"] = json!("");
                match write_json(&state.paths.settings(), &settings) {
                    Ok(()) => fixed.push(Fix { kind: "java", name: "Java".into(), from: None, to: None, reason: Some("the custom Java in Settings is too old for this version".into()), undo: Some(json!({ "kind": "javaPath", "path": path })) }),
                    Err(e) => remaining.push(e),
                }
            }
            Action::CheckFiles => check_files = true,
            Action::ResetConfig { file, reason } => match reset_config(&state.paths.profile_dir(id), file) {
                Ok(Some(backup)) => fixed.push(Fix { kind: "reset", name: file.clone(), from: None, to: None, reason: Some(reason.clone()), undo: Some(json!({ "kind": "restoreFile", "file": file, "backup": backup })) }),
                Ok(None) => {}
                Err(e) => remaining.push(e),
            },
            Action::InstallRosetta => match crate::rosetta::install().await {
                Ok(()) => fixed.push(Fix { kind: "rosetta", name: "Rosetta 2".into(), from: None, to: None, reason: Some(format!("Minecraft {} runs through it on Apple silicon", profile.game_version)), undo: None }),
                Err(e) => remaining.push(e),
            },
        }
    }
    if !updates.is_empty() {
        let files: Vec<String> = updates.iter().filter_map(|a| if let Action::Update { file, .. } = a { Some(file.clone()) } else { None }).collect();
        let fresh = find_profile(&state, id)?;
        let (updated, added) = match crate::content::updates::update_for_repair(app, &state, &fresh, &files).await {
            Ok(u) => u,
            Err(e) => {
                eprintln!("[flint] repair: updates couldn't be checked: {e}");
                Default::default()
            }
        };
        let updated_names: Vec<String> = updated.iter().filter_map(|u| u["title"].as_str().map(str::to_owned)).collect();
        for a in &added {
            if let Some(title) = a["title"].as_str() {
                fixed.push(Fix { kind: "installed", name: title.to_owned(), from: None, to: None, reason: Some(format!("needed by {}", names(&updated_names))), undo: None });
            }
        }
        for action in updates {
            let Action::Update { file, name, reason, otherwise } = action else { continue };
            if let Some(u) = updated.iter().find(|u| u["fileName"].as_str() == Some(file.as_str())) {
                fixed.push(Fix {
                    kind: "updated",
                    name: u["title"].as_str().unwrap_or(name).to_owned(),
                    from: u["from"].as_str().map(str::to_owned),
                    to: u["to"].as_str().map(str::to_owned),
                    reason: Some(reason.clone()),
                    undo: u["projectId"].as_str().map(|p| json!({ "kind": "rollback", "projectId": p })),
                });
                continue;
            }
            let Some((off_file, off_name)) = otherwise else { continue };
            let why = if off_file == file { format!("{reason}, and no build of it for Minecraft {} was found", profile.game_version) } else { format!("needs a newer {name}, and none was found for Minecraft {}", profile.game_version) };
            match crate::content::content_set_enabled(app.state(), id.to_owned(), vec![off_file.clone()], false).await {
                Ok(()) => fixed.push(Fix { kind: "disabled", name: off_name.clone(), from: None, to: None, reason: Some(why), undo: Some(json!({ "kind": "enable", "file": off_file })) }),
                Err(e) => remaining.push(format!("{off_name}: {why}. It couldn't be switched off: {e}")),
            }
        }
    }
    // Jars the player put in that Fabric can't even read (damaged, a broken fabric.mod.json): switched off, never deleted.
    if fabric {
        let mods_dir = state.paths.profile_dir(id).join("mods");
        let tracked: Vec<String> = crate::content::load(&state, id).into_iter().filter(|e| e.kind == "mod").map(|e| e.file_name).collect();
        for (file, why) in crate::custommods::unloadable(&mods_dir, &tracked) {
            match crate::content::content_set_enabled(app.state(), id.to_owned(), vec![file.clone()], false).await {
                Ok(()) => fixed.push(Fix { kind: "disabled", name: file.clone(), from: None, to: None, reason: Some(why), undo: Some(json!({ "kind": "enable", "file": file })) }),
                Err(e) => remaining.push(format!("{file}: {why}. It couldn't be switched off: {e}")),
            }
        }
    }
    // What's missing is read again after the updates and switch-offs: a mod switched off may have been what needed it.
    if fabric {
        let fresh = find_profile(&state, id)?;
        let now = gather(&state, &fresh, list.clone(), Vec::new());
        let present: Vec<ModJar> = now.mods.clone();
        let mut wanted: Vec<(String, String)> = crate::perfcore::missing_dependencies(&present).into_iter().map(|m| (m.id, names(&m.needed_by))).collect();
        for (dep, by) in installs {
            if !wanted.iter().any(|(d, _)| *d == dep) && provider(&present, &dep).is_none() {
                wanted.push((dep, by));
            }
        }
        if !wanted.is_empty() {
            let got = crate::content::install_for_repair(app, &state, id, &wanted).await.unwrap_or_else(|e| {
                eprintln!("[flint] repair: install failed: {e}");
                Vec::new()
            });
            for (dep, by) in &wanted {
                match got.iter().find(|(d, _)| d == dep) {
                    Some((_, title)) => fixed.push(Fix { kind: "installed", name: title.clone(), from: None, to: None, reason: Some(format!("needed by {by}")), undo: None }),
                    None => remaining.push(format!("{by} needs “{dep}”, and Modrinth has no build of it for Minecraft {}. Add it from the Library or CurseForge, or switch off {by}.", profile.game_version)),
                }
            }
        }
    }
    if check_files || actions.is_empty() {
        step(app, id, "files");
        match crate::game::profile_install(app.clone(), app.state(), id.to_owned(), Some(true)).await {
            Ok(()) => {
                if check_files {
                    fixed.push(Fix { kind: "files", name: "Game files".into(), from: None, to: None, reason: None, undo: None });
                }
            }
            Err(e) => remaining.push(e),
        }
    }

    // Checked again: whatever the rules still find is said as it is.
    step(app, id, "verify");
    if fabric {
        let fresh = find_profile(&state, id)?;
        let (left, unresolved) = plan(&gather(&state, &fresh, list, Vec::new()));
        for a in left.iter().filter(|a| !matches!(a, Action::CheckFiles | Action::Update { otherwise: None, .. })) {
            let line = describe_left(a);
            if !remaining.contains(&line) {
                remaining.push(line);
            }
        }
        for u in unresolved {
            if !remaining.contains(&u) {
                remaining.push(u);
            }
        }
    }
    step(app, id, "done");
    // Fixed: the profile shows ready (Play starts it) instead of the old failure.
    if !fixed.is_empty() && state.profile_states.lock().unwrap().get(id).is_some_and(|s| s["state"] == "error") {
        crate::game::emit_ready(app, &state, id);
    }
    let log_says = (fixed.is_empty()).then(|| crate::diagnostics::summarize(&text, crash.as_ref().map(|c| c.1.as_str()), None, true)).filter(|s| !s.is_empty());
    Ok(json!({
        "fixed": fixed,
        "remaining": remaining,
        "logSays": log_says,
        "logFile": crash.as_ref().map(|c| json!({ "folder": "crash-reports", "name": c.0 })).unwrap_or_else(|| json!({ "folder": "logs", "name": "flint-launch.log" })),
        "details": crate::diagnostics::details(&text, crash.as_ref().map(|(n, t)| (n.as_str(), t.as_str()))),
    }))
}

/// Puts back one change Repair made (the card's Undo).
#[tauri::command]
pub async fn profile_repair_undo(app: AppHandle, state: State<'_, AppState>, id: String, undo: Value) -> CmdResult<()> {
    find_profile(&state, &id)?;
    match undo["kind"].as_str() {
        Some("loader") => {
            let version = undo["version"].as_str().ok_or("Nothing to undo")?;
            loader::set_loader(&app, &state, &id, version, false).await.map(|_| ())
        }
        Some("enable") => {
            let file = undo["file"].as_str().ok_or("Nothing to undo")?;
            crate::content::content_set_enabled(state, id, vec![file.to_owned()], true).await
        }
        Some("rollback") => {
            let project = undo["projectId"].as_str().ok_or("Nothing to undo")?;
            crate::content::content_rollback(state, id, "mod".into(), project.to_owned(), None).await
        }
        Some("memory") => update_profile(&state, &id, |p| p.memory_mb = undo["memoryMb"].as_u64()).await.map(|_| ()),
        Some("restoreFile") => {
            let file = undo["file"].as_str().ok_or("Nothing to undo")?;
            let backup = undo["backup"].as_str().ok_or("Nothing to undo")?;
            if backup != format!("{file}.flint-backup") || !settings_file(file) {
                return Err("Nothing to undo".into());
            }
            let dir = state.paths.profile_dir(&id);
            std::fs::rename(dir.join(backup), dir.join(file)).map_err(|e| format!("{file} couldn't be put back: {e}"))
        }
        Some("javaPath") => {
            let path = undo["path"].as_str().ok_or("Nothing to undo")?;
            let _guard = state.file_lock.lock().await;
            let mut settings = load_settings(&state);
            settings["javaPath"] = json!(path);
            write_json(&state.paths.settings(), &settings)
        }
        _ => Err("Nothing to undo".into()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The owner's case: a 1.21.11 profile on Fabric Loader 0.19.2, word for word as Fabric 0.19.2 logged it in Flint's QA
    /// run (FlintQA/repair-105, 2026-11-14).
    const OWNER_LOG: &str = "[13:44:02] [main/INFO]: Immediate reason: [HARD_DEP_NO_CANDIDATE flintclient 1.0.4 {depends fabricloader @ [>=0.19.5]}, ROOT_FORCELOAD_SINGLE flintclient 1.0.4]
[13:44:02] [main/INFO]: Reason: [HARD_DEP flintclient 1.0.4 {depends fabricloader @ [>=0.19.5]}]
[13:44:02] [main/INFO]: Fix: add [], remove [], replace [[flintclient 1.0.4] -> add:flintclient 1 ([(-∞,∞)])]
[13:44:02] [main/ERROR]: Incompatible mods found!
net.fabricmc.loader.impl.FormattedException: Some of your mods are incompatible with the game or each other!
A potential solution has been determined, this may resolve your problem:
	 - Replace mod 'Flint Client' (flintclient) 1.0.4 with any version that is compatible with:
		 - fabricloader 0.19.2
More details:
	 - Mod 'Flint Client' (flintclient) 1.0.4 requires version 0.19.5 or later of mod 'Fabric Loader' (fabricloader), but only the wrong version is present: 0.19.2!
	at net.fabricmc.loader.impl.FormattedException.ofLocalized(FormattedException.java:51)
";

    fn jar(file: &str, id: &str, version: &str, depends: Value) -> ModJar {
        ModJar {
            file: file.into(),
            id: id.into(),
            name: id.to_uppercase(),
            version: version.into(),
            requires: depends.as_object().map(|o| o.iter().map(|(k, v)| (k.clone(), v.clone())).collect()).unwrap_or_default(),
            depends: depends.as_object().map(|o| o.keys().filter(|k| !BUILT_IN.contains(&k.as_str())).cloned().collect()).unwrap_or_default(),
            ..Default::default()
        }
    }

    fn meta() -> Vec<(String, bool)> {
        [("0.19.6-beta.1", false), ("0.19.5", true), ("0.19.4", true), ("0.19.2", true), ("0.16.14", true)].iter().map(|(v, s)| ((*v).to_owned(), *s)).collect()
    }

    fn profile(mods: Vec<ModJar>, clues: Vec<Clue>) -> Input {
        Input { game: "1.21.11".into(), loader: Some("0.19.2".into()), loader_list: meta(), flint: Some(json!(">=0.19.5")), mods, clues, memory_mb: 4096, max_memory_mb: 12288, recommended_mb: 4096, ..Default::default() }
    }

    #[test]
    fn reads_the_owners_fabric_message() {
        let clues = read_clues(OWNER_LOG);
        assert_eq!(
            clues,
            [Clue::Requires { mod_name: "Flint Client".into(), mod_id: Some("flintclient".into()), dep: "fabricloader".into(), wants: Some(">=0.19.5".into()), present: Some("0.19.2".into()) }]
        );
        // As Home showed it (diagnostics::summarize) and as the owner quoted it.
        let home = "Fabric couldn't start this profile: Flint Client requires version 0.19.5 or later of fabricloader, but only the wrong version is present: 0.19.2.";
        assert!(matches!(&read_clues(home)[0], Clue::Requires { mod_name, dep, wants: Some(w), .. } if mod_name == "Flint Client" && dep == "fabricloader" && w == ">=0.19.5"));
        assert!(matches!(&read_clues("Flint Client requires version 0.19.5 or later of fabricloader…")[0], Clue::Requires { dep, .. } if dep == "fabricloader"));
    }

    #[test]
    fn the_owners_case_moves_the_loader_to_the_newest_stable_that_fits() {
        let (actions, left) = plan(&profile(vec![], read_clues(OWNER_LOG)));
        assert_eq!(actions, [Action::SetLoader { from: Some("0.19.2".into()), to: "0.19.5".into(), reason: "Flint Client needs 0.19.5 or newer".into() }]);
        assert!(left.is_empty());
        // Even without the log (a nested jar's requirement only Fabric saw), the static check alone finds it.
        let (actions, _) = plan(&profile(vec![], vec![]));
        assert!(matches!(&actions[0], Action::SetLoader { to, .. } if to == "0.19.5"));
        // And 1.8.9 (Ornithe, Flint needs 0.20.1): no listed version fits, so nothing is guessed.
        let mut old = profile(vec![], vec![]);
        old.flint = Some(json!(">=0.20.1"));
        let (actions, left) = plan(&old);
        assert!(actions.is_empty() && left[0].contains("no Fabric Loader"), "{left:?}");
    }

    #[test]
    fn reads_missing_mods_clashes_and_wrong_versions_from_fabric() {
        let log = "More details:
\t - Mod 'AppleSkin' (appleskin) 3.0.8+mc1.21.11 requires any version of fabric-api, which is missing!
\t - Mod 'Sodium Extra' (sodium-extra) 0.6.0 requires version 0.6.0 or later of mod 'Sodium' (sodium), but only the wrong version is present: 0.5.8!
\t - Mod 'Old HUD' (oldhud) 1.0 requires version 1.20.1 of minecraft, but only the wrong version is present: 1.21.11!
\t - Mod 'Sodium' (sodium) 0.6.0 is incompatible with any version of optifabric, yet a conflicting version is present: 1.14.3!
";
        let clues = read_clues(log);
        assert_eq!(clues.len(), 4, "{clues:?}");
        assert!(matches!(&clues[0], Clue::Requires { dep, present: None, wants: Some(w), .. } if dep == "fabric-api" && w == "*"));
        assert!(matches!(&clues[1], Clue::Requires { dep, present: Some(p), .. } if dep == "sodium" && p == "0.5.8"));
        assert!(matches!(&clues[2], Clue::Requires { dep, mod_id: Some(m), .. } if dep == "minecraft" && m == "oldhud"));
        assert!(matches!(&clues[3], Clue::Breaks { dep, .. } if dep == "optifabric"));
    }

    #[test]
    fn a_missing_mod_is_installed() {
        let mods = vec![jar("appleskin.jar", "appleskin", "3.0.8", json!({"fabric-api": "*", "minecraft": "1.21.11"}))];
        let mut p = profile(mods, vec![]);
        p.loader = Some("0.19.5".into());
        let (actions, left) = plan(&p);
        assert_eq!(actions, [Action::Install { id: "fabric-api".into(), needed_by: "APPLESKIN".into() }]);
        assert!(left.is_empty());
    }

    #[test]
    fn a_mod_for_another_version_is_updated_or_else_switched_off() {
        let mods = vec![jar("oldhud.jar", "oldhud", "1.0", json!({"minecraft": "~1.20"}))];
        let mut p = profile(mods, vec![]);
        p.loader = Some("0.19.5".into());
        let (actions, _) = plan(&p);
        assert_eq!(actions, [Action::Update { file: "oldhud.jar".into(), name: "OLDHUD".into(), reason: "made for Minecraft 1.20 or a compatible newer one".into(), otherwise: Some(("oldhud.jar".into(), "OLDHUD".into())) }]);
    }

    /// QA r21m: Sodium 0.9.3 (`breaks: { iris: "<=1.12.0" }`) next to Iris 1.11.7, which requires Sodium. Switching either
    /// off leaves the other short, so Repair puts in the Sodium build Iris names instead.
    #[test]
    fn a_clash_with_a_mod_that_needs_the_declarer_uses_the_build_it_names() {
        let mut sodium = jar("sodium-fabric-0.9.3+mc26.3.jar", "sodium", "0.9.3+mc26.3", json!({"minecraft": "26.3.x"}));
        sodium.name = "Sodium".into();
        sodium.breaks.insert("iris".into(), json!("<=1.12.0"));
        let mut iris = jar("iris-fabric-1.11.7+mc26.3.jar", "iris", "1.11.7+mc26.3", json!({"sodium": ["0.9.x"]}));
        iris.name = "Iris".into();
        let mut p = profile(vec![sodium, iris.clone()], vec![]);
        p.game = "26.3".into();
        p.loader = Some("0.19.5".into());
        let (actions, left) = plan(&p);
        assert_eq!(
            actions,
            [Action::UseVersion {
                file: "sodium-fabric-0.9.3+mc26.3.jar".into(),
                name: "Sodium".into(),
                for_file: "iris-fabric-1.11.7+mc26.3.jar".into(),
                for_name: "Iris".into(),
                reason: "doesn't work with Iris 1.11.7+mc26.3 (Sodium rules out Iris 1.12.0 or older)".into(),
            }],
            "{left:?}"
        );
        // Sodium 0.9.2 (breaks iris <=1.11.2) with that Iris: nothing to fix.
        let mut fine = jar("sodium-fabric-0.9.2+mc26.3.jar", "sodium", "0.9.2+mc26.3", json!({"minecraft": "26.3.x"}));
        fine.breaks.insert("iris".into(), json!("<=1.11.2"));
        let mut p = profile(vec![fine, iris], vec![]);
        p.game = "26.3".into();
        p.loader = Some("0.19.5".into());
        assert_eq!(plan(&p).0, []);
    }

    #[test]
    fn an_outdated_dependency_is_updated_and_a_clash_keeps_the_players_mod() {
        let mut sodium = jar("sodium.jar", "sodium", "0.5.8", json!({}));
        sodium.breaks.insert("optifabric".into(), json!("*"));
        let mods = vec![
            sodium,
            jar("extra.jar", "sodium-extra", "0.6.0", json!({"sodium": ">=0.6.0"})),
            jar("optifabric.jar", "optifabric", "1.14.3", json!({})),
        ];
        let mut p = profile(mods, vec![]);
        p.loader = Some("0.19.5".into());
        p.flint_added = vec!["sodium.jar".into()];
        let (actions, _) = plan(&p);
        // Sodium came with Flint's performance set and clashes with the player's OptiFabric: Sodium goes, and then nothing
        // asks Sodium Extra's question any more but its missing Sodium, which an install would bring back, so the
        // player's choice stands as the plan's: OptiFabric stays.
        assert!(actions.iter().any(|a| matches!(a, Action::Disable { file, .. } if file == "sodium.jar")), "{actions:?}");
        // Without the clash, the older Sodium is updated for Sodium Extra.
        let mods = vec![jar("sodium.jar", "sodium", "0.5.8", json!({})), jar("extra.jar", "sodium-extra", "0.6.0", json!({"sodium": ">=0.6.0"}))];
        let mut p = profile(mods, vec![]);
        p.loader = Some("0.19.5".into());
        let (actions, _) = plan(&p);
        assert!(matches!(&actions[0], Action::Update { file, otherwise: Some((off, _)), .. } if file == "sodium.jar" && off == "extra.jar"), "{actions:?}");
    }

    /// Voxy 0.2.16-beta (put in by the player) takes Sodium 0.8.4 to 0.8.12; Flint's performance set had brought Sodium
    /// 0.8.15. Repair changes Flint's Sodium to a build Voxy takes; it never switches the player's Voxy off for it. A Sodium
    /// the player put in is still left to the player's mod's update, as before.
    #[test]
    fn a_performance_set_mod_newer_than_the_players_mod_takes_changes_not_the_players_mod() {
        let takes = json!(["=0.8.4", "=0.8.6", "=0.8.7", "=0.8.11", "=0.8.12"]);
        let mods = vec![jar("sodium-fabric-0.8.15+mc1.21.11.jar", "sodium", "0.8.15+mc1.21.11", json!({})), jar("voxy-0.2.16-beta+1.21.11.jar", "voxy", "0.2.16-beta", json!({ "sodium": takes }))];
        let mut p = profile(mods.clone(), vec![]);
        p.loader = Some("0.19.5".into());
        p.flint_added = vec!["sodium-fabric-0.8.15+mc1.21.11.jar".into()];
        let (actions, left) = plan(&p);
        assert_eq!(
            actions,
            [Action::UseMatching {
                file: "sodium-fabric-0.8.15+mc1.21.11.jar".into(),
                name: "SODIUM".into(),
                predicate: takes.clone(),
                for_file: "voxy-0.2.16-beta+1.21.11.jar".into(),
                for_name: "VOXY".into(),
                reason: format!("needs SODIUM {}", fabricver::describe(&takes)),
            }],
            "{left:?}"
        );
        let mut own = profile(mods, vec![]);
        own.loader = Some("0.19.5".into());
        let (actions, _) = plan(&own);
        assert!(matches!(&actions[0], Action::Update { file, .. } if file == "voxy-0.2.16-beta+1.21.11.jar"), "{actions:?}");
    }

    #[test]
    fn a_build_named_for_another_minecraft_is_updated_when_its_source_has_one() {
        // AppleSkin's 1.20.1 build declares no Minecraft version, only its version name says it.
        let mods = vec![jar("appleskin-fabric-mc1.20.1-2.5.2.jar", "appleskin", "2.5.2+mc1.20.1", json!({"fabric-api": "*"})), jar("fabric-api.jar", "fabric-api", "0.141.6+1.21.11", json!({}))];
        let mut p = profile(mods, vec![]);
        p.loader = Some("0.19.5".into());
        let (actions, _) = plan(&p);
        assert_eq!(actions, [Action::Update { file: "appleskin-fabric-mc1.20.1-2.5.2.jar".into(), name: "APPLESKIN".into(), reason: "made for Minecraft 1.20.1".into(), otherwise: None }]);
        assert_eq!(named_minecraft("0.8.14+mc1.21.11").as_deref(), Some("1.21.11"));
        assert_eq!(named_minecraft("3.11.6"), None);
        assert_eq!(named_minecraft("1.0.0+build.12"), None);
        assert!(same_line("1.21", "1.21.11") && !same_line("1.21.1", "1.21.11"));
    }

    #[test]
    fn two_copies_keep_the_newer() {
        let mods = vec![jar("zoom-1.0.jar", "zoom", "1.0.0", json!({})), jar("zoom-1.2.jar", "zoom", "1.2.0", json!({}))];
        let mut p = profile(mods, vec![]);
        p.loader = Some("0.19.5".into());
        let (actions, _) = plan(&p);
        assert!(matches!(&actions[0], Action::Disable { file, .. } if file == "zoom-1.0.jar"), "{actions:?}");
    }

    #[test]
    fn old_not_enough_crashes_is_switched_off() {
        // QA r21m-119-compat-many-1: Fabulously Optimized 4.0.0-beta.12 for 1.19 pins Loader 0.14.8, Flint starts 0.19.5, and
        // NEC 4.1.6+1.19 crashes at start (its game log as Repair reads it).
        let log = "[main/ERROR]: Minecraft has crashed!
net.fabricmc.loader.impl.FormattedException: java.lang.NoClassDefFoundError: net/fabricmc/mapping/reader/v2/TinyVisitor
Caused by: java.lang.NoClassDefFoundError: net/fabricmc/mapping/reader/v2/TinyVisitor
\tat net.minecraft.client.main.Main.handler$dam000$notenoughcrashes$asSoonAsPossible(Main.java:1017) ~[1.19.jar:?]";
        let nec = jar("notenoughcrashes-4.1.6+1.19-fabric.jar", "notenoughcrashes", "4.1.6+1.19", json!({ "fabricloader": ">=0.12.0", "minecraft": "1.19.x" }));
        let mut p = profile(vec![nec, jar("sodium.jar", "sodium", "0.4.2+build.16", json!({}))], read_clues(log));
        p.game = "1.19".into();
        p.loader = Some("0.14.8".into());
        p.flint = Some(json!(">=0.19.5"));
        let (actions, _) = plan(&p);
        let off: Vec<_> = actions.iter().filter(|a| matches!(a, Action::Disable { .. } | Action::Update { .. })).collect();
        assert_eq!(off.len(), 1, "{actions:?}");
        assert!(matches!(off[0], Action::Disable { file, reason, .. } if file == "notenoughcrashes-4.1.6+1.19-fabric.jar" && reason == "4.1.6+1.19 is too old for Fabric Loader 0.19 (it crashes at start)"), "{actions:?}");

        // 5.0.0+1.19.2 (and 4.3.0 on) runs on today's loader: left alone.
        let mut fine = profile(vec![jar("nec5.jar", "notenoughcrashes", "5.0.0+1.19.2", json!({}))], vec![]);
        fine.game = "1.19.2".into();
        fine.loader = Some("0.19.5".into());
        assert!(plan(&fine).0.is_empty(), "{:?}", plan(&fine).0);
    }

    #[test]
    fn a_crash_names_the_mod_to_update() {
        let report = "---- Minecraft Crash Report ----
Description: Initializing game

org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered
Caused by: org.spongepowered.asm.mixin.throwables.MixinApplyError: Mixin [badmod.mixins.json:TitleMixin from mod badmod] from phase [DEFAULT] in config [badmod.mixins.json] FAILED during APPLY
Suspected Mods:
\tBad Mod (badmod)
\tFabric API (fabric-api)
";
        let clues = read_clues(report);
        assert!(clues.contains(&Clue::CrashIn { mod_id: "badmod".into() }), "{clues:?}");
        assert!(!clues.contains(&Clue::CrashIn { mod_id: "fabric-api".into() }));
        let mods = vec![jar("badmod.jar", "badmod", "2.0", json!({}))];
        let mut p = profile(mods, clues);
        p.loader = Some("0.19.5".into());
        let (actions, _) = plan(&p);
        assert!(matches!(&actions[0], Action::Update { file, .. } if file == "badmod.jar"));
        assert!(read_clues("Mixin apply for mod lithium failed lithium.mixins.json:Foo").contains(&Clue::CrashIn { mod_id: "lithium".into() }));
    }

    #[test]
    fn java_memory_and_damaged_files() {
        let mut p = profile(vec![], read_clues("java.lang.OutOfMemoryError: Java heap space"));
        p.loader = Some("0.19.5".into());
        assert_eq!(plan(&p).0, [Action::Memory { from: 4096, to: 5120, reason: "Minecraft ran out of memory".into() }]);
        p.clues = read_clues("Error: Could not reserve enough space for object heap");
        p.memory_mb = 8192;
        assert_eq!(plan(&p).0, [Action::Memory { from: 8192, to: 4096, reason: "Java couldn't reserve that much memory".into() }]);
        p.clues = read_clues("java.lang.UnsupportedClassVersionError: net/minecraft/client/main/Main has been compiled by a more recent version of the Java Runtime");
        p.custom_java = Some("C:/java8/bin/javaw.exe".into());
        assert_eq!(plan(&p).0, [Action::UseFlintJava { path: "C:/java8/bin/javaw.exe".into() }]);
        p.custom_java = None;
        assert_eq!(plan(&p).0, [Action::CheckFiles]);
        p.clues = read_clues("java.util.zip.ZipException: invalid LOC header (bad signature)\nError: Could not find or load main class net.fabricmc.loader.impl.launch.knot.KnotClient");
        assert_eq!(plan(&p).0, [Action::CheckFiles]);
    }

    #[test]
    fn reads_real_jars_from_a_profile() {
        let dir = crate::core::TestDir::new();
        crate::perfcore::test_jar(&dir.0, "appleskin.jar", r#"{"id":"appleskin","name":"AppleSkin","version":"3.0.8","depends":{"fabricloader":">=0.16.0","fabric-api":"*","minecraft":"1.21.11"}}"#);
        crate::perfcore::test_jar(&dir.0, "oldmod.jar", r#"{"id":"oldmod","name":"Old Mod","version":"1.0","depends":{"minecraft":["1.20","1.20.1"]}}"#);
        let mods = crate::perfcore::scan_mods(&dir.0);
        let (actions, _) = plan(&profile(mods, read_clues(OWNER_LOG)));
        assert!(matches!(&actions[0], Action::SetLoader { to, .. } if to == "0.19.5"));
        assert!(actions.iter().any(|a| matches!(a, Action::Update { file, reason, .. } if file == "oldmod.jar" && reason == "made for Minecraft 1.20 or 1.20.1")), "{actions:?}");
        assert!(actions.iter().any(|a| matches!(a, Action::Install { id, needed_by } if id == "fabric-api" && needed_by == "AppleSkin")), "{actions:?}");
    }

    #[test]
    fn broken_settings_files_are_found_and_reset() {
        let log = "[12:00:01] [Render thread/ERROR]: Failed to load options\njava.lang.NumberFormatException: For input string: \"x\"\n\
[12:00:02] [main/ERROR]: Failed to load config file\ncom.google.gson.JsonSyntaxException: Unterminated object at line 3 path $.a\n\tat C:\\Users\\p\\profiles\\a\\config\\sodium-options.json\n\
[12:00:03] [main/WARN]: Error loading config for ../evil: config/../../evil.json";
        let clues = read_clues(log);
        assert!(clues.contains(&Clue::BrokenConfig { file: "options.txt".into() }), "{clues:?}");
        assert!(clues.contains(&Clue::BrokenConfig { file: "config/sodium-options.json".into() }), "{clues:?}");
        assert!(!clues.iter().any(|c| matches!(c, Clue::BrokenConfig { file } if file.contains(".."))), "{clues:?}");
        assert_eq!(config_path("reading myconfig/a.json"), None);
        assert_eq!(config_path("at config/iris.properties."), Some("config/iris.properties".into()));
        assert_eq!(config_path("config/folder"), None);

        let mut p = profile(vec![], vec![Clue::BrokenConfig { file: "options.txt".into() }]);
        p.loader = Some("0.19.5".into());
        assert_eq!(plan(&p).0, [Action::ResetConfig { file: "options.txt".into(), reason: "Minecraft couldn't read its settings file".into() }]);

        let dir = std::env::temp_dir().join(format!("flint-repair-reset-{}", std::process::id()));
        std::fs::create_dir_all(dir.join("config")).unwrap();
        std::fs::write(dir.join("options.txt"), "fov:x").unwrap();
        assert_eq!(reset_config(&dir, "options.txt").unwrap(), Some("options.txt.flint-backup".into()));
        assert!(!dir.join("options.txt").exists() && dir.join("options.txt.flint-backup").exists());
        assert_eq!(reset_config(&dir, "config/none.json").unwrap(), None);
        for bad in ["../options.txt", "config/../../x.json", "saves/World/level.dat", "C:/x/options.txt", "config\\a.json", "config//a.json"] {
            assert!(reset_config(&dir, bad).is_err(), "{bad}");
        }
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn java_driver_and_locked_files() {
        let mut p = profile(vec![], read_clues("Could not start Java: The system cannot find the file specified. (os error 2)"));
        p.loader = Some("0.19.5".into());
        assert_eq!(plan(&p).0, [Action::CheckFiles]);
        p.custom_java = Some("D:/jdk/bin/javaw.exe".into());
        p.clues = read_clues("Could not start Java: x\njava.lang.UnsupportedClassVersionError: y");
        assert_eq!(plan(&p).0, [Action::UseFlintJava { path: "D:/jdk/bin/javaw.exe".into() }]);

        let hs_err = "# A fatal error has been detected by the Java Runtime Environment:\n#  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x00007ffb, pid=1, tid=2\n# Problematic frame:\n# C  [atio6axx.dll+0x1a2b3c]";
        for text in [hs_err, "[main/ERROR]: GLFW error 65542: WGL: The driver does not appear to support OpenGL"] {
            p.clues = read_clues(text);
            assert!(p.clues.contains(&Clue::GraphicsDriver), "{text}");
            let (actions, left) = plan(&p);
            assert!(actions.is_empty() && left == [DRIVER_ADVICE.to_owned()], "{actions:?} {left:?}");
        }
        // A plain access violation in Java itself is not blamed on the driver.
        assert!(!read_clues("EXCEPTION_ACCESS_VIOLATION\n# C  [jvm.dll+0x1]").contains(&Clue::GraphicsDriver));

        p.clues = read_clues("java.nio.file.FileSystemException: C:\\p\\logs\\latest.log: The process cannot access the file because it is being used by another process");
        assert_eq!(plan(&p).1, [IN_USE_ADVICE.to_owned()]);
        p.clues = read_clues("net.minecraft.util.DirectoryLock$LockException: /saves/World/session.lock: already locked (possibly by other Minecraft instance?)");
        assert_eq!(plan(&p).1, [IN_USE_ADVICE.to_owned()]);
    }

    #[test]
    fn missing_rosetta_is_installed_and_nothing_else_is_touched() {
        let mut p = profile(vec![], Vec::new());
        p.loader = Some("0.19.5".into());
        p.custom_java = Some("/Library/Java/bin/java".into());
        // Flint's own message before the download, and macOS's when an Intel Java is started without Rosetta.
        for text in [crate::rosetta::missing_message("1.8.9"), "Could not start Java: Bad CPU type in executable (os error 86)\njava.lang.OutOfMemoryError".to_owned()] {
            p.clues = read_clues(&text);
            assert_eq!(p.clues, [Clue::RosettaMissing], "{text}");
            assert_eq!(plan(&p), (vec![Action::InstallRosetta], Vec::new()), "no Java switch, file check or memory change: {text}");
        }
    }
}
