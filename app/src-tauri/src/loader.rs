//! A Fabric profile's loader version: which versions it may use and the switch to one (Edit profile → Version, and
//! Repair, which uses the same switch).
//!
//! A version is allowed when Fabric's (or, for 1.8.9, Ornithe's) meta lists it for the profile's Minecraft version and
//! it satisfies what Flint's own runtime (its fabric.mod.json, read from the jar Flint ships) and every mod in the
//! profile ask of `fabricloader` (`depends`, and not `breaks`). The recommended one is the newest stable allowed one.

use crate::core::*;
use crate::data::{find_profile, update_profile, Profile};
use crate::fabricver;
use serde::Serialize;
use serde_json::{json, Value};
use tauri::{AppHandle, Manager, State};

/// Something a loader version must satisfy: who asks (a mod's name, or Flint Client), and its predicate.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Requirement {
    pub by: String,
    pub flint: bool,
    pub predicate: Value,
    /// A `breaks` entry: the loader must NOT match.
    pub breaks: bool,
}

/// The name Flint's runtime has in Fabric's messages.
pub const FLINT: &str = "Flint Client";

/// What Flint's runtime and the profile's mods ask of the loader.
pub fn requirements(state: &AppState, profile: &Profile) -> Vec<Requirement> {
    let flint = crate::runtime::requirement(state, profile, "fabricloader");
    let mods = crate::perfcore::scan_mods(&state.paths.profile_dir(&profile.id).join("mods"));
    requirements_from(flint, &mods)
}

pub fn requirements_from(flint: Option<Value>, mods: &[crate::perfcore::ModJar]) -> Vec<Requirement> {
    let mut out = Vec::new();
    if let Some(predicate) = flint {
        out.push(Requirement { by: FLINT.into(), flint: true, predicate, breaks: false });
    }
    for jar in mods.iter().filter(|m| m.file != crate::runtime::FILE_NAME) {
        if let Some(p) = jar.requires.get("fabricloader") {
            out.push(Requirement { by: jar.name.clone(), flint: false, predicate: p.clone(), breaks: false });
        }
        if let Some(p) = jar.breaks.get("fabricloader") {
            out.push(Requirement { by: jar.name.clone(), flint: false, predicate: p.clone(), breaks: true });
        }
    }
    out
}

/// Why a loader version doesn't do (the first requirement it fails, in plain words), or None when it does.
pub fn refusal(requirements: &[Requirement], version: &str) -> Option<String> {
    requirements.iter().find_map(|r| match fabricver::matches(&r.predicate, version) {
        Some(m) if m == r.breaks => Some(if r.breaks {
            format!("{} doesn't work with {}", r.by, fabricver::describe(&r.predicate))
        } else {
            format!("{} needs {}", r.by, fabricver::describe(&r.predicate))
        }),
        _ => None,
    })
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Choice {
    pub version: String,
    pub stable: bool,
    pub allowed: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub reason: Option<String>,
    pub recommended: bool,
    pub current: bool,
}

/// Every listed version (newest first, as the meta lists them) with whether it is allowed, and the recommended one marked.
pub fn choices(list: &[(String, bool)], requirements: &[Requirement], current: Option<&str>) -> Vec<Choice> {
    let mut out: Vec<Choice> = list
        .iter()
        .map(|(version, stable)| {
            let reason = refusal(requirements, version);
            Choice { version: version.clone(), stable: *stable, allowed: reason.is_none(), reason, recommended: false, current: current == Some(version.as_str()) }
        })
        .collect();
    if let Some(best) = out.iter().position(|c| c.allowed && c.stable).or_else(|| out.iter().position(|c| c.allowed)) {
        out[best].recommended = true;
    }
    out
}

/// The recommended version (see [choices]).
pub fn recommended(list: &[(String, bool)], requirements: &[Requirement]) -> Option<String> {
    choices(list, requirements, None).into_iter().find(|c| c.recommended).map(|c| c.version)
}

fn valid_text(version: &str) -> bool {
    !version.is_empty() && version.len() <= 64 && version.chars().all(|c| c.is_ascii_alphanumeric() || ".+-".contains(c))
}

#[tauri::command]
pub async fn profile_loader_versions(state: State<'_, AppState>, id: String) -> CmdResult<Value> {
    let profile = find_profile(&state, &id)?;
    if profile.loader != "fabric" {
        return Err("Only Fabric profiles have a loader version.".into());
    }
    let list = crate::game::loader_versions(&state, &profile.game_version).await?;
    let requirements = requirements(&state, &profile);
    // Edit profile shows the list for its "Flint in game" choice as it stands in the dialog, before Save: with Flint's
    // runtime asking too (On) and with only the profile's own mods asking (Launcher only).
    let mods = crate::perfcore::scan_mods(&state.paths.profile_dir(&profile.id).join("mods"));
    let flint_on = Profile { flint_in_game: None, ..profile.clone() };
    let with_flint = requirements_from(crate::runtime::requirement(&state, &flint_on, "fabricloader"), &mods);
    let without_flint = requirements_from(None, &mods);
    let current = profile.loader_version.as_deref();
    Ok(json!({
        "loader": crate::game::loader_source_name(&profile.game_version),
        "current": profile.loader_version,
        "versions": choices(&list, &requirements, current),
        "versionsFlintOn": choices(&list, &with_flint, current),
        "versionsFlintOff": choices(&list, &without_flint, current),
        "running": crate::game::is_running(&state, &id),
    }))
}

/// What a switch did: the version before (for Undo) and whether it applies on the next launch (the game is running).
#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Switched {
    pub previous: Option<String>,
    pub version: String,
    pub next_launch: bool,
}

/// Switches a Fabric profile to a loader version: checked against the meta and the requirements (unless `checked` is
/// false, as for Undo, which goes back to what the profile had), its loader profile fetched first (a failure leaves the
/// profile as it was), then the profile updated and its files installed. While the game runs, only the profile changes
/// and the next launch installs the rest.
pub async fn set_loader(app: &AppHandle, state: &AppState, id: &str, version: &str, checked: bool) -> CmdResult<Switched> {
    let profile = find_profile(state, id)?;
    if profile.loader != "fabric" {
        return Err("Only Fabric profiles have a loader version.".into());
    }
    if !valid_text(version) {
        return Err("Unexpected Fabric loader version".into());
    }
    if checked {
        let list = crate::game::loader_versions(state, &profile.game_version).await?;
        if !list.iter().any(|(v, _)| v == version) {
            return Err(format!("{} has no loader {version} for Minecraft {}.", crate::game::loader_source_name(&profile.game_version), profile.game_version));
        }
        if let Some(why) = refusal(&requirements(state, &profile), version) {
            return Err(format!("Fabric Loader {version} can't be used here: {why}."));
        }
    }
    crate::game::prepare_loader(state, &profile.game_version, version).await?;
    let previous = profile.loader_version.clone();
    update_profile(state, id, |p| p.loader_version = Some(version.to_owned())).await?;
    let next_launch = crate::game::is_running(state, id);
    if !next_launch && previous.as_deref() != Some(version) {
        crate::game::profile_install(app.clone(), app.state(), id.to_owned(), None).await?;
    }
    Ok(Switched { previous, version: version.to_owned(), next_launch })
}

#[tauri::command]
pub async fn profile_set_loader(app: AppHandle, state: State<'_, AppState>, id: String, version: String) -> CmdResult<Switched> {
    set_loader(&app, &state, &id, &version, true).await
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::perfcore::ModJar;

    fn jar(name: &str, depends: Value, breaks: Value) -> ModJar {
        ModJar {
            file: format!("{name}.jar"),
            id: name.to_lowercase(),
            name: name.into(),
            requires: depends.as_object().map(|o| o.iter().map(|(k, v)| (k.clone(), v.clone())).collect()).unwrap_or_default(),
            breaks: breaks.as_object().map(|o| o.iter().map(|(k, v)| (k.clone(), v.clone())).collect()).unwrap_or_default(),
            ..Default::default()
        }
    }

    /// Fabric's meta for 1.21.11 (newest first), as it answered on 2026-11-14, cut to the versions around Flint's minimum.
    fn meta() -> Vec<(String, bool)> {
        [("0.19.6-beta.1", false), ("0.19.5", true), ("0.19.4", true), ("0.19.3", true), ("0.19.2", true), ("0.18.4", true), ("0.16.14", true)]
            .iter()
            .map(|(v, s)| ((*v).to_owned(), *s))
            .collect()
    }

    #[test]
    fn hides_versions_older_than_flint_needs_and_recommends_the_newest_stable() {
        let reqs = requirements_from(Some(json!(">=0.19.5")), &[]);
        let list = choices(&meta(), &reqs, Some("0.19.2"));
        let c = |v: &str| list.iter().find(|c| c.version == v).unwrap().clone();
        assert!(!c("0.19.2").allowed && c("0.19.2").current);
        assert_eq!(c("0.19.2").reason.as_deref(), Some("Flint Client needs 0.19.5 or newer"));
        assert!(c("0.19.5").allowed && c("0.19.5").recommended, "the newest stable allowed one");
        assert!(c("0.19.6-beta.1").allowed && !c("0.19.6-beta.1").recommended, "a beta is never recommended over a stable");
        assert_eq!(recommended(&meta(), &reqs).as_deref(), Some("0.19.5"));
    }

    #[test]
    fn every_mods_depends_and_breaks_count() {
        let mods = [jar("Sodium", json!({"fabricloader": ">=0.16.0"}), json!({})), jar("OldMod", json!({}), json!({"fabricloader": ">=0.19.5"}))];
        let reqs = requirements_from(None, &mods);
        assert_eq!(refusal(&reqs, "0.16.14"), None);
        assert_eq!(refusal(&reqs, "0.19.5").as_deref(), Some("OldMod doesn't work with 0.19.5 or newer"));
        assert_eq!(recommended(&meta(), &reqs).as_deref(), Some("0.19.4"));
        assert_eq!(refusal(&reqs, "0.15.11").as_deref(), Some("Sodium needs 0.16.0 or newer"));
        // Nothing fits: no recommendation, never a guess.
        let none = requirements_from(Some(json!(">=0.20.1")), &[]);
        assert_eq!(recommended(&meta(), &none), None);
    }
}
