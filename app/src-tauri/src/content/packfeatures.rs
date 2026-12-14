//! "Resource pack features": an opt-in set per profile that lets resource packs made for OptiFine work on Fabric, installed
//! from Modrinth like the performance set and switched with one toggle in the profile (Workspace `PackFeatures`).
//!
//! The set, per Minecraft version (Modrinth builds checked 11-30; a mod with no build for the profile's version is left out,
//! the rest still go in):
//! - Continuity: connected textures (CTM), with Sodium's renderer API;
//! - Entity Texture Features + Entity Model Features: random/emissive entity textures (ETF) and custom entity models (CEM);
//!   EMF needs ETF; EMF has no 1.19 (1.19.0) build;
//! - animated textures (OptiFine `anim/`): "Animatica Refabricated" on 1.21.10+ and 26.x, the original Animatica up to 1.21.1;
//! - custom item textures (CIT): "CIT Resewn Continuation" on 1.21.10+ and 26.x, the original CIT Resewn up to 1.21.1.
//!
//! Off takes these mods out (whoever put them there); libraries other mods may use (Fabric API) stay. Mods change at the game's
//! next start, so not while the profile's game runs. 1.8.9 (Ornithe) has none of them.

use super::*;

/// The set on 1.21.10, 1.21.11 and 26.x (and later): Modrinth slug and why it's there.
const MODERN: [(&str, &str); 5] = [
    ("continuity", "Resource pack features: connected textures"),
    ("entitytexturefeatures", "Resource pack features: random and emissive entity textures"),
    ("entity-model-features", "Resource pack features: custom entity models"),
    ("animaticarefabricated", "Resource pack features: animated textures"),
    ("cit-resewn-continuation", "Resource pack features: custom item textures"),
];
/// The set up to 1.21.1 (1.19, 1.19.2, 1.21.1), where the original animated-texture and CIT mods have their builds.
const OLDER: [(&str, &str); 5] = [
    ("continuity", "Resource pack features: connected textures"),
    ("entitytexturefeatures", "Resource pack features: random and emissive entity textures"),
    ("entity-model-features", "Resource pack features: custom entity models"),
    ("animatica", "Resource pack features: animated textures"),
    ("cit-resewn", "Resource pack features: custom item textures"),
];
/// The mod ids their jars declare (fabric.mod.json, read from the real jars): what Off takes out.
const IDS: [&str; 5] = ["continuity", "entity_texture_features", "entity_model_features", "animatica", "citresewn"];
/// The job's title (Workspace `PackFeatures` watches for it).
pub const JOB_TITLE: &str = "Resource pack features";

/// Whether `game_version` uses `MODERN`: 1.21.10 and newer 1.21.x, and every 26.x or later version.
fn modern(game_version: &str) -> bool {
    let n: Vec<u32> = game_version.split('.').map_while(|p| p.parse().ok()).collect();
    match n.as_slice() {
        [1, 21, patch, ..] => *patch >= 10,
        [1, ..] => false,
        [major, ..] => *major >= 26,
        [] => false,
    }
}

/// The set for a Minecraft version (empty: none, 1.8.9).
fn set_for(game_version: &str) -> &'static [(&'static str, &'static str)] {
    if crate::ornithe::on_ornithe(game_version) {
        &[]
    } else if modern(game_version) {
        &MODERN
    } else {
        &OLDER
    }
}

/// Whether a profile can have the set: a Fabric profile whose version has it.
fn available(profile: &Profile) -> bool {
    takes_mods(profile) && profile.loader == "fabric" && !set_for(&profile.game_version).is_empty()
}

/// Whether the set is on: its connected-textures mod and its entity textures mod are in the mods folder (turned on).
fn on(mods: &[crate::perfcore::ModJar]) -> bool {
    let ids: HashSet<&str> = mods.iter().flat_map(crate::perfcore::ModJar::ids).collect();
    ids.contains("continuity") && ids.contains("entity_texture_features")
}

/// The profile's Resource pack features: `{ available, on }`.
#[tauri::command]
pub async fn pack_features(app: AppHandle, profile_id: String) -> CmdResult<Value> {
    crate::data::blocking(&app, move |state| {
        let profile = find_profile(state, &profile_id)?;
        if !available(&profile) {
            return Ok(json!({ "available": false, "on": false }));
        }
        let mods = crate::perfcore::scan_mods(&state.paths.profile_dir(&profile_id).join("mods"));
        Ok(json!({ "available": true, "on": on(&mods) }))
    })
    .await?
}

/// Turns Resource pack features on (installs the version's set with what it needs, as a job whose id is returned) or off (takes
/// the set's mods out). Not while the profile's game runs.
#[tauri::command]
pub async fn set_pack_features(app: AppHandle, state: State<'_, AppState>, profile_id: String, on: bool) -> CmdResult<Option<String>> {
    let profile = find_profile(&state, &profile_id)?;
    if !available(&profile) {
        return Err("Resource pack features are for Fabric profiles on Minecraft 1.19 and newer.".into());
    }
    if livepacks::running(&state, &profile_id) {
        return Err("Close the game first: Resource pack features change the game's mods.".into());
    }
    let mods_dir = state.paths.profile_dir(&profile_id).join("mods");
    let jars = crate::perfcore::scan_mods(&mods_dir);
    if !on {
        let _guard = state.file_lock.lock().await;
        let items: Vec<ContentRef> = jars
            .iter()
            .filter(|j| j.ids().any(|id| IDS.contains(&id)))
            .map(|j| ContentRef { kind: "mod".into(), file_name: j.file.clone(), world: None })
            .collect();
        remove_items(&state, &profile_id, &items)?;
        return Ok(None);
    }
    let present: HashSet<&str> = jars.iter().flat_map(crate::perfcore::ModJar::ids).collect();
    let wanted: Vec<&(&str, &str)> = set_for(&profile.game_version).iter().filter(|(slug, _)| !present.contains(id_of(slug))).collect();
    let projects = futures_util::future::join_all(wanted.iter().map(|(slug, _)| project(&state, slug))).await;
    let mut roots = Vec::new();
    for ((_, reason), found) in wanted.into_iter().zip(projects) {
        // A project Modrinth can't give right now is left out; the others still go in.
        if let Ok(p) = found {
            roots.push(Pending { project: p, kind: "mod".into(), version_id: None, source: "flint".into(), reason: Some(reason.to_string()), required: false, required_by: None });
        }
    }
    if roots.is_empty() {
        return Ok(None);
    }
    let plan = resolve(&state, &profile, Some(&profile_id), roots).await?;
    let all = plan["items"].as_array().map(Vec::as_slice).unwrap_or_default();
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
    if !items.iter().any(|i| i.source == "flint") {
        return Err(format!("Modrinth has no build of the resource pack feature mods for Minecraft {} right now.", profile.game_version));
    }
    let (id, _) = state.jobs.create(&app, "install", Some(&profile.id), JOB_TITLE, items.len());
    jobs::spawn(&app, id.clone(), move |app, job| async move {
        let state = app.state::<AppState>();
        install_batch(&app, &state, &job, &profile_id, items, None, false).await
    });
    Ok(Some(id))
}

/// The mod id a set slug's jar declares.
fn id_of(slug: &str) -> &'static str {
    match slug {
        "continuity" => "continuity",
        "entitytexturefeatures" => "entity_texture_features",
        "entity-model-features" => "entity_model_features",
        "animaticarefabricated" | "animatica" => "animatica",
        _ => "citresewn",
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_set_follows_the_version() {
        for v in ["26.4", "26.3", "26.2", "26.1.2", "26.1", "1.21.11", "1.21.10", "27.1"] {
            assert_eq!(set_for(v), &MODERN, "{v}");
        }
        for v in ["1.21.1", "1.19.2", "1.19"] {
            assert_eq!(set_for(v), &OLDER, "{v}");
        }
        assert!(set_for("1.8.9").is_empty());
    }

    #[test]
    fn every_slug_maps_to_the_id_its_jar_declares() {
        for (slug, _) in MODERN.iter().chain(OLDER.iter()) {
            assert!(IDS.contains(&id_of(slug)), "{slug}");
        }
        assert_eq!(id_of("cit-resewn-continuation"), "citresewn");
        assert_eq!(id_of("cit-resewn"), "citresewn");
        assert_eq!(id_of("animaticarefabricated"), "animatica");
    }

    #[test]
    fn on_means_connected_textures_and_entity_textures_are_in() {
        let jar = |id: &str| crate::perfcore::ModJar { file: format!("{id}.jar"), id: id.into(), name: id.into(), ..Default::default() };
        assert!(on(&[jar("continuity"), jar("entity_texture_features"), jar("sodium")]));
        assert!(!on(&[jar("continuity")]));
        assert!(!on(&[jar("entity_texture_features"), jar("entity_model_features")]));
    }
}
