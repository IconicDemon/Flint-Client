//! A profile's screenshots for the Screenshots tab: the list (newest first), a small picture of each, and opening one in the
//! system's viewer or showing it in its folder. Read-only: Flint never changes or deletes a screenshot.
//!
//! Also the screenshots other launchers keep (owner 12-20: "all the screenshots from the other clients"), found in their
//! usual folders ([`discover`], the same places the game's Screenshots screen looks). The page only ever learns a folder's
//! path and how many pictures it holds, never which app it belongs to (lead 12-20: Flint names no other client): the
//! player picks the folders to show by path. Those are only ever read: view, open, show in folder, or copy into this
//! profile's own screenshots folder. Every path the page sends back is checked to be a picture directly inside one of the
//! folders found ([`checked`]).

use crate::core::*;
use base64::engine::general_purpose::STANDARD;
use base64::Engine;
use serde_json::{json, Value};
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use tauri::AppHandle;

/// The most screenshots listed; a folder with more shows its newest.
const MAX_LISTED: usize = 500;
/// Pictures are this wide (twice what the tab shows, for sharp high-DPI screens).
const THUMB_WIDTH: u32 = 320;
/// A screenshot larger than this isn't decoded for a picture (an 8K capture is about 60 MB).
const MAX_DECODE_BYTES: u64 = 64 * 1024 * 1024;
/// Pictures kept for this run, so going back to the tab is instant.
const CACHE_ENTRIES: usize = 300;

fn is_picture(name: &str) -> bool {
    let lower = name.to_ascii_lowercase();
    !lower.starts_with('.') && (lower.ends_with(".png") || lower.ends_with(".jpg") || lower.ends_with(".jpeg"))
}

/// When a screenshot was taken, from Minecraft's file name (`2026-12-20_16.40.05.png`, also with a `_2` after it), as a
/// local date and time without a zone (`2026-12-20T16:40:05`, which the page reads as its own local time); None for other
/// names, which then go by the file's modified time.
fn taken_from_name(name: &str) -> Option<String> {
    let b = name.as_bytes();
    if b.len() < 19 {
        return None;
    }
    let digits = |r: std::ops::Range<usize>| -> Option<u32> {
        let part = name.get(r)?;
        part.bytes().all(|c| c.is_ascii_digit()).then(|| part.parse().ok()).flatten()
    };
    let sep = [(4, b'-'), (7, b'-'), (10, b'_'), (13, b'.'), (16, b'.')];
    if sep.iter().any(|&(i, c)| b[i] != c) {
        return None;
    }
    let (y, mo, d, h, mi, se) = (digits(0..4)?, digits(5..7)?, digits(8..10)?, digits(11..13)?, digits(14..16)?, digits(17..19)?);
    let ok = (1970..=9999).contains(&y) && (1..=12).contains(&mo) && (1..=31).contains(&d) && h < 24 && mi < 60 && se < 60;
    ok.then(|| format!("{y:04}-{mo:02}-{d:02}T{h:02}:{mi:02}:{se:02}"))
}

/// The screenshots in `dir` as `{ name, size, modified, taken }`, newest first (`taken`: see [`taken_from_name`], null when
/// the name doesn't say).
fn list_in(dir: &Path) -> Vec<Value> {
    list_counted(dir).0
}

/// [`list_in`] and how many pictures the folder holds (more than are listed when it has over `MAX_LISTED`).
fn list_counted(dir: &Path) -> (Vec<Value>, usize) {
    let Ok(entries) = std::fs::read_dir(dir) else { return (Vec::new(), 0) };
    let mut shots: Vec<(u64, String, u64)> = entries
        .flatten()
        .filter_map(|e| {
            let name = e.file_name().into_string().ok().filter(|n| is_picture(n))?;
            let meta = e.metadata().ok().filter(|m| m.is_file())?;
            let modified = meta.modified().ok()?.duration_since(std::time::UNIX_EPOCH).ok()?.as_secs();
            Some((modified, name, meta.len()))
        })
        .collect();
    shots.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| b.1.cmp(&a.1)));
    let total = shots.len();
    shots.truncate(MAX_LISTED);
    let listed = shots.into_iter().map(|(modified, name, size)| json!({ "taken": taken_from_name(&name), "name": name, "size": size, "modified": modified })).collect();
    (listed, total)
}

/// How deep the launcher folders that nest their profiles are searched for a `screenshots` folder.
const DEEP: usize = 4;
/// The most folders looked into while finding the sources (a huge client folder can't slow the tab down).
const SCAN_BUDGET: usize = 2000;
/// The most screenshots listed from other apps, all sources together.
const MAX_OTHERS: usize = 2000;

/// A real folder: not a link (another app's folder may link anywhere).
fn real_dir(path: &Path) -> bool {
    std::fs::symlink_metadata(path).map(|m| m.file_type().is_dir()).unwrap_or(false)
}

/// The real folders directly in `dir`, by name.
fn subdirs(dir: &Path, budget: &mut usize) -> Vec<PathBuf> {
    if !real_dir(dir) {
        return Vec::new();
    }
    let Ok(entries) = std::fs::read_dir(dir) else { return Vec::new() };
    let mut out: Vec<PathBuf> = Vec::new();
    for entry in entries.flatten() {
        if *budget == 0 {
            break;
        }
        *budget -= 1;
        if entry.file_type().is_ok_and(|t| t.is_dir()) {
            out.push(entry.path());
        }
    }
    out.sort();
    out
}

/// Every folder named `screenshots` at most `depth` levels under `root` (not looking inside one it found).
fn named_within(root: &Path, depth: usize, budget: &mut usize, out: &mut Vec<PathBuf>) {
    for child in subdirs(root, budget) {
        if child.file_name().is_some_and(|n| n == "screenshots") {
            out.push(child);
        } else if depth > 1 {
            named_within(&child, depth - 1, budget, out);
        }
    }
}

/// The other launchers' screenshots folders under `home` and `app_data` (%APPDATA% on Windows, Application Support on
/// macOS, the home folder on Linux) that exist and hold a picture, in a fixed order (Minecraft's own folder first). Only
/// folder paths: which app a folder belongs to is never part of the answer. Only reads folder listings.
pub fn discover(home: &Path, app_data: &Path) -> Vec<PathBuf> {
    discover_in(home, app_data, &extra_data_roots(home))
}

/// Linux: where per-instance launchers keep their data besides the home folder: `$XDG_DATA_HOME` (else ~/.local/share),
/// then the Flatpak builds' own data folders. Nothing extra elsewhere.
fn extra_data_roots(home: &Path) -> Vec<PathBuf> {
    if !cfg!(any(target_os = "linux", target_os = "freebsd", target_os = "openbsd", target_os = "netbsd")) {
        return Vec::new();
    }
    let xdg = std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).filter(|p| p.is_absolute()).unwrap_or_else(|| home.join(".local").join("share"));
    linux_data_roots(home, &xdg)
}

/// The Linux data roots for `home` and an XDG data folder (see [`extra_data_roots`]).
fn linux_data_roots(home: &Path, xdg_data: &Path) -> Vec<PathBuf> {
    let flatpak = home.join(".var").join("app");
    vec![xdg_data.to_path_buf(), flatpak.join("com.modrinth.ModrinthApp").join("data"), flatpak.join("org.prismlauncher.PrismLauncher").join("data")]
}

/// [`discover`] with `data_roots`: further folders (after `app_data`) where launchers with one folder per profile or
/// instance may keep them.
fn discover_in(home: &Path, app_data: &Path, data_roots: &[PathBuf]) -> Vec<PathBuf> {
    let mut budget = SCAN_BUDGET;
    let mc = app_data.join(".minecraft");
    let mut dirs: Vec<PathBuf> = vec![mc.join("screenshots")];
    // macOS: Minecraft's own folder is Application Support/minecraft, with no dot. Not where the app-data folder is the home
    // folder (Linux), where a folder named "minecraft" isn't Minecraft's.
    if app_data != home {
        dirs.push(app_data.join("minecraft").join("screenshots"));
    }
    // Launchers that keep their screenshots in a folder of their own inside the game folder or the app-data folder.
    named_within(&home.join(".lunarclient"), DEEP, &mut budget, &mut dirs);
    dirs.extend([mc.join("Badlion Client").join("screenshots"), app_data.join("Badlion Client").join("screenshots")]);
    named_within(&app_data.join(".feather"), DEEP, &mut budget, &mut dirs);
    // Launchers with one folder per profile or instance, in the app-data folder and then each further data root.
    let roots: Vec<&Path> = std::iter::once(app_data).chain(data_roots.iter().map(PathBuf::as_path)).collect();
    for root in &roots {
        for base in ["ModrinthApp", "com.modrinth.theseus"] {
            dirs.extend(subdirs(&root.join(base).join("profiles"), &mut budget).into_iter().map(|p| p.join("screenshots")));
        }
    }
    for root in &roots {
        for instance in subdirs(&root.join("PrismLauncher").join("instances"), &mut budget) {
            dirs.extend([instance.join(".minecraft").join("screenshots"), instance.join("minecraft").join("screenshots")]);
        }
    }
    // CurseForge: ~/curseforge on Windows and Linux, ~/Documents/curseforge on macOS.
    for base in [home.join("curseforge"), home.join("Documents").join("curseforge")] {
        dirs.extend(subdirs(&base.join("minecraft").join("Instances"), &mut budget).into_iter().map(|p| p.join("screenshots")));
    }
    let mut seen = std::collections::HashSet::new();
    dirs.retain(|d| real_dir(d) && seen.insert(d.clone()) && holds_picture(d));
    dirs
}

/// Whether a folder has at least one picture in it.
fn holds_picture(dir: &Path) -> bool {
    std::fs::read_dir(dir).is_ok_and(|entries| {
        entries.flatten().take(5000).any(|e| e.file_name().to_str().is_some_and(is_picture) && e.file_type().is_ok_and(|t| t.is_file()))
    })
}

/// The home folder and the folder other launchers keep their data in (see [`discover`]).
fn roots() -> Option<(PathBuf, PathBuf)> {
    let home = dirs::home_dir()?;
    #[cfg(target_os = "windows")]
    let app_data = std::env::var_os("APPDATA").map(PathBuf::from).or_else(dirs::data_dir)?;
    #[cfg(target_os = "macos")]
    let app_data = dirs::data_dir()?;
    #[cfg(not(any(target_os = "windows", target_os = "macos")))]
    let app_data = home.clone();
    Some((home, app_data))
}

/// The folders found the last time the tab listed the other apps' screenshots.
fn found_dirs() -> &'static Mutex<Vec<PathBuf>> {
    static FOUND: std::sync::OnceLock<Mutex<Vec<PathBuf>>> = std::sync::OnceLock::new();
    FOUND.get_or_init(|| Mutex::new(Vec::new()))
}

/// The other launchers' screenshots: `{ folders: [{ path, count }], shots: [{ folder, path, name, size, modified, taken }] }`
/// (newest first per folder; `folder` is the path of the folder it is in), and the folders found.
fn list_others(home: &Path, app_data: &Path) -> (Value, Vec<PathBuf>) {
    let mut shots = Vec::new();
    let mut folders = Vec::new();
    let dirs = discover(home, app_data);
    for dir in &dirs {
        let folder = dir.display().to_string();
        let (listed, count) = list_counted(dir);
        for mut shot in listed {
            if shots.len() >= MAX_OTHERS {
                break;
            }
            let name = shot["name"].as_str().unwrap_or_default().to_owned();
            shot["folder"] = json!(folder);
            shot["path"] = json!(dir.join(&name).display().to_string());
            shots.push(shot);
        }
        folders.push(json!({ "path": folder, "count": count }));
    }
    (json!({ "folders": folders, "shots": shots }), dirs)
}

/// A path the page sent back: a picture file directly in one of `dirs` (the folders found), never anything else.
fn checked(path: &str, dirs: &[PathBuf]) -> CmdResult<PathBuf> {
    let path = PathBuf::from(path);
    let name = path.file_name().and_then(|n| n.to_str()).ok_or("That isn't a screenshot.")?;
    crate::content::safe_name(name)?;
    if !is_picture(name) || path.components().any(|c| matches!(c, std::path::Component::ParentDir)) {
        return Err("That isn't a screenshot.".into());
    }
    let parent = path.parent().ok_or("That isn't a screenshot.")?;
    let known = |p: &Path| dirs.iter().any(|d| d == p || (d.canonicalize().ok().is_some_and(|d| p.canonicalize().ok().is_some_and(|p| p == d))));
    if !known(parent) {
        return Err("That screenshot isn't in a folder Flint shows.".into());
    }
    if !std::fs::symlink_metadata(&path).is_ok_and(|m| m.file_type().is_file()) {
        return Err("That screenshot no longer exists.".into());
    }
    Ok(path)
}

/// How often a path the page sent back that isn't in a known folder may make Flint look for the folders again.
const RESCAN_EVERY: std::time::Duration = std::time::Duration::from_secs(30);

/// When the folders were last looked for again on a miss (and the lock that lets one search run at a time).
fn last_rescan() -> &'static Mutex<Option<std::time::Instant>> {
    static LAST: std::sync::OnceLock<Mutex<Option<std::time::Instant>>> = std::sync::OnceLock::new();
    LAST.get_or_init(|| Mutex::new(None))
}

/// Whether a miss may look for the folders again: never before, or not within [`RESCAN_EVERY`].
fn rescan_due(last: Option<std::time::Instant>, now: std::time::Instant) -> bool {
    last.is_none_or(|at| now.saturating_duration_since(at) >= RESCAN_EVERY)
}

/// `checked` against the folders found last; on a miss (the app restarted) the folders are looked for again, one search
/// at a time and at most once per [`RESCAN_EVERY`], so a burst of thumbnail requests finds them once, not once each.
/// Only the folders are found again (`discover`), never every picture in them.
fn other_path(path: &str) -> CmdResult<PathBuf> {
    let dirs = found_dirs().lock().unwrap().clone();
    if let Ok(found) = checked(path, &dirs) {
        return Ok(found);
    }
    let mut last = last_rescan().lock().unwrap_or_else(|e| e.into_inner());
    // Another request may have just found them while this one waited.
    let dirs = found_dirs().lock().unwrap().clone();
    if let Ok(found) = checked(path, &dirs) {
        return Ok(found);
    }
    if !rescan_due(*last, std::time::Instant::now()) {
        return checked(path, &dirs);
    }
    let (home, app_data) = roots().ok_or("That screenshot isn't in a folder Flint shows.")?;
    let again = discover(&home, &app_data);
    *last = Some(std::time::Instant::now());
    *found_dirs().lock().unwrap() = again.clone();
    checked(path, &again)
}

/// A free file name in `dir` for `name`: itself, else `<stem>_1.<ext>`, `<stem>_2.<ext>`… (as Minecraft names a second
/// screenshot in the same second).
fn free_name(dir: &Path, name: &str) -> Option<String> {
    if !dir.join(name).exists() {
        return Some(name.to_owned());
    }
    let (stem, ext) = name.rsplit_once('.').unwrap_or((name, ""));
    (1..1000).map(|i| if ext.is_empty() { format!("{stem}_{i}") } else { format!("{stem}_{i}.{ext}") }).find(|n| !dir.join(n).exists())
}

/// Copies another app's screenshot into `dir` (this profile's screenshots folder) under a free name; the original stays.
fn copy_into(from: &Path, dir: &Path) -> CmdResult<String> {
    let name = from.file_name().and_then(|n| n.to_str()).ok_or("That isn't a screenshot.")?;
    std::fs::create_dir_all(dir).map_err(|e| format!("Could not make the screenshots folder: {e}"))?;
    let free = free_name(dir, name).ok_or("There's no free name for this screenshot.")?;
    std::fs::copy(from, dir.join(&free)).map_err(|e| format!("Could not copy the screenshot: {e}"))?;
    Ok(free)
}

/// One screenshot's path in a profile, only ever a direct child of its `screenshots` folder.
fn shot_path(state: &AppState, profile_id: &str, name: &str) -> CmdResult<PathBuf> {
    crate::data::find_profile(state, profile_id)?;
    let name = crate::content::safe_name(name)?;
    if !is_picture(name) {
        return Err("That isn't a screenshot.".into());
    }
    let path = state.paths.profile_dir(profile_id).join("screenshots").join(name);
    if !path.is_file() {
        return Err("That screenshot no longer exists.".into());
    }
    Ok(path)
}

/// A PNG scaled down to `THUMB_WIDTH` (or left as it is when narrower) by averaging each block of pixels, as an opaque RGB
/// PNG. None for anything that isn't a readable 8-bit-capable PNG.
fn thumbnail_png(bytes: &[u8]) -> Option<Vec<u8>> {
    let mut decoder = png::Decoder::new(std::io::Cursor::new(bytes));
    decoder.set_transformations(png::Transformations::normalize_to_color8());
    let mut reader = decoder.read_info().ok()?;
    let mut buf = vec![0; reader.output_buffer_size()?];
    let info = reader.next_frame(&mut buf).ok()?;
    let (w, h) = (info.width as usize, info.height as usize);
    let channels = match info.color_type {
        png::ColorType::Rgba => 4,
        png::ColorType::Rgb => 3,
        png::ColorType::GrayscaleAlpha => 2,
        png::ColorType::Grayscale => 1,
        png::ColorType::Indexed => return None,
    };
    if w == 0 || h == 0 {
        return None;
    }
    let tw = (THUMB_WIDTH as usize).min(w);
    let th = ((h * tw) / w).max(1);
    let rows: Vec<&[u8]> = buf[..info.buffer_size()].chunks_exact(info.line_size).collect();
    let mut out = Vec::with_capacity(tw * th * 3);
    for ty in 0..th {
        let (y0, y1) = (ty * h / th, ((ty + 1) * h / th).max(ty * h / th + 1));
        for tx in 0..tw {
            let (x0, x1) = (tx * w / tw, ((tx + 1) * w / tw).max(tx * w / tw + 1));
            let (mut r, mut g, mut b, mut n) = (0u32, 0u32, 0u32, 0u32);
            for row in &rows[y0..y1] {
                for x in x0..x1 {
                    let px = &row[x * channels..x * channels + channels];
                    let (pr, pg, pb) = if channels < 3 { (px[0], px[0], px[0]) } else { (px[0], px[1], px[2]) };
                    r += pr as u32;
                    g += pg as u32;
                    b += pb as u32;
                    n += 1;
                }
            }
            out.extend_from_slice(&[(r / n) as u8, (g / n) as u8, (b / n) as u8]);
        }
    }
    let mut png_bytes = Vec::new();
    {
        let mut encoder = png::Encoder::new(&mut png_bytes, tw as u32, th as u32);
        encoder.set_color(png::ColorType::Rgb);
        encoder.set_depth(png::BitDepth::Eight);
        let mut writer = encoder.write_header().ok()?;
        writer.write_image_data(&out).ok()?;
        writer.finish().ok()?;
    }
    Some(png_bytes)
}

fn cache() -> &'static Mutex<HashMap<(PathBuf, u64), String>> {
    static CACHE: std::sync::OnceLock<Mutex<HashMap<(PathBuf, u64), String>>> = std::sync::OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

/// A screenshot's small picture as a data URL: a scaled-down PNG, or the file itself for a small JPEG.
fn picture(path: &Path) -> CmdResult<String> {
    let meta = std::fs::metadata(path).map_err(|_| "That screenshot no longer exists.".to_string())?;
    let modified = meta.modified().ok().and_then(|m| m.duration_since(std::time::UNIX_EPOCH).ok()).map(|d| d.as_secs()).unwrap_or(0);
    let key = (path.to_path_buf(), modified);
    if let Some(hit) = cache().lock().unwrap().get(&key) {
        return Ok(hit.clone());
    }
    if meta.len() > MAX_DECODE_BYTES {
        return Err("This screenshot is too large to preview.".into());
    }
    let bytes = std::fs::read(path).map_err(|e| format!("Could not read the screenshot: {e}"))?;
    let url = if bytes.starts_with(b"\x89PNG") {
        let small = thumbnail_png(&bytes).ok_or("This screenshot can't be previewed.")?;
        format!("data:image/png;base64,{}", STANDARD.encode(small))
    } else if bytes.starts_with(&[0xFF, 0xD8]) && bytes.len() <= 2 * 1024 * 1024 {
        format!("data:image/jpeg;base64,{}", STANDARD.encode(&bytes))
    } else {
        return Err("This screenshot can't be previewed.".into());
    };
    let mut cached = cache().lock().unwrap();
    if cached.len() >= CACHE_ENTRIES {
        cached.clear();
    }
    cached.insert(key, url.clone());
    Ok(url)
}

#[tauri::command]
pub async fn profile_screenshots(app: AppHandle, profile_id: String) -> CmdResult<Value> {
    crate::data::blocking(&app, move |state| {
        crate::data::find_profile(state, &profile_id)?;
        Ok(Value::Array(list_in(&state.paths.profile_dir(&profile_id).join("screenshots"))))
    })
    .await?
}

#[tauri::command]
pub async fn profile_screenshot_picture(app: AppHandle, profile_id: String, name: String) -> CmdResult<String> {
    crate::data::blocking(&app, move |state| picture(&shot_path(state, &profile_id, &name)?)).await?
}

/// The other launchers' screenshots: `{ folders: [{ path, count }], shots: [{ folder, path, name, size, modified, taken }] }`
/// (see [`list_others`]). Never the profile's own (`profile_screenshots`), and never which app a folder belongs to.
#[tauri::command]
pub async fn other_screenshots() -> CmdResult<Value> {
    tokio::task::spawn_blocking(|| {
        let Some((home, app_data)) = roots() else { return json!({ "folders": [], "shots": [] }) };
        let (listing, folders) = list_others(&home, &app_data);
        *found_dirs().lock().unwrap() = folders;
        listing
    })
    .await
    .map_err(|e| format!("Background task failed: {e}"))
}

#[tauri::command]
pub async fn other_screenshot_picture(path: String) -> CmdResult<String> {
    tokio::task::spawn_blocking(move || picture(&other_path(&path)?)).await.map_err(|e| format!("Background task failed: {e}"))?
}

/// Opens another app's screenshot in the system's picture viewer (`reveal`: shows it selected in its folder).
#[tauri::command]
pub async fn other_screenshot_open(app: AppHandle, path: String, reveal: bool) -> CmdResult<()> {
    use tauri_plugin_opener::OpenerExt;
    let path = tokio::task::spawn_blocking(move || other_path(&path)).await.map_err(|e| format!("Background task failed: {e}"))??;
    if reveal {
        app.opener().reveal_item_in_dir(&path).map_err(|e| format!("Could not show the screenshot: {e}"))
    } else {
        app.opener().open_path(path.display().to_string(), None::<&str>).map_err(|e| format!("Could not open the screenshot: {e}"))
    }
}

/// Copies another app's screenshot into this profile's screenshots folder; the new file's name.
#[tauri::command]
pub async fn other_screenshot_copy(app: AppHandle, profile_id: String, path: String) -> CmdResult<String> {
    crate::data::blocking(&app, move |state| {
        crate::data::find_profile(state, &profile_id)?;
        let from = other_path(&path)?;
        copy_into(&from, &state.paths.profile_dir(&profile_id).join("screenshots"))
    })
    .await?
}

/// Opens a screenshot in the system's picture viewer (`reveal`: shows it selected in its folder instead).
#[tauri::command]
pub async fn profile_screenshot_open(app: AppHandle, profile_id: String, name: String, reveal: bool) -> CmdResult<()> {
    use tauri_plugin_opener::OpenerExt;
    let path = crate::data::blocking(&app, move |state| shot_path(state, &profile_id, &name)).await??;
    if reveal {
        app.opener().reveal_item_in_dir(&path).map_err(|e| format!("Could not show the screenshot: {e}"))
    } else {
        app.opener().open_path(path.display().to_string(), None::<&str>).map_err(|e| format!("Could not open the screenshot: {e}"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_miss_looks_for_the_folders_again_at_most_once_per_interval() {
        let now = std::time::Instant::now();
        assert!(rescan_due(None, now), "never looked: look");
        assert!(!rescan_due(Some(now), now), "just looked: don't");
        assert!(!rescan_due(Some(now), now + RESCAN_EVERY / 2));
        assert!(rescan_due(Some(now), now + RESCAN_EVERY));
    }

    fn png(w: u32, h: u32, rgb: [u8; 3]) -> Vec<u8> {
        let mut out = Vec::new();
        {
            let mut encoder = png::Encoder::new(&mut out, w, h);
            encoder.set_color(png::ColorType::Rgb);
            encoder.set_depth(png::BitDepth::Eight);
            let mut writer = encoder.write_header().unwrap();
            writer.write_image_data(&rgb.repeat((w * h) as usize)).unwrap();
            writer.finish().unwrap();
        }
        out
    }

    fn size_of(bytes: &[u8]) -> (u32, u32) {
        let reader = png::Decoder::new(std::io::Cursor::new(bytes)).read_info().unwrap();
        (reader.info().width, reader.info().height)
    }

    #[test]
    fn pictures_are_scaled_down_keeping_shape_and_colour() {
        let small = thumbnail_png(&png(1920, 1080, [200, 100, 50])).unwrap();
        assert_eq!(size_of(&small), (320, 180));
        let mut reader = png::Decoder::new(std::io::Cursor::new(&small)).read_info().unwrap();
        let mut buf = vec![0; reader.output_buffer_size().unwrap()];
        reader.next_frame(&mut buf).unwrap();
        assert_eq!(&buf[..3], &[200, 100, 50]);
        // Narrower than the picture width: kept at its size.
        assert_eq!(size_of(&thumbnail_png(&png(200, 100, [0, 0, 0])).unwrap()), (200, 100));
        assert!(thumbnail_png(b"not a png").is_none());
    }

    #[test]
    fn lists_only_pictures_newest_first() {
        let dir = TestDir::new();
        std::fs::write(dir.0.join("2026-11-01_10.00.00.png"), b"x").unwrap();
        std::thread::sleep(std::time::Duration::from_millis(1100));
        std::fs::write(dir.0.join("2026-11-02_10.00.00.png"), b"xy").unwrap();
        std::fs::write(dir.0.join("notes.txt"), b"x").unwrap();
        std::fs::write(dir.0.join(".hidden.png"), b"x").unwrap();
        std::fs::create_dir(dir.0.join("folder.png")).unwrap();
        let names: Vec<String> = list_in(&dir.0).iter().map(|v| v["name"].as_str().unwrap().to_owned()).collect();
        assert_eq!(names, vec!["2026-11-02_10.00.00.png", "2026-11-01_10.00.00.png"]);
        assert!(list_in(&dir.0.join("missing")).is_empty());
    }

    #[test]
    fn the_time_taken_comes_from_minecrafts_file_name() {
        assert_eq!(taken_from_name("2026-12-20_16.40.05.png").as_deref(), Some("2026-12-20T16:40:05"));
        assert_eq!(taken_from_name("2026-12-20_16.40.05_2.png").as_deref(), Some("2026-12-20T16:40:05"), "a second one in that second");
        assert_eq!(taken_from_name("2026-13-20_16.40.05.png"), None, "no month 13");
        assert_eq!(taken_from_name("2026-12-20_24.00.00.png"), None);
        assert_eq!(taken_from_name("Screenshot 1.png"), None);
        assert_eq!(taken_from_name("2026-12-20.png"), None);
        assert_eq!(taken_from_name("２０２６-12-20_16.40.05.png"), None);
        // Other names go by the file's modified time: `taken` is null and `modified` is there.
        let dir = TestDir::new();
        std::fs::write(dir.0.join("panorama.png"), b"x").unwrap();
        std::fs::write(dir.0.join("2026-12-19_09.05.00.png"), b"x").unwrap();
        let listed = list_in(&dir.0);
        let by = |n: &str| listed.iter().find(|v| v["name"] == n).unwrap().clone();
        assert!(by("panorama.png")["taken"].is_null());
        assert!(by("panorama.png")["modified"].as_u64().unwrap() > 0);
        assert_eq!(by("2026-12-19_09.05.00.png")["taken"], "2026-12-19T09:05:00");
    }

    /// A fake home and app-data tree with several other apps' folders (never the real ones).
    fn fake_tree() -> (TestDir, PathBuf, PathBuf) {
        let root = TestDir::new();
        let home = root.0.join("home");
        let app_data = root.0.join("appdata");
        let put = |dir: PathBuf, name: &str| {
            std::fs::create_dir_all(&dir).unwrap();
            std::fs::write(dir.join(name), b"x").unwrap();
        };
        put(app_data.join(".minecraft").join("screenshots"), "2026-12-01_10.00.00.png");
        put(home.join(".lunarclient").join("profiles").join("lunar").join("1.8").join("screenshots"), "2026-12-03_10.00.00.png");
        put(app_data.join("ModrinthApp").join("profiles").join("Fabulously Optimized").join("screenshots"), "a.jpg");
        put(app_data.join("PrismLauncher").join("instances").join("PvP").join(".minecraft").join("screenshots"), "b.png");
        put(home.join("curseforge").join("minecraft").join("Instances").join("RLCraft").join("screenshots"), "c.png");
        // A folder that holds no picture: left out. A folder that isn't there at all: never listed.
        put(app_data.join(".feather").join("screenshots"), "notes.txt");
        (root, home, app_data)
    }

    #[test]
    fn other_launchers_folders_are_found_and_empty_ones_left_out() {
        let (_root, home, app_data) = fake_tree();
        let found = discover(&home, &app_data);
        assert_eq!(found.len(), 5, "{found:?}");
        assert_eq!(found[0], app_data.join(".minecraft").join("screenshots"), "Minecraft's own folder first");
        assert!(found.iter().any(|d| d.ends_with("profiles/lunar/1.8/screenshots")));
        assert!(!found.iter().any(|d| d.starts_with(app_data.join(".feather"))), "a folder with no picture is left out");
        let (listing, folders) = list_others(&home, &app_data);
        let shots = listing["shots"].as_array().unwrap();
        assert_eq!(shots.len(), 5);
        assert_eq!(folders, found);
        assert!(shots.iter().all(|s| s["path"].as_str().unwrap().starts_with(&*app_data.to_string_lossy()) || s["path"].as_str().unwrap().starts_with(&*home.to_string_lossy())));
        // Nothing there at all: no folders.
        let empty = TestDir::new();
        assert!(discover(&empty.0, &empty.0).is_empty());
    }

    #[test]
    fn a_mac_s_minecraft_folder_has_no_dot() {
        let root = TestDir::new();
        let home = root.0.join("Users").join("steve");
        let app_data = home.join("Library").join("Application Support");
        let put = |dir: PathBuf| {
            std::fs::create_dir_all(&dir).unwrap();
            std::fs::write(dir.join("2026-12-01_10.00.00.png"), b"x").unwrap();
        };
        put(app_data.join("minecraft").join("screenshots"));
        put(home.join("Documents").join("curseforge").join("minecraft").join("Instances").join("Pack").join("screenshots"));
        let found = discover_in(&home, &app_data, &[]);
        assert_eq!(found, vec![app_data.join("minecraft").join("screenshots"), home.join("Documents").join("curseforge").join("minecraft").join("Instances").join("Pack").join("screenshots")]);
    }

    #[test]
    fn linux_finds_instances_in_its_data_folders_but_not_a_plain_minecraft_folder() {
        let root = TestDir::new();
        let home = root.0.join("home").join("steve");
        let put = |dir: PathBuf| {
            std::fs::create_dir_all(&dir).unwrap();
            std::fs::write(dir.join("2026-12-01_10.00.00.png"), b"x").unwrap();
        };
        put(home.join(".minecraft").join("screenshots"));
        let xdg = home.join(".local").join("share");
        put(xdg.join("PrismLauncher").join("instances").join("PvP").join("minecraft").join("screenshots"));
        put(xdg.join("ModrinthApp").join("profiles").join("Fabric").join("screenshots"));
        put(home.join(".var").join("app").join("org.prismlauncher.PrismLauncher").join("data").join("PrismLauncher").join("instances").join("Flat").join(".minecraft").join("screenshots"));
        // On Linux the app-data folder is the home folder: a folder there named "minecraft" is the player's own.
        put(home.join("minecraft").join("screenshots"));
        let found = discover_in(&home, &home, &linux_data_roots(&home, &xdg));
        assert_eq!(found.len(), 4, "{found:?}");
        assert_eq!(found[0], home.join(".minecraft").join("screenshots"), "Minecraft's own folder first");
        assert!(found.iter().any(|d| d.ends_with("instances/PvP/minecraft/screenshots")));
        assert!(found.iter().any(|d| d.ends_with("profiles/Fabric/screenshots")));
        assert!(found.iter().any(|d| d.ends_with("instances/Flat/.minecraft/screenshots")));
        assert!(!found.contains(&home.join("minecraft").join("screenshots")));
        // Without the data roots (as before), only Minecraft's own folder.
        assert_eq!(discover_in(&home, &home, &[]).len(), 1);
    }

    #[test]
    fn the_page_gets_folder_paths_and_counts_never_which_app() {
        let (_root, home, app_data) = fake_tree();
        let mc = app_data.join(".minecraft").join("screenshots");
        std::fs::write(mc.join("2026-12-01_11.00.00.png"), b"x").unwrap();
        let (listing, _) = list_others(&home, &app_data);
        let keys = |v: &Value| {
            let mut keys = v.as_object().unwrap().keys().cloned().collect::<Vec<_>>();
            keys.sort();
            keys
        };
        assert_eq!(keys(&listing), vec!["folders", "shots"]);
        let folders = listing["folders"].as_array().unwrap();
        assert_eq!(keys(&folders[0]), vec!["count", "path"]);
        assert_eq!(folders[0], json!({ "path": mc.display().to_string(), "count": 2 }));
        for shot in listing["shots"].as_array().unwrap() {
            assert_eq!(keys(shot), vec!["folder", "modified", "name", "path", "size", "taken"]);
            let path = PathBuf::from(shot["path"].as_str().unwrap());
            assert_eq!(path.parent().unwrap().display().to_string(), shot["folder"].as_str().unwrap(), "folder is the shot's own folder");
        }
    }

    #[test]
    fn a_folder_counts_every_picture_even_past_the_listed_ones() {
        let dir = TestDir::new();
        for i in 0..(MAX_LISTED + 3) {
            std::fs::write(dir.0.join(format!("shot-{i}.png")), b"x").unwrap();
        }
        let (listed, count) = list_counted(&dir.0);
        assert_eq!(listed.len(), MAX_LISTED);
        assert_eq!(count, MAX_LISTED + 3);
    }

    #[test]
    fn the_deep_search_stops_four_levels_down() {
        let (_root, home, app_data) = fake_tree();
        let root = home.join(".lunarclient");
        let under = |found: Vec<PathBuf>| found.into_iter().filter(|d| d.starts_with(&root)).count();
        let deep = root.join("a").join("b").join("c").join("d").join("screenshots");
        std::fs::create_dir_all(&deep).unwrap();
        std::fs::write(deep.join("deep.png"), b"x").unwrap();
        assert_eq!(under(discover(&home, &app_data)), 1, "a screenshots folder five levels down isn't looked for");
        let four = root.join("a").join("b").join("c").join("screenshots");
        std::fs::create_dir_all(&four).unwrap();
        std::fs::write(four.join("four.png"), b"x").unwrap();
        assert_eq!(under(discover(&home, &app_data)), 2, "four levels down is");
    }

    #[test]
    fn only_pictures_in_found_folders_can_be_asked_for() {
        let (_root, home, app_data) = fake_tree();
        let (_, dirs) = list_others(&home, &app_data);
        let mc = app_data.join(".minecraft").join("screenshots");
        let good = mc.join("2026-12-01_10.00.00.png");
        assert_eq!(checked(&good.display().to_string(), &dirs).unwrap(), good);
        std::fs::write(app_data.join(".minecraft").join("options.png"), b"x").unwrap();
        assert!(checked(&app_data.join(".minecraft").join("options.png").display().to_string(), &dirs).is_err(), "not a found folder");
        assert!(checked(&mc.join("..").join("options.png").display().to_string(), &dirs).is_err(), "no way up");
        std::fs::write(mc.join("notes.txt"), b"x").unwrap();
        assert!(checked(&mc.join("notes.txt").display().to_string(), &dirs).is_err(), "pictures only");
        assert!(checked(&mc.join("gone.png").display().to_string(), &dirs).is_err(), "gone");
        assert!(checked("", &dirs).is_err());
    }

    #[test]
    fn copying_to_flint_keeps_the_original_and_never_overwrites() {
        let (_root, home, app_data) = fake_tree();
        let (_, dirs) = list_others(&home, &app_data);
        let from = checked(&app_data.join(".minecraft").join("screenshots").join("2026-12-01_10.00.00.png").display().to_string(), &dirs).unwrap();
        let flint = TestDir::new();
        let dir = flint.0.join("screenshots");
        assert_eq!(copy_into(&from, &dir).unwrap(), "2026-12-01_10.00.00.png");
        assert_eq!(copy_into(&from, &dir).unwrap(), "2026-12-01_10.00.00_1.png");
        assert!(from.is_file(), "the other app's file stays");
    }
}
