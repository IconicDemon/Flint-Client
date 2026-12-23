//! The in-game Library (game-runtime `control/rshift/LibraryPage`), through the game link (`gamelink.rs`): the game's own
//! profile searched, installed into and cleaned up by the launcher's own content code, never a copy of it in the game.
//!
//! - Only mods, resource packs and shader packs, and only what fits the profile: its Minecraft version, and Fabric for mods
//!   and shader packs (Modrinth's and CurseForge's own filters, as the Library page asks them). No data packs, no modpacks.
//! - Search hits come trimmed for the game (id, name, author, downloads, a short description, the icon's address) and say
//!   whether the profile has them already: by project, by slug (the same mod from the other site), by the mod ids its jars
//!   declare (a mod added by hand) and, for packs, by name.
//! - An install is the Library's own: planned with its dependencies (`resolve`), every file downloaded and checked
//!   (`install_batch_as`), recorded in the profile's manifest, shown as a job in the launcher. While the game runs, packs go
//!   in live and are NOT turned on (the player turns them on in Minecraft's or Iris' screen); a mod goes in as a new file and
//!   applies at the next start (owner, 1.0.5: no second game, no swap). Fabric can't load a mod into a running game (its
//!   mixins, access wideners, resources and entrypoints are fixed when the game starts). The Library offers Restart now
//!   (`swap.rs`), once a session in a pop-up and then in its header.
//! - Removing a pack while the game runs is live (`remove_items`). A mod the running game has loaded is never touched
//!   (Windows keeps it locked, and the game uses it): it's marked in [`PENDING`] and deleted once the game has ended (or
//!   before the next launch). A mod added while this game runs ([`added_names`]) was never loaded by it, so it goes at once.
//! - Pictures: an icon by its address from a search, only from Modrinth's and CurseForge's picture hosts, at most 1 MB,
//!   without redirects; a WebP comes back as a small PNG (the game reads PNG and JPEG). A search's icons are fetched as its
//!   hits go to the game, six at a time and in order (the game draws the first ones first), and kept in memory for the
//!   session and on disk (`cache/library-art`, the least recently used going past 600).

use super::*;
use std::collections::VecDeque;
use std::sync::{Mutex, OnceLock};
use std::time::Duration;

/// What the in-game Library offers.
pub const KINDS: [&str; 3] = ["mod", "resourcepack", "shader"];
/// The mods to remove once the game that loaded them has ended (`[{"kind":"mod","fileName":…}]`).
pub const PENDING: &str = ".flint-pending-removal.json";
/// Where icons may come from: Modrinth's CDN and CurseForge's picture host.
pub const ART_HOSTS: [&str; 2] = ["cdn.modrinth.com", "media.forgecdn.net"];
const MAX_ART: usize = 1024 * 1024;
/// The size a WebP icon is made into (the game draws icons at most about this big).
const ART_SIZE: u32 = 96;
/// The box a WebP preview (a pack's or shader's featured picture) is made to fit: the game's preview cards are about
/// this big at GUI scale 2.
const PREVIEW_SIZE: (u32, u32) = (384, 216);
/// Pictures kept on disk: more than the largest page prefetches (100 hits, an icon and a preview each), so a page's own
/// pictures never push each other out while it shows.
const ART_KEPT: usize = 240;
const PAGE: u32 = 24;

/// The mods put into each profile while its game runs (from the in-game Library or the launcher's): that game hasn't loaded
/// them, so they apply at its next start, and taking one out again deletes it at once. Forgotten when the game ends.
fn added() -> &'static Mutex<HashMap<String, HashSet<String>>> {
    static ADDED: OnceLock<Mutex<HashMap<String, HashSet<String>>>> = OnceLock::new();
    ADDED.get_or_init(Default::default)
}

/// A mod file just went into the profile while its game runs.
pub fn note_added(profile_id: &str, file_name: &str) {
    added().lock().unwrap().entry(profile_id.to_owned()).or_default().insert(file_name.to_owned());
}

/// The mods put in while the profile's game runs (they apply at its next start).
pub fn added_names(profile_id: &str) -> HashSet<String> {
    added().lock().unwrap().get(profile_id).cloned().unwrap_or_default()
}

fn forget_added(profile_id: &str, file_name: Option<&str>) {
    let mut all = added().lock().unwrap();
    match file_name {
        Some(name) => {
            if let Some(set) = all.get_mut(profile_id) {
                set.remove(name);
            }
        }
        None => {
            all.remove(profile_id);
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
struct PendingRemoval {
    kind: String,
    file_name: String,
}

/// A plain file name, as the content folders take it.
pub fn plain(name: &str) -> bool {
    plain_name(name)
}

/// An icon address the launcher may fetch for the game: https on one of [`ART_HOSTS`], no user part, no odd characters.
pub fn art_url(url: &str) -> bool {
    let Ok(parsed) = url::Url::parse(url) else { return false };
    url.len() <= 1024
        && parsed.scheme() == "https"
        && parsed.username().is_empty()
        && parsed.password().is_none()
        && parsed.port().is_none()
        && parsed.host_str().is_some_and(|h| ART_HOSTS.contains(&h))
}

fn needs_fabric(kind: &str) -> bool {
    matches!(kind, "mod" | "shader")
}

/// A name for matching: lowercase letters and digits only ("Ferrite-Core" and "ferritecore" are the same).
fn key(text: &str) -> String {
    text.chars().filter(char::is_ascii_alphanumeric).map(|c| c.to_ascii_lowercase()).collect()
}

/// One thing in the profile, as the game marks a search hit with it.
#[derive(Clone, Debug, PartialEq)]
struct Have {
    file_name: String,
    /// Waiting to be removed at the next start.
    pending: bool,
    /// Put in while the game runs: it applies at the next start.
    added: bool,
    enabled: bool,
}

impl Have {
    /// What the game's card says: "removed" or "added" (both apply after a restart), else "installed".
    fn state(&self) -> &'static str {
        if self.pending {
            "removed"
        } else if self.added {
            "added"
        } else {
            "installed"
        }
    }
}

/// What the profile has of each kind, by every name a hit may be matched with.
#[derive(Default)]
struct Present {
    by: HashMap<String, Have>,
    counts: HashMap<&'static str, usize>,
    pending: usize,
    added: usize,
}

impl Present {
    fn find(&self, kind: &str, project_id: &str, slug: &str, title: &str) -> Option<&Have> {
        let mut names = vec![format!("{kind}|p|{project_id}"), format!("{kind}|k|{}", key(slug))];
        if kind != "mod" {
            names.push(format!("{kind}|t|{}", key(title)));
        }
        names.iter().filter(|n| !n.ends_with('|')).find_map(|n| self.by.get(n))
    }
}

fn read_pending(state: &AppState, profile_id: &str) -> Vec<PendingRemoval> {
    read_json(&state.paths.profile_dir(profile_id).join(PENDING))
}

fn write_pending(state: &AppState, profile_id: &str, list: &[PendingRemoval]) -> CmdResult<()> {
    let path = state.paths.profile_dir(profile_id).join(PENDING);
    if list.is_empty() {
        let _ = std::fs::remove_file(&path);
        return Ok(());
    }
    write_json(&path, &list)
}

/// The mods waiting to be removed (file names), for the launcher's own list.
pub fn pending_names(state: &AppState, profile_id: &str) -> HashSet<String> {
    read_pending(state, profile_id).into_iter().filter(|p| p.kind == "mod").map(|p| p.file_name).collect()
}

fn present(state: &AppState, profile_id: &str) -> CmdResult<Present> {
    let listed = list_content(state, profile_id)?;
    let pending = pending_names(state, profile_id);
    let added = if livepacks::running(state, profile_id) { added_names(profile_id) } else { HashSet::new() };
    let jars: HashMap<String, crate::perfcore::ModJar> = crate::perfcore::scan_mods(&state.paths.profile_dir(profile_id).join("mods")).into_iter().map(|j| (j.file.clone(), j)).collect();
    let manifest = load(state, profile_id);
    let mut out = Present::default();
    for (field, kind) in [("mods", "mod"), ("resourcepacks", "resourcepack"), ("shaders", "shader")] {
        let items = listed[field].as_array().cloned().unwrap_or_default();
        out.counts.insert(kind, items.len());
        for item in items {
            let file = item["fileName"].as_str().unwrap_or_default().to_owned();
            let have = Have {
                pending: kind == "mod" && pending.contains(&file),
                added: kind == "mod" && added.contains(&file),
                enabled: item["enabled"].as_bool() != Some(false),
                file_name: file.clone(),
            };
            if have.pending {
                out.pending += 1;
            } else if have.added {
                out.added += 1;
            }
            let mut names: Vec<String> = Vec::new();
            if let Some(id) = item["projectId"].as_str().filter(|s| !s.is_empty()) {
                names.push(format!("{kind}|p|{id}"));
            }
            if let Some(slug) = manifest.iter().find(|m| m.kind == kind && m.file_name == file).map(|m| m.slug.clone()).filter(|s| !s.is_empty()) {
                names.push(format!("{kind}|k|{}", key(&slug_key(&slug))));
            }
            if kind == "mod" {
                if let Some(jar) = jars.get(&file) {
                    names.push(format!("mod|k|{}", key(&jar.id)));
                    names.extend(jar.provides.iter().map(|p| format!("mod|k|{}", key(p))));
                }
            } else if let Some(title) = item["title"].as_str() {
                names.push(format!("{kind}|t|{}", key(title)));
            }
            for name in names {
                out.by.entry(name).or_insert_with(|| have.clone());
            }
        }
    }
    Ok(out)
}

/// The profile as the in-game Library's header shows it: how many mods, resource packs and shader packs it has, which can
/// be added, and how many mod changes wait for the next start (`restartChanges`: mods added or taken out while it runs).
pub async fn view(state: &AppState, profile_id: &str) -> CmdResult<Value> {
    let profile = find_profile(state, profile_id)?;
    // Files added by hand are named by Modrinth once (hashes are kept), so they count as installed in searches.
    let _ = tokio::time::timeout(Duration::from_secs(6), identify(state, profile_id)).await;
    let have = present(state, profile_id)?;
    let listed = list_content(state, profile_id)?;
    let iris = listed["irisInstalled"].as_bool() == Some(true);
    // What "Your mods" lists: every mod, resource pack and shader pack, with its name, version and icon; a mod added or
    // taken out while the game runs says it applies after a restart.
    let added = if livepacks::running(state, profile_id) { added_names(profile_id) } else { HashSet::new() };
    let mut items = Vec::new();
    for (field, kind) in [("mods", "mod"), ("resourcepacks", "resourcepack"), ("shaders", "shader")] {
        for item in listed[field].as_array().into_iter().flatten() {
            if items.len() >= 600 {
                continue;
            }
            let file = item["fileName"].as_str().unwrap_or_default();
            let pending = if kind != "mod" {
                Value::Null
            } else if item["pendingRemoval"] == true {
                json!("removed")
            } else if added.contains(file) {
                json!("added")
            } else {
                Value::Null
            };
            items.push(json!({
                "pending": pending,
                "kind": kind,
                "fileName": item["fileName"],
                "title": text(&item["title"], 60),
                "version": text(&item["versionNumber"], 40),
                "enabled": item["enabled"].as_bool() != Some(false),
                "icon": item["iconUrl"].as_str().filter(|u| art_url(u)),
            }));
        }
    }
    // What waits for a restart comes first, where the player looks after adding or taking out a mod.
    items.sort_by_key(|i| i["pending"].is_null());
    Ok(json!({
        "items": items,
        "gameVersion": profile.game_version,
        "fabric": takes_mods(&profile),
        "shaders": takes_shaders(&profile),
        "mods": have.counts.get("mod").copied().unwrap_or(0),
        "resourcepacks": have.counts.get("resourcepack").copied().unwrap_or(0),
        "shaders": have.counts.get("shader").copied().unwrap_or(0),
        "pendingRemoval": have.pending,
        "restartChanges": have.pending + have.added,
        "iris": iris,
    }))
}

/// One page of a search on `source` for `kind` content that fits the profile, each hit marked with what the profile has.
/// `limit`: results per page (1.0.9 games ask for 10, 20, 50 or 100; CurseForge gives 50 at most), [PAGE] when absent.
/// `category`: a Modrinth category slug. The answer says which were used, so a game knows this app applied them.
#[allow(clippy::too_many_arguments)]
pub async fn search(
    state: &AppState,
    profile_id: &str,
    source: &str,
    kind: &str,
    query: &str,
    offset: u32,
    sort: Option<&str>,
    limit: Option<u32>,
    category: Option<&str>,
) -> CmdResult<Value> {
    let profile = find_profile(state, profile_id)?;
    if !KINDS.contains(&kind) {
        return Err("bad request".into());
    }
    if !takes(&profile, kind) {
        return Ok(json!({ "hits": [], "total": 0, "unavailable": "no_mods", "message": refusal(&profile, kind) }));
    }
    let params = crate::modrinth::LibrarySearch {
        kind: kind.to_owned(),
        query: query.chars().take(120).collect(),
        index: sort.map(str::to_owned),
        offset: offset.min(9_000),
        limit: Some(limit.unwrap_or(PAGE).clamp(1, if source == "curseforge" { 50 } else { 100 })),
        game_version: Some(profile.game_version.clone()),
        loader: needs_fabric(kind).then(|| "fabric".to_owned()),
        categories: category.filter(|_| source != "curseforge").map(|c| vec![c.to_owned()]).unwrap_or_default(),
        client_only: kind == "mod",
    };
    let answer = if source == "curseforge" { curseforge::search(state, &params).await? } else { crate::modrinth::search(state, &params).await? };
    let have = present(state, profile_id).unwrap_or_default();
    let mut hits: Vec<Value> = answer["hits"].as_array().into_iter().flatten().filter_map(|h| trim_hit(h, kind, &have)).collect();
    if params.offset == 0 {
        rank(&mut hits, query);
    }
    prefetch(art_dir(state), hits.iter().flat_map(|h| [h["icon"].as_str(), h["preview"].as_str()]).flatten().map(str::to_owned).collect());
    Ok(json!({
        "hits": hits,
        "total": answer["total"].as_u64().unwrap_or(0).min(10_000),
        "offset": params.offset,
        "limit": params.limit,
        "category": params.categories.first(),
        "unavailable": answer["unavailable"],
        "message": answer["message"],
    }))
}

/// The project named exactly as searched first, then names that start with it; otherwise the site's own order. CurseForge
/// ranks by popularity, so "AppleSkin" could come after mods that only mention it.
fn rank(hits: &mut [Value], query: &str) {
    let wanted = key(query);
    if wanted.is_empty() {
        return;
    }
    let place = |hit: &Value| {
        let (title, slug) = (key(hit["title"].as_str().unwrap_or_default()), key(hit["slug"].as_str().unwrap_or_default()));
        if title == wanted || slug == wanted {
            0
        } else if title.starts_with(&wanted) || slug.starts_with(&wanted) {
            1
        } else {
            2
        }
    };
    hits.sort_by_key(place);
}

fn text(value: &Value, max: usize) -> String {
    let raw = value.as_str().unwrap_or_default();
    // Control characters become spaces; Minecraft's formatting codes (the section sign and the letter after it) go.
    let mut plain = String::with_capacity(raw.len());
    let mut chars = raw.chars();
    while let Some(c) = chars.next() {
        if c == '\u{a7}' {
            chars.next();
        } else {
            plain.push(if c.is_control() { ' ' } else { c });
        }
    }
    let mut out: String = plain.split_whitespace().collect::<Vec<_>>().join(" ");
    if out.chars().count() > max {
        out = out.chars().take(max.saturating_sub(1)).collect::<String>().trim_end().to_owned() + "…";
    }
    out
}

fn trim_hit(hit: &Value, kind: &str, have: &Present) -> Option<Value> {
    let id = hit["projectId"].as_str().filter(|id| curseforge::valid_ref(id))?.to_owned();
    let title = text(&hit["title"], 60);
    if title.is_empty() {
        return None;
    }
    let slug = hit["slug"].as_str().unwrap_or_default();
    let installed = have.find(kind, &id, &slug_key(slug), &title);
    Some(json!({
        "id": id,
        "slug": text(&hit["slug"], 64),
        "title": title,
        "author": text(&hit["author"], 40),
        "description": text(&hit["description"], 200),
        "downloads": hit["downloads"].as_u64().unwrap_or(0),
        "icon": hit["iconUrl"].as_str().filter(|u| art_url(u)),
        // Packs and shaders show a big preview (the project's featured picture); mods keep their icon only.
        "preview": hit["gallery"].as_str().filter(|u| kind != "mod" && art_url(u)),
        "installed": installed.map(|h| json!({ "fileName": h.file_name, "pending": h.pending, "state": h.state(), "enabled": h.enabled })),
    }))
}

/// What installing `id` would put in: its own file and the libraries it needs, or why it can't go in.
pub(crate) async fn planned(state: &AppState, profile_id: &str, kind: &str, id: &str) -> CmdResult<(Profile, Vec<InstallItem>, Vec<Value>, String)> {
    let profile = find_profile(state, profile_id)?;
    if !KINDS.contains(&kind) || !curseforge::valid_ref(id) {
        return Err("bad request".into());
    }
    if !takes(&profile, kind) {
        return Err(refusal(&profile, kind).into());
    }
    let p = project(state, id).await?;
    let found = project_kind(&p);
    if found != kind {
        return Err("This project isn't that kind of content.".into());
    }
    let title = p["title"].as_str().unwrap_or("This project").to_owned();
    let root_id = p["id"].as_str().unwrap_or(id).to_owned();
    let roots = vec![Pending { project: p, kind: kind.to_owned(), version_id: None, source: "user".into(), reason: None, required_by: None, required: true }];
    let plan = resolve(state, &profile, Some(profile_id), roots).await?;
    if let Some(first) = plan["blockers"].as_array().and_then(|b| b.first()).and_then(Value::as_str) {
        return Err(first.to_owned());
    }
    let have = present(state, profile_id)?;
    let mut items = Vec::new();
    let mut parts = Vec::new();
    for item in plan["items"].as_array().into_iter().flatten() {
        let item_kind = item["kind"].as_str().unwrap_or_default();
        let pid = item["projectId"].as_str().unwrap_or_default();
        let root = pid == root_id && item_kind == kind;
        if item["status"] != "ok" || !(root || item["required"].as_bool() == Some(true) && item["source"] == "dependency") || !KINDS.contains(&item_kind) {
            continue;
        }
        // Already in the mods folder under another name (added by hand, or from the other site): not a second copy.
        if have.find(item_kind, pid, &slug_key(item["slug"].as_str().unwrap_or_default()), item["title"].as_str().unwrap_or_default()).is_some() {
            if root {
                return Err(format!("{title} is already in this profile."));
            }
            continue;
        }
        let Some(version) = item["versionId"].as_str() else { continue };
        parts.push(json!({ "title": text(&item["title"], 60), "kind": item_kind, "version": text(&item["versionNumber"], 40), "size": item["size"], "root": root }));
        items.push(InstallItem { version_id: version.to_owned(), kind: Some(item_kind.to_owned()), source: if root { "user".into() } else { "dependency".into() }, reason: None });
    }
    if !parts.iter().any(|p| p["root"] == true) {
        return Err(format!("{title} isn't available for Minecraft {}.", profile.game_version));
    }
    Ok((profile, items, parts, title))
}

/// What an install would add (the project's file and the libraries it needs), for the card's details.
pub async fn plan(state: &AppState, profile_id: &str, kind: &str, id: &str) -> CmdResult<Value> {
    let (_, _, parts, _) = planned(state, profile_id, kind, id).await?;
    Ok(json!({ "parts": parts }))
}

/// The file a project has in the profile, if any (hosting.rs: is e4mc in already).
pub(crate) fn has_project(state: &AppState, profile_id: &str, kind: &str, project_id: &str) -> CmdResult<Option<String>> {
    Ok(present(state, profile_id)?.find(kind, project_id, "", "").map(|have| have.file_name.clone()))
}

/// Installs `id` and what it needs into the profile, as the Library does (a job in the launcher). Packs aren't turned on.
pub async fn install(app: &AppHandle, state: &AppState, profile_id: &str, kind: &str, id: &str) -> CmdResult<Value> {
    let (_, items, _, title) = planned(state, profile_id, kind, id).await?;
    // A mod waiting to be removed that is asked for again simply stays.
    let (job, _) = state.jobs.create(app, "install", Some(profile_id), &format!("{title} (from Minecraft)"), items.len());
    let outcome = install_batch_as(app, state, &job, profile_id, items, None, false, true).await;
    state.jobs.finish(app, &job, &outcome);
    let outcome = outcome?;
    let files: Vec<Value> = outcome["files"].as_array().cloned().unwrap_or_default();
    crate::hosting::note_added(id, &files);
    // A mod added while the game runs applies at its next start (`restart`: the game offers Restart now). Nothing starts for
    // it now. A resource pack or shader pack is in its folder at once, ready in Minecraft's Resource Packs screen or Iris's
    // Shader Packs screen (a mod it needs, such as Iris, comes in at the next start).
    let restart = restarts_for(kind) && livepacks::running(state, profile_id) && files.iter().any(|f| f["kind"] == "mod");
    let file = files.iter().find(|f| f["kind"] == kind && f["projectId"].as_str().is_some_and(|p| p == id || !curseforge::is_ref(id))).or(files.iter().find(|f| f["kind"] == kind));
    Ok(json!({
        "fileName": file.map(|f| f["fileName"].clone()),
        "added": files.iter().map(|f| f["title"].clone()).collect::<Vec<_>>(),
        "restart": restart,
    }))
}

/// Whether installing this kind in the in-game Library waits for a restart: only a mod does, never a pack or a shader.
pub fn restarts_for(kind: &str) -> bool {
    kind == "mod"
}

/// Takes `file_name` out of the profile. A mod its running game has loaded is marked to go at the next start instead
/// (`restart`); one put in while that game runs was never loaded and goes at once. `keep` takes the mark back.
pub async fn remove(state: &AppState, profile_id: &str, kind: &str, file_name: &str, keep: bool, also: bool) -> CmdResult<Value> {
    find_profile(state, profile_id)?;
    if !KINDS.contains(&kind) || !plain_name(file_name) {
        return Err("bad request".into());
    }
    let _guard = state.file_lock.lock().await;
    let mut pending = read_pending(state, profile_id);
    // A mod others need never goes alone (Iris without Sodium wouldn't start: the new game would refuse the set): the
    // player is asked first, and takes them out together or not at all.
    let mut files = vec![file_name.to_owned()];
    if kind == "mod" && !keep {
        let dir = kind_dir(state, profile_id, kind, None)?;
        let going: std::collections::HashSet<String> = pending.iter().filter(|p| p.kind == "mod").map(|p| p.file_name.clone()).collect();
        let mods: Vec<crate::perfcore::ModJar> = crate::perfcore::scan_mods(&dir).into_iter().filter(|m| !going.contains(&m.file)).collect();
        let needing = dependents(&mods, file_name);
        if !needing.is_empty() && !also {
            let title = mods.iter().find(|m| m.file == file_name).map_or_else(|| file_name.trim_end_matches(".jar").to_owned(), |m| m.name.clone());
            return Ok(json!({
                "removed": false,
                "title": title,
                "needs": needing.iter().map(|(name, file)| json!({ "title": name, "fileName": file })).collect::<Vec<_>>(),
            }));
        }
        files.extend(needing.into_iter().map(|(_, file)| file));
    }
    if kind == "mod" && (keep || livepacks::running(state, profile_id)) {
        for file in &files {
            pending.retain(|p| !(p.kind == kind && &p.file_name == file));
        }
        let mut restart = false;
        if !keep {
            let dir = kind_dir(state, profile_id, kind, None)?;
            if !dir.join(file_name).exists() && !dir.join(format!("{file_name}{DISABLED}")).exists() {
                return Err("That mod isn't in this profile any more.".into());
            }
            // Put in while this game runs: it never loaded them, so they go now. The rest go at the next start.
            let (now, later): (Vec<String>, Vec<String>) = files.iter().cloned().partition(|f| fresh_mod(profile_id, f));
            if !now.is_empty() {
                let refs: Vec<ContentRef> = now.iter().map(|file| ContentRef { kind: kind.into(), file_name: file.clone(), world: None }).collect();
                remove_fresh_mods(state, profile_id, &refs)?;
                for file in &now {
                    forget_added(profile_id, Some(file));
                }
            }
            restart = !later.is_empty();
            for file in later {
                pending.push(PendingRemoval { kind: kind.into(), file_name: file });
            }
        }
        write_pending(state, profile_id, &pending)?;
        drop(_guard);
        return Ok(json!({ "removed": true, "restart": restart, "files": files }));
    }
    if keep {
        return Err("bad request".into());
    }
    let refs: Vec<ContentRef> = files.iter().map(|file| ContentRef { kind: kind.into(), file_name: file.clone(), world: None }).collect();
    remove_items(state, profile_id, &refs)?;
    Ok(json!({ "removed": true, "restart": false, "files": files }))
}

/// Whether `file` went into the profile while its game runs (that game never loaded it).
fn fresh_mod(profile_id: &str, file: &str) -> bool {
    added().lock().unwrap().get(profile_id).is_some_and(|set| set.contains(file))
}

/// The mods in `mods` that would be left without something they require once `file` goes, directly or through
/// another that goes with it: (display name, file), in the order found. Fabric's own ids (minecraft, java, fabricloader)
/// aren't in any jar's `depends` here (ModJar leaves them out).
pub fn dependents(mods: &[crate::perfcore::ModJar], file: &str) -> Vec<(String, String)> {
    let mut gone: Vec<&str> = vec![file];
    let mut found = Vec::new();
    loop {
        let present: std::collections::HashSet<&str> = mods
            .iter()
            .filter(|m| !gone.contains(&m.file.as_str()))
            .flat_map(|m| std::iter::once(m.id.as_str()).chain(m.provides.iter().map(String::as_str)).chain(m.nested.iter().map(String::as_str)))
            .collect();
        let broken: Vec<&crate::perfcore::ModJar> = mods
            .iter()
            .filter(|m| !gone.contains(&m.file.as_str()) && m.depends.iter().any(|d| !present.contains(d.as_str())))
            .collect();
        if broken.is_empty() {
            return found;
        }
        for m in broken {
            gone.push(&m.file);
            found.push((m.name.clone(), m.file.clone()));
        }
    }
}

/// Removes the mods marked while their game ran, once it no longer runs (at its end, and before the next launch).
pub async fn settle_pending(state: &AppState, profile_id: &str) {
    if livepacks::running(state, profile_id) {
        return;
    }
    // The mods put in while it ran are simply the profile's mods now.
    forget_added(profile_id, None);
    let pending = read_pending(state, profile_id);
    if pending.is_empty() {
        return;
    }
    let _guard = state.file_lock.lock().await;
    let mut left = Vec::new();
    for p in pending {
        if !plain_name(&p.file_name) || p.kind != "mod" {
            continue;
        }
        if let Err(error) = remove_items(state, profile_id, &[ContentRef { kind: p.kind.clone(), file_name: p.file_name.clone(), world: None }]) {
            eprintln!("[flint] couldn't remove {} as the game asked: {error}", p.file_name);
            left.push(p);
        }
    }
    if let Err(error) = write_pending(state, profile_id, &left) {
        eprintln!("[flint] couldn't update the mods waiting to be removed: {error}");
    }
}

// ---------- icons ----------

/// How many icons are fetched from the picture hosts at once. Tokio's semaphore hands its permits out in the order they were
/// asked for, so a page of hits comes in a few rounds, the first screen first.
const ART_AT_ONCE: usize = 6;
/// The icons kept on disk (`cache/library-art`), so a search seen before shows its icons at once; past this many the least
/// recently used go, down to [`ART_ON_DISK_KEPT`].
const ART_ON_DISK: usize = 600;
const ART_ON_DISK_KEPT: usize = 480;

type Kept = Mutex<VecDeque<(String, &'static str, Vec<u8>)>>;
type Picture = (&'static str, Vec<u8>);

fn kept() -> &'static Kept {
    static KEPT: OnceLock<Kept> = OnceLock::new();
    KEPT.get_or_init(|| Mutex::new(VecDeque::new()))
}

fn remembered(url: &str) -> Option<Picture> {
    kept().lock().unwrap().iter().find(|(u, _, _)| u == url).map(|(_, k, b)| (*k, b.clone()))
}

fn remember(url: &str, kind: &'static str, bytes: &[u8]) {
    let mut list = kept().lock().unwrap();
    if list.iter().any(|(u, _, _)| u == url) {
        return;
    }
    list.push_back((url.to_owned(), kind, bytes.to_vec()));
    while list.len() > ART_KEPT {
        list.pop_front();
    }
}

fn art_permits() -> &'static tokio::sync::Semaphore {
    static PERMITS: OnceLock<tokio::sync::Semaphore> = OnceLock::new();
    PERMITS.get_or_init(|| tokio::sync::Semaphore::new(ART_AT_ONCE))
}

type Fetching = Mutex<HashMap<String, std::sync::Arc<tokio::sync::Mutex<()>>>>;

/// One fetch per icon at a time: the game asking for an icon the search's prefetch is already getting waits for it.
fn fetching() -> &'static Fetching {
    static FETCHING: OnceLock<Fetching> = OnceLock::new();
    FETCHING.get_or_init(Default::default)
}

fn art_client() -> &'static reqwest::Client {
    static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();
    CLIENT.get_or_init(|| {
        reqwest::Client::builder()
            .tls_backend_preconfigured(crate::core::tls_config())
            .connect_timeout(Duration::from_secs(8))
            .user_agent(crate::core::USER_AGENT)
            .redirect(reqwest::redirect::Policy::none())
            .build()
            .expect("HTTP client configuration is valid")
    })
}

/// Where the Library's icons are kept on disk.
pub fn art_dir(state: &AppState) -> PathBuf {
    state.paths.cache().join("library-art")
}

/// An icon's bytes from its picture host (checked by [`art_url`] before).
async fn download_art(url: String) -> Result<Vec<u8>, String> {
    let failed = || "Flint couldn't get this picture.".to_owned();
    let response = art_client().get(&url).timeout(Duration::from_secs(15)).send().await.map_err(|_| failed())?;
    if !response.status().is_success() {
        return Err(failed());
    }
    crate::store::read_capped(response, MAX_ART).await.map_err(|_| failed())
}

/// The picture at `url` (a search hit's icon) for the game: `{"type": "png"|"jpeg", "data": base64}`.
pub async fn art(state: &AppState, url: &str) -> CmdResult<Value> {
    use base64::Engine;
    if !art_url(url) {
        return Err("bad request".into());
    }
    let (kind, bytes) = icon(Some(art_dir(state)), url.to_owned(), download_art).await?;
    Ok(json!({ "type": kind, "data": base64::engine::general_purpose::STANDARD.encode(bytes) }))
}

/// An icon: kept in memory, else on disk, else fetched (at most [`ART_AT_ONCE`] at a time), made fit for the game and kept.
async fn icon<F, Fut>(dir: Option<PathBuf>, url: String, fetch: F) -> Result<Picture, String>
where
    F: FnOnce(String) -> Fut,
    Fut: std::future::Future<Output = Result<Vec<u8>, String>>,
{
    if let Some(found) = remembered(&url) {
        return Ok(found);
    }
    let lock = fetching().lock().unwrap().entry(url.clone()).or_default().clone();
    let guard = lock.lock().await;
    let result = async {
        if let Some(found) = remembered(&url) {
            return Ok(found);
        }
        if let Some(dir) = dir.clone() {
            let key = url.clone();
            if let Some((kind, bytes)) = tokio::task::spawn_blocking(move || from_disk(&dir, &key)).await.ok().flatten() {
                remember(&url, kind, &bytes);
                return Ok((kind, bytes));
            }
        }
        let raw = {
            let _permit = art_permits().acquire().await.map_err(|_| "Flint couldn't get this picture.".to_owned())?;
            fetch(url.clone()).await?
        };
        let size = art_size(&url);
        let (kind, bytes) = tokio::task::spawn_blocking(move || for_game(raw, size)).await.ok().flatten().ok_or("unsupported picture")?;
        remember(&url, kind, &bytes);
        if let Some(dir) = dir {
            let (key, copy) = (url.clone(), bytes.clone());
            let _ = tokio::task::spawn_blocking(move || to_disk(&dir, &key, kind, &copy)).await;
        }
        Ok((kind, bytes))
    }
    .await;
    fetching().lock().unwrap().remove(&url);
    drop(guard);
    result
}

/// An icon's file: its address hashed, with its kind.
fn disk_name(url: &str, kind: &str) -> String {
    use sha2::{Digest, Sha256};
    format!("{}.{}", hex::encode(Sha256::digest(url.as_bytes())), if kind == "png" { "png" } else { "jpg" })
}

/// An icon kept on disk, when it is still a PNG or JPEG (its use noted, for the least recently used to go first).
fn from_disk(dir: &Path, url: &str) -> Option<Picture> {
    ["png", "jpeg"].into_iter().find_map(|kind| {
        let path = dir.join(disk_name(url, kind));
        let bytes = std::fs::read(&path).ok()?;
        let wanted = if kind == "png" { "image/png" } else { "image/jpeg" };
        if crate::partners::media::content_type(&bytes) != Some(wanted) {
            let _ = std::fs::remove_file(&path);
            return None;
        }
        if let Ok(file) = std::fs::File::options().write(true).open(&path) {
            let _ = file.set_modified(std::time::SystemTime::now());
        }
        Some((kind, bytes))
    })
}

/// Keeps an icon on disk (written whole, then named), and keeps the folder to [`ART_ON_DISK`] icons.
fn to_disk(dir: &Path, url: &str, kind: &str, bytes: &[u8]) {
    if std::fs::create_dir_all(dir).is_err() {
        return;
    }
    let name = disk_name(url, kind);
    let part = dir.join(format!("{name}.part"));
    if std::fs::write(&part, bytes).is_err() || std::fs::rename(&part, dir.join(&name)).is_err() {
        let _ = std::fs::remove_file(&part);
        return;
    }
    let Ok(read) = std::fs::read_dir(dir) else { return };
    let mut files: Vec<(std::time::SystemTime, PathBuf)> = read
        .flatten()
        .filter(|e| e.file_type().is_ok_and(|t| t.is_file()))
        .map(|e| (e.metadata().and_then(|m| m.modified()).unwrap_or(std::time::UNIX_EPOCH), e.path()))
        .collect();
    if files.len() <= ART_ON_DISK {
        return;
    }
    files.sort();
    for (_, path) in files.iter().take(files.len() - ART_ON_DISK_KEPT) {
        let _ = std::fs::remove_file(path);
    }
}

/// Bumped by each search: an older search's prefetch stops starting icons.
static PREFETCH: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

/// A page of hits' icons, fetched in the background as the hits go to the game, in their order (what the game draws first
/// comes first), so they are at hand, or on their way, when the game asks.
fn prefetch(dir: PathBuf, mut urls: Vec<String>) {
    // Never more than the cache keeps: the last would only push out the first.
    urls.truncate(ART_KEPT);
    if urls.is_empty() {
        return;
    }
    tauri::async_runtime::spawn(prefetch_with(dir, urls, download_art));
}

async fn prefetch_with<F, Fut>(dir: PathBuf, urls: Vec<String>, fetch: F)
where
    F: Fn(String) -> Fut + Clone,
    Fut: std::future::Future<Output = Result<Vec<u8>, String>>,
{
    use futures_util::StreamExt;
    use std::sync::atomic::Ordering;
    let mine = PREFETCH.fetch_add(1, Ordering::SeqCst) + 1;
    futures_util::stream::iter(urls)
        .take_while(|_| std::future::ready(PREFETCH.load(Ordering::SeqCst) == mine))
        .map(|url| icon(Some(dir.clone()), url, fetch.clone()))
        .buffer_unordered(ART_AT_ONCE)
        .for_each(|_| std::future::ready(()))
        .await;
}

/// The box a picture is made to fit: a preview (Modrinth's gallery pictures live under `/images/`, CurseForge's
/// screenshots under `/attachments/` as thumbnails already) is bigger than an icon.
fn art_size(url: &str) -> (u32, u32) {
    if url.contains("/images/") { PREVIEW_SIZE } else { (ART_SIZE, ART_SIZE) }
}

/// A PNG or JPEG as it is; a WebP as a PNG that fits `size`; anything else (GIF, SVG) isn't for the game.
fn for_game(bytes: Vec<u8>, size: (u32, u32)) -> Option<(&'static str, Vec<u8>)> {
    match crate::partners::media::content_type(&bytes)? {
        "image/png" => Some(("png", bytes)),
        "image/jpeg" => Some(("jpeg", bytes)),
        "image/webp" => crate::partners::game::webp_to_png(&bytes, size.0, size.1).map(|png| ("png", png)),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_mod_others_need_names_them_before_it_goes() {
        let jar = |file: &str, id: &str, depends: &[&str]| crate::perfcore::ModJar {
            file: file.into(),
            id: id.into(),
            name: id.to_uppercase(),
            depends: depends.iter().map(|d| (*d).to_owned()).collect(),
            ..Default::default()
        };
        let mods = vec![
            jar("sodium.jar", "sodium", &[]),
            jar("iris.jar", "iris", &["sodium"]),
            jar("shaderaddon.jar", "addon", &["iris"]),
            jar("appleskin.jar", "appleskin", &["fabric-api"]),
            jar("fabric-api.jar", "fabric-api", &[]),
        ];
        assert_eq!(dependents(&mods, "sodium.jar"), [("IRIS".to_owned(), "iris.jar".to_owned()), ("ADDON".to_owned(), "shaderaddon.jar".to_owned())], "Iris needs Sodium, and the add-on needs Iris");
        assert!(dependents(&mods, "appleskin.jar").is_empty(), "nothing needs AppleSkin: it goes alone");
        assert_eq!(dependents(&mods, "fabric-api.jar"), [("APPLESKIN".to_owned(), "appleskin.jar".to_owned())]);
    }

    #[test]
    fn only_a_mod_install_waits_for_a_restart_never_a_pack_or_a_shader() {
        assert!(restarts_for("mod"));
        for kind in ["resourcepack", "shader", "shaderpack", "datapack"] {
            assert!(!restarts_for(kind), "{kind}");
        }
    }

    #[test]
    fn a_mod_put_in_while_the_game_runs_is_known_until_it_ends() {
        let profile = format!("added-{}", random_hex(4));
        note_added(&profile, "appleskin.jar");
        note_added(&profile, "cloth.jar");
        assert!(fresh_mod(&profile, "appleskin.jar"));
        assert!(!fresh_mod(&profile, "sodium.jar"), "a mod the game started with was loaded by it");
        forget_added(&profile, Some("appleskin.jar"));
        assert_eq!(added_names(&profile), HashSet::from(["cloth.jar".to_owned()]));
        forget_added(&profile, None);
        assert!(added_names(&profile).is_empty(), "the game ended: they are the profile's mods now");
    }

    #[test]
    fn a_card_says_whether_its_mod_waits_for_a_restart() {
        let have = |pending, added| Have { file_name: "x.jar".into(), pending, added, enabled: true };
        assert_eq!(have(false, false).state(), "installed");
        assert_eq!(have(false, true).state(), "added");
        assert_eq!(have(true, false).state(), "removed");
        assert_eq!(have(true, true).state(), "removed", "taken out again: it goes at the next start");
    }

    #[test]
    fn icons_come_only_from_the_two_sites_picture_hosts() {
        assert!(art_url("https://cdn.modrinth.com/data/EsAfCjCV/icon.png"));
        assert!(art_url("https://media.forgecdn.net/avatars/thumbnails/1/2/64/64/icon.png"));
        assert!(!art_url("http://cdn.modrinth.com/data/x/icon.png"), "https only");
        assert!(!art_url("https://evil.example/cdn.modrinth.com/icon.png"));
        assert!(!art_url("https://cdn.modrinth.com.evil.example/icon.png"));
        assert!(!art_url("https://user@cdn.modrinth.com/icon.png"));
        assert!(!art_url("https://cdn.modrinth.com:8443/icon.png"));
        assert!(!art_url("https://127.0.0.1/icon.png"));
        assert!(!art_url("file:///C:/Windows/win.ini"));
    }

    #[test]
    fn names_match_however_they_are_spelt() {
        assert_eq!(key("Ferrite-Core"), "ferritecore");
        assert_eq!(key("dynamic_fps"), key("dynamic-fps"));
        let mut have = Present::default();
        have.by.insert("mod|k|appleskin".into(), Have { file_name: "appleskin.jar".into(), pending: false, added: false, enabled: true });
        have.by.insert("resourcepack|t|faithful32x".into(), Have { file_name: "Faithful 32x.zip".into(), pending: false, added: false, enabled: true });
        assert!(have.find("mod", "cf:248787", "appleskin", "AppleSkin").is_some(), "the CurseForge AppleSkin is the jar added by hand");
        assert!(have.find("mod", "abc", "zoomify", "AppleSkin").is_none(), "a mod is never matched by its title");
        assert!(have.find("resourcepack", "x", "faithful-32x", "Faithful 32x").is_some());
        assert!(have.find("shader", "x", "", "").is_none(), "an empty name matches nothing");
    }

    #[test]
    fn the_exact_name_comes_first() {
        let mut hits = vec![
            json!({ "title": "AppleSkin Addon", "slug": "appleskin-addon" }),
            json!({ "title": "Better Food", "slug": "betterfood" }),
            json!({ "title": "AppleSkin", "slug": "appleskin" }),
            json!({ "title": "Apple Skin Extras", "slug": "x" }),
        ];
        rank(&mut hits, "apple skin");
        let titles: Vec<&str> = hits.iter().map(|h| h["title"].as_str().unwrap()).collect();
        assert_eq!(titles, ["AppleSkin", "AppleSkin Addon", "Apple Skin Extras", "Better Food"]);
        let before = hits.clone();
        rank(&mut hits, "  ");
        assert_eq!(hits, before, "no query: the site's order");
    }

    #[test]
    fn hits_are_trimmed_for_the_game() {
        let have = Present::default();
        let hit = json!({ "projectId": "EsAfCjCV", "slug": "appleskin", "title": "AppleSkin\u{a7}c", "author": "squeek502", "downloads": 5,
            "description": "x".repeat(400), "iconUrl": "https://elsewhere.example/icon.png" });
        let out = trim_hit(&hit, "mod", &have).unwrap();
        assert_eq!(out["title"], "AppleSkin");
        assert_eq!(out["description"].as_str().unwrap().chars().count(), 200);
        assert!(out["icon"].is_null(), "an icon from another host isn't offered");
        assert!(out["installed"].is_null());
        assert!(out["preview"].is_null());
        assert!(trim_hit(&json!({ "projectId": "../x", "title": "A" }), "mod", &have).is_none());
        let gallery = "https://cdn.modrinth.com/data/HVnmMxH1/images/aa11.webp";
        let shader = json!({ "projectId": "HVnmMxH1", "title": "Complementary", "gallery": gallery });
        assert_eq!(trim_hit(&shader, "shader", &have).unwrap()["preview"], gallery, "a shader shows its preview");
        assert!(trim_hit(&shader, "mod", &have).unwrap()["preview"].is_null(), "a mod keeps its icon only");
        let elsewhere = json!({ "projectId": "HVnmMxH1", "title": "P", "gallery": "https://elsewhere.example/images/a.png" });
        assert!(trim_hit(&elsewhere, "resourcepack", &have).unwrap()["preview"].is_null(), "only the picture hosts");
        assert_eq!(art_size(gallery), PREVIEW_SIZE);
        assert_eq!(art_size("https://cdn.modrinth.com/data/HVnmMxH1/icon.webp"), (ART_SIZE, ART_SIZE));
    }

    #[test]
    fn file_names() {
        assert!(plain("Sodium 0.9.jar"));
        assert!(!plain("../flint.jar"));
        assert!(!plain(".flint-content.json"));
    }

    fn art_temp(name: &str) -> PathBuf {
        let nanos = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_nanos();
        std::env::temp_dir().join(format!("flint-library-art-{name}-{nanos}"))
    }

    fn png(n: usize) -> Vec<u8> {
        let mut bytes = b"\x89PNG\r\n\x1a\n".to_vec();
        bytes.extend_from_slice(format!("icon {n}").as_bytes());
        bytes
    }

    #[tokio::test(flavor = "multi_thread", worker_threads = 4)]
    async fn a_page_of_icons_comes_six_at_a_time_first_ones_first_and_stays_on_disk() {
        use std::sync::atomic::{AtomicUsize, Ordering};
        use std::sync::Arc;
        let dir = art_temp("page");
        let urls: Vec<String> = (0..24).map(|i| format!("https://cdn.modrinth.com/data/test-page-{i}/icon.png")).collect();
        let started = Arc::new(Mutex::new(Vec::new()));
        let (now, most) = (Arc::new(AtomicUsize::new(0)), Arc::new(AtomicUsize::new(0)));
        let fetch = {
            let (started, now, most) = (started.clone(), now.clone(), most.clone());
            move |url: String| {
                let (started, now, most) = (started.clone(), now.clone(), most.clone());
                async move {
                    let n = url.split("test-page-").nth(1).unwrap().split('/').next().unwrap().parse::<usize>().unwrap();
                    started.lock().unwrap().push(n);
                    most.fetch_max(now.fetch_add(1, Ordering::SeqCst) + 1, Ordering::SeqCst);
                    tokio::time::sleep(Duration::from_millis(60)).await;
                    now.fetch_sub(1, Ordering::SeqCst);
                    Ok(png(n))
                }
            }
        };
        let began = std::time::Instant::now();
        prefetch_with(dir.clone(), urls.clone(), fetch).await;
        let took = began.elapsed();
        let order = started.lock().unwrap().clone();
        assert_eq!(order.len(), 24, "every icon fetched once");
        assert_eq!(most.load(Ordering::SeqCst), ART_AT_ONCE, "six at a time, never more");
        let mut first: Vec<usize> = order[..ART_AT_ONCE].to_vec();
        first.sort_unstable();
        assert_eq!(first, (0..ART_AT_ONCE).collect::<Vec<_>>(), "the first screen's icons go first");
        assert!(took < Duration::from_millis(24 * 60), "fetched together, not one after another ({took:?})");
        // On disk: the next game (or this one, past the memory's room) has it without asking the picture host.
        kept().lock().unwrap().retain(|(u, _, _)| u != &urls[3]);
        let again = icon(Some(dir.clone()), urls[3].clone(), |_| async { Err::<Vec<u8>, String>("offline".into()) }).await;
        assert_eq!(again, Ok(("png", png(3))));
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), 24);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test(flavor = "multi_thread", worker_threads = 4)]
    async fn the_game_asking_for_an_icon_being_fetched_waits_for_it_instead_of_fetching_again() {
        use std::sync::atomic::{AtomicUsize, Ordering};
        use std::sync::Arc;
        let dir = art_temp("once");
        let url = "https://cdn.modrinth.com/data/test-once/icon.png".to_owned();
        let calls = Arc::new(AtomicUsize::new(0));
        let fetch = |calls: Arc<AtomicUsize>| {
            move |_: String| async move {
                calls.fetch_add(1, Ordering::SeqCst);
                tokio::time::sleep(Duration::from_millis(80)).await;
                Ok(png(7))
            }
        };
        let (a, b) = tokio::join!(icon(Some(dir.clone()), url.clone(), fetch(calls.clone())), icon(Some(dir.clone()), url.clone(), fetch(calls.clone())));
        assert_eq!(a, Ok(("png", png(7))));
        assert_eq!(b, a);
        assert_eq!(calls.load(Ordering::SeqCst), 1);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_disk_keeps_the_most_recently_used_icons() {
        let dir = art_temp("prune");
        let url = |i: usize| format!("https://cdn.modrinth.com/data/test-prune-{i}/icon.png");
        for i in 0..ART_ON_DISK {
            to_disk(&dir, &url(i), "png", &png(i));
            let used = std::time::UNIX_EPOCH + Duration::from_secs(1_700_000_000 + i as u64);
            std::fs::File::options().write(true).open(dir.join(disk_name(&url(i), "png"))).unwrap().set_modified(used).unwrap();
        }
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), ART_ON_DISK);
        to_disk(&dir, &url(ART_ON_DISK), "png", &png(ART_ON_DISK));
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), ART_ON_DISK_KEPT, "past the limit, the oldest go");
        assert_eq!(from_disk(&dir, &url(0)), None, "the least recently used went");
        assert_eq!(from_disk(&dir, &url(ART_ON_DISK - 1)), Some(("png", png(ART_ON_DISK - 1))));
        let newest = url(ART_ON_DISK);
        assert_eq!(from_disk(&dir, &newest), Some(("png", png(ART_ON_DISK))));
        std::fs::write(dir.join(disk_name(&newest, "png")), b"not a picture").unwrap();
        assert_eq!(from_disk(&dir, &newest), None, "a damaged file isn't served");
        let _ = std::fs::remove_dir_all(&dir);
    }

    /// Live (network): a real Modrinth search page's icons through the launcher's own fetch, one after another (as the game
    /// asked before) and then as a search's prefetch gets them: `cargo test -- --ignored live_library_icons --nocapture`.
    #[tokio::test(flavor = "multi_thread", worker_threads = 4)]
    #[ignore]
    async fn live_library_icons() {
        let page: Value = art_client().get("https://api.modrinth.com/v2/search?limit=24&query=&facets=%5B%5B%22project_type%3Amod%22%5D%5D").send().await.unwrap().json().await.unwrap();
        let urls: Vec<String> = page["hits"].as_array().unwrap().iter().filter_map(|h| h["icon_url"].as_str()).filter(|u| art_url(u)).map(str::to_owned).collect();
        let one_by_one = std::time::Instant::now();
        for url in &urls {
            download_art(url.clone()).await.ok();
        }
        let one_by_one = one_by_one.elapsed();
        let dir = art_temp("live");
        let together = std::time::Instant::now();
        prefetch_with(dir.clone(), urls.clone(), download_art).await;
        let together = together.elapsed();
        let cached = std::time::Instant::now();
        for url in &urls {
            kept().lock().unwrap().retain(|(u, _, _)| u != url);
            icon(Some(dir.clone()), url.clone(), |_| async { Err::<Vec<u8>, String>("offline".into()) }).await.ok();
        }
        let cached = cached.elapsed();
        let on_disk = std::fs::read_dir(&dir).map(|d| d.count()).unwrap_or(0);
        println!("{} icons: one by one {one_by_one:?}, six at a time {together:?}, from disk {cached:?} ({on_disk} on disk)", urls.len());
        let _ = std::fs::remove_dir_all(&dir);
        assert!(on_disk > 0);
    }
}
