//! A profile's screenshots for the Screenshots tab: the list (newest first), a small picture of each, and opening one in the
//! system's viewer or showing it in its folder. Read-only: Flint never changes or deletes a screenshot.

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

/// The screenshots in `dir` as `{ name, size, modified }`, newest first.
fn list_in(dir: &Path) -> Vec<Value> {
    let Ok(entries) = std::fs::read_dir(dir) else { return Vec::new() };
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
    shots.truncate(MAX_LISTED);
    shots.into_iter().map(|(modified, name, size)| json!({ "name": name, "size": size, "modified": modified })).collect()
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
}
