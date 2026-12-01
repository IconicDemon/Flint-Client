//! The launcher → game Store handoff (docs/STORE-INTEGRATION.md): a small file, `.flint-store.json`, in the profile folder
//! (the game directory) that says which Flint Store the launcher uses and when the player last changed what they wear
//! through the launcher. The game reads it to fetch **public** equipped cosmetics from that Store
//! (`/api/v1/players/cosmetics/?uuids=`) and to refetch its own after a change. It carries no token, no account and
//! nothing private: the game never needs the Store session.
//!
//! Like Flint's other per-machine files in a profile (`.flint-identified.json`), a dot file at the top of the folder is never
//! exported in a `.flintpack`, copied by Auto Sync or duplicated with a profile.
use super::{now_millis, CONTRACT_VERSION};
use crate::core::*;
use serde::Serialize;
use std::sync::atomic::Ordering;

pub const FILE: &str = ".flint-store.json";
/// The version of this file's layout. A game that doesn't know it ignores the file.
pub const SCHEMA: u32 = 1;

#[derive(Serialize, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Handoff {
    pub schema: u32,
    /// The Store launcher API version the launcher speaks (`/api/v1/`).
    pub contract_version: u32,
    /// The Store's origin, without a trailing slash: `https://store.flintclient.com`.
    pub store_base_url: String,
    /// The public lookup the game uses: `<storeBaseUrl>/api/v1/players/cosmetics/`.
    pub public_cosmetics_url: String,
    /// When the player last changed what they wear through this launcher (ms since the epoch), 0 if not since it started.
    /// A game that sees it change refetches its own player's cosmetics.
    pub equip_revision: u64,
    /// Flint's shared cache of verified cosmetic files (`<data>/cache/assets`, [`super::asset_cache`]): the game reads and keeps
    /// files there, so nothing is downloaded once per profile. Left out when the folder isn't an absolute path.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub asset_cache_dir: Option<String>,
    /// A wear the launcher is asking the Store for right now: the game shows it on that player at once (an optimistic
    /// pick), until the file says otherwise. Cleared when the Store answers (the revision then moves, so the game looks
    /// again: what the Store refused goes back). Absent while nothing is on its way; older games ignore it.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub wearing: Option<Wearing>,
}

/// A wear on its way to the Store, as [`Handoff::wearing`] names it.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Wearing {
    /// The player's Minecraft UUID, without dashes (as the game's own profile id prints it, lower case).
    pub uuid: String,
    pub slot: String,
    /// The cosmetic put on, or none to take the slot's off.
    pub cosmetic_id: Option<String>,
}

pub fn handoff(state: &AppState) -> Handoff {
    let base = state.store.endpoints.store_base();
    Handoff {
        schema: SCHEMA,
        contract_version: CONTRACT_VERSION,
        public_cosmetics_url: format!("{base}/api/v1/players/cosmetics/"),
        store_base_url: base,
        equip_revision: state.store.equip_revision.load(Ordering::SeqCst),
        asset_cache_dir: Some(super::asset_cache::dir(state)).filter(|d| d.is_absolute()).and_then(|d| d.to_str().map(str::to_owned)),
        wearing: state.store.wearing.lock().unwrap().clone(),
    }
}

/// Writes the handoff into a profile's folder (at launch). A failure never stops the game: it then uses its built-in Store.
pub fn write(state: &AppState, profile_id: &str) -> CmdResult<()> {
    let bytes = serde_json::to_vec_pretty(&handoff(state)).map_err(|e| e.to_string())?;
    write_atomic(&state.paths.profile_dir(profile_id).join(FILE), &bytes)
}

/// A wear is on its way to the Store (`Some`), or its answer came (`None`): every running game is told at once, so the
/// player sees it in game without waiting for the Store.
pub fn wearing(state: &AppState, wear: Option<Wearing>) {
    *state.store.wearing.lock().unwrap() = wear;
    equip_changed(state);
}

/// The Store answered `wear`: it stops being shown as on its way, unless a newer wear (another slot of an outfit worn at
/// once) took its place, which stays until its own answer. The revision moves either way, so games look again.
pub fn wear_answered(state: &AppState, wear: &Wearing) {
    {
        let mut current = state.store.wearing.lock().unwrap();
        if current.as_ref() == Some(wear) {
            *current = None;
        }
    }
    equip_changed(state);
}

/// The player changed what they wear: newer revision, rewritten for every game Flint started that is still running.
pub fn equip_changed(state: &AppState) {
    let previous = state.store.equip_revision.load(Ordering::SeqCst);
    state.store.equip_revision.store(now_millis().max(previous + 1), Ordering::SeqCst);
    let running: Vec<String> = state.running.lock().unwrap().keys().cloned().collect();
    for id in running {
        if let Err(error) = write(state, &id) {
            eprintln!("[flint] couldn't tell a running game about a Store change: {error}");
        }
    }
}
