//! Hosting a world for friends (1.0.9): the real e4mc mod, put into the profile from Modrinth by the in-game Library when
//! the player hosts (game link `hostSetup`, then `libraryInstall` and `libraryRestart`), and invites through Friends chat
//! (`invite.rs`). No backend of Flint's own.
//!
//! - Which e4mc: [`E4MC`] (Fabric, needs Fabric API) on every version but 1.8.9, where it is [`E4MC_RETRO`] (Ornithe,
//!   needs OSL). The Library's resolver picks the build for the profile's Minecraft version, as for any mod.
//! - Hash pins ([`PINS`]): the e4mc builds Flint was tested with, by Modrinth version id, with their file's SHA-512 as
//!   Flint saw it. A pinned build is downloaded against the pin (`content.rs` `stage_item` asks [`pinned`]); Modrinth
//!   naming another hash or file for it stops the install. A build not in the table (a newer one, or the first for a new
//!   Minecraft version such as 26.4) is taken with Modrinth's own SHA-512, as every Library mod is, and logged, so a new
//!   version works without a Flint update.
//! - Every file hosting setup adds (e4mc, Fabric API, OSL) is logged as `[flint] hosting: added …`.
use crate::core::{AppState, CmdResult};
use crate::jobs::Expected;
use serde_json::{json, Value};

/// e4mc on Modrinth (Fabric and Quilt; requires Fabric API).
pub const E4MC: &str = "qANg5Jrr";
/// e4mc Retro on Modrinth (Ornithe, Minecraft 1.8.x; requires OSL).
pub const E4MC_RETRO: &str = "L6TtRc14";
/// Fabric API, which e4mc requires.
pub const FABRIC_API: &str = "P7dR8mSH";
/// Ornithe Standard Libraries, which e4mc Retro requires.
pub const OSL: &str = "EHGtwpJv";

/// An e4mc build Flint pinned: its Modrinth version id, project, primary file and that file's SHA-512.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Pin {
    pub version_id: &'static str,
    pub project: &'static str,
    pub file: &'static str,
    pub sha512: &'static str,
}

/// The e4mc builds Flint 1.0.9 was made with (from `api.modrinth.com/v2/version/<id>`, 12-20).
pub const PINS: [Pin; 3] = [
    // e4mc 6.2.3 for Fabric, Minecraft 1.18 to 1.21.11.
    Pin {
        version_id: "8wsUJ306",
        project: E4MC,
        file: "e4mc-fabric-6.2.3.jar",
        sha512: "de52773df77c5653500b139781173386e4e779bcfae79a91c93e4c3cd31ba412c3b1110360701efa6433733a6f6cf7738c11cbdafc88fccad786ef7412eabf1a",
    },
    // e4mc 6.2.3 "modern" for Fabric, Minecraft 26.1 to 26.3.
    Pin {
        version_id: "RNDvrMAd",
        project: E4MC,
        file: "e4mc-fabric-6.2.3-modern.jar",
        sha512: "4e5dac0458cd533346d7a9572582a19f2f775371027ff0bfe445e025c2fa16ce22d9da924e73f64806373f82257e32b0e264cb0c29feaaa40fb03b6ff2cae8c9",
    },
    // e4mc Retro 1.0.2 for Ornithe, Minecraft 1.8 to 1.8.9.
    Pin {
        version_id: "7MtEHjdA",
        project: E4MC_RETRO,
        file: "e4mc-retro_ornithe-1.0.2+1.8.x.jar",
        sha512: "cf5f47d4c7c2ef9dcf2f0c141f2ad3b0c60fc3d0d54a3f951623e377ff33506e2e6281f9dfdd6ec891502840049a3a1d09191d018ec74a1238c629a6f6e44d86",
    },
];

/// The e4mc project for a profile on Minecraft `game_version`.
pub fn project_for(game_version: &str) -> &'static str {
    if crate::ornithe::on_ornithe(game_version) {
        E4MC_RETRO
    } else {
        E4MC
    }
}

/// Whether a Modrinth project is e4mc (either one).
pub fn is_e4mc(project_id: &str) -> bool {
    project_id == E4MC || project_id == E4MC_RETRO
}

/// Whether `version_id` is a pinned build.
pub fn is_pinned(version_id: &str) -> bool {
    PINS.iter().any(|p| p.version_id == version_id)
}

/// The SHA-512 a download of `project_id`'s build `version_id` (its file `file_name`, Modrinth saying `modrinth`) is
/// checked against: the pin for a pinned e4mc build (refused when Modrinth names another file or hash for it), Modrinth's
/// own for an e4mc build not pinned (logged), and None for anything that isn't e4mc (checked as before).
pub fn pin_for(project_id: &str, version_id: &str, file_name: &str, modrinth: Option<&str>) -> CmdResult<Option<&'static str>> {
    if !is_e4mc(project_id) {
        return Ok(None);
    }
    match PINS.iter().find(|p| p.version_id == version_id) {
        Some(pin) if pin.project == project_id && pin.file == file_name && modrinth.is_some_and(|h| h.eq_ignore_ascii_case(pin.sha512)) => Ok(Some(pin.sha512)),
        Some(pin) => {
            eprintln!("[flint] hosting: e4mc {version_id} on Modrinth no longer matches its pin ({} expected); not installed", pin.file);
            Err("e4mc's file on Modrinth isn't the one Flint checked, so Flint won't install it. Try again later, or update Flint.".into())
        }
        None => {
            eprintln!("[flint] hosting: e4mc {version_id} isn't pinned; using Modrinth's hash");
            Ok(None)
        }
    }
}

/// The check for one Library download (`content.rs` `stage_item`): a pinned e4mc build is checked against its pin, anything
/// else as Modrinth (or CurseForge) says.
pub fn pinned<'a>(project_id: &str, version_id: &str, file_name: &str, expected: Expected<'a>) -> CmdResult<Expected<'a>> {
    let modrinth = match &expected {
        Expected::Sha512(hash) => Some(*hash),
        _ => None,
    };
    Ok(match pin_for(project_id, version_id, file_name, modrinth)? {
        Some(pin) => Expected::Sha512(pin),
        None => expected,
    })
}

/// Logs what an in-game Library install of e4mc (`id`) put in: e4mc and what it needed (Fabric API, OSL). `files` as
/// `install_batch_as` answers them.
pub fn note_added(id: &str, files: &[Value]) {
    if !is_e4mc(id) {
        return;
    }
    for file in files {
        let (title, name) = (file["title"].as_str().unwrap_or_default(), file["fileName"].as_str().unwrap_or_default());
        let what = match file["projectId"].as_str().unwrap_or_default() {
            E4MC | E4MC_RETRO => "e4mc",
            FABRIC_API => "Fabric API",
            OSL => "OSL",
            _ => "a library it needs",
        };
        eprintln!("[flint] hosting: added {what}: {title} ({name})");
    }
}

/// Whether e4mc can go into the game's profile (game link `hostSetup`): `{"available", "installed", "project",
/// "versionId", "version", "pinned", "needs": [titles], "fileName", "reason"}`. `available` false says why in `reason`
/// (no build for this Minecraft version, a profile without Fabric, Modrinth not answering); `installed` true: it is in the
/// profile already (`fileName`), nothing to install. `needs`: the libraries an install adds with it (Fabric API, OSL).
pub async fn setup(state: &AppState, profile_id: &str) -> CmdResult<Value> {
    let profile = crate::data::find_profile(state, profile_id)?;
    let project = project_for(&profile.game_version);
    // e4mc Retro (1.0.1, 1.0.2) is built against Ornithe's first-generation names; Flint's 1.8.9 runs the second generation,
    // where its hooks find nothing (QA 12-20: its session never starts). Hosting on 1.8.9 stays on the home network until a
    // build for the current Ornithe exists.
    if crate::ornithe::on_ornithe(&profile.game_version) {
        return Ok(json!({ "available": false, "installed": false, "project": project, "versionId": null, "version": null, "pinned": false, "needs": [], "fileName": null, "reason": "Internet hosting isn't available on Minecraft 1.8.9 yet." }));
    }
    let installed = |file: Option<String>| json!({ "available": true, "installed": true, "project": project, "versionId": null, "version": null, "pinned": false, "needs": [], "fileName": file, "reason": null });
    if let Some(file) = crate::content::ingame::has_project(state, profile_id, "mod", project)? {
        return Ok(installed(Some(file)));
    }
    match crate::content::ingame::planned(state, profile_id, "mod", project).await {
        Ok((_, items, parts, _)) => {
            let version_id = items.iter().find(|i| i.source == "user").map(|i| i.version_id.clone());
            let version = parts.iter().find(|p| p["root"] == true).map(|p| p["version"].clone()).unwrap_or(Value::Null);
            let needs: Vec<Value> = parts.iter().filter(|p| p["root"] != true).map(|p| p["title"].clone()).collect();
            let pinned = version_id.as_deref().is_some_and(is_pinned);
            Ok(json!({ "available": true, "installed": false, "project": project, "versionId": version_id, "version": version, "pinned": pinned, "needs": needs, "fileName": null, "reason": null }))
        }
        Err(reason) if reason.ends_with("is already in this profile.") => Ok(installed(None)),
        Err(reason) => Ok(json!({ "available": false, "installed": false, "project": project, "versionId": null, "version": null, "pinned": false, "needs": [], "fileName": null, "reason": reason })),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pinned_e4mc_builds_are_checked_against_their_pin() {
        for pin in PINS {
            assert_eq!(pin_for(pin.project, pin.version_id, pin.file, Some(pin.sha512)), Ok(Some(pin.sha512)));
            assert_eq!(pin_for(pin.project, pin.version_id, pin.file, Some(&pin.sha512.to_uppercase())), Ok(Some(pin.sha512)), "hex in either case");
            assert!(pin_for(pin.project, pin.version_id, pin.file, Some(&"0".repeat(128))).is_err(), "another hash on Modrinth: refused");
            assert!(pin_for(pin.project, pin.version_id, "e4mc-evil.jar", Some(pin.sha512)).is_err(), "another file: refused");
            assert!(pin_for(pin.project, pin.version_id, pin.file, None).is_err(), "no hash: refused");
            assert_eq!(pin.sha512.len(), 128);
            assert!(pin.sha512.bytes().all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f')));
        }
        let wrong_project = PINS[2];
        assert!(pin_for(E4MC, wrong_project.version_id, wrong_project.file, Some(wrong_project.sha512)).is_err(), "a pin is its own project's");
    }

    #[test]
    fn a_build_not_pinned_uses_modrinth_s_hash_and_other_mods_are_untouched() {
        // A future e4mc build (26.4's first): Modrinth's own hash, so a new version needs no Flint update.
        assert_eq!(pin_for(E4MC, "Fut264xx", "e4mc-fabric-6.3.0-modern.jar", Some("ab")), Ok(None));
        assert_eq!(pin_for(E4MC_RETRO, "Retro103", "e4mc-retro_ornithe-1.0.3+1.8.x.jar", Some("ab")), Ok(None));
        // Not e4mc: never looked at, even with a pinned version id.
        assert_eq!(pin_for(FABRIC_API, "8wsUJ306", "fabric-api.jar", Some("ab")), Ok(None));
        assert_eq!(pin_for("cf:12345", "cf:678", "e4mc.jar", None), Ok(None));
        match pinned(E4MC, "RNDvrMAd", "e4mc-fabric-6.2.3-modern.jar", Expected::Sha512(PINS[1].sha512)).unwrap() {
            Expected::Sha512(hash) => assert_eq!(hash, PINS[1].sha512),
            _ => panic!("a pinned build is checked by SHA-512"),
        }
        match pinned(FABRIC_API, "x", "fabric-api.jar", Expected::Sha512("cafe")).unwrap() {
            Expected::Sha512(hash) => assert_eq!(hash, "cafe"),
            _ => panic!("other mods keep their own check"),
        }
        assert!(pinned(E4MC, "8wsUJ306", "e4mc-fabric-6.2.3.jar", Expected::Sha1("abc")).is_err(), "a pinned build from elsewhere isn't it");
    }

    #[test]
    fn minecraft_1_8_9_hosts_with_e4mc_retro_and_every_other_version_with_e4mc() {
        assert_eq!(project_for("1.8.9"), E4MC_RETRO);
        for version in ["26.4", "26.3", "26.2", "26.1.2", "1.21.11", "1.21.10", "1.21.1", "1.19.4"] {
            assert_eq!(project_for(version), E4MC, "{version}");
        }
        assert!(is_e4mc(E4MC) && is_e4mc(E4MC_RETRO) && !is_e4mc(FABRIC_API) && !is_e4mc(OSL));
        assert!(is_pinned("8wsUJ306") && is_pinned("RNDvrMAd") && is_pinned("7MtEHjdA") && !is_pinned("Fut264xx"));
    }
}
