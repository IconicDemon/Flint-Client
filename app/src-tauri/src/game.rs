use crate::auth::{active_account, MICROSOFT_CLIENT_ID};
use crate::core::*;
use crate::data::{find_profile, load_settings, update_profile, Profile};
use crate::perfcore::JvmPolicy;
use crate::timing::Steps;
use futures_util::TryStreamExt;
use serde_json::{json, Value};
use sha1::{Digest, Sha1};
use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tauri::{AppHandle, Emitter, State};
use tokio::io::AsyncWriteExt;

const MANIFEST_URL: &str = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
const RUNTIME_INDEX: &str = "https://launchermeta.mojang.com/v1/products/java-runtime/2ec0cc96c44e5a76b9c8b7c39df7210883d12871/all.json";
const FABRIC_META: &str = "https://meta.fabricmc.net/v2";
/// Fabric for Minecraft 1.8.9: Ornithe's meta lists the official Fabric Loader with its own intermediary for it.
const ORNITHE_META: &str = "https://meta.ornithemc.net/v3";
/// Exact hostnames only. Older versions (1.8.9 and earlier) still reference launchermeta and
/// launcher for asset indexes, logging configs and Java 8 files; Ornithe's maven has 1.8.9's
/// intermediary mappings for Fabric.
pub const ALLOWED_HOSTS: [&str; 8] = [
    "piston-data.mojang.com",
    "piston-meta.mojang.com",
    "launchermeta.mojang.com",
    "launcher.mojang.com",
    "libraries.minecraft.net",
    "resources.download.minecraft.net",
    "maven.fabricmc.net",
    "maven.ornithemc.net",
];

#[derive(Clone)]
struct Download {
    url: String,
    path: PathBuf,
    sha1: Option<String>,
    size: Option<u64>,
    #[cfg_attr(not(unix), allow(dead_code))] // only Unix has an executable bit
    executable: bool,
    /// A smaller, compressed copy of the file to fetch instead (Mojang's Java runtime files), unpacked on arrival.
    packed: Option<Packed>,
}

/// Mojang's LZMA copy of a Java runtime file, as its runtime manifest lists it beside the file itself (the official
/// launcher fetches these): a quarter of the bytes on the larger libraries (jvm.dll: 15.5 MB as 4.2 MB), about 24% less
/// for a whole Java. The file's own SHA-1 and size still decide whether what was unpacked is kept.
#[derive(Clone, Debug, PartialEq)]
struct Packed {
    url: String,
    size: u64,
    sha1: String,
}

/// The LZMA copy a runtime manifest lists for a file, when it is smaller than the file (and a sensible size).
fn packed_copy(file: &Value) -> Option<Packed> {
    let lzma = &file["downloads"]["lzma"];
    let (url, size, sha1) = (lzma["url"].as_str()?, lzma["size"].as_u64()?, lzma["sha1"].as_str()?);
    let raw = file["downloads"]["raw"]["size"].as_u64()?;
    (size > 0 && size < raw && raw <= PACKED_MAX).then(|| Packed { url: url.to_owned(), size, sha1: sha1.to_ascii_lowercase() })
}

/// The largest file fetched as an LZMA copy: it is unpacked in memory (Mojang's largest, jvm.dll, is 15.5 MB).
const PACKED_MAX: u64 = 64 * 1024 * 1024;

struct Library {
    key: String,
    path: PathBuf,
    native_extract: Option<Vec<String>>,
}

pub struct Installed {
    version: Value,
    fabric: Option<Value>,
    libraries: Vec<Library>,
    client_jar: PathBuf,
    natives_dir: PathBuf,
    java: PathBuf,
    logging_arg: Option<String>,
    /// The architecture the game runs as ([game_arch]): x86_64 under Rosetta 2 on Apple silicon for a version without
    /// arm64 macOS natives, otherwise this computer's.
    arch: &'static str,
}

// ---------- state events ----------

/// Orders state updates: `profile_states` returns the same numbers, so the interface can tell
/// whether a state it fetched is older than the events it has already shown.
static STATE_SEQ: AtomicU64 = AtomicU64::new(1);

/// A running game's window, once open, stays open in every later "running" of the same game (the played mark, an Instant
/// Swap's new game): `windowOpen` is only ever set by the launch (false) and by [`game_window_shown`] (true).
fn carry_window_open(previous: Option<&Value>, value: &mut Value) {
    if value["state"] == "running" && value.get("windowOpen").is_none() && previous.is_some_and(|p| p["state"] == "running" && p["windowOpen"] == true) {
        value["windowOpen"] = json!(true);
    }
}

/// The game's window is open (on Windows once it shows; elsewhere Flint can't tell, and says so as the game starts): its
/// running state says so. Home's animated wallpaper plays on while Minecraft loads and pauses then, as Flint steps aside.
fn game_window_shown(app: &AppHandle, id: &str) {
    use tauri::Manager;
    let state = app.state::<AppState>();
    let running = state.profile_states.lock().unwrap().get(id).filter(|v| v["state"] == "running").cloned();
    if let Some(mut value) = running {
        value["windowOpen"] = json!(true);
        emit(app, &state, id, value);
    }
}

fn emit(app: &AppHandle, state: &AppState, id: &str, value: Value) {
    let mut value = value;
    value["profileId"] = json!(id);
    // Numbered and emitted under the lock, so events leave in the same order as their numbers.
    let mut states = state.profile_states.lock().unwrap();
    carry_window_open(states.get(id), &mut value);
    value["seq"] = json!(STATE_SEQ.fetch_add(1, Ordering::Relaxed));
    states.insert(id.to_owned(), value.clone());
    let _ = app.emit("profile-state", value);
}

fn emit_stage(app: &AppHandle, state: &AppState, id: &str, phase: &str, stage: &str, label: &str) {
    emit(app, state, id, json!({ "state": phase, "stage": stage, "label": label, "progress": null }));
}

/// Runs `work` until it finishes or `cancel` is set (checked every 200 ms), so Pause takes effect
/// even while a metadata request is still waiting on the network.
async fn until_cancelled<T>(cancel: &AtomicBool, work: impl std::future::Future<Output = CmdResult<T>>) -> CmdResult<T> {
    tokio::select! {
        result = work => result,
        _ = async {
            while !cancel.load(Ordering::Relaxed) {
                tokio::time::sleep(Duration::from_millis(200)).await;
            }
        } => Err("__cancelled__".into()),
    }
}

/// True while the profile shows a busy state (checking, downloading, installing, launching).
pub(crate) fn shows_busy(state: &AppState, id: &str) -> bool {
    state
        .profile_states
        .lock()
        .unwrap()
        .get(id)
        .and_then(|s| s["state"].as_str())
        .is_some_and(|s| matches!(s, "checking" | "downloading" | "installing" | "launching"))
}

/// Makes sure a failed command never leaves its profile looking busy: when no error state has been
/// shown for this failure yet, shows it (with the same message the command returns).
fn settle(app: &AppHandle, state: &AppState, id: &str, error: String) -> String {
    if shows_busy(state, id) {
        fail(app, state, id, &error)
    } else {
        error
    }
}

fn cancelled(flag: &AtomicBool) -> CmdResult<()> {
    if flag.load(Ordering::Relaxed) {
        Err("__cancelled__".into())
    } else {
        Ok(())
    }
}

// ---------- rules & paths ----------

/// The architecture a game runs as: this computer's own, or x86_64 when it runs under Rosetta 2 ([needs_rosetta]).
fn game_arch(rosetta: bool) -> &'static str {
    if rosetta {
        "x86_64"
    } else {
        std::env::consts::ARCH
    }
}

/// Whether a version's macOS native code has no Apple silicon build, so it runs as x86_64 under Rosetta 2, as the official
/// launcher runs it (Mojang's Intel Java and Intel natives). Read from the version's own libraries, never from its number:
/// those allowed on an Apple silicon Mac carry macOS natives (a `natives.osx` classifier, LWJGL 2's way, or a library named
/// `natives-macos…` / `natives-osx…`, LWJGL 3's), and none of them is an arm64 build. 1.8.9's LWJGL 2.9 has none; 1.19 and
/// later list `natives-macos-arm64` beside `natives-macos` and run natively. A version with no macOS natives at all runs
/// natively. `loader` is the Fabric/Ornithe profile, whose libraries count too.
fn needs_rosetta(version: &Value, loader: Option<&Value>) -> bool {
    let is_arm = |classifier: &str| classifier.contains("arm64") || classifier.contains("aarch64");
    let mac_classifier = |name: &str| name.split(':').nth(3).filter(|c| c.starts_with("natives-macos") || c.starts_with("natives-osx")).map(str::to_owned);
    let mut natives: Vec<String> = Vec::new();
    for lib in version["libraries"].as_array().into_iter().flatten() {
        if !rules_allow_on(lib.get("rules"), "osx", os_version(), "aarch64") {
            continue;
        }
        natives.extend(lib["natives"]["osx"].as_str().map(str::to_owned));
        natives.extend(lib["name"].as_str().and_then(mac_classifier));
    }
    for lib in loader.and_then(|l| l["libraries"].as_array()).into_iter().flatten() {
        natives.extend(lib["name"].as_str().and_then(mac_classifier));
    }
    !natives.is_empty() && !natives.iter().any(|c| is_arm(c))
}

/// Whether a rule's `arch` names this computer's (Rust's `std::env::consts::ARCH`). Mojang and loader metadata spell Apple
/// silicon and ARM Windows/Linux "arm64" while Rust says "aarch64", and 64-bit Intel "x86_64", "x64" or "amd64".
fn arch_matches(rule_arch: &str, current: &str) -> bool {
    fn canon(a: &str) -> &str {
        match a {
            "arm64" | "aarch64" => "aarch64",
            "x64" | "amd64" | "x86_64" => "x86_64",
            other => other,
        }
    }
    canon(rule_arch) == canon(current)
}

/// A rule checked against a system: Mojang's name of its OS ("osx"), its version, and the architecture the game runs as.
fn rule_matches_on(rule: &Value, os_name: &str, os_version: Option<&str>, game_arch: &str) -> bool {
    if rule.get("features").is_some() {
        return false;
    }
    if let Some(os) = rule.get("os") {
        if let Some(name) = os["name"].as_str() {
            if name != os_name {
                return false;
            }
        }
        if let Some(arch) = os["arch"].as_str() {
            if !arch_matches(arch, game_arch) {
                return false;
            }
        }
        // 26.x's `default-user-jvm` picks its garbage collector by Windows build (ZGC from 10.0.17134, Mojang's G1 set
        // before it). Both entries matching would hand Java two collectors, which it refuses to start with; an unknown
        // system version matches neither, so Java keeps its own default.
        if let Some(range) = os.get("versionRange") {
            let Some(current) = os_version else { return false };
            if range["min"].as_str().is_some_and(|min| version_cmp(current, min).is_lt()) {
                return false;
            }
            if range["max"].as_str().is_some_and(|max| version_cmp(current, max).is_ge()) {
                return false;
            }
        }
    }
    true
}

/// Dotted versions compared number by number ("10.0.9999" < "10.0.17134").
fn version_cmp(a: &str, b: &str) -> std::cmp::Ordering {
    let parts = |v: &str| v.split('.').map(|p| p.trim().parse::<u64>().unwrap_or(0)).collect::<Vec<_>>();
    let (a, b) = (parts(a), parts(b));
    for i in 0..a.len().max(b.len()) {
        let order = a.get(i).copied().unwrap_or(0).cmp(&b.get(i).copied().unwrap_or(0));
        if order.is_ne() {
            return order;
        }
    }
    std::cmp::Ordering::Equal
}

/// The system's version as Mojang's rules compare it ("10.0.26300" on Windows, "15.1" on macOS), read once per run.
fn os_version() -> Option<&'static str> {
    static VERSION: std::sync::OnceLock<Option<String>> = std::sync::OnceLock::new();
    VERSION
        .get_or_init(|| {
            #[cfg(windows)]
            {
                // Mojang's ranges name major.minor.build ("10.0.26300"), read from the system (winver.rs), not `ver`.
                crate::winver::current().map(|v| v.mojang())
            }
            #[cfg(target_os = "macos")]
            {
                crate::data::sysctl(&["kern.osproductversion"]).map(|v| v.trim().to_owned())
            }
            #[cfg(not(any(windows, target_os = "macos")))]
            {
                None
            }
        })
        .as_deref()
}

/// Whether a library or argument's rules allow it on this computer, with the game running as `arch` ([game_arch]).
fn rules_allow(rules: Option<&Value>, arch: &str) -> bool {
    rules_allow_on(rules, mojang_os(), os_version(), arch)
}

/// [rules_allow] on a given system (Mojang's OS name, its version, the game's architecture).
fn rules_allow_on(rules: Option<&Value>, os_name: &str, os_version: Option<&str>, arch: &str) -> bool {
    let Some(rules) = rules.and_then(Value::as_array) else { return true };
    let mut allowed = false;
    for rule in rules {
        if rule_matches_on(rule, os_name, os_version, arch) {
            allowed = rule["action"].as_str() == Some("allow");
        }
    }
    allowed
}

pub(crate) fn maven_path(name: &str) -> Option<String> {
    let (coords, ext) = name.split_once('@').unwrap_or((name, "jar"));
    let parts: Vec<&str> = coords.split(':').collect();
    if parts.len() < 3 {
        return None;
    }
    let (group, artifact, version) = (parts[0], parts[1], parts[2]);
    let classifier = parts.get(3).map(|c| format!("-{c}")).unwrap_or_default();
    Some(format!(
        "{}/{artifact}/{version}/{artifact}-{version}{classifier}.{ext}",
        group.replace('.', "/")
    ))
}

fn library_key(name: &str) -> String {
    let parts: Vec<&str> = name.split(':').collect();
    match parts.as_slice() {
        [group, artifact, _, classifier, ..] => format!("{group}:{artifact}:{classifier}"),
        [group, artifact, ..] => format!("{group}:{artifact}"),
        _ => name.to_owned(),
    }
}

fn safe_join(base: &Path, relative: &str) -> CmdResult<PathBuf> {
    let rel = Path::new(relative);
    // Only plain names: on Windows "/etc" and "C:x" aren't absolute but still escape `base` when joined.
    if rel.components().any(|c| !matches!(c, std::path::Component::Normal(_) | std::path::Component::CurDir)) {
        return Err("Refused an unsafe file path from version metadata".into());
    }
    Ok(base.join(rel))
}

fn check_host(url: &str) -> CmdResult<()> {
    let parsed = url::Url::parse(url).map_err(|_| "Invalid download URL".to_string())?;
    let trusted = parsed.scheme() == "https"
        && parsed.port().is_none()
        && parsed.username().is_empty()
        && parsed.host_str().is_some_and(|h| ALLOWED_HOSTS.contains(&h));
    // Legacy Fabric's LWJGL 2 for 1.8.9 on Linux: those exact files only, never the rest of that host (lwjgl2_linux.rs).
    if !trusted && !crate::lwjgl2_linux::pinned_url(url) {
        return Err(format!("Refused a download from an unverified source ({})", parsed.host_str().unwrap_or("?")));
    }
    Ok(())
}

/// The Java a launch uses: Mojang's runtime component, the oldest major version a custom Java in Settings may be, and the
/// component to use where Mojang has no build of the first for this computer. Flint's choice for the line
/// (`runtime::java_override`) when it has one, otherwise the version file's.
fn java_for(version: &Value, flint: Option<crate::runtime::JavaChoice>) -> (&str, Option<u64>, Option<&str>) {
    match flint {
        Some(choice) => (choice.component, Some(choice.minimum), Some(choice.fallback)),
        None => (version["javaVersion"]["component"].as_str().unwrap_or("jre-legacy"), version["javaVersion"]["majorVersion"].as_u64(), None),
    }
}

/// Flint's Java for a launch of `profile` (`runtime::java_override`), raised to Mojang's runtime for the newest Java the mods
/// in its folder are built for (`runtime::java_for_mods`; Flint's performance sets all run on their line's own Java).
fn launch_java(state: &AppState, profile: &Profile, version: &Value) -> Option<crate::runtime::JavaChoice> {
    let flint = crate::runtime::java_override(crate::runtime::enabled(state), profile);
    if profile.loader != "fabric" {
        return flint;
    }
    let major = flint.map(|c| c.major).or_else(|| version["javaVersion"]["majorVersion"].as_u64()).unwrap_or(8);
    let mods = crate::perfcore::java_needed(&crate::perfcore::scan_mods(&state.paths.profile_dir(&profile.id).join("mods")));
    crate::runtime::java_for_mods(major, mods).or(flint)
}

/// Whether a mod in `mods` (a profile's mods folder) is built for a newer Java than `java`, on any line (Fabric profiles; a
/// Java whose version can't be read counts as new enough, as the launch goes ahead with it either way).
fn java_too_old(loader: &str, mods: &Path, java: &Path) -> bool {
    loader == "fabric"
        && crate::jvmcache::java_major(java).is_some_and(|major| crate::perfcore::java_needed(&crate::perfcore::scan_mods(mods)) > u64::from(major))
}

/// Whether a launch looks again at the Java its mods need: only when mods may have come in after the install chose its Java
/// (a first Play's performance set, or libraries just added for the player's mods). Otherwise the install saw the final
/// mods folder, and a later Play pays nothing extra.
fn mods_changed_after_install(settled: bool, libraries_added: bool) -> bool {
    !settled || libraries_added
}

/// A version that runs under Rosetta 2 ([needs_rosetta]) can't start on a Mac without it: said before anything downloads,
/// with Install Rosetta on Home (Fix-it, repair.rs, installs it and starts the game).
fn check_platform(game_version: &str, rosetta: bool) -> CmdResult<()> {
    if rosetta && !crate::rosetta::installed() {
        return Err(crate::rosetta::missing_message(game_version));
    }
    Ok(())
}

fn sha1_file(path: &Path) -> Option<String> {
    use std::io::Read;
    let mut file = std::fs::File::open(path).ok()?;
    let mut hasher = Sha1::new();
    let mut buf = vec![0u8; 1 << 16];
    loop {
        let n = file.read(&mut buf).ok()?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Some(hex::encode(hasher.finalize()))
}

// ---------- metadata ----------

async fn fetch_verified_text(state: &AppState, url: &str, sha1: Option<&str>, context: &str) -> CmdResult<String> {
    check_host(url)?;
    // Asked again when the line drops or freezes (core::get_body).
    let (status, text) = get_body(&state.http, url, None).await.map_err(|e| format!("{context}: {e}"))?;
    if !status.is_success() {
        return Err(format!("{context}: HTTP {}", status.as_u16()));
    }
    if let Some(expected) = sha1 {
        if hex::encode(Sha1::digest(text.as_bytes())) != expected {
            return Err(format!("{context}: the file failed its integrity check"));
        }
    }
    Ok(text)
}

async fn vanilla_version(state: &AppState, id: &str) -> CmdResult<Value> {
    let path = state.paths.game().join("versions").join(id).join(format!("{id}.json"));
    if let Some(value) = read_json_opt::<Value>(&path) {
        if value["id"].as_str() == Some(id) {
            return Ok(value);
        }
    }
    let manifest = get_json(&state.http, MANIFEST_URL, "Could not reach Mojang").await?;
    let entry = manifest["versions"]
        .as_array()
        .and_then(|v| v.iter().find(|x| x["id"].as_str() == Some(id)))
        .ok_or_else(|| format!("Minecraft {id} isn't listed by Mojang"))?;
    let text = fetch_verified_text(
        state,
        entry["url"].as_str().ok_or("Bad manifest")?,
        entry["sha1"].as_str(),
        "Minecraft version metadata",
    )
    .await?;
    let value: Value = serde_json::from_str(&text).map_err(|e| e.to_string())?;
    std::fs::create_dir_all(path.parent().unwrap()).map_err(err("Could not create the game folder"))?;
    std::fs::write(&path, text).map_err(err("Could not save version metadata"))?;
    Ok(value)
}

/// Where a game version's Fabric comes from. Official Fabric's meta doesn't list Minecraft 1.8.9; Ornithe's does: the
/// official Fabric Loader with Ornithe's (Calamus, generation 2) intermediary. The two metas answer in the same format.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum LoaderSource {
    Fabric,
    Ornithe,
}

impl LoaderSource {
    fn for_game(game: &str) -> Self {
        if crate::ornithe::on_ornithe(game) {
            LoaderSource::Ornithe
        } else {
            LoaderSource::Fabric
        }
    }

    fn loaders_url(self, game: &str) -> String {
        match self {
            LoaderSource::Fabric => format!("{FABRIC_META}/versions/loader/{game}"),
            LoaderSource::Ornithe => format!("{ORNITHE_META}/versions/fabric-loader/{game}"),
        }
    }

    fn profile_url(self, game: &str, loader: &str) -> String {
        match self {
            LoaderSource::Fabric => format!("{FABRIC_META}/versions/loader/{game}/{loader}/profile/json"),
            LoaderSource::Ornithe => format!("{ORNITHE_META}/versions/fabric-loader/{game}/{loader}/profile/json"),
        }
    }

    /// The profile's folder under `versions/`: the profile's own id, so an Ornithe profile never shares an official one's.
    fn profile_dir(self, game: &str, loader: &str) -> String {
        match self {
            LoaderSource::Fabric => format!("fabric-loader-{loader}-{game}"),
            LoaderSource::Ornithe => format!("fabric-loader-{loader}-{game}-ornithe-gen2"),
        }
    }

    fn name(self) -> &'static str {
        match self {
            LoaderSource::Fabric => "Fabric",
            LoaderSource::Ornithe => "Ornithe (Fabric for 1.8.9)",
        }
    }

    /// Ornithe's library upgrades for a game version: the libraries its own installer adds to the loader profile, above all a
    /// newer log4j for 1.8.9 (Mojang's 2.0-beta9 has no `Logger.debug(String, Object)`, which Mixin calls for Ornithe's
    /// mods: Mod Menu Ornithe with OSL failed at start without it). None for official Fabric.
    fn library_upgrades_url(self, game: &str) -> Option<String> {
        match self {
            LoaderSource::Fabric => None,
            LoaderSource::Ornithe => Some(format!("{ORNITHE_META}/versions/libraries/{game}")),
        }
    }

    /// The version a profile may build on. Ornithe names its own copy of vanilla 1.8.9 (`1.8.9-vanilla`, which swaps in
    /// Legacy Fabric's LWJGL builds); Flint runs it on Mojang's own 1.8.9, which Fabric Loader runs as is.
    fn check_inherits(self, profile: &Value, game: &str) -> CmdResult<()> {
        let parent = profile["inheritsFrom"].as_str().unwrap_or_default();
        let ok = parent == game || (self == LoaderSource::Ornithe && parent == format!("{game}-vanilla"));
        if ok {
            Ok(())
        } else {
            Err(format!("{} returned a profile for another Minecraft version", self.name()))
        }
    }
}

/// Marks a kept loader profile that has Ornithe's library upgrades in it (a profile kept before Flint added them is fetched
/// again).
const LIBRARY_UPGRADES_APPLIED: &str = "flintLibraryUpgrades";

/// Adds Ornithe's library upgrades (`[{name, url}]`, as its installer adds them) to a loader profile's libraries: a profile
/// library takes the place of Mojang's with the same group and name, so Mojang's log4j 2.0-beta9 gives way. LWJGL is left as
/// Mojang's (Flint runs Mojang's own 1.8.9 and its natives); a library already in the profile stays. Returns how many came in.
fn add_library_upgrades(profile: &mut Value, upgrades: &Value) -> CmdResult<usize> {
    let list = upgrades.as_array().ok_or("Ornithe's library upgrades aren't a list")?;
    let libraries = profile["libraries"].as_array_mut().ok_or("Bad Fabric profile")?;
    let mut keys: HashSet<String> = libraries.iter().filter_map(|l| l["name"].as_str()).map(library_key).collect();
    let mut added = 0;
    for upgrade in list {
        let name = upgrade["name"].as_str().ok_or("Bad library upgrade")?;
        maven_path(name).ok_or("Bad library upgrade name")?;
        if name.starts_with("org.lwjgl") {
            continue;
        }
        let url = upgrade["url"].as_str().unwrap_or("https://libraries.minecraft.net/");
        check_host(url)?;
        if keys.insert(library_key(name)) {
            libraries.push(json!({ "name": name, "url": url }));
            added += 1;
        }
    }
    profile[LIBRARY_UPGRADES_APPLIED] = json!(true);
    Ok(added)
}

/// A maven's `.sha1` file: the 40 hex digits it starts with (some mavens add the file name after them).
fn parse_maven_sha1(text: &str) -> Option<String> {
    let first = text.split_whitespace().next()?.to_ascii_lowercase();
    (first.len() == 40 && first.chars().all(|c| c.is_ascii_hexdigit())).then_some(first)
}

/// The jar URLs of the profile's libraries that list no sha1 (index, URL). Fabric Loader and Ornithe's intermediary are
/// listed without one; their mavens publish `<jar>.sha1` beside each jar.
fn libraries_missing_sha1(profile: &Value, default_maven: &str) -> CmdResult<Vec<(usize, String)>> {
    let mut out = Vec::new();
    for (i, lib) in profile["libraries"].as_array().into_iter().flatten().enumerate() {
        if lib["sha1"].as_str().is_some_and(|s| parse_maven_sha1(s).is_some()) {
            continue;
        }
        let name = lib["name"].as_str().ok_or("Bad Fabric library")?;
        let rel = maven_path(name).ok_or("Bad Fabric library name")?;
        let base = lib["url"].as_str().unwrap_or(default_maven);
        out.push((i, format!("{}/{rel}", base.trim_end_matches('/'))));
    }
    Ok(out)
}

/// Gives every library of a freshly downloaded loader profile a sha1 before the profile is kept, so each jar is checked
/// on download and on every later check, like Mojang's files.
async fn fill_library_hashes(state: &AppState, profile: &mut Value) -> CmdResult<()> {
    // Asked all at once (a first Play waited for one round trip per library before).
    let missing: Vec<(usize, String)> = libraries_missing_sha1(profile, "https://maven.fabricmc.net/")?.into_iter().map(|(i, url)| (i, format!("{url}.sha1"))).collect();
    let answers = futures_util::future::join_all(missing.iter().map(|(_, url)| fetch_verified_text(state, url, None, "Could not check a Fabric library"))).await;
    for ((i, _), text) in missing.into_iter().zip(answers) {
        let sha1 = parse_maven_sha1(&text?).ok_or("A Fabric library's published checksum is malformed")?;
        profile["libraries"][i]["sha1"] = json!(sha1);
    }
    Ok(())
}

/// The loader versions a game version can have, newest first, as (version, stable), from official Fabric's meta or, for
/// 1.8.9, Ornithe's. Kept for ten minutes: the loader picker and Repair both ask.
pub(crate) async fn loader_versions(state: &AppState, game: &str) -> CmdResult<Vec<(String, bool)>> {
    type Kept = HashMap<String, (std::time::Instant, Vec<(String, bool)>)>;
    static KEPT: std::sync::LazyLock<std::sync::Mutex<Kept>> = std::sync::LazyLock::new(Default::default);
    if let Some((at, list)) = KEPT.lock().unwrap_or_else(|e| e.into_inner()).get(game) {
        if at.elapsed() < Duration::from_secs(600) {
            return Ok(list.clone());
        }
    }
    let source = LoaderSource::for_game(game);
    let value = get_json(&state.http, &source.loaders_url(game), &format!("Could not reach {}", source.name())).await?;
    let list: Vec<(String, bool)> = value
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|x| Some((x["loader"]["version"].as_str()?.to_owned(), x["loader"]["stable"].as_bool().unwrap_or(false))))
        .collect();
    if list.is_empty() {
        return Err(format!("{} has no loader for Minecraft {game}", source.name()));
    }
    KEPT.lock().unwrap_or_else(|e| e.into_inner()).insert(game.to_owned(), (std::time::Instant::now(), list.clone()));
    Ok(list)
}

/// "Fabric", or "Ornithe (Fabric for 1.8.9)".
pub(crate) fn loader_source_name(game: &str) -> &'static str {
    LoaderSource::for_game(game).name()
}

/// Fetches and keeps a loader version's profile for a game version (checked as Play checks it), before a profile is
/// switched to it: a version its meta doesn't have fails here and the profile stays as it was.
pub(crate) async fn prepare_loader(state: &AppState, game: &str, loader: &str) -> CmdResult<()> {
    fabric_profile(state, game, Some(loader)).await.map(|_| ())
}

/// Whether the profile's game is running.
pub(crate) fn is_running(state: &AppState, id: &str) -> bool {
    state.running.lock().unwrap().contains_key(id)
}

/// The oldest Fabric Loader Flint's game runtime loads on (its fabric.mod.json `depends.fabricloader`): the modern
/// lines' runtime and 1.8.9's (Ornithe) runtime. A test reads both files so this can't drift.
pub(crate) fn runtime_min_loader(game: &str) -> &'static str {
    if game == "1.8.9" { "0.20.1" } else { "0.19.5" }
}

/// A profile's pinned loader, raised to the runtime's minimum: a modpack (or a .flintpack, or an older profile) may pin
/// an older Fabric Loader, on which Fabric refuses to start Flint ("requires version 0.19.5 or later").
pub(crate) fn loader_at_least_runtime(game: &str, pinned: &str) -> String {
    let min = runtime_min_loader(game);
    if crate::fabricver::compare(pinned, min) == std::cmp::Ordering::Less { min.to_owned() } else { pinned.to_owned() }
}

async fn fabric_profile(state: &AppState, game: &str, pinned: Option<&str>) -> CmdResult<(Value, String)> {
    let source = LoaderSource::for_game(game);
    let loader = match pinned {
        Some(v) => loader_at_least_runtime(game, v),
        None => {
            let loaders = get_json(&state.http, &source.loaders_url(game), &format!("Could not reach {}", source.name())).await?;
            loaders
                .as_array()
                .and_then(|l| {
                    l.iter()
                        .find(|x| x["loader"]["stable"].as_bool() == Some(true))
                        .or_else(|| l.first())
                })
                .and_then(|x| x["loader"]["version"].as_str())
                .map(str::to_owned)
                .ok_or_else(|| format!("Fabric has no loader for Minecraft {game}"))?
        }
    };
    if !loader.chars().all(|c| c.is_ascii_alphanumeric() || c == '.' || c == '+' || c == '-') {
        return Err("Unexpected Fabric loader version".into());
    }
    let path = state
        .paths
        .game()
        .join("versions")
        .join(source.profile_dir(game, &loader))
        .join("profile.json");
    let kept = read_json_opt::<Value>(&path);
    if let Some(value) = &kept {
        if source.library_upgrades_url(game).is_none() || value[LIBRARY_UPGRADES_APPLIED].as_bool() == Some(true) {
            return Ok((value.clone(), loader));
        }
    }
    match download_fabric_profile(state, source, game, &loader).await {
        Ok(value) => {
            write_json(&path, &value)?;
            Ok((value, loader))
        }
        // A profile kept from before Ornithe's library upgrades still launches while Ornithe can't be reached.
        Err(error) => match kept {
            Some(value) => {
                eprintln!("[flint] Ornithe's profile couldn't be refreshed ({error}); launching with the kept one");
                Ok((value, loader))
            }
            None => Err(error),
        },
    }
}

/// A loader profile fresh from its meta: checked, with Ornithe's library upgrades in it (when they can be had; without them
/// it is fetched again next time) and every library's sha1.
async fn download_fabric_profile(state: &AppState, source: LoaderSource, game: &str, loader: &str) -> CmdResult<Value> {
    // The profile and Ornithe's library upgrades are asked for at once (one round trip instead of two on a first Play).
    let upgrades_url = source.library_upgrades_url(game);
    let (profile_url, context) = (source.profile_url(game, loader), format!("Could not load the {} profile", source.name()));
    let (value, upgrades) = tokio::join!(get_json(&state.http, &profile_url, &context), async {
        match &upgrades_url {
            Some(url) => Some(get_json(&state.http, url, "Could not load Ornithe's library upgrades").await),
            None => None,
        }
    });
    let mut value = value?;
    if value["mainClass"].as_str().is_none() {
        return Err(format!("{} returned an incomplete profile", source.name()));
    }
    source.check_inherits(&value, game)?;
    if let Some(upgrades) = upgrades {
        match upgrades {
            Ok(upgrades) => {
                add_library_upgrades(&mut value, &upgrades)?;
            }
            Err(error) => eprintln!("[flint] {error}; the profile is fetched again next time"),
        }
    }
    fill_library_hashes(state, &mut value).await?;
    Ok(value)
}

/// The platform of Mojang's runtime index a launch takes its Java from. `rosetta`: the game runs as x86_64 under Rosetta 2
/// on Apple silicon, so on Mojang's Intel Java (`mac-os`), as the official launcher does.
fn runtime_platform(index: &Value, component: &str, rosetta: bool) -> Option<&'static str> {
    let has = |p: &str| index[p][component].as_array().is_some_and(|a| !a.is_empty());
    let candidates: &[&'static str] = match (std::env::consts::OS, std::env::consts::ARCH) {
        ("macos", _) if rosetta => &["mac-os"],
        ("macos", "aarch64") => &["mac-os-arm64", "mac-os"],
        ("macos", _) => &["mac-os"],
        ("windows", "aarch64") => &["windows-arm64", "windows-x64"],
        ("windows", "x86") => &["windows-x86"],
        ("windows", _) => &["windows-x64"],
        ("linux", "x86") => &["linux-i386"],
        _ => &["linux"],
    };
    candidates.iter().copied().find(|p| has(p))
}

fn java_binary(dir: &Path) -> PathBuf {
    match std::env::consts::OS {
        "macos" => dir.join("jre.bundle/Contents/Home/bin/java"),
        "windows" => dir.join("bin/javaw.exe"),
        _ => dir.join("bin/java"),
    }
}

/// How long a downloaded copy of Mojang's Java runtime index is used without asking again.
const RUNTIME_INDEX_MAX_AGE: Duration = Duration::from_secs(6 * 3600);

/// A cached JSON object, optionally only if the file was written within `max_age`.
fn cached_json(path: &Path, max_age: Option<Duration>) -> Option<Value> {
    if let Some(max_age) = max_age {
        let age = std::fs::metadata(path).ok()?.modified().ok()?.elapsed().ok()?;
        if age > max_age {
            return None;
        }
    }
    read_json_opt::<Value>(path).filter(Value::is_object)
}

/// Mojang's Java runtime index, kept in `runtimes/index.json`. A recent copy is used without a
/// network request. An older one is used as it is too, and refreshed in the background for the
/// next launch, so Play never waits on Mojang for a list it already has (a runtime Mojang has
/// since replaced still runs the game; the next launch moves to the new one). Only a missing or
/// unreadable copy is fetched before going on. The index only points at manifests, which are
/// verified by SHA-1 before use.
async fn runtime_index(state: &AppState) -> CmdResult<Value> {
    let path = state.paths.runtimes().join("index.json");
    if let Some(index) = cached_json(&path, Some(RUNTIME_INDEX_MAX_AGE)) {
        return Ok(index);
    }
    if let Some(index) = cached_json(&path, None) {
        refresh_runtime_index(state.http.clone(), path);
        return Ok(index);
    }
    let index = get_json(&state.http, RUNTIME_INDEX, "Could not reach Mojang's Java runtime list").await?;
    let _ = write_json(&path, &index);
    Ok(index)
}

/// Fetches a newer runtime index into `path` in the background (one fetch at a time); a failure keeps the old copy.
fn refresh_runtime_index(http: reqwest::Client, path: PathBuf) {
    static REFRESHING: AtomicBool = AtomicBool::new(false);
    if REFRESHING.swap(true, Ordering::SeqCst) {
        return;
    }
    tauri::async_runtime::spawn(async move {
        if let Ok(index) = get_json(&http, RUNTIME_INDEX, "Could not reach Mojang's Java runtime list").await {
            if index.is_object() {
                let _ = write_json(&path, &index);
            }
        }
        REFRESHING.store(false, Ordering::SeqCst);
    });
}

/// A runtime manifest, reused from `cache` only while it still matches the SHA-1 the index lists.
async fn runtime_manifest(state: &AppState, url: &str, sha1: Option<&str>, cache: &Path) -> CmdResult<Value> {
    if let (Some(expected), Ok(bytes)) = (sha1, std::fs::read(cache)) {
        if hex::encode(Sha1::digest(&bytes)) == expected {
            if let Ok(value) = serde_json::from_slice::<Value>(&bytes) {
                return Ok(value);
            }
        }
    }
    let text = fetch_verified_text(state, url, sha1, "Java runtime manifest").await?;
    if sha1.is_some() {
        if let Some(parent) = cache.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        let _ = std::fs::write(cache, &text);
    }
    serde_json::from_str(&text).map_err(|e| e.to_string())
}

#[allow(clippy::too_many_arguments)]
async fn java_runtime(
    state: &AppState,
    game_version: &str,
    component: &str,
    fallback: Option<&str>,
    required_major: Option<u64>,
    rosetta: bool,
    downloads: &mut Vec<Download>,
    links: &mut Vec<(PathBuf, String)>,
) -> CmdResult<PathBuf> {
    let settings = load_settings(state);
    if let Some(custom) = settings["javaPath"].as_str().filter(|p| !p.trim().is_empty()) {
        let java = crate::data::inspect_java(custom)
            .await
            .map_err(|e| format!("The custom Java in Settings can't be used: {e}"))?;
        if let (Some(need), Some(have)) = (required_major, java.major) {
            if u64::from(have) < need {
                return Err(format!(
                    "The custom Java in Settings is Java {have}, but Minecraft {game_version} needs Java {need} or newer. Choose a newer Java, or clear the custom path to use Flint's managed Java."
                ));
            }
        }
        return Ok(PathBuf::from(custom.trim()));
    }
    let index = runtime_index(state).await?;
    // Where Mojang has no build of the Java Flint picked for this line, the line's own (runtime::JAVA_FOR_LINE).
    let component = match fallback {
        Some(other) if runtime_platform(&index, component, rosetta).is_none() && runtime_platform(&index, other, rosetta).is_some() => other,
        _ => component,
    };
    let platform = runtime_platform(&index, component, rosetta)
        .ok_or_else(|| format!("Mojang has no Java runtime ({component}) for this computer"))?;
    let entry = &index[platform][component][0];
    let dir = state.paths.runtimes().join(component).join(platform);
    let manifest = runtime_manifest(
        state,
        entry["manifest"]["url"].as_str().ok_or("Bad runtime index")?,
        entry["manifest"]["sha1"].as_str(),
        &state.paths.runtimes().join(component).join(format!("{platform}.manifest.json")),
    )
    .await?;
    for (path, file) in manifest["files"].as_object().ok_or("Bad runtime manifest")? {
        let target = safe_join(&dir, path)?;
        match file["type"].as_str() {
            Some("directory") => {
                std::fs::create_dir_all(&target).map_err(err("Could not create the Java folder"))?;
            }
            Some("file") => {
                let raw = &file["downloads"]["raw"];
                downloads.push(Download {
                    url: raw["url"].as_str().ok_or("Bad runtime file")?.to_owned(),
                    path: target,
                    sha1: raw["sha1"].as_str().map(str::to_owned),
                    size: raw["size"].as_u64(),
                    executable: file["executable"].as_bool().unwrap_or(false),
                    packed: packed_copy(file).filter(|_| raw["sha1"].is_string() && raw["size"].is_u64()),
                });
            }
            Some("link") => {
                if let Some(t) = file["target"].as_str() {
                    links.push((target, t.to_owned()));
                }
            }
            _ => {}
        }
    }
    Ok(java_binary(&dir))
}

// ---------- downloads ----------

/// A file whose SHA-1 was checked, with the size and modification time it had at the time.
#[derive(serde::Serialize, serde::Deserialize, Clone, PartialEq, Debug)]
struct VerifiedFile {
    size: u64,
    modified: u128,
    sha1: String,
}

/// Remembers which game files were already hash-checked (`minecraft/.flint-verified.json`), so a
/// launch only re-hashes files whose size or modification time changed since. Repair ignores it.
type VerifiedFiles = HashMap<String, VerifiedFile>;

fn modified_nanos(meta: &std::fs::Metadata) -> Option<u128> {
    meta.modified().ok()?.duration_since(std::time::UNIX_EPOCH).ok().map(|d| d.as_nanos())
}

/// Whether a file must be (re)downloaded. Sizes are always compared; with `deep`, the SHA-1 is
/// checked too, unless `verified` shows this exact file (same size and modification time) already
/// passed the same hash and `trust_verified` allows reusing that result.
fn needs_download(item: &Download, deep: bool, verified: &mut VerifiedFiles, trust_verified: bool) -> bool {
    let Ok(meta) = std::fs::metadata(&item.path) else { return true };
    if item.size.is_some_and(|s| s != meta.len()) {
        return true;
    }
    let (true, Some(expected)) = (deep, &item.sha1) else { return false };
    let key = item.path.to_string_lossy().into_owned();
    let stamp = modified_nanos(&meta).map(|modified| VerifiedFile { size: meta.len(), modified, sha1: expected.clone() });
    if trust_verified && stamp.is_some() && verified.get(&key) == stamp.as_ref() {
        return false;
    }
    let ok = sha1_file(&item.path).as_deref() == Some(expected.as_str());
    match (ok, stamp) {
        (true, Some(stamp)) => {
            verified.insert(key, stamp);
        }
        _ => {
            verified.remove(&key);
        }
    }
    !ok
}

/// The sizes of the files in the folders that hold many of a check's files, each folder read with one listing instead
/// of one query per file. On Windows a listing carries every file's size, so the ~4,000 assets of a version are checked
/// in a few milliseconds instead of a few hundred; elsewhere it costs about what the queries did. Symbolic links and
/// folders that can't be listed are left to the per-file check.
#[derive(Default)]
struct Listed {
    /// Each folder listed whole, with its files' sizes by name: a file not named there is missing.
    folders: HashMap<PathBuf, HashMap<String, u64>>,
    /// Outside Windows, each listed folder's names in lower case: a name there only in another case may be the same file
    /// (macOS usually ignores case, Linux doesn't), so the per-file check decides it.
    folded: HashMap<PathBuf, std::collections::HashSet<String>>,
}

impl Listed {
    /// Folders with fewer files to check than this are checked file by file.
    const MIN_FILES: usize = 8;

    fn read<'a>(paths: impl Iterator<Item = &'a Path>) -> Self {
        let mut per_folder: HashMap<&Path, usize> = HashMap::new();
        for path in paths {
            if let Some(parent) = path.parent() {
                *per_folder.entry(parent).or_default() += 1;
            }
        }
        let folders: Vec<&Path> = per_folder.into_iter().filter(|(_, count)| *count >= Self::MIN_FILES).map(|(folder, _)| folder).collect();
        let mut listed = Listed::default();
        for (folder, sizes) in folders.iter().zip(Self::list_all(&folders)) {
            if let Some(sizes) = sizes {
                if !cfg!(windows) {
                    listed.folded.insert(folder.to_path_buf(), sizes.keys().map(|name| name.to_lowercase()).collect());
                }
                listed.folders.insert(folder.to_path_buf(), sizes);
            }
        }
        listed
    }

    /// The most folders listed at once: a version's ~4,000 assets sit in 256 folders, and listing them one after another
    /// was most of the file check before every Play (0.25-0.35 s measured under load).
    const LIST_THREADS: usize = 6;

    /// Each folder's listing ([Self::list_one]), in order; several at a time when there are many.
    fn list_all(folders: &[&Path]) -> Vec<Option<HashMap<String, u64>>> {
        let threads = std::thread::available_parallelism().map_or(2, std::num::NonZeroUsize::get).clamp(2, Self::LIST_THREADS);
        if folders.len() < 16 {
            return folders.iter().map(|folder| Self::list_one(folder)).collect();
        }
        let next = std::sync::atomic::AtomicUsize::new(0);
        let mut out: Vec<Option<HashMap<String, u64>>> = vec![None; folders.len()];
        std::thread::scope(|scope| {
            let workers: Vec<_> = (0..threads)
                .map(|_| {
                    scope.spawn(|| {
                        let mut mine = Vec::new();
                        loop {
                            let i = next.fetch_add(1, Ordering::Relaxed);
                            let Some(folder) = folders.get(i) else { break };
                            mine.push((i, Self::list_one(folder)));
                        }
                        mine
                    })
                })
                .collect();
            for worker in workers {
                // A panic while listing goes on to the caller, as it did when the folders were listed here one by one.
                for (i, sizes) in worker.join().unwrap_or_else(|panic| std::panic::resume_unwind(panic)) {
                    out[i] = sizes;
                }
            }
        });
        out
    }

    /// One folder's files and sizes, when it could be read whole (an empty listing when it isn't there yet: a first install,
    /// every file in it missing); `None` leaves its files to the per-file check.
    fn list_one(folder: &Path) -> Option<HashMap<String, u64>> {
        let entries = match std::fs::read_dir(folder) {
            Ok(entries) => entries,
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Some(HashMap::new()),
            Err(_) => return None,
        };
        let mut sizes = HashMap::new();
        for entry in entries {
            let entry = entry.ok()?;
            match entry.file_type() {
                Ok(kind) if kind.is_file() => {
                    sizes.insert(Self::key(&entry.file_name()), entry.metadata().ok()?.len());
                }
                // A link (followed by the per-file check) or anything else unexpected: checked file by file.
                Ok(kind) if kind.is_dir() => {}
                _ => return None,
            }
        }
        Some(sizes)
    }

    /// `Some(size)` for a file of a listed folder (`Some(None)`: missing); `None` when the per-file check must decide (its
    /// folder wasn't listed, or only another case of its name is there).
    fn size(&self, path: &Path) -> Option<Option<u64>> {
        let folder = path.parent()?;
        let sizes = self.folders.get(folder)?;
        let name = path.file_name()?;
        if let Some(size) = sizes.get(&Self::key(name)) {
            return Some(Some(*size));
        }
        if self.folded.get(folder).is_some_and(|names| names.contains(&name.to_string_lossy().to_lowercase())) {
            return None;
        }
        Some(None)
    }

    /// A file name as compared: on Windows, whatever its case.
    fn key(name: &std::ffi::OsStr) -> String {
        let text = name.to_string_lossy();
        if cfg!(windows) {
            text.to_lowercase()
        } else {
            text.into_owned()
        }
    }
}

/// Names the part of the game a file belongs to, for error messages.
fn component_name(state: &AppState, path: &Path) -> &'static str {
    let game = state.paths.game();
    if path.starts_with(state.paths.runtimes()) {
        "Java runtime file"
    } else if path.starts_with(game.join("assets/objects")) {
        "game asset"
    } else if path.starts_with(game.join("assets")) {
        "logging configuration"
    } else if path.starts_with(game.join("libraries")) {
        "game library"
    } else if path.starts_with(game.join("versions")) {
        "Minecraft client"
    } else {
        "game file"
    }
}

/// Explains a download that failed after its retries, naming the file and where it came from.
fn download_failure(state: &AppState, item: &Download, reason: &str) -> String {
    let what = component_name(state, &item.path);
    let name = item.path.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let host = url::Url::parse(&item.url).ok().and_then(|u| u.host_str().map(str::to_owned)).unwrap_or_else(|| "an unknown address".into());
    let reason = match reason {
        "integrity check failed" => "the file didn't match its published checksum, so it was discarded",
        "size mismatch" => "the file arrived incomplete",
        other => other,
    };
    format!("Couldn't download the {what} {name} from {host}: {reason}. Files that finished downloading are kept, so Retry continues from here.")
}

/// `ranges`: a large file may come in ranges (resume.rs) when its server serves them.
async fn fetch_one(state: &AppState, item: &Download, done: &AtomicU64, cancel: &AtomicBool, ranges: bool) -> CmdResult<()> {
    if check_host(&item.url).is_err() {
        let host = url::Url::parse(&item.url).ok().and_then(|u| u.host_str().map(str::to_owned)).unwrap_or_else(|| "an unknown address".into());
        return Err(format!(
            "Flint refused to download the {} {} because its address ({host}) isn't an official Minecraft or Fabric download server.",
            component_name(state, &item.path),
            item.path.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default()
        ));
    }
    if let Some(parent) = item.path.parent() {
        tokio::fs::create_dir_all(parent).await.map_err(err("Could not create a game folder"))?;
    }
    // Each download needs its own partial file. Deriving it from the stem alone made files such as
    // java.policy and java.security (or java.exe and java.dll) share one while downloading in
    // parallel, so a verified stream could be renamed over another file's bytes.
    let part = crate::jobs::part_path(&item.path);
    // Two installs of one Minecraft version (two profiles) want the same files: one at a time writes each partial file,
    // and a file the other just put in place whole isn't fetched again.
    let claim = crate::resume::claim(&item.path).await;
    if claim.waited && !needs_download(item, item.sha1.is_some(), &mut VerifiedFiles::new(), false) {
        return Ok(());
    }
    // However this download ends (including when it is dropped because another download failed or the install was
    // paused), a partial file worth continuing stays for the next attempt or Retry (resume.rs); anything else goes. It is
    // renamed away on success.
    let _guard = PartialGuard { path: &part };
    // Mojang's compressed copy first (a Java runtime file), unless a partial copy of the file itself waits to be continued.
    // Any trouble with it, and the file itself is fetched as before, with every retry.
    if let Some(packed) = item.packed.as_ref().filter(|_| !part.exists() && !crate::resume::range_part(&part, 0).exists()) {
        match fetch_packed(state, item, packed, &part, done, cancel).await {
            Ok(()) => return finish_download(item, &part).await,
            Err(e) if e.message == "__cancelled__" => return Err(e.message),
            Err(e) => {
                let _ = std::fs::remove_file(&part);
                eprintln!("[flint] the compressed copy of {} didn't come ({}); fetching the file itself", item.path.file_name().map(|n| n.to_string_lossy()).unwrap_or_default(), e.message);
            }
        }
    }
    let mut last = crate::resume::Failure::from("no attempt was made");
    let mut checksum_failures = 0;
    // Range files an earlier, interrupted ranged download left are continued as ranges whatever `ranges` says.
    let mut try_ranges = item.size.is_some_and(|size| size >= crate::resume::RANGED_MIN) && (ranges || crate::resume::range_part(&part, 0).exists());
    // A dropped or stalled connection and a busy server are tried again (resume::ATTEMPTS, waiting resume::backoff or the
    // server's Retry-After), each attempt continuing what the last one kept; a refusal (404) is not.
    for attempt in 0..crate::resume::ATTEMPTS {
        if attempt > 0 {
            let Some(wait) = crate::resume::backoff(attempt, last.retry) else { break };
            let until = std::time::Instant::now() + wait;
            while std::time::Instant::now() < until {
                cancelled(cancel)?;
                tokio::time::sleep(until.saturating_duration_since(std::time::Instant::now()).min(Duration::from_millis(250))).await;
            }
        }
        cancelled(cancel)?;
        // Bytes this attempt added to the shown progress, taken back if it fails (the retry counts them again).
        let counted = AtomicU64::new(0);
        let result: Result<(), crate::resume::Failure> = async {
            // A large file whose server serves ranges comes in a few ranges at once, each continued after an interruption.
            if let (true, Some(size)) = (try_ranges, item.size) {
                match fetch_ranges(state, item, &part, size, done, &counted, cancel).await {
                    Ok(true) => {
                        eprintln!("[flint] download in ranges: {} ({} KB)", item.path.file_name().map(|n| n.to_string_lossy()).unwrap_or_default(), size / 1024);
                        return Ok(finish_download(item, &part).await?);
                    }
                    Ok(false) => try_ranges = false,
                    Err(e) => {
                        // Wrong bytes: nothing of it is kept, and the next attempt is one plain stream. A dropped connection
                        // keeps the ranges, which the next attempt continues.
                        if e.message == "integrity check failed" || e.message == "size mismatch" {
                            let _ = std::fs::remove_file(&part);
                            crate::resume::discard_ranges(&part);
                            try_ranges = false;
                        }
                        return Err(e);
                    }
                }
            }
            let mut hasher = Sha1::new();
            // What an interrupted attempt (or an earlier run of Flint) left: continued from where it stopped.
            let have = std::fs::metadata(&part).map(|m| m.len()).unwrap_or(0);
            let from = if crate::resume::resumable(have, item.size) && crate::resume::seed(&part, have, |b| hasher.update(b)).is_ok() {
                have
            } else {
                hasher = Sha1::new();
                0
            };
            let mut request = state.stream_http.get(&item.url);
            if from > 0 {
                request = request.header(reqwest::header::RANGE, crate::resume::range_from(from));
            }
            // A request slot shared with every other download (resume::INFLIGHT_MAX), held until this stream ends.
            let _slot = crate::resume::slot().await;
            let response = request.send().await.map_err(|e| friendly_network(&e))?;
            let from = if from > 0 {
                let content_range = response.headers().get(reqwest::header::CONTENT_RANGE).and_then(|v| v.to_str().ok());
                if crate::resume::continues(response.status().as_u16(), content_range, from, item.size) {
                    eprintln!("[flint] download continued: {} from {} KB", item.path.file_name().map(|n| n.to_string_lossy()).unwrap_or_default(), from / 1024);
                    from
                } else {
                    // A busy server keeps the partial file for the next attempt; one that sent the whole file (or something
                    // else) starts again from zero.
                    crate::resume::check_status(&response).or_else(|e| if e.retry == crate::resume::Retry::Never { Ok(()) } else { Err(e) })?;
                    let _ = std::fs::remove_file(&part);
                    hasher = Sha1::new();
                    if response.status() != reqwest::StatusCode::OK {
                        return Err(format!("the server didn't continue the download ({})", response.status()).into());
                    }
                    0
                }
            } else {
                0
            };
            crate::resume::check_status(&response)?;
            let mut file = if from > 0 {
                tokio::fs::OpenOptions::new().append(true).open(&part).await.map_err(|e| e.to_string())?
            } else {
                tokio::fs::File::create(&part).await.map_err(|e| e.to_string())?
            };
            done.fetch_add(from, Ordering::Relaxed);
            counted.fetch_add(from, Ordering::Relaxed);
            let mut written = from;
            let mut stream = response.bytes_stream();
            // A stream that stalls is cut (resume::Watch) and the next attempt continues the partial file.
            let mut watch = crate::resume::Watch::new();
            while let Some(chunk) = watch.next(&mut stream).await? {
                cancelled(cancel)?;
                hasher.update(&chunk);
                file.write_all(&chunk).await.map_err(|e| e.to_string())?;
                written += chunk.len() as u64;
                done.fetch_add(chunk.len() as u64, Ordering::Relaxed);
                counted.fetch_add(chunk.len() as u64, Ordering::Relaxed);
            }
            file.flush().await.map_err(|e| e.to_string())?;
            drop(file);
            // The hash covers the whole file, the continued part and the bytes kept from before alike.
            if let Some(expected) = &item.sha1 {
                if hex::encode(hasher.finalize()) != *expected {
                    let _ = std::fs::remove_file(&part);
                    return Err("integrity check failed".into());
                }
            }
            if let Some(size) = item.size {
                if size != written {
                    let _ = std::fs::remove_file(&part);
                    return Err("size mismatch".into());
                }
            }
            Ok(finish_download(item, &part).await?)
        }
        .await;
        if result.is_err() {
            done.fetch_sub(counted.load(Ordering::Relaxed), Ordering::Relaxed);
        }
        match result {
            Ok(()) => return Ok(()),
            Err(e) if e.message == "__cancelled__" => return Err(e.message),
            Err(mut e) => {
                if e.message == "integrity check failed" {
                    checksum_failures += 1;
                    if checksum_failures >= crate::resume::CHECKSUM_ATTEMPTS {
                        e.retry = crate::resume::Retry::Never;
                    }
                }
                eprintln!("[flint] download attempt {} failed: {}: {}", attempt + 1, item.path.file_name().map(|n| n.to_string_lossy()).unwrap_or_default(), e.message);
                last = e;
            }
        }
    }
    Err(download_failure(state, item, &last.message))
}

/// Fetches a file as its LZMA copy (`packed`, Mojang's Java runtime files) into `part`: the copy is read whole and checked
/// against its own SHA-1, unpacked off the async runtime, and written only when the result has the file's own size and
/// SHA-1. Progress counts the file's own bytes (the totals do), in step with the copy as it arrives.
async fn fetch_packed(state: &AppState, item: &Download, packed: &Packed, part: &Path, done: &AtomicU64, cancel: &AtomicBool) -> Result<(), crate::resume::Failure> {
    check_host(&packed.url)?;
    let (Some(size), Some(expected)) = (item.size, item.sha1.clone()) else {
        return Err("the file has no size or checksum to check it by".into());
    };
    let counted = AtomicU64::new(0);
    let result: Result<(), crate::resume::Failure> = async {
        let _slot = crate::resume::slot().await;
        let response = state.stream_http.get(&packed.url).send().await.map_err(|e| friendly_network(&e))?;
        crate::resume::check_status(&response)?;
        let mut body = Vec::with_capacity(packed.size as usize);
        let mut stream = response.bytes_stream();
        let mut watch = crate::resume::Watch::new();
        while let Some(chunk) = watch.next(&mut stream).await? {
            cancelled(cancel)?;
            body.extend_from_slice(chunk.as_ref());
            if body.len() as u64 > packed.size {
                return Err("size mismatch".into());
            }
            let shown = shown_bytes(body.len() as u64, packed.size, size);
            done.fetch_add(shown - counted.swap(shown, Ordering::Relaxed), Ordering::Relaxed);
        }
        if body.len() as u64 != packed.size {
            return Err("size mismatch".into());
        }
        if hex::encode(Sha1::digest(&body)) != packed.sha1 {
            return Err("integrity check failed".into());
        }
        let unpacked = tauri::async_runtime::spawn_blocking(move || unpack_lzma(&body, size)).await.map_err(|e| e.to_string())??;
        if unpacked.len() as u64 != size {
            return Err("size mismatch".into());
        }
        if hex::encode(Sha1::digest(&unpacked)) != expected {
            return Err("integrity check failed".into());
        }
        tokio::fs::write(part, &unpacked).await.map_err(|e| e.to_string())?;
        done.fetch_add(size - counted.swap(size, Ordering::Relaxed), Ordering::Relaxed);
        Ok(())
    }
    .await;
    if result.is_err() {
        done.fetch_sub(counted.load(Ordering::Relaxed), Ordering::Relaxed);
    }
    result
}

/// How many of a file's `size` bytes `received` bytes of its `packed`-byte copy stand for (never more than `size`).
fn shown_bytes(received: u64, packed: u64, size: u64) -> u64 {
    if packed == 0 {
        return 0;
    }
    ((u128::from(received) * u128::from(size)) / u128::from(packed)).min(u128::from(size)) as u64
}

/// Unpacks an LZMA (`.lzma`, "LZMA alone") file of `size` bytes, in memory.
fn unpack_lzma(packed: &[u8], size: u64) -> CmdResult<Vec<u8>> {
    let mut out = Vec::with_capacity(usize::try_from(size).unwrap_or(0).min(PACKED_MAX as usize));
    lzma_rs::lzma_decompress(&mut std::io::Cursor::new(packed), &mut out).map_err(|e| format!("the compressed copy couldn't be unpacked: {e}"))?;
    Ok(out)
}

/// Moves a checked download into place.
async fn finish_download(item: &Download, part: &Path) -> CmdResult<()> {
    #[cfg(unix)]
    if item.executable {
        use std::os::unix::fs::PermissionsExt;
        let _ = std::fs::set_permissions(part, std::fs::Permissions::from_mode(0o755));
    }
    tokio::fs::rename(part, &item.path).await.map_err(|e| e.to_string())
}

/// Fetches `item` (`size` bytes) into `part` as a few ranges at once (resume.rs), its SHA-1 taken over the whole file as the
/// ranges are joined. `Ok(false)`: the server doesn't serve ranges (the caller fetches it as one stream).
async fn fetch_ranges(state: &AppState, item: &Download, part: &Path, size: u64, done: &AtomicU64, counted: &AtomicU64, cancel: &AtomicBool) -> Result<bool, crate::resume::Failure> {
    let progress = |n: u64| {
        done.fetch_add(n, Ordering::Relaxed);
        counted.fetch_add(n, Ordering::Relaxed);
    };
    let stop = || cancelled(cancel).err();
    let mut hasher = Sha1::new();
    if !crate::resume::fetch_ranges(&state.stream_http, &item.url, part, size, &progress, &stop, &mut |b| hasher.update(b)).await? {
        return Ok(false);
    }
    if item.sha1.as_ref().is_some_and(|expected| hex::encode(hasher.finalize()) != *expected) {
        return Err("integrity check failed".into());
    }
    Ok(true)
}

/// A download's whole partial file, on drop: kept when it is worth continuing (resume.rs), removed otherwise. A file
/// renamed into place is gone already. (A ranged download's range files are its own: kept until it finishes.)
struct PartialGuard<'a> {
    path: &'a Path,
}

impl Drop for PartialGuard<'_> {
    fn drop(&mut self) {
        let keep = std::fs::metadata(self.path).is_ok_and(|m| m.len() >= crate::resume::RESUME_MIN);
        if !keep {
            let _ = std::fs::remove_file(self.path);
        }
    }
}

/// Everything a profile needs, including files already on disk.
#[derive(Clone, Copy, Default)]
struct Totals {
    bytes: u64,
    files: usize,
}

/// Measurement builds only: replays the event traffic of one game download plus one content job, at
/// the real rates (profile progress every 220 ms, job progress throttled to 140 ms), for `seconds`.
/// The interface can't tell it from a real download, so its cost can be measured without the network.
#[tauri::command]
pub async fn perf_emit_load(app: AppHandle, state: State<'_, AppState>, profile_id: String, seconds: u64) -> CmdResult<()> {
    if !cfg!(feature = "perf") || !state.qa {
        return Err("Not available.".into());
    }
    let totals = Totals { bytes: 650_000_000, files: 5_000 };
    let (job, _) = state.jobs.create(&app, "install", Some(&profile_id), "Performance load", 40);
    let start = std::time::Instant::now();
    let mut last_profile = start - Duration::from_secs(1);
    while start.elapsed() < Duration::from_secs(seconds.min(120)) {
        let t = start.elapsed().as_secs_f64() / seconds.max(1) as f64;
        if last_profile.elapsed() >= Duration::from_millis(220) {
            last_profile = std::time::Instant::now();
            let bytes = (totals.bytes as f64 * t) as u64;
            emit(&app, &state, &profile_id, download_progress("Downloading game files", bytes, (totals.files as f64 * t) as usize, totals));
        }
        state.jobs.update(&app, &job, true, |j| {
            j.state = "running".into();
            j.bytes_done = (80_000_000.0 * t) as u64;
            j.bytes_total = Some(80_000_000);
            j.items_done = (40.0 * t) as usize;
        });
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    state.jobs.finish(&app, &job, &Ok(json!({})));
    emit(&app, &state, &profile_id, json!({ "state": "ready", "progress": null }));
    Ok(())
}

fn download_progress(label: &str, bytes: u64, files: usize, totals: Totals) -> Value {
    json!({
        "state": "downloading",
        "stage": "download",
        "label": label,
        "progress": if totals.bytes > 0 { (bytes as f64 / totals.bytes as f64).min(1.0) } else { 0.0 },
        "bytesDone": bytes,
        "bytesTotal": totals.bytes,
        "filesDone": files,
        "filesTotal": totals.files,
    })
}

/// Downloads `items`, showing progress against `all` (the whole profile). Files already on disk
/// count as done, so a resumed install continues from where it was paused instead of restarting
/// at 0% with a smaller total, and the bytes shown never go backwards.
async fn download_all(
    app: &AppHandle,
    state: &AppState,
    id: &str,
    items: Vec<Download>,
    all: Totals,
    label: &str,
    cancel: &Arc<AtomicBool>,
) -> CmdResult<()> {
    if items.is_empty() {
        return Ok(());
    }
    let pending_bytes: u64 = items.iter().filter_map(|d| d.size).sum();
    let totals = Totals { bytes: all.bytes.max(pending_bytes), files: all.files.max(items.len()) };
    let (base_bytes, base_files) = (totals.bytes - pending_bytes, totals.files - items.len());
    let done = Arc::new(AtomicU64::new(0));
    let files = Arc::new(AtomicUsize::new(0));
    let finished = Arc::new(AtomicBool::new(false));
    // Settings → Storage → "Files downloaded at once" (each file is still checked against its SHA-1), no more than this
    // computer's cores can feed (resume::parallel_for: a two-core PC gets 8).
    let cores = std::thread::available_parallelism().map_or(2, std::num::NonZeroUsize::get);
    let parallel = crate::resume::parallel_for(crate::storage::download_limit(&load_settings(state)), cores);
    // How many run at once, lowered once the link turns out slow (resume::parallel_for_link).
    let gate = Arc::new(tokio::sync::Semaphore::new(parallel));
    let ticker = {
        let (app, id, label) = (app.clone(), id.to_owned(), label.to_owned());
        let (done, files, finished, gate) = (done.clone(), files.clone(), finished.clone(), gate.clone());
        tauri::async_runtime::spawn(async move {
            use tauri::Manager;
            let state = app.state::<AppState>();
            let mut shown = 0;
            let started = std::time::Instant::now();
            let (mut link, mut owed, mut lowered) = (crate::resume::SlowLink::new(parallel), 0usize, 0usize);
            while !finished.load(Ordering::Relaxed) {
                // A retried file briefly lowers the count; the display holds its highest value.
                shown = (base_bytes + done.load(Ordering::Relaxed)).min(totals.bytes).max(shown);
                emit(&app, &state, &id, download_progress(&label, shown, base_files + files.load(Ordering::Relaxed), totals));
                // The link's speed decides how many files go on at once (resume::SlowLink: fewer only when that kept the
                // speed); slots in use are taken out as they free up.
                match link.tick(started.elapsed(), done.load(Ordering::Relaxed)) {
                    crate::resume::LinkStep::Keep => {}
                    crate::resume::LinkStep::Lower(n) => {
                        (owed, lowered) = (n, n);
                        eprintln!("[flint] slow link: trying {} files at once instead of {parallel}", parallel - n);
                    }
                    crate::resume::LinkStep::Restore(n) => {
                        gate.add_permits(n.min(lowered) - owed);
                        owed = 0;
                        eprintln!("[flint] fewer files at once were slower: back to {parallel}");
                    }
                }
                if owed > 0 {
                    owed -= gate.forget_permits(owed);
                }
                tokio::time::sleep(Duration::from_millis(220)).await;
            }
        })
    };
    // The largest files first (Java's 66 MB module image, the client jar), so they download beside the thousands of small
    // assets instead of after them, where one connection would be left fetching the last big file alone.
    let mut items = items;
    items.sort_by_key(|item| std::cmp::Reverse(item.size.unwrap_or(0)));
    // Large files come in ranges only when this download has connections to spare (a few files: an update, a repair). A
    // whole install already keeps every connection busy, and there ranges only added the join (first 26.3 install measured
    // 29.8 s with ranges against 25.0-25.6 s without, two cores).
    let spare = items.len() < parallel;
    let result = futures_util::stream::iter(items.into_iter().map(Ok::<Download, String>))
        .try_for_each_concurrent(parallel, |item| {
            let (done, files, cancel, gate) = (done.clone(), files.clone(), cancel.clone(), gate.clone());
            async move {
                let _slot = gate.acquire_owned().await.map_err(|e| e.to_string())?;
                fetch_one(state, &item, &done, &cancel, spare).await?;
                files.fetch_add(1, Ordering::Relaxed);
                Ok(())
            }
        })
        .await;
    finished.store(true, Ordering::Relaxed);
    let _ = ticker.await;
    match &result {
        // Shows the finished download before the next stage, instead of ending at the last tick.
        Ok(()) => emit(app, state, id, download_progress(label, totals.bytes, totals.files, totals)),
        Err(_) => cancel.store(true, Ordering::Relaxed),
    }
    result
}

/// What `extract_natives` put in a natives folder (`.flint-natives.json` there), by natives jar: the jar as it was (size,
/// modification time) and every file it gave, with theirs. While the jar and those files are unchanged, a launch doesn't
/// open the jar at all (1.8.9 unpacks about 10 MB of libraries from it).
#[derive(serde::Serialize, serde::Deserialize, Clone, PartialEq, Debug, Default)]
struct NativesRecord {
    jar: (u64, u128),
    files: Vec<(String, u64, u128)>,
}

const NATIVES_RECORD: &str = ".flint-natives.json";

fn file_stamp(path: &Path) -> Option<(u64, u128)> {
    let meta = std::fs::metadata(path).ok().filter(std::fs::Metadata::is_file)?;
    Some((meta.len(), modified_nanos(&meta)?))
}

/// Unpacks a natives jar into `dest`, skipping it when the record says it is already there (`trust_record`; a repair
/// doesn't trust it) and leaving alone each file already in place byte for byte.
fn extract_natives(jar: &Path, dest: &Path, exclude: &[String], trust_record: bool) -> CmdResult<()> {
    let record_path = dest.join(NATIVES_RECORD);
    let key = jar.to_string_lossy().into_owned();
    let jar_stamp = file_stamp(jar);
    if trust_record {
        let records: HashMap<String, NativesRecord> = read_json(&record_path);
        if let (Some(record), Some(stamp)) = (records.get(&key), jar_stamp) {
            if record.jar == stamp && record.files.iter().all(|(name, size, modified)| file_stamp(&dest.join(name)) == Some((*size, *modified))) {
                return Ok(());
            }
        }
    }
    let mut given = Vec::new();
    let file = std::fs::File::open(jar).map_err(err("Could not open natives"))?;
    let mut archive = zip::ZipArchive::new(std::io::BufReader::new(file)).map_err(err("Could not read natives"))?;
    std::fs::create_dir_all(dest).map_err(err("Could not create the natives folder"))?;
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i).map_err(|e| e.to_string())?;
        let name = entry.name().to_owned();
        if entry.is_dir() || exclude.iter().any(|x| name.starts_with(x.as_str())) {
            continue;
        }
        let Some(relative) = entry.enclosed_name() else { continue };
        let out = dest.join(&relative);
        given.push(relative.to_string_lossy().into_owned());
        // A native already in place, byte for byte, is left alone: rewriting it at every launch cost a virus scan of
        // each library, and failed while another game of this version had it loaded.
        if std::fs::metadata(&out).is_ok_and(|meta| meta.is_file() && meta.len() == entry.size()) {
            let mut bytes = Vec::with_capacity(usize::try_from(entry.size()).unwrap_or(0));
            std::io::Read::read_to_end(&mut entry, &mut bytes).map_err(|e| e.to_string())?;
            if std::fs::read(&out).is_ok_and(|current| current == bytes) {
                continue;
            }
            std::fs::write(&out, &bytes).map_err(|e| e.to_string())?;
            continue;
        }
        if let Some(parent) = out.parent() {
            std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        }
        let mut target = std::fs::File::create(&out).map_err(|e| e.to_string())?;
        std::io::copy(&mut entry, &mut target).map_err(|e| e.to_string())?;
    }
    if let Some(stamp) = jar_stamp {
        let files: Option<Vec<(String, u64, u128)>> = given.into_iter().map(|name| file_stamp(&dest.join(&name)).map(|(size, modified)| (name, size, modified))).collect();
        if let Some(files) = files {
            let mut records: HashMap<String, NativesRecord> = read_json(&record_path);
            let record = NativesRecord { jar: stamp, files };
            if records.get(&key) != Some(&record) {
                records.insert(key, record);
                let _ = write_json(&record_path, &records);
            }
        }
    }
    Ok(())
}

// ---------- install ----------

struct Plan {
    pending: Vec<Download>,
    totals: Totals,
    #[cfg_attr(not(unix), allow(dead_code))] // symlinks are only made on Unix
    links: Vec<(PathBuf, String)>,
    installed: Installed,
}

async fn install_inner(app: &AppHandle, state: &AppState, profile: &Profile, cancel: &Arc<AtomicBool>, deep: bool, steps: Option<&Steps>) -> CmdResult<Installed> {
    install_inner_as(app, state, profile, cancel, deep, steps, false).await
}

/// `quiet`: for a standby game (swap.rs), whose profile is running: no states are shown for it.
async fn install_inner_as(app: &AppHandle, state: &AppState, profile: &Profile, cancel: &Arc<AtomicBool>, deep: bool, steps: Option<&Steps>, quiet: bool) -> CmdResult<Installed> {
    install_parts(app, state, profile, cancel, deep, steps, quiet, false).await.map(|(installed, _)| installed)
}

/// Asset files a first Play downloads beside the game's start-up (assetgate.rs).
struct LateAssets {
    items: Vec<Download>,
    totals: Totals,
}

/// The install, with `late` (a Play that may start the game beside its asset download, assetgate.rs): the asset objects
/// still missing are left out and handed back, everything else is in place when this returns.
#[allow(clippy::too_many_arguments)]
async fn install_parts(
    app: &AppHandle,
    state: &AppState,
    profile: &Profile,
    cancel: &Arc<AtomicBool>,
    deep: bool,
    steps: Option<&Steps>,
    quiet: bool,
    late: bool,
) -> CmdResult<(Installed, Option<LateAssets>)> {
    let plan = until_cancelled(cancel, make_plan(app, state, profile, cancel, deep, quiet, steps)).await?;
    let id = profile.id.as_str();
    let (pending, totals, late) = if late { split_late(state, &plan.installed.version, plan.pending, plan.totals) } else { (plan.pending, plan.totals, None) };
    // Downloads are SHA-1 checked before they're moved into place, so the jars fetched now are
    // remembered as verified: the first launch after an install doesn't hash them all again.
    let fetched: Vec<(PathBuf, String)> = pending
        .iter()
        .filter(|d| d.path.extension().is_some_and(|e| e == "jar"))
        .filter_map(|d| Some((d.path.clone(), d.sha1.clone()?)))
        .collect();
    download_all(app, state, id, pending, totals, "Downloading game files", cancel).await?;
    remember_verified(&state.paths.game().join(".flint-verified.json"), &fetched);
    cancelled(cancel)?;
    step(steps, "download");

    if !quiet {
        emit_stage(app, state, id, "installing", "install", "Installing");
    }
    #[cfg(unix)]
    for (link, target) in &plan.links {
        if std::fs::symlink_metadata(link).is_err() {
            if let Some(parent) = link.parent() {
                let _ = std::fs::create_dir_all(parent);
            }
            let _ = std::os::unix::fs::symlink(target, link);
        }
    }
    let installed = plan.installed;
    std::fs::create_dir_all(&installed.natives_dir).map_err(err("Could not create the natives folder"))?;
    for lib in &installed.libraries {
        if let Some(exclude) = &lib.native_extract {
            extract_natives(&lib.path, &installed.natives_dir, exclude, !deep)?;
        }
    }
    if installed.natives_dir.file_name().is_some_and(|n| n == crate::lwjgl2_mac::NATIVES_FOLDER) {
        crate::lwjgl2_mac::install(&installed.natives_dir, &state.paths.game().join("libraries"))?;
    }
    std::fs::create_dir_all(state.paths.profile_dir(id).join("mods")).map_err(err("Could not create the profile folder"))?;
    if !installed.java.exists() {
        return Err("The Java runtime didn't install correctly.".into());
    }
    ensure_executable(&installed.java);
    step(steps, "natives");
    Ok((installed, late))
}

/// Splits a Play's downloads (assetgate.rs): the asset objects still missing go beside the game's start-up, unless the
/// version's index is one from before 1.7 (its files are copied by name after the download). Each part shows its own
/// progress, so the bar never goes back.
fn split_late(state: &AppState, version: &Value, pending: Vec<Download>, totals: Totals) -> (Vec<Download>, Totals, Option<LateAssets>) {
    let game = state.paths.game();
    let index_id = version["assetIndex"]["id"].as_str().unwrap_or_default();
    let index: Value = read_json_opt(&game.join("assets/indexes").join(format!("{index_id}.json"))).unwrap_or_default();
    if index_id.is_empty() || crate::assetgate::legacy_index(&index) {
        return (pending, totals, None);
    }
    let objects = game.join("assets/objects");
    let (late, now): (Vec<Download>, Vec<Download>) = pending.into_iter().partition(|d| d.path.starts_with(&objects));
    if late.is_empty() {
        return (now, totals, None);
    }
    let late_totals = Totals { bytes: late.iter().filter_map(|d| d.size).sum(), files: late.len() };
    let now_totals = Totals { bytes: totals.bytes.saturating_sub(late_totals.bytes), files: totals.files.saturating_sub(late_totals.files) };
    (now, now_totals, Some(LateAssets { items: late, totals: late_totals }))
}

/// Downloads the assets a Play left for later (assetgate.rs), its progress shown as the game starts; the gate file is
/// rewritten while it runs, so the waiting game knows Flint is still at it. Measurement builds can delay it or make it fail.
async fn download_late(app: &AppHandle, state: &AppState, id: &str, late: LateAssets, gate: &crate::assetgate::Gate, cancel: &Arc<AtomicBool>) -> CmdResult<()> {
    let beat = Arc::new(AtomicBool::new(false));
    let ticker = {
        let (beat, gate) = (beat.clone(), gate.clone());
        tauri::async_runtime::spawn(async move {
            while !beat.load(Ordering::Relaxed) {
                gate.heartbeat();
                tokio::time::sleep(crate::assetgate::HEARTBEAT).await;
            }
        })
    };
    let result = async {
        if let Some(delay) = crate::assetgate::bench_delay() {
            tokio::time::sleep(delay).await;
        }
        let LateAssets { mut items, totals } = late;
        if crate::assetgate::bench_fail() {
            let rest = items.split_off(items.len() / 2);
            download_all(app, state, id, items, totals, "Downloading sounds and textures", cancel).await?;
            drop(rest);
            return Err("Could not download Minecraft's sounds and textures (measurement build: the network was cut on purpose).".to_owned());
        }
        download_all(app, state, id, items, totals, "Downloading sounds and textures", cancel).await
    }
    .await;
    // Stopped, and waited for, before the caller writes the final answer: a last "wait" can't land after it.
    beat.store(true, Ordering::Relaxed);
    ticker.abort();
    let _ = ticker.await;
    result
}

/// On macOS and Linux, where Flint doesn't watch for the game's window, how long after the gate opens Flint steps aside:
/// the window opens right after the gate on every line (its first step once the assets are in place).
#[cfg(not(windows))]
const WINDOW_AFTER_GATE: Duration = Duration::from_secs(3);

/// A first Play whose game started beside its asset download (assetgate.rs): the download's progress stays up (Pause works
/// as during the install) until every asset is in place; then the gate opens, the profile shows as running, and Flint steps
/// aside once the game's window is up (it never minimizes while the player would see no window at all). A failed download
/// closes the game at its gate, and the launch's end (which waits for this) shows the download's error.
#[allow(clippy::too_many_arguments)]
fn after_late_assets(
    app: &AppHandle,
    id: &str,
    gate: crate::assetgate::Gate,
    late: LateAssets,
    cancel: Arc<AtomicBool>,
    demo: bool,
    pid: Option<u32>,
    window_choices: (crate::gamewindow::OnStart, crate::gamewindow::Place),
    game_dir: &Path,
    aside: Arc<std::sync::Mutex<crate::gamewindow::SteppedAside>>,
    ended: Arc<AtomicBool>,
    failure: Arc<std::sync::Mutex<Option<String>>>,
) -> tauri::async_runtime::JoinHandle<()> {
    let (app, id, game_dir) = (app.clone(), id.to_owned(), game_dir.to_path_buf());
    tauri::async_runtime::spawn(async move {
        use tauri::Manager;
        let state = app.state::<AppState>();
        let began = std::time::Instant::now();
        state.install_cancel.lock().unwrap().insert(id.clone(), cancel.clone());
        let mut result = download_late(&app, &state, &id, late, &gate, &cancel).await;
        if result.is_ok() {
            if let Some(hold) = crate::assetgate::bench_hold() {
                tokio::time::sleep(hold).await;
            }
            // The game ended (or was stopped) while they downloaded: nothing waits for them any more.
            if !state.running.lock().unwrap().contains_key(&id) {
                result = Err("__cancelled__".to_owned());
            }
        }
        {
            let mut jobs = state.install_cancel.lock().unwrap();
            if jobs.get(&id).is_some_and(|flag| Arc::ptr_eq(flag, &cancel)) {
                jobs.remove(&id);
            }
        }
        match result {
            Ok(()) => {
                gate.done();
                eprintln!("[flint] assets in place {} ms after Java started; the game goes on", began.elapsed().as_millis());
                emit(&app, &state, &id, json!({ "state": "running", "demo": demo, "windowOpen": false }));
                #[cfg(not(windows))]
                tokio::time::sleep(WINDOW_AFTER_GATE).await;
                if state.running.lock().unwrap().contains_key(&id) {
                    let (on_start, place) = window_choices;
                    let (shown_app, shown_id) = (app.clone(), id.clone());
                    crate::gamewindow::on_game_started(&app, pid, on_start, place, &game_dir, ended, move |done| {
                        *aside.lock().unwrap() = done;
                        game_window_shown(&shown_app, &shown_id);
                    });
                }
            }
            Err(error) => {
                eprintln!("[flint] the assets didn't arrive ({error}); the game closes at its gate");
                // Recorded before the game can read it, so the launch's end shows this rather than a crash.
                *failure.lock().unwrap() = Some(error.clone());
                gate.fail(if error == "__cancelled__" { "the download was paused" } else { &error });
            }
        }
        // The gate file stays until the game ends (the game may reach its gate after the answer): see `launch`.
    })
}

/// Gives the Java binary its executable bits on macOS and Linux when they are missing: a runtime already on disk is only
/// hash-checked, never chmodded again, so one copied or unpacked without its modes failed with "Permission denied".
fn ensure_executable(path: &Path) {
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        if let Ok(meta) = std::fs::metadata(path) {
            let mode = meta.permissions().mode();
            if mode & 0o111 != 0o111 {
                let _ = std::fs::set_permissions(path, std::fs::Permissions::from_mode(mode | 0o755));
            }
        }
    }
    #[cfg(not(unix))]
    let _ = path;
}

fn step(steps: Option<&Steps>, name: &'static str) {
    if let Some(steps) = steps {
        steps.step(name);
    }
}

/// `quiet`: a background size probe that shows no "Checking" state (see `profile_check`).
async fn make_plan(app: &AppHandle, state: &AppState, profile: &Profile, cancel: &Arc<AtomicBool>, deep: bool, quiet: bool, steps: Option<&Steps>) -> CmdResult<Plan> {
    let id = profile.id.as_str();
    let game = state.paths.game();
    if !quiet {
        emit_stage(app, state, id, "checking", "validate", "Validating version");
    }
    // The version file (Mojang) and the Fabric profile (Fabric's meta) don't depend on each other: both are asked for at
    // once (a new profile spent a round trip or three on each, one after the other). Errors are reported in the same order.
    let loader_fetch = async {
        if profile.loader == "fabric" {
            Some(fabric_profile(state, &profile.game_version, profile.loader_version.as_deref()).await)
        } else {
            None
        }
    };
    let (version, loader_fetched) = futures_util::future::join(vanilla_version(state, &profile.game_version), loader_fetch).await;
    let version = version?;
    step(steps, "version file");
    let fabric = if let Some(fetched) = loader_fetched {
        let (value, loader) = fetched?;
        if profile.loader_version.as_deref() != Some(loader.as_str()) {
            update_profile(state, id, |p| p.loader_version = Some(loader.clone())).await?;
        }
        Some(value)
    } else {
        None
    };
    cancelled(cancel)?;
    step(steps, "loader profile");

    if !quiet {
        emit_stage(app, state, id, "checking", "check", "Checking files");
    }
    let mut downloads: Vec<Download> = Vec::new();
    let mut libraries: Vec<Library> = Vec::new();
    let lib_root = game.join("libraries");
    let version_id = profile.game_version.as_str();

    let client = &version["downloads"]["client"];
    let client_jar = game.join("versions").join(version_id).join(format!("{version_id}.jar"));
    downloads.push(Download {
        url: client["url"].as_str().ok_or("Version has no client download")?.to_owned(),
        path: client_jar.clone(),
        sha1: client["sha1"].as_str().map(str::to_owned),
        size: client["size"].as_u64(),
        executable: false,
        packed: None,
    });

    if let Some(fabric) = &fabric {
        for lib in fabric["libraries"].as_array().into_iter().flatten() {
            let name = lib["name"].as_str().ok_or("Bad Fabric library")?;
            let rel = maven_path(name).ok_or("Bad Fabric library name")?;
            let base = lib["url"].as_str().unwrap_or("https://maven.fabricmc.net/");
            let path = safe_join(&lib_root, &rel)?;
            downloads.push(Download {
                url: format!("{}/{rel}", base.trim_end_matches('/')),
                path: path.clone(),
                sha1: lib["sha1"].as_str().map(str::to_owned),
                size: lib["size"].as_u64(),
                executable: false,
                packed: None,
            });
            libraries.push(Library { key: library_key(name), path, native_extract: None });
        }
    }
    // On Apple silicon, a version without arm64 macOS natives (1.8.9's LWJGL 2) runs as x86_64 under Rosetta 2: Mojang's
    // Intel Java, and its libraries chosen as on an Intel Mac.
    // 1.8.9 instead runs natively there on Flint's arm64 LWJGL 2 (lwjgl2_mac.rs) when its Java has an arm64 build.
    let lwjgl2_arm64 = crate::lwjgl2_mac::applies(&version, fabric.as_ref(), java_for(&version, launch_java(state, profile, &version)).0);
    // On Linux, Flint's 1.8.9 (Java 21) can't load Mojang's LWJGL 2 native: Legacy Fabric's LWJGL 2 takes its place
    // (lwjgl2_linux.rs). Never on Windows or macOS.
    let lwjgl2_linux = crate::lwjgl2_linux::applies(&version, fabric.as_ref(), java_for(&version, launch_java(state, profile, &version)).0);
    let rosetta = cfg!(all(target_os = "macos", target_arch = "aarch64")) && needs_rosetta(&version, fabric.as_ref()) && !lwjgl2_arm64;
    let arch = game_arch(rosetta);
    let fabric_keys: HashSet<String> = libraries.iter().map(|l| l.key.clone()).collect();
    for lib in version["libraries"].as_array().into_iter().flatten() {
        if !rules_allow(lib.get("rules"), arch) {
            continue;
        }
        let name = lib["name"].as_str().unwrap_or_default();
        if lwjgl2_linux && crate::lwjgl2_linux::replaced(name) {
            continue;
        }
        let artifact = &lib["downloads"]["artifact"];
        if let (Some(path), Some(url)) = (artifact["path"].as_str(), artifact["url"].as_str()) {
            let key = library_key(name);
            if !fabric_keys.contains(&key) && !url.is_empty() {
                let path = safe_join(&lib_root, path)?;
                downloads.push(Download {
                    url: url.to_owned(),
                    path: path.clone(),
                    sha1: artifact["sha1"].as_str().map(str::to_owned),
                    size: artifact["size"].as_u64(),
                    executable: false,
                    packed: None,
                });
                libraries.push(Library { key, path, native_extract: None });
            }
        }
        if let Some(classifier) = lib["natives"][mojang_os()].as_str() {
            let classifier = classifier.replace("${arch}", if cfg!(target_pointer_width = "64") { "64" } else { "32" });
            let native = &lib["downloads"]["classifiers"][classifier.as_str()];
            if let (Some(path), Some(url)) = (native["path"].as_str(), native["url"].as_str()) {
                let path = safe_join(&lib_root, path)?;
                downloads.push(Download {
                    url: url.to_owned(),
                    path: path.clone(),
                    sha1: native["sha1"].as_str().map(str::to_owned),
                    size: native["size"].as_u64(),
                    executable: false,
                    packed: None,
                });
                let mut exclude = lib["extract"]["exclude"]
                    .as_array()
                    .map(|x| x.iter().filter_map(|v| v.as_str().map(str::to_owned)).collect())
                    .unwrap_or_default();
                if lwjgl2_arm64 {
                    crate::lwjgl2_mac::skip_replaced(name, &mut exclude);
                }
                libraries.push(Library { key: format!("{name}:natives"), path, native_extract: Some(exclude) });
            }
        }
    }
    if lwjgl2_arm64 {
        downloads.push(Download {
            url: crate::lwjgl2_mac::OPENAL_URL.to_owned(),
            path: lib_root.join(crate::lwjgl2_mac::OPENAL_JAR),
            sha1: Some(crate::lwjgl2_mac::OPENAL_SHA1.to_owned()),
            size: Some(crate::lwjgl2_mac::OPENAL_SIZE),
            executable: false,
            packed: None,
        });
    }
    if lwjgl2_linux {
        for file in &crate::lwjgl2_linux::FILES {
            let path = lib_root.join(file.path);
            downloads.push(Download {
                url: file.url.to_owned(),
                path: path.clone(),
                sha1: Some(file.sha1.to_owned()),
                size: Some(file.size),
                executable: false,
                packed: None,
            });
            libraries.push(Library { key: file.key.to_owned(), path, native_extract: file.natives.then(|| vec!["META-INF/".to_owned()]) });
        }
    }

    step(steps, "libraries");
    let asset_index = &version["assetIndex"];
    let index_id = asset_index["id"].as_str().ok_or("Version has no asset index")?;
    let index_path = game.join("assets/indexes").join(format!("{index_id}.json"));
    let index_fetch = async {
        match read_json_opt::<Value>(&index_path).filter(|_| sha1_file(&index_path).as_deref() == asset_index["sha1"].as_str()) {
            Some(value) => Ok::<Value, String>(value),
            None => {
                let text = fetch_verified_text(state, asset_index["url"].as_str().ok_or("Bad asset index")?, asset_index["sha1"].as_str(), "Asset index").await?;
                std::fs::create_dir_all(index_path.parent().unwrap()).map_err(|e| e.to_string())?;
                std::fs::write(&index_path, &text).map_err(|e| e.to_string())?;
                serde_json::from_str(&text).map_err(|e| e.to_string())
            }
        }
    };
    // Rosetta is about the natives, not the Java: 1.8.9's LWJGL 2 natives are x86_64 whichever Java runs them.
    let platform = check_platform(&profile.game_version, rosetta);
    let (component, required_major, fallback) = java_for(&version, launch_java(state, profile, &version));
    let (mut links, mut java_downloads) = (Vec::new(), Vec::new());
    // The asset index and Java's file list (two of Mojang's files, a round trip or two each) are fetched at once; their
    // errors are reported in the order they were before (asset index, platform, Java).
    let java_fetch = async {
        if platform.is_err() {
            return None;
        }
        Some(java_runtime(state, &profile.game_version, component, fallback, required_major, rosetta, &mut java_downloads, &mut links).await)
    };
    let (index, java) = futures_util::future::join(index_fetch, java_fetch).await;
    let index = index?;
    let mut seen = HashSet::new();
    for object in index["objects"].as_object().into_iter().flat_map(|o| o.values()) {
        let Some(hash) = object["hash"].as_str() else { continue };
        if hash.len() != 40 || !seen.insert(hash.to_owned()) {
            continue;
        }
        downloads.push(Download {
            url: format!("https://resources.download.minecraft.net/{}/{hash}", &hash[..2]),
            path: game.join("assets/objects").join(&hash[..2]).join(hash),
            sha1: Some(hash.to_owned()),
            size: object["size"].as_u64(),
            executable: false,
            packed: None,
        });
    }

    step(steps, "asset index");
    let mut logging_arg = None;
    let logging = &version["logging"]["client"];
    if let (Some(file_id), Some(url), Some(argument)) = (logging["file"]["id"].as_str(), logging["file"]["url"].as_str(), logging["argument"].as_str()) {
        let path = safe_join(&game.join("assets/log_configs"), file_id)?;
        downloads.push(Download {
            url: url.to_owned(),
            path: path.clone(),
            sha1: logging["file"]["sha1"].as_str().map(str::to_owned),
            size: logging["file"]["size"].as_u64(),
            executable: false,
            packed: None,
        });
        logging_arg = Some(argument.replace("${path}", &path.display().to_string()));
    }

    platform?;
    let java = java.ok_or("Java runtime wasn't checked")??;
    downloads.append(&mut java_downloads);
    cancelled(cancel)?;
    step(steps, "java runtime list");

    let totals = Totals { bytes: downloads.iter().filter_map(|d| d.size).sum(), files: downloads.len() };
    let report = (!quiet).then(|| {
        let (app, id, cancel) = (app.clone(), id.to_owned(), cancel.clone());
        move |done: usize, total: usize| {
            use tauri::Manager;
            // Never shows "Checking" again once the check was paused and its final state shown.
            if !cancel.load(Ordering::Relaxed) {
                let progress = json!({ "state": "checking", "stage": "check", "label": "Checking files", "progress": null, "filesDone": done, "filesTotal": total });
                emit(&app, &app.state::<AppState>(), &id, progress);
            }
        }
    });
    let (cache, check_cancel) = (game.join(".flint-verified.json"), cancel.clone());
    // Hashing can take a while (a repair re-hashes every file), so it runs off the async runtime,
    // where it can't hold up other commands and stops as soon as the check is paused.
    let pending = tauri::async_runtime::spawn_blocking(move || pending_downloads(downloads, &cache, deep, &check_cancel, report))
        .await
        .map_err(|e| e.to_string())??;
    step(steps, "check files");
    let natives_dir = game.join("versions").join(version_id).join(if lwjgl2_arm64 {
        crate::lwjgl2_mac::NATIVES_FOLDER
    } else if lwjgl2_linux {
        crate::lwjgl2_linux::NATIVES_FOLDER
    } else {
        "natives"
    });
    Ok(Plan {
        pending,
        totals,
        links,
        installed: Installed { version, fabric, libraries, client_jar, natives_dir, java, logging_arg, arch },
    })
}

/// Records freshly downloaded (already hash-checked) files in the verified cache.
fn remember_verified(cache: &Path, files: &[(PathBuf, String)]) {
    if files.is_empty() {
        return;
    }
    let mut learned = VerifiedFiles::new();
    for (path, sha1) in files {
        if let Some(stamp) = std::fs::metadata(path).ok().and_then(|meta| Some(VerifiedFile { size: meta.len(), modified: modified_nanos(&meta)?, sha1: sha1.clone() })) {
            learned.insert(path.to_string_lossy().into_owned(), stamp);
        }
    }
    update_verified(cache, &learned, &[]);
}

/// Every change to the verified cache goes through here: the file is shared by every profile on the version (two installs
/// or checks at once each read it, changed their part and wrote it back, so one's results replaced the other's). Under one
/// lock, the file as it is now gets `learned` added and `forgotten` removed, and is written whole (temporary file, renamed).
fn update_verified(cache: &Path, learned: &VerifiedFiles, forgotten: &[String]) {
    static LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());
    if learned.is_empty() && forgotten.is_empty() {
        return;
    }
    let _held = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let mut verified: VerifiedFiles = read_json(cache);
    for key in forgotten {
        verified.remove(key);
    }
    verified.extend(learned.iter().map(|(k, v)| (k.clone(), v.clone())));
    let _ = write_json(cache, &verified);
}

/// The downloads whose file is missing or wrong. Jars (and, for a repair, every file) are hashed;
/// other files are compared by size. `report` gets (files checked, total) every 250 ms once the
/// check has taken longer than half a second.
fn pending_downloads(
    downloads: Vec<Download>,
    cache: &Path,
    deep: bool,
    cancel: &AtomicBool,
    report: Option<impl Fn(usize, usize)>,
) -> CmdResult<Vec<Download>> {
    let mut verified: VerifiedFiles = read_json(cache);
    let unchanged = verified.clone();
    let total = downloads.len();
    let started = std::time::Instant::now();
    let mut last_report = started;
    let mut pending = Vec::new();
    let mut stopped = false;
    let is_jar = |item: &Download| item.path.extension().is_some_and(|e| e == "jar");
    // Files only compared by size (the thousands of assets) are looked up in their folder's listing.
    let listed = if deep { Listed::default() } else { Listed::read(downloads.iter().filter(|d| !is_jar(d)).map(|d| d.path.as_path())) };
    for (index, item) in downloads.into_iter().enumerate() {
        if cancel.load(Ordering::Relaxed) {
            stopped = true;
            break;
        }
        if let Some(report) = &report {
            if started.elapsed() > Duration::from_millis(500) && last_report.elapsed() > Duration::from_millis(250) {
                last_report = std::time::Instant::now();
                report(index, total);
            }
        }
        let deep_check = deep || is_jar(&item);
        if !deep_check {
            if let Some(found) = listed.size(&item.path) {
                // Missing, or not the size the version lists.
                if found.is_none() || item.size.is_some_and(|s| Some(s) != found) {
                    pending.push(item);
                }
                continue;
            }
        }
        // Repair (`deep`) re-hashes everything instead of trusting earlier results.
        if needs_download(&item, deep_check, &mut verified, !deep) {
            pending.push(item);
        }
    }
    // Results so far are kept even when paused, so the next check doesn't hash those files again. A check that
    // learned nothing new leaves the file alone.
    if verified != unchanged {
        let learned: VerifiedFiles = verified.iter().filter(|(k, v)| unchanged.get(*k) != Some(*v)).map(|(k, v)| (k.clone(), v.clone())).collect();
        let forgotten: Vec<String> = unchanged.keys().filter(|k| !verified.contains_key(*k)).cloned().collect();
        update_verified(cache, &learned, &forgotten);
    }
    if stopped {
        return Err("__cancelled__".into());
    }
    Ok(pending)
}

/// Checks what a profile still needs. `quiet` is Home's background size probe: it shows no
/// "Checking" state, never holds the profile (Install and Play stay available), leaves the shown
/// state alone if it fails, and doesn't report if an install or launch started meanwhile.
#[tauri::command]
pub async fn profile_check(app: AppHandle, state: State<'_, AppState>, id: String, quiet: Option<bool>) -> CmdResult<Value> {
    let quiet = quiet.unwrap_or(false);
    let profile = find_profile(&state, &id)?;
    let busy = || state.install_cancel.lock().unwrap().contains_key(&id) || state.running.lock().unwrap().contains_key(&id);
    if quiet && busy() {
        return Err("This profile is being prepared.".into());
    }
    let (cancel, reservation) = if quiet {
        (Arc::new(AtomicBool::new(false)), None)
    } else {
        let cancel = begin_job(&state, &id)?;
        (cancel, Some(JobReservation { app: &app, state: &state, id: id.clone() }))
    };
    let result = async {
        let plan = until_cancelled(&cancel, make_plan(&app, &state, &profile, &cancel, false, quiet, None)).await?;
        let bytes: u64 = plan.pending.iter().filter_map(|d| d.size).sum();
        let ready = plan.pending.is_empty() && plan.installed.java.exists();
        if ready && !profile.installed {
            update_profile(&state, &id, |p| p.installed = true).await?;
        }
        Ok::<_, String>((ready, bytes, plan.pending.len()))
    }
    .await;
    drop(reservation);
    let (ready, bytes, files) = match result {
        Ok(found) => found,
        Err(error) if quiet => return Err(error),
        Err(error) => return Err(fail(&app, &state, &id, &error)),
    };
    if !quiet {
        emit(&app, &state, &id, json!({ "state": if ready { "ready" } else { "uninstalled" }, "missingBytes": bytes, "missingFiles": files }));
    } else if ready && !busy() {
        // A quiet probe only changes what is shown when it finds the profile complete; otherwise
        // it would replace a "paused" or error message with a plain "Not installed".
        emit(&app, &state, &id, json!({ "state": "ready" }));
    }
    Ok(json!({ "ready": ready, "missingBytes": bytes, "missingFiles": files }))
}

fn begin_job(state: &AppState, id: &str) -> CmdResult<Arc<AtomicBool>> {
    if state.running.lock().unwrap().contains_key(id) {
        return Err("This profile is running.".into());
    }
    let mut jobs = state.install_cancel.lock().unwrap();
    if jobs.contains_key(id) {
        return Err("This profile is already being prepared.".into());
    }
    // Checked under the lock a cleanup reads after it starts (storage.rs `busy_reason`), so one of the two always waits.
    if crate::storage::cleaning() {
        return Err("Flint is cleaning up its files (Settings → Storage). Try again in a moment.".into());
    }
    let flag = Arc::new(AtomicBool::new(false));
    jobs.insert(id.to_owned(), flag.clone());
    Ok(flag)
}

fn fail(app: &AppHandle, state: &AppState, id: &str, error: &str) -> String {
    if error == "__cancelled__" {
        // Stopping a check or a launch of an installed profile leaves it ready to play (Play
        // downloads anything missing); only an unfinished install shows as paused.
        if find_profile(state, id).is_ok_and(|p| p.installed) {
            emit(app, state, id, json!({ "state": "ready" }));
        } else {
            emit(app, state, id, json!({ "state": "uninstalled", "message": "Installation paused. Resume any time." }));
        }
        "Installation paused.".into()
    } else {
        // `fix`: the one-press fix Home offers instead of Fix-it's usual reading of the logs (Install Rosetta).
        let mut shown = json!({ "state": "error", "message": error });
        if crate::rosetta::is_missing_error(error) {
            shown["fix"] = json!("rosetta");
        }
        emit(app, state, id, shown);
        crate::troubleshoot::record_profile(state, id, "profile", error);
        error.to_owned()
    }
}

#[tauri::command]
pub async fn profile_install(app: AppHandle, state: State<'_, AppState>, id: String, repair: Option<bool>) -> CmdResult<()> {
    let profile = find_profile(&state, &id)?;
    let cancel = begin_job(&state, &id)?;
    // Held through "Finalizing" too: releasing the profile earlier let a background check report
    // "Not installed" or "Ready" in the middle of it.
    let reservation = JobReservation { app: &app, state: &state, id: id.clone() };
    let steps = Steps::new();
    // A new profile's performance set installs while the game's files download.
    let performance = crate::content::start_performance_set(&app, &id);
    let result = async {
        install_inner(&app, &state, &profile, &cancel, repair.unwrap_or(false), Some(&steps)).await?;
        emit_stage(&app, &state, &id, "installing", "finalize", "Finalizing");
        update_profile(&state, &id, |p| p.installed = true).await?;
        let _ = performance.await;
        steps.step("performance set");
        Ok::<_, String>(())
    }
    .await;
    // Released before the final state is shown, so a click on Play the moment it appears works.
    drop(reservation);
    match result {
        Ok(()) => {
            // Where an install's time went, for the debug log (as Play's "Play to Java" line).
            eprintln!("[flint] Install of Minecraft {}: {}", profile.game_version, steps.summary());
            emit(&app, &state, &id, json!({ "state": "ready" }));
            Ok(())
        }
        Err(error) => Err(fail(&app, &state, &id, &error)),
    }
}

#[tauri::command]
pub fn profile_cancel(state: State<'_, AppState>, id: String) {
    if let Some(flag) = state.install_cancel.lock().unwrap().get(&id) {
        flag.store(true, Ordering::Relaxed);
    }
}

#[tauri::command]
pub fn profile_states(state: State<'_, AppState>) -> Value {
    let profiles = crate::data::load_profiles(&state);
    let live = state.profile_states.lock().unwrap().clone();
    let custom_java = load_settings(&state)["javaPath"].as_str().is_some_and(|p| !p.trim().is_empty());
    let runtime_on = crate::runtime::enabled(&state);
    let mut out = serde_json::Map::new();
    for profile in profiles.profiles {
        let value = live.get(&profile.id).cloned().unwrap_or_else(|| {
            let dir = state.paths.game().join("versions").join(&profile.game_version);
            let jar = dir.join(format!("{}.jar", profile.game_version));
            let version = read_json_opt::<Value>(&dir.join(format!("{}.json", profile.game_version))).unwrap_or_default();
            let (component, _, fallback) = java_for(&version, crate::runtime::java_override(runtime_on, &profile));
            let java_ready = custom_java || state.paths.runtimes().join(component).is_dir() || fallback.is_some_and(|f| state.paths.runtimes().join(f).is_dir());
            let ready = profile.installed && jar.exists() && java_ready;
            json!({ "profileId": profile.id, "state": if ready { "ready" } else { "uninstalled" } })
        });
        out.insert(profile.id.clone(), value);
    }
    Value::Object(out)
}

// ---------- launch ----------

fn substitute(arg: &str, vars: &HashMap<&str, String>) -> String {
    let mut out = arg.to_owned();
    for (key, value) in vars {
        out = out.replace(&format!("${{{key}}}"), value);
    }
    out
}

fn collect_args(list: Option<&Value>, vars: &HashMap<&str, String>, arch: &str, out: &mut Vec<String>) {
    for item in list.and_then(Value::as_array).into_iter().flatten() {
        match item {
            Value::String(s) => out.push(substitute(s, vars)),
            Value::Object(_) if rules_allow(item.get("rules"), arch) => match &item["value"] {
                Value::String(s) => out.push(substitute(s, vars)),
                Value::Array(values) => out.extend(values.iter().filter_map(Value::as_str).map(|s| substitute(s, vars))),
                _ => {}
            },
            _ => {}
        }
    }
}

/// Most extra Java arguments Settings → Java and memory takes, and the longest text.
const EXTRA_JVM_ARGS_MAX: usize = 64;
const EXTRA_JVM_TEXT_MAX: usize = 4096;

/// Settings → Java and memory → "Extra Java arguments", split like a command line (double quotes keep spaces
/// together). Only JVM options are taken, and none that would replace what Flint itself sets for every
/// launch (the heap is the Memory setting; the classpath and native libraries belong to the version) or
/// that make Java print something and exit instead of starting Minecraft.
pub fn parse_extra_jvm_args(text: &str) -> Result<Vec<String>, String> {
    if text.len() > EXTRA_JVM_TEXT_MAX {
        return Err("That's too long for Java arguments.".into());
    }
    let mut args = Vec::new();
    let mut current = String::new();
    let (mut quoted, mut started) = (false, false);
    for c in text.chars() {
        match c {
            '"' => {
                quoted = !quoted;
                started = true;
            }
            c if c.is_whitespace() && !quoted => {
                if started {
                    args.push(std::mem::take(&mut current));
                    started = false;
                }
            }
            c if c.is_control() => return Err("Java arguments can't contain control characters.".into()),
            c => {
                current.push(c);
                started = true;
            }
        }
    }
    if quoted {
        return Err("A quote isn't closed.".into());
    }
    if started {
        args.push(current);
    }
    if args.len() > EXTRA_JVM_ARGS_MAX {
        return Err(format!("Use at most {EXTRA_JVM_ARGS_MAX} Java arguments."));
    }
    for arg in &args {
        let lower = arg.to_ascii_lowercase();
        if !arg.starts_with('-') || arg.len() < 2 {
            return Err(format!("“{arg}” isn't a Java option. Each one starts with a dash, like -XX:+UseG1GC."));
        }
        if lower.starts_with("-xmx") || lower.starts_with("-xms") || lower.starts_with("-xx:maxheapsize") || lower.starts_with("-xx:initialheapsize") || lower.starts_with("-xx:maxrampercentage") {
            return Err(format!("{arg} sets Java's memory, which Flint takes from Memory in Settings → Java and memory. Change it there."));
        }
        if matches!(lower.as_str(), "-cp" | "-classpath" | "--class-path" | "-jar") || lower.starts_with("-djava.library.path") || lower.starts_with("--class-path=") {
            return Err(format!("{arg} would replace the files Minecraft runs from, so Flint doesn't take it."));
        }
        if matches!(lower.as_str(), "-version" | "--version" | "-help" | "--help" | "-h" | "-?" | "--dry-run" | "-x" | "--list-modules") {
            return Err(format!("{arg} makes Java exit instead of starting Minecraft."));
        }
    }
    Ok(args)
}

/// Checks extra Java arguments the way a launch does; the arguments as they will be used (Settings uses
/// `javaplan::java_args_review`, which also says what they change).
#[tauri::command]
pub fn java_args_check(text: String) -> CmdResult<Vec<String>> {
    parse_extra_jvm_args(&text)
}

/// Java's arguments up to the main class: the heap and tuning flags (Flint Performance Core),
/// Flint's brand, the player's extra arguments (after Flint's, so a flag set twice takes theirs), the
/// version's and the loader's own arguments (classpath included) and the logging config.
#[cfg(test)]
fn jvm_args(installed: &Installed, policy: JvmPolicy, memory_mb: u64, extra: &[String], vars: &HashMap<&str, String>) -> Vec<String> {
    jvm_args_with(installed, policy, memory_mb, extra, vars, crate::perfcore::MemoryCleaner::Official, None)
}

/// macOS only: the game's name in the Dock and the menu bar ("Minecraft* 26.2", as the official launcher names it)
/// instead of "java". A name the player set in the extra Java arguments is kept.
fn dock_name_arg(game_version: &str, extra: &[String], mac: bool) -> Option<String> {
    (mac && !extra.iter().any(|a| a.starts_with("-Xdock:name="))).then(|| format!("-Xdock:name=Minecraft* {game_version}"))
}

/// Fabric's launch profile adds `-DFabricMcEmu= net.minecraft.client.main.Main `, a property nothing reads: it puts the
/// vanilla main class on the command line so Discord's game detection (which matches `javaw.exe` with
/// `net.minecraft.client.main.Main` in its arguments) lists the game as "Minecraft". With Flint's Rich Presence on,
/// that detected "Minecraft" took the game's process from Flint's own activity, so the profile read "Playing Minecraft"
/// instead of Flint. While the presence is on, the property is left out and Discord shows Flint's activity alone; with
/// it off, the game is detected as Minecraft as in any other launcher. One the player set in the extra arguments stays.
const DISCORD_DETECTION_PROPERTY: &str = "-DFabricMcEmu=";

fn drop_discord_detection(args: &mut Vec<String>, extra: &[String], presence_on: bool) {
    if presence_on && !extra.iter().any(|a| a.starts_with(DISCORD_DETECTION_PROPERTY)) {
        args.retain(|a| !a.starts_with(DISCORD_DETECTION_PROPERTY));
    }
}

/// [jvm_args] with the memory cleaner the launch uses (`MemoryCleaner::for_launch`) and the major version of the Java it starts.
fn jvm_args_with(
    installed: &Installed,
    policy: JvmPolicy,
    memory_mb: u64,
    extra: &[String],
    vars: &HashMap<&str, String>,
    cleaner: crate::perfcore::MemoryCleaner,
    java: Option<u64>,
) -> Vec<String> {
    let version = &installed.version;
    let mut args = crate::perfcore::heap_args(memory_mb);
    args.push("-Dminecraft.launcher.brand=flint".to_owned());
    match recommended_jvm(version, vars, installed.arch, memory_mb, extra) {
        Some(own) => args.extend(own),
        None => args.extend(crate::perfcore::tuning_args_for(policy, extra, cleaner, java)),
    }
    args.extend(extra.iter().cloned());
    if version.get("arguments").is_some() {
        collect_args(version["arguments"].get("jvm"), vars, installed.arch, &mut args);
    } else {
        // Legacy versions use LWJGL 2, which deadlocks on macOS when started with -XstartOnFirstThread.
        args.push(format!("-Djava.library.path={}", installed.natives_dir.display()));
        args.push("-cp".into());
        args.push(vars["classpath"].clone());
    }
    if let Some(fabric) = &installed.fabric {
        collect_args(fabric["arguments"].get("jvm"), vars, installed.arch, &mut args);
    }
    if let Some(logging) = &installed.logging_arg {
        args.push(logging.clone());
    }
    args
}

/// The Java settings the official Minecraft Launcher gives a version that recommends its own (`arguments.default-user-jvm`):
/// on 26.x, ZGC with compact object headers, a pre-touched heap and string deduplication on Windows 10 1803+, macOS and
/// Linux, Mojang's G1 set on older Windows. Used since 2026-11-03 instead of Flint's G1 set with compact headers, after
/// garbage-collector crashes in G1 on Java 25 (Mojang's 25.0.1 has a G1 bug, JDK-8377811); the official launcher doesn't
/// run 26.x on G1. The heap's ceiling stays the profile's memory setting; Mojang's starting size is kept when it fits
/// under it (26.4 sets its ceiling from the computer's memory instead, `-XX:ErgoHeapSizeLimit=4G -XX:MaxRAMPercentage=25`,
/// which the profile's -Xmx replaces the same way). A collector the player chose in the extra arguments replaces Mojang's.
fn recommended_jvm(version: &Value, vars: &HashMap<&str, String>, arch: &str, memory_mb: u64, extra: &[String]) -> Option<Vec<String>> {
    let list = version["arguments"].get("default-user-jvm")?;
    let mut args = Vec::new();
    collect_args(Some(list), vars, arch, &mut args);
    let collector_flag = |a: &str| a == "-XX:+UseZGC" || a == "-XX:+UseG1GC" || a.starts_with("-XX:G1") || a.starts_with("-XX:MaxGCPauseMillis");
    let player_collector = crate::perfcore::chosen_collector(extra).is_some() || extra.iter().any(|a| a == "-XX:+UseG1GC");
    args.retain(|a| {
        let ceiling = a.starts_with("-Xmx") || a.starts_with("-XX:MaxRAMPercentage=") || a.starts_with("-XX:ErgoHeapSizeLimit=");
        if ceiling || (player_collector && collector_flag(a)) {
            return false;
        }
        match a.strip_prefix("-Xms") {
            Some(size) => heap_mb(size).is_some_and(|mb| mb <= memory_mb),
            None => true,
        }
    });
    Some(args)
}

/// A Java heap size ("2G", "512M", "1024m") in megabytes.
fn heap_mb(size: &str) -> Option<u64> {
    let (number, unit) = size.split_at(size.len().checked_sub(1)?);
    let number: u64 = number.parse().ok()?;
    match unit.to_ascii_lowercase().as_str() {
        "g" => Some(number * 1024),
        "m" => Some(number),
        "k" => Some(number / 1024),
        _ => size.parse::<u64>().ok().map(|bytes| bytes / (1024 * 1024)),
    }
}

/// The game's process creation flags on Windows: no console window, and Above Normal priority so background apps don't
/// take the CPU time a frame needs (the launcher itself is idle while the game runs; never High or Realtime).
#[cfg(windows)]
const GAME_FLAGS: u32 = 0x0800_0000 | 0x0000_8000;

/// Java options from the environment (`_JAVA_OPTIONS`, `JAVA_TOOL_OPTIONS`, `JDK_JAVA_OPTIONS`) apply to every Java on the
/// PC: a stray system-wide `-Xmx256m` there silently overrides the profile's memory and wrecks the frame rate. The game
/// gets only the options Flint and the player chose in Flint.
const JAVA_ENV_OPTIONS: [&str; 3] = ["_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS"];

fn prepare_java_env(command: &mut tokio::process::Command) {
    for name in JAVA_ENV_OPTIONS {
        command.env_remove(name);
    }
}

/// Linux: the game starts from the desktop's own environment, not the launcher's. The AppImage launcher puts its bundled
/// libraries first on `LD_LIBRARY_PATH` (built on a newer distribution than many players run); inherited by the game they
/// replace the host's libraries under Mesa's GPU drivers, which then fail to load and leave the game drawing on the CPU
/// (llvmpipe, lavapipe) at a few frames per second. [crate::browser::host_env] gives back the host's values (the same clean-up
/// the browser opener uses). Java also needs a UTF-8 locale to read file names right: `LC_ALL=C.UTF-8` only when the
/// environment names none. Call first, before the launch's own variables are set, so they all stay.
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
fn start_from_host_env(command: &mut tokio::process::Command, vars: Vec<(String, String)>) {
    let host = crate::browser::host_env(vars.clone());
    for (key, _) in &vars {
        if !host.iter().any(|(k, _)| k == key) {
            command.env_remove(key);
        }
    }
    for (key, value) in &host {
        if !vars.iter().any(|(k, v)| k == key && v == value) {
            command.env(key, value);
        }
    }
    if !has_utf8_locale(&host) {
        command.env("LC_ALL", "C.UTF-8");
    }
}

/// Whether the character set the C library takes from `vars` is UTF-8: the first set one of `LC_ALL`, `LC_CTYPE`, `LANG`.
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
fn has_utf8_locale(vars: &[(String, String)]) -> bool {
    let value = |name: &str| vars.iter().find(|(k, v)| k == name && !v.is_empty()).map(|(_, v)| v.to_ascii_lowercase());
    value("LC_ALL")
        .or_else(|| value("LC_CTYPE"))
        .or_else(|| value("LANG"))
        .is_some_and(|locale| locale.contains("utf-8") || locale.contains("utf8"))
}

/// The launcher's environment as text; a variable that isn't valid text is left to be inherited as it is.
#[cfg(target_os = "linux")]
fn launcher_env() -> Vec<(String, String)> {
    std::env::vars_os().filter_map(|(k, v)| Some((k.into_string().ok()?, v.into_string().ok()?))).collect()
}

/// Java's own crash file (`hs_err_pid….log`, a native crash in a graphics driver or Java) in the profile's crash-reports
/// folder instead of the game folder's root, unless the player's extra arguments name one. Every Java from 8 on takes it.
fn error_file_arg(game_dir: &Path, extra: &[String]) -> Option<String> {
    if extra.iter().any(|a| a.starts_with("-XX:ErrorFile=")) {
        return None;
    }
    Some(format!("-XX:ErrorFile={}", game_dir.join("crash-reports").join("hs_err_pid%p.log").display()))
}

/// A game that exits with an error within this window failed to start, rather than crashing later.
const STARTUP_WINDOW: Duration = Duration::from_secs(20);
/// A session counts as played once the game has stayed up this long, or when it exits cleanly.
const PLAYED_AFTER: Duration = Duration::from_secs(20);

fn counts_as_played(clean_exit: Option<bool>, elapsed: Duration) -> bool {
    elapsed >= PLAYED_AFTER || clean_exit == Some(true)
}

/// Keeps a profile reserved (see `begin_job`) until dropped, so a second Play click can't start
/// another install or launch while this one is still preparing.
struct JobReservation<'a> {
    app: &'a AppHandle,
    state: &'a AppState,
    id: String,
}

impl Drop for JobReservation<'_> {
    fn drop(&mut self) {
        self.state.install_cancel.lock().unwrap().remove(&self.id);
        // A panic mid-job must not leave the profile showing a busy state forever.
        if std::thread::panicking() && shows_busy(self.state, &self.id) {
            fail(self.app, self.state, &self.id, "Something went wrong while preparing this profile. Try again.");
        }
    }
}

/// Explains a game that exited with an error, from its launch log and any new crash report.
/// Whether the game's process ended as a clean exit: a success code, or (Linux) a SIGABRT / SIGSEGV that came after
/// Minecraft's own normal stop. Mesa's software and LLVM-based drivers can crash in a library destructor while Java shuts
/// down, after the world was saved and the game said "Stopping!"; that is no crash for the player. Every other non-zero exit
/// stays a failure.
fn finished_cleanly(status: &std::process::ExitStatus, game_dir: &Path, log_path: &Path, since: std::time::SystemTime) -> bool {
    if status.success() {
        return true;
    }
    let signal = exit_signal(status);
    if !cfg!(target_os = "linux") || !matches!(signal, Some(SIGABRT | SIGSEGV)) {
        return false;
    }
    let log = crate::diagnostics::read_tail(log_path, 512 * 1024).map(|t| crate::diagnostics::render_log4j(&t)).unwrap_or_default();
    let crash_report = crate::diagnostics::new_crash_report(game_dir, since).is_some();
    let clean = stopped_before_signal(&log, crash_report);
    if clean {
        eprintln!("[flint] the game stopped normally, then Java ended on signal {} during its shutdown (a graphics library's clean-up): counted as a clean exit", signal.unwrap_or_default());
    }
    clean
}

const SIGABRT: i32 = 6;
const SIGSEGV: i32 = 11;

#[cfg(unix)]
fn exit_signal(status: &std::process::ExitStatus) -> Option<i32> {
    use std::os::unix::process::ExitStatusExt;
    status.signal()
}

#[cfg(not(unix))]
fn exit_signal(_status: &std::process::ExitStatus) -> Option<i32> {
    None
}

/// From the game's output: Minecraft finished its normal stop ("Stopping!") and nothing says it crashed (no crash report
/// since the launch, no "Game crashed!" line, no crash report printed).
fn stopped_before_signal(log: &str, crash_report: bool) -> bool {
    if crash_report || log.contains("Game crashed!") || log.contains("---- Minecraft Crash Report ----") {
        return false;
    }
    log.lines().any(|line| line.trim_end().ends_with(": Stopping!"))
}

fn failure_state(game_dir: &Path, log_path: &Path, since: std::time::SystemTime, exit: Option<i32>, during_startup: bool) -> Value {
    let log = crate::diagnostics::read_tail(log_path, 512 * 1024).map(|t| crate::diagnostics::render_log4j(&t)).unwrap_or_default();
    let crash = crate::diagnostics::new_crash_report(game_dir, since);
    // The profile's mods, to name the ones the crash points at (read from memory unless a jar changed since launch).
    let mods = crate::perfcore::scan_mods(&game_dir.join("mods"));
    let message = crate::diagnostics::summarize_with_mods(&log, crash.as_ref().map(|c| c.1.as_str()), exit, during_startup, &mods);
    let detail = crate::diagnostics::details(&log, crash.as_ref().map(|(n, t)| (n.as_str(), t.as_str())));
    json!({
        "state": "error",
        "message": message,
        "detail": detail,
        "exitCode": exit,
        "logFile": crash.as_ref().map(|c| json!({ "folder": "crash-reports", "name": c.0 })).unwrap_or_else(|| json!({ "folder": "logs", "name": "flint-launch.log" })),
    })
}

/// The profile whose Play the player most likely presses first: the selected one, else the last played.
fn likely_first_play(file: &crate::data::ProfilesFile) -> Option<&Profile> {
    file.selected
        .as_deref()
        .and_then(|id| file.profiles.iter().find(|p| p.id == id))
        .or_else(|| file.profiles.iter().filter(|p| p.last_played.is_some()).max_by_key(|p| p.last_played))
}

/// Readies, in the background when Flint opens, what the session's first Play would otherwise wait for: that profile's mods
/// are read once (Play checks them before Java starts, and the first read of each jar in a session can take half a second
/// while antivirus software looks at it; later reads come from memory until a jar changes), Flint's in-game runtime for it
/// is unpacked and its copy in the profile compared once (`runtime::warm`), and the active account is signed in again
/// where that never asks the player anything (`auth::renew_ahead`).
pub fn prepare_first_play(app: &AppHandle) {
    let handle = app.clone();
    tauri::async_runtime::spawn(async move {
        let _ = crate::data::blocking(&handle, |state| {
            let file = crate::data::load_profiles(state);
            if let Some(profile) = likely_first_play(&file).filter(|p| p.loader == "fabric") {
                crate::perfcore::scan_mods(&state.paths.profile_dir(&profile.id).join("mods"));
                crate::runtime::warm(state, profile);
            }
        })
        .await;
    });
    crate::auth::renew_ahead(app);
}

#[tauri::command]
pub async fn profile_launch(app: AppHandle, state: State<'_, AppState>, id: String) -> CmdResult<()> {
    // A game still running in this profile's folder from before a Flint restart (or another launcher's): no second one.
    if let Some(why) = crate::core::game_running_outside(&state, &id, &crate::core::ProcessScan::take()) {
        return Err(why);
    }
    let result = launch(&app, &state, &id, None).await;
    result.map(|_| ()).map_err(|e| settle(&app, &state, &id, e))
}

/// Launches a profile and joins a partner server the player confirmed (partners/play.rs): the server goes into the
/// profile's list once the profile is ready, just before Java starts, and the game is told to join it.
pub async fn launch_joining(app: &AppHandle, state: &AppState, id: &str, join: &crate::partners::play::Join) -> CmdResult<crate::partners::play::Listing> {
    if let Some(why) = crate::core::game_running_outside(state, id, &crate::core::ProcessScan::take()) {
        return Err(why);
    }
    let result = launch(app, state, id, Some(Joining::Partner(join))).await;
    match result {
        Ok(listing) => Ok(listing.unwrap_or_default()),
        Err(e) => Err(settle(app, state, id, e)),
    }
}

/// What a launch joins as the game starts.
pub enum Joining<'a> {
    /// A partner server the player confirmed: added to the profile's server list first (partners/play.rs).
    Partner(&'a crate::partners::play::Join),
    /// A server the player was on before (Home's Quick Play): joined as it is, the server list left untouched.
    Server(&'a crate::partners::play::Join),
    /// A world in the profile's saves, by its folder name (Home's Quick Play; Minecraft 1.20 and newer).
    World(&'a str),
}

/// Launches a profile straight into a world or a server the player was in (Home's Quick Play, quickplay.rs).
pub async fn launch_quick(app: &AppHandle, state: &AppState, id: &str, joining: Joining<'_>) -> CmdResult<()> {
    if let Some(why) = crate::core::game_running_outside(state, id, &crate::core::ProcessScan::take()) {
        return Err(why);
    }
    let result = launch(app, state, id, Some(joining)).await;
    result.map(|_| ()).map_err(|e| settle(app, state, id, e))
}

async fn launch(app: &AppHandle, state: &AppState, id: &str, join: Option<Joining<'_>>) -> CmdResult<Option<crate::partners::play::Listing>> {
    let (app, state, id) = (app.clone(), state, id.to_owned());
    let steps = Steps::new();
    let profile = find_profile(state, &id)?;
    let account = active_account(state).ok_or("Connect a Minecraft account to play.")?;
    crate::auth::check_offline_play(state, &account)?;
    // Mods the in-game Library took out while the last game ran leave before this one starts.
    crate::content::ingame::settle_pending(state, &id).await;
    // A mods folder Fabric would refuse (Sodium 0.9.3 next to Iris 1.11.7, a required mod missing): the reason stays on
    // Home as the profile's error, where Play becomes Repair, as for any other start that failed (not only a toast).
    crate::content::launch_preflight(state, &id).map_err(|e| fail(&app, state, &id, &e))?;
    let cancel = begin_job(state, &id)?;
    steps.step("preflight");
    // Held until the game process is registered as running, so repeated clicks can't launch twice.
    let reservation = JobReservation { app: &app, state, id: id.clone() };
    // Signing in (a token refresh is a few network round trips) runs beside the file check instead of after it.
    let sign_in = async {
        if account.is_offline() {
            Ok(("0".to_owned(), account.qa && !qa_full_game(state)))
        } else {
            crate::auth::minecraft_token_explicit(&app, state, &account.uuid).await.map(|token| (token, false))
        }
    };
    // An installed profile whose performance set is settled has its own folder readied (Flint's runtime, Auto Sync)
    // while the game's shared files are checked: the two touch different files. A first launch does it after the
    // install and the performance set, which may add mods.
    let settled = profile.installed && profile.performance.as_deref() != Some("pending");
    // A first launch's performance set (a few mods from Modrinth's CDN) installs while the game's files are checked or
    // downloaded from Mojang's, instead of after them; the folder is readied once both are done.
    let performance = (!settled).then(|| crate::content::start_performance_set(&app, &id));
    let ready_folder = async {
        if settled {
            prepare_folder(&app, state, &profile, &steps).await.map(Some)
        } else {
            Ok(None)
        }
    };
    // Signing in runs beside the files, but a launch whose files or folder failed stops at once instead of waiting for it
    // (offline, the sign-in waits for its network timeouts: "Starting" stayed up to 45 s after the install had failed).
    // Recap's encoder (recap_natives.rs): its files (36 MB, fetched once) come beside the game's own on a first Play instead
    // of after them, before Java could start; on later Plays this is a few file sizes.
    let recap = async {
        if crate::recap_natives::ENABLED && profile.loader == "fabric" && crate::recap_natives::supported() {
            Some(crate::recap_natives::ensure(&app, state, &id).await)
        } else {
            None
        }
    };
    let mut sign_in = std::pin::pin!(sign_in);
    // A first Play may start the game while its assets finish downloading (assetgate.rs).
    let late_ok = crate::assetgate::wanted(&load_settings(state), &profile, crate::runtime::enabled_for(state, &profile));
    let ((installed, folder, recap), signed_in) = beside(
        async { tokio::join!(install_parts(&app, state, &profile, &cancel, false, Some(&steps), false, late_ok), ready_folder, recap) },
        &mut sign_in,
    )
    .await;
    let (installed, late) = installed.map_err(|e| fail(&app, state, &id, &e))?;
    // Measurement builds: a gate held closed with nothing left to download (assetgate::bench_hold).
    let late = late.or_else(|| (late_ok && crate::assetgate::bench_hold().is_some()).then(|| LateAssets { items: Vec::new(), totals: Totals::default() }));
    let tuning = folder.map_err(|e| fail(&app, state, &id, &e))?;
    let signed_in = match signed_in {
        Some(signed_in) => signed_in,
        None => sign_in.await,
    };
    let (profile, tuning) = if let Some(tuning) = tuning {
        (profile, tuning)
    } else {
        if !profile.installed {
            update_profile(state, &id, |p| p.installed = true).await?;
        }
        if let Some(performance) = performance {
            let _ = performance.await;
        }
        // Read again: the copy loaded above predates the performance set.
        let profile = find_profile(state, &id).map_err(|e| fail(&app, state, &id, &e))?;
        steps.step("performance set");
        let tuning = prepare_folder(&app, state, &profile, &steps).await.map_err(|e| fail(&app, state, &id, &e))?;
        (profile, tuning)
    };
    // A mod copied in from another launcher may need a library that launcher had: added now, from Modrinth.
    let libraries_added = crate::content::add_missing_libraries(&app, state, &id).await;
    // The performance set and libraries may have added mods; make sure they're all present and switched on, and that
    // nothing Fabric would refuse to start without is missing.
    crate::content::launch_preflight(state, &id).map_err(|e| fail(&app, state, &id, &e))?;
    crate::content::dependency_check(state, &id).map_err(|e| fail(&app, state, &id, &e))?;
    steps.step("mods check");
    // A first Play's performance set comes in beside the game's files (and libraries for the player's mods after them), so
    // the install can choose the line's Java before a mod built for a newer one arrives (Argentum for 1.8.9 is built for
    // Java 25; Flint's 1.8.9 runs on Java 21): the files are checked once more for the Java the mods now need, which
    // downloads it, before the game starts. That Java runs every mod, so there is no second round.
    let mods_dir = state.paths.profile_dir(&id).join("mods");
    let (installed, late) = if mods_changed_after_install(settled, libraries_added) && java_too_old(&profile.loader, &mods_dir, &installed.java) {
        eprintln!("[flint] a mod added after the install needs a newer Java than it chose; getting that Java before the game starts");
        let (again, late_again) =
            install_parts(&app, state, &profile, &cancel, false, Some(&steps), false, late_ok).await.map_err(|e| fail(&app, state, &id, &e))?;
        steps.step("java for mods");
        (again, late_again.or(late))
    } else {
        (installed, late)
    };

    emit(&app, state, &id, json!({ "state": "launching", "label": "Starting Minecraft" }));
    let (token, demo) = signed_in.map_err(|e| fail(&app, state, &id, &e))?;

    let game_dir = state.paths.profile_dir(&id);
    // Every mod starts with its own defaults (owner, 1.0.8): Dynamic FPS settings an earlier Flint wrote, which the player never
    // changed, go, so Dynamic FPS behaves exactly as it does in any other launcher. The player's own settings stay.
    if profile.loader == "fabric" && crate::perfcore::restore_dynamic_fps_own_defaults(&game_dir) {
        eprintln!("[flint] Dynamic FPS: back on its own defaults (the settings an earlier Flint wrote are gone)");
    }
    let mut extra = parse_extra_jvm_args(load_settings(state)["jvmArgs"].as_str().unwrap_or_default())
        .map_err(|e| fail(&app, state, &id, &format!("The extra Java arguments in Settings → Java and memory can't be used: {e}")))?;
    // Java's start-up cache (see jvmcache.rs): Fabric profiles on Java 25+ run from an unsigned copy of the client jar, which
    // the cache needs. If the copy can't be made, the launch goes ahead as before, without the cache.
    let java_major = crate::jvmcache::java_major(&installed.java);
    let start_cache = crate::jvmcache::applies(&profile, java_major, &extra, load_settings(state)["javaStartCache"].as_bool() == Some(true));
    let client_jar = if start_cache {
        let (root, original, java) = (state.paths.root.clone(), installed.client_jar.clone(), installed.java.clone());
        tauri::async_runtime::spawn_blocking(move || {
            if !crate::jvmcache::accepts_options(&java, java_major.unwrap_or_default()) {
                return Err("this Java doesn't take the cache's options".to_owned());
            }
            crate::jvmcache::unsigned_client_jar(&Paths::new(root), &original)
        })
            .await
            .map_err(|e| e.to_string())
            .and_then(|made| made)
            .map_err(|error| eprintln!("[flint] launching without Java's start-up cache: {error}"))
            .ok()
    } else {
        None
    };
    let separator = if cfg!(windows) { ";" } else { ":" };
    let mut seen = HashSet::new();
    let mut classpath: Vec<String> = installed
        .libraries
        .iter()
        .filter(|l| l.native_extract.is_none() && seen.insert(l.path.clone()))
        .map(|l| l.path.display().to_string())
        .collect();
    classpath.push(client_jar.as_ref().unwrap_or(&installed.client_jar).display().to_string());

    // Launch attestation (anti-tamper, see integrity.rs): small companion files on the class path and, when a signing key is
    // configured, a per-launch signature the game checks. Writing them never fails the launch (an error gives an empty set).
    let attest = crate::integrity::prepare(&game_dir, &id, &profile.game_version);
    for path in &attest.classpath {
        classpath.push(path.display().to_string());
    }
    // Recap's encoder (recap_natives.rs): fetched once from Maven Central (pinned SHA-256), then on the class path of every
    // Fabric game; FFmpeg's natives unpack once into Flint's shared cache. Never fails the launch.
    if let Some(recap) = recap {
        match recap {
            Ok(jars) => {
                for jar in jars {
                    classpath.push(jar.display().to_string());
                }
                extra.push(crate::recap_natives::cache_arg(&state.paths.root));
            }
            Err(e) => eprintln!("[flint] Recap's encoder isn't available for this launch: {e}"),
        }
    }

    let version = &installed.version;
    let modern = version.get("arguments").is_some();
    let version_name = installed
        .fabric
        .as_ref()
        .and_then(|f| f["id"].as_str())
        .unwrap_or(&profile.game_version)
        .to_owned();
    let vars: HashMap<&str, String> = HashMap::from([
        ("auth_player_name", account.username.clone()),
        ("version_name", version_name),
        ("game_directory", game_dir.display().to_string()),
        ("assets_root", state.paths.game().join("assets").display().to_string()),
        ("game_assets", state.paths.game().join("assets").display().to_string()),
        ("assets_index_name", version["assetIndex"]["id"].as_str().unwrap_or_default().to_owned()),
        ("auth_uuid", account.uuid.clone()),
        ("auth_access_token", token.clone()),
        ("auth_session", format!("token:{token}:{}", account.uuid)),
        ("clientid", MICROSOFT_CLIENT_ID.to_owned()),
        ("auth_xuid", "0".to_owned()),
        ("user_type", if modern { "msa" } else { "mojang" }.to_owned()),
        ("user_properties", "{}".to_owned()),
        ("version_type", "release".to_owned()),
        ("natives_directory", installed.natives_dir.display().to_string()),
        ("launcher_name", "flint".to_owned()),
        ("launcher_version", env!("CARGO_PKG_VERSION").to_owned()),
        ("classpath", classpath.join(separator)),
        ("classpath_separator", separator.to_owned()),
        ("library_directory", state.paths.game().join("libraries").display().to_string()),
    ]);

    // The flags follow the Java actually started (Java 21 where Mojang has no Java 25, or a custom Java).
    // Settings → Java and memory → Memory cleaner on Minecraft 1.21.x: the player's choice, or G1 by default
    // (perfcore::cleaner_for_launch). Said in the launch log's first line.
    let (cleaner, cleaner_note) = crate::perfcore::cleaner_for_launch(
        crate::perfcore::chosen_cleaner(&load_settings(state)),
        &profile.game_version,
        java_major.map(u64::from),
        tuning.heap_max_mb,
    );
    let mut args = jvm_args_with(
        &installed,
        crate::perfcore::policy_for_java(tuning.policy, java_major.map(u64::from)),
        tuning.heap_max_mb,
        &extra,
        &vars,
        cleaner,
        java_major.map(u64::from),
    );
    drop_discord_detection(&mut args, &extra, crate::discord::settings_from(&load_settings(state)).0);
    args.extend(error_file_arg(&game_dir, &extra));
    args.extend(dock_name_arg(&profile.game_version, &extra, cfg!(target_os = "macos")));
    let java_flags = crate::perfcore::modern_java_args(java_major.map(u64::from), &args);
    args.extend(java_flags);
    // Decided on the final options, which the cache must match; the build after a recorded launch reuses them.
    let cache_plan = if client_jar.is_some() { crate::jvmcache::plan(&state.paths, &installed.java, &args) } else { crate::jvmcache::Plan::off() };
    let cache_build = (crate::jvmcache::dir(&state.paths), installed.java.clone(), args.clone());
    args.extend(cache_plan.jvm_args());
    // The seasonal look and Flint's services (flint_game_properties): after the start cache's options, which they never change.
    args.extend(flint_game_properties(state));
    steps.step("start cache");
    // The assets still downloading (assetgate.rs): the game waits for them at this launch's own gate. Without a gate file
    // (the folder can't be written), they download now, before Java starts, as before.
    let late = match late.map(|late| (crate::assetgate::Gate::open(&game_dir), late)) {
        Some((Ok(gate), late)) => {
            args.extend(gate.jvm_args());
            Some((gate, late))
        }
        Some((Err(error), late)) => {
            eprintln!("[flint] the assets download before the game starts this time (no gate file: {error})");
            download_all(&app, state, &id, late.items, late.totals, "Downloading sounds and textures", &cancel).await.map_err(|e| fail(&app, state, &id, &e))?;
            None
        }
        None => None,
    };
    let main_class = installed
        .fabric
        .as_ref()
        .and_then(|f| f["mainClass"].as_str())
        .or_else(|| version["mainClass"].as_str())
        .ok_or("Version has no main class")?;
    args.push(main_class.to_owned());
    if modern {
        collect_args(version["arguments"].get("game"), &vars, installed.arch, &mut args);
    } else {
        args.extend(version["minecraftArguments"].as_str().unwrap_or_default().split_whitespace().map(|a| substitute(a, &vars)));
    }
    if let Some(fabric) = &installed.fabric {
        collect_args(fabric["arguments"].get("game"), &vars, installed.arch, &mut args);
    }
    if demo {
        args.push("--demo".into());
    }
    // A partner server the player chose: added to this profile's list now (after Auto Sync prepared the profile, before
    // the game can read the list), then joined as the game starts.
    let listing = match join {
        Some(Joining::Partner(join)) => {
            let listing = crate::partners::play::list_server(state, &id, join);
            // Quick Play finds the server in the list by the entry's own spelling of its address.
            args.extend(crate::partners::rules::join_args(&profile.game_version, &listing.address, &join.host, join.port));
            Some(listing)
        }
        // A server from Home's Quick Play: Minecraft joins the address it was on; the list is the player's own.
        Some(Joining::Server(join)) => {
            args.extend(crate::partners::rules::join_args(&profile.game_version, &join.address, &join.host, join.port));
            None
        }
        Some(Joining::World(world)) => {
            args.extend(["--quickPlaySingleplayer".to_owned(), world.to_owned()]);
            None
        }
        None => None,
    };
    // Where the game's window goes (a saved fullscreen state is written into options.txt now, before the game reads it),
    // and the size it opens at (--width/--height, read by every version), so its first frame is already about the size
    // it is placed at once it shows.
    // 26.2 and newer: Vulkan by default, OpenGL by itself while a shader mod is in the profile (gamesettings::graphicsapi);
    // never Vulkan from Flint on a Mac or on Linux (OpenGL on Linux 26.4); on a first 26.4 start from an older options.txt
    // that needs OpenGL, OpenGL on the command line too.
    args.extend(crate::gamesettings::graphicsapi::before_launch(state, &game_dir, &profile.game_version));
    let window_choices = crate::gamewindow::launch_choices(state, &game_dir);
    if let Some((width, height)) = crate::gamewindow::opening_size(window_choices.1) {
        args.extend(["--width".to_owned(), width.to_string(), "--height".to_owned(), height.to_string()]);
    }
    steps.step("arguments");

    // Last look before Java starts, after everything else that touches the profile's files: Flint's runtime
    // is in mods/, whole and for this version, exactly when the profile should have it.
    crate::runtime::verify(state, &profile).map_err(|e| fail(&app, state, &id, &e))?;
    steps.step("runtime verify");
    // Which Flint Store the game shows cosmetics from (docs/STORE-INTEGRATION.md): public data only, no token. A game
    // without it uses its built-in Store, so a failure here never stops the launch.
    if let Err(error) = crate::store::handoff::write(state, &id) {
        eprintln!("[flint] couldn't write the Store handoff: {error}");
    }
    // Packs added while an earlier game ran were for that game: this one starts with nothing to apply.
    crate::content::livepacks::clear(&state.paths.profile_dir(&id));

    let logs = game_dir.join("logs");
    std::fs::create_dir_all(&logs).map_err(err("Could not create the log folder"))?;
    let log_path = logs.join("flint-launch.log");
    let mut log = std::fs::File::create(&log_path).map_err(err("Could not create the launch log"))?;
    // Where the time between Play and here went, as the launch log's first line (the game's output follows it).
    {
        use std::io::Write;
        let _ = writeln!(
            log,
            "[Flint] Minecraft {} prepared in {}; Java start-up cache: {}; memory cleaner: {cleaner_note}",
            profile.game_version,
            steps.summary(),
            cache_plan.describe()
        );
    }
    let log_err = log.try_clone().map_err(|e| e.to_string())?;

    let mut command = tokio::process::Command::new(&installed.java);
    command
        .args(&args)
        .current_dir(&game_dir)
        .stdin(std::process::Stdio::null())
        .stdout(log)
        .stderr(log_err)
        .kill_on_drop(false);
    #[cfg(target_os = "linux")]
    start_from_host_env(&mut command, launcher_env());
    // The launch attestation the game reads (integrity.rs): the companion folder, and a per-launch signature when signing is on.
    for (key, value) in &attest.env {
        command.env(key, value);
    }
    #[cfg(windows)]
    {
        command.creation_flags(GAME_FLAGS);
    }
    prepare_java_env(&mut command);
    crate::gpupref::prepare(&load_settings(state), &installed.java, &mut command);
    // The game link (see gamelink.rs): this game's own secret, in its environment only. Without the link the game's account
    // card still works, saying accounts are switched in Flint.
    let link_secret = match state.game_link.address(|| crate::gamelink::AppBackend { app: app.clone() }).await {
        Ok(address) => {
            let secret = state.game_link.registry.register(&id, &account.uuid);
            command.env(crate::gamelink::ENV_ADDRESS, address.to_string()).env(crate::gamelink::ENV_SECRET, &secret);
            Some(secret)
        }
        Err(error) => {
            eprintln!("[flint] {error}");
            None
        }
    };
    steps.step("game link");
    let spawned = command.spawn();
    if let (Err(_), Some(secret)) = (&spawned, &link_secret) {
        state.game_link.registry.unregister(secret);
    }
    let mut child = spawned.map_err(|e| fail(&app, state, &id, &format!("Could not start Java: {e}")))?;
    steps.step("start java");
    eprintln!("[flint] Play to Java for Minecraft {}: {}", profile.game_version, steps.summary());
    let launched_at = now_secs();
    let launched_wall = std::time::SystemTime::now();
    if let (Some(pid), Some(presence)) = (child.id(), tauri::Manager::try_state::<crate::discord::Presence>(&app)) {
        presence.started(crate::discord::Session {
            id: id.clone(),
            pid,
            version: profile.game_version.clone(),
            loader: profile.loader.clone(),
            started_at: launched_at,
            game_dir: Some(game_dir.clone()),
        });
    }
    let (kill_tx, mut kill_rx) = tokio::sync::oneshot::channel::<()>();
    state.running.lock().unwrap().insert(id.clone(), RunningGame { kill: Some(kill_tx) });
    // Written again now the game counts as running: a Store answer that landed since the first write (an equip clicked
    // just before Play) skipped this profile, which would keep its refused pick and old revision until the next change.
    if let Err(error) = crate::store::handoff::write(state, &id) {
        eprintln!("[flint] couldn't write the Store handoff: {error}");
    }
    drop(reservation);
    let aside = std::sync::Arc::new(std::sync::Mutex::new(crate::gamewindow::SteppedAside::default()));
    // Set by the exit handler as soon as the game's process is gone, before it reads `aside`: macOS and Linux stop asking
    // Flint's window to step aside then (gamewindow.rs).
    let game_ended = Arc::new(AtomicBool::new(false));
    // Why the assets a first Play downloads beside the game's start didn't arrive (the game closed at its gate for it).
    let late_failure: Arc<std::sync::Mutex<Option<String>>> = Arc::default();
    let late_cancel = cancel.clone();
    let late_gate = late.as_ref().map(|(gate, _)| gate.clone());
    let mut late_task = None;
    if let Some((gate, late)) = late {
        late_task = Some(after_late_assets(&app, &id, gate, late, cancel, demo, child.id(), window_choices, &game_dir, aside.clone(), game_ended.clone(), late_failure.clone()));
    } else {
        // Home's animated wallpaper plays on while Minecraft loads, until its window opens (windowOpen, game_window_shown).
        emit(&app, state, &id, json!({ "state": "running", "demo": demo, "windowOpen": false }));
        // Flint steps aside and the game's window opens as it was when the game last closed, once it shows (see gamewindow.rs).
        let (on_start, place) = window_choices;
        let aside = aside.clone();
        let (shown_app, shown_id) = (app.clone(), id.clone());
        crate::gamewindow::on_game_started(&app, child.id(), on_start, place, &game_dir, game_ended.clone(), move |done| {
            *aside.lock().unwrap() = done;
            game_window_shown(&shown_app, &shown_id);
        });
    }

    let app_handle = app.clone();
    tauri::async_runtime::spawn(async move {
        use tauri::Manager;
        let state = app_handle.state::<AppState>();
        let started = std::time::Instant::now();
        let mut recorded = false;
        // This game's entry in `running` was replaced (its kill sender dropped, not sent): an Instant Swap's new game took
        // over before this one ended (it hung past OLD_GAME_ENDS). The entry is the new game's then, and the profile is
        // still running in it.
        let mut replaced = false;
        let record = async |state: &AppState| {
            let _ = update_profile(state, &id, |p| p.last_played = Some(launched_at)).await;
        };
        let played = tokio::time::sleep(PLAYED_AFTER);
        tokio::pin!(played);
        let status = loop {
            tokio::select! {
                status = child.wait() => break status.ok(),
                stop = &mut kill_rx => {
                    replaced = stop.is_err();
                    let _ = child.kill().await;
                    break None;
                }
                _ = &mut played, if !recorded => {
                    recorded = true;
                    record(&state).await;
                    // Lets the interface pick up the new last-played time while the game runs (a first Play's assets still
                    // downloading keep their progress up: assetgate.rs).
                    if !shows_busy(&state, &id) {
                        emit(&app_handle, &state, &id, json!({ "state": "running", "demo": demo }));
                    }
                }
            }
        };
        game_ended.store(true, Ordering::SeqCst);
        // Linux: a game that stopped normally can still end on a signal from a graphics library's clean-up at exit; that
        // counts as a clean exit (finished_cleanly), not a crash.
        let finished = status.as_ref().is_some_and(|s| finished_cleanly(s, &game_dir, &log_path, launched_wall));
        // Handing over to a new game (swap.rs): the profile goes on running in it, so the launcher stays where it is.
        let handing_over = state.game_link.swaps.handing_over(&id) || replaced;
        if !replaced {
            state.running.lock().unwrap().remove(&id);
        }
        if let Some(secret) = &link_secret {
            state.game_link.registry.unregister(secret);
        }
        if let Some(presence) = app_handle.try_state::<crate::discord::Presence>().filter(|_| !replaced) {
            presence.ended(&id);
        }
        if !recorded && counts_as_played(status.as_ref().map(|_| finished), started.elapsed()) {
            record(&state).await;
        }
        // The session's length, for the sidebar's most played (before "ready", which has the interface read profiles).
        let played = started.elapsed().as_secs();
        if played > 0 {
            // The session itself, for the Playtime view (playstats.rs): first, so its one-time carry-over of earlier totals
            // doesn't count this session twice.
            crate::playstats::record(&state, &id, launched_wall, played).await;
            let _ = update_profile(&state, &id, |p| p.play_seconds = p.play_seconds.saturating_add(played)).await;
        }
        let clean_exit = finished;
        let exit = if clean_exit { crate::gamesettings::autosync::Exit::Clean } else { crate::gamesettings::autosync::Exit::Unclean };
        // A game that closed at its gate because a first Play's assets didn't arrive shows the download's error (with Retry),
        // not a crash; the reason was recorded before the game could read it. Taken before the download is stopped below,
        // so a game that crashed on its own mid-download still shows its crash.
        let late_failed = late_failure.lock().unwrap().take();
        // Assets still downloading stop with the game.
        late_cancel.store(true, Ordering::Relaxed);
        if let Some(task) = late_task {
            let _ = task.await;
        }
        if let Some(gate) = &late_gate {
            gate.remove();
        }
        match status {
            _ if late_failed.is_some() => {
                fail(&app_handle, &state, &id, late_failed.as_deref().unwrap_or_default());
            }
            Some(s) if !finished => {
                let during_startup = started.elapsed() < STARTUP_WINDOW;
                let failure = failure_state(&game_dir, &log_path, launched_wall, s.code(), during_startup);
                crate::troubleshoot::record_profile(&state, &id, "game", failure["message"].as_str().unwrap_or_default());
                emit(&app_handle, &state, &id, failure);
                let stepped = *aside.lock().unwrap();
                if (stepped.minimized || stepped.hidden) && during_startup {
                    crate::gamewindow::bring_back(&app_handle);
                }
            }
            _ if handing_over => {}
            _ => emit(&app_handle, &state, &id, json!({ "state": "ready" })),
        }
        // A Flint hidden in the tray comes back when its last game ends (a minimized one stays in the taskbar). On macOS
        // Flint always comes back to the front then, minimized to the Dock or hidden there alike: a minimized window
        // there shows nowhere the player would look once the game is gone.
        if !handing_over
            && (cfg!(target_os = "macos") || crate::gamewindow::hidden_in_tray(&app_handle))
            && state.running.lock().unwrap().is_empty()
        {
            crate::gamewindow::bring_back(&app_handle);
        }
        // Auto Sync records what the player changed in this game (after a crash, only files that read back
        // whole). Nothing is written into any profile here.
        let synced = id.clone();
        let _ = crate::data::blocking(&app_handle, move |state| crate::gamesettings::autosync::after_exit(state, &synced, exit)).await;
        // Mods the in-game Library took out while it ran leave now that nothing has them loaded.
        crate::content::ingame::settle_pending(&state, &id).await;
        // Renamed while it was playing: its folder takes the new name now (not while a new game runs in it).
        if !handing_over {
            crate::profilefolder::follow(&state, &id).await;
        }
        // A launch that recorded its classes builds Java's start-up cache now, in the background at low priority.
        let (cache_dir, java, cache_args) = cache_build;
        crate::jvmcache::after_exit(cache_dir, cache_plan, java, cache_args, clean_exit).await;
    });
    Ok(listing)
}

/// Runs `work` with `side` beside it and returns as soon as `work` is done, with `side`'s result when it finished first
/// (else `side` is left to be awaited, or dropped by a caller that gives up).
async fn beside<W: std::future::Future, S: std::future::Future + Unpin>(work: W, side: &mut S) -> (W::Output, Option<S::Output>) {
    let mut work = std::pin::pin!(work);
    let mut side_done = None;
    loop {
        tokio::select! {
            out = &mut work => return (out, side_done),
            out = &mut *side, if side_done.is_none() => side_done = Some(out),
        }
    }
}

/// QA builds only (`state.qa`, isolated data, `FLINT_QA_FULL=1`): the offline QA identity plays the full game, as the QA
/// harness runs it, instead of the demo (end-to-end checks of the in-game Library and Instant Swap need a world of their own).
fn qa_full_game(state: &AppState) -> bool {
    state.qa && std::env::var("FLINT_QA_FULL").is_ok_and(|v| v == "1")
}

/// QA builds only: launches a profile as Play does (`FLINT_QA_LAUNCH`, end-to-end checks without clicking the window).
pub async fn qa_launch(app: &AppHandle, state: &AppState, id: &str) -> CmdResult<()> {
    if !state.qa {
        return Err("Not available.".into());
    }
    let result = launch(app, state, id, None).await;
    result.map(|_| ()).map_err(|e| settle(app, state, id, e))
}

/// The Flint system properties every game start gets, normal launch and Restart now / Instant Swap alike: the seasonal
/// look's config, effects switch and QA preview (season.rs), and Flint's services as this app knows them (social.rs), which
/// the game's daily rewards, Flint marks and short profile codes use when its jar was built without them. Added after the
/// start cache's options, which they never change. One helper, so the two start paths can't drift apart again.
fn flint_game_properties(state: &AppState) -> Vec<String> {
    let mut args = crate::season::launch_args(state);
    args.extend(state.social.game_args());
    args
}

/// Starts the game again after Restart now (swap.rs), once the old one has ended: the same Minecraft, account and settings,
/// with the mods as they are now (any still waiting to be removed left out), its window hidden by Flint's runtime until it
/// is back where the player was (`FLINT_SWAP_STANDBY`), at normal priority, logging to its own files. Its end before it
/// takes over is a failed restart, with the reason; after, it is the profile's game.
pub async fn launch_standby(app: &AppHandle, state: &AppState, id: &str, generation: u64) -> CmdResult<()> {
    let profile = find_profile(state, id)?;
    let account = active_account(state).ok_or("Connect a Minecraft account to play.")?;
    crate::auth::check_offline_play(state, &account)?;
    let game_dir = state.paths.profile_dir(id);
    // What Fabric would refuse to start with is said now, and the player keeps the game they have.
    crate::content::launch_preflight(state, id)?;
    crate::content::dependency_check(state, id)?;
    let cancel = Arc::new(AtomicBool::new(false));
    let installed = install_inner_as(app, state, &profile, &cancel, false, None, true).await?;
    // Its own log files, named for this game alone: the running game has latest.log open, and a running game that was a
    // standby itself still writes its own (a shared name was rolled over under it, its tail turned into NULs).
    let tag = format!("{generation}-{}", random_hex(2));
    let installed = Installed { logging_arg: standby_logging(&installed, &game_dir, &tag), ..installed };
    let tuning = launch_tuning(state, &profile).await?;
    let (token, demo) = if account.is_offline() {
        ("0".to_owned(), account.qa && !qa_full_game(state))
    } else {
        (crate::auth::minecraft_token_explicit(app, state, &account.uuid).await?, false)
    };
    let extra = parse_extra_jvm_args(load_settings(state)["jvmArgs"].as_str().unwrap_or_default())?;
    let java_major = crate::jvmcache::java_major(&installed.java);
    let separator = if cfg!(windows) { ";" } else { ":" };
    let mut seen = HashSet::new();
    let mut classpath: Vec<String> =
        installed.libraries.iter().filter(|l| l.native_extract.is_none() && seen.insert(l.path.clone())).map(|l| l.path.display().to_string()).collect();
    classpath.push(installed.client_jar.display().to_string());
    // Launch attestation (integrity.rs): the Instant Swap standby game is a genuine Flint launch, so it carries it too.
    let attest = crate::integrity::prepare(&game_dir, id, &profile.game_version);
    for path in &attest.classpath {
        classpath.push(path.display().to_string());
    }
    let version = &installed.version;
    let modern = version.get("arguments").is_some();
    let version_name = installed.fabric.as_ref().and_then(|f| f["id"].as_str()).unwrap_or(&profile.game_version).to_owned();
    let vars: HashMap<&str, String> = HashMap::from([
        ("auth_player_name", account.username.clone()),
        ("version_name", version_name),
        ("game_directory", game_dir.display().to_string()),
        ("assets_root", state.paths.game().join("assets").display().to_string()),
        ("game_assets", state.paths.game().join("assets").display().to_string()),
        ("assets_index_name", version["assetIndex"]["id"].as_str().unwrap_or_default().to_owned()),
        ("auth_uuid", account.uuid.clone()),
        ("auth_access_token", token.clone()),
        ("auth_session", format!("token:{token}:{}", account.uuid)),
        ("clientid", MICROSOFT_CLIENT_ID.to_owned()),
        ("auth_xuid", "0".to_owned()),
        ("user_type", if modern { "msa" } else { "mojang" }.to_owned()),
        ("user_properties", "{}".to_owned()),
        ("version_type", "release".to_owned()),
        ("natives_directory", installed.natives_dir.display().to_string()),
        ("launcher_name", "flint".to_owned()),
        ("launcher_version", env!("CARGO_PKG_VERSION").to_owned()),
        ("classpath", classpath.join(separator)),
        ("classpath_separator", separator.to_owned()),
        ("library_directory", state.paths.game().join("libraries").display().to_string()),
    ]);
    let (cleaner, _) = crate::perfcore::cleaner_for_launch(
        crate::perfcore::chosen_cleaner(&load_settings(state)),
        &profile.game_version,
        java_major.map(u64::from),
        tuning.heap_max_mb,
    );
    let mut args = jvm_args_with(
        &installed,
        crate::perfcore::policy_for_java(tuning.policy, java_major.map(u64::from)),
        tuning.heap_max_mb,
        &extra,
        &vars,
        cleaner,
        java_major.map(u64::from),
    );
    drop_discord_detection(&mut args, &extra, crate::discord::settings_from(&load_settings(state)).0);
    args.extend(error_file_arg(&game_dir, &extra));
    args.extend(dock_name_arg(&profile.game_version, &extra, cfg!(target_os = "macos")));
    let java_flags = crate::perfcore::modern_java_args(java_major.map(u64::from), &args);
    args.extend(java_flags);
    // The same Flint properties as a normal launch, so a Restart now / Instant Swap game keeps its services and season look.
    args.extend(flint_game_properties(state));
    // A mod taken out that couldn't be deleted yet stays out of this one.
    let pending = crate::content::ingame::pending_names(state, id);
    if let Some(folder) = crate::swap::mods_without_pending(&game_dir, &pending)? {
        args.push(format!("-Dfabric.modsFolder={}", folder.display()));
    }
    let main_class = installed.fabric.as_ref().and_then(|f| f["mainClass"].as_str()).or_else(|| version["mainClass"].as_str()).ok_or("Version has no main class")?;
    args.push(main_class.to_owned());
    if modern {
        collect_args(version["arguments"].get("game"), &vars, installed.arch, &mut args);
    } else {
        args.extend(version["minecraftArguments"].as_str().unwrap_or_default().split_whitespace().map(|a| substitute(a, &vars)));
    }
    if let Some(fabric) = &installed.fabric {
        collect_args(fabric["arguments"].get("game"), &vars, installed.arch, &mut args);
    }
    if demo {
        args.push("--demo".into());
    }
    crate::runtime::verify(state, &profile)?;
    let logs = game_dir.join("logs");
    std::fs::create_dir_all(&logs).map_err(err("Could not create the log folder"))?;
    old_swap_logs(&logs);
    let log_path = logs.join(format!("flint-swap-{tag}.log"));
    let log = std::fs::File::create(&log_path).map_err(err("Could not create the launch log"))?;
    let log_err = log.try_clone().map_err(|e| e.to_string())?;
    let mut command = tokio::process::Command::new(&installed.java);
    command.args(&args).current_dir(&game_dir).stdin(std::process::Stdio::null()).stdout(log).stderr(log_err).kill_on_drop(false);
    #[cfg(target_os = "linux")]
    start_from_host_env(&mut command, launcher_env());
    #[cfg(windows)]
    {
        command.creation_flags(crate::swap::URGENT_FLAGS);
    }
    prepare_java_env(&mut command);
    crate::gpupref::prepare(&load_settings(state), &installed.java, &mut command);
    let address = state.game_link.address(|| crate::gamelink::AppBackend { app: app.clone() }).await?;
    let secret = state.game_link.registry.register(id, &account.uuid);
    command
        .env(crate::gamelink::ENV_ADDRESS, address.to_string())
        .env(crate::gamelink::ENV_SECRET, &secret)
        .env(crate::swap::ENV_STANDBY, "urgent");
    for (key, value) in &attest.env {
        command.env(key, value);
    }
    let mut child = match command.spawn() {
        Ok(child) => child,
        Err(e) => {
            state.game_link.registry.unregister(&secret);
            return Err(format!("Could not start Java: {e}"));
        }
    };
    let (kill_tx, mut kill_rx) = tokio::sync::oneshot::channel::<()>();
    let taken = Arc::new(AtomicBool::new(false));
    if !state.game_link.swaps.started(id, generation, secret.clone(), child.id(), kill_tx, taken.clone()) {
        let _ = child.kill().await;
        state.game_link.registry.unregister(&secret);
        return Ok(());
    }
    eprintln!("[flint] restart: Minecraft is starting again with the new mods");
    let launched_wall = std::time::SystemTime::now();
    let started = std::time::Instant::now();
    let (app, id) = (app.clone(), id.to_owned());
    tauri::async_runtime::spawn(async move {
        use tauri::Manager;
        let state = app.state::<AppState>();
        let status = tokio::select! {
            status = child.wait() => status.ok(),
            _ = &mut kill_rx => {
                let _ = child.kill().await;
                None
            }
        };
        state.game_link.registry.unregister(&secret);
        if !taken.load(Ordering::SeqCst) {
            let reason = match status {
                Some(s) if !s.success() => failure_state(&game_dir, &log_path, launched_wall, s.code(), true)["message"].as_str().unwrap_or("Minecraft closed").to_owned(),
                _ => "Minecraft closed before it was ready".to_owned(),
            };
            if state.game_link.swaps.failed(&id, generation, reason) {
                crate::swapstill::close(&app);
            }
            return;
        }
        // It was the profile's game.
        state.running.lock().unwrap().remove(&id);
        if let Some(presence) = app.try_state::<crate::discord::Presence>() {
            presence.ended(&id);
        }
        let played = started.elapsed().as_secs();
        if played > 0 {
            // The session itself, for the Playtime view (playstats.rs): first, so its one-time carry-over of earlier totals
            // doesn't count this session twice.
            crate::playstats::record(&state, &id, launched_wall, played).await;
            let _ = update_profile(&state, &id, |p| p.play_seconds = p.play_seconds.saturating_add(played)).await;
        }
        let clean = status.as_ref().is_some_and(|s| finished_cleanly(s, &game_dir, &log_path, launched_wall));
        let handing_over = state.game_link.swaps.handing_over(&id);
        if !handing_over {
            // Ended (crashed or stopped), possibly before it was back in the world: the old game's still (topmost, closed only
            // when this game joined) would otherwise cover the screen and the error for up to two minutes. Nothing when
            // it already closed.
            crate::swapstill::close(&app);
        }
        if handing_over {
            // It handed over in turn.
        } else if let Some(s) = status.filter(|_| !clean) {
            let failure = failure_state(&game_dir, &log_path, launched_wall, s.code(), false);
            emit(&app, &state, &id, failure);
        } else {
            emit(&app, &state, &id, json!({ "state": "ready" }));
        }
        let exit = if clean { crate::gamesettings::autosync::Exit::Clean } else { crate::gamesettings::autosync::Exit::Unclean };
        let synced = id.clone();
        let _ = crate::data::blocking(&app, move |state| crate::gamesettings::autosync::after_exit(state, &synced, exit)).await;
        crate::content::ingame::settle_pending(&state, &id).await;
        if crate::gamewindow::hidden_in_tray(&app) && state.running.lock().unwrap().is_empty() {
            crate::gamewindow::bring_back(&app);
        }
    });
    Ok(())
}

/// Mojang's logging setup for a standby game, writing its own `logs/flint-swap-<tag>-latest.log` (the running game has latest.log open
/// and would otherwise have it rolled over under it). The original when it can't be copied.
fn standby_logging(installed: &Installed, game_dir: &std::path::Path, tag: &str) -> Option<String> {
    let arg = installed.logging_arg.clone()?;
    let (flag, path) = arg.split_once('=')?;
    let xml = std::fs::read_to_string(path).ok()?;
    let changed = standby_log_xml(&xml, tag);
    let copy = game_dir.join(format!(".flint-swap-log4j-{tag}.xml"));
    std::fs::write(&copy, changed).ok()?;
    Some(format!("{flag}={}", copy.display()))
}

/// Mojang's log4j setup with a standby game's own file names (`flint-swap-<tag>-latest.log`, rolled to
/// `flint-swap-<tag>-<date>-<n>.log.gz`).
fn standby_log_xml(xml: &str, tag: &str) -> String {
    xml.replace("logs/latest.log", &format!("logs/flint-swap-{tag}-latest.log"))
        .replace("logs/%d{yyyy-MM-dd}-%i.log.gz", &format!("logs/flint-swap-{tag}-%d{{yyyy-MM-dd}}-%i.log.gz"))
}

/// Standby logs older than a day go (one set per swap); a file still open in a running game can't be removed and stays.
fn old_swap_logs(logs: &std::path::Path) {
    let day_ago = std::time::SystemTime::now() - Duration::from_secs(24 * 3600);
    for entry in std::fs::read_dir(logs).into_iter().flatten().flatten() {
        let name = entry.file_name().to_string_lossy().into_owned();
        if name.starts_with("flint-swap") && entry.metadata().and_then(|m| m.modified()).is_ok_and(|t| t < day_ago) {
            let _ = std::fs::remove_file(entry.path());
        }
    }
    for entry in std::fs::read_dir(logs.parent().unwrap_or(logs)).into_iter().flatten().flatten() {
        let name = entry.file_name().to_string_lossy().into_owned();
        if name.starts_with(".flint-swap-log4j") && entry.metadata().and_then(|m| m.modified()).is_ok_and(|t| t < day_ago) {
            let _ = std::fs::remove_file(entry.path());
        }
    }
}

/// The new game of an Instant Swap took over and the old one has ended: it is the profile's running game now.
pub fn took_over(app: &AppHandle, state: &AppState, id: &str, generation: u64) {
    let Some((pid, kill)) = state.game_link.swaps.finish(id, generation) else { return };
    state.running.lock().unwrap().insert(id.to_owned(), RunningGame { kill });
    emit(app, state, id, json!({ "state": "running", "demo": false }));
    if let (Some(pid), Some(presence), Ok(profile)) = (pid, tauri::Manager::try_state::<crate::discord::Presence>(app), find_profile(state, id)) {
        presence.started(crate::discord::Session {
            id: id.to_owned(),
            pid,
            version: profile.game_version.clone(),
            loader: profile.loader.clone(),
            started_at: now_secs(),
            game_dir: Some(state.paths.profile_dir(id)),
        });
    }
    crate::gamewindow::follow_game(pid, &state.paths.profile_dir(id));
    eprintln!("[flint] instant swap: the new game took over");
}

/// The profile shows as ready to play.
pub fn emit_ready(app: &AppHandle, state: &AppState, id: &str) {
    emit(app, state, id, json!({ "state": "ready" }));
}

/// Readies a profile's own folder for a launch: Flint's in-game menu and its config (installed for supported profiles,
/// removed from all others), then Auto Sync, which records this profile's own changes and brings in what changed in
/// other profiles where it fits (its own failures are logged and never stop the launch).
async fn prepare_folder(app: &AppHandle, state: &AppState, profile: &Profile, steps: &Steps) -> CmdResult<crate::perfcore::LaunchTuning> {
    let tuning = launch_tuning(state, profile).await?;
    crate::runtime::sync(state, profile, &tuning)?;
    steps.step("flint runtime");
    let profile = profile.clone();
    let _ = crate::data::blocking(app, move |state| crate::gamesettings::autosync::before_launch(state, &profile)).await;
    steps.step("options sync");
    Ok(tuning)
}

/// The memory and garbage collector a launch of `profile` uses.
async fn launch_tuning(state: &AppState, profile: &Profile) -> CmdResult<crate::perfcore::LaunchTuning> {
    let version = vanilla_version(state, &profile.game_version).await?;
    let automatic = crate::perfcore::automatic_optimization_enabled(state);
    // The Java the game will run on: Flint's own for the line (Java 25 before 26.x) unless a custom Java is set, whose
    // version isn't known until it is checked (the version file's is assumed, and the launch drops what it can't take).
    let custom_java = load_settings(state)["javaPath"].as_str().is_some_and(|p| !p.trim().is_empty());
    let flint_java = launch_java(state, profile, &version).filter(|_| !custom_java);
    let java_major = flint_java.map(|choice| choice.major).or_else(|| version["javaVersion"]["majorVersion"].as_u64());
    // Scale the default heap with how many mods the profile loads, so a large modpack doesn't thrash the GC on a flat
    // 4 GB (the "FPS drops / bugs out with lots of mods" case). A heap the player set is still honoured; this is only
    // the fallback. Count jars cheaply (no jar is opened) — the real scan already ran in prepare_folder.
    let limits = crate::data::memory_limits(crate::data::memory());
    let mods_dir = state.paths.profile_dir(&profile.id).join("mods");
    let mod_count = std::fs::read_dir(&mods_dir)
        .into_iter()
        .flatten()
        .flatten()
        .filter(|e| {
            let name = e.file_name();
            let name = name.to_string_lossy();
            name.ends_with(".jar") && !name.starts_with('.')
        })
        .count();
    let default_mb = crate::data::recommended_default_mb(mod_count, &limits);
    let tuning = crate::perfcore::LaunchTuning {
        automatic,
        policy: crate::perfcore::choose_policy_for_java(automatic, crate::perfcore::hardware(), java_major),
        heap_max_mb: crate::data::launch_memory_mb(profile, load_settings(state)["memoryMb"].as_u64(), default_mb, limits.max_mb),
    };
    Ok(tuning)
}

#[tauri::command]
pub fn profile_stop(state: State<'_, AppState>, id: String) {
    if let Some(game) = state.running.lock().unwrap().get_mut(&id) {
        if let Some(kill) = game.kill.take() {
            let _ = kill.send(());
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::TestDir;
    use crate::perfcore::HardwareInfo;

    #[test]
    fn a_signal_after_minecraft_s_normal_stop_is_a_clean_exit() {
        // The Linux run that ended on SIGABRT after "QA DONE" (Mesa clean-up at exit): plain and log4j-rendered lines.
        let plain = "[22:17:10] [Server thread/INFO]: Saving chunks for level 'ServerLevel[w]'/minecraft:overworld\n[22:17:12] [Render thread/INFO]: Stopping!\n# A fatal error has been detected by the Java Runtime Environment:\n#  SIGSEGV (0xb) at pc=0x00007f00, pid=1978\n";
        assert!(stopped_before_signal(plain, false));
        let rendered = crate::diagnostics::render_log4j("<log4j:Event logger=\"net.minecraft.client.Minecraft\" level=\"INFO\" thread=\"Render thread\"><log4j:Message><![CDATA[Stopping!]]></log4j:Message></log4j:Event>\n");
        assert!(stopped_before_signal(&rendered, false), "{rendered}");
        // A crash is a crash: a crash report written since the launch, or the game saying it crashed.
        assert!(!stopped_before_signal(plain, true));
        assert!(!stopped_before_signal(&format!("#@!@# Game crashed! Crash report saved to: x.txt\n{plain}"), false));
        assert!(!stopped_before_signal("---- Minecraft Crash Report ----\n[x] [Render thread/INFO]: Stopping!\n", false));
        // No normal stop at all (the JVM died while playing): stays a failure.
        assert!(!stopped_before_signal("[22:17:10] [Render thread/INFO]: Loaded 12 advancements\n# SIGSEGV\n", false));
        assert!(!stopped_before_signal("[22:17:10] [Server thread/INFO]: Stopping server\n", false));
    }

    #[cfg(unix)]
    #[test]
    fn only_linux_signals_after_a_clean_stop_count_as_clean() {
        use std::os::unix::process::ExitStatusExt;
        let dir = TestDir::new();
        let log = dir.0.join("flint-launch.log");
        std::fs::write(&log, "[22:17:12] [Render thread/INFO]: Stopping!\n").unwrap();
        let since = std::time::SystemTime::now();
        assert!(finished_cleanly(&std::process::ExitStatus::from_raw(0), &dir.0, &log, since));
        // A non-zero exit code is never clean, whatever the log says.
        assert!(!finished_cleanly(&std::process::ExitStatus::from_raw(1 << 8), &dir.0, &log, since));
        // SIGABRT / SIGSEGV after "Stopping!": clean on Linux only; SIGKILL never.
        assert_eq!(finished_cleanly(&std::process::ExitStatus::from_raw(SIGABRT), &dir.0, &log, since), cfg!(target_os = "linux"));
        assert_eq!(finished_cleanly(&std::process::ExitStatus::from_raw(SIGSEGV), &dir.0, &log, since), cfg!(target_os = "linux"));
        assert!(!finished_cleanly(&std::process::ExitStatus::from_raw(9), &dir.0, &log, since));
        std::fs::write(&log, "[22:17:12] [Render thread/INFO]: Loading\n").unwrap();
        assert!(!finished_cleanly(&std::process::ExitStatus::from_raw(SIGABRT), &dir.0, &log, since));
    }

    #[test]
    fn every_start_path_gives_the_game_flint_s_services() {
        let dir = TestDir::new();
        let mut state = AppState::for_tests(dir.0.clone());
        let endpoints = crate::social::Endpoints::new("https://example.supabase.co", "sb_publishable_unit_test").expect("valid endpoints");
        state.social = crate::social::Social::new(state.http.clone(), Some(endpoints));
        let args = flint_game_properties(&state);
        assert!(args.iter().any(|a| a == "-Dflint.services.url=https://example.supabase.co"), "{args:?}");
        assert!(args.iter().any(|a| a == "-Dflint.services.key=sb_publishable_unit_test"), "{args:?}");
        // Unconfigured (a dev build without the project): nothing is added, as before.
        let bare = AppState::for_tests(dir.0.clone());
        assert!(!flint_game_properties(&bare).iter().any(|a| a.starts_with("-Dflint.services.")));
        // Both start paths, launch() and launch_standby() (Restart now / Instant Swap), take them from the one helper.
        let source = include_str!("game.rs");
        assert_eq!(source.matches(concat!("args.extend(flint_game_", "properties(state));")).count(), 2);
        assert_eq!(source.matches(concat!("args.extend(state.social.game_", "args());")).count(), 1, "only inside the helper");
    }

    #[test]
    fn a_game_s_window_once_open_stays_open_while_it_runs() {
        let open = json!({ "state": "running", "windowOpen": true });
        // The played mark and an Instant Swap's new game say "running" again without it: still open.
        let mut later = json!({ "state": "running", "demo": false });
        carry_window_open(Some(&open), &mut later);
        assert_eq!(later["windowOpen"], true);
        // A launch says so itself (its window not open yet).
        let mut launch = json!({ "state": "running", "windowOpen": false });
        carry_window_open(Some(&open), &mut launch);
        assert_eq!(launch["windowOpen"], false);
        // A game that ended, or a state after it, carries nothing.
        let mut ended = json!({ "state": "ready" });
        carry_window_open(Some(&open), &mut ended);
        assert!(ended.get("windowOpen").is_none());
        let mut next = json!({ "state": "running" });
        carry_window_open(Some(&json!({ "state": "ready", "windowOpen": true })), &mut next);
        assert!(next.get("windowOpen").is_none());
        carry_window_open(None, &mut next);
        assert!(next.get("windowOpen").is_none());
    }

    #[test]
    fn minecraft_26_4_s_heap_ceiling_flags_give_way_to_the_profile_s_memory() {
        // 26.4's default-user-jvm sizes the heap from the computer's memory; the profile's -Xmx is the ceiling instead.
        let version = json!({ "arguments": { "default-user-jvm": [
            { "value": ["-XX:ErgoHeapSizeLimit=4G", "-XX:MaxRAMPercentage=25", "-XX:+UseCompactObjectHeaders", "-XX:+AlwaysPreTouch", "-XX:+UseStringDeduplication"] }
        ] } });
        let args = recommended_jvm(&version, &HashMap::new(), "x86_64", 4096, &[]).unwrap();
        assert_eq!(args, ["-XX:+UseCompactObjectHeaders", "-XX:+AlwaysPreTouch", "-XX:+UseStringDeduplication"]);
    }

    /// A Java home with its `release` file, as Mojang's runtimes have; returns its java executable's path.
    fn fake_java(dir: &Path, version: &str) -> PathBuf {
        let home = dir.join(format!("java-{version}"));
        std::fs::create_dir_all(home.join("bin")).unwrap();
        std::fs::write(home.join("release"), format!("JAVA_VERSION=\"{version}\"\n")).unwrap();
        home.join("bin").join("java")
    }

    #[test]
    fn a_mod_added_after_the_install_that_needs_a_newer_java_gets_that_java_checked_once_before_the_game_starts() {
        let dir = TestDir::new();
        let mods = dir.0.join("mods");
        let (java21, java25) = (fake_java(&dir.0, "21.0.7"), fake_java(&dir.0, "25.0.1"));
        crate::perfcore::test_jar(&mods, "sodium.jar", r#"{"id":"sodium","depends":{"java":">=21"}}"#);
        // The install chose Java 21 for what was in the folder then.
        assert!(!java_too_old("fabric", &mods, &java21));
        // A first Play's performance set then brings a mod built for Java 25 (Argentum on 1.8.9; the same on any line, and
        // for a library added for the player's own mods).
        crate::perfcore::test_jar(&mods, "argentum.jar", r#"{"id":"argentum","depends":{"java":">=25"}}"#);
        assert!(mods_changed_after_install(false, false), "a first Play: the performance set came in after the install");
        assert!(mods_changed_after_install(true, true), "a later Play that added libraries for the player's mods");
        assert!(java_too_old("fabric", &mods, &java21), "Java 21 can't run it: the files are checked again, for Java 25");
        // The second check installs Java 25, which runs every mod: the game starts, with no further round.
        assert!(!java_too_old("fabric", &mods, &java25));
    }

    #[test]
    fn a_launch_whose_mods_folder_did_not_change_after_the_install_makes_no_extra_java_check() {
        assert!(!mods_changed_after_install(true, false), "a settled profile's install saw its final mods folder");
        let dir = TestDir::new();
        let mods = dir.0.join("mods");
        crate::perfcore::test_jar(&mods, "sodium.jar", r#"{"id":"sodium","depends":{"java":">=21"}}"#);
        assert!(!java_too_old("fabric", &mods, &fake_java(&dir.0, "21")), "the install's Java runs every mod");
        crate::perfcore::test_jar(&mods, "argentum.jar", r#"{"id":"argentum","depends":{"java":">=25"}}"#);
        // Not a Fabric profile, or a Java whose version can't be read (a custom one without a release file): the launch goes
        // ahead as it would have.
        assert!(!java_too_old("vanilla", &mods, &fake_java(&dir.0, "21")));
        assert!(!java_too_old("fabric", &mods, &dir.0.join("custom").join("bin").join("java")));
    }

    #[test]
    fn each_standby_game_logs_to_its_own_files() {
        let xml = r#"<File fileName="logs/latest.log" filePattern="logs/%d{yyyy-MM-dd}-%i.log.gz">"#;
        let a = standby_log_xml(xml, "3-ab12");
        assert_eq!(a, r#"<File fileName="logs/flint-swap-3-ab12-latest.log" filePattern="logs/flint-swap-3-ab12-%d{yyyy-MM-dd}-%i.log.gz">"#);
        assert_ne!(a, standby_log_xml(xml, "4-cd34"), "a later standby never rolls the file a running former standby writes");
    }

    #[test]
    fn a_pinned_loader_older_than_the_runtime_needs_is_raised_to_its_minimum() {
        // Fabulously Optimized 1.21.1 pins 0.19.3 (older builds 0.16.9), its 1.19 build 0.14.8: Fabric refused to start Flint.
        assert_eq!(loader_at_least_runtime("1.21.1", "0.16.9"), "0.19.5");
        assert_eq!(loader_at_least_runtime("1.21.1", "0.19.3"), "0.19.5");
        assert_eq!(loader_at_least_runtime("1.19", "0.14.8"), "0.19.5");
        assert_eq!(loader_at_least_runtime("26.3", "0.19.5"), "0.19.5");
        assert_eq!(loader_at_least_runtime("26.3", "0.20.2"), "0.20.2", "a newer pin is kept");
        assert_eq!(loader_at_least_runtime("1.8.9", "0.19.5"), "0.20.1");
        assert_eq!(loader_at_least_runtime("1.8.9", "0.21.0"), "0.21.0");
    }

    #[test]
    fn the_runtime_minimum_matches_the_runtimes_own_fabric_mod_json() {
        let read = |rel: &str| -> String {
            let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../../game-runtime").join(rel);
            let v: Value = serde_json::from_str(&std::fs::read_to_string(&path).unwrap()).unwrap();
            v["depends"]["fabricloader"].as_str().unwrap().trim_start_matches(">=").to_owned()
        };
        assert_eq!(read("src/main/resources/fabric.mod.json"), runtime_min_loader("26.3"));
        assert_eq!(read("legacy189/src/main/resources/fabric.mod.json"), runtime_min_loader("1.8.9"));
    }

    #[test]
    fn the_first_play_is_expected_on_the_selected_profile_else_the_last_played() {
        let profile = |id: &str, last_played: Option<u64>| Profile { id: id.into(), name: id.into(), game_version: "26.3".into(), loader: "fabric".into(), last_played, ..Default::default() };
        let mut file = crate::data::ProfilesFile { selected: Some("b".into()), profiles: vec![profile("a", Some(30)), profile("b", None), profile("c", Some(10))] };
        assert_eq!(likely_first_play(&file).map(|p| p.id.as_str()), Some("b"));
        file.selected = Some("gone".into());
        assert_eq!(likely_first_play(&file).map(|p| p.id.as_str()), Some("a"));
        file.selected = None;
        file.profiles.retain(|p| p.last_played.is_none());
        assert!(likely_first_play(&file).is_none(), "nothing selected and nothing played yet");
    }

    #[test]
    fn rules_follow_the_last_matching_rule() {
        let os = mojang_os();
        let other = if os == "osx" { "windows" } else { "osx" };
        let arch = std::env::consts::ARCH;
        assert!(rules_allow(None, arch), "no rules means allowed");
        assert!(rules_allow(Some(&json!([{ "action": "allow" }])), arch));
        assert!(rules_allow(Some(&json!([{ "action": "allow", "os": { "name": os } }])), arch));
        assert!(!rules_allow(Some(&json!([{ "action": "allow", "os": { "name": other } }])), arch));
        assert!(!rules_allow(Some(&json!([{ "action": "allow" }, { "action": "disallow", "os": { "name": os } }])), arch));
        assert!(rules_allow(Some(&json!([{ "action": "allow" }, { "action": "disallow", "os": { "name": other } }])), arch));
        // Feature-gated arguments (demo user, custom resolution, quick play) are never enabled implicitly.
        assert!(!rules_allow(Some(&json!([{ "action": "allow", "features": { "is_demo_user": true } }])), arch));
    }

    #[test]
    fn rules_follow_the_architecture_the_game_runs_as() {
        // Apple silicon: a library for arm64 only, one for Intel only, and one for every Mac.
        let arm = json!([{ "action": "allow", "os": { "name": "osx", "arch": "arm64" } }]);
        let intel = json!([{ "action": "allow", "os": { "name": "osx", "arch": "x86_64" } }]);
        let any_mac = json!([{ "action": "allow", "os": { "name": "osx" } }]);
        let not_on_arm = json!([{ "action": "allow" }, { "action": "disallow", "os": { "arch": "aarch64" } }]);
        // Natively on Apple silicon: the arm64 library, never the Intel one.
        assert!(rules_allow_on(Some(&arm), "osx", Some("15.1"), "aarch64"));
        assert!(!rules_allow_on(Some(&intel), "osx", Some("15.1"), "aarch64"));
        assert!(!rules_allow_on(Some(&not_on_arm), "osx", Some("15.1"), "aarch64"));
        // Under Rosetta 2 (game_arch): exactly what an Intel Mac gets.
        assert_eq!(game_arch(true), "x86_64");
        assert!(!rules_allow_on(Some(&arm), "osx", Some("15.1"), game_arch(true)));
        assert!(rules_allow_on(Some(&intel), "osx", Some("15.1"), game_arch(true)));
        assert!(rules_allow_on(Some(&not_on_arm), "osx", Some("15.1"), game_arch(true)));
        assert!(rules_allow_on(Some(&any_mac), "osx", Some("15.1"), game_arch(true)) && rules_allow_on(Some(&any_mac), "osx", Some("15.1"), "aarch64"));
        assert!(!rules_allow_on(Some(&any_mac), "windows", None, game_arch(true)), "the OS still has to match");
        assert_eq!(game_arch(false), std::env::consts::ARCH);
    }

    /// Mojang's own macOS libraries, trimmed to the parts the decision reads (1.8.9, 1.19.4, 1.21.11 and 26.3 as listed in
    /// December 2026).
    fn mac_libraries(game: &str) -> Value {
        let mac = json!([{ "action": "allow", "os": { "name": "osx" } }]);
        let not_mac = json!([{ "action": "allow" }, { "action": "disallow", "os": { "name": "osx" } }]);
        let natives = json!({ "linux": "natives-linux", "osx": "natives-osx", "windows": "natives-windows" });
        let libraries = match game {
            "1.8.9" => json!([
                { "name": "com.mojang:netty:1.8.8" },
                { "name": "org.lwjgl.lwjgl:lwjgl:2.9.4-nightly-20150209", "rules": not_mac },
                { "name": "org.lwjgl.lwjgl:lwjgl-platform:2.9.4-nightly-20150209", "rules": not_mac, "natives": natives },
                { "name": "org.lwjgl.lwjgl:lwjgl:2.9.2-nightly-20140822", "rules": mac },
                { "name": "org.lwjgl.lwjgl:lwjgl-platform:2.9.2-nightly-20140822", "rules": mac, "natives": natives },
                { "name": "net.java.jinput:jinput-platform:2.0.5", "natives": natives },
                { "name": "tv.twitch:twitch-platform:6.5", "rules": [{ "action": "allow" }, { "action": "disallow", "os": { "name": "linux" } }], "natives": { "osx": "natives-osx", "windows": "natives-windows-${arch}" } }
            ]),
            "1.19.4" => json!([
                { "name": "ca.weblite:java-objc-bridge:1.1", "rules": mac },
                { "name": "org.lwjgl:lwjgl:3.3.1" },
                { "name": "org.lwjgl:lwjgl:3.3.1:natives-macos", "rules": mac },
                { "name": "org.lwjgl:lwjgl:3.3.1:natives-macos-arm64", "rules": mac },
                { "name": "org.lwjgl:lwjgl:3.3.1:natives-windows", "rules": [{ "action": "allow", "os": { "name": "windows" } }] }
            ]),
            _ => json!([
                { "name": "com.mojang:jtracy:1.0.37:natives-macos", "rules": mac },
                { "name": "com.mojang:jtracy:1.0.37:natives-macos-arm64", "rules": mac },
                { "name": "io.netty:netty-transport-native-kqueue:4.2.7.Final:osx-aarch_64", "rules": mac },
                { "name": "org.lwjgl:lwjgl-freetype:3.3.3:natives-macos-arm64", "rules": mac },
                { "name": "org.lwjgl:lwjgl-freetype:3.3.3:natives-macos-patch", "rules": mac },
                { "name": "org.lwjgl:lwjgl:3.3.3:natives-macos", "rules": mac },
                { "name": "org.lwjgl:lwjgl:3.3.3:natives-macos-arm64", "rules": mac }
            ]),
        };
        json!({ "libraries": libraries })
    }

    #[test]
    fn rosetta_is_chosen_from_the_versions_own_macos_natives() {
        // LWJGL 2 (1.8.9): Intel-only natives, so Rosetta 2, as the official launcher.
        assert!(needs_rosetta(&mac_libraries("1.8.9"), None));
        // LWJGL 3 lines list arm64 natives beside the Intel ones: native on Apple silicon.
        for game in ["1.19.4", "1.21.11", "26.3"] {
            assert!(!needs_rosetta(&mac_libraries(game), None), "{game}");
        }
        // Ornithe's profile for 1.8.9 is pure Java: still Rosetta.
        let ornithe = json!({ "libraries": [{ "name": "net.fabricmc:fabric-loader:0.20.1" }, { "name": "net.ornithemc:calamus-intermediary-gen2:1.8.9" }] });
        assert!(needs_rosetta(&mac_libraries("1.8.9"), Some(&ornithe)));
        // A loader profile bringing arm64 macOS natives makes the version native.
        let arm_loader = json!({ "libraries": [{ "name": "org.lwjgl:lwjgl:3.3.3:natives-macos-arm64" }] });
        assert!(!needs_rosetta(&mac_libraries("1.8.9"), Some(&arm_loader)));
        // A future version decides the same way, by its data: Intel-only natives (an `aarch64` spelling counts as arm).
        let intel_only = json!({ "libraries": [{ "name": "org.lwjgl:lwjgl:3.9.0:natives-macos", "rules": [{ "action": "allow", "os": { "name": "osx" } }] }] });
        assert!(needs_rosetta(&intel_only, None));
        let aarch64 = json!({ "libraries": [{ "name": "x:y:1:natives-macos" }, { "name": "x:y:1:natives-macos-aarch64" }] });
        assert!(!needs_rosetta(&aarch64, None));
        // arm64 natives only for another OS, or arm64 natives a rule keeps off Apple silicon, don't count.
        let elsewhere = json!({ "libraries": [
            { "name": "x:y:1:natives-macos" },
            { "name": "x:y:1:natives-windows-arm64" },
            { "name": "x:y:1:natives-macos-arm64", "rules": [{ "action": "allow", "os": { "name": "osx", "arch": "x86_64" } }] }
        ] });
        assert!(needs_rosetta(&elsewhere, None));
        // No macOS natives at all, or no libraries: nothing needs Intel, so native.
        assert!(!needs_rosetta(&json!({ "libraries": [{ "name": "com.google.guava:guava:21.0" }] }), None));
        assert!(!needs_rosetta(&json!({}), None));
    }

    #[test]
    fn rosetta_takes_mojangs_intel_java() {
        let index = json!({
            "mac-os": { "jre-legacy": [{}], "java-runtime-delta": [{}] },
            "mac-os-arm64": { "jre-legacy": [], "java-runtime-delta": [{}] },
            "windows-x64": { "jre-legacy": [{}], "java-runtime-delta": [{}] },
            "linux": { "jre-legacy": [{}], "java-runtime-delta": [{}] }
        });
        if std::env::consts::OS == "macos" {
            assert_eq!(runtime_platform(&index, "jre-legacy", true), Some("mac-os"));
            assert_eq!(runtime_platform(&index, "java-runtime-delta", true), Some("mac-os"), "Flint's Java 21 for 1.8.9, Intel build");
            let native = if std::env::consts::ARCH == "aarch64" { "mac-os-arm64" } else { "mac-os" };
            assert_eq!(runtime_platform(&index, "java-runtime-delta", false), Some(native));
        } else {
            // Rosetta is never chosen off macOS; the flag changes nothing there.
            assert_eq!(runtime_platform(&index, "jre-legacy", true), runtime_platform(&index, "jre-legacy", false));
        }
    }

    #[test]
    fn rule_arch_names_match_rusts() {
        assert!(arch_matches("arm64", "aarch64"), "Apple silicon in Mojang's spelling");
        assert!(arch_matches("x64", "x86_64") && arch_matches("x86_64", "x86_64"));
        assert!(arch_matches("x86", "x86"));
        assert!(!arch_matches("arm64", "x86_64") && !arch_matches("x86", "x86_64"));
    }

    #[test]
    fn maven_coordinates_become_repository_paths() {
        assert_eq!(maven_path("net.fabricmc:fabric-loader:0.19.5").unwrap(), "net/fabricmc/fabric-loader/0.19.5/fabric-loader-0.19.5.jar");
        assert_eq!(maven_path("org.lwjgl:lwjgl:3.3.3:natives-macos-arm64").unwrap(), "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-macos-arm64.jar");
        assert_eq!(maven_path("a.b:c:1@zip").unwrap(), "a/b/c/1/c-1.zip");
        assert!(maven_path("broken").is_none());
        assert_eq!(library_key("org.ow2.asm:asm:9.8"), "org.ow2.asm:asm");
        assert_eq!(library_key("org.lwjgl:lwjgl:3.3.3:natives-macos"), "org.lwjgl:lwjgl:natives-macos");
    }

    #[test]
    fn metadata_paths_cannot_escape_their_folder() {
        let base = Path::new("/data/minecraft/libraries");
        assert_eq!(safe_join(base, "a/b.jar").unwrap(), base.join("a/b.jar"));
        assert!(safe_join(base, "../../etc/passwd").is_err());
        assert!(safe_join(base, "a/../../b").is_err());
        assert!(safe_join(base, "/etc/passwd").is_err());
    }

    #[test]
    fn downloads_only_come_from_official_https_hosts() {
        assert!(check_host("https://piston-data.mojang.com/v1/objects/abc/client.jar").is_ok());
        assert!(check_host("https://maven.fabricmc.net/net/fabricmc/x.jar").is_ok());
        assert!(check_host("https://maven.ornithemc.net/releases/net/ornithemc/x.jar").is_ok());
        assert!(check_host("http://maven.ornithemc.net/releases/x.jar").is_err(), "plain HTTP");
        assert!(check_host("https://maven.ornithemc.net.evil.example/x").is_err(), "lookalike host");
        assert!(check_host("https://maven.ornithemc.net:8080/x").is_err(), "custom port");
        assert!(check_host("https://user@maven.ornithemc.net/x").is_err(), "credentials in URL");
        assert!(check_host("https://meta.ornithemc.net/x.jar").is_err(), "metadata isn't a download host");
        assert!(check_host("https://maven.legacyfabric.net/x.jar").is_err());
        // Legacy Fabric's LWJGL 2 for 1.8.9 on Linux: its pinned files by their exact URLs, nothing else from that host.
        for file in &crate::lwjgl2_linux::FILES {
            assert!(check_host(file.url).is_ok(), "{}", file.url);
            assert!(check_host(&format!("{}.sha1", file.url)).is_err());
        }
        assert!(check_host("https://repo.legacyfabric.net/legacyfabric/x.jar").is_err());
        assert!(check_host("https://repo.legacyfabric.net/legacyfabric/org/lwjgl/lwjgl/lwjgl/2.9.4+legacyfabric.16/lwjgl-2.9.4+legacyfabric.16.jar").is_err());
        assert!(check_host("http://piston-data.mojang.com/x").is_err(), "plain HTTP");
        assert!(check_host("https://piston-data.mojang.com.evil.example/x").is_err(), "lookalike host");
        assert!(check_host("https://piston-data.mojang.com:8443/x").is_err(), "custom port");
        assert!(check_host("https://user@piston-data.mojang.com/x").is_err(), "credentials in URL");
        assert!(check_host("https://example.com/x").is_err());
    }

    #[tokio::test]
    async fn a_failed_preparation_does_not_wait_for_the_sign_in() {
        // The sign-in never answers (offline, waiting for its timeouts); the files failed: the launch stops at once.
        let mut sign_in = std::pin::pin!(std::future::pending::<Result<String, String>>());
        let started = std::time::Instant::now();
        let (prepared, signed_in) = beside(async { Err::<(), String>("no network".into()) }, &mut sign_in).await;
        assert!(prepared.is_err() && signed_in.is_none());
        assert!(started.elapsed() < Duration::from_secs(1));
        // A sign-in that finished first is handed back; one still running is awaited after.
        let mut quick = std::pin::pin!(async { Ok::<_, String>("token".to_owned()) });
        let (_, signed_in) = beside(tokio::time::sleep(Duration::from_millis(20)), &mut quick).await;
        assert_eq!(signed_in, Some(Ok("token".to_owned())));
        let mut slow = std::pin::pin!(async {
            tokio::time::sleep(Duration::from_millis(30)).await;
            7
        });
        let ((), early) = beside(async {}, &mut slow).await;
        assert_eq!(early, None);
        assert_eq!(slow.await, 7);
    }

    #[test]
    fn checks_running_at_once_keep_each_others_results_in_the_verified_cache() {
        let dir = TestDir::new();
        let cache = dir.0.join(".flint-verified.json");
        let stamp = |i: usize| VerifiedFile { size: i as u64, modified: i as u128, sha1: format!("{i:040}") };
        std::thread::scope(|scope| {
            for t in 0..8 {
                let cache = &cache;
                scope.spawn(move || {
                    for i in 0..25 {
                        let key = format!("file-{t}-{i}");
                        update_verified(cache, &VerifiedFiles::from([(key, stamp(i))]), &[]);
                    }
                });
            }
        });
        let verified: VerifiedFiles = read_json(&cache);
        assert_eq!(verified.len(), 8 * 25, "no check's results were written over by another's");
        update_verified(&cache, &VerifiedFiles::new(), &["file-0-0".to_owned()]);
        assert_eq!(read_json::<VerifiedFiles>(&cache).len(), 8 * 25 - 1, "a file found changed is forgotten");
    }

    #[test]
    fn files_sharing_a_stem_get_separate_partial_files() {
        let dir = Path::new("/rt/conf/security");
        let a = crate::jobs::part_path(&dir.join("java.policy"));
        let b = crate::jobs::part_path(&dir.join("java.security"));
        assert_ne!(a, b);
        assert_ne!(crate::jobs::part_path(Path::new("/rt/bin/java.exe")), crate::jobs::part_path(Path::new("/rt/bin/java.dll")));
        assert_eq!(a.parent(), Some(dir), "partial files stay beside their target so the rename is atomic");
    }

    #[test]
    fn extra_java_arguments_are_split_and_checked() {
        assert_eq!(parse_extra_jvm_args("").unwrap(), Vec::<String>::new());
        assert_eq!(parse_extra_jvm_args("  -XX:+UseZGC   -Dfoo=bar ").unwrap(), ["-XX:+UseZGC", "-Dfoo=bar"]);
        assert_eq!(parse_extra_jvm_args(r#"-Dlog.dir="C:\My Logs" -Da="""#).unwrap(), [r"-Dlog.dir=C:\My Logs", "-Da="]);
        assert!(parse_extra_jvm_args(r#"-Dx="open"#).unwrap_err().contains("quote"));
        assert!(parse_extra_jvm_args("UseG1GC").unwrap_err().contains("dash"));
        assert!(parse_extra_jvm_args("-Xmx8G").unwrap_err().contains("Memory"), "the heap belongs to Settings → Memory");
        assert!(parse_extra_jvm_args("-xms2g").is_err());
        assert!(parse_extra_jvm_args("-XX:MaxRAMPercentage=90").is_err());
        assert!(parse_extra_jvm_args("-cp evil.jar").is_err());
        assert!(parse_extra_jvm_args("-Djava.library.path=C:/x").is_err());
        assert!(parse_extra_jvm_args("-version").is_err());
        assert!(parse_extra_jvm_args("-Da=\u{7}").is_err());
        assert!(parse_extra_jvm_args(&"-Da ".repeat(65)).is_err());
    }

    #[test]
    fn played_sessions_need_time_or_a_clean_exit() {
        assert!(!counts_as_played(Some(false), Duration::from_secs(5)), "a crash during startup isn't a session");
        assert!(!counts_as_played(None, Duration::from_secs(5)), "stopped right away isn't a session");
        assert!(counts_as_played(Some(true), Duration::from_secs(5)), "a clean exit is");
        assert!(counts_as_played(Some(false), PLAYED_AFTER), "so is a crash after playing for a while");
    }

    #[test]
    fn cached_json_respects_its_age_limit() {
        let dir = TestDir::new();
        let path = dir.0.join("index.json");
        assert!(cached_json(&path, None).is_none());
        write_json(&path, &json!({ "mac-os-arm64": {} })).unwrap();
        assert!(cached_json(&path, Some(Duration::from_secs(60))).is_some());
        let old = std::time::SystemTime::now() - Duration::from_secs(7 * 3600);
        std::fs::File::options().write(true).open(&path).unwrap().set_modified(old).unwrap();
        assert!(cached_json(&path, Some(RUNTIME_INDEX_MAX_AGE)).is_none(), "stale copies need a refresh");
        assert!(cached_json(&path, None).is_some(), "but remain usable as an offline fallback");
        std::fs::write(&path, "[1,2]").unwrap();
        assert!(cached_json(&path, None).is_none(), "only JSON objects are accepted");
    }

    #[test]
    fn a_java_runtime_file_comes_as_its_smaller_lzma_copy_when_mojang_lists_one() {
        let file = json!({ "downloads": {
            "raw": { "url": "https://piston-data.mojang.com/v1/objects/aa/jvm.dll", "sha1": "aa", "size": 15_500_000 },
            "lzma": { "url": "https://piston-data.mojang.com/v1/objects/bb/jvm.dll", "sha1": "BB", "size": 4_200_000 }
        } });
        let expected = Packed { url: "https://piston-data.mojang.com/v1/objects/bb/jvm.dll".into(), size: 4_200_000, sha1: "bb".into() };
        assert_eq!(packed_copy(&file), Some(expected));
        // No copy listed, a copy no smaller than the file, or a file too large to unpack in memory: the file itself.
        let mut none = file.clone();
        none["downloads"].as_object_mut().unwrap().remove("lzma");
        assert_eq!(packed_copy(&none), None);
        let mut larger = file.clone();
        larger["downloads"]["lzma"]["size"] = json!(15_500_000);
        assert_eq!(packed_copy(&larger), None);
        let mut huge = file.clone();
        huge["downloads"]["raw"]["size"] = json!(PACKED_MAX + 1);
        assert_eq!(packed_copy(&huge), None);
    }

    #[test]
    fn an_lzma_copy_unpacks_to_the_file_and_counts_the_file_s_own_bytes() {
        let original: Vec<u8> = (0..100_000u32).flat_map(|i| (i % 251).to_le_bytes()).collect();
        let mut packed = Vec::new();
        lzma_rs::lzma_compress(&mut std::io::Cursor::new(&original), &mut packed).unwrap();
        assert_eq!(unpack_lzma(&packed, original.len() as u64).unwrap(), original);
        // A cut-off copy never passes for the file (and the file's own SHA-1 is checked after this anyway).
        assert_ne!(unpack_lzma(&packed[..packed.len() / 2], original.len() as u64).ok(), Some(original.clone()));
        // Progress moves in the file's bytes as the copy arrives, never past the file's size.
        assert_eq!(shown_bytes(0, 100, 400), 0);
        assert_eq!(shown_bytes(50, 100, 400), 200);
        assert_eq!(shown_bytes(100, 100, 400), 400);
        assert_eq!(shown_bytes(150, 100, 400), 400);
        assert_eq!(shown_bytes(10, 0, 400), 0);
    }

    #[tokio::test]
    async fn runtime_manifest_is_reused_only_while_its_hash_matches() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let cache = dir.0.join("component/mac-os-arm64.manifest.json");
        std::fs::create_dir_all(cache.parent().unwrap()).unwrap();
        let text = r#"{"files":{}}"#;
        std::fs::write(&cache, text).unwrap();
        let sha = hex::encode(Sha1::digest(text.as_bytes()));
        // The URL is deliberately unusable: a matching cache must be served without any request.
        let manifest = runtime_manifest(&state, "https://example.invalid/m.json", Some(&sha), &cache).await.unwrap();
        assert!(manifest["files"].is_object());
        // A cached copy that no longer matches the index is ignored, so Flint goes back to the
        // (here refused) source instead of trusting it.
        std::fs::write(&cache, r#"{"files":{"tampered":{}}}"#).unwrap();
        assert!(runtime_manifest(&state, "https://example.invalid/m.json", Some(&sha), &cache).await.is_err());
    }

    #[test]
    fn download_errors_name_the_component_and_host() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let item = Download {
            url: "https://piston-data.mojang.com/v1/objects/abc/java.policy".into(),
            path: state.paths.runtimes().join("java-runtime-delta/mac-os-arm64/jre.bundle/Contents/Home/conf/security/java.policy"),
            sha1: None,
            size: None,
            executable: false,
            packed: None,
        };
        let message = download_failure(&state, &item, "integrity check failed");
        assert!(message.contains("Java runtime file java.policy"), "{message}");
        assert!(message.contains("piston-data.mojang.com"), "{message}");
        assert!(message.contains("checksum"), "{message}");
        let asset = Download { path: state.paths.game().join("assets/objects/ab/abcdef"), ..item };
        assert_eq!(component_name(&state, &asset.path), "game asset");
    }

    fn jar(dir: &Path, bytes: &[u8]) -> Download {
        let path = dir.join("lib.jar");
        std::fs::write(&path, bytes).unwrap();
        Download { url: String::new(), path, sha1: Some(hex::encode(Sha1::digest(bytes))), size: Some(bytes.len() as u64), executable: false, packed: None }
    }

    fn set_mtime(path: &Path, secs_ago: u64) {
        let t = std::time::SystemTime::now() - Duration::from_secs(secs_ago);
        std::fs::File::options().write(true).open(path).unwrap().set_modified(t).unwrap();
    }

    #[test]
    fn verified_jars_are_not_rehashed_until_they_change() {
        let dir = TestDir::new();
        let item = jar(&dir.0, b"original jar bytes");
        let mut verified = VerifiedFiles::new();
        assert!(!needs_download(&item, true, &mut verified, true), "a correct file passes");
        assert_eq!(verified.len(), 1, "and its result is remembered");

        // Same size and timestamp: trusted without hashing. (Corrupt it in place to prove no hash ran.)
        let before = std::fs::metadata(&item.path).unwrap().modified().unwrap();
        std::fs::write(&item.path, b"original jar BYTES").unwrap();
        std::fs::File::options().write(true).open(&item.path).unwrap().set_modified(before).unwrap();
        assert!(!needs_download(&item, true, &mut verified, true), "unchanged stamp: cached result reused");

        // Repair ignores the cache and catches it.
        assert!(needs_download(&item, true, &mut verified, false), "repair re-hashes and finds the corruption");
        assert!(verified.is_empty(), "a failed file is forgotten");
    }

    #[test]
    fn a_changed_timestamp_forces_a_new_hash() {
        let dir = TestDir::new();
        let item = jar(&dir.0, b"jar");
        let mut verified = VerifiedFiles::new();
        assert!(!needs_download(&item, true, &mut verified, true));
        std::fs::write(&item.path, b"JAR").unwrap();
        set_mtime(&item.path, 30);
        assert!(needs_download(&item, true, &mut verified, true), "modified file is hashed again and fails");
    }

    #[test]
    fn a_paused_check_stops_and_keeps_what_it_hashed() {
        let dir = TestDir::new();
        let cache = dir.0.join("verified.json");
        let item = jar(&dir.0, b"jar");
        let missing = Download { path: dir.0.join("missing.jar"), ..item.clone() };
        let cancel = AtomicBool::new(false);
        let pending = pending_downloads(vec![item.clone(), missing], &cache, false, &cancel, None::<fn(usize, usize)>).unwrap();
        assert_eq!(pending.len(), 1, "only the missing file is needed");
        assert_eq!(read_json::<VerifiedFiles>(&cache).len(), 1, "the hashed jar is remembered");
        cancel.store(true, Ordering::Relaxed);
        let paused = pending_downloads(vec![item], &cache, false, &cancel, None::<fn(usize, usize)>);
        assert_eq!(paused.err().as_deref(), Some("__cancelled__"));
    }

    #[test]
    fn size_mismatches_and_missing_files_always_need_a_download() {
        let dir = TestDir::new();
        let mut verified = VerifiedFiles::new();
        let mut item = jar(&dir.0, b"jar");
        item.size = Some(99);
        assert!(needs_download(&item, false, &mut verified, true));
        item.path = dir.0.join("missing.jar");
        assert!(needs_download(&item, false, &mut verified, true));
    }

    fn asset(path: PathBuf, size: u64) -> Download {
        Download { url: String::new(), path, sha1: None, size: Some(size), executable: false, packed: None }
    }

    #[test]
    fn files_in_a_listed_folder_are_checked_by_size_like_one_by_one() {
        let dir = TestDir::new();
        let cache = dir.0.join("verified.json");
        let objects = dir.0.join("assets/objects/ab");
        std::fs::create_dir_all(&objects).unwrap();
        let mut items = Vec::new();
        for i in 0..12 {
            let name = format!("ab{i:038}");
            std::fs::write(objects.join(&name), vec![b'x'; i + 1]).unwrap();
            // Written the way the manifests name them: with a forward slash inside the joined path.
            items.push(asset(dir.0.join("assets/objects").join("ab").join(&name), i as u64 + 1));
        }
        items[3].size = Some(99);
        std::fs::remove_file(objects.join(format!("ab{:038}", 5))).unwrap();
        let mut odd = asset(dir.0.join("assets/objects/ab").join(format!("AB{:038}", 7)), 8);
        odd.path = PathBuf::from(odd.path.to_string_lossy().replace('\\', "/"));
        items.push(odd);
        // A folder that isn't there yet: every file in it is missing.
        for i in 0..9 {
            items.push(asset(dir.0.join("assets/objects/cd").join(format!("cd{i:038}")), 1));
        }
        let cancel = AtomicBool::new(false);
        let pending = pending_downloads(items.clone(), &cache, false, &cancel, None::<fn(usize, usize)>).unwrap();
        let expected: Vec<&Download> = items.iter().filter(|i| needs_download(i, false, &mut VerifiedFiles::new(), true)).collect();
        assert_eq!(pending.iter().map(|d| &d.path).collect::<Vec<_>>(), expected.iter().map(|d| &d.path).collect::<Vec<_>>());
        let names: Vec<String> = pending.iter().map(|d| d.path.file_name().unwrap().to_string_lossy().into_owned()).collect();
        assert!(names.contains(&format!("ab{:038}", 3)), "wrong size");
        assert!(names.contains(&format!("ab{:038}", 5)), "missing");
        // The other case of a name is the same file where the file system ignores case (Windows, macOS as usually set up),
        // another file where it doesn't (Linux): the listing agrees with the file system either way.
        let other_case_is_same_file = objects.join(format!("AB{:038}", 7)).exists();
        assert_eq!(pending.len(), 2 + 9 + usize::from(!other_case_is_same_file), "the other case of a name");
        assert!(!cache.exists(), "nothing was hashed, so the record isn't written");
    }

    #[test]
    fn many_folders_listed_at_once_check_exactly_as_one_by_one() {
        let dir = TestDir::new();
        let cache = dir.0.join("verified.json");
        let mut items = Vec::new();
        // 40 asset folders (more than are listed one by one), each with 10 files; some files missing or of another size,
        // one folder not there at all.
        for f in 0..40 {
            let folder = dir.0.join("assets/objects").join(format!("{f:02x}"));
            if f != 17 {
                std::fs::create_dir_all(&folder).unwrap();
            }
            for i in 0..10 {
                let path = folder.join(format!("{f:02x}{i:038}"));
                if f != 17 && (f + i) % 7 != 0 {
                    std::fs::write(&path, vec![b'x'; i + 1]).unwrap();
                }
                items.push(asset(path, if (f * i) % 11 == 3 { 99 } else { i as u64 + 1 }));
            }
        }
        let cancel = AtomicBool::new(false);
        let pending = pending_downloads(items.clone(), &cache, false, &cancel, None::<fn(usize, usize)>).unwrap();
        let expected: Vec<&PathBuf> = items.iter().filter(|i| needs_download(i, false, &mut VerifiedFiles::new(), true)).map(|d| &d.path).collect();
        assert_eq!(pending.iter().map(|d| &d.path).collect::<Vec<_>>(), expected);
        assert_eq!(pending.iter().filter(|d| d.path.parent().unwrap().ends_with("11")).count(), 10, "every file of the folder that isn't there");
    }

    /// Measurement only (`FLINT_TIME_ASSETS=<a game folder's assets/objects> cargo test time_listing -- --ignored --nocapture`):
    /// the asset folders listed one by one, then several at a time, alternately, with the same results.
    #[test]
    #[ignore]
    fn time_listing_asset_folders() {
        let root = PathBuf::from(std::env::var("FLINT_TIME_ASSETS").expect("FLINT_TIME_ASSETS"));
        let owned: Vec<PathBuf> = std::fs::read_dir(&root).unwrap().flatten().map(|e| e.path()).filter(|p| p.is_dir()).collect();
        let folders: Vec<&Path> = owned.iter().map(PathBuf::as_path).collect();
        for round in 0..3 {
            let t = std::time::Instant::now();
            let one_by_one: Vec<_> = folders.iter().map(|folder| Listed::list_one(folder)).collect();
            let sequential = t.elapsed();
            let t = std::time::Instant::now();
            let at_once = Listed::list_all(&folders);
            let parallel = t.elapsed();
            assert_eq!(one_by_one, at_once);
            eprintln!("round {round}: {} folders, one by one {sequential:?}, several at a time {parallel:?}", folders.len());
        }
    }

    #[test]
    fn natives_are_unpacked_once_and_kept_while_unchanged() {
        use std::io::Write;
        let dir = TestDir::new();
        let jar = dir.0.join("natives.jar");
        {
            let mut zip = zip::ZipWriter::new(std::fs::File::create(&jar).unwrap());
            for (name, bytes) in [("lwjgl.dll", &b"native one"[..]), ("META-INF/MANIFEST.MF", b"skip"), ("sub/openal.dll", b"native two")] {
                zip.start_file(name, zip::write::SimpleFileOptions::default()).unwrap();
                zip.write_all(bytes).unwrap();
            }
            zip.finish().unwrap();
        }
        let dest = dir.0.join("natives");
        let exclude = vec!["META-INF/".to_owned()];
        extract_natives(&jar, &dest, &exclude, true).unwrap();
        assert_eq!(std::fs::read(dest.join("lwjgl.dll")).unwrap(), b"native one");
        assert_eq!(std::fs::read(dest.join("sub/openal.dll")).unwrap(), b"native two");
        assert!(!dest.join("META-INF").exists());
        let stamp = std::fs::metadata(dest.join("lwjgl.dll")).unwrap().modified().unwrap();

        // Unchanged: nothing is written again.
        extract_natives(&jar, &dest, &exclude, true).unwrap();
        assert_eq!(std::fs::metadata(dest.join("lwjgl.dll")).unwrap().modified().unwrap(), stamp);

        // A damaged native (another size) is put back; one changed in place is caught by a repair.
        std::fs::write(dest.join("lwjgl.dll"), b"broken").unwrap();
        extract_natives(&jar, &dest, &exclude, true).unwrap();
        assert_eq!(std::fs::read(dest.join("lwjgl.dll")).unwrap(), b"native one");
        let before = std::fs::metadata(dest.join("sub/openal.dll")).unwrap().modified().unwrap();
        std::fs::write(dest.join("sub/openal.dll"), b"native TWO").unwrap();
        std::fs::File::options().write(true).open(dest.join("sub/openal.dll")).unwrap().set_modified(before).unwrap();
        extract_natives(&jar, &dest, &exclude, false).unwrap();
        assert_eq!(std::fs::read(dest.join("sub/openal.dll")).unwrap(), b"native two");
        std::fs::remove_file(dest.join("lwjgl.dll")).unwrap();
        extract_natives(&jar, &dest, &exclude, true).unwrap();
        assert_eq!(std::fs::read(dest.join("lwjgl.dll")).unwrap(), b"native one", "a missing native is unpacked again");
    }

    /// Discord lists any javaw.exe with `net.minecraft.client.main.Main` in its command line as "Minecraft" (its public
    /// detectable list, checked 2026-12-20). With Flint's presence on, a Fabric launch carries no such text, so Discord
    /// shows Flint's activity instead of a detected "Minecraft"; off, the launch is untouched; the player's own copy stays.
    #[test]
    fn discord_detection_property_only_while_flints_presence_is_off() {
        let vars: HashMap<&str, String> = HashMap::from([("classpath", "/lib/a.jar:/game/versions/v/v.jar".to_owned())]);
        let v1_21 = json!({ "javaVersion": { "component": "java-runtime-delta", "majorVersion": 21 }, "arguments": { "jvm": ["-cp", "${classpath}"], "game": [] } });
        let fabric = json!({ "id": "fabric-loader-0.19.5-1.21.11", "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient", "arguments": { "jvm": ["-DFabricMcEmu= net.minecraft.client.main.Main "], "game": [] } });
        let installed = installed_with(v1_21, Some(fabric), None);
        let launch = |extra: &[String], presence_on: bool| {
            let mut args = jvm_args(&installed, JvmPolicy::Legacy, 4096, extra, &vars);
            drop_discord_detection(&mut args, extra, presence_on);
            args.push("net.fabricmc.loader.impl.launch.knot.KnotClient".to_owned());
            args
        };
        let detected = |args: &[String]| args.iter().any(|a| a.contains("net.minecraft.client.main.Main"));
        assert!(!detected(&launch(&[], true)), "presence on: Discord can't take the game for vanilla Minecraft");
        assert!(detected(&launch(&[], false)), "presence off: the launch is exactly Fabric's");
        assert_eq!(launch(&[], true).len() + 1, launch(&[], false).len(), "only that one property goes");
        let own = vec!["-DFabricMcEmu= net.minecraft.client.main.Main ".to_owned()];
        assert!(detected(&launch(&own, true)), "a player who set it keeps it");
    }

    /// Settings → Memory cleaner on 1.21.x: Smooth is the official launch with the G1 set swapped for Generational ZGC's two
    /// flags, in its place; nothing else moves (same heap, no -Xms, the same version and loader flags).
    #[test]
    fn memory_cleaner_smooth_swaps_only_the_collector_flags() {
        use crate::perfcore::MemoryCleaner::{Official, Smooth};
        let vars: HashMap<&str, String> = HashMap::from([
            ("natives_directory", "/game/versions/v/natives".to_owned()),
            ("launcher_name", "flint".to_owned()),
            ("launcher_version", "1.0.4".to_owned()),
            ("classpath", "/lib/a.jar:/game/versions/v/v.jar".to_owned()),
        ]);
        let jvm = json!(["-Djava.library.path=${natives_directory}", "-Dminecraft.launcher.brand=${launcher_name}", "-cp", "${classpath}"]);
        let v1_21 = json!({ "javaVersion": { "component": "java-runtime-delta", "majorVersion": 21 }, "arguments": { "jvm": jvm, "game": [] } });
        let fabric = json!({ "id": "fabric-loader-0.19.5-1.21.11", "arguments": { "jvm": ["-DFabricMcEmu= net.minecraft.client.main.Main "], "game": [] } });
        let installed = installed_with(v1_21, Some(fabric), None);
        let g1 = ["-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC", "-XX:G1NewSizePercent=20", "-XX:G1ReservePercent=20", "-XX:MaxGCPauseMillis=50", "-XX:G1HeapRegionSize=32M", "-XX:+ParallelRefProcEnabled", "-XX:+ExplicitGCInvokesConcurrent"];
        let tail = ["-Djava.library.path=/game/versions/v/natives", "-Dminecraft.launcher.brand=flint", "-cp", "/lib/a.jar:/game/versions/v/v.jar", "-DFabricMcEmu= net.minecraft.client.main.Main "];
        let expect = |collector: &[&str]| -> Vec<String> {
            ["-Xmx4096M", "-Dminecraft.launcher.brand=flint"].iter().chain(collector).chain(tail.iter()).map(|a| a.to_string()).collect()
        };
        let official = jvm_args_with(&installed, JvmPolicy::Legacy, 4096, &[], &vars, Official, Some(21));
        assert_eq!(official, expect(&g1), "Official is exactly today's 1.21.x launch");
        assert_eq!(official, jvm_args(&installed, JvmPolicy::Legacy, 4096, &[], &vars));
        assert_eq!(jvm_args_with(&installed, JvmPolicy::Legacy, 4096, &[], &vars, Smooth, Some(21)), expect(&["-XX:+UseZGC", "-XX:+ZGenerational"]));
        assert_eq!(jvm_args_with(&installed, JvmPolicy::Legacy, 2048, &[], &vars, Smooth, Some(21))[0], "-Xmx2048M", "the profile's heap, unchanged");
        // A Java from 23 on has only the generational mode (24 removed the flag).
        assert_eq!(jvm_args_with(&installed, JvmPolicy::Legacy, 4096, &[], &vars, Smooth, Some(25)), expect(&["-XX:+UseZGC"]));
        // A collector the player chose wins: G1 keeps the official set, another leaves Flint's flags out (Java refuses two).
        let g1_named = ["-XX:+UseG1GC".to_owned()];
        let mut with_g1 = expect(&g1);
        with_g1.insert(2 + g1.len(), "-XX:+UseG1GC".to_owned());
        assert_eq!(jvm_args_with(&installed, JvmPolicy::Legacy, 4096, &g1_named, &vars, Smooth, Some(21)), with_g1);
        let parallel = ["-XX:+UseParallelGC".to_owned()];
        let mut with_parallel = expect(&[]);
        with_parallel.insert(2, "-XX:+UseParallelGC".to_owned());
        assert_eq!(jvm_args_with(&installed, JvmPolicy::Legacy, 4096, &parallel, &vars, Smooth, Some(21)), with_parallel);
        // Only Minecraft 1.21.x on Java 21 or newer takes it.
        for version in ["1.21.11", "1.21.10", "1.21.1", "1.21", "1.21.4"] {
            assert_eq!(Smooth.for_launch(version, Some(21), 4096), Smooth, "{version}");
            assert_eq!(Official.for_launch(version, Some(21), 4096), Official, "{version}");
        }
        for (version, java) in [("26.3", Some(25)), ("1.8.9", Some(21)), ("1.20.6", Some(21)), ("1.19.2", Some(17)), ("1.21.11", Some(17)), ("1.211", Some(21))] {
            assert_eq!(Smooth.for_launch(version, java, 4096), Official, "{version} on Java {java:?}");
        }
        // Smooth needs a heap of at least 4 GB (the size it was measured at); a smaller one launches with Official.
        assert_eq!(crate::perfcore::SMOOTH_MIN_HEAP_MB, 4096);
        for (heap, expected) in [(4096, Smooth), (8192, Smooth), (4095, Official), (3072, Official), (2048, Official), (1024, Official)] {
            assert_eq!(Smooth.for_launch("1.21.11", Some(21), heap), expected, "{heap} MB");
            assert_eq!(Official.for_launch("1.21.11", Some(21), heap), Official, "{heap} MB");
        }
        assert_eq!(crate::perfcore::MemoryCleaner::from_setting(Some("smooth")), Smooth);
        assert_eq!(crate::perfcore::MemoryCleaner::from_setting(Some("official")), Official);
        assert_eq!(crate::perfcore::MemoryCleaner::from_setting(None), crate::perfcore::DEFAULT_MEMORY_CLEANER);
        assert_eq!(crate::perfcore::MemoryCleaner::from_setting(Some("zgc")), crate::perfcore::DEFAULT_MEMORY_CLEANER);
    }

    fn installed_with(version: Value, fabric: Option<Value>, logging_arg: Option<&str>) -> Installed {
        Installed {
            version,
            fabric,
            libraries: Vec::new(),
            client_jar: PathBuf::from("/game/versions/v/v.jar"),
            natives_dir: PathBuf::from("/game/versions/v/natives"),
            java: PathBuf::from("/runtimes/java"),
            logging_arg: logging_arg.map(str::to_owned),
            arch: std::env::consts::ARCH,
        }
    }

    #[test]
    fn the_game_is_named_minecraft_in_the_macos_dock() {
        assert_eq!(dock_name_arg("26.2", &[], true).as_deref(), Some("-Xdock:name=Minecraft* 26.2"));
        assert_eq!(dock_name_arg("26.2", &[], false), None, "Windows and Linux: unchanged");
        assert_eq!(dock_name_arg("1.8.9", &["-Xdock:name=Mine".into()], true), None, "the player's own name is kept");
    }

    /// With the legacy policy (Automatic Optimization off, or a version that runs on Java older than
    /// 25), a launch passes Java exactly what Flint 0.4.0 passed (its argument assembly is spelled
    /// out here, independent of perfcore). Compact headers add one flag after 0.4.0's G1 set and
    /// change nothing else.
    #[test]
    fn jvm_arguments_are_byte_identical_to_flint_0_4_0() {
        let vars: HashMap<&str, String> = HashMap::from([
            ("natives_directory", "/game/versions/v/natives".to_owned()),
            ("launcher_name", "flint".to_owned()),
            ("launcher_version", "0.4.0".to_owned()),
            ("classpath", "/lib/a.jar:/game/versions/v/v.jar".to_owned()),
        ]);
        let mac = mojang_os() == "osx";
        let windows = mojang_os() == "windows";
        let x86 = std::env::consts::ARCH == "x86";
        let os_specific = |args: &[&str], include: bool| -> Vec<String> { if include { args.iter().map(|a| a.to_string()).collect() } else { Vec::new() } };
        let flint_0_4_0_head = |memory: u64| -> Vec<String> {
            let mut head = vec![format!("-Xmx{memory}M"), "-Dminecraft.launcher.brand=flint".into()];
            head.extend(
                ["-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC", "-XX:G1NewSizePercent=20", "-XX:G1ReservePercent=20", "-XX:MaxGCPauseMillis=50", "-XX:G1HeapRegionSize=32M", "-XX:+ParallelRefProcEnabled", "-XX:+ExplicitGCInvokesConcurrent"]
                    .map(str::to_owned),
            );
            head
        };
        let os_rules = json!([
            { "rules": [{ "action": "allow", "os": { "name": "osx" } }], "value": ["-XstartOnFirstThread"] },
            { "rules": [{ "action": "allow", "os": { "name": "windows" } }], "value": "-XX:HeapDumpPath=MojangTricksIntelDriversForPerformance_javaw.exe_minecraft.exe.heapdump" },
            { "rules": [{ "action": "allow", "os": { "arch": "x86" } }], "value": "-Xss1M" }
        ]);
        let os_expected = |out: &mut Vec<String>| {
            out.extend(os_specific(&["-XstartOnFirstThread"], mac));
            out.extend(os_specific(&["-XX:HeapDumpPath=MojangTricksIntelDriversForPerformance_javaw.exe_minecraft.exe.heapdump"], windows));
            out.extend(os_specific(&["-Xss1M"], x86));
        };
        let fabric = json!({ "id": "fabric-loader-0.19.5-v", "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient", "arguments": { "jvm": ["-DFabricMcEmu= net.minecraft.client.main.Main "], "game": [] } });
        let logging = "-Dlog4j.configurationFile=/game/assets/log_configs/client-1.21.2.xml";
        let unbounded = HardwareInfo { memory_mb: Some(65536), logical_cpus: Some(16), performance_cores: Some(12), efficiency_cores: Some(4), arch: "aarch64".into(), os: "macos".into() };

        // 26.3: the version JSON recommends its own JVM settings, which Flint uses as the official launcher does.
        let mut jvm_26_3 = os_rules.as_array().unwrap().clone();
        jvm_26_3.extend(
            [
                "-XX:StackShadowPages=32",
                "--enable-native-access=ALL-UNNAMED",
                "--add-exports",
                "java.base/jdk.internal.misc=ALL-UNNAMED",
                "-Djava.library.path=${natives_directory}/java",
                "-Djna.tmpdir=${natives_directory}/jna",
                "-Dorg.lwjgl.system.SharedLibraryExtractPath=${natives_directory}/lwjgl",
                "-Dio.netty.native.workdir=${natives_directory}/netty",
                "-Dminecraft.launcher.brand=${launcher_name}",
                "-Dminecraft.launcher.version=${launcher_version}",
                "-cp",
                "${classpath}",
            ]
            .map(|a| json!(a)),
        );
        let v26_3 = json!({ "javaVersion": { "component": "java-runtime-epsilon", "majorVersion": 25 }, "arguments": {
            "default-user-jvm": [
                { "value": ["-Xms2G", "-Xmx4G", "-XX:+UseCompactObjectHeaders", "-XX:+AlwaysPreTouch", "-XX:+UseStringDeduplication"] },
                { "rules": [{ "action": "allow", "os": { "name": "osx" } }, { "action": "allow", "os": { "name": "linux" } }, { "action": "allow", "os": { "name": "windows", "versionRange": { "min": "10.0.17134" } } }], "value": ["-XX:+UseZGC"] },
                { "rules": [{ "action": "allow", "os": { "name": "windows", "versionRange": { "max": "10.0.17134" } } }], "value": ["-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC"] }
            ],
            "jvm": jvm_26_3,
            "game": []
        } });
        // Mojang's set: its heap ceiling left to Flint's memory setting, ZGC where its rules allow it (G1 on Windows before
        // 10.0.17134), whether Automatic Optimization is on or off.
        let modern = !windows || os_version().is_some_and(|v| version_cmp(v, "10.0.17134").is_ge());
        let old_windows = windows && os_version().is_some_and(|v| version_cmp(v, "10.0.17134").is_lt());
        let mojang = |memory: u64, extra: &[&str]| -> Vec<String> {
            let mut out = vec![format!("-Xmx{memory}M"), "-Dminecraft.launcher.brand=flint".into()];
            if memory >= 2048 {
                out.push("-Xms2G".into());
            }
            out.extend(["-XX:+UseCompactObjectHeaders", "-XX:+AlwaysPreTouch", "-XX:+UseStringDeduplication"].map(str::to_owned));
            let player_collector = !extra.is_empty();
            out.extend(os_specific(&["-XX:+UseZGC"], modern && !player_collector));
            out.extend(os_specific(&["-XX:+UnlockExperimentalVMOptions"], old_windows));
            out.extend(os_specific(&["-XX:+UseG1GC"], old_windows && !player_collector));
            out.extend(extra.iter().map(|a| a.to_string()));
            os_expected(&mut out);
            out.extend(
                [
                    "-XX:StackShadowPages=32",
                    "--enable-native-access=ALL-UNNAMED",
                    "--add-exports",
                    "java.base/jdk.internal.misc=ALL-UNNAMED",
                    "-Djava.library.path=/game/versions/v/natives/java",
                    "-Djna.tmpdir=/game/versions/v/natives/jna",
                    "-Dorg.lwjgl.system.SharedLibraryExtractPath=/game/versions/v/natives/lwjgl",
                    "-Dio.netty.native.workdir=/game/versions/v/natives/netty",
                    "-Dminecraft.launcher.brand=flint",
                    "-Dminecraft.launcher.version=0.4.0",
                    "-cp",
                    "/lib/a.jar:/game/versions/v/v.jar",
                    "-DFabricMcEmu= net.minecraft.client.main.Main ",
                    logging,
                ]
                .map(str::to_owned),
            );
            out
        };
        let installed = installed_with(v26_3, Some(fabric.clone()), Some(logging));
        for hardware in [unbounded.clone(), HardwareInfo::default()] {
            for automatic in [false, true] {
                let policy = crate::perfcore::choose_policy(automatic, &hardware, &installed.version);
                assert_eq!(jvm_args(&installed, policy, 4096, &[], &vars), mojang(4096, &[]), "26.3, automatic optimization {automatic}");
            }
        }
        let policy = crate::perfcore::choose_policy(true, &HardwareInfo::default(), &installed.version);
        assert_eq!(jvm_args(&installed, policy, 1536, &[], &vars), mojang(1536, &[]), "a 2 GB starting heap never exceeds a smaller ceiling");
        let shenandoah = ["-XX:+UseShenandoahGC".to_owned()];
        assert_eq!(jvm_args(&installed, policy, 4096, &shenandoah, &vars), mojang(4096, &["-XX:+UseShenandoahGC"]), "the player's collector replaces Mojang's");

        // 1.21.11: no recommendations in the version JSON; an old Windows-only pattern rule.
        let mut jvm_1_21 = os_rules.as_array().unwrap().clone();
        jvm_1_21.push(json!({ "rules": [{ "action": "allow", "os": { "name": "windows", "version": "^10\\." } }], "value": ["-Dos.name=Windows 10", "-Dos.version=10.0"] }));
        jvm_1_21.extend(
            [
                "-Djava.library.path=${natives_directory}",
                "-Djna.tmpdir=${natives_directory}",
                "-Dorg.lwjgl.system.SharedLibraryExtractPath=${natives_directory}",
                "-Dio.netty.native.workdir=${natives_directory}",
                "-Dminecraft.launcher.brand=${launcher_name}",
                "-Dminecraft.launcher.version=${launcher_version}",
                "-cp",
                "${classpath}",
            ]
            .map(|a| json!(a)),
        );
        let v1_21 = json!({ "javaVersion": { "component": "java-runtime-delta", "majorVersion": 21 }, "arguments": { "jvm": jvm_1_21, "game": [] } });
        let mut expected = flint_0_4_0_head(6144);
        os_expected(&mut expected);
        expected.extend(os_specific(&["-Dos.name=Windows 10", "-Dos.version=10.0"], windows));
        expected.extend(
            [
                "-Djava.library.path=/game/versions/v/natives",
                "-Djna.tmpdir=/game/versions/v/natives",
                "-Dorg.lwjgl.system.SharedLibraryExtractPath=/game/versions/v/natives",
                "-Dio.netty.native.workdir=/game/versions/v/natives",
                "-Dminecraft.launcher.brand=flint",
                "-Dminecraft.launcher.version=0.4.0",
                "-cp",
                "/lib/a.jar:/game/versions/v/v.jar",
                "-DFabricMcEmu= net.minecraft.client.main.Main ",
                logging,
            ]
            .map(str::to_owned),
        );
        let installed = installed_with(v1_21, Some(fabric), Some(logging));
        for automatic in [true, false] {
            let policy = crate::perfcore::choose_policy(automatic, &unbounded, &installed.version);
            assert_eq!(policy, JvmPolicy::Legacy, "Java 21 doesn't know the compact-headers flag");
            assert_eq!(jvm_args(&installed, policy, 6144, &[], &vars), expected, "1.21.11, automatic={automatic}");
        }

        // 1.8.9 (vanilla, no `arguments`): natives and classpath are passed directly.
        let installed = installed_with(
            json!({ "javaVersion": { "component": "jre-legacy", "majorVersion": 8 }, "minecraftArguments": "--username ${auth_player_name}" }),
            None,
            None,
        );
        let mut expected = flint_0_4_0_head(2048);
        expected.extend(["-Djava.library.path=/game/versions/v/natives", "-cp", "/lib/a.jar:/game/versions/v/v.jar"].map(str::to_owned));
        for automatic in [true, false] {
            let policy = crate::perfcore::choose_policy(automatic, &unbounded, &installed.version);
            assert_eq!(policy, JvmPolicy::Legacy);
            assert_eq!(jvm_args(&installed, policy, 2048, &[], &vars), expected, "1.8.9, automatic={automatic}");
        }

        // 1.8.9 with Fabric from Ornithe: the same, then the loader's own flags; its logging block is never used.
        let installed = installed_with(
            json!({ "javaVersion": { "component": "jre-legacy", "majorVersion": 8 }, "minecraftArguments": "--username ${auth_player_name}" }),
            Some(ornithe_189_profile()),
            None,
        );
        let mut expected = flint_0_4_0_head(2048);
        expected.extend(
            ["-Djava.library.path=/game/versions/v/natives", "-cp", "/lib/a.jar:/game/versions/v/v.jar", "-Dfabric.fixPackageAccess=true", "-Dfabric.gameVersion=1.8.9"]
                .map(str::to_owned),
        );
        for automatic in [true, false] {
            let policy = crate::perfcore::choose_policy(automatic, &unbounded, &installed.version);
            assert_eq!(policy, JvmPolicy::Legacy);
            assert_eq!(jvm_args(&installed, policy, 2048, &[], &vars), expected, "1.8.9 with Fabric, automatic={automatic}");
        }
    }

    /// Ornithe's Fabric profile for 1.8.9, as meta.ornithemc.net served it on 2026-10-26 (asm's hashes shortened to one library).
    fn ornithe_189_profile() -> Value {
        json!({
            "id": "fabric-loader-0.20.1-1.8.9-ornithe-gen2",
            "inheritsFrom": "1.8.9-vanilla",
            "type": "release",
            "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient",
            "arguments": { "jvm": ["-Dfabric.fixPackageAccess=true", "-Dfabric.gameVersion=1.8.9"], "game": [] },
            "libraries": [
                { "name": "org.ow2.asm:asm:9.10.1", "url": "https://maven.fabricmc.net/", "sha1": "ada2141c0cc52ee8f5c48cd5fa4ce0e794f22236", "size": 126151 },
                { "name": "net.fabricmc:sponge-mixin:0.17.5+mixin.0.8.7", "url": "https://maven.fabricmc.net/", "sha1": "0cef8519a91129d0c21fa03bb9378f0e8ca810e5", "size": 1551593 },
                { "name": "net.ornithemc:calamus-intermediary-gen2:1.8.9", "url": "https://maven.ornithemc.net/releases/" },
                { "name": "net.fabricmc:fabric-loader:0.20.1", "url": "https://maven.fabricmc.net/" }
            ],
            "logging": { "client": { "argument": "-Dlog4j.configurationFile=${path}", "file": { "id": "client-1.12.xml" } } }
        })
    }

    #[test]
    fn version_ranges_pick_exactly_one_collector() {
        let zgc = json!({ "action": "allow", "os": { "name": mojang_os(), "versionRange": { "min": "10.0.17134" } } });
        let g1 = json!({ "action": "allow", "os": { "name": mojang_os(), "versionRange": { "max": "10.0.17134" } } });
        for (version, want_zgc) in [("10.0.26300", true), ("10.0.17134", true), ("10.0.17133", false), ("6.1.7601", false)] {
            assert_eq!(rule_matches_on(&zgc, mojang_os(), Some(version), std::env::consts::ARCH), want_zgc, "{version}");
            assert_eq!(rule_matches_on(&g1, mojang_os(), Some(version), std::env::consts::ARCH), !want_zgc, "{version}: never both, never neither");
        }
        assert!(!rule_matches_on(&zgc, mojang_os(), None, std::env::consts::ARCH) && !rule_matches_on(&g1, mojang_os(), None, std::env::consts::ARCH), "an unknown system gets neither: Java's own default");
        assert!(version_cmp("10.0.9999", "10.0.17134").is_lt() && version_cmp("11", "10.0.26300").is_gt());
        assert_eq!(heap_mb("2G"), Some(2048));
        assert_eq!(heap_mb("512m"), Some(512));
        assert_eq!(heap_mb("nonsense"), None);
    }

    /// This computer's version as the rules see it: major.minor.build, three numbers, read without a child process.
    #[cfg(windows)]
    #[test]
    fn this_windows_version_is_three_numbers_the_rules_can_compare() {
        let version = os_version().expect("Windows reports its version");
        let parts: Vec<u32> = version.split('.').map(|p| p.parse().expect("a number")).collect();
        assert_eq!(parts.len(), 3, "{version}");
        assert!(version_cmp(version, "10.0.10240").is_ge(), "{version}");
        let zgc = json!({ "action": "allow", "os": { "name": "windows", "versionRange": { "min": "10.0.17134" } } });
        assert_eq!(rule_matches_on(&zgc, mojang_os(), Some(version), std::env::consts::ARCH), version_cmp(version, "10.0.17134").is_ge());
    }

    #[test]
    fn the_launch_java_is_flints_need_or_the_version_files() {
        let v1_8_9 = json!({ "javaVersion": { "component": "jre-legacy", "majorVersion": 8 } });
        assert_eq!(java_for(&v1_8_9, None), ("jre-legacy", Some(8), None), "vanilla 1.8.9");
        let v26_3 = json!({ "javaVersion": { "component": "java-runtime-epsilon", "majorVersion": 25 } });
        assert_eq!(java_for(&v26_3, None), ("java-runtime-epsilon", Some(25), None));
        assert_eq!(java_for(&json!({}), None), ("jre-legacy", None, None), "no javaVersion: Java 8, as Mojang's launcher");
        // As the official launcher: 1.21.x with Flint keeps its own Java 21. 1.8.9 with Flint's runtime needs Java 21: Mojang's
        // Java 21, and a custom Java must be 21 or newer.
        let v1_21_11 = json!({ "javaVersion": { "component": "java-runtime-delta", "majorVersion": 21 } });
        let fabric = |version: &str| -> crate::data::Profile { serde_json::from_value(json!({ "id": "p", "name": "P", "gameVersion": version, "loader": "fabric" })).unwrap() };
        assert_eq!(java_for(&v1_21_11, crate::runtime::java_override(true, &fabric("1.21.11"))), ("java-runtime-delta", Some(21), None));
        assert_eq!(java_for(&v1_8_9, crate::runtime::java_override(true, &fabric("1.8.9"))), ("java-runtime-delta", Some(21), Some("java-runtime-delta")));
        let profile: crate::data::Profile =
            serde_json::from_value(json!({ "id": "p", "name": "P", "gameVersion": "1.8.9", "loader": "fabric" })).unwrap();
        assert_eq!(java_for(&v1_8_9, crate::runtime::java_override(false, &profile)), ("jre-legacy", Some(8), None));
    }

    #[test]
    fn fabric_for_1_8_9_comes_from_ornithe() {
        let ornithe = LoaderSource::for_game("1.8.9");
        assert_eq!(ornithe, LoaderSource::Ornithe);
        assert_eq!(ornithe.loaders_url("1.8.9"), "https://meta.ornithemc.net/v3/versions/fabric-loader/1.8.9");
        assert_eq!(ornithe.profile_url("1.8.9", "0.20.1"), "https://meta.ornithemc.net/v3/versions/fabric-loader/1.8.9/0.20.1/profile/json");
        assert_eq!(ornithe.profile_dir("1.8.9", "0.20.1"), "fabric-loader-0.20.1-1.8.9-ornithe-gen2", "the profile's own id");
        for game in ["26.3", "26.1.2", "1.21.11", "1.21.10", "1.21.1", "1.19.2", "1.19"] {
            let fabric = LoaderSource::for_game(game);
            assert_eq!(fabric, LoaderSource::Fabric, "{game}");
            assert_eq!(fabric.loaders_url(game), format!("https://meta.fabricmc.net/v2/versions/loader/{game}"));
            assert_eq!(fabric.profile_url(game, "0.19.5"), format!("https://meta.fabricmc.net/v2/versions/loader/{game}/0.19.5/profile/json"));
            assert_eq!(fabric.profile_dir(game, "0.19.5"), format!("fabric-loader-0.19.5-{game}"), "unchanged from earlier versions");
        }
        // Every library of Ornithe's profile downloads from an allowed host.
        for (_, url) in libraries_missing_sha1(&json!({ "libraries": ornithe_189_profile()["libraries"].as_array().unwrap().iter().map(|l| json!({ "name": l["name"], "url": l["url"] })).collect::<Vec<_>>() }), "https://maven.fabricmc.net/").unwrap() {
            assert!(check_host(&url).is_ok(), "{url}");
        }
    }

    #[test]
    fn a_loader_profile_must_build_on_the_version_asked_for() {
        let profile = ornithe_189_profile();
        assert!(LoaderSource::Ornithe.check_inherits(&profile, "1.8.9").is_ok(), "Ornithe's name for vanilla 1.8.9");
        assert!(LoaderSource::Ornithe.check_inherits(&json!({ "inheritsFrom": "1.8.9" }), "1.8.9").is_ok());
        assert!(LoaderSource::Ornithe.check_inherits(&json!({ "inheritsFrom": "1.8.8-vanilla" }), "1.8.9").is_err());
        assert!(LoaderSource::Ornithe.check_inherits(&json!({ "inheritsFrom": "1.8.9-gen1" }), "1.8.9").is_err());
        assert!(LoaderSource::Ornithe.check_inherits(&json!({}), "1.8.9").is_err());
        assert!(LoaderSource::Fabric.check_inherits(&json!({ "inheritsFrom": "26.3" }), "26.3").is_ok());
        assert!(LoaderSource::Fabric.check_inherits(&json!({ "inheritsFrom": "26.3-vanilla" }), "26.3").is_err(), "only Ornithe names vanilla that way");
        assert!(LoaderSource::Fabric.check_inherits(&json!({ "inheritsFrom": "26.2" }), "26.3").is_err());
    }

    #[test]
    fn ornithes_library_upgrades_take_the_place_of_mojangs_log4j() {
        assert_eq!(LoaderSource::Ornithe.library_upgrades_url("1.8.9").as_deref(), Some("https://meta.ornithemc.net/v3/versions/libraries/1.8.9"));
        assert!(LoaderSource::Fabric.library_upgrades_url("26.3").is_none(), "official Fabric has none");
        let mut profile = ornithe_189_profile();
        let before = profile["libraries"].as_array().unwrap().len();
        let upgrades = json!([
            { "name": "org.apache.logging.log4j:log4j-api:2.19.0", "url": "https://libraries.minecraft.net/" },
            { "name": "org.apache.logging.log4j:log4j-core:2.19.0" },
            { "name": "org.lwjgl.lwjgl:lwjgl:2.9.4+legacyfabric.9", "url": "https://maven.legacyfabric.net/" },
            { "name": "org.ow2.asm:asm:9.0", "url": "https://maven.fabricmc.net/" },
        ]);
        assert_eq!(add_library_upgrades(&mut profile, &upgrades).unwrap(), 2, "log4j's two; LWJGL stays Mojang's, asm the profile's own");
        let libraries = profile["libraries"].as_array().unwrap();
        assert_eq!(libraries.len(), before + 2);
        let names: Vec<&str> = libraries.iter().filter_map(|l| l["name"].as_str()).collect();
        assert!(names.contains(&"org.apache.logging.log4j:log4j-api:2.19.0"));
        assert!(names.contains(&"org.apache.logging.log4j:log4j-core:2.19.0"));
        assert!(!names.iter().any(|n| n.starts_with("org.lwjgl")));
        // The launch takes a profile library in place of Mojang's with the same key: 2.0-beta9 gives way.
        assert_eq!(library_key("org.apache.logging.log4j:log4j-api:2.19.0"), library_key("org.apache.logging.log4j:log4j-api:2.0-beta9"));
        assert_eq!(libraries.last().unwrap()["url"], "https://libraries.minecraft.net/", "Mojang's maven when the upgrade names none");
        assert_eq!(profile[LIBRARY_UPGRADES_APPLIED], true, "kept profiles from before are fetched again");
        // Anything off: refused.
        let mut other = ornithe_189_profile();
        assert!(add_library_upgrades(&mut other, &json!([{ "name": "org.apache.logging.log4j:log4j-api:2.19.0", "url": "https://evil.example/" }])).is_err());
        assert!(add_library_upgrades(&mut other, &json!([{ "name": "not a maven name" }])).is_err());
        assert!(add_library_upgrades(&mut other, &json!({ "libraries": [] })).is_err());
    }

    #[test]
    fn libraries_without_a_hash_get_their_mavens_published_one() {
        let missing = libraries_missing_sha1(&ornithe_189_profile(), "https://maven.fabricmc.net/").unwrap();
        assert_eq!(
            missing,
            vec![
                (2, "https://maven.ornithemc.net/releases/net/ornithemc/calamus-intermediary-gen2/1.8.9/calamus-intermediary-gen2-1.8.9.jar".to_owned()),
                (3, "https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.20.1/fabric-loader-0.20.1.jar".to_owned()),
            ]
        );
        // A library listing a malformed hash is checked against the maven's instead.
        let odd = json!({ "libraries": [{ "name": "a:b:1", "url": "https://maven.fabricmc.net/", "sha1": "nope" }] });
        assert_eq!(libraries_missing_sha1(&odd, "https://maven.fabricmc.net/").unwrap().len(), 1);
        assert!(libraries_missing_sha1(&json!({ "libraries": [{ "name": "broken" }] }), "https://maven.fabricmc.net/").is_err());

        assert_eq!(parse_maven_sha1("0ba81322efe0c8515a4ab246dae65a5c59c20742").as_deref(), Some("0ba81322efe0c8515a4ab246dae65a5c59c20742"));
        assert_eq!(parse_maven_sha1("0BA81322EFE0C8515A4AB246DAE65A5C59C20742  x.jar\n").as_deref(), Some("0ba81322efe0c8515a4ab246dae65a5c59c20742"));
        assert!(parse_maven_sha1("").is_none());
        assert!(parse_maven_sha1("<html>Not found</html>").is_none());
        assert!(parse_maven_sha1("0ba81322efe0c8515a4ab246dae65a5c59c2074").is_none(), "39 digits");
        assert!(parse_maven_sha1("0ba81322efe0c8515a4ab246dae65a5c59c2074z").is_none());
    }

    #[tokio::test]
    async fn recording_a_session_updates_only_that_profile() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let one = crate::data::Profile { id: "aaaaaaaaaaaa".into(), name: "One".into(), game_version: "26.3".into(), loader: "fabric".into(), ..Default::default() };
        let two = crate::data::Profile { id: "bbbbbbbbbbbb".into(), name: "Two".into(), ..one.clone() };
        crate::data::save_profiles(&state, &crate::data::ProfilesFile { selected: Some(one.id.clone()), profiles: vec![one.clone(), two.clone()] }).unwrap();
        update_profile(&state, &one.id, |p| p.last_played = Some(1_791_917_449)).await.unwrap();
        let saved = crate::data::load_profiles(&state);
        assert_eq!(saved.profiles[0].last_played, Some(1_791_917_449));
        assert_eq!(saved.profiles[1].last_played, None, "other profiles keep their own history");
    }

    #[test]
    fn downloaded_jars_are_remembered_as_verified() {
        let dir = TestDir::new();
        let jar = dir.0.join("lib.jar");
        std::fs::write(&jar, b"flint").unwrap();
        let sha1 = sha1_file(&jar).unwrap();
        let cache = dir.0.join("verified.json");
        remember_verified(&cache, &[(jar.clone(), sha1.clone())]);
        let mut verified: VerifiedFiles = read_json(&cache);
        let item = Download { url: String::new(), path: jar.clone(), sha1: Some(sha1), size: Some(5), executable: false, packed: None };
        // Trusted: the remembered stamp matches, so the file isn't hashed again.
        assert!(!needs_download(&item, true, &mut verified, true));
        assert_eq!(verified.len(), 1);
        // A changed file no longer matches its stamp and is checked (and found wrong). Its time is set apart: a fast disk
        // can write both versions within one tick of the clock.
        let before = std::fs::metadata(&jar).unwrap().modified().unwrap();
        std::fs::write(&jar, b"other").unwrap();
        std::fs::File::options().write(true).open(&jar).unwrap().set_modified(before + std::time::Duration::from_secs(2)).unwrap();
        assert!(needs_download(&item, true, &mut verified, true));
    }
}

#[cfg(test)]
mod launch_env_tests {
    use super::*;

    #[test]
    fn java_options_from_the_environment_never_reach_the_game() {
        let mut command = tokio::process::Command::new("java");
        command.env("_JAVA_OPTIONS", "-Xmx256m");
        prepare_java_env(&mut command);
        let removed: Vec<_> = command.as_std().get_envs().filter(|(_, v)| v.is_none()).map(|(k, _)| k.to_string_lossy().into_owned()).collect();
        for name in JAVA_ENV_OPTIONS {
            assert!(removed.iter().any(|r| r == name), "{name} removed");
        }
    }

    fn vars(list: &[(&str, &str)]) -> Vec<(String, String)> {
        list.iter().map(|(k, v)| ((*k).to_owned(), (*v).to_owned())).collect()
    }

    /// The child's environment when it starts from `vars` (the launcher's): what the command sets over what it inherits.
    fn child_env(command: &tokio::process::Command, vars: &[(String, String)]) -> Vec<(String, String)> {
        let mut env: Vec<(String, String)> = vars.to_vec();
        for (key, value) in command.as_std().get_envs() {
            let key = key.to_string_lossy().into_owned();
            env.retain(|(k, _)| *k != key);
            if let Some(value) = value {
                env.push((key, value.to_string_lossy().into_owned()));
            }
        }
        env
    }

    fn get<'a>(env: &'a [(String, String)], key: &str) -> Option<&'a str> {
        env.iter().find(|(k, _)| k == key).map(|(_, v)| v.as_str())
    }

    #[test]
    fn the_game_never_inherits_the_appimage_libraries() {
        let launcher = vars(&[
            ("APPDIR", "/tmp/.mount_FlintXy"),
            ("APPIMAGE", "/home/p/Flint.AppImage"),
            ("ARGV0", "Flint.AppImage"),
            ("OWD", "/home/p"),
            ("LD_LIBRARY_PATH", "/tmp/.mount_FlintXy/usr/lib:/tmp/.mount_FlintXy/usr/lib/x86_64-linux-gnu:/opt/own/lib"),
            ("PATH", "/tmp/.mount_FlintXy/usr/bin:/usr/local/bin:/usr/bin"),
            ("GDK_PIXBUF_MODULE_FILE", "/tmp/.mount_FlintXy/usr/lib/gdk-pixbuf-2.0/loaders.cache"),
            ("HOME", "/home/p"),
            ("DISPLAY", ":0"),
            ("LANG", "en_US.UTF-8"),
            ("DRI_PRIME", "1"),
            ("_JAVA_OPTIONS", "-Xmx256m"),
        ]);
        let mut command = tokio::process::Command::new("java");
        start_from_host_env(&mut command, launcher.clone());
        // What the launch adds afterwards stays (attestation, the game link, GPU offload); Java options still go.
        command.env("FLINT_ATTEST_DIR", "/x").env("__NV_PRIME_RENDER_OFFLOAD", "1");
        prepare_java_env(&mut command);
        let env = child_env(&command, &launcher);
        for gone in ["APPDIR", "APPIMAGE", "ARGV0", "OWD", "GDK_PIXBUF_MODULE_FILE", "_JAVA_OPTIONS"] {
            assert_eq!(get(&env, gone), None, "{gone}");
        }
        assert_eq!(get(&env, "LD_LIBRARY_PATH"), Some("/opt/own/lib"), "the player's own library folder stays");
        assert_eq!(get(&env, "PATH"), Some("/usr/local/bin:/usr/bin"));
        assert!(env.iter().all(|(_, v)| !v.contains("/tmp/.mount_FlintXy")), "{env:?}");
        for (key, value) in [("HOME", "/home/p"), ("DISPLAY", ":0"), ("LANG", "en_US.UTF-8"), ("DRI_PRIME", "1"), ("FLINT_ATTEST_DIR", "/x"), ("__NV_PRIME_RENDER_OFFLOAD", "1")] {
            assert_eq!(get(&env, key), Some(value), "{key}");
        }
        assert_eq!(get(&env, "LC_ALL"), None, "a UTF-8 locale is left alone");
    }

    #[test]
    fn the_appimage_saved_originals_come_back() {
        let launcher = vars(&[
            ("APPDIR", "/tmp/.mount_FlintXy"),
            ("LD_LIBRARY_PATH", "/tmp/.mount_FlintXy/usr/lib"),
            ("APPIMAGE_ORIGINAL_LD_LIBRARY_PATH", "/opt/cuda/lib64"),
            ("LANG", "C.UTF-8"),
        ]);
        let mut command = tokio::process::Command::new("java");
        start_from_host_env(&mut command, launcher.clone());
        let env = child_env(&command, &launcher);
        assert_eq!(get(&env, "LD_LIBRARY_PATH"), Some("/opt/cuda/lib64"));
        assert_eq!(get(&env, "APPIMAGE_ORIGINAL_LD_LIBRARY_PATH"), None);
        // Only the AppImage's own library folder: nothing is left.
        let launcher = vars(&[("APPDIR", "/tmp/.mount_FlintXy"), ("LD_LIBRARY_PATH", "/tmp/.mount_FlintXy/usr/lib"), ("LANG", "C.UTF-8")]);
        let mut command = tokio::process::Command::new("java");
        start_from_host_env(&mut command, launcher.clone());
        assert_eq!(get(&child_env(&command, &launcher), "LD_LIBRARY_PATH"), None);
    }

    #[test]
    fn outside_an_appimage_the_environment_is_unchanged() {
        let launcher = vars(&[("LD_LIBRARY_PATH", "/opt/own/lib"), ("PATH", "/usr/bin"), ("LANG", "de_DE.utf8")]);
        let mut command = tokio::process::Command::new("java");
        start_from_host_env(&mut command, launcher);
        assert_eq!(command.as_std().get_envs().count(), 0, "nothing set or removed");
    }

    #[test]
    fn a_utf8_locale_is_added_only_when_none_is_set() {
        let locale = |list: &[(&str, &str)]| {
            let launcher = vars(list);
            let mut command = tokio::process::Command::new("java");
            start_from_host_env(&mut command, launcher.clone());
            get(&child_env(&command, &launcher), "LC_ALL").map(str::to_owned)
        };
        assert_eq!(locale(&[]), Some("C.UTF-8".into()), "no locale at all");
        assert_eq!(locale(&[("LANG", "C")]), Some("C.UTF-8".into()));
        assert_eq!(locale(&[("LANG", "fr_FR.ISO-8859-1")]), Some("C.UTF-8".into()));
        assert_eq!(locale(&[("LANG", "fr_FR.UTF-8")]), None);
        assert_eq!(locale(&[("LANG", "C"), ("LC_CTYPE", "en_GB.utf8")]), None);
        assert_eq!(locale(&[("LANG", "en_US.UTF-8"), ("LC_ALL", "POSIX")]), Some("C.UTF-8".into()), "LC_ALL wins over LANG");
        assert_eq!(locale(&[("LC_ALL", "en_US.UTF-8")]), Some("en_US.UTF-8".into()), "kept as it is");
    }

    #[test]
    fn native_crash_files_go_to_crash_reports_unless_the_player_chose_a_place() {
        let dir = Path::new("profiles").join("p");
        let arg = error_file_arg(&dir, &[]).unwrap();
        assert!(arg.starts_with("-XX:ErrorFile=") && arg.ends_with("hs_err_pid%p.log") && arg.contains("crash-reports"), "{arg}");
        assert_eq!(error_file_arg(&dir, &["-XX:ErrorFile=C:/x.log".to_owned()]), None);
    }

    #[cfg(windows)]
    #[test]
    fn the_game_starts_above_normal_without_a_console() {
        assert_eq!(GAME_FLAGS & 0x0800_0000, 0x0800_0000, "CREATE_NO_WINDOW");
        assert_eq!(GAME_FLAGS & 0x0000_8000, 0x0000_8000, "ABOVE_NORMAL_PRIORITY_CLASS");
        assert_eq!(GAME_FLAGS & (0x80 | 0x100 | 0x40 | 0x4000), 0, "never High, Realtime, Idle or Below Normal");
    }
}
