//! The Servers page: popular public Java servers (catalog.json) ranked by their live player counts, the servers already in
//! the player's own Multiplayer lists (every profile's `servers.dat`), servers they added here, favourites, and one-click
//! Play into a profile that fits the server.
//!
//! The page names servers by id only. Addresses come from the catalog, the profiles' lists or the player's own entries,
//! never from the page, so nothing else can make Flint ping or join an address. A catalog server must be public (rules.rs,
//! also after DNS); the player's own servers may be on their local network, as in the game.
//!
//! Kept in Flint's data folder, this computer only: `servers.json` (favourites, added servers, recently played).

pub mod motd;
pub mod srv;
pub mod status;

use crate::core::*;
use crate::partners::play::{Join, Listing};
use crate::partners::rules;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use tauri::{AppHandle, State};

const FILE: &str = "servers.json";
const MAX_CUSTOM: usize = 50;
const MAX_RECENT: usize = 20;
const MAX_YOURS: usize = 100;

/// Whether ratings and player history (the Flint Store's /api/v1/servers) are used. Off until that API is live; development
/// builds may turn it on for a local Store with `FLINT_SERVERS_COMMUNITY=1`.
pub const COMMUNITY_LIVE: bool = false;

pub fn community_enabled() -> bool {
    COMMUNITY_LIVE || (cfg!(debug_assertions) && std::env::var("FLINT_SERVERS_COMMUNITY").is_ok_and(|v| v == "1"))
}

// ---------- the catalog ----------

#[derive(Deserialize, Clone, Debug, Default, PartialEq)]
pub struct Range {
    pub min: Option<String>,
    pub max: Option<String>,
}

#[derive(Deserialize, Clone, Debug)]
struct CatalogServer {
    id: String,
    name: String,
    address: String,
    tags: Vec<String>,
    prefers: Option<String>,
    #[serde(default)]
    fits: Vec<Range>,
    blurb: Option<String>,
}

#[derive(Deserialize, Debug)]
struct Catalog {
    tags: Vec<String>,
    servers: Vec<CatalogServer>,
}

fn catalog() -> &'static Catalog {
    static CATALOG: OnceLock<Catalog> = OnceLock::new();
    CATALOG.get_or_init(|| serde_json::from_str(include_str!("catalog.json")).expect("servers/catalog.json"))
}

/// Whether Minecraft `version` can join a server letting in `fits` (none: any version).
pub fn fits(version: &str, fits: &[Range]) -> bool {
    fits.is_empty()
        || fits.iter().any(|r| {
            r.min.as_deref().is_none_or(|min| rules::compare_versions(version, min).is_ge()) && r.max.as_deref().is_none_or(|max| rules::compare_versions(version, max).is_le())
        })
}

// ---------- what the page gets ----------

#[derive(Serialize, Clone, Copy, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub enum Source {
    /// Flint's list of popular servers.
    Catalog,
    /// In one of the player's Multiplayer lists.
    Yours,
    /// Added on the Servers page.
    Added,
}

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Entry {
    pub id: String,
    pub name: String,
    pub address: String,
    pub source: Source,
    pub tags: Vec<String>,
    pub blurb: Option<String>,
    /// The version the server's players mostly use: a version, or "latest".
    pub prefers: Option<String>,
    /// Which Minecraft versions it lets in, as text for the page ("1.8.9, 1.21.4 and newer"); None: any.
    pub versions: Option<String>,
    /// The profiles whose Multiplayer list has it.
    pub profiles: Vec<String>,
    /// The icon the game saved for it in a Multiplayer list (a data URL), shown until the live one comes.
    pub icon: Option<String>,
    pub favorite: bool,
    /// Unix seconds of the last Play from this page.
    pub last_played: Option<u64>,
}

#[derive(Serialize, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ServerList {
    pub entries: Vec<Entry>,
    pub tags: Vec<String>,
    /// Ratings and player history are available.
    pub community: bool,
}

// ---------- servers.json ----------

#[derive(Serialize, Deserialize, Clone, Debug, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
struct Added {
    id: String,
    name: String,
    address: String,
    added: u64,
}

#[derive(Serialize, Deserialize, Clone, Debug, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
struct Recent {
    id: String,
    at: u64,
    profile_id: String,
}

#[derive(Serialize, Deserialize, Clone, Debug, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
struct Saved {
    #[serde(default)]
    favorites: Vec<String>,
    #[serde(default)]
    added: Vec<Added>,
    #[serde(default)]
    recent: Vec<Recent>,
}

fn file(root: &Path) -> PathBuf {
    root.join(FILE)
}

/// servers.json is changed by one command at a time.
static WRITE: Mutex<()> = Mutex::new(());

fn update(root: &Path, change: impl FnOnce(&mut Saved) -> CmdResult<()>) -> CmdResult<Saved> {
    let _guard = WRITE.lock().unwrap();
    let mut saved: Saved = read_json(&file(root));
    change(&mut saved)?;
    write_json(&file(root), &saved)?;
    Ok(saved)
}

fn now() -> u64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0)
}

// ---------- building the list ----------

/// The comparison form of an address (see serverlist::same_address).
fn address_key(address: &str) -> String {
    let t = address.trim().trim_end_matches('.').to_ascii_lowercase();
    t.strip_suffix(":25565").unwrap_or(&t).to_owned()
}

fn yours_id(address: &str) -> String {
    use sha2::Digest;
    let hash = sha2::Sha256::digest(address_key(address).as_bytes());
    format!("y:{}", &hex::encode(hash)[..16])
}

/// A server from a Multiplayer list.
struct Listed {
    name: String,
    address: String,
    icon: Option<String>,
    profile: String,
}

/// Every visible server of every profile's Multiplayer list (a list that can't be read is skipped).
fn listed_servers(state: &AppState) -> Vec<Listed> {
    let mut out = Vec::new();
    for profile in crate::data::load_profiles(state).profiles {
        let Ok(servers) = crate::gamesettings::serverlist::visible(&state.paths.profile_dir(&profile.id)) else { continue };
        for (name, address, icon) in servers {
            out.push(Listed { name, address, icon, profile: profile.name.clone() });
        }
    }
    out
}

fn versions_text(fits: &[Range]) -> Option<String> {
    if fits.is_empty() {
        return None;
    }
    let parts: Vec<String> = fits
        .iter()
        .map(|r| match (&r.min, &r.max) {
            (Some(min), Some(max)) if min == max => min.clone(),
            (Some(min), Some(max)) => format!("{min}–{max}"),
            (Some(min), None) => format!("{min}+"),
            (None, Some(max)) => format!("up to {max}"),
            (None, None) => "any".into(),
        })
        .collect();
    Some(parts.join(", "))
}

fn build(saved: &Saved, listed: Vec<Listed>) -> Vec<Entry> {
    let recent_at = |id: &str| saved.recent.iter().filter(|r| r.id == id).map(|r| r.at).max();
    let favorite = |id: &str| saved.favorites.iter().any(|f| f == id);
    let mut entries: Vec<Entry> = catalog()
        .servers
        .iter()
        .map(|s| {
            let id = format!("c:{}", s.id);
            Entry {
                favorite: favorite(&id),
                last_played: recent_at(&id),
                name: s.name.clone(),
                address: s.address.clone(),
                source: Source::Catalog,
                tags: s.tags.clone(),
                blurb: s.blurb.clone(),
                prefers: s.prefers.clone(),
                versions: versions_text(&s.fits),
                profiles: Vec::new(),
                icon: None,
                id,
            }
        })
        .collect();
    let mut keys: HashMap<String, usize> = entries.iter().enumerate().map(|(i, e)| (address_key(&e.address), i)).collect();
    for a in &saved.added {
        if keys.contains_key(&address_key(&a.address)) {
            continue;
        }
        keys.insert(address_key(&a.address), entries.len());
        entries.push(Entry {
            id: a.id.clone(),
            name: a.name.clone(),
            address: a.address.clone(),
            source: Source::Added,
            tags: Vec::new(),
            blurb: None,
            prefers: None,
            versions: None,
            profiles: Vec::new(),
            icon: None,
            favorite: favorite(&a.id),
            last_played: recent_at(&a.id),
        });
    }
    let mut yours = 0;
    for l in listed {
        let key = address_key(&l.address);
        if let Some(&i) = keys.get(&key) {
            let e = &mut entries[i];
            if !e.profiles.contains(&l.profile) {
                e.profiles.push(l.profile);
            }
            if e.icon.is_none() {
                e.icon = l.icon;
            }
            continue;
        }
        if yours >= MAX_YOURS {
            continue;
        }
        yours += 1;
        let id = yours_id(&l.address);
        keys.insert(key, entries.len());
        entries.push(Entry {
            favorite: favorite(&id),
            last_played: recent_at(&id),
            name: l.name,
            address: l.address,
            source: Source::Yours,
            tags: Vec::new(),
            blurb: None,
            prefers: None,
            versions: None,
            profiles: vec![l.profile],
            icon: l.icon,
            id,
        });
    }
    entries
}

/// The last list built, by id: what status and Play look addresses up in.
static KNOWN: Mutex<Option<HashMap<String, Entry>>> = Mutex::new(None);

fn remember(entries: &[Entry]) {
    *KNOWN.lock().unwrap() = Some(entries.iter().map(|e| (e.id.clone(), e.clone())).collect());
}

fn list_now(state: &AppState) -> Vec<Entry> {
    let saved: Saved = read_json(&file(&state.paths.root));
    let entries = build(&saved, listed_servers(state));
    remember(&entries);
    entries
}

/// The entry `id`, from the last list (built again when it isn't there: a list changed in the game since).
fn find(state: &AppState, id: &str) -> CmdResult<Entry> {
    if let Some(e) = KNOWN.lock().unwrap().as_ref().and_then(|k| k.get(id).cloned()) {
        return Ok(e);
    }
    list_now(state).into_iter().find(|e| e.id == id).ok_or_else(|| "This server isn't on your list any more.".to_owned())
}

fn catalog_server(id: &str) -> Option<&'static CatalogServer> {
    let slug = id.strip_prefix("c:")?;
    catalog().servers.iter().find(|s| s.id == slug)
}

// ---------- commands ----------

#[tauri::command]
pub async fn servers_list(app: AppHandle) -> CmdResult<ServerList> {
    let entries = crate::data::blocking(&app, list_now).await?;
    Ok(ServerList { entries, tags: catalog().tags.clone(), community: community_enabled() })
}

/// The server's live status (a minute-old answer is reused; `fresh`: ten seconds).
#[tauri::command]
pub async fn servers_status(app: AppHandle, id: String, fresh: Option<bool>) -> CmdResult<status::Status> {
    let entry = {
        let id = id.clone();
        crate::data::blocking(&app, move |state| find(state, &id)).await??
    };
    let (host, port) = crate::netprobe::parse_address(&entry.address)?;
    let port_given = explicit_port(&entry.address);
    if entry.source == Source::Catalog {
        rules::check_host(&host, false).map_err(|_| "This server's address isn't one Flint can ask.".to_owned())?;
    }
    Ok(status::status(&host, port, port_given, fresh.unwrap_or(false)).await)
}

/// Whether an address names its port (`host:25570`, `[v6]:25570`): then the game skips the SRV lookup, and so does Flint.
pub fn explicit_port(address: &str) -> bool {
    let a = address.trim();
    match a.strip_prefix('[') {
        Some(rest) => rest.split_once(']').is_some_and(|(_, tail)| tail.starts_with(':')),
        None => a.rsplit_once(':').is_some_and(|(h, _)| !h.contains(':')),
    }
}

#[tauri::command]
pub async fn servers_favorite(app: AppHandle, id: String, favorite: bool) -> CmdResult<()> {
    crate::data::blocking(&app, move |state| {
        find(state, &id)?;
        update(&state.paths.root, |s| {
            s.favorites.retain(|f| f != &id);
            if favorite {
                s.favorites.push(id.clone());
            }
            Ok(())
        })
        .map(|_| ())
    })
    .await?
}

/// Checks a server the player typed: a name (plain text, as the game's list takes it) and an address (a host name or IP,
/// optionally with a port). Their own network's servers are fine; nothing else about the address is assumed.
pub fn check_added(name: &str, address: &str) -> CmdResult<(String, String)> {
    let name = rules::server_name(name).ok_or("Give the server a name (up to 60 characters).")?;
    let (host, port) = crate::netprobe::parse_address(address).map_err(|_| "That isn't a server address. Write it as play.example.net or play.example.net:25570.".to_owned())?;
    let host = match rules::check_host(&host, true) {
        Ok(h) => h,
        Err(rules::HostProblem::Private) => host.to_ascii_lowercase(),
        Err(rules::HostProblem::Invalid) => {
            // A single-label name on the player's own network ("nas") is something the game accepts too.
            let plain = !host.is_empty() && host.len() <= 63 && host.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-');
            if plain {
                host.to_ascii_lowercase()
            } else {
                return Err("That isn't a server address. Write it as play.example.net or play.example.net:25570.".into());
            }
        }
    };
    Ok((name, rules::address(&host, port)))
}

#[tauri::command]
pub async fn servers_add(app: AppHandle, name: String, address: String) -> CmdResult<Entry> {
    let (name, address) = check_added(&name, &address)?;
    crate::data::blocking(&app, move |state| {
        let existing = list_now(state);
        if let Some(e) = existing.iter().find(|e| address_key(&e.address) == address_key(&address)) {
            return Ok(e.clone());
        }
        let id = format!("u:{}", random_hex(6));
        update(&state.paths.root, |s| {
            if s.added.len() >= MAX_CUSTOM {
                return Err(format!("You can add up to {MAX_CUSTOM} servers here. Remove one first."));
            }
            s.added.push(Added { id: id.clone(), name, address, added: now() });
            Ok(())
        })?;
        list_now(state).into_iter().find(|e| e.id == id).ok_or_else(|| "Flint couldn't add the server.".to_owned())
    })
    .await?
}

/// Takes a server the player added here off the page (servers in the game's own lists are changed in the game).
#[tauri::command]
pub async fn servers_remove(app: AppHandle, id: String) -> CmdResult<()> {
    if !id.starts_with("u:") {
        return Err("Only servers you added here can be removed here.".into());
    }
    crate::data::blocking(&app, move |state| {
        update(&state.paths.root, |s| {
            s.added.retain(|a| a.id != id);
            s.favorites.retain(|f| f != &id);
            s.recent.retain(|r| r.id != id);
            Ok(())
        })?;
        list_now(state);
        Ok(())
    })
    .await?
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ProfileFit {
    pub id: String,
    pub name: String,
    pub version: String,
    pub fits: bool,
    pub running: bool,
}

#[derive(Serialize, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Plan {
    pub profiles: Vec<ProfileFit>,
    /// The profile Play uses unless the player picks another.
    pub pick: Option<String>,
    /// The versions the server takes, for the page ("1.8.9, 1.21.4+").
    pub versions: Option<String>,
    /// No profile fits: a version to make one on.
    pub suggest: Option<String>,
}

/// The profile one-click Play uses: the one played most recently, if the server lets its version in (players keep their
/// habit); else the newest profile on the version the server's players use (1.8.9 for classic PvP); else the newest-version
/// profile that fits. `profiles` is (id, version, last played).
pub fn pick(profiles: &[(String, String, Option<u64>)], fit: &[Range], prefers: Option<&str>) -> Option<String> {
    let fitting: Vec<&(String, String, Option<u64>)> = profiles.iter().filter(|(_, v, _)| fits(v, fit)).collect();
    let last = profiles.iter().filter(|p| p.2.is_some()).max_by_key(|p| p.2);
    if let Some(last) = last {
        if fits(&last.1, fit) {
            return Some(last.0.clone());
        }
    }
    let newest = |list: &mut Vec<&(String, String, Option<u64>)>| {
        list.sort_by(|a, b| rules::compare_versions(&b.1, &a.1).then(b.2.cmp(&a.2)));
        list.first().map(|p| p.0.clone())
    };
    if let Some(v) = prefers.filter(|p| *p != "latest") {
        let mut on: Vec<_> = fitting.iter().copied().filter(|p| p.1 == v).collect();
        if let Some(id) = newest(&mut on) {
            return Some(id);
        }
    }
    let mut all = fitting;
    newest(&mut all)
}

#[tauri::command]
pub async fn servers_play_plan(app: AppHandle, id: String) -> CmdResult<Plan> {
    crate::data::blocking(&app, move |state| {
        let entry = find(state, &id)?;
        let catalog = catalog_server(&id);
        let fit: &[Range] = catalog.map(|c| c.fits.as_slice()).unwrap_or(&[]);
        let running: Vec<String> = state.running.lock().unwrap().keys().cloned().collect();
        let all = crate::data::load_profiles(state).profiles;
        let profiles: Vec<ProfileFit> = all
            .iter()
            .map(|p| ProfileFit { id: p.id.clone(), name: p.name.clone(), version: p.game_version.clone(), fits: fits(&p.game_version, fit), running: running.contains(&p.id) })
            .collect();
        let candidates: Vec<(String, String, Option<u64>)> = all.iter().filter(|p| !running.contains(&p.id)).map(|p| (p.id.clone(), p.game_version.clone(), p.last_played)).collect();
        let pick = pick(&candidates, fit, entry.prefers.as_deref());
        let suggest = (!profiles.iter().any(|p| p.fits)).then(|| match entry.prefers.as_deref() {
            Some(v) if v != "latest" && fits(v, fit) => v.to_owned(),
            _ => "latest".to_owned(),
        });
        Ok(Plan { profiles, pick, versions: entry.versions.clone(), suggest })
    })
    .await?
}

/// One-click Play: checks the server and profile again, then launches the profile joining the server (it goes into the
/// profile's Multiplayer list first, as for a partner server). Returns once the game has started.
#[tauri::command]
pub async fn servers_play(app: AppHandle, state: State<'_, AppState>, id: String, profile_id: String) -> CmdResult<Listing> {
    let entry = find(&state, &id)?;
    let profile = crate::data::find_profile(&state, &profile_id)?;
    if let Some(c) = catalog_server(&id) {
        if !fits(&profile.game_version, &c.fits) {
            return Err(format!("{} doesn't let in Minecraft {}. Pick a profile on {}.", entry.name, profile.game_version, entry.versions.clone().unwrap_or_default()));
        }
    }
    if state.running.lock().unwrap().contains_key(&profile_id) {
        return Err("Minecraft is already running in this profile. Close it first, or join the server from the game's Multiplayer screen.".into());
    }
    let (host, port) = crate::netprobe::parse_address(&entry.address)?;
    if entry.source == Source::Catalog {
        let host = rules::check_host(&host, rules::allow_loopback()).map_err(|_| rules::PRIVATE.to_owned())?;
        rules::resolves_publicly(&host, port, rules::allow_loopback()).await?;
    }
    let name = rules::server_name(&entry.name).unwrap_or_else(|| host.clone());
    let join = Join { name, host: host.clone(), port, address: entry.address.clone() };
    let listing = crate::game::launch_joining(&app, &state, &profile_id, &join).await?;
    let (root, id2, pid) = (state.paths.root.clone(), id.clone(), profile_id.clone());
    let _ = tokio::task::spawn_blocking(move || {
        update(&root, |s| {
            s.recent.retain(|r| r.id != id2);
            s.recent.insert(0, Recent { id: id2, at: now(), profile_id: pid });
            s.recent.truncate(MAX_RECENT);
            Ok(())
        })
    })
    .await;
    if let Some(k) = KNOWN.lock().unwrap().as_mut().and_then(|k| k.get_mut(&id)) {
        k.last_played = Some(now());
    }
    Ok(listing)
}

/// QA builds only (`FLINT_QA_JOIN=<server id>@<profile id>`): Play as the page does, without clicking the window.
pub async fn qa_join(app: &AppHandle, state: &AppState, spec: &str) -> CmdResult<()> {
    if !state.qa {
        return Err("Not available.".into());
    }
    let (id, profile_id) = spec.split_once('@').ok_or("FLINT_QA_JOIN is <server id>@<profile id>")?;
    // Server ids for QA may also be an address added on the fly (`add:<name>=<address>`).
    let id = if let Some(rest) = id.strip_prefix("add:") {
        let (name, address) = rest.split_once('=').ok_or("add:<name>=<address>")?;
        let (name, address) = check_added(name, address)?;
        let id = format!("u:{}", random_hex(6));
        let added = Added { id: id.clone(), name, address, added: now() };
        update(&state.paths.root, |s| {
            s.added.push(added);
            Ok(())
        })?;
        list_now(state);
        id
    } else {
        id.to_owned()
    };
    let address = find(state, &id)?.address;
    // The page's own command, so the check, the launch and the "Recently played" record are the ones a click runs.
    let listing = servers_play(app.clone(), tauri::Manager::state::<AppState>(app), id, profile_id.to_owned()).await?;
    eprintln!("[flint] QA join {address} into {profile_id}: {listing:?}");
    Ok(())
}

#[cfg(test)]
mod tests;
