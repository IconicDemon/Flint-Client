//! Mods the player brings themselves: a Fabric `.jar` from a GitHub release, a CurseForge-only download, a build of
//! their own, anything Modrinth doesn't know. They go into a profile three ways, and all three are kept and launched:
//!
//! - dropped on a profile's Content tab or picked with Add from file (`content_add_files`, `content_pick_mod_files`);
//! - put into the profile's `mods` folder by hand (listed with `issue`, checked before Play by `launch_problems`).
//!
//! Each jar is read (never run): its `fabric.mod.json` says what it is and what it needs (`depends` on `minecraft`,
//! `fabricloader` and `java`, judged as Fabric does with `fabricver`). A jar that fits goes in switched on; one made for
//! another Minecraft or a Java no launch can use goes in switched off with the reason (the player may still keep it, or
//! switch it on); a file that isn't a Fabric mod (a Quilt-only, Forge or NeoForge mod, a plain library, a damaged or
//! half-downloaded file) isn't added and the player is told why. Nothing here deletes a player's jar: a jar replaced by
//! one the player adds is switched off (another copy of the same mod) or kept in `mods/.flint-replaced` (same file name).

use crate::core::*;
use crate::data::{find_profile, Profile};
use crate::fabricver;
use serde_json::{json, Value};
use std::collections::BTreeMap;
use std::io::Read;
use std::path::{Path, PathBuf};
use tauri::{AppHandle, State};

/// The largest `fabric.mod.json` read, and the largest jar added (Fabric mods are a few MB; the biggest are ~100 MB).
const MAX_MOD_JSON: u64 = 1024 * 1024;
const MAX_JAR: u64 = 1024 * 1024 * 1024;
/// The most files one add takes.
const MAX_FILES: usize = 200;
/// The newest Java Flint can run a game on (a launch is raised to it for mods built for newer Java than the line's).
const NEWEST_JAVA: u64 = 25;
const DISABLED: &str = ".disabled";
const REPLACED: &str = ".flint-replaced";

/// A Fabric mod as its jar describes itself.
#[derive(Clone, Debug, Default, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct FabricMod {
    pub id: String,
    pub name: String,
    pub version: String,
    pub provides: Vec<String>,
    /// Its whole `depends`: id → predicate.
    pub requires: BTreeMap<String, Value>,
    /// The Java major version its classes are compiled for (0: not known).
    pub class_java: u64,
    /// `environment: "server"`: Minecraft's client never loads it.
    pub server_only: bool,
}

impl FabricMod {
    pub fn ids(&self) -> impl Iterator<Item = &str> {
        std::iter::once(self.id.as_str()).chain(self.provides.iter().map(String::as_str))
    }
}

/// What a file is, when it isn't a Fabric mod Flint can add: the reason, in the player's words.
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub enum NotAMod {
    /// Not a readable jar (damaged, half downloaded, or another kind of file renamed).
    Unreadable,
    /// A Fabric mod whose `fabric.mod.json` can't be read: Fabric would stop the game at start.
    BadMetadata(String),
    Quilt,
    Forge,
    NeoForge,
    /// A jar with no mod metadata: a library or a tool.
    Library,
}

impl NotAMod {
    pub fn reason(&self) -> String {
        match self {
            NotAMod::Unreadable => "It isn't a readable .jar file. It may be damaged or not fully downloaded: download it again.".into(),
            NotAMod::BadMetadata(why) => format!("Its fabric.mod.json can't be read ({why}), so Fabric would stop Minecraft from starting. Get a fixed build from its author."),
            NotAMod::Quilt => "It's a Quilt-only mod (quilt.mod.json, no fabric.mod.json). Fabric can't load it: look for its Fabric build.".into(),
            NotAMod::Forge => "It's a Forge mod. Flint runs Fabric, which can't load Forge mods: look for its Fabric build.".into(),
            NotAMod::NeoForge => "It's a NeoForge mod. Flint runs Fabric, which can't load NeoForge mods: look for its Fabric build.".into(),
            NotAMod::Library => "It isn't a Fabric mod (it has no fabric.mod.json). It may be a library another mod bundles, or a tool that isn't a mod.".into(),
        }
    }
}

/// Reads a jar's own description of itself (nothing in it is run).
pub fn inspect(path: &Path) -> Result<FabricMod, NotAMod> {
    let file = std::fs::File::open(path).map_err(|_| NotAMod::Unreadable)?;
    inspect_reader(std::io::BufReader::new(file))
}

pub fn inspect_reader<R: Read + std::io::Seek>(reader: R) -> Result<FabricMod, NotAMod> {
    let mut archive = zip::ZipArchive::new(reader).map_err(|_| NotAMod::Unreadable)?;
    if let Some(bytes) = read_entry(&mut archive, "fabric.mod.json") {
        let mut found = parse_mod_json(&bytes).map_err(NotAMod::BadMetadata)?;
        found.class_java = class_java(&mut archive);
        return Ok(found);
    }
    let has = |archive: &mut zip::ZipArchive<R>, name: &str| archive.by_name(name).is_ok();
    if has(&mut archive, "quilt.mod.json") {
        Err(NotAMod::Quilt)
    } else if has(&mut archive, "META-INF/neoforge.mods.toml") {
        Err(NotAMod::NeoForge)
    } else if has(&mut archive, "META-INF/mods.toml") || has(&mut archive, "mcmod.info") {
        Err(NotAMod::Forge)
    } else {
        Err(NotAMod::Library)
    }
}

fn read_entry<R: Read + std::io::Seek>(archive: &mut zip::ZipArchive<R>, name: &str) -> Option<Vec<u8>> {
    let entry = archive.by_name(name).ok()?;
    let mut bytes = Vec::new();
    entry.take(MAX_MOD_JSON + 1).read_to_end(&mut bytes).ok()?;
    Some(bytes)
}

/// The Java a jar's classes need (major class version less 44), from its first class outside `META-INF/`. 0: none.
fn class_java<R: Read + std::io::Seek>(archive: &mut zip::ZipArchive<R>) -> u64 {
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

/// `fabric.mod.json` as Fabric reads it: a leading byte-order mark is allowed, and so are comments and trailing commas
/// (Fabric's reader is lenient); an `id` is required.
pub fn parse_mod_json(bytes: &[u8]) -> Result<FabricMod, String> {
    let bytes = bytes.strip_prefix(b"\xEF\xBB\xBF").unwrap_or(bytes);
    if bytes.len() as u64 > MAX_MOD_JSON {
        return Err("it is too large".into());
    }
    let json: Value = match serde_json::from_slice(bytes) {
        Ok(v) => v,
        Err(strict) => serde_json::from_str(&lenient(&String::from_utf8_lossy(bytes))).map_err(|_| format!("line {}: {}", strict.line(), short_error(&strict)))?,
    };
    let id = json["id"].as_str().map(str::trim).filter(|id| !id.is_empty()).ok_or("it names no mod id")?.to_owned();
    let text = |v: &Value| v.as_str().map(str::trim).filter(|s| !s.is_empty()).map(|s| s.chars().take(120).collect::<String>());
    Ok(FabricMod {
        name: text(&json["name"]).unwrap_or_else(|| id.clone()),
        version: text(&json["version"]).unwrap_or_default(),
        provides: json["provides"].as_array().into_iter().flatten().filter_map(Value::as_str).map(str::to_owned).collect(),
        requires: json["depends"].as_object().map(|o| o.iter().map(|(k, v)| (k.clone(), v.clone())).collect()).unwrap_or_default(),
        class_java: 0,
        server_only: json["environment"] == "server",
        id,
    })
}

fn short_error(e: &serde_json::Error) -> String {
    let text = e.to_string();
    text.split(" at line").next().unwrap_or(&text).to_owned()
}

/// JSON with `//` and `/* */` comments and trailing commas taken out (outside strings).
fn lenient(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let chars: Vec<char> = text.chars().collect();
    let (mut i, mut in_string) = (0, false);
    while i < chars.len() {
        let c = chars[i];
        if in_string {
            // A raw line break or tab inside a string (Euphoria Patcher's multi-line description): Fabric's reader takes it.
            if c.is_control() && (c as u32) < 0x20 {
                match c {
                    '\n' => out.push_str("\\n"),
                    '\r' => out.push_str("\\r"),
                    '\t' => out.push_str("\\t"),
                    _ => out.push_str(&format!("\\u{:04x}", c as u32)),
                }
                i += 1;
                continue;
            }
            out.push(c);
            if c == '\\' && i + 1 < chars.len() {
                out.push(chars[i + 1]);
                i += 1;
            } else if c == '"' {
                in_string = false;
            }
        } else if c == '"' {
            in_string = true;
            out.push(c);
        } else if c == '/' && chars.get(i + 1) == Some(&'/') {
            while i < chars.len() && chars[i] != '\n' {
                i += 1;
            }
            continue;
        } else if c == '/' && chars.get(i + 1) == Some(&'*') {
            i += 2;
            while i + 1 < chars.len() && !(chars[i] == '*' && chars[i + 1] == '/') {
                i += 1;
            }
            i += 2;
            continue;
        } else if c == ',' {
            let next = chars[i + 1..].iter().find(|c| !c.is_whitespace());
            if !matches!(next, Some('}') | Some(']')) {
                out.push(c);
            }
        } else {
            out.push(c);
        }
        i += 1;
    }
    out
}

// ---------- does it fit the profile ----------

/// What a profile runs, for judging a mod against it.
#[derive(Clone, Debug, PartialEq)]
pub struct Target {
    pub game: String,
    /// The profile's Fabric (or Ornithe) loader version, when known.
    pub loader: Option<String>,
}

impl Target {
    pub fn of(profile: &Profile) -> Target {
        Target { game: profile.game_version.clone(), loader: profile.loader_version.clone() }
    }
}

/// Why a Fabric mod can't run in a profile. `Minecraft` and `Java` can't be fixed in the profile (the mod is added
/// switched off); `Loader` can (Flint moves the profile to a loader that fits, as Repair does).
#[derive(Clone, Debug, PartialEq)]
pub enum Problem {
    Minecraft(String),
    Java(String),
    Loader(String),
    ServerOnly,
}

impl Problem {
    pub fn blocks(&self) -> bool {
        matches!(self, Problem::Minecraft(_) | Problem::Java(_))
    }

    pub fn reason(&self, game: &str, loader: Option<&str>) -> String {
        match self {
            Problem::Minecraft(wants) => format!("Made for Minecraft {wants}, and this profile is Minecraft {game}."),
            Problem::Java(wants) => format!("Needs Java {wants}, and Minecraft {game} runs on Java {NEWEST_JAVA} at most."),
            Problem::Loader(wants) => format!("Needs Fabric Loader {wants}; this profile has {}.", loader.unwrap_or("another version")),
            Problem::ServerOnly => "A server-only mod: Minecraft's client doesn't load it (it does no harm here).".into(),
        }
    }
}

/// The oldest Java a Minecraft version runs on in Flint (its own Java; Flint's 1.8.9 runs on Java 21).
pub fn java_floor(game: &str) -> u64 {
    let parts: Vec<u64> = game.split(['.', '-']).map_while(|p| p.parse().ok()).collect();
    match parts.as_slice() {
        [major, ..] if *major >= 26 => 25,
        [1, 8, ..] => 21,
        [1, minor, ..] if *minor >= 21 => 21,
        [1, 20, patch, ..] if *patch >= 5 => 21,
        [1, minor, ..] if *minor >= 18 => 17,
        _ => 8,
    }
}

/// What keeps a mod from running in this profile, judged as Fabric judges its `depends`; empty when it fits. A
/// requirement Flint can't read counts as fitting (Fabric then says so itself), never as a guess.
pub fn problems(m: &FabricMod, target: &Target) -> Vec<Problem> {
    let mut out = Vec::new();
    if m.server_only {
        out.push(Problem::ServerOnly);
        return out;
    }
    if let Some(p) = m.requires.get("minecraft") {
        if fabricver::matches(p, &target.game) == Some(false) {
            out.push(Problem::Minecraft(fabricver::describe(p)));
        }
    }
    let floor = java_floor(&target.game);
    let javas: Vec<u64> = [floor, 17, 21, 25].into_iter().filter(|j| *j >= floor && *j <= NEWEST_JAVA).collect();
    if let Some(p) = m.requires.get("java") {
        if javas.iter().all(|j| fabricver::matches(p, &j.to_string()) == Some(false)) {
            out.push(Problem::Java(fabricver::describe(p)));
        }
    }
    if m.class_java > NEWEST_JAVA && !out.iter().any(|p| matches!(p, Problem::Java(_))) {
        out.push(Problem::Java(format!("{} or newer", m.class_java)));
    }
    for key in ["fabricloader", "fabric-loader"] {
        if let (Some(p), Some(loader)) = (m.requires.get(key), target.loader.as_deref()) {
            if fabricver::matches(p, loader) == Some(false) {
                out.push(Problem::Loader(fabricver::describe(p)));
            }
        }
    }
    out
}

/// The one line a row or a launch shows for a jar in the mods folder that won't run as it is, if any: a file that
/// isn't a Fabric mod, or one made for another Minecraft or Java. Loader requirements are left to the loader picker
/// and Repair; server-only mods are only noted.
pub fn issue(path: &Path, target: &Target) -> Option<String> {
    match inspect_cached(path) {
        Err(not) => Some(not.reason()),
        Ok(m) => problems(&m, target).into_iter().find(|p| p.blocks() || matches!(p, Problem::ServerOnly | Problem::Loader(_))).map(|p| p.reason(&target.game, target.loader.as_deref())),
    }
}

type Stamp = (u64, Option<std::time::SystemTime>);
type Inspected = (Stamp, Result<FabricMod, NotAMod>);
static INSPECTED: std::sync::LazyLock<std::sync::Mutex<std::collections::HashMap<PathBuf, Inspected>>> = std::sync::LazyLock::new(Default::default);

/// `inspect`, read once per change of the file (the Content tab lists the folder often).
pub fn inspect_cached(path: &Path) -> Result<FabricMod, NotAMod> {
    if let Some(dir) = path.parent() {
        load_inspect_record(dir);
    }
    let stamp = std::fs::metadata(path).ok().filter(std::fs::Metadata::is_file).map(|m| (m.len(), m.modified().ok()));
    let Some(stamp) = stamp else { return Err(NotAMod::Unreadable) };
    known_inspection(path, stamp).unwrap_or_else(|| {
        let found = inspect(path);
        remember_inspection(path, stamp, &found);
        found
    })
}

fn known_inspection(path: &Path, stamp: Stamp) -> Option<Result<FabricMod, NotAMod>> {
    INSPECTED.lock().unwrap_or_else(|e| e.into_inner()).get(path).filter(|(seen, _)| *seen == stamp).map(|(_, found)| found.clone())
}

fn remember_inspection(path: &Path, stamp: Stamp, found: &Result<FabricMod, NotAMod>) {
    if stamp.1.is_some() {
        INSPECTED.lock().unwrap_or_else(|e| e.into_inner()).insert(path.to_owned(), (stamp, found.clone()));
    }
}

/// What the last run of Flint found in the hand-added jars of a mods folder, kept in the folder (`.flint-inspect.json`,
/// hidden like perfcore's `.flint-scan.json`) by file name with its size and modification time: Play after reopening Flint
/// opens only the jars that changed since, instead of every hand-added jar again (100 of them held Play before Java
/// started). Written by the Flint version that read the jars; another version reads them again.
const INSPECT_RECORD: &str = ".flint-inspect.json";

#[derive(serde::Serialize, serde::Deserialize)]
struct InspectRecord {
    flint: String,
    jars: Vec<(String, u64, u128, Result<FabricMod, NotAMod>)>,
}

/// The folders whose `INSPECT_RECORD` this run already read.
static INSPECT_LOADED: std::sync::LazyLock<std::sync::Mutex<std::collections::HashSet<PathBuf>>> = std::sync::LazyLock::new(Default::default);

fn load_inspect_record(dir: &Path) {
    if !INSPECT_LOADED.lock().unwrap_or_else(|e| e.into_inner()).insert(dir.to_path_buf()) {
        return;
    }
    let Some(record) = read_json_opt::<InspectRecord>(&dir.join(INSPECT_RECORD)) else { return };
    if record.flint != env!("CARGO_PKG_VERSION") {
        return;
    }
    let mut inspected = INSPECTED.lock().unwrap_or_else(|e| e.into_inner());
    for (name, size, nanos, found) in record.jars {
        if name.contains(['/', '\\']) {
            continue;
        }
        let modified = std::time::UNIX_EPOCH.checked_add(std::time::Duration::from_nanos(u64::try_from(nanos).unwrap_or(u64::MAX)));
        inspected.entry(dir.join(name)).or_insert(((size, modified), found));
    }
}

fn write_inspect_record(dir: &Path, names: &[String]) {
    let jars: Vec<(String, u64, u128, Result<FabricMod, NotAMod>)> = {
        let inspected = INSPECTED.lock().unwrap_or_else(|e| e.into_inner());
        names
            .iter()
            .filter_map(|name| {
                let ((size, modified), found) = inspected.get(&dir.join(name))?;
                let nanos = modified.as_ref()?.duration_since(std::time::UNIX_EPOCH).ok()?.as_nanos();
                Some((name.clone(), *size, nanos, found.clone()))
            })
            .collect()
    };
    static WRITING: std::sync::Mutex<()> = std::sync::Mutex::new(());
    let _held = WRITING.lock().unwrap_or_else(|e| e.into_inner());
    // Only a cache: a folder that can't be written to just means the jars are read again next run.
    let _ = write_json(&dir.join(INSPECT_RECORD), &InspectRecord { flint: env!("CARGO_PKG_VERSION").to_owned(), jars });
}

/// The most jars `launch_problems` opens at once (as perfcore's scan).
const INSPECT_THREADS: usize = 6;

/// Reads the jars among `names` that this run (or the record of the last) hasn't seen as they are now, several at a time,
/// and keeps what they hold (in memory, and in the folder's record for the next run).
fn inspect_all(mods: &Path, names: &[String]) {
    load_inspect_record(mods);
    let unread: Vec<(PathBuf, Stamp)> = names
        .iter()
        .filter_map(|name| {
            let path = mods.join(name);
            let stamp = std::fs::metadata(&path).ok().filter(std::fs::Metadata::is_file).map(|m| (m.len(), m.modified().ok()))?;
            known_inspection(&path, stamp).is_none().then_some((path, stamp))
        })
        .collect();
    if unread.is_empty() {
        return;
    }
    let threads = std::thread::available_parallelism().map_or(2, std::num::NonZeroUsize::get).clamp(1, INSPECT_THREADS).min(unread.len());
    let next = std::sync::atomic::AtomicUsize::new(0);
    std::thread::scope(|scope| {
        for _ in 0..threads {
            scope.spawn(|| loop {
                let i = next.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                let Some((path, stamp)) = unread.get(i) else { break };
                remember_inspection(path, *stamp, &inspect(path));
            });
        }
    });
    write_inspect_record(mods, names);
}

/// Before Play: jars switched on in the mods folder that Flint didn't install (`tracked`: the file names Flint's records
/// hold) and that would stop Minecraft from starting: unreadable or broken ones (Fabric stops at them) and ones made for
/// another Minecraft or Java. One line each, naming the file and what to do. Files Fabric skips (Quilt, Forge, libraries)
/// don't stop a launch.
pub fn launch_problems(mods: &Path, tracked: &[String], target: &Target) -> Vec<String> {
    let mut out = Vec::new();
    let names = hand_added_on(mods, tracked);
    inspect_all(mods, &names);
    for name in names {
        let path = mods.join(&name);
        let line = match inspect_cached(&path) {
            Err(not @ (NotAMod::Unreadable | NotAMod::BadMetadata(_))) => Some(format!("{name}: {} Switch it off or remove it in the profile's Content tab.", not.reason())),
            Err(_) => None,
            Ok(m) => problems(&m, target)
                .into_iter()
                .find(Problem::blocks)
                .map(|p| format!("{} ({name}): {} Switch it off in the profile's Content tab, or add its build for Minecraft {}.", m.name, p.reason(&target.game, target.loader.as_deref()), target.game)),
        };
        out.extend(line);
    }
    out
}

/// The jars switched on in the mods folder that Flint didn't install (Flint's own menu left out), sorted.
fn hand_added_on(mods: &Path, tracked: &[String]) -> Vec<String> {
    let Ok(entries) = std::fs::read_dir(mods) else { return Vec::new() };
    let mut names: Vec<String> = entries
        .flatten()
        .filter(|e| e.path().is_file())
        .filter_map(|e| e.file_name().into_string().ok())
        .filter(|n| n.to_ascii_lowercase().ends_with(".jar") && !n.starts_with('.') && n != crate::runtime::FILE_NAME && !tracked.contains(n))
        .collect();
    names.sort();
    names
}

/// For Repair: hand-added jars, switched on, that Fabric stops at whatever the profile is (damaged, or a fabric.mod.json
/// it can't read): (file name, why, in a few words). Repair switches them off; it never deletes them.
pub fn unloadable(mods: &Path, tracked: &[String]) -> Vec<(String, String)> {
    hand_added_on(mods, tracked)
        .into_iter()
        .filter_map(|name| match inspect_cached(&mods.join(&name)) {
            Err(NotAMod::Unreadable) => Some((name, "it isn't a readable .jar (damaged or not fully downloaded), and Fabric stops at it".to_owned())),
            Err(NotAMod::BadMetadata(why)) => Some((name, format!("its fabric.mod.json can't be read ({why}), and Fabric stops at it"))),
            _ => None,
        })
        .collect()
}

// ---------- adding files ----------

/// What became of one file the player added.
#[derive(Clone, Debug, PartialEq, serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Added {
    /// The file as the player chose it.
    pub source: String,
    /// Its name in the mods folder (when it went in).
    pub file_name: Option<String>,
    pub name: Option<String>,
    pub version: Option<String>,
    /// `added` (switched on), `off` (in, switched off: `reason` says why), `same` (already in the profile),
    /// `refused` (not added: `reason`).
    pub status: &'static str,
    pub reason: Option<String>,
    /// Notes on what else changed for it (another copy switched off, an older file kept aside, the loader moved).
    pub notes: Vec<String>,
    /// What it is: `mod`, `resourcepack` or `shader` (where it went).
    pub kind: &'static str,
}

fn added(source: &Path, status: &'static str, reason: Option<String>) -> Added {
    Added { source: source.display().to_string(), file_name: None, name: None, version: None, status, reason, notes: Vec::new(), kind: "mod" }
}

/// A name a file can have in the mods folder (Windows' reserved characters replaced, no folders).
pub fn folder_name(name: &str) -> Option<String> {
    let base = name.rsplit(['/', '\\']).next().unwrap_or(name).trim();
    let clean: String = base.chars().map(|c| if matches!(c, '<' | '>' | ':' | '"' | '|' | '?' | '*') || c.is_control() { '_' } else { c }).collect();
    let clean = clean.trim_end_matches(['.', ' ']).to_owned();
    (!clean.is_empty() && !clean.starts_with('.') && clean.len() <= 200 && clean.to_ascii_lowercase().ends_with(".jar")).then_some(clean)
}

/// The jars in the mods folder now: file name → whether it is switched on.
fn folder_jars(mods: &Path) -> Vec<(String, bool)> {
    let Ok(entries) = std::fs::read_dir(mods) else { return Vec::new() };
    entries
        .flatten()
        .filter(|e| e.path().is_file())
        .filter_map(|e| e.file_name().into_string().ok())
        .filter_map(|n| {
            let lower = n.to_ascii_lowercase();
            if n.starts_with('.') {
                None
            } else if lower.ends_with(".jar") {
                Some((n, true))
            } else if lower.ends_with(".jar.disabled") {
                Some((n[..n.len() - DISABLED.len()].to_owned(), false))
            } else {
                None
            }
        })
        .collect()
}

fn same_bytes(a: &Path, b: &Path) -> bool {
    let (Ok(ma), Ok(mb)) = (std::fs::metadata(a), std::fs::metadata(b)) else { return false };
    ma.len() == mb.len() && std::fs::read(a).ok().zip(std::fs::read(b).ok()).is_some_and(|(x, y)| x == y)
}

/// "name (2).jar", "name (3).jar"… free in `dir` (neither on nor switched off).
fn free_name(dir: &Path, name: &str) -> String {
    let taken = |n: &str| dir.join(n).exists() || dir.join(format!("{n}{DISABLED}")).exists();
    if !taken(name) {
        return name.to_owned();
    }
    let stem = &name[..name.len() - 4];
    (2..).map(|i| format!("{stem} ({i}).jar")).find(|n| !taken(n)).expect("a free name")
}

/// Moves a file into `mods/.flint-replaced` (numbered when the name is taken there). Returns its new name.
fn keep_aside(mods: &Path, file: &str) -> Result<String, String> {
    let folder = mods.join(REPLACED);
    std::fs::create_dir_all(&folder).map_err(|e| format!("Could not keep the older file: {e}"))?;
    let (stem, ext) = file.rsplit_once('.').map(|(s, e)| (s.to_owned(), format!(".{e}"))).unwrap_or((file.to_owned(), String::new()));
    let kept = std::iter::once(file.to_owned()).chain((2u32..).map(|n| format!("{stem} ({n}){ext}"))).find(|c| !folder.join(c).exists()).expect("a free name");
    std::fs::rename(mods.join(file), folder.join(&kept)).map_err(|e| format!("Could not keep the older file: {e}"))?;
    Ok(kept)
}

/// Everything about the profile one add needs to know.
pub struct Place<'a> {
    pub mods: &'a Path,
    pub target: &'a Target,
    /// File names Flint's records hold (Flint installed them): never overwritten or moved aside here.
    pub tracked: &'a [String],
    /// Its game runs now: files it has open can't be renamed, so nothing in the folder is switched off or moved aside
    /// (the new jar goes in under a free name and applies at the next start).
    pub running: bool,
    /// Flint's 1.8.9 (Ornithe): a Legacy Fabric jar would break the game.
    pub ornithe: bool,
}

/// Adds one file to the mods folder (see the module). Never removes anything: a file of the same name is kept aside,
/// another copy of the same mod is switched off.
pub fn add_one(source: &Path, place: &Place) -> Added {
    let Some(name) = source.file_name().and_then(|n| n.to_str()).and_then(folder_name) else {
        let shown = source.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        let lower = shown.to_ascii_lowercase();
        let why = if lower.ends_with(".zip") || lower.ends_with(".rar") || lower.ends_with(".7z") {
            "Flint adds Fabric mod .jar files, resource packs and shader packs (.zip) here. Unpack this archive and add what's inside."
        } else {
            "Flint adds Fabric mod .jar files, resource packs and shader packs (.zip or folder) here."
        };
        return added(source, "refused", Some(why.into()));
    };
    let Ok(meta) = std::fs::metadata(source) else { return added(source, "refused", Some("Flint couldn't read this file. Check that it still exists and try again.".into())) };
    if !meta.is_file() {
        return added(source, "refused", Some("That's a folder, not a mod .jar file.".into()));
    }
    if meta.len() > MAX_JAR {
        return added(source, "refused", Some("It is larger than 1 GB, which no Fabric mod is.".into()));
    }
    if name == crate::runtime::FILE_NAME {
        return added(source, "refused", Some("That is Flint's own in-game menu, which Flint adds itself.".into()));
    }
    let found = match inspect(source) {
        Ok(m) => m,
        Err(not) => return added(source, "refused", Some(not.reason())),
    };
    let mut out = Added { file_name: None, name: Some(found.name.clone()), version: Some(found.version.clone()).filter(|v| !v.is_empty()), ..added(source, "added", None) };
    if found.id == "flintclient" {
        out.status = "refused";
        out.reason = Some("That is Flint's own in-game menu, which Flint adds itself.".into());
        return out;
    }

    // Already in the profile (the same file, on or off): nothing changes.
    let jars = folder_jars(place.mods);
    for (file, on) in &jars {
        let real = place.mods.join(if *on { file.clone() } else { format!("{file}{DISABLED}") });
        if same_bytes(source, &real) {
            out.status = "same";
            out.file_name = Some(file.clone());
            out.reason = Some(if *on { "It is already in this profile.".into() } else { "It is already in this profile, switched off. Switch it on in the list.".into() });
            return out;
        }
    }

    let mut problems = problems(&found, place.target);
    if place.ornithe {
        if let Err(why) = crate::ornithe::check_jar(source, &found.name) {
            problems.insert(0, Problem::Minecraft(String::new()));
            out.reason = Some(why);
        }
    }
    let blocked = problems.iter().find(|p| p.blocks()).cloned();
    if let Some(p) = &blocked {
        out.status = "off";
        if out.reason.is_none() {
            out.reason = Some(format!("{} It's in the profile switched off; switch it on if you know it works.", p.reason(&place.target.game, place.target.loader.as_deref())));
        } else if let Some(r) = &mut out.reason {
            r.push_str(" It's in the profile switched off.");
        }
    } else if problems.contains(&Problem::ServerOnly) {
        out.reason = Some(Problem::ServerOnly.reason(&place.target.game, None));
    }

    // The copy first (the step most likely to fail: a full disk, the file gone): nothing in the folder is moved or switched
    // off until the new jar is there whole, and a failure later puts back what was moved.
    let part = place.mods.join(format!(".{name}.part"));
    if let Err(e) = std::fs::create_dir_all(place.mods).map_err(|e| e.to_string()).and_then(|_| {
        std::fs::copy(source, &part).map(drop).map_err(|e| {
            let _ = std::fs::remove_file(&part);
            format!("Could not copy it into the profile: {e}")
        })
    }) {
        out.status = "refused";
        out.reason = Some(e);
        return out;
    }
    // Renames done below (from, to), undone in reverse if the jar can't be put in place.
    let mut moved: Vec<(PathBuf, PathBuf)> = Vec::new();
    let undo = |moved: &[(PathBuf, PathBuf)]| {
        let _ = std::fs::remove_file(&part);
        for (from, to) in moved.iter().rev() {
            let _ = std::fs::rename(to, from);
        }
    };

    // The same file name: a hand-added file is kept aside; a file Flint installed (or anything while the game runs) stays,
    // and the new one takes a free name.
    let mut target_name = name.clone();
    let taken = place.mods.join(&name).exists() || place.mods.join(format!("{name}{DISABLED}")).exists();
    if taken {
        if place.tracked.contains(&name) || place.running {
            target_name = free_name(place.mods, &name);
        } else {
            for candidate in [name.clone(), format!("{name}{DISABLED}")] {
                if place.mods.join(&candidate).exists() {
                    match keep_aside(place.mods, &candidate) {
                        Ok(kept) => {
                            moved.push((place.mods.join(&candidate), place.mods.join(REPLACED).join(&kept)));
                            out.notes.push(format!("The older {candidate} is kept in mods/{REPLACED}/{kept}."));
                        }
                        Err(e) => {
                            undo(&moved);
                            out.status = "refused";
                            out.reason = Some(e);
                            return out;
                        }
                    }
                }
            }
        }
    }

    // Another copy of the same mod, switched on: Fabric would load only one of them. The one just added wins (it's what
    // the player chose); the other is switched off, not removed. Only for a mod going in switched on.
    if blocked.is_none() && !found.server_only {
        let on: Vec<PathBuf> = jars.iter().filter(|(f, on)| *on && *f != target_name && f != crate::runtime::FILE_NAME).map(|(f, _)| place.mods.join(f)).collect();
        for path in on {
            let Ok(other) = inspect_cached(&path) else { continue };
            if !other.ids().any(|id| found.ids().any(|mine| mine == id)) {
                continue;
            }
            let file = path.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
            if place.running {
                out.notes.push(format!("{} ({file}) is the same mod; close Minecraft and switch one of them off.", other.name));
                continue;
            }
            // A switched-off copy already under that name is kept aside first: renaming over it would lose it.
            let off = place.mods.join(format!("{file}{DISABLED}"));
            if off.exists() {
                match keep_aside(place.mods, &format!("{file}{DISABLED}")) {
                    Ok(kept) => {
                        moved.push((off.clone(), place.mods.join(REPLACED).join(&kept)));
                        out.notes.push(format!("The older {file}{DISABLED} is kept in mods/{REPLACED}/{kept}."));
                    }
                    Err(e) => {
                        out.notes.push(format!("{file} is the same mod and couldn't be switched off ({e}); switch one of them off."));
                        continue;
                    }
                }
            }
            match std::fs::rename(&path, &off) {
                Ok(()) => {
                    moved.push((path.clone(), off));
                    out.notes.push(format!("Switched off {} {} ({file}): the copy you added replaces it.", other.name, other.version).replace("  ", " "));
                }
                Err(e) => out.notes.push(format!("{file} is the same mod and couldn't be switched off ({e}); switch one of them off.")),
            }
        }
    }

    let dest = if blocked.is_some() { place.mods.join(format!("{target_name}{DISABLED}")) } else { place.mods.join(&target_name) };
    if let Err(e) = std::fs::rename(&part, &dest) {
        undo(&moved);
        out.status = "refused";
        out.reason = Some(format!("Could not copy it into the profile: {e}"));
        out.notes.clear();
        return out;
    }
    out.file_name = Some(target_name);
    out
}

/// Where a dropped pack goes, and what the profile takes.
pub struct Packs<'a> {
    pub resourcepacks: &'a Path,
    pub shaderpacks: &'a Path,
    /// A Fabric profile (`content::takes_mods`); otherwise why not.
    pub mods: Result<(), &'static str>,
    /// Shader packs fit (`content::takes_shaders`); otherwise why not.
    pub shaders: Result<(), &'static str>,
    /// Iris is in the mods folder (shader packs do nothing without it).
    pub iris: bool,
}

/// One dropped (or picked) file or folder: a mod jar goes to `add_one`, a resource pack or shader pack (`packs`) to its
/// folder; what the profile can't take is refused with the reason.
pub fn add_dropped(source: &Path, place: &Place, packs: &Packs) -> Added {
    let lower = source.file_name().map(|n| n.to_string_lossy().to_ascii_lowercase()).unwrap_or_default();
    let folder = std::fs::symlink_metadata(source).is_ok_and(|m| m.is_dir());
    let kind = if folder {
        packs::classify_folder(source)
    } else if lower.ends_with(".zip") {
        packs::classify_zip(source)
    } else {
        // A jar on a profile without mods is refused here; anything else that isn't a pack gets add_one's reason.
        return match (lower.ends_with(".jar"), packs.mods) {
            (true, Err(why)) => added(source, "refused", Some(why.into())),
            _ => add_one(source, place),
        };
    };
    match kind {
        packs::Kind::ResourcePack => packs::add_pack(source, "resourcepack", packs.resourcepacks),
        packs::Kind::Shader => match packs.shaders {
            Err(why) => Added { kind: "shader", ..added(source, "refused", Some(why.into())) },
            Ok(()) => {
                let mut out = packs::add_pack(source, "shader", packs.shaderpacks);
                if out.status == "added" && !packs.iris {
                    out.notes.push("Iris isn't in this profile yet: add it from the Library (Mods) to use shader packs.".into());
                }
                out
            }
        },
        packs::Kind::Not(why) => added(source, "refused", Some(why)),
    }
}

/// Adds jars the player chose (dropped on the Content tab, or picked with Add from file) to a Fabric profile. Each is
/// checked and goes in (on, or off with the reason) or is refused with the reason; then, for the mods that went in on,
/// the loader is moved to one they all fit (as Repair does) and the mods they require are added from Modrinth. A mod
/// added while the profile's game runs applies at its next start.
#[tauri::command]
pub async fn content_add_files(app: AppHandle, state: State<'_, AppState>, profile_id: String, paths: Vec<String>) -> CmdResult<Value> {
    add_files(&app, &state, &profile_id, paths).await
}

pub async fn add_files(app: &AppHandle, state: &AppState, profile_id: &str, paths: Vec<String>) -> CmdResult<Value> {
    let profile = find_profile(state, profile_id)?;
    if paths.is_empty() {
        return Err("Nothing to add.".into());
    }
    let running = crate::content::livepacks::running(state, profile_id);
    let mods = state.paths.profile_dir(profile_id).join("mods");
    let tracked: Vec<String> = crate::content::load(state, profile_id).into_iter().filter(|e| e.kind == "mod").map(|e| e.file_name).collect();
    let target = Target::of(&profile);
    let ornithe = crate::ornithe::on_ornithe(&profile.game_version);
    let sources: Vec<PathBuf> = paths.into_iter().take(MAX_FILES).map(PathBuf::from).collect();
    let dir = state.paths.profile_dir(profile_id);
    let takes_mods = if crate::content::takes_mods(&profile) { Ok(()) } else { Err("This profile runs vanilla Minecraft, which can't load mods. Add your mod to a Fabric profile.") };
    let takes_shaders = if crate::content::takes_shaders(&profile) {
        Ok(())
    } else if takes_mods.is_err() {
        Err("Shader packs need Iris, which runs on Fabric. Add it to a Fabric profile.")
    } else {
        Err("Shader packs need Iris, which isn't made for Minecraft 1.8.9.")
    };
    let iris = crate::perfcore::scan_mods(&mods).iter().any(|m| m.ids().any(|id| id == "iris"));
    let mut results: Vec<Added> = {
        let _guard = state.file_lock.lock().await;
        let (mods, tracked, target) = (mods.clone(), tracked.clone(), target.clone());
        tauri::async_runtime::spawn_blocking(move || {
            let place = Place { mods: &mods, target: &target, tracked: &tracked, running, ornithe };
            let (resourcepacks, shaderpacks) = (dir.join("resourcepacks"), dir.join("shaderpacks"));
            let packs = Packs { resourcepacks: &resourcepacks, shaderpacks: &shaderpacks, mods: takes_mods, shaders: takes_shaders, iris };
            sources.iter().map(|s| add_dropped(s, &place, &packs)).collect::<Vec<_>>()
        })
        .await
        .map_err(|_| "Could not add the files".to_owned())?
    };
    let went_on: Vec<usize> = results.iter().enumerate().filter(|(_, r)| r.status == "added" && r.kind == "mod").map(|(i, _)| i).collect();

    // The loader: when a mod just added needs another Fabric Loader, the profile moves to the newest stable one that fits
    // every mod and Flint's own menu (Repair's switch). Not while the game runs (it would change under it).
    let mut loader_note: Option<Value> = None;
    let needs_loader: Vec<String> = went_on
        .iter()
        .filter_map(|i| {
            let r = &results[*i];
            let m = inspect_cached(&mods.join(r.file_name.as_ref()?)).ok()?;
            problems(&m, &target).iter().any(|p| matches!(p, Problem::Loader(_))).then(|| m.name.clone())
        })
        .collect();
    if !needs_loader.is_empty() && profile.loader == "fabric" {
        let current = profile.loader_version.clone();
        let outcome: Result<String, String> = async {
            if running {
                return Err("close Minecraft first".into());
            }
            let list = crate::game::loader_versions(state, &profile.game_version).await?;
            let to = crate::loader::recommended(&list, &crate::loader::requirements(state, &profile)).ok_or_else(|| format!("no Fabric Loader for Minecraft {} fits every mod", profile.game_version))?;
            crate::loader::set_loader(app, state, profile_id, &to, true).await?;
            Ok(to)
        }
        .await;
        match outcome {
            Ok(to) if Some(&to) != current.as_ref() => loader_note = Some(json!({ "from": current, "to": to, "by": needs_loader })),
            Ok(_) => {}
            Err(why) => {
                for i in &went_on {
                    let r = &mut results[*i];
                    if r.name.as_ref().is_some_and(|n| needs_loader.contains(n)) {
                        r.notes.push(format!("It needs another Fabric Loader, which Flint couldn't switch to ({why}). Repair or Edit profile → Fabric Loader can do it."));
                    }
                }
            }
        }
    }

    // What the mods just added require that the profile doesn't have: added from Modrinth (built for this version), as
    // Repair does; what Modrinth has no build of is named.
    let mut installed: Vec<String> = Vec::new();
    let mut missing_lines: Vec<String> = Vec::new();
    if !went_on.is_empty() {
        let names: Vec<String> = went_on.iter().filter_map(|i| results[*i].name.clone()).collect();
        let present = crate::perfcore::scan_mods(&mods);
        let wanted: Vec<(String, String)> = crate::perfcore::missing_dependencies(&present)
            .into_iter()
            .filter(|m| m.needed_by.iter().any(|n| names.contains(n)))
            .map(|m| (m.id, mod_names(&m.needed_by)))
            .collect();
        if !wanted.is_empty() {
            let got = crate::content::install_for_repair(app, state, profile_id, &wanted).await.unwrap_or_else(|e| {
                eprintln!("[flint] adding what custom mods need failed: {e}");
                Vec::new()
            });
            for (id, by) in &wanted {
                match got.iter().find(|(d, _)| d == id) {
                    Some((_, title)) => installed.push(format!("{title} (needed by {by})")),
                    None => missing_lines.push(format!("{by} needs “{id}”, which Flint couldn't find on Modrinth for Minecraft {}. Add it too (from its own page), or Play will say it's missing.", profile.game_version)),
                }
            }
        }
    }
    for r in &results {
        eprintln!("[flint] add file {}: {}{}", r.source, r.status, r.reason.as_ref().map(|w| format!(" ({w})")).unwrap_or_default());
    }
    Ok(json!({
        "results": results,
        "loader": loader_note,
        "installed": installed,
        "missing": missing_lines,
        "restart": running && results.iter().any(|r| r.kind == "mod" && (r.status == "added" || r.status == "off")),
    }))
}

/// "A", "A and B", "A, B and 2 more".
fn mod_names(names: &[String]) -> String {
    match names {
        [] => "A mod".into(),
        [one] => one.clone(),
        [a, b] => format!("{a} and {b}"),
        [a, b, rest @ ..] => format!("{a}, {b} and {} more", rest.len()),
    }
}

/// Add from file: the system's file picker, for Fabric mod jars and resource or shader pack zips. Empty when cancelled.
#[tauri::command]
pub async fn content_pick_mod_files(window: tauri::Window) -> CmdResult<Vec<String>> {
    let picked = tauri::async_runtime::spawn_blocking(move || rfd::FileDialog::new().set_title("Add mods and packs from your computer").add_filter("Mods and packs", &["jar", "zip"]).add_filter("Fabric mod", &["jar"]).add_filter("Resource or shader pack", &["zip"]).set_parent(&window).pick_files())
        .await
        .map_err(|_| "Could not open the file picker".to_owned())?;
    Ok(picked.unwrap_or_default().into_iter().map(|p| p.display().to_string()).collect())
}

mod packs;

#[cfg(test)]
mod tests;
