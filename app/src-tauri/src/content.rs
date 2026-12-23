use crate::core::*;
use crate::data::{find_profile, Profile, SUPPORTED_VERSIONS};
use crate::jobs::{self, download_verified, Expected, Fetch};
use crate::curseforge;
use crate::modrinth::*;
use base64::engine::general_purpose::STANDARD;
use base64::Engine;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sha2::{Digest, Sha512};
use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use tauri::{AppHandle, Manager, State};

pub mod ingame;
pub mod livepacks;
pub mod packfeatures;
pub mod updates;

pub const MODRINTH_CDN: &[&str] = &["cdn.modrinth.com"];
/// The hosts a modpack's downloads may come from: the ones Modrinth itself allows in a .mrpack (its CDN, GitHub and
/// GitLab). Used by .mrpack installs and by .flintpack format 2. GitHub's release downloads redirect to
/// objects.githubusercontent.com / release-assets.githubusercontent.com, which the download client's redirect check
/// allows (`core::DOWNLOAD_REDIRECT_HOSTS`); every file is still checked against its SHA-512.
pub const PACK_HOSTS: &[&str] = &["cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com"];

/// Flint's default performance set: established, open-source, client-side Fabric mods. Each is
/// installed only if Modrinth has a build for the profile's Minecraft version.
pub const PERFORMANCE_SET: [(&str, &str); 6] = [
    ("sodium", "Faster chunk rendering"),
    ("lithium", "Lighter game logic"),
    ("ferrite-core", "Lower memory use"),
    ("immediatelyfast", "Faster HUD and text rendering"),
    ("entityculling", "Skips drawing hidden entities"),
    ("dynamic-fps", "Throttles the game while it's in the background"),
];
/// Flint's performance set for Minecraft 1.8.9, which runs Fabric from Ornithe: Ornithe builds only (`modrinth::loaders_on`;
/// Sodium and the rest have none), from Modrinth's CDN like the other lines' (FlintQA release-105/perf-189.md has the research,
/// licences and measurements):
/// - Ksyxis: no spawn-area preload, so a world opens sooner (MIT);
/// - Dynamic FPS (its 1.8.9 port, the same mod and settings file as the other lines'): throttles a game in the background (MIT).
///
/// Where the Argentum renderer runs (Windows) the set also has it: `PERFORMANCE_SET_189_ARGENTUM`. Left out: Cera (see
/// `ENHANCED_RENDERING_189`); Sarcio (memory fixes, a Java 25 class file) showed no FPS gain on 1.8.9 (QA 11-16: +3 % turning,
/// -15 % with 289 mobs; perf189 12-05, Sarcio 1.2.0 with Argentum: -30 % to +20 % by scene); Starlight has no Ornithe build;
/// Async Logger replaces the log4j setup Flint rewrites for Instant Swap's standby game; Windows Priority Boost raises the
/// game's scheduling class against Flint's own choice (GPU priority for smooth screen sharing, the standby game stepping back).
/// A player who adds a Java 25 mod still gets Java 25 for it (`runtime::java_for_mods`).
pub const PERFORMANCE_SET_189: [(&str, &str); 2] = [
    ("ksyxis", "Opens worlds sooner"),
    ("legacydynamicfps", "Throttles the game while it's in the background"),
];
/// The Argentum renderer for Minecraft 1.8.9 ("Enhanced rendering" in code): in a new 1.8.9 profile's performance set where it
/// runs (`PERFORMANCE_SET_189_ARGENTUM`), and a per-profile switch the player can turn off or on:
/// Ornithe builds from Modrinth's CDN, never bundled (Argentum is All Rights Reserved), with what they need from Modrinth's
/// dependency data (Ornithe Standard Libraries; `with_osl` adds it for any jar that needs its modules):
/// - Pylon (LGPL-3.0): LWJGL 3 and SDL 3 under Minecraft's LWJGL 2 `Display`/`Keyboard`/`Mouse`. Modrinth lists it as optional
///   for Argentum, but Argentum refuses to start on LWJGL 2 ("Argentum requires LWJGL 3; install Pylon"), so it comes with it;
/// - Argentum (rdh, the Celeritas renderer core: Sodium-class chunk rendering, entity/particle culling, batched GUI and text):
///   QA 11-20, VD 32 fly-through 135-199 FPS -> 2429-4223 FPS.
///
/// Cera (OptiFine resource-pack features) is not in the set (it isn't Argentum, and its OptiFine capes would sit beside Flint's
/// cosmetics); a player who adds it still has it taken out with Argentum (it needs Argentum to load).
/// They are built for Java 25, so the launch is raised to Mojang's own Java 25 runtime (`java-runtime-epsilon`, the official
/// launcher's runtime for 26.x) by `runtime::java_for_mods`; off, 1.8.9 keeps Mojang's Java 21 and its LWJGL 2 window exactly as
/// before. Flint's 1.8.9 window code (Borderless fullscreen, Instant Swap's hidden standby window) has an SDL path for Pylon
/// (game-runtime `Pylon189`). QA 11-26: Flint's 1.8.9 runtime needs no change for Argentum 1.0.2 (every hook still applies).
pub const ENHANCED_RENDERING_189: [(&str, &str); 2] = [
    ("pylon", "Argentum renderer: LWJGL 3 for 1.8.9"),
    ("argentum", "Argentum renderer: Sodium-class rendering"),
];
/// The mod ids the Argentum renderer takes out when it's turned off (fabric.mod.json ids, read from the real jars): its set,
/// and Cera, which can't load without Argentum.
const ENHANCED_IDS: [&str; 3] = ["pylon", "argentum", "cera"];

/// Whether a profile can have Enhanced rendering: a Fabric (Ornithe) 1.8.9 profile, on Windows. Pylon's SDL window and Java 25
/// on 1.8.9 were only run on Windows (QA 11-26: install, launch, Borderless, Restart now); macOS and Linux get no switch until
/// they have been run there (owner: never show a switch that wasn't run).
pub fn enhanced_available(profile: &Profile) -> bool {
    ENHANCED_PLATFORM && takes_mods(profile) && crate::ornithe::on_ornithe(&profile.game_version)
}

/// The platforms the Argentum renderer was run on (see `enhanced_available`).
const ENHANCED_PLATFORM: bool = cfg!(windows);

/// Whether Enhanced rendering is on: Pylon and Argentum are in the profile's mods folder (turned on), whoever put them there.
fn enhanced_on(mod_ids: &HashSet<String>) -> bool {
    mod_ids.contains("pylon") && mod_ids.contains("argentum")
}

/// The mod ids of the jars in a 1.8.9 profile's mods folder, whatever Minecraft range they declare: Pylon is one jar for every
/// old version (`depends.minecraft` `<1.13.0-alpha.17.43.a`), which `perfcore::mod_ids_for` (an exact `1.8.9` only) would miss,
/// so the switch read Off with Argentum and Pylon installed and turning it on again fetched Pylon twice. Every jar here went in
/// through the Ornithe check (`ornithe::check_jar`) or was put there by the player for this profile.
fn enhanced_present(mods: &[crate::perfcore::ModJar]) -> HashSet<String> {
    mods.iter().flat_map(crate::perfcore::ModJar::ids).map(str::to_owned).collect()
}

/// The profile's Enhanced rendering (1.8.9): `{ available, on }`.
#[tauri::command]
pub async fn enhanced_rendering(app: AppHandle, profile_id: String) -> CmdResult<Value> {
    crate::data::blocking(&app, move |state| {
        let profile = find_profile(state, &profile_id)?;
        if !enhanced_available(&profile) {
            return Ok(json!({ "available": false, "on": false }));
        }
        let mods = crate::perfcore::scan_mods(&state.paths.profile_dir(&profile_id).join("mods"));
        Ok(json!({ "available": true, "on": enhanced_on(&enhanced_present(&mods)) }))
    })
    .await?
}

/// Turns Enhanced rendering on (installs `ENHANCED_RENDERING_189` with its dependencies, as a job whose id is returned) or off
/// (takes its mods out, whether Flint or the player put them there; libraries other mods may use stay). Mods change at the
/// game's next start, so not while the profile's game runs.
#[tauri::command]
pub async fn set_enhanced_rendering(app: AppHandle, state: State<'_, AppState>, profile_id: String, on: bool) -> CmdResult<Option<String>> {
    let profile = find_profile(&state, &profile_id)?;
    if !enhanced_available(&profile) {
        return Err("The Argentum renderer is for Minecraft 1.8.9 profiles.".into());
    }
    if livepacks::running(&state, &profile_id) {
        return Err("Close the game first: the Argentum renderer changes the game's mods.".into());
    }
    let mods_dir = state.paths.profile_dir(&profile_id).join("mods");
    if !on {
        let _guard = state.file_lock.lock().await;
        let jars = crate::perfcore::scan_mods(&mods_dir);
        let items: Vec<ContentRef> = jars
            .iter()
            .filter(|j| j.ids().any(|id| ENHANCED_IDS.contains(&id)))
            .map(|j| ContentRef { kind: "mod".into(), file_name: j.file.clone(), world: None })
            .collect();
        remove_items(&state, &profile_id, &items)?;
        return Ok(None);
    }
    let present = enhanced_present(&crate::perfcore::scan_mods(&mods_dir));
    let projects = futures_util::future::join_all(ENHANCED_RENDERING_189.iter().map(|(slug, _)| project(&state, slug))).await;
    let mut roots = Vec::new();
    for ((slug, reason), found) in ENHANCED_RENDERING_189.iter().zip(projects) {
        if present.contains(*slug) {
            continue;
        }
        let p = found.map_err(|e| format!("Couldn't reach Modrinth for the Argentum renderer: {e}"))?;
        roots.push(Pending { project: p, kind: "mod".into(), version_id: None, source: "flint".into(), reason: Some(reason.to_string()), required: true, required_by: None });
    }
    if roots.is_empty() {
        return Ok(None);
    }
    let plan = resolve(&state, &profile, Some(&profile_id), roots).await?;
    let all = plan["items"].as_array().map(Vec::as_slice).unwrap_or_default();
    let missing: Vec<&str> = all.iter().filter(|i| i["source"] == "flint" && i["status"] != "ok").filter_map(|i| i["title"].as_str()).collect();
    if !missing.is_empty() {
        return Err(format!("Modrinth has no build of {} for this profile's Minecraft right now.", mod_names(&missing.iter().map(|s| s.to_string()).collect::<Vec<_>>())));
    }
    let items: Vec<InstallItem> = all
        .iter()
        .filter(|i| i["status"] == "ok" && i["source"] != "optional" && i["versionId"].is_string())
        .filter_map(|i| {
            Some(InstallItem {
                version_id: i["versionId"].as_str()?.to_owned(),
                kind: Some("mod".into()),
                source: if i["source"] == "flint" { "flint".into() } else { "dependency".into() },
                reason: i["reason"].as_str().map(str::to_owned),
            })
        })
        .collect();
    let (id, _) = state.jobs.create(&app, "install", Some(&profile.id), "Argentum renderer", items.len());
    jobs::spawn(&app, id.clone(), move |app, job| async move {
        let state = app.state::<AppState>();
        install_batch(&app, &state, &job, &profile_id, items, None, false).await
    });
    Ok(Some(id))
}

/// Minecraft 1.8.9's performance set where the Argentum renderer runs (`ENHANCED_PLATFORM`): `PERFORMANCE_SET_189` plus
/// Argentum and Pylon (`ENHANCED_RENDERING_189`), so a new 1.8.9 profile starts with the renderer on (FlintQA perf189, 12-05:
/// view distance 8 and 12, standing, turning and with the Right Shift menu open). The Argentum renderer switch still turns it
/// off per profile; a profile made before keeps what it has.
pub const PERFORMANCE_SET_189_ARGENTUM: [(&str, &str); 4] = [PERFORMANCE_SET_189[0], PERFORMANCE_SET_189[1], ENHANCED_RENDERING_189[0], ENHANCED_RENDERING_189[1]];

/// The performance set for a Minecraft version: 1.8.9's own (with the Argentum renderer where it runs, else
/// `PERFORMANCE_SET_189`), else `PERFORMANCE_SET`.
pub fn performance_set(game_version: &str) -> &'static [(&'static str, &'static str)] {
    if crate::ornithe::on_ornithe(game_version) {
        if ENHANCED_PLATFORM {
            &PERFORMANCE_SET_189_ARGENTUM
        } else {
            &PERFORMANCE_SET_189
        }
    } else {
        &PERFORMANCE_SET
    }
}

/// The mod ids the performance set's projects declare in their fabric.mod.json, as read from the
/// real jars. A jar already in the mods folder with one of these ids is that project, whatever its
/// file is called. Fabric API (a dependency) isn't here: one the player added may be too old for
/// the set, and with a second copy Fabric simply loads the newer one.
const PERFORMANCE_MOD_IDS: [(&str, &[&str]); 10] = [
    ("sodium", &["sodium"]),
    ("lithium", &["lithium"]),
    ("ferrite-core", &["ferritecore"]),
    ("immediatelyfast", &["immediatelyfast"]),
    ("entityculling", &["entityculling"]),
    ("dynamic-fps", &["dynamic_fps"]),
    ("ksyxis", &["ksyxis"]),
    ("legacydynamicfps", &["dynamic_fps"]),
    ("pylon", &["pylon"]),
    ("argentum", &["argentum"]),
];
/// Performance-set mods left out on a Minecraft version whose builds Modrinth lists for it but which crash the game there at
/// start (their own mixins find nothing to change), checked in the game. ImmediatelyFast's builds for 1.19 to 1.19.2 change
/// the font manager's `Font(Function, boolean)` call, which 1.19.1 added: on 1.19 (1.19.0) Minecraft crashed at start with
/// them even without Flint ("Critical injection failure ... overrideFontStorage", QA 11-12). The rest of the set still goes in.
const PERFORMANCE_SKIPS: [(&str, &str); 1] = [("immediatelyfast", "1.19")];

/// Whether the performance set leaves `slug` out on Minecraft `game_version` (PERFORMANCE_SKIPS).
fn performance_skipped(slug: &str, game_version: &str) -> bool {
    PERFORMANCE_SKIPS.iter().any(|(s, v)| *s == slug && *v == game_version)
}

const IRIS: &str = "YL57xq9U";
/// Libraries a mod's exact-build requirement doesn't hold to: Fabric API keeps working for mods built against an older
/// build of it on the same Minecraft, so it comes in its newest build for the profile. (Entity Culling 1.6.1 for 1.19.2
/// names Fabric API 0.76.0; held to it, a fresh profile showed Fabric API as outdated right after install.)
const NEWEST_LIBRARIES: &[&str] = &["P7dR8mSH"];

/// The exact build a dependency on `project` asks for (`version_id`), if the resolver holds to it (`NEWEST_LIBRARIES` it doesn't).
fn held_pin<'a>(project: &str, version_id: Option<&'a str>) -> Option<&'a str> {
    version_id.filter(|_| !NEWEST_LIBRARIES.contains(&project))
}
const DISABLED: &str = ".disabled";
/// Where an install moves a same-named jar that Flint didn't put there, inside `mods`. Fabric only
/// loads jars at the top of `mods` (and skips hidden names), so a jar kept here is inert.
const REPLACED: &str = ".flint-replaced";

fn default_kind() -> String {
    "mod".into()
}

/// One piece of content Flint installed into a profile. Stored per profile in `flint-content.json`.
#[derive(Serialize, Deserialize, Clone, Default, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ContentEntry {
    #[serde(default = "default_kind")]
    pub kind: String,
    pub project_id: String,
    pub version_id: String,
    #[serde(default)]
    pub slug: String,
    pub title: String,
    #[serde(default)]
    pub author: Option<String>,
    #[serde(default)]
    pub version_number: String,
    pub file_name: String,
    #[serde(default)]
    pub sha512: String,
    /// CurseForge's published SHA-1 for content from CurseForge (`project_id` `cf:<modId>`), which publishes no SHA-512.
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub sha1: String,
    #[serde(default)]
    pub size: u64,
    #[serde(default)]
    pub source: String,
    #[serde(default)]
    pub reason: Option<String>,
    #[serde(default)]
    pub icon_url: Option<String>,
    #[serde(default)]
    pub installed_at: u64,
    #[serde(default)]
    pub world: Option<String>,
    #[serde(default)]
    pub requires: Vec<String>,
    #[serde(default)]
    pub previous: Option<Box<ContentEntry>>,
    /// The player keeps this version: Update all leaves it unticked, and it changes only when they pick it.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub pinned: bool,
}

fn manifest_path(state: &AppState, id: &str) -> PathBuf {
    state.paths.profile_dir(id).join("flint-content.json")
}

/// Reads the profile's content manifest, migrating the older mods-only manifest on first use.
pub fn load(state: &AppState, id: &str) -> Vec<ContentEntry> {
    let path = manifest_path(state, id);
    let entries: Vec<ContentEntry> = if path.exists() { read_json(&path) } else { read_json(&state.paths.profile_dir(id).join("flint-mods.json")) };
    trusted_entries(entries)
}

/// A plain file name, exactly as `safe_name` would accept and keep it.
fn plain_name(name: &str) -> bool {
    safe_name(name).is_ok_and(|kept| kept == name)
}

/// The manifest's file and world names are joined to the profile's folders when content is removed, rolled
/// back or updated, so an entry naming anything but a plain file there (an edited or planted manifest) is
/// dropped, and an earlier version that does is forgotten.
fn trusted_entries(entries: Vec<ContentEntry>) -> Vec<ContentEntry> {
    entries
        .into_iter()
        .filter(|e| plain_name(&e.file_name) && e.world.as_deref().is_none_or(plain_name))
        .map(|mut e| {
            if e.previous.as_ref().is_some_and(|p| !plain_name(&p.file_name)) {
                e.previous = None;
            }
            e
        })
        .collect()
}

fn save(state: &AppState, id: &str, entries: &[ContentEntry]) -> CmdResult<()> {
    write_json(&manifest_path(state, id), &entries)
}

/// Slugs of the mods and resource packs Flint installed in a profile, for Flint AI's context.
pub fn installed_slugs(state: &AppState, profile_id: &str) -> Vec<String> {
    load(state, profile_id).into_iter().filter(|m| matches!(m.kind.as_str(), "mod" | "resourcepack")).map(|m| m.slug).take(40).collect()
}

pub fn target_profile(state: &AppState, profile_id: Option<&str>, game_version: Option<&str>) -> CmdResult<Profile> {
    match (profile_id, game_version) {
        (Some(id), _) => find_profile(state, id),
        // A new profile for Modrinth content (1.8.9 takes Ornithe builds: see `takes_mods`).
        (None, Some(version)) if SUPPORTED_VERSIONS.contains(&version) => Ok(Profile {
            game_version: version.to_owned(),
            loader: "fabric".into(),
            ..Profile::default()
        }),
        _ => Err("Choose a Fabric version first.".into()),
    }
}

/// Whether mods can go in this profile: any Fabric profile. On 1.8.9 (Fabric from Ornithe) only Ornithe builds fit: Flint
/// asks Modrinth for its `ornithe` builds there (`modrinth::loaders_on`), as its `fabric` ones for 1.8.9 are Legacy Fabric
/// builds, and every downloaded jar is checked before it goes in (`ornithe::check_jar`).
pub fn takes_mods(profile: &Profile) -> bool {
    profile.loader == "fabric"
}

/// Whether shader packs can go in this profile: a Fabric profile on a version Iris is made for (Iris has no 1.8.9 build).
pub fn takes_shaders(profile: &Profile) -> bool {
    takes_mods(profile) && !crate::ornithe::on_ornithe(&profile.game_version)
}

/// Whether `kind` content can go in this profile (resource packs and data packs always can).
pub fn takes(profile: &Profile, kind: &str) -> bool {
    match kind {
        "mod" => takes_mods(profile),
        "shader" => takes_shaders(profile),
        _ => true,
    }
}

/// Why `kind` content can't go in this profile (see `takes`).
pub(crate) fn refusal(profile: &Profile, kind: &str) -> &'static str {
    if profile.loader != "fabric" {
        "This profile runs vanilla Minecraft, which can't load mods or shaders."
    } else if kind == "shader" {
        "Shader packs need Iris, which isn't made for Minecraft 1.8.9."
    } else {
        "This profile can't take this content."
    }
}

/// Why a profile takes no mods or shader packs (a vanilla profile).
fn no_mods_reason(profile: &Profile) -> &'static str {
    refusal(profile, "mod")
}

fn ensure_not_running(state: &AppState, id: &str) -> CmdResult<()> {
    if state.running.lock().unwrap().contains_key(id) {
        return Err("Close Minecraft first. Flint doesn't change content while the game is running.".into());
    }
    Ok(())
}

pub(crate) fn safe_name(name: &str) -> CmdResult<&str> {
    let name = name.trim();
    if name.is_empty() || name.len() > 180 || name.contains(['/', '\\', ':']) || name.starts_with('.') || name == ".." {
        return Err("Unsafe file name".into());
    }
    Ok(name)
}

fn world_dir(state: &AppState, profile_id: &str, world: &str) -> CmdResult<PathBuf> {
    let world = safe_name(world)?;
    let dir = state.paths.profile_dir(profile_id).join("saves").join(world);
    if !dir.join("level.dat").is_file() {
        return Err("That world no longer exists in this profile.".into());
    }
    Ok(dir)
}

fn kind_dir(state: &AppState, profile_id: &str, kind: &str, world: Option<&str>) -> CmdResult<PathBuf> {
    if kind == "datapack" {
        let world = world.ok_or("Choose the world this data pack belongs to.")?;
        return Ok(world_dir(state, profile_id, world)?.join("datapacks"));
    }
    let sub = content_dir(kind).ok_or("Unknown content type")?;
    Ok(state.paths.profile_dir(profile_id).join(sub))
}

fn file_fits(kind: &str, name: &str) -> bool {
    let lower = name.to_ascii_lowercase();
    match kind {
        "mod" => lower.ends_with(".jar"),
        _ => lower.ends_with(".zip"),
    }
}

fn project_kind(project: &Value) -> String {
    let loaders = project["loaders"].as_array().cloned().unwrap_or_default();
    match project["project_type"].as_str() {
        Some("mod") if !loaders.iter().any(|l| l == "fabric" || l == crate::ornithe::LOADER) && loaders.iter().any(|l| l == "datapack") => "datapack".into(),
        Some(t) => t.to_owned(),
        None => "mod".into(),
    }
}

// ---------- planning ----------

pub(crate) struct Pending {
    project: Value,
    kind: String,
    version_id: Option<String>,
    source: String,
    reason: Option<String>,
    required_by: Option<String>,
    required: bool,
}

/// A project from Modrinth, or from CurseForge for a `cf:` id (in Modrinth's shape: `curseforge.rs`).
async fn project(state: &AppState, id: &str) -> CmdResult<Value> {
    if let Some(mod_id) = curseforge::parse_ref(id) {
        return curseforge::project(state, mod_id).await;
    }
    if !valid_id(id) {
        return Err("Invalid project".into());
    }
    state.modrinth.get_fresh(&state.http, &format!("/project/{id}"), PROJECT_TTL, "Couldn't load a project from Modrinth").await
}

async fn version(state: &AppState, id: &str) -> CmdResult<Value> {
    if let Some(file_id) = curseforge::parse_ref(id) {
        return curseforge::version(state, file_id).await;
    }
    if !valid_id(id) {
        return Err("Invalid version".into());
    }
    state.modrinth.get_fresh(&state.http, &format!("/version/{id}"), VERSIONS_TTL, "Couldn't load a version from Modrinth").await
}

/// How a version's file is checked and where it may come from: Modrinth's SHA-512 from its CDN, or CurseForge's SHA-1
/// from CurseForge's. None when the source published no hash or address (a CurseForge file kept on CurseForge).
pub(crate) fn file_source<'a>(state: &AppState, project_id: &str, file: &'a Value) -> Option<(Expected<'a>, &'a str, &'static [&'static str])> {
    let url = file["url"].as_str()?;
    if curseforge::is_ref(project_id) {
        let sha1 = file["hashes"]["sha1"].as_str().filter(|h| !h.is_empty())?;
        Some((Expected::Sha1(sha1), url, state.curseforge.download_hosts()))
    } else {
        let sha512 = file["hashes"]["sha512"].as_str().filter(|h| !h.is_empty())?;
        Some((Expected::Sha512(sha512), url, MODRINTH_CDN))
    }
}

/// Mods that are the same project on both sites go by the same slug ("fabric-api", "cloth-config"), so a dependency
/// already in the profile from the other site isn't added twice. Iris is "iris" on Modrinth and "irisshaders" on CurseForge.
fn slug_key(slug: &str) -> String {
    match slug.to_ascii_lowercase().as_str() {
        "irisshaders" => "iris".into(),
        other => other.to_owned(),
    }
}

/// Where planning reads Modrinth's projects and versions: the app's cached client (`AppState`), or fixed
/// answers in tests.
pub(crate) trait Catalog {
    async fn project(&self, id: &str) -> CmdResult<Value>;
    async fn version(&self, id: &str) -> CmdResult<Value>;
    /// A project's versions for one kind of content on one Minecraft version, newest first.
    async fn versions(&self, project_id: &str, kind: &str, game_version: &str) -> CmdResult<Value>;
    /// Looks up, all at once, what the resolver is about to ask for one item at a time (`warm_level`). Answers nothing:
    /// the lookups that follow just find them in memory. (Test catalogs answer from memory already.)
    async fn warm(&self, _level: &[&Pending], _profile: &Profile, _installed_mods: &HashMap<String, String>) {}
}

/// How many version lists `warm_level` asks Modrinth for at once: a level of 16 mods takes about 3 round trips instead of
/// 16, and stays far inside Modrinth's 300 requests a minute.
const WARM_PARALLEL: usize = 6;

/// Before the resolver goes through one level of a plan (one project and one Modrinth round trip after another), what it
/// is about to ask for is fetched at once: the exact builds named, every project's version list side by side, then every
/// project and build the chosen versions depend on in two bulk requests (`/projects`, `/versions`). The resolver then
/// runs as before, answered from memory, so its plan and messages are the same; anything that failed here is simply
/// looked up again there, and reported as before.
async fn warm_level(state: &AppState, level: &[&Pending], profile: &Profile, installed_mods: &HashMap<String, String>) {
    use futures_util::StreamExt;
    if bench_serial() || level.is_empty() {
        return;
    }
    let game_version = profile.game_version.as_str();
    // Modrinth's only: CurseForge projects are looked up as before.
    let level: Vec<&Pending> = level.iter().copied().filter(|p| !curseforge::is_ref(p.project["id"].as_str().unwrap_or_default())).collect();
    let pinned: Vec<String> = level.iter().filter_map(|p| p.version_id.clone()).filter(|id| !curseforge::is_ref(id)).collect();
    state.modrinth.prefetch(&state.http, Bulk::Versions, &pinned).await;
    // Made in a loop rather than by a stream's closure, whose borrowing futures Rust can't prove Send (as in install_batch_as).
    let mut each = Vec::with_capacity(level.len());
    for p in level {
        each.push(async move {
            let pid = p.project["id"].as_str().unwrap_or_default();
            if let Some(id) = &p.version_id {
                if let Ok(v) = version(state, id).await {
                    if fits(&v, &p.kind, game_version) {
                        return Some(v);
                    }
                }
            }
            let list = Catalog::versions(state, pid, &p.kind, game_version).await.ok()?;
            pick_version(list.as_array()?)
        });
    }
    let chosen: Vec<Option<Value>> = futures_util::stream::iter(each).buffer_unordered(WARM_PARALLEL).collect().await;
    let chosen: Vec<Value> = chosen.into_iter().flatten().collect();
    let (mut projects, mut versions) = (Vec::new(), Vec::new());
    for dep in chosen.iter().flat_map(|v| v["dependencies"].as_array().into_iter().flatten()) {
        if let Some(id) = dep["version_id"].as_str().filter(|id| !curseforge::is_ref(id)) {
            versions.push(id.to_owned());
        }
        if let Some(id) = dep["project_id"].as_str().filter(|id| !installed_mods.contains_key(*id) && !curseforge::is_ref(id)) {
            if matches!(dep["dependency_type"].as_str(), Some("required" | "optional")) {
                projects.push(id.to_owned());
            }
        }
    }
    futures_util::future::join(state.modrinth.prefetch(&state.http, Bulk::Projects, &projects), state.modrinth.prefetch(&state.http, Bulk::Versions, &versions)).await;
}

impl Catalog for AppState {
    async fn warm(&self, level: &[&Pending], profile: &Profile, installed_mods: &HashMap<String, String>) {
        warm_level(self, level, profile, installed_mods).await;
    }
    async fn project(&self, id: &str) -> CmdResult<Value> {
        project(self, id).await
    }
    async fn version(&self, id: &str) -> CmdResult<Value> {
        version(self, id).await
    }
    async fn versions(&self, project_id: &str, kind: &str, game_version: &str) -> CmdResult<Value> {
        if let Some(mod_id) = curseforge::parse_ref(project_id) {
            return curseforge::versions(self, mod_id, kind, Some(game_version)).await;
        }
        if !valid_id(project_id) {
            return Err("Invalid project".into());
        }
        let (loaders, game) = version_filter(project_id, kind, game_version);
        let path = format!("/project/{project_id}/version{}", version_query(loaders, game));
        self.modrinth.get_fresh(&self.http, &path, VERSIONS_TTL, "Couldn't check versions on Modrinth").await
    }
}

/// Whether a version is made for `kind` content on `game_version` (for 1.8.9 mods: an Ornithe build, see `version_filter`).
pub(crate) fn fits(version: &Value, kind: &str, game_version: &str) -> bool {
    let (loaders, wanted) = version_filter(version["project_id"].as_str().unwrap_or_default(), kind, game_version);
    let game = wanted.is_none_or(|wanted| version["game_versions"].as_array().is_some_and(|v| v.iter().any(|x| x.as_str() == Some(wanted))));
    let loader = version["loaders"].as_array().is_some_and(|v| v.iter().any(|x| x.as_str().is_some_and(|l| loaders.contains(&l))));
    game && loader
}

async fn best_version(catalog: &impl Catalog, project_id: &str, kind: &str, profile: &Profile) -> CmdResult<Option<Value>> {
    let list = catalog.versions(project_id, kind, &profile.game_version).await?;
    let list = list.as_array().map(Vec::as_slice).unwrap_or_default();
    let best = pick_version(list);
    if best.as_ref().is_none_or(|v| !pins_required_versions(v)) {
        return Ok(best);
    }
    // A build that names the exact build of a mod it requires, where that build isn't made for this Minecraft, can't run here
    // even when its own page lists this version: Iris 1.11.4 is listed for 26.1, 26.1.1 and 26.1.2 and requires Sodium 0.9.2,
    // which exists only for 26.1.2, so on 26.1 and 26.1.1 Minecraft refused to start ("incompatible mods"). Such builds are
    // passed over for the newest one whose required builds all fit (Iris 1.10.9 with Sodium 0.8.9 there). Candidates are
    // checked in pick_version's order (releases, then betas, then the rest, newest first) and the first that fits wins, so
    // only as many builds are looked up as it takes.
    let rank = |v: &Value| match v["version_type"].as_str() {
        Some("release") => 0,
        Some("beta") => 1,
        _ => 2,
    };
    for wanted in 0..3 {
        for v in list.iter().filter(|v| rank(v) == wanted) {
            if pinned_requirements_fit(catalog, v, &profile.game_version).await {
                return Ok(Some(v.clone()));
            }
        }
    }
    Ok(best)
}

/// Whether `version` names the exact build of a mod it requires.
fn pins_required_versions(version: &Value) -> bool {
    version["dependencies"].as_array().is_some_and(|deps| deps.iter().any(|d| d["dependency_type"] == "required" && d["version_id"].is_string()))
}

/// Whether every build `version` requires by its exact id is made for `game_version` (one that can't be looked up counts as
/// fitting: the resolver then decides as before).
async fn pinned_requirements_fit(catalog: &impl Catalog, version: &Value, game_version: &str) -> bool {
    for dep in version["dependencies"].as_array().into_iter().flatten() {
        let Some(id) = dep["version_id"].as_str().filter(|_| dep["dependency_type"] == "required") else { continue };
        if let Ok(pinned) = catalog.version(id).await {
            if !fits(&pinned, "mod", game_version) {
                return false;
            }
        }
    }
    true
}

fn plan_item(p: &Pending, version: Option<&Value>, status: &str, message: Option<String>) -> Value {
    let file = version.and_then(primary_file);
    json!({
        "projectId": p.project["id"],
        "slug": p.project["slug"],
        "title": p.project["title"],
        "author": Value::Null,
        "description": p.project["description"],
        "iconUrl": p.project["icon_url"],
        "clientSide": p.project["client_side"],
        "kind": p.kind,
        "versionId": version.map(|v| v["id"].clone()),
        "versionNumber": version.map(|v| v["version_number"].clone()),
        "versionType": version.map(|v| v["version_type"].clone()),
        "datePublished": version.map(|v| v["date_published"].clone()),
        "fileName": file.map(|f| f["filename"].clone()),
        "size": file.map(|f| f["size"].clone()),
        "source": p.source,
        "reason": p.reason,
        "requiredBy": p.required_by,
        "required": p.required,
        "status": status,
        "message": message,
    })
}

/// A CurseForge file's page, where its author lets players download it (the project's page when the file is unknown).
fn curseforge_file_page(project: &Value, version: &Value) -> Value {
    let Some(site) = project["website_url"].as_str().filter(|u| u.starts_with("https://")) else { return Value::Null };
    match version["id"].as_str().and_then(curseforge::parse_ref) {
        Some(file) => json!(format!("{}/files/{file}", site.trim_end_matches('/'))),
        None => json!(site),
    }
}

async fn resolve(state: &AppState, profile: &Profile, profile_id: Option<&str>, roots: Vec<Pending>) -> CmdResult<Value> {
    let installed = profile_id.map(|id| load(state, id)).unwrap_or_default();
    // What the profile's mod jars declare (`breaks`): a mod already there that rules out one being added is found before
    // anything is downloaded, and changed to the build the new one names where that fixes it.
    let jars = match profile_id {
        Some(id) if profile.loader == "fabric" => crate::perfcore::scan_mods(&state.paths.profile_dir(id).join("mods")),
        _ => Vec::new(),
    };
    let mut plan = resolve_with_jars(state, &installed, &jars, profile, roots).await?;
    if profile.loader == "fabric" {
        check_pinned_jars(state, profile, profile_id, &installed, &mut plan).await;
    }
    Ok(plan)
}

/// A planned mod (`planned`, at Modrinth `version`) whose jar needs another build of a mod Flint's performance set put in,
/// and which names that build on Modrinth: Voxy 0.2.16 for 1.21.11 takes Sodium 0.8.4 to 0.8.12 and names 0.8.12, where
/// the set had brought Sodium 0.8.15. That mod changes to the build named, as the planned mod's own install brings it into
/// a profile without Flint's set, when the build is one the jar takes and the rest of the profile takes it too. A copy of
/// a mod the player put in is never changed for this.
async fn performance_set_pin(catalog: &impl Catalog, profile: &Profile, installed: &[ContentEntry], present: &[crate::perfcore::ModJar], clash: &crate::perfcore::Clash, planned: &Value, version: &Value) -> Option<Value> {
    if clash.breaks {
        return None;
    }
    let entry = installed.iter().find(|e| e.kind == "mod" && e.source == "flint" && e.file_name == clash.other.file)?;
    let pin = version["dependencies"]
        .as_array()?
        .iter()
        .find(|d| d["dependency_type"] == "required" && d["project_id"].as_str() == Some(entry.project_id.as_str()))
        .and_then(|d| held_pin(&entry.project_id, d["version_id"].as_str()))
        .filter(|pin| *pin != entry.version_id && !curseforge::is_ref(pin))?;
    let pinned = catalog.version(pin).await.ok()?;
    if crate::fabricver::matches(&clash.predicate, &likely_version(&pinned)?) != Some(true) {
        return None;
    }
    let title = planned["title"].as_str().unwrap_or("This mod");
    pinned_change(catalog, profile, present, &clash.other, entry, pin, planned["required"].as_bool() == Some(true), title).await.ok()
}

/// Where a planned mod requires another by one exact build (Iris and Sodium), what each mod's jar declares decides, and
/// Modrinth's data doesn't say it: Reese's Sodium Options 2.2.6 needs Sodium 0.9.3 or newer, so it can't join the Sodium
/// 0.9.2 Iris requires. Those mods' jars (the pinned mod, and every planned mod that requires it) are fetched and checked
/// now, as the install checks them (`fits_with_mods`), so a plan never says "ok" for a set that the install refuses. A
/// mod that can't go in with them is marked a conflict; one that can't be fetched now is left to the install's check.
async fn check_pinned_jars(state: &AppState, profile: &Profile, profile_id: Option<&str>, installed: &[ContentEntry], plan: &mut Value) {
    let items: Vec<Value> = plan["items"].as_array().cloned().unwrap_or_default();
    // The planned builds come in one request (the lookups below find them in memory).
    let ids: Vec<String> = items.iter().filter(|i| i["status"] == "ok" && i["kind"] == "mod").filter_map(|i| i["versionId"].as_str().map(str::to_owned)).filter(|id| !curseforge::is_ref(id)).collect();
    state.modrinth.prefetch(&state.http, Bulk::Versions, &ids).await;
    let mut chosen: Vec<(String, Value)> = Vec::new();
    for item in items.iter().filter(|i| i["status"] == "ok" && i["kind"] == "mod") {
        let (Some(pid), Some(vid)) = (item["projectId"].as_str(), item["versionId"].as_str()) else { continue };
        if let Ok(v) = version(state, vid).await {
            chosen.push((pid.to_owned(), v));
        }
    }
    let required = |v: &Value| -> Vec<(String, bool)> {
        v["dependencies"]
            .as_array()
            .into_iter()
            .flatten()
            .filter(|d| d["dependency_type"] == "required")
            .filter_map(|d| Some((d["project_id"].as_str()?.to_owned(), d["version_id"].is_string())))
            .collect()
    };
    let pinned: HashSet<String> = chosen.iter().flat_map(|(_, v)| required(v)).filter(|(_, exact)| *exact).map(|(p, _)| p).collect();
    if pinned.is_empty() {
        return;
    }
    let involved: Vec<&(String, Value)> = chosen.iter().filter(|(pid, v)| pinned.contains(pid) || required(v).iter().any(|(p, _)| pinned.contains(p))).collect();
    let dir = std::env::temp_dir().join(format!("flint-plan-{}-{}", std::process::id(), now_secs()));
    if std::fs::create_dir_all(&dir).is_err() {
        return;
    }
    let mut each = Vec::with_capacity(involved.len());
    for (pid, v) in involved {
        let dir = &dir;
        each.push(async move {
            let file = primary_file(v)?;
            let name = safe_name(file["filename"].as_str()?).ok()?.to_owned();
            let (Expected::Sha512(hash), url, hosts) = file_source(state, pid, file)? else { return None };
            jobs::host_allowed(url, hosts).ok()?;
            let response = state.stream_http.get(url).send().await.ok()?.error_for_status().ok()?;
            let bytes = response.bytes().await.ok()?;
            if hex::encode(Sha512::digest(&bytes)) != hash.to_ascii_lowercase() {
                return None;
            }
            let path = dir.join(&name);
            std::fs::write(&path, &bytes).ok()?;
            crate::perfcore::read_mod_jar(&path, &name).map(|jar| (pid.clone(), jar))
        });
    }
    let jars: Vec<(String, crate::perfcore::ModJar)> = futures_util::future::join_all(each).await.into_iter().flatten().collect();
    let _ = std::fs::remove_dir_all(&dir);
    let present = profile_id.map(|id| crate::perfcore::scan_mods(&state.paths.profile_dir(id).join("mods"))).unwrap_or_default();
    let replaced: Vec<String> = installed.iter().filter(|e| e.kind == "mod" && jars.iter().any(|(pid, _)| *pid == e.project_id)).map(|e| e.file_name.clone()).collect();
    let incoming: Vec<crate::perfcore::ModJar> = jars.iter().map(|(_, jar)| jar.clone()).collect();
    let clashes = crate::perfcore::incoming_clashes(&present, &replaced, &incoming);
    let mut changes: Vec<Value> = Vec::new();
    for clash in &clashes {
        // A performance-set mod the planned one names another build of changes to that build (`performance_set_pin`).
        let planned = jars.iter().find(|(_, jar)| jar.file == clash.declarer.file).and_then(|(pid, _)| Some((items.iter().find(|i| i["projectId"].as_str() == Some(pid.as_str()))?, &chosen.iter().find(|(p, _)| p == pid)?.1)));
        if let Some((item, v)) = planned {
            if let Some(change) = performance_set_pin(state, profile, installed, &present, clash, item, v).await {
                if !changes.iter().any(|c| c["projectId"] == change["projectId"]) {
                    changes.push(change);
                }
                continue;
            }
        }
        let culprits: Vec<&String> = jars.iter().filter(|(_, jar)| jar.file == clash.declarer.file || jar.file == clash.other.file).map(|(pid, _)| pid).collect();
        // The build another mod requires stays; the mod that can't go in with it is the one left out.
        let out: Vec<&String> = match culprits.iter().copied().filter(|pid| !pinned.contains(*pid)).collect::<Vec<_>>() {
            free if free.is_empty() => culprits,
            free => free,
        };
        for item in plan["items"].as_array_mut().into_iter().flatten() {
            if item["status"] == "ok" && item["kind"] == "mod" && item["projectId"].as_str().is_some_and(|p| out.iter().any(|o| *o == p)) {
                item["status"] = json!("conflict");
                item["message"] = json!(format!("Can't go in with the rest of this plan: {}", clash.summary(false)));
            }
        }
    }
    if let Some(items) = plan["items"].as_array_mut() {
        items.extend(changes);
    }
    if !clashes.is_empty() {
        plan["blockers"] = json!(plan_blockers(plan["items"].as_array().map(Vec::as_slice).unwrap_or_default()));
    }
}

/// What stops a plan: every required item that is unavailable or in conflict.
fn plan_blockers(items: &[Value]) -> Vec<String> {
    items
        .iter()
        .filter(|i| i["required"].as_bool() == Some(true) && matches!(i["status"].as_str(), Some("unavailable" | "conflict")))
        .map(|i| format!("{}: {}", i["title"].as_str().unwrap_or("A project"), i["message"].as_str().unwrap_or("unavailable")))
        .collect()
}

/// Plans `roots` and everything they need for a profile holding `installed`.
async fn resolve_among(catalog: &impl Catalog, installed: &[ContentEntry], profile: &Profile, roots: Vec<Pending>) -> CmdResult<Value> {
    resolve_with_jars(catalog, installed, &[], profile, roots).await
}

/// Ids a project's mod most likely declares in its `fabric.mod.json`: its slug as it is, with `_` for `-`, and without
/// `-` ("iris", "sodium", "dynamic_fps", "ferritecore"). Only used to read other jars' `breaks` before the jar is had.
fn likely_mod_ids(project: &Value) -> Vec<String> {
    let slug = project["slug"].as_str().unwrap_or_default().to_ascii_lowercase();
    if slug.is_empty() {
        return Vec::new();
    }
    let mut ids = vec![slug.clone(), slug.replace('-', "_"), slug.replace('-', "")];
    ids.dedup();
    ids
}

/// A version's version as its jar most likely declares it (`fabricver::guess_from_names`), short ("0.9.2").
fn likely_version(version: &Value) -> Option<String> {
    let file = primary_file(version).and_then(|f| f["filename"].as_str()).unwrap_or_default();
    crate::fabricver::guess_from_names(file, version["version_number"].as_str().unwrap_or_default())
}

/// A mod version without its build part, for the player ("0.9.3+mc26.3" → "0.9.3").
fn short_version(version: &str) -> &str {
    version.split('+').next().unwrap_or(version)
}

/// What a mod being added (named `title`, `required` or not) means for a jar already in the profile that rules it out
/// (`breaker`, Flint's record `entry`): when it requires that project by an exact build (`pin`, Iris 1.11.7 names Sodium
/// 0.9.2) the profile changes to that build, as a plan item ("Sodium 0.9.3 → 0.9.2, required by Iris"), as long as no
/// other mod there rules that build out or needs another; otherwise the reason it can't go in.
#[allow(clippy::too_many_arguments)]
async fn pinned_change(
    catalog: &impl Catalog,
    profile: &Profile,
    jars: &[crate::perfcore::ModJar],
    breaker: &crate::perfcore::ModJar,
    entry: &ContentEntry,
    pin: &str,
    required: bool,
    title: &str,
) -> Result<Value, String> {
    let cannot = |why: String| format!("Doesn't work with {} {}, which is in this profile, and {why}", breaker.name, short_version(&breaker.version));
    let pinned = catalog.version(pin).await.map_err(|_| cannot(format!("Flint couldn't look up the {} build {title} needs. Try again later.", breaker.name)))?;
    if pinned["project_id"].as_str() != Some(entry.project_id.as_str()) || !fits(&pinned, "mod", &profile.game_version) || primary_file(&pinned).is_none() {
        return Err(cannot(format!("the {} build {title} needs isn't made for Minecraft {}", breaker.name, profile.game_version)));
    }
    let to = likely_version(&pinned);
    // Every other mod there must take the build it changes to.
    if let Some(to) = &to {
        for other in jars.iter().filter(|o| o.file != breaker.file) {
            for id in breaker.ids() {
                let needs = other.requires.get(id).filter(|pred| crate::fabricver::matches(pred, to) == Some(false));
                let rules_out = other.breaks.get(id).filter(|pred| crate::fabricver::matches(pred, to) == Some(true));
                if let Some(pred) = needs {
                    return Err(cannot(format!("{} needs {} {}, but {title} needs {} {to}", other.name, breaker.name, crate::fabricver::describe(pred), breaker.name)));
                }
                if let Some(pred) = rules_out {
                    return Err(cannot(format!("{} rules out {} {}, which {title} needs", other.name, breaker.name, crate::fabricver::describe(pred))));
                }
            }
        }
    }
    let project = catalog.project(&entry.project_id).await.map_err(|_| cannot(format!("Flint couldn't look up {}. Try again later.", breaker.name)))?;
    let from = short_version(&breaker.version).to_owned();
    let to = to.unwrap_or_else(|| pinned["version_number"].as_str().unwrap_or_default().to_owned());
    let dep = Pending { project, kind: "mod".into(), version_id: Some(pin.to_owned()), source: "dependency".into(), reason: None, required_by: Some(title.to_owned()), required };
    let mut item = plan_item(&dep, Some(&pinned), "ok", Some(format!("{} {from} → {to}, required by {title}", entry.title)));
    item["changesFrom"] = json!(breaker.version);
    item["replaces"] = json!(entry.file_name);
    Ok(item)
}

/// Plans `roots` and everything they need for a profile holding `installed`, whose enabled mod jars are `jars` (none:
/// not read, as for an update's needs).
async fn resolve_with_jars(catalog: &impl Catalog, installed: &[ContentEntry], jars: &[crate::perfcore::ModJar], profile: &Profile, roots: Vec<Pending>) -> CmdResult<Value> {
    let installed_ids: HashSet<String> = installed.iter().map(|e| format!("{}:{}", e.kind, e.project_id)).collect();
    let installed_mods: HashMap<String, String> = installed.iter().filter(|e| e.kind == "mod").map(|e| (e.project_id.clone(), e.title.clone())).collect();
    // The same mod from the other site counts as installed (see `slug_key`).
    let installed_slugs: HashSet<String> = installed.iter().filter(|e| e.kind == "mod" && !e.slug.is_empty()).map(|e| slug_key(&e.slug)).collect();
    let shaders = takes_shaders(profile);

    let mut items: Vec<Value> = Vec::new();
    let mut seen: HashSet<String> = HashSet::new();
    // Every project in the plan that requires each project (`seen` keeps only the first one to ask for it).
    let mut required_by_all: HashMap<String, Vec<String>> = HashMap::new();
    let mut incompatible: HashMap<String, String> = HashMap::new();
    // Mods a planned mod requires by one exact build (Iris names one Sodium build): project → (build, who needs it).
    let mut pins: HashMap<String, (String, String)> = HashMap::new();
    let mut queue = roots;

    if shaders && queue.iter().any(|p| p.kind == "shader") && !installed_mods.contains_key(IRIS) && !installed_slugs.contains("iris") {
        if let Ok(iris) = catalog.project(IRIS).await {
            let by = queue.iter().find(|p| p.kind == "shader").and_then(|p| p.project["title"].as_str()).map(str::to_owned);
            queue.push(Pending { project: iris, kind: "mod".into(), version_id: None, source: "dependency".into(), reason: Some("Shader packs need the Iris shader loader".into()), required_by: by, required: true });
        }
    }

    let mut depth = 0;
    while !queue.is_empty() && depth < 6 {
        // What this level will look up, fetched at once first (see `warm_level`): the projects it will plan.
        let mut ahead: HashSet<String> = HashSet::new();
        let level: Vec<&Pending> = queue
            .iter()
            .filter(|p| {
                let pid = p.project["id"].as_str().unwrap_or_default();
                let key = format!("{}:{pid}", p.kind);
                let needed = version_filter(pid, &p.kind, &profile.game_version).0;
                let loaders_fit = p.project["loaders"].as_array().is_some_and(|l| l.iter().any(|x| x.as_str().is_some_and(|x| needed.contains(&x))));
                !pid.is_empty() && !seen.contains(&key) && !installed_ids.contains(&key) && takes(profile, &p.kind) && loaders_fit && ahead.insert(key)
            })
            .collect();
        catalog.warm(&level, profile, &installed_mods).await;
        let mut next: Vec<Pending> = Vec::new();
        for p in queue.drain(..) {
            let pid = p.project["id"].as_str().unwrap_or_default().to_owned();
            if let (Some(by), "dependency", false) = (&p.required_by, p.source.as_str(), pid.is_empty()) {
                let parents = required_by_all.entry(format!("{}:{pid}", p.kind)).or_default();
                if !parents.contains(by) {
                    parents.push(by.clone());
                }
            }
            if pid.is_empty() || !seen.insert(format!("{}:{pid}", p.kind)) {
                continue;
            }
            let loaders: Vec<String> = p.project["loaders"].as_array().map(|l| l.iter().filter_map(|x| x.as_str().map(str::to_owned)).collect()).unwrap_or_default();
            let (needed, _) = version_filter(&pid, &p.kind, &profile.game_version);
            let ornithe = p.kind == "mod" && crate::ornithe::on_ornithe(&profile.game_version);

            if installed_ids.contains(&format!("{}:{pid}", p.kind)) {
                items.push(plan_item(&p, None, "installed", Some("Already in this profile".into())));
                continue;
            }
            if !takes(profile, &p.kind) {
                items.push(plan_item(&p, None, "unavailable", Some(refusal(profile, &p.kind).into())));
                continue;
            }
            if !loaders.iter().any(|l| needed.contains(&l.as_str())) {
                if p.source == "dependency" && p.kind == "mod" {
                    // On 1.8.9 a library with no Ornithe build (Modrinth lists Fabric API for some Ornithe mods that don't
                    // load it) is left out too; the start check (`dependency_check`) names any the mod's jar really needs.
                    let why = if ornithe { "Has no Ornithe build for Minecraft 1.8.9, so it's left out" } else { "Only used by the Forge or NeoForge build, so Fabric doesn't need it" };
                    items.push(plan_item(&p, None, "not-needed", Some(why.into())));
                } else {
                    let what = match p.kind.as_str() {
                        "mod" if ornithe => "Ornithe build",
                        "mod" => "a Fabric build",
                        "shader" => "an Iris-compatible build",
                        "datapack" => "a data pack build",
                        _ => "a compatible build",
                    };
                    items.push(plan_item(&p, None, "unavailable", Some(format!("{} has no {what} of this project", curseforge::platform_name(&pid)))));
                }
                continue;
            }
            if p.kind == "mod" && p.project["client_side"] == "unsupported" {
                items.push(plan_item(&p, None, "unavailable", Some("Server-only mod; it does nothing in a client profile".into())));
                continue;
            }
            // Polydium (a third-party Sodium layer; a Vulkan layer on 26.x) stays out on every version. On 1.8.9 it crashes Flint's
            // game (the profile's Argentum renderer switch gives the same speed). On 26.3 it runs, but it requires its author's
            // config library, which takes Right Shift: the key opened that library's menu instead of Flint's (QA 11-30, r31
            // runtime, run r22q-263-r25-r31-poly-vk-1), and Flint keeps one Right Shift menu.
            if p.kind == "mod" && p.project["slug"].as_str() == Some("polydium") {
                let why = if ornithe {
                    "Doesn't run with Flint on 1.8.9. Turn on the Argentum renderer in Performance mods for the same speed"
                } else {
                    "Needs a config library that takes over Right Shift from Flint's menu, so Flint leaves it out"
                };
                items.push(plan_item(&p, None, "unavailable", Some(why.into())));
                continue;
            }

            let chosen = match &p.version_id {
                Some(id) => match catalog.version(id).await {
                    Ok(v) if fits(&v, &p.kind, &profile.game_version) => Some(v),
                    Ok(_) => None,
                    Err(_) => None,
                },
                None => None,
            };
            let chosen = match chosen {
                Some(v) => Some(v),
                None => best_version(catalog, &pid, &p.kind, profile).await?,
            };
            let Some(v) = chosen else {
                let why = if ornithe {
                    "No Ornithe build for Minecraft 1.8.9 (Flint's 1.8.9 can't load its Legacy Fabric builds)".to_owned()
                } else {
                    format!("Not available for Minecraft {}", profile.game_version)
                };
                items.push(plan_item(&p, None, "unavailable", Some(why)));
                continue;
            };
            if primary_file(&v).and_then(|f| f["filename"].as_str()).is_none_or(|n| !file_fits(&p.kind, n)) {
                items.push(plan_item(&p, None, "unavailable", Some("The published file isn't a type Flint can install here".into())));
                continue;
            }
            // A CurseForge file whose author allows downloads on CurseForge only: Flint links to it, never fetches it.
            if curseforge::is_ref(&pid) && !curseforge::downloadable(&v) {
                let mut item = plan_item(&p, Some(&v), "unavailable", Some("Its author allows downloads only on CurseForge".into()));
                item["externalUrl"] = curseforge_file_page(&p.project, &v);
                items.push(item);
                continue;
            }
            for dep in v["dependencies"].as_array().into_iter().flatten() {
                let dep_project = dep["project_id"].as_str();
                let dep_version = dep["version_id"].as_str();
                let dep_project = match (dep_project, dep_version) {
                    (Some(id), _) => Some(id.to_owned()),
                    (None, Some(vid)) => catalog.version(vid).await.ok().and_then(|x| x["project_id"].as_str().map(str::to_owned)),
                    _ => None,
                };
                let Some(dep_id) = dep_project else { continue };
                let dep_version = held_pin(&dep_id, dep_version);
                if let (Some("required"), Some(vid), "mod") = (dep["dependency_type"].as_str(), dep_version, p.kind.as_str()) {
                    pins.entry(dep_id.clone()).or_insert_with(|| (vid.to_owned(), p.project["title"].as_str().unwrap_or("Another mod").to_owned()));
                }
                match dep["dependency_type"].as_str() {
                    Some(kind @ ("required" | "optional")) => {
                        if installed_mods.contains_key(&dep_id) {
                            continue;
                        }
                        if let Ok(dp) = catalog.project(&dep_id).await {
                            if dp["slug"].as_str().is_some_and(|s| installed_slugs.contains(&slug_key(s))) {
                                continue;
                            }
                            // Argentum can't start without Pylon (LWJGL 3) though Modrinth lists it as optional: it always
                            // comes along, as with the Argentum renderer switch (ENHANCED_RENDERING_189).
                            let kind = if p.project["slug"].as_str() == Some("argentum") && dp["slug"].as_str() == Some("pylon") {
                                "required"
                            } else {
                                kind
                            };
                            let dep_kind = project_kind(&dp);
                            next.push(Pending {
                                kind: if dep_kind == "datapack" { p.kind.clone() } else { dep_kind },
                                project: dp,
                                version_id: dep_version.map(str::to_owned),
                                source: if kind == "required" { "dependency".into() } else { "optional".into() },
                                reason: None,
                                required_by: p.project["title"].as_str().map(str::to_owned),
                                required: kind == "required" && p.required,
                            });
                        }
                    }
                    Some("incompatible") => {
                        incompatible.insert(dep_id, p.project["title"].as_str().unwrap_or_default().to_owned());
                    }
                    _ => {}
                }
            }
            // A mod already in the profile whose jar rules this one out (Sodium 0.9.3: `breaks: { iris: "<=1.12.0" }`) would
            // stop Minecraft at start. When this version requires that mod by an exact build, the profile changes to that
            // build with it; otherwise it can't go in, and the plan says why. (The install reads the real jars again.)
            let mut changes: Vec<Value> = Vec::new();
            let mut ruled_out: Option<String> = None;
            if p.kind == "mod" && !jars.is_empty() {
                let ids = likely_mod_ids(&p.project);
                let title = p.project["title"].as_str().unwrap_or("This mod").to_owned();
                if let Some(version) = likely_version(&v) {
                    for breaker in jars {
                        let Some(pred) = ids.iter().find_map(|id| breaker.breaks.get(id)) else { continue };
                        if breaker.ids().any(|own| ids.iter().any(|i| i == own)) || crate::fabricver::matches(pred, &version) != Some(true) {
                            continue;
                        }
                        let entry = installed.iter().find(|e| e.kind == "mod" && e.file_name == breaker.file);
                        let pin = entry.and_then(|e| {
                            v["dependencies"].as_array().into_iter().flatten().find(|d| d["dependency_type"] == "required" && d["project_id"].as_str() == Some(e.project_id.as_str())).and_then(|d| d["version_id"].as_str())
                        });
                        let outcome = match (entry, pin) {
                            (Some(entry), Some(pin)) if pin != entry.version_id => pinned_change(catalog, profile, jars, breaker, entry, pin, p.required, &title).await,
                            _ => Err(format!(
                                "Doesn't work with {} {}, which is in this profile ({} rules out {title} {})",
                                breaker.name,
                                short_version(&breaker.version),
                                breaker.name,
                                crate::fabricver::describe(pred)
                            )),
                        };
                        match outcome {
                            Ok(item) => {
                                seen.insert(format!("mod:{}", item["projectId"].as_str().unwrap_or_default()));
                                changes.push(item);
                            }
                            Err(why) => {
                                ruled_out.get_or_insert(why);
                            }
                        }
                    }
                }
            }
            match ruled_out {
                Some(why) => items.push(plan_item(&p, Some(&v), "conflict", Some(why))),
                None => {
                    items.push(plan_item(&p, Some(&v), "ok", None));
                    items.extend(changes);
                }
            }
        }
        queue = next.into_iter().filter(|p| p.source != "optional" || depth < 1).collect();
        depth += 1;
    }

    // A mod planned at one build while another planned mod requires an exact other build of it (Sodium 0.9.3 asked for
    // with Iris, which requires Sodium 0.9.2: Sodium 0.9.3 rules that Iris out and Minecraft wouldn't start) takes the build
    // required, as an installed one does (`pinned_change`). Where that build isn't for this Minecraft, the plan says so.
    for item in items.iter_mut().filter(|i| i["status"] == "ok" && i["kind"] == "mod") {
        let pid = item["projectId"].as_str().unwrap_or_default().to_owned();
        let Some((pin, by)) = pins.get(&pid) else { continue };
        if item["versionId"].as_str() == Some(pin.as_str()) {
            continue;
        }
        let title = item["title"].as_str().unwrap_or("This mod").to_owned();
        match catalog.version(pin).await {
            Ok(v) if v["project_id"].as_str() == Some(pid.as_str()) && fits(&v, "mod", &profile.game_version) && primary_file(&v).is_some() => {
                let number = |file: &Value, number: &Value| {
                    let number = number.as_str().unwrap_or_default();
                    crate::fabricver::guess_from_names(file.as_str().unwrap_or_default(), number).map_or_else(|| number.to_owned(), |n| short_version(&n).to_owned())
                };
                let from = number(&item["fileName"], &item["versionNumber"]);
                let file = primary_file(&v);
                let to = number(&file.map(|f| f["filename"].clone()).unwrap_or_default(), &v["version_number"]);
                item["versionId"] = v["id"].clone();
                item["versionNumber"] = v["version_number"].clone();
                item["versionType"] = v["version_type"].clone();
                item["datePublished"] = v["date_published"].clone();
                item["fileName"] = file.map(|f| f["filename"].clone()).unwrap_or_default();
                item["size"] = file.map(|f| f["size"].clone()).unwrap_or_default();
                item["message"] = json!(format!("{title} {from} → {to}, required by {by}"));
            }
            Ok(_) => {
                item["status"] = json!("conflict");
                item["message"] = json!(format!("{by} requires a {title} build that isn't made for Minecraft {}", profile.game_version));
            }
            Err(_) => {
                item["status"] = json!("conflict");
                item["message"] = json!(format!("Flint couldn't look up the {title} build {by} requires. Try again later."));
            }
        }
    }

    for item in items.iter_mut() {
        let id = item["projectId"].as_str().unwrap_or_default().to_owned();
        if let Some(parents) = required_by_all.get(&format!("{}:{id}", item["kind"].as_str().unwrap_or_default())) {
            item["requiredByAll"] = json!(parents);
        }
        if let Some(by) = incompatible.get(&id) {
            item["status"] = json!("conflict");
            item["message"] = json!(format!("Doesn't work together with {by}"));
        }
    }
    for (id, by) in &incompatible {
        if let Some(title) = installed_mods.get(id) {
            if let Some(item) = items.iter_mut().find(|i| i["title"].as_str() == Some(by.as_str())) {
                item["status"] = json!("conflict");
                item["message"] = json!(format!("Doesn't work together with {title}, which is already installed"));
            }
        }
    }
    let blockers = plan_blockers(&items);
    Ok(json!({
        "items": items,
        "blockers": blockers,
        "gameVersion": profile.game_version,
        "loader": profile.loader,
    }))
}

#[derive(Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct PlanRequest {
    kind: String,
    project: String,
    #[serde(default)]
    version_id: Option<String>,
    #[serde(default)]
    source: Option<String>,
    #[serde(default)]
    reason: Option<String>,
}

#[tauri::command]
pub async fn content_plan(state: State<'_, AppState>, profile_id: String, requests: Vec<PlanRequest>) -> CmdResult<Value> {
    let profile = find_profile(&state, &profile_id)?;
    let mut roots = Vec::new();
    let requests: Vec<PlanRequest> = requests.into_iter().take(12).collect();
    // The projects named come in one request instead of one each (the lookups below find them in memory).
    let named: Vec<String> = requests.iter().map(|r| r.project.clone()).filter(|id| !curseforge::is_ref(id)).collect();
    state.modrinth.prefetch(&state.http, Bulk::Projects, &named).await;
    for r in requests {
        if !matches!(r.kind.as_str(), "mod" | "resourcepack" | "shader" | "datapack") {
            return Err("That kind of content is installed differently.".into());
        }
        let p = project(&state, &r.project).await?;
        roots.push(Pending {
            project: p,
            kind: r.kind,
            version_id: r.version_id.filter(|v| curseforge::valid_ref(v)),
            source: match r.source.as_deref() {
                Some("assistant") => "assistant".into(),
                Some("optional") => "optional".into(),
                _ => "user".into(),
            },
            reason: r.reason.map(|x| x.chars().take(200).collect()),
            required_by: None,
            required: true,
        });
    }
    let mut plan = resolve(&state, &profile, Some(&profile_id), roots).await?;
    // Whether the game, while it runs, turns new packs on by itself (Flint's runtime is in it): the install dialog says so.
    plan["gameApplies"] = json!(livepacks::game_applies(&state, &profile_id));
    Ok(plan)
}

#[derive(Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct ResolveRequest {
    #[serde(default)]
    project: Option<String>,
    #[serde(default)]
    query: Option<String>,
    source: String,
    #[serde(default)]
    reason: Option<String>,
    /// "mod" (the default), "resourcepack" or "shader".
    #[serde(default)]
    kind: Option<String>,
}

/// The kind of content a resolve request asks for, or `None` for kinds it can't resolve.
fn resolve_kind(kind: Option<&str>) -> Option<&'static str> {
    match kind {
        None | Some("mod") => Some("mod"),
        Some("resourcepack") => Some("resourcepack"),
        Some("shader") => Some("shader"),
        _ => None,
    }
}

/// Modrinth search facets for a resolve request: client-side Fabric mods, resource packs (which
/// need no loader and work on vanilla profiles too), or shader packs Iris can load (as the Library
/// searches them). Mods for 1.8.9 are Ornithe builds (see `modrinth::loaders_on`).
fn search_facets(kind: &str, game_version: &str) -> Value {
    let version = format!("versions:{game_version}");
    let loader = format!("categories:{}", loaders_on("mod", game_version)[0]);
    match kind {
        "resourcepack" => json!([["project_type:resourcepack"], [version]]),
        "shader" => json!([["project_type:shader"], ["categories:iris"], [version]]),
        _ => json!([["project_type:mod"], [loader], [version], ["client_side:required", "client_side:optional"]]),
    }
}

/// Why a request was left out before searching: an unknown kind, or a mod or shader pack for a vanilla profile.
fn resolve_refusal(kind: Option<&str>, fabric: bool) -> Option<&'static str> {
    match kind {
        None => Some("That kind of content is installed differently."),
        Some("mod") if !fabric => Some("Mods need a Fabric profile"),
        Some("shader") if !fabric => Some("Shader packs need a Fabric profile with Iris"),
        _ => None,
    }
}

/// Words that say how much, how good or what type, not what a project does. A search made only of
/// these ("boosting", "useful", "lets") matches nothing, because any hit would be a coincidence.
const VAGUE_WORDS: &[&str] = &[
    "a", "an", "the", "and", "or", "for", "with", "of", "to", "in", "on", "at", "by", "my", "me", "it", "is", "that", "this", "your", "mod", "mods",
    "modpack", "pack", "packs", "resource", "resourcepack", "shader", "shaders", "shaderpack", "minecraft", "fabric", "java", "client", "best", "good",
    "great", "nice", "cool", "awesome", "top", "useful", "helpful", "handy", "better", "boost", "booster", "improve", "enhance", "let", "lets",
    "want", "need", "some", "more", "less", "very", "really", "simple", "easy", "new", "small", "smaller", "big", "bigger", "low", "lower", "high",
    "higher", "no", "not", "without", "make", "makes", "add", "adds", "get", "install", "just", "also", "plus", "any", "all", "stuff", "thing",
    "feature", "lightweight", "fast", "faster", "look", "looking", "game", "feel",
];

/// A light stemmer shared with the app's planner (`src/lib/assistPlan.ts`, same rules): plurals,
/// "-ing", "-ed", "-er" and a final "e", so "boosting", "lowers" and "smaller" meet "boost", "low" and "small".
fn stem(word: &str) -> String {
    let mut s = match word {
        "armour" => "armor",
        "colour" => "color",
        "grey" => "gray",
        other => other,
    }
    .to_owned();
    let n = s.len();
    if n > 5 && s.ends_with("ing") {
        s.truncate(n - 3);
    } else if n > 4 && s.ends_with("ies") {
        s.truncate(n - 3);
        s.push('y');
    } else if n > 4 && ["ses", "xes", "zes", "ches", "shes"].iter().any(|e| s.ends_with(e)) {
        s.truncate(n - 2);
    } else if n > 3 && s.ends_with('s') && !s.ends_with("ss") && !s.ends_with("us") && !s.ends_with("is") {
        s.truncate(n - 1);
    } else if n > 5 && s.ends_with("ed") {
        s.truncate(n - 2);
    }
    let n = s.len();
    if n > 4 && s.ends_with("er") {
        s.truncate(n - 2);
    } else if n > 4 && s.ends_with('e') {
        s.truncate(n - 1);
    }
    s
}

/// Lowercase words of two or more letters or digits.
fn tokens(text: &str) -> Vec<String> {
    text.split(|c: char| !c.is_alphanumeric()).filter(|w| w.chars().count() >= 2).map(str::to_lowercase).collect()
}

fn vague(word: &str) -> bool {
    let stemmed = stem(word);
    VAGUE_WORDS.iter().any(|v| *v == word || stem(v) == stemmed)
}

/// The words of a search that say what is wanted, stemmed, in order and without repeats.
fn query_terms(query: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    for word in tokens(query).into_iter().filter(|w| !vague(w)) {
        let s = stem(&word);
        if !out.contains(&s) {
            out.push(s);
        }
    }
    out
}

/// Whether a search hit really is what the search asked for: its title, slug, summary or
/// categories hold every meaningful word of a one- or two-word search, or most words of a longer
/// one. A word may also start a word of the name ("zoom" in "Zoomify"). Modrinth returns *something*
/// for almost any word, so its top hit alone proves nothing ("boosting" found an elytra mod).
fn matches_query(query: &str, hit: &Value) -> bool {
    let terms = query_terms(query);
    if terms.is_empty() {
        return false;
    }
    let text = |key: &str| hit[key].as_str().unwrap_or_default().to_owned();
    let names: Vec<String> = tokens(&format!("{} {}", text("title"), text("slug")));
    let mut all = format!("{} {} {}", text("title"), text("slug"), text("description"));
    for key in ["categories", "display_categories"] {
        for c in hit[key].as_array().into_iter().flatten().filter_map(Value::as_str) {
            all.push(' ');
            all.push_str(c);
        }
    }
    let stems: HashSet<String> = tokens(&all).iter().map(|w| stem(w)).collect();
    let found = terms.iter().filter(|t| stems.contains(*t) || (t.len() >= 4 && names.iter().any(|n| n.starts_with(t.as_str())))).count();
    let needed = if terms.len() <= 2 { terms.len() } else { terms.len() / 2 + 1 };
    found >= needed
}

/// A vanilla profile can't use any of the requests when every one of them is a mod (or an unknown
/// kind); the whole call then fails as before instead of returning an empty plan.
fn vanilla_refuses_all(fabric: bool, kinds: &[Option<&str>]) -> bool {
    !fabric && !kinds.contains(&Some("resourcepack"))
}

/// Clear cheats that Flint never suggests: the name, slug or summary of a search result is checked
/// as whole words. Phrases may appear anywhere; the short terms only in the name or slug, where
/// they can't be ordinary words in a description ("reach the end", "esp. useful").
const CHEAT_PHRASES: [&str; 14] = [
    "xray", "x ray", "killaura", "kill aura", "autoclick", "autoclicker", "auto clicker", "aimbot", "aim assist", "wallhack",
    "hacked client", "ghost client", "anticheat bypass", "bypass anticheat",
];
const CHEAT_NAME_TERMS: [&str; 4] = ["reach", "esp", "bypass", "triggerbot"];
/// Display mods whose names pair a short term with what they only show ("Reach Display" shows the
/// distance of your last hit); these pairings are removed from the name before the short terms are checked.
const HARMLESS_NAME_PHRASES: [&str; 5] = ["reach display", "reach indicator", "reach hud", "reach counter", "reach meter"];
/// Projects not updated for this long (about 18 months) count as stale when ranking search results.
const STALE_SECS: u64 = 548 * 24 * 3600;
/// Search results a planned search chooses from: enough that a cheat, a stale or little-used project, or
/// one another search already took near the top still leaves good candidates.
const SEARCH_CANDIDATES: usize = 10;

fn words(text: &str) -> String {
    let spaced: String = text.chars().map(|c| if c.is_alphanumeric() { c.to_ascii_lowercase() } else { ' ' }).collect();
    format!(" {} ", spaced.split_whitespace().collect::<Vec<_>>().join(" "))
}

fn looks_like_cheat(project: &Value) -> bool {
    let name = words(&format!("{} {}", project["title"].as_str().unwrap_or_default(), project["slug"].as_str().unwrap_or_default()));
    let all = format!("{name}{}", words(project["description"].as_str().unwrap_or_default()));
    let mut short = name;
    for phrase in HARMLESS_NAME_PHRASES.map(|p| format!(" {p} ")) {
        // Repeated because adjacent matches share a space ("reach display reach display").
        while short.contains(&phrase) {
            short = short.replace(&phrase, " ");
        }
    }
    CHEAT_PHRASES.iter().any(|p| all.contains(&format!(" {p} "))) || CHEAT_NAME_TERMS.iter().any(|t| short.contains(&format!(" {t} ")))
}

/// Seconds since 1970 for an RFC 3339 date such as Modrinth's `date_modified` (day precision).
fn date_secs(date: &str) -> Option<u64> {
    let mut parts = date.get(..10)?.split('-').map(|p| p.parse::<i64>().ok());
    let (y, m, d) = (parts.next()??, parts.next()??, parts.next()??);
    if !(1..=12).contains(&m) || !(1..=31).contains(&d) {
        return None;
    }
    // Days from the civil date (Howard Hinnant's algorithm).
    let y = if m <= 2 { y - 1 } else { y };
    let era = y.div_euclid(400);
    let yoe = y - era * 400;
    let doy = (153 * (if m > 2 { m - 3 } else { m + 9 }) + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    u64::try_from((era * 146_097 + doe - 719_468) * 86_400).ok()
}

/// How far below the most popular maintained hit a project may sit (in downloads and follows, both)
/// before it counts as little used: under a fiftieth of both.
const OBSCURE_RATIO: u64 = 50;

/// Picks the best of Modrinth's top search results. Modrinth's relevance order leads; clear cheats
/// are skipped; a project not updated in about 18 months drops two places, so a maintained project
/// close behind it wins; a little-used one (under a fiftieth of the downloads and of the follows of
/// the most popular maintained hit) drops one place, so a well-known project right behind it wins;
/// download counts break exact ties. Projects another request in the same batch already chose are
/// passed over while a different good match exists.
fn pick_search_hit(hits: &[Value], taken: &HashSet<String>, now: u64) -> Option<String> {
    let stale = |h: &Value| h["date_modified"].as_str().and_then(date_secs).is_some_and(|t| now.saturating_sub(t) > STALE_SECS);
    let count = |h: &Value, key: &str| h[key].as_u64().unwrap_or(0);
    // Measured against maintained hits only: one huge abandoned project doesn't make every maintained one look obscure.
    let peers: Vec<&Value> = hits.iter().filter(|&h| !looks_like_cheat(h) && !stale(h)).collect();
    let top_downloads = peers.iter().copied().map(|h| count(h, "downloads")).max().unwrap_or(0);
    let top_follows = peers.iter().copied().map(|h| count(h, "follows")).max().unwrap_or(0);
    let obscure = |h: &Value| {
        count(h, "downloads").saturating_mul(OBSCURE_RATIO) < top_downloads && count(h, "follows").saturating_mul(OBSCURE_RATIO) <= top_follows
    };
    let mut ranked: Vec<(usize, u64, usize, &str)> = hits
        .iter()
        .enumerate()
        .filter(|(_, h)| !looks_like_cheat(h))
        .filter_map(|(i, h)| {
            let id = h["project_id"].as_str().filter(|id| valid_id(id))?;
            let places = (if stale(h) { 2 } else { 0 }) + usize::from(obscure(h));
            Some((i + places, u64::MAX - count(h, "downloads"), i, id))
        })
        .collect();
    ranked.sort();
    ranked.iter().find(|r| !taken.contains(r.3)).or(ranked.first()).map(|r| r.3.to_owned())
}

/// A CurseForge search card in the names `matches_query` and `pick_search_hit` read (Modrinth's), with its id
/// without the `cf:` prefix (which `valid_id` refuses). CurseForge has no follows: its download count alone is popularity.
fn curseforge_search_hit(card: &Value) -> Option<Value> {
    let number = card["projectId"].as_str().and_then(curseforge::parse_ref)?;
    Some(json!({
        "project_id": number.to_string(),
        "title": card["title"],
        "slug": card["slug"],
        "description": card["description"],
        "categories": card["categories"],
        "downloads": card["downloads"],
        "follows": 0,
        "date_modified": card["dateModified"],
    }))
}

/// The best CurseForge project for a search Modrinth had nothing for, through Flint's CurseForge proxy (the Store's
/// `/api/v1/curseforge`, which keeps the API key as its `CURSEFORGE_API_KEY` secret: the app never holds a key). Best
/// effort: until that secret is set the proxy answers 503 and this finds nothing, and so does a search while offline or
/// rate limited, or for 1.8.9 mods (`curseforge::no_ornithe_mods`). The same rules as on Modrinth choose the project.
async fn curseforge_pick(state: &AppState, query: &str, kind: &str, profile: &Profile, taken: &HashSet<String>) -> Option<String> {
    let params = LibrarySearch {
        kind: kind.into(),
        query: query.into(),
        index: None,
        offset: 0,
        limit: Some(SEARCH_CANDIDATES as u32),
        game_version: Some(profile.game_version.clone()),
        loader: Some(profile.loader.clone()),
        categories: Vec::new(),
        client_only: false,
    };
    let answer = curseforge::search(state, &params).await.ok()?;
    let hits: Vec<Value> = answer["hits"].as_array()?.iter().filter_map(curseforge_search_hit).filter(|h| matches_query(query, h)).collect();
    let taken: HashSet<String> = taken.iter().filter_map(|id| curseforge::parse_ref(id)).map(|n| n.to_string()).collect();
    let number: u64 = pick_search_hit(&hits, &taken, now_secs())?.parse().ok()?;
    Some(curseforge::reference(number))
}

/// Mod, resource pack and shader pack planning for onboarding and Flint AI, which can work from
/// free-text names before a profile exists. A search resolves only to a hit that matches it
/// (`matches_query`). On a vanilla profile only resource packs resolve; mod and shader requests
/// come back unmatched ("Mods need a Fabric profile"). `matches` lists, for each request in order, the project it resolved to (or null), so the
/// interface can show which goal each pick came from.
#[tauri::command]
pub async fn mods_resolve(
    state: State<'_, AppState>,
    profile_id: Option<String>,
    game_version: Option<String>,
    requests: Vec<ResolveRequest>,
) -> CmdResult<Value> {
    resolve_requests(&state, profile_id, game_version, requests).await
}

/// [`mods_resolve`] on the application state itself (also run by the QA driver `qa_resolve_requests`).
pub async fn resolve_requests(state: &AppState, profile_id: Option<String>, game_version: Option<String>, requests: Vec<ResolveRequest>) -> CmdResult<Value> {
    let profile = target_profile(state, profile_id.as_deref(), game_version.as_deref())?;
    let fabric = takes_mods(&profile);
    let requests: Vec<ResolveRequest> = requests.into_iter().take(16).collect();
    let kinds: Vec<Option<&'static str>> = requests.iter().map(|r| resolve_kind(r.kind.as_deref())).collect();
    if vanilla_refuses_all(fabric, &kinds) {
        return Err(if profile.loader == "fabric" { no_mods_reason(&profile).into() } else { "This profile runs vanilla Minecraft. Mods need a Fabric profile.".into() });
    }
    let mut roots = Vec::new();
    let mut unmatched = Vec::new();
    let mut matches: Vec<Value> = Vec::new();
    let mut taken: HashSet<String> = HashSet::new();
    // The projects named come in one request instead of one each (the lookups below find them in memory).
    let named: Vec<String> = requests.iter().filter_map(|r| r.project.clone()).filter(|id| !curseforge::is_ref(id)).collect();
    state.modrinth.prefetch(&state.http, Bulk::Projects, &named).await;
    for (request, kind) in requests.into_iter().zip(kinds) {
        let mut message: String = match kind {
            Some("resourcepack") => "No matching resource pack on Modrinth for this version",
            Some("shader") => "No matching shader pack on Modrinth for this version",
            _ => "No matching mod on Modrinth for this version",
        }
        .into();
        let refused = match kind {
            Some(k) if fabric && !takes(&profile, k) => Some(refusal(&profile, k)),
            _ => resolve_refusal(kind, fabric),
        };
        let found = if let Some(refusal) = refused {
            message = refusal.into();
            None
        } else if let Some(id) = request.project.as_deref().filter(|p| valid_id(p)) {
            project(state, id).await.ok()
        } else if let Some(query) = request.query.as_deref().map(str::trim).filter(|q| !q.is_empty()) {
            let kind = kind.unwrap_or("mod");
            let path = format!(
                "/search?query={}&limit={SEARCH_CANDIDATES}&index=relevance&facets={}",
                encode(query),
                encode(&search_facets(kind, &profile.game_version).to_string())
            );
            let hits = state.modrinth.get_fresh(&state.http, &path, SEARCH_TTL, "Modrinth search failed").await?;
            let hits = hits["hits"].as_array().map(Vec::as_slice).unwrap_or_default();
            // Only hits that really match the search are candidates; when none does, the search is reported instead of guessed.
            let relevant: Vec<Value> = hits.iter().filter(|h| matches_query(query, h)).cloned().collect();
            if relevant.is_empty() && !hits.is_empty() {
                message = format!("No project clearly matching '{}'", query.chars().take(40).collect::<String>());
            }
            // Nothing on Modrinth fits: CurseForge, when Flint's proxy for it can answer (`curseforge_pick`).
            let picked = match pick_search_hit(&relevant, &taken, now_secs()) {
                Some(id) => Some(id),
                None => curseforge_pick(state, query, kind, &profile, &taken).await,
            };
            match picked {
                Some(id) => project(state, &id).await.ok(),
                None => None,
            }
        } else {
            None
        };
        // Assistant hints are only hints: a cheat named by the assistant is left out too.
        let found = match found {
            Some(p) if request.source == "assistant" && looks_like_cheat(&p) => {
                message = "Left out: Flint doesn't suggest cheat clients".into();
                None
            }
            other => other,
        };
        match (found, kind) {
            // A named project must be the kind that was asked for.
            (Some(p), Some(kind)) if p["project_type"] == kind => {
                let id = p["id"].as_str().unwrap_or_default().to_owned();
                matches.push(json!(id));
                taken.insert(id);
                roots.push(Pending {
                    project: p,
                    kind: kind.into(),
                    version_id: None,
                    source: if request.source == "assistant" { "assistant".into() } else { "user".into() },
                    reason: request.reason.map(|r| r.chars().take(200).collect()),
                    required_by: None,
                    required: true,
                });
            }
            _ => {
                matches.push(Value::Null);
                unmatched.push(json!({
                    "query": request.query.or(request.project),
                    "source": request.source,
                    "kind": kind.unwrap_or("mod"),
                    "message": message,
                }));
            }
        }
    }
    let mut plan = resolve(state, &profile, profile_id.as_deref(), roots).await?;
    // Iris is a mod that loads shader packs; the interface labels it as the shader loader, never as a pack.
    for item in plan["items"].as_array_mut().into_iter().flatten() {
        if item["projectId"] == IRIS {
            item["role"] = json!("shaderLoader");
        }
    }
    attach_authors(state, &mut plan).await;
    plan["unmatched"] = json!(unmatched);
    plan["matches"] = json!(matches);
    Ok(plan)
}

/// Project ids in groups small enough for one Modrinth search each.
const AUTHOR_BATCH: usize = 20;

/// The Modrinth search paths that look up the given projects, `AUTHOR_BATCH` at a time.
fn author_search_paths(ids: &[String]) -> Vec<String> {
    ids.chunks(AUTHOR_BATCH)
        .map(|chunk| {
            let facet: Vec<String> = chunk.iter().map(|id| format!("project_id:{id}")).collect();
            format!("/search?limit={}&facets={}", chunk.len(), encode(&json!([facet]).to_string()))
        })
        .collect()
}

/// Fills in each plan item's author (the Modrinth username search results carry) with one search
/// per `AUTHOR_BATCH` projects. Best effort: on any failure the authors stay null.
async fn attach_authors(state: &AppState, plan: &mut Value) {
    let Some(items) = plan["items"].as_array_mut() else { return };
    let mut ids: Vec<String> = Vec::new();
    for id in items.iter().filter_map(|i| i["projectId"].as_str()).filter(|id| valid_id(id)) {
        if !ids.iter().any(|x| x == id) {
            ids.push(id.to_owned());
        }
    }
    let mut authors: HashMap<String, String> = HashMap::new();
    for path in author_search_paths(&ids) {
        let Ok(found) = state.modrinth.get_fresh(&state.http, &path, SEARCH_TTL, "Modrinth search failed").await else { continue };
        for hit in found["hits"].as_array().into_iter().flatten() {
            if let (Some(id), Some(author)) = (hit["project_id"].as_str(), hit["author"].as_str().map(str::trim).filter(|a| !a.is_empty() && a.len() <= 64)) {
                authors.insert(id.to_owned(), author.to_owned());
            }
        }
    }
    for item in items.iter_mut() {
        if let Some(author) = item["projectId"].as_str().and_then(|id| authors.get(id)) {
            item["author"] = json!(author);
        }
    }
}

// ---------- installing ----------

#[derive(Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct InstallItem {
    pub version_id: String,
    #[serde(default)]
    pub kind: Option<String>,
    pub source: String,
    #[serde(default)]
    pub reason: Option<String>,
}

struct Staged {
    entry: ContentEntry,
    staged: PathBuf,
    dir: PathBuf,
}

fn backup_dir(state: &AppState, profile_id: &str, kind: &str) -> PathBuf {
    state.paths.profile_dir(profile_id).join(".flint-backup").join(kind)
}

/// Installs a batch all-or-nothing: every file is downloaded and verified into a staging folder
/// first, and only when all of them succeed are they moved into the profile.
///
/// While the profile's game runs, a batch of resource packs, shader packs and data packs goes in live (`livepacks`): each
/// file takes a name nothing in its folder has, so a pack the game has open is never replaced, and the game is told
/// (`enable_live`: turn the packs on in the game now). A new mod goes in as a new file and applies at the game's next start.
pub async fn install_batch(app: &AppHandle, state: &AppState, job: &str, profile_id: &str, items: Vec<InstallItem>, world: Option<String>, enable_live: bool) -> CmdResult<Value> {
    install_batch_as(app, state, job, profile_id, items, world, enable_live, false).await
}

/// Whether content of these kinds can be installed in this profile now, as [`livepacks::check_kinds`] says, except that a
/// mod may go in while the game runs (owner, 1.0.5: from the in-game Library and from the launcher's), which Fabric loads at
/// the next start. Such a mod only ever goes in as a new file (`commit_staged`), so nothing the running game has loaded is
/// touched. The in-game Library (`in_game`) adds only mods, resource packs and shader packs.
fn can_change<'a>(state: &AppState, profile_id: &str, kinds: impl IntoIterator<Item = &'a str>, in_game: bool) -> CmdResult<bool> {
    if !livepacks::running(state, profile_id) {
        return Ok(false);
    }
    for kind in kinds {
        if in_game && !matches!(kind, "mod" | "resourcepack" | "shader") {
            return Err("That kind of content is installed from the Flint app.".into());
        }
        if kind != "mod" {
            if let Some(reason) = livepacks::blocked_while_running(kind) {
                return Err(reason.into());
            }
        }
    }
    Ok(true)
}

/// What every file of one install batch shares: the profile, where its downloads are staged, and the job they report to.
struct Batch<'a> {
    app: &'a AppHandle,
    state: &'a AppState,
    job: &'a str,
    profile: &'a Profile,
    profile_id: &'a str,
    staging: &'a Path,
    world: &'a Option<String>,
    /// One of several files at once: the job counts files, not one file's bytes.
    quiet: bool,
}

/// Checks, downloads and verifies one item of a batch into its staging folder. On 1.8.9 a mod's jar is checked too
/// (`ornithe::check_jar`), and what it showed comes back with it (for `with_osl`).
async fn stage_item(b: &Batch<'_>, item: &InstallItem) -> CmdResult<(Staged, Option<crate::ornithe::Evidence>)> {
    let (app, state, job, profile) = (b.app, b.state, b.job, b.profile);
    let kind = item.kind.clone().unwrap_or_else(|| "mod".into());
    if !takes(profile, &kind) {
        return Err(refusal(profile, &kind).into());
    }
    let v = version(state, &item.version_id).await?;
    // On 1.8.9 a mod must be an Ornithe build, and its jar is checked once it's downloaded (below).
    let ornithe = kind == "mod" && crate::ornithe::on_ornithe(&profile.game_version);
    if !fits(&v, &kind, &profile.game_version) {
        let release = v["name"].as_str().unwrap_or("This release");
        return Err(if ornithe {
            format!("{release} isn't an Ornithe build. Flint's Minecraft 1.8.9 runs Fabric from Ornithe, which can't load Legacy Fabric mods.")
        } else {
            format!("{release} isn't built for Minecraft {} with this loader", profile.game_version)
        });
    }
    let file = primary_file(&v).ok_or("This release has no downloadable file")?;
    let name = safe_name(file["filename"].as_str().unwrap_or_default())?.to_owned();
    if !file_fits(&kind, &name) {
        return Err(format!("{name} isn't a file type Flint installs for this content"));
    }
    let project_id = v["project_id"].as_str().unwrap_or_default();
    let (expected, url, hosts) = file_source(state, project_id, file).ok_or_else(|| {
        if curseforge::is_ref(project_id) {
            "Its author allows downloads only on CurseForge".to_owned()
        } else {
            "Modrinth published no SHA-512 hash for this file".to_owned()
        }
    })?;
    let expected = crate::hosting::pinned(project_id, &item.version_id, &name, expected)?;
    let (sha512, sha1) = match expected {
        Expected::Sha512(h) => (h.to_owned(), String::new()),
        Expected::Sha1(h) => (String::new(), h.to_owned()),
        Expected::Sha256(_) => unreachable!("content sources publish SHA-512 or SHA-1"),
    };
    let p = project(state, project_id).await?;
    let dir = kind_dir(state, b.profile_id, &kind, b.world.as_deref())?;
    let target = b.staging.join(&name);
    let size = download_verified(app, state, job, Fetch { url, expected, max_bytes: jobs::listed_cap(file["size"].as_u64()), allowed_hosts: hosts, quiet: b.quiet }, &target).await?;
    let found = if ornithe {
        // A Legacy Fabric jar tagged `ornithe` by mistake (or a CurseForge one) would break the game or Instant Swap:
        // refused here, before anything goes in (the batch is all or nothing).
        Some(crate::ornithe::check_jar_async(target.clone(), p["title"].as_str().unwrap_or_default().to_owned()).await?)
    } else {
        None
    };
    let requires: Vec<String> = v["dependencies"]
        .as_array()
        .map(|d| d.iter().filter(|x| x["dependency_type"] == "required").filter_map(|x| x["project_id"].as_str().map(str::to_owned)).collect())
        .unwrap_or_default();
    let staged = Staged {
        entry: ContentEntry {
            kind: kind.clone(),
            project_id: v["project_id"].as_str().unwrap_or_default().to_owned(),
            version_id: item.version_id.clone(),
            slug: p["slug"].as_str().unwrap_or_default().to_owned(),
            title: p["title"].as_str().unwrap_or_default().to_owned(),
            author: None,
            version_number: v["version_number"].as_str().unwrap_or_default().to_owned(),
            file_name: name,
            sha512,
            sha1,
            size,
            source: match item.source.as_str() {
                "assistant" | "dependency" | "optional" | "modpack" | "flint" => item.source.clone(),
                _ => "user".into(),
            },
            reason: item.reason.clone().map(|r| r.chars().take(200).collect()),
            icon_url: p["icon_url"].as_str().map(str::to_owned),
            installed_at: now_secs(),
            world: if kind == "datapack" { b.world.clone() } else { None },
            requires,
            previous: None,
            pinned: false,
        },
        staged: target,
        dir,
    };
    Ok((staged, found))
}

/// A 1.8.9 batch whose mods require Ornithe Standard Libraries in their `fabric.mod.json` (MinecraftCapes and Titanium
/// need `osl-entrypoints`) without saying so on Modrinth, in a profile that doesn't have it: OSL's Ornithe build goes in
/// with them, in the same all-or-nothing batch, recorded as their dependency. The jar is only known once downloaded, so
/// the plan can't name it beforehand; without OSL the game wouldn't start, so a batch that can't get it fails.
async fn with_osl(b: &Batch<'_>, found: Vec<(Staged, Option<crate::ornithe::Evidence>)>) -> CmdResult<Vec<Staged>> {
    let needed_by = if found.iter().any(|(_, f)| f.as_ref().is_some_and(crate::ornithe::Evidence::needs_osl)) {
        let present = crate::ornithe::has_osl(&crate::perfcore::scan_mods(&b.state.paths.profile_dir(b.profile_id).join("mods")));
        crate::ornithe::osl_needed_by(found.iter().map(|(s, f)| (s.entry.project_id.as_str(), s.entry.title.as_str(), f.as_ref())), present)
    } else {
        Vec::new()
    };
    let mut staged: Vec<Staged> = Vec::with_capacity(found.len() + 1);
    for (mut s, f) in found {
        if !needed_by.is_empty() && f.as_ref().is_some_and(crate::ornithe::Evidence::needs_osl) && !s.entry.requires.iter().any(|r| r == crate::ornithe::OSL_PROJECT) {
            s.entry.requires.push(crate::ornithe::OSL_PROJECT.into());
        }
        staged.push(s);
    }
    if needed_by.is_empty() {
        return Ok(staged);
    }
    let by = mod_names(&needed_by);
    let unavailable = |why: String| format!("{by} needs Ornithe Standard Libraries, which Flint couldn't get: {why}");
    let osl = best_version(b.state, crate::ornithe::OSL_PROJECT, "mod", b.profile).await.map_err(unavailable)?.ok_or_else(|| unavailable("Modrinth has no build of it for Minecraft 1.8.9.".into()))?;
    let id = osl["id"].as_str().filter(|id| valid_id(id)).ok_or_else(|| unavailable("Modrinth's answer was incomplete.".into()))?;
    let item = InstallItem { version_id: id.to_owned(), kind: Some("mod".into()), source: "dependency".into(), reason: Some(format!("Needed by {by}")) };
    b.state.jobs.update(b.app, b.job, false, |j| j.stage = "Adding Ornithe Standard Libraries".into());
    let (s, _) = stage_item(b, &item).await?;
    staged.push(s);
    Ok(staged)
}

/// A batch's downloaded mod jars checked, by what they and the jars staying in the profile declare (`breaks`, `depends`
/// version ranges: `perfcore::incoming_clashes`), before anything goes in: a set Minecraft wouldn't start with never goes
/// in. A mod Flint picks itself (the performance set) that clashes waits, and the rest of the batch goes ahead; one the
/// player asked for stops the batch, with the reason.
fn fits_with_mods(state: &AppState, profile: &Profile, profile_id: &str, staged: Vec<Staged>) -> CmdResult<Vec<Staged>> {
    if profile.loader != "fabric" || !staged.iter().any(|s| s.entry.kind == "mod") {
        return Ok(staged);
    }
    let manifest = load(state, profile_id);
    let present = crate::perfcore::scan_mods(&state.paths.profile_dir(profile_id).join("mods"));
    let mut staged = staged;
    loop {
        let incoming: Vec<crate::perfcore::ModJar> = staged.iter().filter(|s| s.entry.kind == "mod").filter_map(|s| crate::perfcore::read_mod_jar(&s.staged, &s.entry.file_name)).collect();
        let replaced: Vec<String> = staged
            .iter()
            .filter(|s| s.entry.kind == "mod")
            .filter_map(|s| manifest.iter().find(|m| m.kind == "mod" && m.project_id == s.entry.project_id).map(|m| m.file_name.clone()))
            .collect();
        let found = crate::perfcore::incoming_clashes(&present, &replaced, &incoming);
        let Some(first) = found.first() else { return Ok(staged) };
        let incoming_file = |file: &str| staged.iter().any(|s| s.entry.kind == "mod" && s.entry.file_name == file);
        let culprits: HashSet<String> = found.iter().flat_map(|c| [&c.declarer.file, &c.other.file]).filter(|f| incoming_file(f)).cloned().collect();
        let asked = staged.iter().any(|s| culprits.contains(&s.entry.file_name) && s.entry.source != "flint");
        if asked {
            return Err(format!("{}, so nothing was installed: Minecraft wouldn't start with both.", first.summary(false)));
        }
        for clash in &found {
            eprintln!("[flint] performance set: held back, {}", clash.summary(true));
        }
        staged.retain(|s| !culprits.contains(&s.entry.file_name));
    }
}

#[allow(clippy::too_many_arguments)]
pub(crate) async fn install_batch_as(
    app: &AppHandle,
    state: &AppState,
    job: &str,
    profile_id: &str,
    items: Vec<InstallItem>,
    world: Option<String>,
    enable_live: bool,
    in_game: bool,
) -> CmdResult<Value> {
    let profile = find_profile(state, profile_id)?;
    let items: Vec<InstallItem> = items.into_iter().take(60).collect();
    can_change(state, profile_id, items.iter().map(|i| i.kind.as_deref().unwrap_or("mod")), in_game)?;
    let staging = state.paths.profile_dir(profile_id).join(format!(".flint-staging-{job}"));
    std::fs::create_dir_all(&staging).map_err(err("Could not prepare the download"))?;
    let total = items.len();

    // Several files are fetched at once (Settings → Storage's limit, at most MODRINTH_MAX): each takes a request or two
    // to Modrinth and a download, and a batch such as a new profile's performance set (seven mods) spent about 4 s on them
    // one after another. Each file is still verified, the batch is still all-or-nothing, and `staged` keeps its order.
    // With several at once the job counts finished files instead of one file's bytes.
    let parallel = crate::storage::modrinth_download_limit(&crate::data::load_settings(state));
    let quiet = total > 1 && parallel > 1;
    let finished = std::sync::atomic::AtomicUsize::new(0);
    if quiet {
        state.jobs.update(app, job, false, |j| {
            j.state = "running".into();
            j.stage = "Downloading".into();
            j.items_done = 0;
            j.items_total = total;
        });
    }
    // Every item's version and project come in two bulk requests instead of two round trips each (`stage_item` finds them
    // in memory; anything missing there is looked up, and reported, as before).
    let ids: Vec<String> = items.iter().map(|i| i.version_id.clone()).filter(|id| !curseforge::is_ref(id)).collect();
    state.modrinth.prefetch(&state.http, Bulk::Versions, &ids).await;
    let mut projects = Vec::new();
    for id in ids.iter().filter(|_| !bench_serial()) {
        if let Some(project) = state.modrinth.cached_value(&format!("/version/{id}"), VERSIONS_TTL).and_then(|v| v["project_id"].as_str().map(str::to_owned)) {
            projects.push(project);
        }
    }
    state.modrinth.prefetch(&state.http, Bulk::Projects, &projects).await;
    let batch = Batch { app, state, job, profile: &profile, profile_id, staging: &staging, world: &world, quiet };
    let staged: CmdResult<Vec<Staged>> = async {
        use futures_util::{StreamExt, TryStreamExt};
        let (batch, finished) = (&batch, &finished);
        // Made in a loop rather than by a stream's closure, whose borrowing futures Rust can't prove Send for every
        // lifetime; none starts before `buffered` polls it.
        let mut each = Vec::with_capacity(total);
        for (index, item) in items.iter().enumerate() {
            each.push(async move {
                if !quiet {
                    state.jobs.update(app, job, false, |j| {
                        j.state = "running".into();
                        j.stage = "Checking compatibility".into();
                        j.items_done = index;
                        j.items_total = total;
                    });
                }
                let out = stage_item(batch, item).await?;
                if quiet {
                    let done = finished.fetch_add(1, std::sync::atomic::Ordering::Relaxed) + 1;
                    state.jobs.update(app, job, false, |j| j.items_done = done);
                }
                Ok::<_, String>((index, out))
            });
        }
        // As each finishes, so a large file early in the list never holds back the ones after it (an ordered buffer
        // starts the next file only once those before it are out), then put back in the list's order.
        let mut found: Vec<(usize, (Staged, Option<crate::ornithe::Evidence>))> = futures_util::stream::iter(each).buffer_unordered(parallel).try_collect().await?;
        found.sort_by_key(|(index, _)| *index);
        with_osl(batch, found.into_iter().map(|(_, staged)| staged).collect()).await
    }
    .await;

    let staged = match staged.and_then(|s| fits_with_mods(state, &profile, profile_id, s)) {
        Ok(s) => s,
        Err(e) => {
            let _ = std::fs::remove_dir_all(&staging);
            return Err(e);
        }
    };

    state.jobs.update(app, job, false, |j| {
        j.stage = "Installing".into();
        j.items_done = total;
    });
    let _guard = state.file_lock.lock().await;
    let outcome = commit_staged(state, profile_id, staged, enable_live, in_game);
    let _ = std::fs::remove_dir_all(&staging);
    outcome
}

/// Moves a batch's verified downloads into the profile and records them (under the file lock). Whether the profile's game
/// runs is looked at again here, as it may have started or closed during the download: while it runs, only packs go in, live.
fn commit_staged(state: &AppState, profile_id: &str, staged: Vec<Staged>, enable_live: bool, in_game: bool) -> CmdResult<Value> {
    let live = can_change(state, profile_id, staged.iter().map(|s| s.entry.kind.as_str()), in_game)?;
    let mut manifest = load(state, profile_id);
    if live && !in_game {
        // The launcher's Library while the game runs: a mod already in the profile (an update, or another version of it)
        // would replace a jar the game has loaded and locked. Nothing goes in then; a new mod does.
        if let Some(s) = staged.iter().find(|s| s.entry.kind == "mod" && manifest.iter().any(|m| m.kind == "mod" && m.project_id == s.entry.project_id)) {
            return Err(format!("{} is already in this profile. Close Minecraft to change its version.", s.entry.title));
        }
    }
    let mut restart = false;
    let mut placed = Vec::new();
    // What went where, for the in-game Library's cards (`kind`, `projectId`, `fileName`).
    let mut files: Vec<Value> = Vec::new();
    let mut notes: Vec<livepacks::Note> = Vec::new();
    // A step failing partway stops the batch, but what already went in is still recorded below: returning at once left
    // placed files unlisted (shown as hand-added) and moved-aside old versions listed but missing.
    let mut failure: Option<String> = None;
    macro_rules! or_stop {
        ($step:expr) => {
            match $step {
                Ok(value) => value,
                Err(error) => {
                    failure = Some(error);
                    break;
                }
            }
        };
    }
    for s in staged {
        or_stop!(std::fs::create_dir_all(&s.dir).map_err(err("Could not create the content folder")));
        let mut entry = s.entry;
        if live && entry.kind == "mod" {
            // A mod added while its game runs (the in-game Library): Fabric loads it at the next start. It only ever goes in
            // as a new file: a project already in the profile, or a jar of the same name, is left as it is (the running game
            // may have it loaded, and Windows keeps a loaded jar locked).
            let present = manifest.iter().any(|m| m.kind == "mod" && m.project_id == entry.project_id) || s.dir.join(&entry.file_name).exists();
            if present {
                continue;
            }
            or_stop!(livepacks::place(&s.staged, &s.dir, &entry.file_name));
            ingame::note_added(profile_id, &entry.file_name);
            restart = true;
            files.push(json!({ "kind": entry.kind, "projectId": entry.project_id, "fileName": entry.file_name, "title": entry.title }));
            placed.push(entry.title.clone());
            manifest.push(entry);
            continue;
        }
        if live {
            // The running game may have the old file of this project (or one of the same name) open or turned on: it stays
            // where it is, and the new file takes a name nothing in the folder has.
            let name = livepacks::free_name(&s.dir, &entry.file_name);
            or_stop!(livepacks::place(&s.staged, &s.dir, &name));
            entry.file_name = name;
            if let Some(old) = manifest.iter().find(|m| m.kind == entry.kind && m.project_id == entry.project_id && m.world == entry.world) {
                entry.pinned = old.pinned;
            }
            notes.push(livepacks::Note::added(&entry.kind, &entry.file_name, &entry.title, entry.world.as_deref(), enable_live));
            manifest.retain(|m| !(m.kind == entry.kind && m.project_id == entry.project_id && m.world == entry.world));
            files.push(json!({ "kind": entry.kind, "projectId": entry.project_id, "fileName": entry.file_name, "title": entry.title }));
            placed.push(entry.title.clone());
            manifest.push(entry);
            continue;
        }
        let mut keep_disabled = false;
        // The old version's file moved to the backups (backup, where it was), put back if the new one can't go in.
        let mut moved_aside: Option<(PathBuf, PathBuf)> = None;
        if let Some(old) = manifest.iter().find(|m| m.kind == entry.kind && m.project_id == entry.project_id && m.world == entry.world).cloned() {
            keep_disabled = s.dir.join(format!("{}{DISABLED}", old.file_name)).exists();
            let backups = backup_dir(state, profile_id, &entry.kind);
            let _ = std::fs::create_dir_all(&backups);
            // Also when the new version has the same file name (packs and shaders often keep theirs): the old file is the
            // Roll back copy `previous` points at, so it must not simply be overwritten below.
            for candidate in [old.file_name.clone(), format!("{}{DISABLED}", old.file_name)] {
                let path = s.dir.join(&candidate);
                if path.exists() && std::fs::rename(&path, backups.join(&old.file_name)).is_ok() {
                    moved_aside = Some((backups.join(&old.file_name), path));
                }
            }
            let mut prev = old.clone();
            prev.previous = None;
            entry.pinned = old.pinned;
            // Another build of a mod already there, put in because something new needs it (Sodium 0.9.2 for Iris): it
            // stays whose it was (the performance set's, or the player's own pick).
            if entry.source == "dependency" && !old.source.is_empty() {
                entry.source = old.source.clone();
                entry.reason = old.reason.clone();
            }
            entry.previous = Some(Box::new(prev));
        }
        let target = if keep_disabled { s.dir.join(format!("{}{DISABLED}", entry.file_name)) } else { s.dir.join(&entry.file_name) };
        // A jar the player added under this name is kept, not overwritten. Only in `mods`: Iris
        // lists every folder in `shaderpacks` as a shader pack, so a kept-files folder would show.
        let tracked = manifest.iter().any(|m| m.kind == entry.kind && m.world == entry.world && m.file_name == entry.file_name);
        let moved_in = (if entry.kind == "mod" && !tracked && target.exists() { set_aside(&target).map(|_| ()) } else { Ok(()) })
            .and_then(|()| std::fs::rename(&s.staged, &target).map_err(err("Could not move the file into the profile")));
        if moved_in.is_err() {
            // The installed version stays as it was, still listed and in place.
            if let Some((backup, original)) = moved_aside {
                let _ = std::fs::rename(backup, original);
            }
        }
        or_stop!(moved_in);
        manifest.retain(|m| !(m.kind == entry.kind && m.project_id == entry.project_id && m.world == entry.world));
        files.push(json!({ "kind": entry.kind, "projectId": entry.project_id, "fileName": entry.file_name, "title": entry.title }));
        placed.push(entry.title.clone());
        manifest.push(entry);
    }
    let present: HashSet<String> = manifest.iter().map(|m| m.project_id.clone()).collect();
    for entry in manifest.iter_mut() {
        entry.requires.retain(|r| present.contains(r));
    }
    save(state, profile_id, &manifest)?;
    if let Some(error) = failure {
        return Err(error);
    }
    if !live {
        return Ok(json!({ "installed": placed, "failed": [], "files": files }));
    }
    // The files are in: a game that misses the message still lists them when its pack screen opens.
    if !notes.is_empty() {
        if let Err(error) = livepacks::tell_game(&state.paths.profile_dir(profile_id), &notes) {
            eprintln!("[flint] couldn't tell the running game about new packs: {error}");
        }
    }
    let kinds: HashSet<&str> = notes.iter().map(|n| n.kind.as_str()).collect();
    Ok(json!({
        "installed": placed,
        "failed": [],
        "files": files,
        "live": {
            "enable": enable_live && kinds.iter().any(|k| *k != "datapack"),
            "datapack": kinds.contains("datapack"),
            "applies": livepacks::game_applies(state, profile_id),
            // A mod went in: it applies the next time the profile starts.
            "restart": restart,
        },
    }))
}

/// Moves a file Flint didn't install (one the player added by hand) into `.flint-replaced` beside
/// it, so an install with the same file name doesn't silently overwrite it. Returns where it went.
fn set_aside(path: &Path) -> CmdResult<PathBuf> {
    let (Some(dir), Some(name)) = (path.parent(), path.file_name().and_then(|n| n.to_str())) else {
        return Err("Could not keep the file being replaced".into());
    };
    let folder = dir.join(REPLACED);
    std::fs::create_dir_all(&folder).map_err(err("Could not keep the file being replaced"))?;
    let (stem, ext) = name.rsplit_once('.').map(|(s, e)| (s, format!(".{e}"))).unwrap_or((name, String::new()));
    let kept = std::iter::once(name.to_owned())
        .chain((2u32..).map(|n| format!("{stem} ({n}){ext}")))
        .map(|candidate| folder.join(candidate))
        .find(|candidate| !candidate.exists())
        .expect("an unused name exists");
    std::fs::rename(path, &kept).map_err(err("Could not keep the file being replaced"))?;
    eprintln!("[flint] {name} wasn't installed by Flint; moved it to {REPLACED}/{} before installing a file with the same name", kept.file_name().unwrap_or_default().to_string_lossy());
    Ok(kept)
}

/// `enable_live`: while the profile's game runs, also turn the packs installed on in it. Off unless asked (owner, 1.0.4):
/// an install goes into the folder and the player turns it on.
#[tauri::command]
pub async fn content_install(
    app: AppHandle,
    state: State<'_, AppState>,
    profile_id: String,
    title: String,
    items: Vec<InstallItem>,
    world: Option<String>,
    enable_live: Option<bool>,
) -> CmdResult<String> {
    let profile = find_profile(&state, &profile_id)?;
    // While the game runs, packs go in live and a new mod applies at its next start.
    can_change(&state, &profile_id, items.iter().map(|i| i.kind.as_deref().unwrap_or("mod")), false)?;
    if items.is_empty() {
        return Err("Nothing to install.".into());
    }
    let (id, _) = state.jobs.create(&app, "install", Some(&profile.id), &title, items.len());
    jobs::spawn(&app, id.clone(), move |app, job| async move {
        let state = app.state::<AppState>();
        install_batch(&app, &state, &job, &profile_id, items, world, enable_live.unwrap_or(false)).await
    });
    Ok(id)
}

/// Onboarding installs mods inline and waits for the result.
#[tauri::command]
pub async fn mods_install(app: AppHandle, state: State<'_, AppState>, profile_id: String, items: Vec<InstallItem>) -> CmdResult<Value> {
    find_profile(&state, &profile_id)?;
    let (job, _) = state.jobs.create(&app, "install", Some(&profile_id), "Mods for your new profile", items.len());
    let outcome = install_batch(&app, &state, &job, &profile_id, items, None, false).await;
    state.jobs.finish(&app, &job, &outcome);
    outcome
}

// ---------- listing ----------

fn file_info(path: &Path) -> (u64, u64) {
    std::fs::metadata(path)
        .map(|m| {
            let modified = m.modified().ok().and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok()).map(|d| d.as_secs()).unwrap_or(0);
            (if m.is_dir() { 0 } else { m.len() }, modified)
        })
        .unwrap_or((0, 0))
}

fn scan(dir: &Path, kind: &str) -> Vec<(String, bool, bool)> {
    let Ok(entries) = std::fs::read_dir(dir) else { return Vec::new() };
    let mut out: Vec<(String, bool, bool)> = entries
        .flatten()
        .filter_map(|e| {
            let name = e.file_name().into_string().ok()?;
            if name.starts_with('.') {
                return None;
            }
            let is_dir = e.path().is_dir();
            let lower = name.to_ascii_lowercase();
            let (base, enabled) = match lower.strip_suffix(DISABLED) {
                Some(_) => (name[..name.len() - DISABLED.len()].to_owned(), false),
                None => (name.clone(), true),
            };
            let base_lower = base.to_ascii_lowercase();
            let ok = match kind {
                // Flint's own runtime is managed by Flint (Settings), not listed as profile content.
                "mod" => !is_dir && base_lower.ends_with(".jar") && base != crate::runtime::FILE_NAME,
                _ => is_dir || base_lower.ends_with(".zip"),
            };
            ok.then_some((base, enabled, is_dir))
        })
        .collect();
    out.sort_by_key(|a| a.0.to_lowercase());
    out
}

#[derive(Serialize, Deserialize, Clone, Default)]
#[serde(rename_all = "camelCase")]
struct Identified {
    size: u64,
    modified: u64,
    sha512: String,
    #[serde(default)]
    info: Option<Value>,
}

fn identified_path(state: &AppState, id: &str) -> PathBuf {
    state.paths.profile_dir(id).join(".flint-identified.json")
}

/// `target` (mods only): the profile, to say of each jar Flint didn't install whether it can run there (`custommods::issue`).
fn list_kind(
    state: &AppState,
    profile_id: &str,
    kind: &str,
    world: Option<&str>,
    manifest: &[ContentEntry],
    identified: &HashMap<String, Identified>,
    target: Option<&crate::custommods::Target>,
) -> Vec<Value> {
    let Ok(dir) = kind_dir(state, profile_id, kind, world) else { return Vec::new() };
    let files = scan(&dir, kind);
    let tracked: Vec<&ContentEntry> = manifest.iter().filter(|m| m.kind == kind && m.world.as_deref() == world).collect();
    let backups = backup_dir(state, profile_id, kind);
    let mut out = Vec::new();
    for entry in &tracked {
        let found = files.iter().find(|f| f.0 == entry.file_name);
        let (size, modified) = file_info(&dir.join(&entry.file_name));
        out.push(json!({
            "kind": kind,
            "fileName": entry.file_name,
            "title": entry.title,
            "projectId": entry.project_id,
            "versionId": entry.version_id,
            "versionNumber": entry.version_number,
            "iconUrl": entry.icon_url,
            "slug": entry.slug,
            "source": entry.source,
            "reason": entry.reason,
            "size": if size > 0 { size } else { entry.size },
            "modified": modified,
            "enabled": found.is_none_or(|f| f.1),
            "missing": found.is_none(),
            "tracked": true,
            "world": entry.world,
            "requires": entry.requires,
            "installedAt": entry.installed_at,
            "canRollback": entry.previous.as_ref().is_some_and(|p| backups.join(&p.file_name).exists()),
            "previousVersion": entry.previous.as_ref().map(|p| p.version_number.clone()),
            "pinned": entry.pinned,
            // The jar's own logo: shown when there's no Modrinth icon, or it can't load (offline).
            "localIcon": (kind == "mod").then(|| crate::modicons::url(profile_id, &entry.file_name)),
        }));
    }
    let real_name = |name: &str, enabled: bool| if enabled { name.to_owned() } else { format!("{name}{DISABLED}") };
    if kind == "mod" {
        let untracked: Vec<PathBuf> = files.iter().filter(|f| !f.2 && !tracked.iter().any(|t| t.file_name == f.0)).map(|f| dir.join(real_name(&f.0, f.1))).collect();
        crate::modicons::warm(&untracked);
    }
    for (name, enabled, is_dir) in files {
        if tracked.iter().any(|t| t.file_name == name) {
            continue;
        }
        let real = real_name(&name, enabled);
        let (size, modified) = file_info(&dir.join(&real));
        let looked = identified.get(&format!("{kind}/{}/{name}", world.unwrap_or("-"))).filter(|i| i.size == size && i.modified == modified);
        let info = looked.and_then(|i| i.info.clone());
        // A jar Modrinth hasn't named (added by hand, imported, CurseForge-only) still shows its own name and version.
        let jar = if kind == "mod" && !is_dir { crate::modicons::jar_info(&dir.join(&real)) } else { Default::default() };
        // A jar of the player's own (Modrinth doesn't know it) is marked as theirs, with why it can't run here if it can't
        // (made for another Minecraft, not a Fabric mod, damaged...).
        let issue = target.filter(|_| kind == "mod" && !is_dir).and_then(|t| crate::custommods::issue(&dir.join(&real), t));
        out.push(json!({
            "kind": kind,
            "fileName": name,
            "title": info
                .as_ref()
                .and_then(|i| i["title"].as_str())
                .map(str::to_owned)
                .or(jar.name)
                .unwrap_or_else(|| name.trim_end_matches(".jar").trim_end_matches(".zip").to_owned()),
            "projectId": info.as_ref().map(|i| i["projectId"].clone()),
            "versionId": info.as_ref().map(|i| i["versionId"].clone()),
            "versionNumber": info.as_ref().map(|i| i["versionNumber"].clone()).filter(|v| !v.is_null()).or(jar.version.map(Value::from)),
            "iconUrl": info.as_ref().map(|i| i["iconUrl"].clone()),
            "localIcon": (kind == "mod" && !is_dir).then(|| crate::modicons::url(profile_id, &name)),
            "source": "manual",
            "size": size,
            "modified": modified,
            "enabled": enabled,
            "missing": false,
            "tracked": false,
            "folder": is_dir,
            "world": world,
            "requires": [],
            "identified": info.is_some(),
            // Modrinth was asked about this very file and doesn't know it.
            "custom": kind == "mod" && !is_dir && looked.is_some() && info.is_none(),
            "issue": issue,
            "pinned": false,
        }));
    }
    out
}

pub fn worlds(state: &AppState, profile_id: &str) -> Vec<Value> {
    let saves = state.paths.profile_dir(profile_id).join("saves");
    let Ok(entries) = std::fs::read_dir(&saves) else { return Vec::new() };
    let mut out: Vec<Value> = entries
        .flatten()
        .filter(|e| e.path().join("level.dat").is_file())
        .filter_map(|e| {
            let name = e.file_name().into_string().ok()?;
            let (_, modified) = file_info(&e.path().join("level.dat"));
            let icon = std::fs::read(e.path().join("icon.png"))
                .ok()
                .filter(|b| b.len() < 64 * 1024 && b.starts_with(b"\x89PNG"))
                .map(|b| format!("data:image/png;base64,{}", STANDARD.encode(b)));
            let datapacks = std::fs::read_dir(e.path().join("datapacks")).map(|d| d.flatten().filter(|x| !x.file_name().to_string_lossy().starts_with('.')).count()).unwrap_or(0);
            Some(json!({ "id": name, "name": name, "lastPlayed": modified, "icon": icon, "datapacks": datapacks }))
        })
        .collect();
    out.sort_by(|a, b| b["lastPlayed"].as_u64().cmp(&a["lastPlayed"].as_u64()));
    out
}

#[tauri::command]
pub async fn content_list(app: AppHandle, profile_id: String) -> CmdResult<Value> {
    crate::data::blocking(&app, move |state| list_content(state, &profile_id)).await?
}

/// Everything installed in a profile. Reads folders and world icons, so commands run it off the main thread.
pub fn list_content(state: &AppState, profile_id: &str) -> CmdResult<Value> {
    let profile = find_profile(state, profile_id)?;
    forget_deleted(state, profile_id);
    let manifest = load(state, profile_id);
    let identified: HashMap<String, Identified> = read_json(&identified_path(state, profile_id));
    let worlds = worlds(state, profile_id);
    let datapacks: Vec<Value> = worlds
        .iter()
        .flat_map(|w| list_kind(state, profile_id, "datapack", w["id"].as_str(), &manifest, &identified, None))
        .collect();
    let target = crate::custommods::Target::of(&profile);
    let mut mods = list_kind(state, profile_id, "mod", None, &manifest, &identified, takes_mods(&profile).then_some(&target));
    // Mods the in-game Library marked while their game ran: they go when it ends (ingame::settle_pending).
    let pending = ingame::pending_names(state, profile_id);
    // Mods put in while it runs (either Library): they apply at its next start.
    let added = if livepacks::running(state, profile_id) { ingame::added_names(profile_id) } else { HashSet::new() };
    if !pending.is_empty() || !added.is_empty() {
        for m in mods.iter_mut() {
            if m["fileName"].as_str().is_some_and(|n| pending.contains(n)) {
                m["pendingRemoval"] = json!(true);
            } else if m["fileName"].as_str().is_some_and(|n| added.contains(n)) {
                m["pendingAdd"] = json!(true);
            }
        }
    }
    let iris = mods.iter().any(|m| m["projectId"] == IRIS || m["fileName"].as_str().is_some_and(|n| n.to_ascii_lowercase().starts_with("iris")));
    Ok(json!({
        "profileId": profile.id,
        "mods": mods,
        "resourcepacks": list_kind(state, profile_id, "resourcepack", None, &manifest, &identified, None),
        "shaders": list_kind(state, profile_id, "shader", None, &manifest, &identified, None),
        "datapacks": datapacks,
        "worlds": worlds,
        "running": state.running.lock().unwrap().contains_key(profile_id),
        "irisInstalled": iris,
    }))
}

/// Content the player deleted from the profile's folders themselves (in the file manager, say) is forgotten, as Remove
/// would: the launcher's list follows the folders. Neither the file nor its switched-off copy (`.disabled`) is there: the
/// entry and its rollback copy go. Only while nothing else changes the profile's files (an install, update, rollback or
/// folder move holds the file lock while its files are on their way), and only while the profile's folder is there (a
/// drive that isn't plugged in forgets nothing).
fn forget_deleted(state: &AppState, profile_id: &str) {
    let Ok(_guard) = state.file_lock.try_lock() else { return };
    if !state.paths.profile_dir(profile_id).is_dir() {
        return;
    }
    let mut manifest = load(state, profile_id);
    let before = manifest.len();
    let mut backups = Vec::new();
    manifest.retain(|e| {
        let Ok(dir) = kind_dir(state, profile_id, &e.kind, e.world.as_deref()) else { return true };
        let there = dir.join(&e.file_name).exists() || dir.join(format!("{}{DISABLED}", e.file_name)).exists();
        if !there {
            if let Some(previous) = &e.previous {
                backups.push(backup_dir(state, profile_id, &e.kind).join(&previous.file_name));
            }
        }
        there
    });
    if manifest.len() == before {
        return;
    }
    if save(state, profile_id, &manifest).is_ok() {
        for backup in backups {
            let _ = std::fs::remove_file(backup);
        }
    }
}

fn sha512_file(path: &Path) -> Option<String> {
    use std::io::Read;
    let mut file = std::fs::File::open(path).ok()?;
    let mut hasher = Sha512::new();
    let mut buf = vec![0u8; 64 * 1024];
    loop {
        let n = file.read(&mut buf).ok()?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Some(hex::encode(hasher.finalize()))
}

/// Looks up files the user added by hand using their SHA-512 hash, so they show real names and icons.
#[tauri::command]
pub async fn content_identify(state: State<'_, AppState>, profile_id: String) -> CmdResult<Value> {
    find_profile(&state, &profile_id)?;
    let identified = identify(&state, &profile_id).await?;
    Ok(json!({ "identified": identified }))
}

/// Every content folder of a profile: mods, resource packs, shader packs and each world's data packs.
fn content_targets(state: &AppState, profile_id: &str) -> Vec<(String, Option<String>)> {
    let mut targets: Vec<(String, Option<String>)> = vec![("mod".into(), None), ("resourcepack".into(), None), ("shader".into(), None)];
    targets.extend(worlds(state, profile_id).into_iter().filter_map(|w| w["id"].as_str().map(|id| ("datapack".to_owned(), Some(id.to_owned())))));
    targets
}

/// Hashes the files Flint didn't install (once per version of each file) and asks Modrinth which project each one
/// is. Files in Flint's records without a project (pinned before Modrinth knew them) are asked about again, and
/// filled in when Modrinth knows them now. Returns how many hand-added files Modrinth knows.
async fn identify(state: &AppState, profile_id: &str) -> CmdResult<usize> {
    let manifest = load(state, profile_id);
    let mut identified: HashMap<String, Identified> = read_json(&identified_path(state, profile_id));
    let mut pending: Vec<(String, String)> = Vec::new();
    let mut to_hash: Vec<(String, PathBuf, u64, u64)> = Vec::new();
    for (kind, world) in content_targets(state, profile_id) {
        let Ok(dir) = kind_dir(state, profile_id, &kind, world.as_deref()) else { continue };
        for (name, enabled, is_dir) in scan(&dir, &kind) {
            if is_dir || manifest.iter().any(|m| m.kind == kind && m.file_name == name && m.world == world) {
                continue;
            }
            let real = dir.join(if enabled { name.clone() } else { format!("{name}{DISABLED}") });
            let (size, modified) = file_info(&real);
            let key = format!("{kind}/{}/{name}", world.as_deref().unwrap_or("-"));
            if identified.get(&key).is_some_and(|i| i.size == size && i.modified == modified) {
                continue;
            }
            if size > jobs::UNLISTED_MAX {
                continue;
            }
            to_hash.push((key, real, size, modified));
        }
    }
    // Hashed a few at a time, each on a blocking thread: an imported profile's jars one after another took about 100 ms
    // per 50 MB.
    let hashers = std::thread::available_parallelism().map_or(1, |n| n.get()).clamp(1, 4);
    let hashed: Vec<Option<String>> = {
        use futures_util::StreamExt;
        // Each starts only when `buffered` first polls it, so no more than `hashers` run at once.
        let each: Vec<_> = to_hash
            .iter()
            .map(|(_, path, _, _)| {
                let path = path.clone();
                async move { tokio::task::spawn_blocking(move || sha512_file(&path)).await.ok().flatten() }
            })
            .collect();
        futures_util::stream::iter(each).buffered(hashers).collect().await
    };
    for ((key, _, size, modified), hash) in to_hash.into_iter().zip(hashed) {
        let Some(hash) = hash else { continue };
        identified.insert(key.clone(), Identified { size, modified, sha512: hash.clone(), info: None });
        pending.push((key, hash));
    }
    let unknown: Vec<String> = manifest.iter().filter(|m| m.project_id.is_empty() && !m.sha512.is_empty()).map(|m| m.sha512.clone()).collect();
    if !pending.is_empty() || !unknown.is_empty() {
        let hashes: Vec<&str> = pending.iter().map(|(_, h)| h.as_str()).chain(unknown.iter().map(String::as_str)).collect();
        let mut found = serde_json::Map::new();
        for chunk in hashes.chunks(200) {
            let answer = state.modrinth.post(&state.http, "/version_files", &json!({ "hashes": chunk, "algorithm": "sha512" }), "Couldn't identify files").await?;
            found.extend(answer.as_object().cloned().unwrap_or_default());
        }
        let ids: Vec<String> = found.values().filter_map(|v| v["project_id"].as_str().map(str::to_owned)).collect::<HashSet<_>>().into_iter().collect();
        let projects = if ids.is_empty() {
            json!([])
        } else {
            state
                .modrinth
                .get_fresh(&state.http, &format!("/projects?ids={}", encode(&json!(ids).to_string())), PROJECT_TTL, "Couldn't load projects")
                .await
                .unwrap_or_else(|_| json!([]))
        };
        let project_of = |v: &Value| projects.as_array().and_then(|l| l.iter().find(|p| p["id"] == v["project_id"])).cloned();
        for (key, hash) in &pending {
            let Some(v) = found.get(hash) else { continue };
            let project = project_of(v);
            if let Some(entry) = identified.get_mut(key) {
                entry.info = Some(json!({
                    "projectId": v["project_id"],
                    "versionId": v["id"],
                    "versionNumber": v["version_number"],
                    "title": project.as_ref().map(|p| p["title"].clone()),
                    "iconUrl": project.as_ref().map(|p| p["icon_url"].clone()),
                }));
            }
        }
        if unknown.iter().any(|h| found.contains_key(h)) {
            let _guard = state.file_lock.lock().await;
            let mut manifest = load(state, profile_id);
            for entry in manifest.iter_mut().filter(|m| m.project_id.is_empty()) {
                let Some(v) = found.get(&entry.sha512) else { continue };
                let project = project_of(v);
                entry.project_id = v["project_id"].as_str().unwrap_or_default().to_owned();
                entry.version_id = v["id"].as_str().unwrap_or_default().to_owned();
                entry.version_number = v["version_number"].as_str().unwrap_or_default().to_owned();
                if let Some(p) = project {
                    entry.title = p["title"].as_str().unwrap_or(&entry.title).to_owned();
                    entry.slug = p["slug"].as_str().unwrap_or_default().to_owned();
                    entry.icon_url = p["icon_url"].as_str().map(str::to_owned);
                }
            }
            save(state, profile_id, &manifest)?;
        }
    }
    write_json(&identified_path(state, profile_id), &identified)?;
    Ok(identified.values().filter(|i| i.info.is_some()).count())
}

// ---------- changing installed content ----------

#[tauri::command]
pub async fn content_set_enabled(state: State<'_, AppState>, profile_id: String, file_names: Vec<String>, enabled: bool) -> CmdResult<()> {
    find_profile(&state, &profile_id)?;
    // Only mods are switched here, and they need a restart.
    livepacks::check_kinds(&state, &profile_id, ["mod"])?;
    let _guard = state.file_lock.lock().await;
    let dir = state.paths.profile_dir(&profile_id).join("mods");
    for name in file_names.iter().take(500) {
        let name = safe_name(name)?;
        if !name.to_ascii_lowercase().ends_with(".jar") {
            return Err("Only Fabric mods can be switched on and off. Other content is chosen inside Minecraft.".into());
        }
        let on = dir.join(name);
        let off = dir.join(format!("{name}{DISABLED}"));
        let (from, to) = if enabled { (&off, &on) } else { (&on, &off) };
        if from.exists() {
            std::fs::rename(from, to).map_err(err("Could not change the mod"))?;
        } else if !to.exists() {
            return Err(format!("{name} is missing from this profile"));
        }
    }
    Ok(())
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ContentRef {
    kind: String,
    file_name: String,
    #[serde(default)]
    world: Option<String>,
}

/// Removes content. While the profile's game runs, packs can still be removed (mods need a restart): the game is told, so
/// they leave its lists. A pack the game holds open (one turned on, on Windows) can't be deleted; that says what to do.
#[tauri::command]
pub async fn content_remove(state: State<'_, AppState>, profile_id: String, items: Vec<ContentRef>) -> CmdResult<()> {
    find_profile(&state, &profile_id)?;
    livepacks::check_kinds(&state, &profile_id, items.iter().map(|i| i.kind.as_str()))?;
    let _guard = state.file_lock.lock().await;
    remove_items(&state, &profile_id, &items)
}

fn remove_items(state: &AppState, profile_id: &str, items: &[ContentRef]) -> CmdResult<()> {
    remove_items_as(state, profile_id, items, false)
}

/// Takes out mods put in while the profile's game runs (`ingame::added_names`): that game never loaded them, so their jars
/// aren't open or locked and they go at once.
pub(crate) fn remove_fresh_mods(state: &AppState, profile_id: &str, items: &[ContentRef]) -> CmdResult<()> {
    remove_items_as(state, profile_id, items, true)
}

fn remove_items_as(state: &AppState, profile_id: &str, items: &[ContentRef], fresh_mods: bool) -> CmdResult<()> {
    let live = livepacks::check_kinds(state, profile_id, items.iter().map(|i| i.kind.as_str()).filter(|k| !(fresh_mods && *k == "mod")))?
        || fresh_mods && livepacks::running(state, profile_id);
    let mut manifest = load(state, profile_id);
    let mut notes: Vec<livepacks::Note> = Vec::new();
    let mut outcome = Ok(());
    for item in items.iter().take(500) {
        let name = safe_name(&item.file_name)?.to_owned();
        let dir = kind_dir(state, profile_id, &item.kind, item.world.as_deref())?;
        let gone = (|| {
            for candidate in [name.clone(), format!("{name}{DISABLED}")] {
                let path = dir.join(&candidate);
                if path.parent() != Some(dir.as_path()) {
                    return Err("Unsafe path".to_owned());
                }
                let removed = if path.is_dir() {
                    std::fs::remove_dir_all(&path)
                } else if path.exists() {
                    std::fs::remove_file(&path)
                } else {
                    Ok(())
                };
                removed.map_err(|e| if live { livepacks::removal_error(&item.kind, &e) } else { format!("Could not remove it: {e}") })?;
            }
            Ok(())
        })();
        if let Err(e) = gone {
            // What was removed before it stays removed, and is recorded (and told to the game) below.
            outcome = Err(e);
            break;
        }
        let entry = manifest.iter().find(|m| m.kind == item.kind && m.file_name == name && m.world == item.world);
        let title = entry.map(|e| e.title.clone()).unwrap_or_default();
        if let Some(prev) = entry.and_then(|e| e.previous.as_ref()) {
            let _ = std::fs::remove_file(backup_dir(state, profile_id, &item.kind).join(&prev.file_name));
        }
        manifest.retain(|m| !(m.kind == item.kind && m.file_name == name && m.world == item.world));
        // The game is told about packs only (a mod it never loaded just goes).
        if live && item.kind != "mod" {
            notes.push(livepacks::Note::removed(&item.kind, &name, &title, item.world.as_deref()));
        }
    }
    save(state, profile_id, &manifest)?;
    if !notes.is_empty() {
        if let Err(error) = livepacks::tell_game(&state.paths.profile_dir(profile_id), &notes) {
            eprintln!("[flint] couldn't tell the running game about removed packs: {error}");
        }
    }
    outcome
}

/// "Show in folder" for one installed item: opens its folder with that file (or folder pack) selected, whether it is on
/// or switched off (`.disabled`). When the file is gone, the folder opens as before.
#[tauri::command]
pub fn content_reveal(app: AppHandle, state: State<'_, AppState>, profile_id: String, item: ContentRef) -> CmdResult<()> {
    use tauri_plugin_opener::OpenerExt;
    find_profile(&state, &profile_id)?;
    let dir = kind_dir(&state, &profile_id, &item.kind, item.world.as_deref())?;
    match reveal_target(&dir, safe_name(&item.file_name)?) {
        Some(path) => app.opener().reveal_item_in_dir(&path).map_err(err("Could not show the file")),
        None => {
            std::fs::create_dir_all(&dir).map_err(err("Could not open the folder"))?;
            app.opener().open_path(dir.display().to_string(), None::<&str>).map_err(err("Could not open the folder"))
        }
    }
}

/// The file "Show in folder" selects: the item itself, else its switched-off copy. Only ever a direct child of `dir`.
fn reveal_target(dir: &Path, name: &str) -> Option<PathBuf> {
    [name.to_owned(), format!("{name}{DISABLED}")]
        .into_iter()
        .map(|candidate| dir.join(candidate))
        .find(|path| path.parent() == Some(dir) && path.exists())
}

#[tauri::command]
pub async fn content_rollback(state: State<'_, AppState>, profile_id: String, kind: String, project_id: String, world: Option<String>) -> CmdResult<()> {
    find_profile(&state, &profile_id)?;
    ensure_not_running(&state, &profile_id)?;
    let _guard = state.file_lock.lock().await;
    let mut manifest = load(&state, &profile_id);
    let index = manifest.iter().position(|m| m.kind == kind && m.project_id == project_id && m.world == world).ok_or("Nothing to roll back")?;
    let current = manifest[index].clone();
    let previous = current.previous.clone().ok_or("There's no earlier version saved")?;
    let dir = kind_dir(&state, &profile_id, &kind, world.as_deref())?;
    let backup = backup_dir(&state, &profile_id, &kind).join(&previous.file_name);
    if !backup.exists() {
        return Err("The earlier file was removed, so it can't be restored.".into());
    }
    let disabled = dir.join(format!("{}{DISABLED}", current.file_name)).exists();
    for candidate in [current.file_name.clone(), format!("{}{DISABLED}", current.file_name)] {
        let _ = std::fs::remove_file(dir.join(candidate));
    }
    let restored = if disabled { format!("{}{DISABLED}", previous.file_name) } else { previous.file_name.clone() };
    std::fs::rename(&backup, dir.join(restored)).map_err(err("Could not restore the earlier version"))?;
    // A pin belongs to the item, not to one of its versions.
    manifest[index] = ContentEntry { pinned: current.pinned, ..*previous };
    save(&state, &profile_id, &manifest)
}

/// Installs Flint's performance set into a profile marked "pending", as a visible download job.
/// Mods without a build for this Minecraft version are skipped. The profile is marked "applied"
/// once Modrinth answered (even if nothing fitted); a failure (e.g. offline) leaves it pending so
/// the next install or launch tries again. Never blocks or fails a launch.
/// What the performance set installs: its own mods plus the dependencies something kept actually
/// requires (following chains). Optional extras the resolver lists (Mod Menu, for example) and
/// libraries only those extras need are left out; the player never chose them.
/// Projects already in the mods folder under any file name (`present` holds the mod ids its jars
/// declare) are left out too, so a Sodium the player added by hand never gets a second copy.
fn performance_install_items(items: &[Value], present: &HashSet<String>) -> Vec<InstallItem> {
    // The Argentum renderer (1.8.9) is Argentum and Pylon together: Argentum doesn't start without Pylon's LWJGL 3, and Pylon
    // alone only swaps the window library. When Modrinth has no usable build of one, neither goes in; the rest of the set does.
    let usable = |i: &Value| i["status"] == "ok" && i["versionId"].is_string();
    let renderer = |i: &Value| i["source"] == "flint" && ENHANCED_RENDERING_189.iter().any(|(slug, _)| i["slug"] == *slug);
    let renderer_whole = ENHANCED_RENDERING_189
        .iter()
        .all(|(slug, _)| already_present(slug, present) || items.iter().any(|i| i["source"] == "flint" && i["slug"] == *slug && usable(i)));
    let ok: Vec<&Value> = items
        .iter()
        .filter(|i| usable(i) && !already_present(i["slug"].as_str().unwrap_or_default(), present))
        .filter(|i| renderer_whole || !renderer(i))
        .collect();
    let title = |i: &Value| i["title"].as_str().unwrap_or_default().to_owned();
    let mut kept: HashSet<String> = ok.iter().filter(|i| i["source"] == "flint").map(|i| title(i)).collect();
    loop {
        let before = kept.len();
        for item in ok.iter().filter(|i| i["source"] == "dependency") {
            let parents: Vec<&str> = item["requiredByAll"].as_array().map(|a| a.iter().filter_map(Value::as_str).collect()).unwrap_or_else(|| item["requiredBy"].as_str().into_iter().collect());
            if parents.iter().any(|p| kept.contains(*p)) {
                kept.insert(title(item));
            }
        }
        if kept.len() == before {
            break;
        }
    }
    ok.into_iter()
        .filter(|i| i["source"] != "optional" && kept.contains(&title(i)))
        .filter_map(|i| {
            Some(InstallItem {
                version_id: i["versionId"].as_str()?.to_owned(),
                kind: Some("mod".into()),
                source: if i["source"] == "flint" { "flint".into() } else { "dependency".into() },
                reason: i["reason"].as_str().map(str::to_owned),
            })
        })
        .collect()
}

/// Whether a jar declaring one of the project's known mod ids is already there. Projects whose ids
/// Flint doesn't know count as absent.
fn already_present(slug: &str, present: &HashSet<String>) -> bool {
    PERFORMANCE_MOD_IDS.iter().find(|(s, _)| *s == slug).is_some_and(|(_, ids)| ids.iter().any(|id| present.contains(*id)))
}

/// The performance set's plan for a profile that is still waiting for it, from Modrinth (None: the profile doesn't get the
/// set, or Modrinth couldn't be reached). Only reads: Modrinth's answers land in its cache.
async fn plan_performance_set(state: &AppState, profile_id: &str) -> Option<(Profile, Value)> {
    let profile = find_profile(state, profile_id).ok()?;
    if profile.performance.as_deref() != Some("pending") || !takes_mods(&profile) || !crate::data::performance_mods_enabled(state) {
        return None;
    }
    // The set's projects and their versions for this Minecraft version are asked for all at once (twelve requests, well
    // inside Modrinth's limits), so the resolver below, which goes one project at a time, finds them in the Modrinth cache
    // instead of waiting for each in turn.
    let set: Vec<&(&str, &str)> = performance_set(&profile.game_version).iter().filter(|(slug, _)| !performance_skipped(slug, &profile.game_version)).collect();
    let projects = futures_util::future::join_all(set.iter().map(|(slug, _)| project(state, slug))).await;
    let mut roots = Vec::new();
    for ((_, reason), found) in set.into_iter().zip(projects) {
        if let Ok(p) = found {
            roots.push(Pending { project: p, kind: "mod".into(), version_id: None, source: "flint".into(), reason: Some(reason.to_string()), required: false, required_by: None });
        }
    }
    if roots.is_empty() {
        return None;
    }
    let ids: Vec<String> = roots.iter().filter_map(|p| p.project["id"].as_str().map(str::to_owned)).collect();
    futures_util::future::join_all(ids.iter().map(|id| Catalog::versions(state, id, "mod", &profile.game_version))).await;
    let plan = resolve(state, &profile, Some(profile_id), roots).await.ok()?;
    Some((profile, plan))
}

/// Installs a new profile's performance set (`apply_performance_set`) in the background from the moment its game files
/// start downloading: the mods come from Modrinth's CDN beside Mojang's files instead of after them (on a first Play
/// the set alone took 0.6 to 3.5 s after the download). The install waits for the handle before the profile's folder is
/// readied; when the install fails or is cancelled first, the set still finishes as its own job (Library shows it), and
/// the next Play finds it in place (the profile's performance is then "applied").
pub fn start_performance_set(app: &AppHandle, profile_id: &str) -> tauri::async_runtime::JoinHandle<()> {
    let (app, profile_id) = (app.clone(), profile_id.to_owned());
    tauri::async_runtime::spawn(async move {
        let state = app.state::<AppState>();
        apply_performance_set(&app, &state, &profile_id).await;
    })
}

pub async fn apply_performance_set(app: &AppHandle, state: &AppState, profile_id: &str) {
    let Some((profile, plan)) = plan_performance_set(state, profile_id).await else { return };
    // The resolver only knows what Flint installed; jars added by hand are found by their mod ids.
    // Only a jar built for this Minecraft version counts: a copy for another version would stop
    // Fabric from starting if Flint left its own out.
    let mods = crate::perfcore::scan_mods(&state.paths.profile_dir(profile_id).join("mods"));
    let mut present = crate::perfcore::mod_ids_for(&mods, &profile.game_version);
    if crate::ornithe::on_ornithe(&profile.game_version) {
        // Pylon is one jar for every Minecraft before 1.13, which the version-exact ids miss (`enhanced_present`).
        present.extend(enhanced_present(&mods).into_iter().filter(|id| ENHANCED_IDS.contains(&id.as_str())));
    }
    let items = performance_install_items(plan["items"].as_array().map(Vec::as_slice).unwrap_or_default(), &present);
    let outcome = if items.is_empty() {
        Ok(json!({ "installed": [], "failed": [] }))
    } else {
        let (job, _) = state.jobs.create(app, "install", Some(profile_id), "Flint performance mods", items.len());
        let outcome = install_batch(app, state, &job, profile_id, items, None, false).await;
        state.jobs.finish(app, &job, &outcome);
        outcome
    };
    if outcome.is_ok() {
        let _ = crate::data::update_profile(state, profile_id, |p| p.performance = Some("applied".into())).await;
    }
}

/// Libraries mods commonly need: the mod id they declare, their Modrinth project and their name. A mod copied in from
/// another launcher often comes without the library its old launcher had installed; when one of these is missing, Play
/// adds it (`add_missing_libraries`) instead of letting Minecraft refuse to start.
const LIBRARIES: [(&str, &str, &str); 19] = [
    ("fabric-api", "fabric-api", "Fabric API"),
    ("fabric", "fabric-api", "Fabric API"),
    ("cloth-config", "cloth-config", "Cloth Config API"),
    ("cloth-config2", "cloth-config", "Cloth Config API"),
    ("yet_another_config_lib_v3", "yacl", "YetAnotherConfigLib"),
    ("architectury", "architectury-api", "Architectury API"),
    ("fabric-language-kotlin", "fabric-language-kotlin", "Fabric Language Kotlin"),
    ("owo", "owo-lib", "oωo"),
    ("geckolib", "geckolib", "GeckoLib"),
    ("modmenu", "modmenu", "Mod Menu"),
    ("xaerolib", "xaerolib", "XaeroLib"),
    ("forgeconfigapiport", "forge-config-api-port", "Forge Config API Port"),
    ("puzzleslib", "puzzles-lib", "Puzzles Lib"),
    ("midnightlib", "midnightlib", "MidnightLib"),
    ("resourcefullib", "resourceful-lib", "Resourceful Lib"),
    ("collective", "collective", "Collective"),
    ("libipn", "libipn", "libIPN"),
    ("walksylib", "walksylib", "Walksy Lib"),
    // Ornithe mods for 1.8.9 require its modules by their own ids (`osl-entrypoints`, `osl-keybinds`…): see `library_for`.
    ("osl", "osl", "Ornithe Standard Libraries"),
];

/// The library (`LIBRARIES`) that provides a required mod id: its own entry, or OSL for one of its modules (`osl-*`).
fn library_for(id: &str) -> Option<&'static (&'static str, &'static str, &'static str)> {
    let id = if id.starts_with("osl-") { "osl" } else { id };
    LIBRARIES.iter().find(|(lib, _, _)| *lib == id)
}

/// "AppleSkin", "AppleSkin and Axiom", "AppleSkin, Axiom and 19 more".
fn mod_names(names: &[String]) -> String {
    match names {
        [] => "A mod".into(),
        [one] => one.clone(),
        [a, b] => format!("{a} and {b}"),
        [a, b, rest @ ..] => format!("{a}, {b} and {} more", rest.len()),
    }
}

/// Adds the libraries (`LIBRARIES`) that mods in a Fabric profile require and that aren't there, from Modrinth, built for
/// this profile's version: a visible download before the game starts. Anything else that's missing is left to
/// `dependency_check`, which names it. Offline or unanswered, nothing is added and the check explains.
/// True when it installed something (the launch then looks again at the Java its mods need).
pub async fn add_missing_libraries(app: &AppHandle, state: &AppState, profile_id: &str) -> bool {
    let Ok(profile) = find_profile(state, profile_id) else { return false };
    if !takes_mods(&profile) {
        return false;
    }
    let missing = crate::perfcore::missing_dependencies(&crate::perfcore::scan_mods(&state.paths.profile_dir(profile_id).join("mods")));
    let mut wanted: Vec<(&str, String)> = Vec::new();
    for m in &missing {
        if let Some((_, slug, _)) = library_for(&m.id) {
            if !wanted.iter().any(|(s, _)| s == slug) {
                wanted.push((slug, mod_names(&m.needed_by)));
            }
        }
    }
    let mut roots = Vec::new();
    for (slug, needed_by) in wanted {
        if let Ok(p) = project(state, slug).await {
            roots.push(Pending { project: p, kind: "mod".into(), version_id: None, source: "dependency".into(), reason: Some(format!("Needed by {needed_by}")), required: true, required_by: None });
        }
    }
    if roots.is_empty() {
        return false;
    }
    let Ok(plan) = resolve(state, &profile, Some(profile_id), roots).await else { return false };
    let items: Vec<InstallItem> = plan["items"]
        .as_array()
        .into_iter()
        .flatten()
        .filter(|i| i["status"] == "ok" && i["source"] != "optional")
        .filter_map(|i| Some(InstallItem { version_id: i["versionId"].as_str()?.to_owned(), kind: Some("mod".into()), source: "dependency".into(), reason: i["reason"].as_str().map(str::to_owned) }))
        .collect();
    if items.is_empty() {
        return false;
    }
    let (job, _) = state.jobs.create(app, "install", Some(profile_id), "Libraries your mods need", items.len());
    let outcome = install_batch(app, state, &job, profile_id, items, None, false).await;
    state.jobs.finish(app, &job, &outcome);
    true
}

/// Repair (repair.rs): mods Flint installed whose file is gone from the mods folder (neither on nor switched off), put back
/// at the same version from where they came. Returns the titles put back.
pub(crate) async fn reinstall_missing_for_repair(app: &AppHandle, state: &AppState, profile_id: &str) -> CmdResult<Vec<String>> {
    let dir = state.paths.profile_dir(profile_id).join("mods");
    let gone: Vec<ContentEntry> = load(state, profile_id)
        .into_iter()
        .filter(|e| e.kind == "mod" && !e.project_id.is_empty() && !e.version_id.is_empty())
        .filter(|e| !dir.join(&e.file_name).is_file() && !dir.join(format!("{}{DISABLED}", e.file_name)).is_file())
        .collect();
    if gone.is_empty() {
        return Ok(Vec::new());
    }
    let items: Vec<InstallItem> = gone.iter().map(|e| InstallItem { version_id: e.version_id.clone(), kind: Some("mod".into()), source: if e.source.is_empty() { "user".into() } else { e.source.clone() }, reason: e.reason.clone() }).collect();
    let (job, _) = state.jobs.create(app, "install", Some(profile_id), "Repair: putting back missing mods", items.len());
    let outcome = install_batch(app, state, &job, profile_id, items, None, false).await;
    state.jobs.finish(app, &job, &outcome);
    outcome?;
    Ok(gone.into_iter().filter(|e| dir.join(&e.file_name).is_file() || load(state, profile_id).iter().any(|n| n.project_id == e.project_id && dir.join(&n.file_name).is_file())).map(|e| e.title).collect())
}

/// Repair (repair.rs): the mod in `file` changed to the build the mod in `for_file` names as its exact requirement on
/// Modrinth (Iris 1.11.7 names Sodium 0.9.2, where the profile had Sodium 0.9.3, which rules that Iris out), through an
/// ordinary install: checked against the other jars before it goes in, the old file kept for Roll back. Returns its
/// (title, old version, new version, project) once in; None when Flint has no record of either mod, or no other build is
/// named.
pub(crate) async fn use_required_build(app: &AppHandle, state: &AppState, profile_id: &str, file: &str, for_file: &str) -> CmdResult<Option<(String, String, String, String)>> {
    let manifest = load(state, profile_id);
    let Some(target) = manifest.iter().find(|e| e.kind == "mod" && e.file_name == file && !e.project_id.is_empty()).cloned() else { return Ok(None) };
    let Some(needer) = manifest.iter().find(|e| e.kind == "mod" && e.file_name == for_file && !e.version_id.is_empty()).cloned() else { return Ok(None) };
    let wanted = version(state, &needer.version_id).await?;
    let pin = wanted["dependencies"]
        .as_array()
        .into_iter()
        .flatten()
        .find(|d| d["dependency_type"] == "required" && d["project_id"].as_str() == Some(target.project_id.as_str()))
        .and_then(|d| d["version_id"].as_str())
        .filter(|pin| *pin != target.version_id && curseforge::valid_ref(pin));
    let Some(pin) = pin else { return Ok(None) };
    let item = InstallItem { version_id: pin.to_owned(), kind: Some("mod".into()), source: "dependency".into(), reason: Some(format!("Needed by {}", needer.title)) };
    let (job, _) = state.jobs.create(app, "install", Some(profile_id), &format!("Repair: {}", target.title), 1);
    let outcome = install_batch(app, state, &job, profile_id, vec![item], None, false).await;
    state.jobs.finish(app, &job, &outcome);
    outcome?;
    let now = load(state, profile_id).into_iter().find(|e| e.kind == "mod" && e.project_id == target.project_id).map(|e| e.version_number).unwrap_or_default();
    Ok(Some((target.title, target.version_number, now, target.project_id)))
}

/// Repair (repair.rs): the mod in `file`, one Flint put in (its performance set), changed to its newest build for this
/// profile that `predicate` takes, the player's `for_name` requirement of it (Voxy takes Sodium 0.8.4 to 0.8.12; the set
/// had brought 0.8.15), through an ordinary install that checks it against the other jars and keeps the old file for Roll
/// back. Returns (title, old version, new version, project) once in; None when Flint has no record of it or Modrinth has no
/// build for this Minecraft that the requirement takes.
pub(crate) async fn use_matching_build(app: &AppHandle, state: &AppState, profile_id: &str, file: &str, predicate: &Value, for_name: &str) -> CmdResult<Option<(String, String, String, String)>> {
    let profile = find_profile(state, profile_id)?;
    let manifest = load(state, profile_id);
    let Some(target) = manifest.iter().find(|e| e.kind == "mod" && e.file_name == file && e.source == "flint" && !e.project_id.is_empty() && !curseforge::is_ref(&e.project_id)).cloned() else { return Ok(None) };
    let Some(pick) = matching_build(state, &target.project_id, &profile, predicate).await? else { return Ok(None) };
    let Some(pin) = pick["id"].as_str().filter(|id| *id != target.version_id).map(str::to_owned) else { return Ok(None) };
    let item = InstallItem { version_id: pin.clone(), kind: Some("mod".into()), source: "flint".into(), reason: Some(format!("The build {for_name} takes")) };
    let (job, _) = state.jobs.create(app, "install", Some(profile_id), &format!("Repair: {}", target.title), 1);
    let outcome = install_batch(app, state, &job, profile_id, vec![item], None, false).await;
    state.jobs.finish(app, &job, &outcome);
    outcome?;
    // The install holds a Flint build back when another jar rules it out (`fits_with_mods`): then nothing changed.
    let Some(now) = load(state, profile_id).into_iter().find(|e| e.kind == "mod" && e.project_id == target.project_id && e.version_id == pin) else { return Ok(None) };
    Ok(Some((target.title, target.version_number, now.version_number, target.project_id)))
}

/// The newest build of `project_id` for `profile` (releases first, as `pick_version` ranks them) whose version `predicate`
/// takes, if any.
async fn matching_build(catalog: &impl Catalog, project_id: &str, profile: &Profile, predicate: &Value) -> CmdResult<Option<Value>> {
    let list = catalog.versions(project_id, "mod", &profile.game_version).await?;
    let takes = |v: &&Value| fits(v, "mod", &profile.game_version) && primary_file(v).is_some() && likely_version(v).is_some_and(|n| crate::fabricver::matches(predicate, &n) == Some(true));
    let all = list.as_array().map(Vec::as_slice).unwrap_or_default();
    let rank = |v: &Value| match v["version_type"].as_str() {
        Some("release") => 0,
        Some("beta") => 1,
        _ => 2,
    };
    Ok((0..3).find_map(|wanted| all.iter().filter(|v| rank(v) == wanted).find(takes)).cloned())
}

/// Repair (repair.rs): installs the mods these ids name, from Modrinth, built for the profile's version, with what they
/// need in turn. A known library (`LIBRARIES`) by its project; any other id by the Modrinth project of that slug, which
/// is how mods publish (Fabric API's id `fabric-api`, Sodium's `sodium`). Returns (id, title) for each one installed; an
/// id Modrinth has no fitting build for is left out.
pub(crate) async fn install_for_repair(app: &AppHandle, state: &AppState, profile_id: &str, wanted: &[(String, String)]) -> CmdResult<Vec<(String, String)>> {
    let profile = find_profile(state, profile_id)?;
    let mut roots = Vec::new();
    let mut slugs: Vec<(String, String)> = Vec::new();
    for (id, needed_by) in wanted {
        let slug = library_for(id).map_or(id.as_str(), |(_, slug, _)| *slug).to_owned();
        if slugs.iter().any(|(s, _)| *s == slug) || !valid_id(&slug) {
            continue;
        }
        if let Ok(p) = project(state, &slug).await {
            if project_kind(&p) != "mod" {
                continue;
            }
            slugs.push((slug.clone(), id.clone()));
            roots.push(Pending { project: p, kind: "mod".into(), version_id: None, source: "dependency".into(), reason: Some(format!("Needed by {needed_by}")), required: true, required_by: None });
        }
    }
    if roots.is_empty() {
        return Ok(Vec::new());
    }
    let plan = resolve(state, &profile, Some(profile_id), roots).await?;
    let ok: Vec<&Value> = plan["items"].as_array().into_iter().flatten().filter(|i| i["status"] == "ok" && i["source"] != "optional").collect();
    let items: Vec<InstallItem> = ok
        .iter()
        .filter_map(|i| Some(InstallItem { version_id: i["versionId"].as_str()?.to_owned(), kind: Some("mod".into()), source: "dependency".into(), reason: i["reason"].as_str().map(str::to_owned) }))
        .collect();
    if items.is_empty() {
        return Ok(Vec::new());
    }
    let (job, _) = state.jobs.create(app, "install", Some(profile_id), "Repair: mods your mods need", items.len());
    let outcome = install_batch(app, state, &job, profile_id, items, None, false).await;
    state.jobs.finish(app, &job, &outcome);
    outcome?;
    let titles = |slug: &str| ok.iter().find(|i| i["slug"].as_str() == Some(slug) || i["projectId"].as_str() == Some(slug)).and_then(|i| i["title"].as_str()).map(str::to_owned);
    Ok(slugs.into_iter().map(|(slug, id)| (id, titles(&slug).unwrap_or(slug))).collect())
}

/// The player-facing lines for mods that require others the profile doesn't have (at most three).
fn missing_lines(missing: &[crate::perfcore::Missing]) -> Vec<String> {
    missing
        .iter()
        .take(3)
        .map(|m| {
            let what = library_for(&m.id).map(|(_, _, name)| (*name).to_owned()).unwrap_or_else(|| format!("the mod “{}”", m.id));
            let one = m.needed_by.len() == 1;
            format!(
                "{} {} {what}, which isn't in this profile. Add it from the Library (or switch it back on), or remove {}.",
                mod_names(&m.needed_by),
                if one { "needs" } else { "need" },
                if one { "that mod" } else { "those mods" }
            )
        })
        .collect()
}

/// Stops a launch Fabric would refuse because a mod requires another that isn't in the profile (or is switched off),
/// naming them, instead of leaving the player with Fabric's error window. Fabric's dependency overrides
/// (`config/fabric_loader_dependencies.json`) can lift a requirement, so a profile with them is left to Fabric.
pub fn dependency_check(state: &AppState, profile_id: &str) -> CmdResult<()> {
    let Ok(profile) = find_profile(state, profile_id) else { return Ok(()) };
    let dir = state.paths.profile_dir(profile_id);
    if profile.loader != "fabric" || dir.join("config").join("fabric_loader_dependencies.json").exists() {
        return Ok(());
    }
    let lines = missing_lines(&crate::perfcore::missing_dependencies(&crate::perfcore::scan_mods(&dir.join("mods"))));
    if lines.is_empty() {
        Ok(())
    } else {
        Err(lines.join("\n"))
    }
}

/// Blocks a launch that would crash because a required mod is missing or switched off, or whose
/// mods folder holds mods that can't run together (every jar Fabric would load counts, including
/// ones added by hand).
pub fn launch_preflight(state: &AppState, profile_id: &str) -> CmdResult<()> {
    let manifest = load(state, profile_id);
    let dir = state.paths.profile_dir(profile_id).join("mods");
    let enabled = |name: &str| dir.join(name).is_file();
    let mut problems = Vec::new();
    for entry in manifest.iter().filter(|m| m.kind == "mod") {
        let on = enabled(&entry.file_name);
        let off = dir.join(format!("{}{DISABLED}", entry.file_name)).is_file();
        // A hand-added jar Flint only keeps a pin for isn't Flint's to miss.
        if !on && !off && !entry.project_id.is_empty() {
            problems.push(format!("{} is missing from the mods folder. Open the profile and reinstall or remove it.", entry.title));
            continue;
        }
        if !on {
            continue;
        }
        for req in &entry.requires {
            if let Some(dep) = manifest.iter().find(|m| &m.project_id == req) {
                if !enabled(&dep.file_name) {
                    problems.push(format!("{} needs {}, which is switched off.", entry.title, dep.title));
                }
            }
        }
    }
    // Vanilla doesn't load the mods folder.
    if find_profile(state, profile_id).is_ok_and(|p| p.loader == "fabric") {
        // Mods dropped in as .zip, .rar or .7z (and packs dropped in by mistake) first become what Fabric loads.
        for line in crate::modarchives::tidy(&state.paths.profile_dir(profile_id)).lines {
            eprintln!("[flint] mods folder: {line}");
        }
        let jars = crate::perfcore::scan_mods(&dir);
        // Two copies of a mod start fine (Fabric picks one), so they're only noted.
        for duplicate in crate::perfcore::duplicate_mods(&jars) {
            eprintln!("[flint] {duplicate}");
        }
        // Mods too old for the loader the game starts on (it's never older than Flint's runtime needs): they'd crash
        // before the window opens. Dependency overrides can't lift that, so this is checked with or without them.
        if let Ok(profile) = find_profile(state, profile_id) {
            let game = &profile.game_version;
            let loader = crate::game::loader_at_least_runtime(game, profile.loader_version.as_deref().unwrap_or(crate::game::runtime_min_loader(game)));
            let line = loader.split('.').take(2).collect::<Vec<_>>().join(".");
            problems.extend(crate::perfcore::too_old_messages(&jars, &line));
        }
        // Fabric's dependency overrides can lift a mod's `breaks`, and then the pair starts. Fabric
        // applies them and explains anything that still clashes, so Flint doesn't second-guess it.
        let overrides = state.paths.profile_dir(profile_id).join("config").join("fabric_loader_dependencies.json");
        if !overrides.exists() {
            problems.extend(crate::perfcore::mod_conflicts(&jars));
            // Jars the player added that Fabric would stop at (damaged, or made for another Minecraft or Java): named, with
            // what to do, before Java starts. They stay where they are.
            if let Ok(profile) = find_profile(state, profile_id) {
                let tracked: Vec<String> = manifest.iter().filter(|m| m.kind == "mod").map(|m| m.file_name.clone()).collect();
                problems.extend(crate::custommods::launch_problems(&dir, &tracked, &crate::custommods::Target::of(&profile)));
            }
        }
    }
    if problems.is_empty() {
        Ok(())
    } else {
        Err(problems.into_iter().take(3).collect::<Vec<_>>().join("\n"))
    }
}

// ---------- profile files, worlds, logs ----------

#[tauri::command]
pub async fn profile_worlds(app: AppHandle, profile_id: String) -> CmdResult<Value> {
    crate::data::blocking(&app, move |state| {
        find_profile(state, &profile_id)?;
        Ok(json!(worlds(state, &profile_id)))
    })
    .await?
}

#[tauri::command]
pub async fn profile_files(state: State<'_, AppState>, profile_id: String) -> CmdResult<Value> {
    find_profile(&state, &profile_id)?;
    let dir = state.paths.profile_dir(&profile_id);
    tokio::task::spawn_blocking(move || profile_folder_sizes(&dir)).await.map_err(|e| e.to_string())
}

/// The Files tab's numbers: each known folder's item count and size, and the whole profile's size, in one walk of the
/// profile. Sizes and types come from the directory listing itself (on Windows the listing carries them, so no file is
/// opened; a lived-in profile of ~6 500 files took 0.7–1.3 s when every file was opened and the known folders were
/// walked twice). Symbolic links count as themselves, never followed; folders deeper than 12 levels count as entries.
fn profile_folder_sizes(dir: &Path) -> Value {
    const KNOWN: [&str; 7] = ["mods", "resourcepacks", "shaderpacks", "saves", "screenshots", "config", "logs"];
    fn entry_size(entry: &std::fs::DirEntry, depth: u32) -> u64 {
        match entry.file_type() {
            Ok(kind) if kind.is_dir() && depth < 12 => folder(&entry.path(), depth).0,
            _ => entry.metadata().map(|m| m.len()).unwrap_or(0),
        }
    }
    /// A folder's size and how many items it holds (not counting hidden dot files).
    fn folder(path: &Path, depth: u32) -> (u64, usize) {
        let Ok(entries) = std::fs::read_dir(path) else { return (0, 0) };
        let (mut size, mut count) = (0, 0);
        for entry in entries.flatten() {
            size += entry_size(&entry, depth + 1);
            count += usize::from(!entry.file_name().to_string_lossy().starts_with('.'));
        }
        (size, count)
    }
    let mut known: std::collections::HashMap<&str, (u64, usize, bool)> = std::collections::HashMap::new();
    let mut total = 0;
    for entry in std::fs::read_dir(dir).into_iter().flatten().flatten() {
        let name = entry.file_name().to_string_lossy().into_owned();
        if let Some(id) = KNOWN.iter().find(|k| **k == name) {
            let (size, count) = if entry.file_type().is_ok_and(|t| t.is_dir()) { folder(&entry.path(), 0) } else { (entry_size(&entry, 1), 0) };
            known.insert(id, (size, count, true));
            total += size;
        } else {
            total += entry_size(&entry, 1);
        }
    }
    let folders: Vec<Value> = KNOWN
        .iter()
        .map(|id| {
            let (size, count, exists) = known.get(id).copied().unwrap_or((0, 0, false));
            json!({ "id": id, "count": count, "size": size, "exists": exists })
        })
        .collect();
    json!({ "path": dir.display().to_string(), "folders": folders, "total": total })
}

#[tauri::command]
pub async fn profile_logs(app: AppHandle, profile_id: String) -> CmdResult<Value> {
    crate::data::blocking(&app, move |state| list_logs(state, &profile_id)).await?
}

fn list_logs(state: &AppState, profile_id: &str) -> CmdResult<Value> {
    find_profile(state, profile_id)?;
    let dir = state.paths.profile_dir(profile_id);
    let mut out = Vec::new();
    for (folder, kind) in [("logs", "log"), ("crash-reports", "crash")] {
        if let Ok(entries) = std::fs::read_dir(dir.join(folder)) {
            for e in entries.flatten() {
                let name = e.file_name().to_string_lossy().to_string();
                if !(name.ends_with(".log") || name.ends_with(".txt")) {
                    continue;
                }
                let (size, modified) = file_info(&e.path());
                out.push(json!({ "name": name, "folder": folder, "kind": kind, "size": size, "modified": modified }));
            }
        }
    }
    out.sort_by(|a, b| b["modified"].as_u64().cmp(&a["modified"].as_u64()));
    Ok(json!(out))
}

/// Tokens, addresses, player UUIDs and the user's home folder out of log text (redact.rs).
pub use crate::redact::redact;

#[tauri::command]
pub async fn profile_log_read(app: AppHandle, profile_id: String, folder: String, name: String) -> CmdResult<String> {
    crate::data::blocking(&app, move |state| read_log(state, &profile_id, &folder, &name)).await?
}

/// The last 256 KB of a log, with tokens redacted. Flint's launch log holds Minecraft's log4j XML
/// console output, which is shown as ordinary log lines.
fn read_log(state: &AppState, profile_id: &str, folder: &str, name: &str) -> CmdResult<String> {
    find_profile(state, profile_id)?;
    if folder != "logs" && folder != "crash-reports" {
        return Err("Unknown log folder".into());
    }
    let name = safe_name(name)?;
    let path = state.paths.profile_dir(profile_id).join(folder).join(name);
    let text = crate::diagnostics::read_tail(&path, 256 * 1024).map_err(err("Could not read the log"))?;
    let text = if text.contains("<log4j:Event") { crate::diagnostics::render_log4j(&text) } else { text };
    Ok(redact(&text))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn show_in_folder_selects_the_item_on_or_off_and_never_leaves_its_folder() {
        let dir = TestDir::new();
        let mods = dir.0.join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::write(mods.join("sodium.jar"), b"x").unwrap();
        std::fs::write(mods.join("lithium.jar.disabled"), b"x").unwrap();
        std::fs::create_dir_all(mods.join("Folder Pack")).unwrap();
        assert_eq!(reveal_target(&mods, "sodium.jar"), Some(mods.join("sodium.jar")));
        assert_eq!(reveal_target(&mods, "lithium.jar"), Some(mods.join("lithium.jar.disabled")), "a switched-off mod is still found");
        assert_eq!(reveal_target(&mods, "Folder Pack"), Some(mods.join("Folder Pack")), "folder packs are selected too");
        assert_eq!(reveal_target(&mods, "gone.jar"), None, "a missing file opens the folder instead");
        assert!(safe_name("../outside.jar").is_err(), "names with paths are refused before any lookup");
    }

    /// Fixed CurseForge answers, already in Flint's shapes (curseforge.rs), for planning tests.
    struct CurseForgeCatalog {
        projects: Vec<Value>,
        files: Vec<Value>,
    }

    impl Catalog for CurseForgeCatalog {
        async fn project(&self, id: &str) -> CmdResult<Value> {
            self.projects.iter().find(|p| p["id"] == id).cloned().ok_or_else(|| "not found on CurseForge".into())
        }
        async fn version(&self, id: &str) -> CmdResult<Value> {
            self.files.iter().find(|v| v["id"] == id).cloned().ok_or_else(|| "not found on CurseForge".into())
        }
        async fn versions(&self, project_id: &str, kind: &str, game_version: &str) -> CmdResult<Value> {
            Ok(json!(self.files.iter().filter(|v| v["project_id"] == project_id && fits(v, kind, game_version)).cloned().collect::<Vec<_>>()))
        }
    }

    /// Modrinth's Iris and Sodium as published for 26.1.x (2026-11-10): Iris 1.11.4 is listed for 26.1, 26.1.1 and 26.1.2 but
    /// requires the exact Sodium 0.9.2 build, which is only for 26.1.2.
    #[tokio::test]
    async fn a_build_whose_exact_requirement_isnt_for_this_minecraft_is_passed_over() {
        let version = |id: &str, project: &str, number: &str, games: &[&str], deps: Value| {
            json!({ "id": id, "project_id": project, "version_number": number, "version_type": "release", "game_versions": games, "loaders": ["fabric"], "dependencies": deps })
        };
        let catalog = CurseForgeCatalog {
            projects: vec![json!({ "id": "iris" }), json!({ "id": "sodium" })],
            files: vec![
                version("iris-1114", "iris", "1.11.4+26.1", &["26.1", "26.1.1", "26.1.2"], json!([{ "project_id": "sodium", "version_id": "sodium-092", "dependency_type": "required" }])),
                version("iris-1109", "iris", "1.10.9+26.1", &["26.1", "26.1.1"], json!([{ "project_id": "sodium", "version_id": "sodium-089", "dependency_type": "required" }])),
                version("sodium-092", "sodium", "mc26.1.2-0.9.2", &["26.1.2"], json!([])),
                version("sodium-089", "sodium", "mc26.1.1-0.8.9", &["26.1", "26.1.1"], json!([])),
            ],
        };
        let on = |game: &str| Profile { id: "p".into(), game_version: game.into(), loader: "fabric".into(), ..Default::default() };
        let picked = |v: Option<Value>| v.map(|v| v["id"].as_str().unwrap().to_owned());
        assert_eq!(picked(best_version(&catalog, "iris", "mod", &on("26.1.2")).await.unwrap()).as_deref(), Some("iris-1114"));
        assert_eq!(picked(best_version(&catalog, "iris", "mod", &on("26.1.1")).await.unwrap()).as_deref(), Some("iris-1109"));
        assert_eq!(picked(best_version(&catalog, "iris", "mod", &on("26.1")).await.unwrap()).as_deref(), Some("iris-1109"));
        // A build with no exact requirement is taken as before (the newest release).
        assert_eq!(picked(best_version(&catalog, "sodium", "mod", &on("26.1.1")).await.unwrap()).as_deref(), Some("sodium-089"));
    }

    /// Modrinth's Iris and Sodium for 26.3 and 1.21.11 as published (2026-11-27): Iris 1.11.7 (vTN4NRGW) requires the exact
    /// Sodium 0.9.2 build (bAZQdGpg); Sodium 0.9.3 (tFcTKXDx, Nov 21) declares `breaks: { iris: "<=1.12.0" }`. On 1.21.11
    /// Iris 1.10.8 (ka9PDlsN) requires Sodium 0.8.14 (rkdTcxoT), whose jar breaks only iris "<=1.10.7".
    fn iris_sodium_catalog() -> CurseForgeCatalog {
        let version = |id: &str, project: &str, number: &str, file: &str, games: &[&str], date: &str, deps: Value| {
            json!({ "id": id, "project_id": project, "version_number": number, "version_type": "release", "date_published": date, "game_versions": games, "loaders": ["fabric"], "dependencies": deps,
                    "files": [{ "filename": file, "primary": true, "url": format!("https://cdn.modrinth.com/{file}"), "hashes": { "sha512": "ab" }, "size": 10 }] })
        };
        let pin = |v: &str| json!([{ "project_id": "AANobbMI", "version_id": v, "dependency_type": "required" }]);
        CurseForgeCatalog {
            projects: vec![
                json!({ "id": "YL57xq9U", "slug": "iris", "title": "Iris Shaders", "project_type": "mod", "loaders": ["fabric", "neoforge"], "client_side": "required" }),
                json!({ "id": "AANobbMI", "slug": "sodium", "title": "Sodium", "project_type": "mod", "loaders": ["fabric", "neoforge"], "client_side": "required" }),
                json!({ "id": "other", "slug": "other", "title": "Other", "project_type": "mod", "loaders": ["fabric"], "client_side": "required" }),
            ],
            files: vec![
                version("vTN4NRGW", "YL57xq9U", "1.11.7+26.3-fabric", "iris-fabric-1.11.7+mc26.3.jar", &["26.3"], "2026-09-30T02:57:43Z", pin("bAZQdGpg")),
                version("tFcTKXDx", "AANobbMI", "mc26.3-0.9.3-fabric", "sodium-fabric-0.9.3+mc26.3.jar", &["26.3"], "2026-11-21T18:19:30Z", json!([])),
                version("bAZQdGpg", "AANobbMI", "mc26.3-0.9.2-fabric", "sodium-fabric-0.9.2+mc26.3.jar", &["26.3"], "2026-09-15T00:00:00Z", json!([])),
                version("ka9PDlsN", "YL57xq9U", "1.10.8+1.21.11-fabric", "iris-fabric-1.10.8+mc1.21.11.jar", &["1.21.11"], "2026-09-29T16:31:20Z", pin("rkdTcxoT")),
                version("rkdTcxoT", "AANobbMI", "mc1.21.11-0.8.14-fabric", "sodium-fabric-0.8.14+mc1.21.11.jar", &["1.21.11"], "2026-08-28T21:00:18Z", json!([])),
                version("other-1", "other", "1.0", "other-1.0.jar", &["26.3"], "2026-01-01T00:00:00Z", json!([])),
            ],
        }
    }

    /// Modrinth for 1.19.2 as published (2026-12-06): Entity Culling 1.6.1 names Fabric API 0.76.0 (hfsU4hXq) though 0.77.0
    /// (6g95K303) is out. A fresh profile takes Fabric API 0.77.0, so it isn't "outdated" right after install; another
    /// library's exact build is still held to.
    #[tokio::test]
    async fn fabric_api_comes_in_its_newest_build_whatever_build_a_mod_names() {
        let version = |id: &str, project: &str, number: &str, date: &str, deps: Value| {
            json!({ "id": id, "project_id": project, "version_number": number, "version_type": "release", "date_published": date, "game_versions": ["1.19.2"], "loaders": ["fabric"], "dependencies": deps,
                    "files": [{ "filename": format!("{project}-{number}.jar"), "primary": true, "url": format!("https://cdn.modrinth.com/{id}.jar"), "hashes": { "sha512": "ab" }, "size": 10 }] })
        };
        let catalog = CurseForgeCatalog {
            projects: vec![
                json!({ "id": "NNAgCjsB", "slug": "entityculling", "title": "Entity Culling", "project_type": "mod", "loaders": ["fabric"], "client_side": "required" }),
                json!({ "id": "P7dR8mSH", "slug": "fabric-api", "title": "Fabric API", "project_type": "mod", "loaders": ["fabric"], "client_side": "optional" }),
                json!({ "id": "lib", "slug": "lib", "title": "Lib", "project_type": "mod", "loaders": ["fabric"], "client_side": "optional" }),
            ],
            // Newest first, as Modrinth lists them.
            files: vec![
                version("ec161", "NNAgCjsB", "1.6.1-mc1.19.2", "2023-03-01T00:00:00Z", json!([{ "project_id": "P7dR8mSH", "version_id": "hfsU4hXq", "dependency_type": "required" }, { "project_id": "lib", "version_id": "lib-1", "dependency_type": "required" }])),
                version("6g95K303", "P7dR8mSH", "0.77.0+1.19.2", "2023-04-01T00:00:00Z", json!([])),
                version("hfsU4hXq", "P7dR8mSH", "0.76.0+1.19.2", "2023-02-01T00:00:00Z", json!([])),
                version("lib-2", "lib", "2.0", "2023-05-01T00:00:00Z", json!([])),
                version("lib-1", "lib", "1.0", "2023-01-01T00:00:00Z", json!([])),
            ],
        };
        let profile = Profile { id: "p".into(), game_version: "1.19.2".into(), loader: "fabric".into(), ..Default::default() };
        let root = Pending { project: catalog.projects[0].clone(), kind: "mod".into(), version_id: None, source: "flint".into(), reason: None, required_by: None, required: true };
        let plan = resolve_among(&catalog, &[], &profile, vec![root]).await.unwrap();
        let by = |id: &str| plan["items"].as_array().unwrap().iter().find(|i| i["projectId"] == id).cloned().unwrap();
        assert_eq!((by("P7dR8mSH")["status"].as_str(), by("P7dR8mSH")["versionId"].as_str()), (Some("ok"), Some("6g95K303")), "{plan}");
        assert_eq!(by("lib")["versionId"], "lib-1", "{plan}");
        assert_eq!(held_pin("P7dR8mSH", Some("hfsU4hXq")), None);
        assert_eq!(held_pin("AANobbMI", Some("bAZQdGpg")), Some("bAZQdGpg"));
    }

    /// Flint's record and the jar of the performance set's Sodium in a profile.
    fn sodium_installed(version_id: &str, number: &str, breaks_iris: &str) -> (ContentEntry, crate::perfcore::ModJar) {
        let file = format!("sodium-fabric-{number}.jar");
        let entry = ContentEntry { kind: "mod".into(), project_id: "AANobbMI".into(), version_id: version_id.into(), slug: "sodium".into(), title: "Sodium".into(), version_number: number.into(), file_name: file.clone(), source: "flint".into(), ..Default::default() };
        let jar = crate::perfcore::ModJar {
            file,
            id: "sodium".into(),
            name: "Sodium".into(),
            version: number.into(),
            provides: vec!["indium".into()],
            breaks: [("embeddium".to_owned(), json!("*")), ("iris".to_owned(), json!(breaks_iris))].into_iter().collect(),
            ..Default::default()
        };
        (entry, jar)
    }

    /// Sodium and Iris asked for together on 26.3: the plan took the newest Sodium (0.9.3, which rules Iris out) and said
    /// "ok", then the install refused both. The plan now takes the Sodium build Iris requires.
    #[tokio::test]
    async fn a_planned_mod_takes_the_build_another_planned_mod_requires() {
        let catalog = iris_sodium_catalog();
        let on = |game: &str| Profile { id: "p".into(), game_version: game.into(), loader: "fabric".into(), ..Default::default() };
        let root = |project: &Value| Pending { project: project.clone(), kind: "mod".into(), version_id: None, source: "user".into(), reason: None, required_by: None, required: true };
        let by = |plan: &Value, id: &str| plan["items"].as_array().unwrap().iter().find(|i| i["projectId"] == id).cloned().unwrap();
        for roots in [vec![root(&catalog.projects[1]), root(&catalog.projects[0])], vec![root(&catalog.projects[0]), root(&catalog.projects[1])]] {
            let plan = resolve_among(&catalog, &[], &on("26.3"), roots).await.unwrap();
            assert_eq!(plan["blockers"], json!([]), "{plan}");
            assert_eq!(plan["items"].as_array().unwrap().iter().filter(|i| i["projectId"] == "AANobbMI").count(), 1, "{plan}");
            let sodium = by(&plan, "AANobbMI");
            assert_eq!((sodium["status"].as_str(), sodium["versionId"].as_str()), (Some("ok"), Some("bAZQdGpg")), "{plan}");
            assert_eq!(sodium["fileName"], "sodium-fabric-0.9.2+mc26.3.jar");
            assert_eq!(by(&plan, "YL57xq9U")["versionId"], "vTN4NRGW");
        }
        let plan = resolve_among(&catalog, &[], &on("26.3"), vec![root(&catalog.projects[1]), root(&catalog.projects[0])]).await.unwrap();
        assert_eq!(by(&plan, "AANobbMI")["message"], "Sodium 0.9.3 → 0.9.2, required by Iris Shaders");

        // The build required isn't for this Minecraft: the plan says so instead of "ok".
        let mut catalog = iris_sodium_catalog();
        catalog.files.iter_mut().find(|v| v["id"] == "bAZQdGpg").unwrap()["game_versions"] = json!(["26.2"]);
        let plan = resolve_among(&catalog, &[], &on("26.3"), vec![root(&catalog.projects[1]), root(&catalog.projects[0])]).await.unwrap();
        let sodium = by(&plan, "AANobbMI");
        assert_eq!(sodium["status"], "conflict", "{plan}");
        assert_eq!(sodium["message"], "Iris Shaders requires a Sodium build that isn't made for Minecraft 26.3");
        assert_eq!(plan["blockers"].as_array().unwrap().len(), 1, "{plan}");
    }

    #[tokio::test]
    async fn adding_iris_changes_sodium_to_the_build_iris_names_when_the_installed_one_rules_it_out() {
        let catalog = iris_sodium_catalog();
        let on = |game: &str| Profile { id: "p".into(), game_version: game.into(), loader: "fabric".into(), ..Default::default() };
        let iris = || Pending { project: catalog.projects[0].clone(), kind: "mod".into(), version_id: None, source: "user".into(), reason: None, required_by: None, required: true };
        let by = |plan: &Value, id: &str| plan["items"].as_array().unwrap().iter().find(|i| i["projectId"] == id).cloned();

        // 26.3 with the performance set's Sodium 0.9.3: Iris goes in with Sodium changed to 0.9.2.
        let (entry, jar) = sodium_installed("tFcTKXDx", "0.9.3+mc26.3", "<=1.12.0");
        let plan = resolve_with_jars(&catalog, std::slice::from_ref(&entry), std::slice::from_ref(&jar), &on("26.3"), vec![iris()]).await.unwrap();
        assert_eq!(plan["blockers"], json!([]), "{plan}");
        let iris_item = by(&plan, "YL57xq9U").unwrap();
        assert_eq!((iris_item["status"].as_str(), iris_item["versionId"].as_str()), (Some("ok"), Some("vTN4NRGW")));
        let sodium_item = by(&plan, "AANobbMI").expect("the Sodium change is in the plan");
        assert_eq!(sodium_item["status"], "ok");
        assert_eq!(sodium_item["versionId"], "bAZQdGpg");
        assert_eq!(sodium_item["source"], "dependency");
        assert_eq!(sodium_item["message"], "Sodium 0.9.3 → 0.9.2, required by Iris Shaders");
        assert_eq!(sodium_item["changesFrom"], "0.9.3+mc26.3");
        assert_eq!(sodium_item["replaces"], "sodium-fabric-0.9.3+mc26.3.jar");

        // Already on Sodium 0.9.2 (breaks iris <=1.11.2): nothing changes, as before.
        let (entry, jar) = sodium_installed("bAZQdGpg", "0.9.2+mc26.3", "<=1.11.2");
        let plan = resolve_with_jars(&catalog, std::slice::from_ref(&entry), std::slice::from_ref(&jar), &on("26.3"), vec![iris()]).await.unwrap();
        assert_eq!(plan["items"].as_array().unwrap().len(), 1, "{plan}");
        assert_eq!(by(&plan, "YL57xq9U").unwrap()["status"], "ok");

        // 1.21.11's pair (Sodium 0.8.14 breaks iris <=1.10.7, Iris 1.10.8): no change there either.
        let (entry, jar) = sodium_installed("rkdTcxoT", "0.8.14+mc1.21.11", "<=1.10.7");
        let plan = resolve_with_jars(&catalog, std::slice::from_ref(&entry), std::slice::from_ref(&jar), &on("1.21.11"), vec![iris()]).await.unwrap();
        assert_eq!(plan["items"].as_array().unwrap().len(), 1, "{plan}");
        assert_eq!(by(&plan, "YL57xq9U").unwrap()["versionId"], "ka9PDlsN");

        // Another mod there needs Sodium 0.9.3 or newer: no Sodium fits both, so Iris is refused with the reason.
        let (entry, jar) = sodium_installed("tFcTKXDx", "0.9.3+mc26.3", "<=1.12.0");
        let needs_new = crate::perfcore::ModJar { file: "other-1.0.jar".into(), id: "other".into(), name: "Other".into(), version: "1.0".into(), requires: [("sodium".to_owned(), json!(">=0.9.3"))].into_iter().collect(), ..Default::default() };
        let plan = resolve_with_jars(&catalog, std::slice::from_ref(&entry), &[jar.clone(), needs_new], &on("26.3"), vec![iris()]).await.unwrap();
        let iris_item = by(&plan, "YL57xq9U").unwrap();
        assert_eq!(iris_item["status"], "conflict");
        let why = iris_item["message"].as_str().unwrap();
        assert!(why.contains("Sodium 0.9.3") && why.contains("Other needs Sodium 0.9.3 or newer"), "{why}");
        assert_eq!(plan["blockers"].as_array().unwrap().len(), 1);
        assert!(by(&plan, "AANobbMI").is_none(), "nothing changes when Iris can't go in");

        // A Sodium the player added by hand (no record): Flint can't swap it, so Iris is refused with the reason.
        let plan = resolve_with_jars(&catalog, &[], std::slice::from_ref(&jar), &on("26.3"), vec![iris()]).await.unwrap();
        let iris_item = by(&plan, "YL57xq9U").unwrap();
        assert_eq!(iris_item["status"], "conflict", "{plan}");
        assert!(iris_item["message"].as_str().unwrap().contains("Sodium rules out Iris Shaders 1.12.0 or older"), "{iris_item}");

        // Without the profile's jars (an update's needs), planning is as before.
        let plan = resolve_among(&catalog, std::slice::from_ref(&entry), &on("26.3"), vec![iris()]).await.unwrap();
        assert_eq!(plan["items"].as_array().unwrap().len(), 1);
        assert_eq!(by(&plan, "YL57xq9U").unwrap()["status"], "ok");
    }

    /// Modrinth for 1.21.11 as published (2026-12-17): Voxy 0.2.16-beta's jar takes Sodium 0.8.4, 0.8.6, 0.8.7, 0.8.11 or
    /// 0.8.12 and names 0.8.12 (NFkjnzWE); the performance set had brought Sodium 0.8.15, so Voxy was refused in a Flint
    /// profile though its own install brings the Sodium it needs. That Sodium now changes to the build Voxy names; the
    /// player's own Sodium stays, and a named build the jar doesn't take changes nothing.
    #[tokio::test]
    async fn a_performance_set_mod_changes_to_the_build_a_new_mod_needs_and_names() {
        let mut catalog = iris_sodium_catalog();
        catalog.files.push(json!({ "id": "NFkjnzWE", "project_id": "AANobbMI", "version_number": "mc1.21.11-0.8.12-fabric", "version_type": "release", "date_published": "2026-11-01T00:00:00Z", "game_versions": ["1.21.11"], "loaders": ["fabric"], "dependencies": [],
                                   "files": [{ "filename": "sodium-fabric-0.8.12+mc1.21.11.jar", "primary": true, "url": "https://cdn.modrinth.com/s", "hashes": { "sha512": "ab" }, "size": 10 }] }));
        let profile = Profile { id: "p".into(), game_version: "1.21.11".into(), loader: "fabric".into(), ..Default::default() };
        let (entry, sodium) = sodium_installed("YDluZZCl", "0.8.15+mc1.21.11", "<=1.10.7");
        let voxy = |takes: Value| crate::perfcore::ModJar { file: "voxy-0.2.16-beta.jar".into(), id: "voxy".into(), name: "Voxy".into(), version: "0.2.16-beta".into(), requires: [("sodium".to_owned(), takes)].into_iter().collect(), ..Default::default() };
        let version = json!({ "id": "voxy-1", "project_id": "voxy", "dependencies": [{ "project_id": "P7dR8mSH", "dependency_type": "required" }, { "project_id": "AANobbMI", "version_id": "NFkjnzWE", "dependency_type": "required" }] });
        let planned = json!({ "projectId": "voxy", "title": "Voxy", "required": true });
        let clash = |jar: &crate::perfcore::ModJar| crate::perfcore::incoming_clashes(std::slice::from_ref(&sodium), &[], std::slice::from_ref(jar)).remove(0);
        let takes = voxy(json!(["=0.8.4", "=0.8.6", "=0.8.7", "=0.8.11", "=0.8.12"]));

        let change = performance_set_pin(&catalog, &profile, std::slice::from_ref(&entry), std::slice::from_ref(&sodium), &clash(&takes), &planned, &version).await.expect("Sodium changes");
        assert_eq!((change["status"].as_str(), change["versionId"].as_str()), (Some("ok"), Some("NFkjnzWE")), "{change}");
        assert_eq!(change["message"], "Sodium 0.8.15 → 0.8.12, required by Voxy");
        assert_eq!(change["replaces"], entry.file_name.as_str());

        let mut own = entry.clone();
        own.source = "user".into();
        assert!(performance_set_pin(&catalog, &profile, &[own], std::slice::from_ref(&sodium), &clash(&takes), &planned, &version).await.is_none(), "the player's own Sodium stays");
        let narrow = voxy(json!("=0.8.11"));
        assert!(performance_set_pin(&catalog, &profile, std::slice::from_ref(&entry), std::slice::from_ref(&sodium), &clash(&narrow), &planned, &version).await.is_none(), "a build the jar doesn't take");

        // Repair, for a Voxy put in by hand (no Modrinth record to name a build): the newest Sodium build it takes.
        let pick = matching_build(&catalog, "AANobbMI", &profile, &json!(["=0.8.4", "=0.8.6", "=0.8.7", "=0.8.11", "=0.8.12"])).await.unwrap();
        assert_eq!(pick.as_ref().and_then(|v| v["id"].as_str()), Some("NFkjnzWE"), "0.8.14 is newer but not taken");
        assert!(matching_build(&catalog, "AANobbMI", &profile, &json!("=0.8.3")).await.unwrap().is_none());
    }

    #[test]
    fn an_install_whose_jars_clash_with_the_profile_never_goes_in() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let profile = Profile { id: "p1".into(), name: "26.3".into(), game_version: "26.3".into(), loader: "fabric".into(), ..Default::default() };
        crate::data::save_profiles(&state, &crate::data::ProfilesFile { selected: None, profiles: vec![profile.clone()] }).unwrap();
        let mods = state.paths.profile_dir("p1").join("mods");
        crate::perfcore::test_jar(&mods, "iris-fabric-1.11.7+mc26.3.jar", r#"{"id":"iris","name":"Iris","version":"1.11.7+mc26.3","depends":{"sodium":["0.9.x"]}}"#);
        crate::perfcore::test_jar(&mods, "sodium-fabric-0.9.2+mc26.3.jar", r#"{"id":"sodium","name":"Sodium","version":"0.9.2+mc26.3","breaks":{"iris":"<=1.11.2"}}"#);
        let sodium_entry = ContentEntry { kind: "mod".into(), project_id: "AANobbMI".into(), version_id: "bAZQdGpg".into(), title: "Sodium".into(), file_name: "sodium-fabric-0.9.2+mc26.3.jar".into(), source: "flint".into(), ..Default::default() };
        save(&state, "p1", &[sodium_entry]).unwrap();
        let staging = state.paths.profile_dir("p1").join(".flint-staging-test");
        let sodium_093 = |source: &str| {
            crate::perfcore::test_jar(&staging, "sodium-fabric-0.9.3+mc26.3.jar", r#"{"id":"sodium","name":"Sodium","version":"0.9.3+mc26.3","breaks":{"iris":"<=1.12.0"}}"#);
            let mut s = staged_file(&state, "mod", "sodium-fabric-0.9.3+mc26.3.jar", None, &std::fs::read(staging.join("sodium-fabric-0.9.3+mc26.3.jar")).unwrap());
            s.entry.project_id = "AANobbMI".into();
            s.entry.source = source.into();
            s
        };
        // Asked for by the player: the batch stops, with the reason.
        let error = fits_with_mods(&state, &profile, "p1", vec![sodium_093("user")]).err().expect("refused");
        assert!(error.contains("Sodium 0.9.3+mc26.3 doesn't work with Iris 1.11.7+mc26.3") && error.contains("nothing was installed"), "{error}");
        // Flint's own pick (the performance set): it waits, and the rest of the batch goes ahead.
        let other = staged_file(&state, "mod", "other.jar", None, b"not a jar");
        let kept = fits_with_mods(&state, &profile, "p1", vec![sodium_093("flint"), other]).unwrap();
        assert_eq!(kept.iter().map(|s| s.entry.file_name.as_str()).collect::<Vec<_>>(), ["other.jar"]);
        // Sodium 0.9.2 for an Iris going in next to it: fine.
        let iris_staged = {
            crate::perfcore::test_jar(&staging, "iris-new.jar", r#"{"id":"iris","name":"Iris","version":"1.11.7+mc26.3","depends":{"sodium":["0.9.x"]}}"#);
            staged_file(&state, "mod", "iris-new.jar", None, &std::fs::read(staging.join("iris-new.jar")).unwrap())
        };
        assert_eq!(fits_with_mods(&state, &profile, "p1", vec![iris_staged]).unwrap().len(), 1);
    }

    #[tokio::test]
    async fn a_search_modrinth_cant_fill_asks_curseforge_through_flint_s_proxy() {
        let dir = TestDir::new();
        let mut state = AppState::for_tests(dir.0.clone());
        let card = |id: u64, name: &str, slug: &str, summary: &str, downloads: u64| {
            json!({ "id": id, "classId": 6, "slug": slug, "name": name, "summary": summary, "downloadCount": downloads, "dateReleased": "2026-11-01T00:00:00Z", "categories": [], "links": {} })
        };
        // CurseForge's own order: a cheat first, then a little-used copy, then the well-known mod.
        let body = json!({ "data": [
            card(3, "Chunk Animator Killaura", "chunk-animator-ka", "Chunk animator with kill aura", 40_000_000),
            card(1, "Chunk Animator Plus", "chunk-animator-plus", "Animates chunks", 900),
            card(2, "Chunk Animator", "chunk-animator", "Animates chunks as they load", 9_000_000),
        ], "pagination": { "index": 0, "pageSize": 3, "totalCount": 3 } })
        .to_string();
        let ok: &'static str = Box::leak(format!("HTTP/1.1 200 OK\r\ncontent-type: application/json\r\ncontent-length: {}\r\nconnection: close\r\n\r\n{body}", body.len()).into_boxed_str());
        let no_key = "HTTP/1.1 503 Service Unavailable\r\ncontent-type: application/json\r\ncontent-length: 34\r\nconnection: close\r\n\r\n{\"error\":\"curseforge_unavailable\"}";
        let (base, seen) = curseforge::tests::canned(vec![no_key, ok]);
        state.curseforge = curseforge::CurseForge::at(base);
        let profile = Profile { id: "p".into(), game_version: "1.21.11".into(), loader: "fabric".into(), ..Default::default() };
        let nothing = HashSet::new();

        // Until the Store's proxy has its key: nothing, quietly (the request stays unmatched as before).
        assert_eq!(curseforge_pick(&state, "chunk animator", "mod", &profile, &nothing).await, None);
        // With it: the well-known match, never the cheat, a Fabric build for this exact version asked for.
        assert_eq!(curseforge_pick(&state, "chunk animator", "mod", &profile, &nothing).await.as_deref(), Some("cf:2"));
        // Another request of the same batch took it: the other match.
        let taken: HashSet<String> = ["cf:2".to_owned()].into();
        assert_eq!(curseforge_pick(&state, "chunk animator", "mod", &profile, &taken).await.as_deref(), Some("cf:1"));
        // 1.8.9 mods aren't asked for at all: CurseForge can't tell Ornithe builds from Legacy Fabric ones.
        let legacy = Profile { game_version: "1.8.9".into(), ..profile.clone() };
        assert_eq!(curseforge_pick(&state, "chunk animator", "mod", &legacy, &nothing).await, None);

        let seen = seen.lock().unwrap().clone();
        assert_eq!(seen.len(), 2, "the third ask is the cache's and 1.8.9 sends none: {seen:?}");
        for line in &seen {
            for part in ["GET /v1/mods/search/?gameId=432&classId=6&", "searchFilter=chunk+animator", "modLoaderType=4", "gameVersion=1.21.11"] {
                assert!(line.contains(part), "{part} in {line}");
            }
        }
    }

    #[tokio::test]
    async fn curseforge_content_is_planned_with_its_dependencies_and_links_where_flint_cant_download() {
        let cf_mod = |id: u64, slug: &str, name: &str| {
            curseforge::project_of(&json!({ "id": id, "classId": 6, "slug": slug, "name": name, "latestFilesIndexes": [{ "gameVersion": "1.21.1", "fileId": 1, "modLoader": 4 }], "links": { "websiteUrl": format!("https://www.curseforge.com/minecraft/mc-mods/{slug}") } }))
        };
        let file = |id: u64, mod_id: u64, deps: Value, url: Option<&str>| {
            curseforge::version_of(&json!({ "id": id, "modId": mod_id, "displayName": format!("File {id}"), "fileName": format!("f{id}.jar"), "releaseType": 1, "fileDate": "2026-10-01T00:00:00Z", "fileLength": 10, "gameVersions": ["1.21.1", "Fabric"], "downloadUrl": url, "hashes": [{ "value": "ab", "algo": 1 }], "dependencies": deps }))
        };
        let catalog = CurseForgeCatalog {
            projects: vec![cf_mod(248787, "appleskin", "AppleSkin"), cf_mod(306612, "fabric-api", "Fabric API"), cf_mod(451136, "simple-voice-chat", "Simple Voice Chat"), cf_mod(238222, "jei", "JEI")],
            files: vec![
                file(5001, 248787, json!([{ "modId": 306612, "relationType": 3 }, { "modId": 238222, "relationType": 2 }]), Some("https://edge.forgecdn.net/files/5/1/f5001.jar")),
                file(6001, 306612, json!([]), Some("https://edge.forgecdn.net/files/6/1/f6001.jar")),
                file(8501, 238222, json!([]), Some("https://edge.forgecdn.net/files/8/501/f8501.jar")),
                file(7001, 451136, json!([{ "modId": 306612, "relationType": 3 }]), None),
            ],
        };
        let profile = Profile { id: "p".into(), game_version: "1.21.1".into(), loader: "fabric".into(), ..Default::default() };
        let root = |id: &str| Pending { project: catalog.projects.iter().find(|p| p["id"] == id).unwrap().clone(), kind: "mod".into(), version_id: None, source: "user".into(), reason: None, required_by: None, required: true };

        // Nothing installed: AppleSkin brings Fabric API from CurseForge, and offers JEI.
        let plan = resolve_among(&catalog, &[], &profile, vec![root("cf:248787")]).await.unwrap();
        let items = plan["items"].as_array().unwrap();
        let by = |id: &str| items.iter().find(|i| i["projectId"] == id).unwrap_or_else(|| panic!("{id}: {items:?}"));
        assert_eq!((by("cf:248787")["status"].as_str(), by("cf:248787")["versionId"].as_str()), (Some("ok"), Some("cf:5001")));
        assert_eq!((by("cf:306612")["source"].as_str(), by("cf:306612")["status"].as_str()), (Some("dependency"), Some("ok")));
        assert_eq!(by("cf:238222")["source"], "optional");
        assert!(plan["blockers"].as_array().unwrap().is_empty());

        // Fabric API from Modrinth is already there: the CurseForge copy isn't added.
        let installed = [ContentEntry { kind: "mod".into(), project_id: "P7dR8mSH".into(), slug: "fabric-api".into(), title: "Fabric API".into(), file_name: "fabric-api.jar".into(), ..Default::default() }];
        let plan = resolve_among(&catalog, &installed, &profile, vec![root("cf:248787")]).await.unwrap();
        assert!(!plan["items"].as_array().unwrap().iter().any(|i| i["projectId"] == "cf:306612"), "{}", plan["items"]);

        // Its author keeps it on CurseForge: never downloaded, linked instead, and it blocks the install.
        let plan = resolve_among(&catalog, &[], &profile, vec![root("cf:451136")]).await.unwrap();
        let voice = &plan["items"][0];
        assert_eq!(voice["status"], "unavailable");
        assert_eq!(voice["externalUrl"], "https://www.curseforge.com/minecraft/mc-mods/simple-voice-chat/files/7001");
        assert_eq!(plan["blockers"].as_array().unwrap().len(), 1);

        // A vanilla profile takes no CurseForge mods either.
        let vanilla = Profile { loader: "vanilla".into(), ..profile.clone() };
        let plan = resolve_among(&catalog, &[], &vanilla, vec![root("cf:248787")]).await.unwrap();
        assert_eq!(plan["items"][0]["status"], "unavailable");
    }

    #[test]
    fn missing_requirements_are_explained_in_plain_words() {
        let missing = |id: &str, by: &[&str]| crate::perfcore::Missing { id: id.into(), needed_by: by.iter().map(|s| s.to_string()).collect() };
        let lines = missing_lines(&[
            missing("fabric-api", &["AppleSkin", "Axiom", "Capes", "Voxy"]),
            missing("cloth-config2", &["Minimap"]),
            missing("odd_lib", &["A", "B"]),
            missing("never_shown", &["C"]),
        ]);
        assert_eq!(lines.len(), 3, "at most three lines");
        assert_eq!(lines[0], "AppleSkin, Axiom and 2 more need Fabric API, which isn't in this profile. Add it from the Library (or switch it back on), or remove those mods.");
        assert_eq!(lines[1], "Minimap needs Cloth Config API, which isn't in this profile. Add it from the Library (or switch it back on), or remove that mod.");
        assert!(lines[2].starts_with("A and B need the mod “odd_lib”"), "{}", lines[2]);
        // Every library Play adds has a real Modrinth project and a name.
        for (id, slug, name) in LIBRARIES {
            assert!(!id.is_empty() && crate::modrinth::valid_id(slug) && !name.is_empty(), "{id}");
        }
    }

    #[test]
    fn ornithe_mods_missing_osl_modules_get_osl() {
        // Titanium and MinecraftCapes require `osl-entrypoints`; AxolotlClient `osl-keybinds` and more: all are OSL.
        for module in ["osl", "osl-entrypoints", "osl-keybinds", "osl-resource-loader"] {
            assert_eq!(library_for(module).map(|(_, slug, _)| *slug), Some("osl"), "{module}");
        }
        assert_eq!(library_for("fabric").map(|(_, slug, _)| *slug), Some("fabric-api"));
        assert_eq!(library_for("oslo"), None, "only OSL's own ids");
        let lines = missing_lines(&[crate::perfcore::Missing { id: "osl-entrypoints".into(), needed_by: vec!["Titanium".into()] }]);
        assert!(lines[0].starts_with("Titanium needs Ornithe Standard Libraries"), "{}", lines[0]);
    }


    /// 2026-10-13, the fixtures' "today".
    const NOW: u64 = 1_791_849_600;

    fn hits() -> Vec<Value> {
        serde_json::from_str(r#"[
            {"project_id":"AAAA1111","slug":"pvp-reach-plus","title":"Reach+","description":"Longer reach in PvP","downloads":900000,"date_modified":"2026-09-01T00:00:00Z"},
            {"project_id":"BBBB2222","slug":"old-sprint","title":"Old Sprint","description":"Toggle sprint","downloads":5000000,"date_modified":"2023-01-10T00:00:00Z"},
            {"project_id":"CCCC3333","slug":"toggle-sprint-display","title":"Toggle Sprint Display","description":"Shows your sprint state","downloads":20000,"date_modified":"2026-05-01T00:00:00Z"},
            {"project_id":"DDDD4444","slug":"sprint-tweaks","title":"Sprint Tweaks","description":"Sprint options","downloads":80000,"date_modified":"2026-08-01T00:00:00Z"},
            {"project_id":"EEEE5555","slug":"ghostly","title":"Ghostly","description":"A ghost client with autoclicker","downloads":1,"date_modified":"2026-10-01T00:00:00Z"}
        ]"#).unwrap()
    }

    #[test]
    fn dates_parse_to_seconds() {
        assert_eq!(date_secs("1970-01-01T00:00:00Z"), Some(0));
        assert_eq!(date_secs("2026-10-13T08:00:00.123Z"), Some(NOW));
        assert_eq!(date_secs("2024-02-29"), Some(1_709_164_800));
        assert_eq!(date_secs("soon"), None);
        assert_eq!(date_secs("2026-13-01"), None);
    }

    #[test]
    fn clear_cheats_are_recognised_without_false_alarms() {
        let hit = |title: &str, slug: &str, description: &str| json!({ "title": title, "slug": slug, "description": description });
        for cheat in [
            hit("Reach+", "pvp-reach-plus", ""),
            hit("Reach Display", "longer-reach", "Shows the distance of your hits"),
            hit("Simple X-Ray", "simple-x-ray", ""),
            hit("Combat Helper", "combat-helper", "Kill Aura and aimbot for anarchy servers"),
            hit("ESP Boxes", "esp-boxes", ""),
            hit("Tools", "tools", "An auto clicker"),
        ] {
            assert!(looks_like_cheat(&cheat), "{cheat}");
        }
        for fine in [
            hit("Freecam", "freecam", "Fly around your world, client-side"),
            hit("Sodium", "sodium", "Reach higher frame rates, esp. on older GPUs"),
            hit("Entity Culling", "entityculling", "Skips rendering hidden entities"),
            hit("Xaero's Minimap", "xaeros-minimap", "Displays the map of the area around you"),
            hit("Reach Display", "reach-display", "Shows the distance of your last hit"),
            hit("Combat Reach Indicator", "combat-reach-indicator", ""),
        ] {
            assert!(!looks_like_cheat(&fine), "{fine}");
        }
    }

    #[test]
    fn search_picks_skip_cheats_and_prefer_maintained_projects() {
        let hits = hits();
        // #1 is a reach cheat (skipped). #2 hasn't been updated since 2023, so the maintained #3
        // right behind it wins.
        assert_eq!(pick_search_hit(&hits, &HashSet::new(), NOW).as_deref(), Some("CCCC3333"));
        // A pick another request already took is passed over. Stale #2 and maintained #4 now rank
        // equally, and downloads break that tie.
        let taken: HashSet<String> = ["CCCC3333".to_owned()].into();
        assert_eq!(pick_search_hit(&hits, &taken, NOW).as_deref(), Some("BBBB2222"));
        // Relevance still leads: a maintained top hit wins over more popular ones further down.
        assert_eq!(pick_search_hit(&hits[1..], &HashSet::new(), date_secs("2023-06-01").unwrap()).as_deref(), Some("BBBB2222"));
        // Only cheats: nothing is picked.
        assert_eq!(pick_search_hit(&[hits[0].clone(), hits[4].clone()], &HashSet::new(), NOW), None);
        assert_eq!(pick_search_hit(&[], &HashSet::new(), NOW), None);
    }

    #[test]
    fn search_picks_prefer_well_known_projects_close_behind() {
        // Modrinth's "minimap" hits on 1.21.11 (2026-12-17), reordered: a little-used project first, the best known right behind.
        let hits: Vec<Value> = serde_json::from_str(r#"[
            {"project_id":"CHRT1111","slug":"charted-minimap","title":"Charted – Minimap, World Map & Waypoints","downloads":1642,"follows":10,"date_modified":"2026-09-14T00:00:00Z"},
            {"project_id":"XAER2222","slug":"xaeros-minimap","title":"Xaero's Minimap","downloads":125030997,"follows":19933,"date_modified":"2026-09-15T00:00:00Z"},
            {"project_id":"VOXL3333","slug":"voxelmap-updated","title":"VoxelMap-Updated","downloads":1405060,"follows":702,"date_modified":"2026-09-10T00:00:00Z"}
        ]"#).unwrap();
        assert_eq!(pick_search_hit(&hits, &HashSet::new(), NOW).as_deref(), Some("XAER2222"), "the well-known project one place behind wins");
        // Enough follows keep a newer project in its place, though its downloads are still low.
        let mut followed = hits.clone();
        followed[0]["follows"] = json!(500);
        assert_eq!(pick_search_hit(&followed, &HashSet::new(), NOW).as_deref(), Some("CHRT1111"));
        // One place only: a little-used top hit still beats a well-known project two places down.
        let far = vec![hits[0].clone(), json!({"project_id":"MIDD4444","slug":"mid","title":"Mid Minimap","downloads":30000,"follows":30,"date_modified":"2026-09-01T00:00:00Z"}), hits[1].clone()];
        assert_eq!(pick_search_hit(&far, &HashSet::new(), NOW).as_deref(), Some("CHRT1111"));
        // Popularity is measured against maintained projects: a huge abandoned one doesn't push the rest down.
        let stale_giant: Vec<Value> = serde_json::from_str(r#"[
            {"project_id":"SSSS1111","slug":"old-giant","title":"Old Giant","downloads":90000000,"follows":9000,"date_modified":"2022-01-01T00:00:00Z"},
            {"project_id":"MMMM2222","slug":"maintained","title":"Maintained","downloads":40000,"follows":40,"date_modified":"2026-09-01T00:00:00Z"}
        ]"#).unwrap();
        assert_eq!(pick_search_hit(&stale_giant, &HashSet::new(), NOW).as_deref(), Some("MMMM2222"));
    }

    #[test]
    fn a_pick_already_taken_is_reused_when_nothing_else_fits() {
        let hits = hits();
        let taken: HashSet<String> = ["BBBB2222".to_owned()].into();
        assert_eq!(pick_search_hit(&hits[1..2], &taken, NOW).as_deref(), Some("BBBB2222"));
    }

    #[test]
    fn file_names_cannot_traverse_folders() {
        assert!(safe_name("sodium-0.9.2.jar").is_ok());
        for bad in ["", "..", ".hidden", "../x.jar", "a/b.jar", "a\\b.jar", "C:x.jar"] {
            assert!(safe_name(bad).is_err(), "{bad:?} must be refused");
        }
        assert!(safe_name(&"a".repeat(181)).is_err());
    }

    #[test]
    fn the_files_tab_counts_each_folder_and_the_whole_profile_in_one_walk() {
        let dir = TestDir::new();
        let root = dir.0.clone();
        let write = |rel: &str, bytes: usize| {
            let path = root.join(rel);
            std::fs::create_dir_all(path.parent().unwrap()).unwrap();
            std::fs::write(path, vec![0u8; bytes]).unwrap();
        };
        write("mods/a.jar", 100);
        write("mods/b.jar", 50);
        write("mods/.flint-scan.json", 7);
        write("saves/World/region/r.0.0.mca", 4096);
        write("saves/World/level.dat", 10);
        write("options.txt", 3);
        write("crash-reports/c.txt", 20);
        let got = profile_folder_sizes(&root);
        let folder = |id: &str| got["folders"].as_array().unwrap().iter().find(|f| f["id"] == id).cloned().unwrap();
        assert_eq!(folder("mods")["count"], 2, "dot files aren't items");
        assert_eq!(folder("mods")["size"], 157, "but they take room");
        assert_eq!(folder("saves")["count"], 1);
        assert_eq!(folder("saves")["size"], 4106);
        assert_eq!(folder("shaderpacks")["exists"], false);
        assert_eq!(folder("shaderpacks")["size"], 0);
        assert_eq!(folder("mods")["exists"], true);
        assert_eq!(got["total"], 157 + 4106 + 3 + 20);
        assert_eq!(got["folders"].as_array().unwrap().len(), 7);
    }

    #[test]
    fn manifest_entries_naming_files_outside_their_folder_are_dropped() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let entry = |file: &str| ContentEntry { kind: "mod".into(), project_id: file.into(), version_id: "v".into(), title: file.into(), file_name: file.into(), ..Default::default() };
        let mut kept_without_backup = entry("lithium.jar");
        kept_without_backup.previous = Some(Box::new(entry("../../../outside.jar")));
        let mut world_pack = entry("pack.zip");
        world_pack.world = Some("../elsewhere".into());
        let mut with_backup = entry("sodium-0.9.2.jar");
        with_backup.previous = Some(Box::new(entry("sodium-0.9.1.jar")));
        let planted = vec![with_backup, entry("../../outside.txt"), entry("..\\outside.txt"), entry("C:\\Windows\\x.jar"), entry(".hidden.jar"), kept_without_backup, world_pack];
        write_json(&manifest_path(&state, "p1"), &planted).unwrap();

        let loaded = load(&state, "p1");
        let names: Vec<&str> = loaded.iter().map(|e| e.file_name.as_str()).collect();
        assert_eq!(names, ["sodium-0.9.2.jar", "lithium.jar"]);
        assert_eq!(loaded[0].previous.as_ref().map(|p| p.file_name.as_str()), Some("sodium-0.9.1.jar"), "a plain earlier version is kept");
        assert!(loaded[1].previous.is_none(), "an earlier version outside the folder is forgotten");
        // The older mods-only manifest is read the same way.
        std::fs::remove_file(manifest_path(&state, "p1")).unwrap();
        write_json(&state.paths.profile_dir("p1").join("flint-mods.json"), &vec![entry("/etc/passwd"), entry("ok.jar")]).unwrap();
        assert_eq!(load(&state, "p1").iter().map(|e| e.file_name.as_str()).collect::<Vec<_>>(), ["ok.jar"]);
    }

    #[test]
    fn redaction_hides_tokens_and_their_arguments() {
        let jwt = format!("eyJ{}.{}.{}", "a".repeat(20), "b".repeat(20), "c".repeat(20));
        let out = redact(&format!("--username Steve --accessToken secret123 --session other456\nbearer {jwt} end"));
        assert!(!out.contains("secret123") && !out.contains("other456") && !out.contains(&jwt), "{out}");
        assert!(out.contains("--username Steve"), "harmless text stays readable: {out}");
        assert!(out.contains("[hidden token]"));
    }

    #[test]
    fn resolve_requests_default_to_mods_and_accept_resource_packs() {
        let parse = |text: &str| serde_json::from_str::<ResolveRequest>(text).unwrap();
        let plain = parse(r#"{"query":"sodium","source":"assistant"}"#);
        assert_eq!(resolve_kind(plain.kind.as_deref()), Some("mod"));
        let pack = parse(r#"{"project":"faithful-32x","source":"user","kind":"resourcepack"}"#);
        assert_eq!(resolve_kind(pack.kind.as_deref()), Some("resourcepack"));
        assert_eq!(resolve_kind(Some("mod")), Some("mod"));
        assert_eq!(resolve_kind(Some("shader")), Some("shader"));
        for other in ["datapack", "modpack", "RESOURCEPACK", ""] {
            assert_eq!(resolve_kind(Some(other)), None, "{other}");
        }
    }

    #[test]
    fn shader_searches_find_iris_shader_packs_and_need_fabric() {
        // The same facets the Library uses for shader packs on a Fabric profile.
        assert_eq!(search_facets("shader", "1.21.11"), json!([["project_type:shader"], ["categories:iris"], ["versions:1.21.11"]]));
        assert_eq!(loaders_for("shader"), ["iris"]);
        assert_eq!(resolve_refusal(Some("shader"), true), None);
        assert_eq!(resolve_refusal(Some("shader"), false), Some("Shader packs need a Fabric profile with Iris"));
        assert!(vanilla_refuses_all(false, &[Some("shader")]));
    }

    #[test]
    fn search_hits_must_match_the_search() {
        // Shared with the app's planner (src/lib/assistPlan.ts), so both decide the same way.
        let fixture: Value = serde_json::from_str(include_str!("../../src/lib/relevanceCases.json")).unwrap();
        let cases = fixture["cases"].as_array().unwrap();
        assert!(cases.len() >= 20);
        for case in cases {
            let query = case["query"].as_str().unwrap();
            assert_eq!(matches_query(query, &case["hit"]), case["match"].as_bool().unwrap(), "{query} vs {}", case["hit"]["title"]);
        }
    }

    #[test]
    fn stemming_and_vague_words() {
        for (word, stemmed) in [("boosting", "boost"), ("lowers", "low"), ("smaller", "small"), ("shields", "shield"), ("keystrokes", "keystrok"), ("keystroke", "keystrok"), ("status", "status"), ("iris", "iris"), ("inventories", "inventory"), ("armour", "armor"), ("boxes", "box")] {
            assert_eq!(stem(word), stemmed, "{word}");
        }
        assert!(query_terms("useful").is_empty() && query_terms("lets").is_empty() && query_terms("the best boosting").is_empty());
        assert_eq!(query_terms("good PvP armour HUDs"), ["pvp", "armor", "hud"]);
    }

    #[test]
    fn a_search_whose_hits_dont_match_picks_the_next_hit_or_nothing() {
        let fixture: Value = serde_json::from_str(include_str!("../../src/lib/relevanceCases.json")).unwrap();
        let hit = |title: &str| fixture["cases"].as_array().unwrap().iter().map(|c| c["hit"].clone()).find(|h| h["title"] == title).unwrap();
        // "armor hud": the elytra mod ranks first in this list but doesn't match; the next hit does.
        let hits = [hit("Elytra Swapper"), hit("Armor Hud")];
        let relevant: Vec<Value> = hits.iter().filter(|h| matches_query("armor hud", h)).cloned().collect();
        assert_eq!(pick_search_hit(&relevant, &HashSet::new(), NOW).as_deref(), Some("AghHBZC5"));
        // "boosting": nothing matches, so nothing is picked (reported as unmatched).
        let hits = [hit("Disable Elytra Outside The End"), hit("Bow Boostin' (BETA)")];
        assert!(hits.iter().all(|h| !matches_query("boosting", h)));
    }

    #[test]
    fn resource_pack_searches_use_resource_pack_facets() {
        assert_eq!(search_facets("resourcepack", "26.3"), json!([["project_type:resourcepack"], ["versions:26.3"]]));
        let mods = search_facets("mod", "26.3");
        assert_eq!(mods[0], json!(["project_type:mod"]));
        assert_eq!(mods[1], json!(["categories:fabric"]));
        assert_eq!(mods[3], json!(["client_side:required", "client_side:optional"]));
        assert_eq!(loaders_for("resourcepack"), ["minecraft"], "resource pack versions are matched on the minecraft loader");
    }

    #[test]
    fn vanilla_profiles_resolve_resource_packs_and_report_mods() {
        // Fabric: everything known is searched.
        assert_eq!(resolve_refusal(Some("mod"), true), None);
        assert_eq!(resolve_refusal(Some("resourcepack"), true), None);
        // Vanilla: packs are searched, mods are reported unmatched.
        assert_eq!(resolve_refusal(Some("resourcepack"), false), None);
        assert_eq!(resolve_refusal(Some("mod"), false), Some("Mods need a Fabric profile"));
        assert!(resolve_refusal(None, true).is_some());
        // The whole call fails on vanilla only when nothing could resolve.
        assert!(vanilla_refuses_all(false, &[Some("mod"), Some("mod")]));
        assert!(vanilla_refuses_all(false, &[]));
        assert!(!vanilla_refuses_all(false, &[Some("mod"), Some("resourcepack")]));
        assert!(!vanilla_refuses_all(true, &[Some("mod")]));
    }

    #[test]
    fn a_1_8_9_fabric_profile_takes_ornithe_mods_but_no_shader_packs() {
        let profile = |version: &str, loader: &str| Profile { game_version: version.into(), loader: loader.into(), ..Profile::default() };
        for version in ["26.3", "1.21.11", "1.21.1", "1.19.2"] {
            assert!(takes(&profile(version, "fabric"), "mod") && takes(&profile(version, "fabric"), "shader"), "{version}");
        }
        let ornithe = profile("1.8.9", "fabric");
        assert!(takes_mods(&ornithe) && takes(&ornithe, "mod") && takes(&ornithe, "resourcepack"), "Ornithe builds go in");
        assert!(!takes(&ornithe, "shader") && refusal(&ornithe, "shader").contains("Iris"), "no Iris for 1.8.9");
        assert!(!takes(&profile("26.3", "vanilla"), "mod") && takes(&profile("26.3", "vanilla"), "resourcepack"));
        assert!(no_mods_reason(&profile("26.3", "vanilla")).contains("vanilla"));
        // Resolve searches (Flint AI) ask for Ornithe builds on 1.8.9 too.
        assert_eq!(search_facets("mod", "1.8.9")[1], json!(["categories:ornithe"]));
        assert_eq!(search_facets("mod", "1.21.11")[1], json!(["categories:fabric"]));
    }

    /// Modrinth's 1.8.9 builds as published (2026-11-12): e4mc Retro has an `ornithe` build and a `fabric`+`legacy-fabric`
    /// one; a sprint mod (Ornithe) requires OSL, a config library, Fabric Language Kotlin (Fabric builds only, no 1.8.9 listed) and,
    /// per Modrinth, AxolotlClient requires Fabric API (which has no 1.8.9 build and isn't in its jar's `depends`).
    #[test]
    fn versions_for_1_8_9_must_be_ornithe_builds() {
        let v = |project: &str, loaders: &[&str], games: &[&str]| json!({ "project_id": project, "loaders": loaders, "game_versions": games });
        assert!(fits(&v("e4mc", &["ornithe"], &["1.8.9"]), "mod", "1.8.9"));
        assert!(!fits(&v("e4mc", &["fabric", "legacy-fabric"], &["1.8.9"]), "mod", "1.8.9"), "Legacy Fabric's build");
        assert!(!fits(&v("e4mc", &["fabric"], &["1.8.9"]), "mod", "1.8.9"), "a 1.8.9 `fabric` build is Legacy Fabric's");
        assert!(fits(&v("ksyxis", &["fabric", "legacy-fabric", "ornithe", "quilt"], &["1.8.9"]), "mod", "1.8.9"), "one jar for every loader");
        assert!(!fits(&v("e4mc", &["ornithe"], &["1.12.2"]), "mod", "1.8.9"));
        assert!(fits(&v("Ha28R6CL", &["fabric"], &["1.21.11"]), "mod", "1.8.9"), "Fabric Language Kotlin, any version");
        assert!(!fits(&v("P7dR8mSH", &["fabric"], &["1.21.11"]), "mod", "1.8.9"), "Fabric API isn't a shared library");
        // Elsewhere nothing changed: an `ornithe`-only build never goes into a modern profile.
        assert!(fits(&v("e4mc", &["fabric"], &["1.21.11"]), "mod", "1.21.11"));
        assert!(!fits(&v("e4mc", &["ornithe"], &["1.21.11"]), "mod", "1.21.11"));
        assert!(fits(&v("pack", &["minecraft"], &["1.8.9"]), "resourcepack", "1.8.9"), "resource packs as before");
    }

    #[tokio::test]
    async fn a_1_8_9_plan_takes_ornithe_builds_and_their_libraries() {
        let project = |id: &str, title: &str, loaders: &[&str]| json!({ "id": id, "slug": id, "title": title, "project_type": "mod", "loaders": loaders, "client_side": "required" });
        let version = |id: &str, project: &str, loaders: &[&str], games: &[&str], deps: Value| {
            json!({ "id": id, "project_id": project, "version_number": id, "version_type": "release", "game_versions": games, "loaders": loaders, "dependencies": deps, "files": [{ "filename": format!("{id}.jar"), "primary": true, "url": format!("https://cdn.modrinth.com/{id}.jar"), "hashes": { "sha512": "ab" }, "size": 10 }] })
        };
        let req = |project: &str| json!({ "project_id": project, "dependency_type": "required" });
        let catalog = CurseForgeCatalog {
            projects: vec![
                project("sprintmod", "Sprint Mod", &["forge", "ornithe"]),
                project("osl", "Ornithe Standard Libraries", &["ornithe"]),
                project("Ha28R6CL", "Fabric Language Kotlin", &["fabric"]),
                project("P7dR8mSH", "Fabric API", &["fabric"]),
                project("e4mc", "e4mc Retro", &["fabric", "forge", "legacy-fabric", "ornithe"]),
                project("legacyonly", "Legacy Only", &["fabric", "legacy-fabric"]),
            ],
            files: vec![
                version("sprintmod-133", "sprintmod", &["ornithe"], &["1.8.9"], json!([req("osl"), req("Ha28R6CL"), req("P7dR8mSH")])),
                version("sprintmod-forge", "sprintmod", &["forge"], &["1.8.9"], json!([])),
                version("osl-0231", "osl", &["ornithe"], &["1.8.9"], json!([])),
                version("flk-1137", "Ha28R6CL", &["fabric"], &["1.21.11", "26.3"], json!([])),
                version("fabric-api-1", "P7dR8mSH", &["fabric"], &["1.21.11"], json!([])),
                // Legacy Fabric's build is the newer one: it's still passed over.
                version("e4mc-fabric-102", "e4mc", &["fabric", "legacy-fabric"], &["1.8.9"], json!([])),
                version("e4mc-ornithe-101", "e4mc", &["ornithe"], &["1.8.9"], json!([req("osl")])),
                version("legacyonly-1", "legacyonly", &["fabric", "legacy-fabric"], &["1.8.9"], json!([])),
            ],
        };
        let profile = Profile { id: "p".into(), game_version: "1.8.9".into(), loader: "fabric".into(), ..Default::default() };
        let root = |id: &str, kind: &str| Pending { project: catalog.projects.iter().find(|p| p["id"] == id).unwrap().clone(), kind: kind.into(), version_id: None, source: "user".into(), reason: None, required_by: None, required: true };

        let plan = resolve_among(&catalog, &[], &profile, vec![root("sprintmod", "mod"), root("e4mc", "mod"), root("legacyonly", "mod")]).await.unwrap();
        let items = plan["items"].as_array().unwrap();
        let by = |id: &str| items.iter().find(|i| i["projectId"] == id).unwrap_or_else(|| panic!("{id}: {items:?}"));
        let status = |id: &str| (by(id)["status"].as_str().unwrap().to_owned(), by(id)["versionId"].as_str().map(str::to_owned));
        assert_eq!(status("sprintmod"), ("ok".into(), Some("sprintmod-133".into())));
        assert_eq!(status("osl"), ("ok".into(), Some("osl-0231".into())));
        assert_eq!(status("Ha28R6CL"), ("ok".into(), Some("flk-1137".into())), "Kotlin's Fabric build, though it lists no 1.8.9");
        assert_eq!(status("P7dR8mSH").0, "not-needed", "no Ornithe build of Fabric API exists");
        assert!(by("P7dR8mSH")["message"].as_str().unwrap().contains("Ornithe"));
        assert_eq!(status("e4mc"), ("ok".into(), Some("e4mc-ornithe-101".into())), "the Ornithe build, never the newer Legacy Fabric one");
        assert_eq!(status("legacyonly").0, "unavailable");
        assert!(by("legacyonly")["message"].as_str().unwrap().contains("Ornithe build"), "{:?}", by("legacyonly")["message"]);

        // On 1.21.11 the same catalog plans as before: Fabric builds, Fabric API required.
        let modern = Profile { game_version: "1.21.11".into(), ..profile.clone() };
        let plan = resolve_among(&catalog, &[], &modern, vec![root("Ha28R6CL", "mod")]).await.unwrap();
        assert_eq!(plan["items"][0]["versionId"], "flk-1137");
    }

    #[test]
    fn author_lookups_are_batched() {
        let ids: Vec<String> = (0..45).map(|n| format!("id{n:06}")).collect();
        let paths = author_search_paths(&ids);
        assert_eq!(paths.len(), 3);
        assert!(paths[0].starts_with("/search?limit=20&facets="));
        assert!(paths[2].starts_with("/search?limit=5&facets="));
        let facets = paths[2].split("facets=").nth(1).unwrap();
        let decoded: String = url::form_urlencoded::parse(format!("f={facets}").as_bytes()).next().unwrap().1.into_owned();
        assert_eq!(serde_json::from_str::<Value>(&decoded).unwrap(), json!([["project_id:id000040", "project_id:id000041", "project_id:id000042", "project_id:id000043", "project_id:id000044"]]));
        assert!(author_search_paths(&[]).is_empty());
    }

    #[test]
    fn resource_packs_install_into_the_resourcepacks_folder() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let profile = state.paths.profile_dir("p1");
        assert_eq!(kind_dir(&state, "p1", "resourcepack", None).unwrap(), profile.join("resourcepacks"));
        assert_eq!(kind_dir(&state, "p1", "mod", None).unwrap(), profile.join("mods"));
        assert_eq!(kind_dir(&state, "p1", "shader", None).unwrap(), profile.join("shaderpacks"));
        assert!(kind_dir(&state, "p1", "modpack", None).is_err());
        // A resource pack is a .zip; a .jar is never accepted as one.
        assert!(file_fits("resourcepack", "Faithful 32x.zip"));
        assert!(!file_fits("resourcepack", "sodium.jar"));
    }

    #[test]
    fn only_expected_file_types_are_installed() {
        assert!(file_fits("mod", "Sodium.JAR"));
        assert!(!file_fits("mod", "pack.zip"));
        assert!(file_fits("resourcepack", "pack.zip"));
        assert!(!file_fits("shader", "evil.jar"));
    }

    #[test]
    fn immediatelyfast_is_left_out_on_1_19_only() {
        assert!(performance_skipped("immediatelyfast", "1.19"), "its 1.19 builds crash 1.19.0 at start");
        for v in ["1.19.2", "1.19.1", "1.21.1", "26.3"] {
            assert!(!performance_skipped("immediatelyfast", v), "{v}");
        }
        for (slug, _) in PERFORMANCE_SET {
            assert!(slug == "immediatelyfast" || !performance_skipped(slug, "1.19"), "{slug} stays in on 1.19");
        }
    }

    #[test]
    fn the_performance_set_leaves_optional_extras_and_their_libraries_out() {
        let plan = vec![
            json!({ "title": "Sodium", "source": "flint", "status": "ok", "versionId": "a" }),
            json!({ "title": "Zoomify", "source": "flint", "status": "ok", "versionId": "b" }),
            json!({ "title": "Fabric API", "source": "dependency", "status": "ok", "versionId": "c", "requiredByAll": ["Zoomify"] }),
            json!({ "title": "YACL", "source": "dependency", "status": "ok", "versionId": "d", "requiredBy": "Zoomify" }),
            json!({ "title": "Kotlin", "source": "dependency", "status": "ok", "versionId": "e", "requiredByAll": ["YACL"] }),
            json!({ "title": "Mod Menu", "source": "optional", "status": "ok", "versionId": "f", "requiredBy": "Zoomify" }),
            json!({ "title": "Text Placeholder API", "source": "dependency", "status": "ok", "versionId": "g", "requiredByAll": ["Mod Menu"] }),
            json!({ "title": "Broken", "source": "flint", "status": "unavailable" }),
        ];
        let ids: Vec<String> = performance_install_items(&plan, &HashSet::new()).into_iter().map(|i| i.version_id).collect();
        assert_eq!(ids, ["a", "b", "c", "d", "e"], "chains are followed; the extra and its library are not installed");
    }

    #[test]
    fn performance_mods_added_by_hand_are_not_installed_again() {
        let plan = vec![
            json!({ "title": "Sodium", "slug": "sodium", "source": "flint", "status": "ok", "versionId": "sodium" }),
            json!({ "title": "Lithium", "slug": "lithium", "source": "flint", "status": "ok", "versionId": "lithium" }),
            json!({ "title": "Entity Culling", "slug": "entityculling", "source": "flint", "status": "ok", "versionId": "culling" }),
            json!({ "title": "Dynamic FPS", "slug": "dynamic-fps", "source": "flint", "status": "ok", "versionId": "dynamic" }),
            json!({ "title": "Fabric API", "slug": "fabric-api", "source": "dependency", "status": "ok", "versionId": "fapi", "requiredByAll": ["Entity Culling", "Dynamic FPS"] }),
        ];
        let dir = TestDir::new();
        // The player's own Sodium and Fabric API, under file names Flint wouldn't use. Fabric API is
        // still installed for the mods that need it (theirs may be too old; Fabric loads the newer).
        crate::perfcore::test_jar(&dir.0, "my-sodium.jar", r#"{"id":"sodium","version":"0.9.1","depends":{"minecraft":"~26.3"}}"#);
        crate::perfcore::test_jar(&dir.0, "fapi.jar", r#"{"id":"fabric-api","version":"0.160.0","depends":{"minecraft":"~26.3"}}"#);
        let present = crate::perfcore::mod_ids_for(&crate::perfcore::scan_mods(&dir.0), "26.3");
        let ids: Vec<String> = performance_install_items(&plan, &present).into_iter().map(|i| i.version_id).collect();
        assert_eq!(ids, ["lithium", "culling", "dynamic", "fapi"]);

        // A copy built for another Minecraft version doesn't count: Flint installs its own as 0.4.0
        // did, so Fabric still has one that runs.
        let present = crate::perfcore::mod_ids_for(&crate::perfcore::scan_mods(&dir.0), "26.2");
        assert!(!already_present("sodium", &present));

        // With both mods that need Fabric API already there, Fabric API isn't pulled in for them.
        let present: HashSet<String> = ["entityculling", "dynamic_fps"].map(str::to_owned).into();
        let ids: Vec<String> = performance_install_items(&plan, &present).into_iter().map(|i| i.version_id).collect();
        assert_eq!(ids, ["sodium", "lithium"]);

        // A disabled copy doesn't count: the set installs its own.
        std::fs::rename(dir.0.join("my-sodium.jar"), dir.0.join("my-sodium.jar.disabled")).unwrap();
        assert!(!already_present("sodium", &crate::perfcore::mod_ids_for(&crate::perfcore::scan_mods(&dir.0), "26.3")));
        assert!(!already_present("some-other-mod", &["some-other-mod".to_owned()].into()), "unknown projects are never skipped");
    }

    #[test]
    fn minecraft_1_8_9_gets_its_own_ornithe_performance_set() {
        let slugs = |v: &str| performance_set(v).iter().map(|(s, _)| *s).collect::<Vec<_>>();
        // With the Argentum renderer where it runs (Windows), the LWJGL 2 renderer's set elsewhere.
        if cfg!(windows) {
            assert_eq!(slugs("1.8.9"), ["ksyxis", "legacydynamicfps", "pylon", "argentum"]);
        } else {
            assert_eq!(slugs("1.8.9"), ["ksyxis", "legacydynamicfps"]);
        }
        for v in ["26.3", "1.21.11", "1.19", "26.4"] {
            assert_eq!(slugs(v), ["sodium", "lithium", "ferrite-core", "immediatelyfast", "entityculling", "dynamic-fps"], "{v}");
        }
        // The 1.8.9 Dynamic FPS port is the same mod (id and settings file) as the other lines' Dynamic FPS.
        let present: HashSet<String> = ["dynamic_fps".to_owned()].into();
        assert!(already_present("legacydynamicfps", &present) && already_present("dynamic-fps", &present));
    }

    #[test]
    fn enhanced_rendering_is_default_on_1_8_9_where_it_runs_and_only_there() {
        // In 1.8.9's default set only where the switch exists (so a player can turn it off); never in another line's set.
        for v in ["26.3", "1.21.11", "1.19"] {
            assert!(performance_set(v).iter().all(|(s, _)| !ENHANCED_IDS.contains(s)), "{v}");
        }
        let in_189 = performance_set("1.8.9").iter().filter(|(s, _)| ENHANCED_IDS.contains(s)).count();
        assert_eq!(in_189, if ENHANCED_PLATFORM { ENHANCED_RENDERING_189.len() } else { 0 });
        assert!(PERFORMANCE_SET_189.iter().all(|(s, _)| !ENHANCED_IDS.contains(s)), "the LWJGL 2 renderer's set");
        assert!(ENHANCED_RENDERING_189.iter().all(|(s, _)| ENHANCED_IDS.contains(s)), "turning it off takes out what it put in");
        assert_eq!(ENHANCED_RENDERING_189.map(|(s, _)| s), ["pylon", "argentum"], "Argentum and the LWJGL 3 it needs, not Cera");
        let profile = |version: &str, loader: &str| Profile { game_version: version.into(), loader: loader.into(), ..Profile::default() };
        assert_eq!(enhanced_available(&profile("1.8.9", "fabric")), cfg!(windows), "Windows only, where it was run");
        assert!(!enhanced_available(&profile("1.8.9", "vanilla")));
        assert!(!enhanced_available(&profile("1.21.11", "fabric")));
        // On means the renderer and the LWJGL 3 it needs are both there; Cera alone is a resource-pack add-on.
        let ids = |list: &[&str]| list.iter().map(|s| s.to_string()).collect::<HashSet<_>>();
        assert!(enhanced_on(&ids(&["pylon", "argentum", "cera"])));
        assert!(enhanced_on(&ids(&["pylon", "argentum"])));
        assert!(!enhanced_on(&ids(&["argentum", "cera"])));
        assert!(!enhanced_on(&ids(&["ksyxis", "dynamic_fps"])));
        // The real jars' declarations (11-26): Pylon 0.3.0 is for every Minecraft before 1.13, Argentum 1.0.2 for 1.8.9.
        let dir = TestDir::new();
        crate::perfcore::test_jar(&dir.0, "pylon-0.3.0.jar", r#"{"id":"pylon","version":"0.3.0","depends":{"minecraft":"<1.13.0-alpha.17.43.a","java":">=8"}}"#);
        crate::perfcore::test_jar(&dir.0, "argentum-1.0.2.jar", r#"{"id":"argentum","version":"1.0.2","depends":{"minecraft":"1.8.9"}}"#);
        let mods = crate::perfcore::scan_mods(&dir.0);
        assert!(enhanced_on(&enhanced_present(&mods)), "installed means On");
        assert!(!crate::perfcore::mod_ids_for(&mods, "1.8.9").contains("pylon"), "why the version-exact ids can't be used here");
    }

    #[test]
    fn every_performance_set_mod_has_known_mod_ids() {
        for (slug, _) in PERFORMANCE_SET.into_iter().chain(PERFORMANCE_SET_189).chain(PERFORMANCE_SET_189_ARGENTUM) {
            assert!(PERFORMANCE_MOD_IDS.iter().any(|(s, ids)| *s == slug && !ids.is_empty()), "{slug}");
        }
    }

    #[test]
    fn the_argentum_renderer_goes_in_whole_or_not_at_all() {
        let item = |slug: &str, status: &str| json!({ "title": slug, "slug": slug, "source": "flint", "status": status, "versionId": slug });
        let osl = json!({ "title": "OSL", "slug": "osl", "source": "dependency", "status": "ok", "versionId": "osl", "requiredByAll": ["legacydynamicfps", "argentum"] });
        let ids = |plan: &[Value], present: &HashSet<String>| performance_install_items(plan, present).into_iter().map(|i| i.version_id).collect::<Vec<_>>();
        let none = HashSet::new();
        let whole = [item("ksyxis", "ok"), item("legacydynamicfps", "ok"), item("pylon", "ok"), item("argentum", "ok"), osl.clone()];
        assert_eq!(ids(&whole, &none), ["ksyxis", "legacydynamicfps", "pylon", "argentum", "osl"]);
        // Modrinth has no usable Argentum build: Pylon stays out too, the rest of the set goes in.
        let no_argentum = [item("ksyxis", "ok"), item("legacydynamicfps", "ok"), item("pylon", "ok"), item("argentum", "unavailable"), osl.clone()];
        assert_eq!(ids(&no_argentum, &none), ["ksyxis", "legacydynamicfps", "osl"]);
        let no_pylon = [item("ksyxis", "ok"), item("pylon", "unavailable"), item("argentum", "ok")];
        assert_eq!(ids(&no_pylon, &none), ["ksyxis"]);
        // A Pylon the player already has counts as there: only Argentum is fetched.
        let present: HashSet<String> = ["pylon".to_owned()].into();
        let no_pylon_needed = [item("ksyxis", "ok"), item("argentum", "ok")];
        assert_eq!(ids(&no_pylon_needed, &present), ["ksyxis", "argentum"]);
    }

    #[test]
    fn a_file_flint_did_not_install_is_kept_when_an_install_takes_its_name() {
        let dir = TestDir::new();
        let mods = dir.0.join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::write(mods.join("sodium.jar"), b"the player's").unwrap();
        let kept = set_aside(&mods.join("sodium.jar")).unwrap();
        assert_eq!(kept, mods.join(REPLACED).join("sodium.jar"));
        assert_eq!(std::fs::read(&kept).unwrap(), b"the player's");
        assert!(!mods.join("sodium.jar").exists());

        // A second file of that name doesn't overwrite the first one kept.
        std::fs::write(mods.join("sodium.jar"), b"again").unwrap();
        assert_eq!(set_aside(&mods.join("sodium.jar")).unwrap(), mods.join(REPLACED).join("sodium (2).jar"));
        std::fs::write(mods.join("sodium.jar"), b"third").unwrap();
        assert_eq!(set_aside(&mods.join("sodium.jar")).unwrap(), mods.join(REPLACED).join("sodium (3).jar"));
        assert_eq!(std::fs::read(mods.join(REPLACED).join("sodium.jar")).unwrap(), b"the player's");

        // Kept jars are out of Fabric's reach and out of the content list.
        crate::perfcore::test_jar(&mods.join(REPLACED), "kept.jar", r#"{"id":"kept","version":"1"}"#);
        assert!(crate::perfcore::scan_mods(&mods).is_empty());
        assert!(scan(&mods, "mod").is_empty());
    }

    #[test]
    fn launch_preflight_stops_incompatible_mods_but_not_duplicates() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let fabric = Profile { id: "aaaaaaaaaaaa".into(), name: "Fabric".into(), game_version: "26.3".into(), loader: "fabric".into(), ..Default::default() };
        let vanilla = Profile { id: "bbbbbbbbbbbb".into(), name: "Vanilla".into(), loader: "vanilla".into(), ..fabric.clone() };
        crate::data::save_profiles(&state, &crate::data::ProfilesFile { selected: None, profiles: vec![fabric.clone(), vanilla.clone()] }).unwrap();
        let mods = state.paths.profile_dir(&fabric.id).join("mods");

        assert!(launch_preflight(&state, &fabric.id).is_ok(), "no mods folder yet");
        crate::perfcore::test_jar(&mods, "sodium-fabric-0.9.2+mc26.3.jar", r#"{"id":"sodium","version":"0.9.2+mc26.3","provides":["indium"]}"#);
        crate::perfcore::test_jar(&mods, "lithium.jar", r#"{"id":"lithium","version":"0.26.2"}"#);
        assert!(launch_preflight(&state, &fabric.id).is_ok());

        // A second Sodium the player dropped in, or a mod claiming an id another jar provides:
        // Fabric loads one of them and starts, as it did before Flint checked.
        crate::perfcore::test_jar(&mods, "sodium-old.jar", r#"{"id":"sodium","version":"0.9.1"}"#);
        crate::perfcore::test_jar(&mods, "indium.jar", r#"{"id":"indium","version":"1.0"}"#);
        assert!(launch_preflight(&state, &fabric.id).is_ok());
        std::fs::remove_file(mods.join("sodium-old.jar")).unwrap();
        std::fs::remove_file(mods.join("indium.jar")).unwrap();

        // A mod that breaks every version of another one present.
        crate::perfcore::test_jar(&mods, "fork.jar", r#"{"id":"fork","version":"1.0","breaks":{"lithium":"*"}}"#);
        let error = launch_preflight(&state, &fabric.id).unwrap_err();
        assert!(error.contains("fork.jar") && error.contains("lithium.jar"), "{error}");
        // The player lifted it with Fabric's dependency overrides: Fabric starts, so Flint doesn't block.
        let overrides = state.paths.profile_dir(&fabric.id).join("config").join("fabric_loader_dependencies.json");
        std::fs::create_dir_all(overrides.parent().unwrap()).unwrap();
        std::fs::write(&overrides, r#"{"version":1,"overrides":{"fork":{"-breaks":{"lithium":"*"}}}}"#).unwrap();
        assert!(launch_preflight(&state, &fabric.id).is_ok());
        std::fs::remove_file(&overrides).unwrap();
        // Switched off, it no longer counts.
        std::fs::rename(mods.join("fork.jar"), mods.join("fork.jar.disabled")).unwrap();
        assert!(launch_preflight(&state, &fabric.id).is_ok());
        crate::perfcore::test_jar(&mods, "fork.jar", r#"{"id":"fork","version":"1.0","breaks":{"lithium":"<0.20"}}"#);
        assert!(launch_preflight(&state, &fabric.id).is_ok(), "lithium 0.26.2 isn't in the range");
        std::fs::remove_file(mods.join("fork.jar")).unwrap();

        // QA r21m: Sodium 0.9.3 (`breaks: { iris: "<=1.12.0" }`) put back by hand next to Iris 1.11.7: Flint's own message,
        // naming both and what to do, instead of Fabric's crash window.
        std::fs::remove_file(mods.join("sodium-fabric-0.9.2+mc26.3.jar")).unwrap();
        crate::perfcore::test_jar(&mods, "sodium-fabric-0.9.3+mc26.3.jar", r#"{"id":"sodium","name":"Sodium","version":"0.9.3+mc26.3","provides":["indium"],"breaks":{"embeddium":"*","iris":"<=1.12.0"}}"#);
        crate::perfcore::test_jar(&mods, "iris-fabric-1.11.7+mc26.3.jar", r#"{"id":"iris","name":"Iris","version":"1.11.7+mc26.3","depends":{"fabricloader":">=0.12.3","sodium":["0.9.x"]}}"#);
        let error = launch_preflight(&state, &fabric.id).unwrap_err();
        assert!(error.contains("Sodium 0.9.3+mc26.3") && error.contains("Iris 1.11.7+mc26.3") && error.contains("Repair"), "{error}");
        std::fs::remove_file(mods.join("iris-fabric-1.11.7+mc26.3.jar")).unwrap();
        std::fs::remove_file(mods.join("sodium-fabric-0.9.3+mc26.3.jar")).unwrap();

        // QA r21m-119: Not Enough Crashes 4.1.6 (Fabulously Optimized for 1.19) crashes at start on Loader 0.15 and newer:
        // Flint's message, even with dependency overrides (they can't bring the missing class back); switched off, it starts.
        let nec = "notenoughcrashes-4.1.6+1.19-fabric.jar";
        crate::perfcore::test_jar(&mods, nec, r#"{"id":"notenoughcrashes","name":"Not Enough Crashes","version":"4.1.6+1.19","depends":{"fabricloader":">=0.12.0"}}"#);
        let error = launch_preflight(&state, &fabric.id).unwrap_err();
        assert_eq!(error, format!("Not Enough Crashes 4.1.6+1.19 ({nec}) is too old for Fabric Loader 0.19 (it crashes at start). Update it or turn it off: Repair turns it off."));
        std::fs::write(&overrides, r#"{"version":1,"overrides":{}}"#).unwrap();
        assert!(launch_preflight(&state, &fabric.id).unwrap_err().contains("too old"));
        std::fs::remove_file(&overrides).unwrap();
        std::fs::rename(mods.join(nec), mods.join(format!("{nec}.disabled"))).unwrap();
        assert!(launch_preflight(&state, &fabric.id).is_ok());
        crate::perfcore::test_jar(&mods, "notenoughcrashes-5.0.0+1.19.2-fabric.jar", r#"{"id":"notenoughcrashes","version":"5.0.0+1.19.2"}"#);
        assert!(launch_preflight(&state, &fabric.id).is_ok(), "5.0.0 runs on Loader 0.15 and newer");
        std::fs::remove_file(mods.join("notenoughcrashes-5.0.0+1.19.2-fabric.jar")).unwrap();

        // Vanilla doesn't load mods, so the same folder doesn't block it.
        let vanilla_mods = state.paths.profile_dir(&vanilla.id).join("mods");
        crate::perfcore::test_jar(&vanilla_mods, "a.jar", r#"{"id":"a","version":"1","breaks":{"b":"*"}}"#);
        crate::perfcore::test_jar(&vanilla_mods, "b.jar", r#"{"id":"b","version":"1"}"#);
        assert!(launch_preflight(&state, &vanilla.id).is_ok());
    }

    /// A verified download waiting in the profile's staging folder, as `install_batch` leaves it.
    fn staged_file(state: &AppState, kind: &str, file: &str, world: Option<&str>, bytes: &[u8]) -> Staged {
        let staging = state.paths.profile_dir("p1").join(".flint-staging-test");
        std::fs::create_dir_all(&staging).unwrap();
        std::fs::write(staging.join(file), bytes).unwrap();
        Staged {
            entry: ContentEntry {
                kind: kind.into(),
                project_id: format!("proj-{file}"),
                version_id: "v1".into(),
                title: file.trim_end_matches(".zip").into(),
                file_name: file.into(),
                world: world.map(str::to_owned),
                ..Default::default()
            },
            staged: staging.join(file),
            dir: kind_dir(state, "p1", kind, world).unwrap(),
        }
    }

    fn handoff(state: &AppState) -> Value {
        serde_json::from_slice(&std::fs::read(state.paths.profile_dir("p1").join(livepacks::FILE)).unwrap()).unwrap()
    }

    #[test]
    fn a_pack_installed_while_the_game_runs_goes_in_beside_the_one_in_use_and_the_game_is_told() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let packs = state.paths.profile_dir("p1").join("resourcepacks");
        std::fs::create_dir_all(&packs).unwrap();
        // The player's own pack of the same name, turned on in the running game (and open, on Windows).
        std::fs::write(packs.join("Dirt Tint.zip"), b"in use").unwrap();
        // Flint's runtime is in the game: it turns packs on by itself.
        let mods = state.paths.profile_dir("p1").join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::write(mods.join(crate::runtime::FILE_NAME), b"runtime").unwrap();
        state.running.lock().unwrap().insert("p1".into(), RunningGame { kill: None });

        let shaders = state.paths.profile_dir("p1").join("shaderpacks");
        let batch = vec![staged_file(&state, "resourcepack", "Dirt Tint.zip", None, b"new"), staged_file(&state, "shader", "Tint.zip", None, b"shader")];
        let result = commit_staged(&state, "p1", batch, true, false).unwrap();
        assert_eq!(result["installed"], json!(["Dirt Tint", "Tint"]));
        assert_eq!(result["live"], json!({ "enable": true, "datapack": false, "applies": true, "restart": false }));
        assert_eq!(std::fs::read(packs.join("Dirt Tint.zip")).unwrap(), b"in use", "never replaced");
        assert_eq!(std::fs::read(packs.join("Dirt Tint (2).zip")).unwrap(), b"new");
        assert_eq!(std::fs::read(shaders.join("Tint.zip")).unwrap(), b"shader");
        let manifest = load(&state, "p1");
        assert_eq!(manifest.iter().map(|m| m.file_name.as_str()).collect::<Vec<_>>(), ["Dirt Tint (2).zip", "Tint.zip"]);

        let file = handoff(&state);
        let changes = file["changes"].as_array().unwrap();
        assert_eq!(changes.len(), 2);
        assert_eq!((changes[0]["kind"].as_str(), changes[0]["file"].as_str(), changes[0]["enable"].as_bool()), (Some("resourcepack"), Some("Dirt Tint (2).zip"), Some(true)));
        assert_eq!((changes[1]["kind"].as_str(), changes[1]["file"].as_str(), changes[1]["action"].as_str()), (Some("shaderpack"), Some("Tint.zip"), Some("added")));
        assert_eq!(changes[0]["revision"], file["revision"]);

        // "Turn it on in the game now" off: the game only lists it.
        let result = commit_staged(&state, "p1", vec![staged_file(&state, "resourcepack", "Quiet.zip", None, b"q")], false, false).unwrap();
        assert_eq!(result["live"], json!({ "enable": false, "datapack": false, "applies": true, "restart": false }));
        let file = handoff(&state);
        let last = file["changes"].as_array().unwrap().last().unwrap().clone();
        assert_eq!((last["file"].as_str(), last["enable"].as_bool()), (Some("Quiet.zip"), Some(false)));
        assert_eq!(file["changes"].as_array().unwrap().len(), 3, "the earlier batch is still there for a game that hasn't looked yet");
    }

    #[test]
    fn a_data_pack_goes_in_live_to_its_world_and_a_new_mod_waits_for_the_next_start() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let world = state.paths.profile_dir("p1").join("saves").join("New World");
        std::fs::create_dir_all(&world).unwrap();
        std::fs::write(world.join("level.dat"), b"x").unwrap();
        state.running.lock().unwrap().insert("p1".into(), RunningGame { kill: None });

        let result = commit_staged(&state, "p1", vec![staged_file(&state, "datapack", "Trees.zip", Some("New World"), b"dp")], true, false).unwrap();
        assert_eq!(result["live"], json!({ "enable": false, "datapack": true, "applies": false, "restart": false }), "no runtime in this game");
        assert!(world.join("datapacks").join("Trees.zip").is_file());
        let change = handoff(&state)["changes"][0].clone();
        assert_eq!(change["world"], "New World");
        assert_eq!(change["enable"], false, "a data pack loads at /reload or the next world load");

        // A new mod from the launcher's Library while the game runs (owner, 1.0.5): it goes in as a new file, marked for the
        // next start, and the game isn't told (it can't load it).
        let mods = state.paths.profile_dir("p1").join("mods");
        let batch = vec![staged_file(&state, "resourcepack", "Fine.zip", None, b"f"), staged_file(&state, "mod", "iris.jar", None, b"jar")];
        let result = commit_staged(&state, "p1", batch, true, false).unwrap();
        assert_eq!(result["live"]["restart"], true);
        assert!(mods.join("iris.jar").is_file());
        assert!(state.paths.profile_dir("p1").join("resourcepacks").join("Fine.zip").is_file());
        assert!(ingame::added_names("p1").contains("iris.jar"));
        assert!(handoff(&state)["changes"].as_array().unwrap().iter().all(|c| c["kind"] != "mod"));
        // A mod already in the profile (an update, another version) would replace a jar the game has loaded: refused, and
        // nothing of that batch goes in.
        let update = vec![staged_file(&state, "resourcepack", "Later.zip", None, b"l"), staged_file(&state, "mod", "iris.jar", None, b"v2")];
        assert!(commit_staged(&state, "p1", update, true, false).unwrap_err().contains("Close Minecraft to change its version"));
        assert_eq!(std::fs::read(mods.join("iris.jar")).unwrap(), b"jar");
        assert!(!state.paths.profile_dir("p1").join("resourcepacks").join("Later.zip").exists());
        // Taken out again before the restart: the game never loaded it, so it goes at once.
        remove_fresh_mods(&state, "p1", &[ContentRef { kind: "mod".into(), file_name: "iris.jar".into(), world: None }]).unwrap();
        assert!(!mods.join("iris.jar").exists());
        assert!(load(&state, "p1").iter().all(|m| m.file_name != "iris.jar"));
    }

    #[test]
    fn with_the_game_closed_an_install_is_as_before_and_tells_no_game() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let batch = vec![staged_file(&state, "resourcepack", "Dirt Tint.zip", None, b"new"), staged_file(&state, "mod", "lithium.jar", None, b"jar")];
        let result = commit_staged(&state, "p1", batch, true, false).unwrap();
        assert_eq!(result["installed"], json!(["Dirt Tint", "lithium.jar"]));
        assert_eq!(result["failed"], json!([]));
        assert_eq!(result["files"].as_array().map(Vec::len), Some(2), "what went where, for the in-game Library");
        assert!(result.get("live").is_none());
        assert!(state.paths.profile_dir("p1").join("resourcepacks").join("Dirt Tint.zip").is_file());
        assert!(state.paths.profile_dir("p1").join("mods").join("lithium.jar").is_file());
        assert!(!state.paths.profile_dir("p1").join(livepacks::FILE).exists());
    }

    #[test]
    fn another_version_under_the_same_file_name_keeps_the_old_one_for_roll_back() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        commit_staged(&state, "p1", vec![staged_file(&state, "resourcepack", "Faithful 32x.zip", None, b"v1")], false, false).unwrap();
        let mut newer = staged_file(&state, "resourcepack", "Faithful 32x.zip", None, b"v2");
        newer.entry.version_id = "v2".into();
        commit_staged(&state, "p1", vec![newer], false, false).unwrap();
        let packs = state.paths.profile_dir("p1").join("resourcepacks");
        assert_eq!(std::fs::read(packs.join("Faithful 32x.zip")).unwrap(), b"v2");
        // Roll back restores this file: it must be the old version's, not missing.
        assert_eq!(std::fs::read(backup_dir(&state, "p1", "resourcepack").join("Faithful 32x.zip")).unwrap(), b"v1");
        let manifest = load(&state, "p1");
        assert_eq!(manifest.len(), 1);
        assert_eq!(manifest[0].version_id, "v2");
        assert_eq!(manifest[0].previous.as_ref().map(|p| p.version_id.as_str()), Some("v1"));
    }

    #[test]
    fn a_batch_failing_partway_still_records_what_went_in_and_keeps_the_old_version() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        commit_staged(&state, "p1", vec![staged_file(&state, "mod", "sodium.jar", None, b"old")], false, false).unwrap();
        // Item 1 goes in; item 2 (an update of sodium) can't be moved into the profile (here: its staged file is gone).
        let first = staged_file(&state, "resourcepack", "Fine.zip", None, b"f");
        let mut broken = staged_file(&state, "mod", "sodium.jar", None, b"new");
        broken.entry.version_id = "v2".into();
        std::fs::remove_file(&broken.staged).unwrap();
        assert!(commit_staged(&state, "p1", vec![first, broken], false, false).is_err());
        let manifest = load(&state, "p1");
        assert!(manifest.iter().any(|m| m.file_name == "Fine.zip"), "the placed pack is recorded");
        let sodium = manifest.iter().find(|m| m.file_name == "sodium.jar").unwrap();
        assert_eq!(sodium.version_id, "v1");
        assert_eq!(std::fs::read(state.paths.profile_dir("p1").join("mods").join("sodium.jar")).unwrap(), b"old", "the old version is back in place");
    }

    #[test]
    fn content_deleted_from_the_folder_is_forgotten_unless_files_are_on_their_way() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        commit_staged(&state, "p1", vec![staged_file(&state, "mod", "sodium.jar", None, b"old")], false, false).unwrap();
        let mut newer = staged_file(&state, "mod", "sodium.jar", None, b"new");
        newer.entry.version_id = "v2".into();
        let batch = vec![newer, staged_file(&state, "mod", "lithium.jar", None, b"l"), staged_file(&state, "mod", "iris.jar", None, b"i"), staged_file(&state, "resourcepack", "Gone.zip", None, b"g")];
        commit_staged(&state, "p1", batch, false, false).unwrap();
        let mods = state.paths.profile_dir("p1").join("mods");
        std::fs::rename(mods.join("iris.jar"), mods.join(format!("iris.jar{DISABLED}"))).unwrap();
        // Deleted by hand in the file manager: sodium (with a rollback copy) and the pack.
        std::fs::remove_file(mods.join("sodium.jar")).unwrap();
        std::fs::remove_file(state.paths.profile_dir("p1").join("resourcepacks").join("Gone.zip")).unwrap();
        let backup = backup_dir(&state, "p1", "mod").join("sodium.jar");
        assert!(backup.exists());

        // While an install holds the file lock, nothing is forgotten (its files may be on their way).
        {
            let _busy = state.file_lock.try_lock().unwrap();
            forget_deleted(&state, "p1");
            assert_eq!(load(&state, "p1").len(), 4);
        }

        forget_deleted(&state, "p1");
        let manifest = load(&state, "p1");
        // Sodium and the pack are gone; Lithium and the switched-off Iris stay.
        let mut names: Vec<&str> = manifest.iter().map(|m| m.file_name.as_str()).collect();
        names.sort_unstable();
        assert_eq!(names, vec!["iris.jar", "lithium.jar"]);
        assert!(!backup.exists(), "its rollback copy goes with it");
    }

    #[test]
    fn a_profile_folder_that_is_not_there_forgets_nothing() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        commit_staged(&state, "p1", vec![staged_file(&state, "mod", "sodium.jar", None, b"jar")], false, false).unwrap();
        std::fs::remove_dir_all(state.paths.profile_dir("p1")).unwrap();
        forget_deleted(&state, "p1");
        // Nothing was written (the manifest lives in that folder, which stays absent until the drive is back).
        assert!(!state.paths.profile_dir("p1").exists());
    }

    #[test]
    fn packs_are_removed_live_and_mods_are_not() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let batch = vec![staged_file(&state, "resourcepack", "Old.zip", None, b"old"), staged_file(&state, "mod", "sodium.jar", None, b"jar")];
        commit_staged(&state, "p1", batch, false, false).unwrap();
        state.running.lock().unwrap().insert("p1".into(), RunningGame { kill: None });

        let pack = ContentRef { kind: "resourcepack".into(), file_name: "Old.zip".into(), world: None };
        remove_items(&state, "p1", &[pack]).unwrap();
        assert!(!state.paths.profile_dir("p1").join("resourcepacks").join("Old.zip").exists());
        let change = handoff(&state)["changes"][0].clone();
        assert_eq!((change["action"].as_str(), change["file"].as_str(), change["title"].as_str()), (Some("removed"), Some("Old.zip"), Some("Old")));

        let jar = ContentRef { kind: "mod".into(), file_name: "sodium.jar".into(), world: None };
        assert_eq!(remove_items(&state, "p1", &[jar]), Err("Mods need a restart: close Minecraft first.".into()));
        assert!(state.paths.profile_dir("p1").join("mods").join("sodium.jar").is_file());
        assert_eq!(load(&state, "p1").iter().map(|m| m.file_name.as_str()).collect::<Vec<_>>(), ["sodium.jar"]);
    }

    /// Dev-only: the launcher's own live install and removal (`commit_staged`, `remove_items`) against a real game folder, for the
    /// QA tours that run a game and check what it shows (game-runtime/qa/tools/live-packs.mjs). Only the Modrinth download is
    /// left out: the pack comes from a file. FLINT_QA_ROOT is a folder laid out as Flint's data folder (`profiles/<id>` is the game
    /// folder), FLINT_QA_PROFILE the profile's id, FLINT_QA_ACTION `install` or `remove`, FLINT_QA_KIND, FLINT_QA_FILE (the pack
    /// to install, or the file name to remove), FLINT_QA_TITLE, FLINT_QA_ENABLE (`false` for "Turn it on in the game now" off),
    /// FLINT_QA_WORLD (a data pack's world). The profile's game counts as running, as when Flint started it. Prints one
    /// `QA-DRIVER` line with the outcome.
    /// Dev-only: Flint's resolver against the live Modrinth (and Flint's CurseForge proxy) for one list of requests, as
    /// Flint AI sends them, for checking its answers by hand. FLINT_QA_VERSION is the Minecraft version (a Fabric profile
    /// on it, as the selftest's `resolve:`), FLINT_QA_REQUESTS a JSON file of requests. Nothing is installed. Prints one
    /// `[selftest] plan: ` line with the checked plan.
    #[tokio::test]
    #[ignore = "QA driver: needs the network; run by hand to check Flint AI's answers"]
    async fn qa_resolve_requests() {
        let env = |key: &str| std::env::var(key).unwrap_or_default();
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let requests: Vec<ResolveRequest> = serde_json::from_str(&std::fs::read_to_string(env("FLINT_QA_REQUESTS")).unwrap()).unwrap();
        let plan = resolve_requests(&state, None, Some(env("FLINT_QA_VERSION")), requests).await.unwrap_or_else(|e| json!({ "error": e }));
        println!("[selftest] plan: {plan}");
    }

    #[test]
    #[ignore = "QA driver: run by game-runtime/qa/tools/live-packs.mjs against a running game"]
    fn qa_live_pack_change() {
        let env = |key: &str| std::env::var(key).unwrap_or_default();
        let state = AppState::for_tests(PathBuf::from(env("FLINT_QA_ROOT")));
        let id = env("FLINT_QA_PROFILE");
        assert!(crate::core::is_safe_id(&id), "FLINT_QA_PROFILE");
        state.running.lock().unwrap().insert(id.clone(), RunningGame { kill: None });
        let kind = env("FLINT_QA_KIND");
        let world = Some(env("FLINT_QA_WORLD")).filter(|w| !w.is_empty());
        let outcome: CmdResult<Value> = match env("FLINT_QA_ACTION").as_str() {
            "install" => {
                let source = PathBuf::from(env("FLINT_QA_FILE"));
                let name = source.file_name().unwrap().to_string_lossy().into_owned();
                let staging = state.paths.profile_dir(&id).join(".flint-staging-qa");
                std::fs::create_dir_all(&staging).unwrap();
                std::fs::copy(&source, staging.join(&name)).unwrap();
                let entry = ContentEntry {
                    kind: kind.clone(),
                    project_id: format!("qa-{}", name.to_ascii_lowercase().replace(|c: char| !c.is_ascii_alphanumeric(), "")),
                    version_id: "qa".into(),
                    title: env("FLINT_QA_TITLE"),
                    file_name: name.clone(),
                    world: world.clone(),
                    source: "user".into(),
                    installed_at: now_secs(),
                    ..Default::default()
                };
                let dir = kind_dir(&state, &id, &kind, world.as_deref());
                let result = dir.and_then(|dir| commit_staged(&state, &id, vec![Staged { entry, staged: staging.join(&name), dir }], env("FLINT_QA_ENABLE") != "false", false));
                let _ = std::fs::remove_dir_all(&staging);
                result
            }
            "remove" => remove_items(&state, &id, &[ContentRef { kind: kind.clone(), file_name: env("FLINT_QA_FILE"), world }]).map(|()| json!("removed")),
            other => Err(format!("unknown FLINT_QA_ACTION {other:?}")),
        };
        println!("QA-DRIVER {}", json!({ "ok": outcome.is_ok(), "result": outcome.as_ref().ok(), "error": outcome.as_ref().err() }));
    }
}
