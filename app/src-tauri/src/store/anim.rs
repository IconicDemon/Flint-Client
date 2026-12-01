//! Animated Flint Store capes in the launcher's previews: the Store's `asset.animation` manifest (its `docs/LAUNCHER-API.md`
//! "Animated capes"), read as strictly as the game reads it (`game-runtime` `control/store/CapeAnimation.java`), and its PNG
//! strips, each downloaded only from an address Flint downloads textures from, checked against the Store's SHA-256 and its
//! PNG size before the interface gets it.
//!
//! - The manifest's timing and layout go to the interface (frame count, each frame's duration, frames per strip, scale); the
//!   strips' addresses and hashes stay here, as the poster's do.
//! - Anything that isn't exactly a version-1 manifest within the Store's limits is dropped (`None`): the cape then shows its
//!   poster, the asset's own texture, as a static cape, exactly as a launcher that doesn't read animations would.
//! - Strips are kept in Flint's shared cache of verified files ([`super::asset_cache`], by SHA-256, with the games') and
//!   rehashed on every read; Flint's CDN (`cdn_url`) is tried first when the Store names it.
use super::*;

pub const LAYOUT: &str = "cape-atlas-22x17";
pub const ATLAS_WIDTH: u32 = 22;
pub const ATLAS_HEIGHT: u32 = 17;
/// Pixels per atlas unit the Store makes animations at: 88×68, 176×136, 352×272 (standard) and 704×544 (HD) frames.
pub const SCALES: [u32; 4] = [4, 8, 16, 32];
pub const MIN_FRAMES: u32 = 2;
pub const MAX_FRAMES: u32 = 120;
pub const MIN_FRAME_MS: u32 = 10;
pub const MAX_FRAME_MS: u32 = 10_000;
pub const MAX_LOOP_MS: u32 = 60_000;
pub const MAX_STRIP_HEIGHT: u32 = 2048;
pub const MAX_STRIP_BYTES: u64 = 8 * 1024 * 1024;
pub const MAX_TOTAL_STRIP_BYTES: u64 = 32 * 1024 * 1024;

/// One PNG of frames stacked top to bottom. Its address and hash stay in Rust: the interface asks for it by index.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Strip {
    #[serde(skip_serializing)]
    pub url: String,
    #[serde(skip_serializing)]
    pub sha256: String,
    #[serde(skip_serializing)]
    pub bytes: u64,
    pub frames: u32,
    /// The same strip on Flint's CDN (`cdn_url`), tried first; absent until the Store names one.
    #[serde(skip_serializing)]
    pub cdn_url: Option<String>,
}

/// An animated cape's manifest, checked: the 22×17 cape atlas at `scale` pixels per unit, `durations_ms[f]` for frame `f`,
/// `frames_per_strip` frames to a strip. Shown to the interface in camelCase, without addresses or hashes.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Animation {
    pub scale: u32,
    /// One frame: 22 × scale by 17 × scale pixels.
    pub width: u32,
    pub height: u32,
    pub frame_count: u32,
    pub durations_ms: Vec<u32>,
    /// One loop: the durations' sum.
    pub duration_ms: u32,
    pub frames_per_strip: u32,
    pub strips: Vec<Strip>,
    /// The Store's lighter copy (`preview`): the same frames and timing at a smaller scale, for cards and the wardrobe's first
    /// frames (a 32 px HD cape's ~28 MB of strips are ~3 MB there). None when the Store made none.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub preview: Option<Box<Animation>>,
    /// The same strips as lossless WebP (`webp.strips`, Store 1.0.5+: pixel-identical, a third to two thirds of the PNG bytes),
    /// fetched first when the Store lists them; the PNG strips stay the fallback (and what a game reads). Stays here.
    #[serde(skip_serializing)]
    pub webp: Option<Vec<Strip>>,
}

/// How many frames one strip holds for frames `height` pixels tall (the Store's `frames_per_strip`).
pub fn frames_per_strip(height: u32) -> u32 {
    (MAX_STRIP_HEIGHT / height.max(1)).max(1)
}

/// A whole number within ±2^53, as JavaScript writes them (`3.0` is 3; `3.5`, text and booleans are not numbers here).
fn whole(value: &Value) -> Option<i64> {
    match value {
        Value::Number(n) => n.as_i64().or_else(|| n.as_f64().filter(|f| f.is_finite() && f.fract() == 0.0 && f.abs() <= 9.007_199_254_740_992e15).map(|f| f as i64)),
        _ => None,
    }
}

fn whole_in(value: &Value, key: &str, range: std::ops::RangeInclusive<i64>) -> Option<u32> {
    whole(value.get(key)?).filter(|n| range.contains(n)).map(|n| n as u32)
}

fn is_sha256(text: &str) -> bool {
    text.len() == 64 && text.bytes().all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f'))
}

/// `asset.animation` as the Store sent it: `None` for a static cape (`null` or absent) and for anything that isn't exactly a
/// version-1 manifest within the Store's limits (the cape then shows its poster).
pub fn parse(value: &Value) -> Option<Animation> {
    let a = value.as_object()?;
    let field = |key: &str| a.get(key).unwrap_or(&Value::Null);
    if whole(field("v")) != Some(1) || field("layout").as_str() != Some(LAYOUT) {
        return None;
    }
    let mut animation = frames(value, value)?;
    // A preview that isn't exactly one (or isn't smaller) is left out; the animation itself still plays.
    animation.preview = value.get("preview").filter(|p| p.is_object()).and_then(|p| frames(p, value)).filter(|p| p.scale < animation.scale).map(Box::new);
    Some(animation)
}

/// The scale, size and strips in `value` (the animation, or its `preview`), with the timing in `timing` (the animation's).
fn frames(value: &Value, timing: &Value) -> Option<Animation> {
    let field = |key: &str| value.get(key).unwrap_or(&Value::Null);
    let timed = |key: &str| timing.get(key).unwrap_or(&Value::Null);
    let scale = whole_in(value, "scale", 1..=64).filter(|s| SCALES.contains(s))?;
    let (width, height) = (ATLAS_WIDTH * scale, ATLAS_HEIGHT * scale);
    if whole(field("width")) != Some(width as i64) || whole(field("height")) != Some(height as i64) {
        return None;
    }
    let frame_count = whole_in(timing, "frame_count", MIN_FRAMES as i64..=MAX_FRAMES as i64)?;
    let per = whole_in(value, "frames_per_strip", 1..=MAX_STRIP_HEIGHT as i64).filter(|&p| p == frames_per_strip(height))?;
    let durations = timed("durations_ms").as_array().filter(|d| d.len() == frame_count as usize)?;
    let durations_ms = durations
        .iter()
        .map(|d| whole(d).filter(|d| (MIN_FRAME_MS as i64..=MAX_FRAME_MS as i64).contains(d)).map(|d| d as u32))
        .collect::<Option<Vec<u32>>>()?;
    let loop_ms: u64 = durations_ms.iter().map(|&d| d as u64).sum();
    if whole(timed("duration_ms")) != Some(loop_ms as i64) || loop_ms > MAX_LOOP_MS as u64 {
        return None;
    }
    let count = frame_count.div_ceil(per);
    let listed = field("strips").as_array().filter(|s| s.len() == count as usize)?;
    let strips = strip_list(listed, per, frame_count)?;
    // WebP copies that aren't exactly the same layout are left out: the PNG strips still play.
    let webp = value
        .get("webp")
        .and_then(|w| w.get("strips"))
        .and_then(Value::as_array)
        .filter(|w| w.len() == count as usize)
        .and_then(|w| strip_list(w, per, frame_count));
    Some(Animation { scale, width, height, frame_count, durations_ms, duration_ms: loop_ms as u32, frames_per_strip: per, strips, preview: None, webp })
}

/// Strips as the Store lists them (`frames_per_strip` `per` of `frame_count` frames), each within the Store's limits, or None.
fn strip_list(listed: &[Value], per: u32, frame_count: u32) -> Option<Vec<Strip>> {
    let mut strips = Vec::with_capacity(listed.len());
    let mut total = 0u64;
    for (i, s) in listed.iter().enumerate() {
        let sha256 = s.get("sha256")?.as_str()?.to_ascii_lowercase();
        let url = s.get("url")?.as_str().filter(|u| !u.is_empty() && u.len() <= 2048)?.to_owned();
        let bytes = whole_in(s, "bytes", 1..=MAX_STRIP_BYTES as i64)? as u64;
        let frames = whole_in(s, "frames", 1..=MAX_FRAMES as i64)?;
        if !is_sha256(&sha256) || frames != per.min(frame_count - i as u32 * per) {
            return None;
        }
        total += bytes;
        let cdn_url = s.get("cdn_url").and_then(Value::as_str).filter(|u| !u.is_empty() && u.len() <= 2048).map(str::to_owned);
        strips.push(Strip { url, sha256, bytes, frames, cdn_url });
    }
    (total <= MAX_TOTAL_STRIP_BYTES).then_some(strips)
}

/// `animation` written back as the Store wrote it (`v`, `layout`, snake_case, each strip's `url` and `sha256`): what a game's
/// Cosmetics window reads (`CapeAnimation.parse`) to play the cape. None when a strip's address isn't known.
pub fn manifest(animation: &Animation) -> Option<Value> {
    let strips: Vec<Value> = animation.strips.iter().map(strip_json).collect::<Option<_>>()?;
    let preview = animation.preview.as_ref().and_then(|p| {
        let strips: Option<Vec<Value>> = p.strips.iter().map(strip_json).collect();
        Some(json!({ "scale": p.scale, "width": p.width, "height": p.height, "frames_per_strip": p.frames_per_strip, "strips": strips? }))
    });
    let mut out = json!({
        "v": 1, "layout": LAYOUT, "scale": animation.scale, "width": animation.width, "height": animation.height,
        "frame_count": animation.frame_count, "durations_ms": animation.durations_ms, "duration_ms": animation.duration_ms,
        "frames_per_strip": animation.frames_per_strip, "strips": strips,
    });
    if let Some(preview) = preview {
        out["preview"] = preview;
    }
    Some(out)
}

fn strip_json(s: &Strip) -> Option<Value> {
    if s.url.is_empty() || s.sha256.is_empty() {
        return None;
    }
    let mut strip = json!({ "url": s.url, "sha256": s.sha256, "bytes": s.bytes, "frames": s.frames });
    if let Some(cdn) = &s.cdn_url {
        strip["cdn_url"] = json!(cdn);
    }
    Some(strip)
}

/// For `#[serde(deserialize_with)]`: a manifest that isn't one never refuses the whole inventory, it only drops the animation.
pub fn lenient<'de, D: Deserializer<'de>>(deserializer: D) -> Result<Option<Animation>, D::Error> {
    Ok(Option::<Value>::deserialize(deserializer)?.as_ref().and_then(parse))
}

/// A PNG's size from its IHDR chunk (right after the signature), without decoding it.
pub fn png_size(bytes: &[u8]) -> Option<(u32, u32)> {
    if bytes.len() < 24 || !bytes.starts_with(PNG_SIGNATURE) || &bytes[12..16] != b"IHDR" {
        return None;
    }
    let read = |at: usize| u32::from_be_bytes([bytes[at], bytes[at + 1], bytes[at + 2], bytes[at + 3]]);
    Some((read(16), read(20)))
}

/// A WebP's size from its first chunk (`VP8L` lossless, `VP8X` extended, `VP8 ` lossy), without decoding it.
pub fn webp_size(bytes: &[u8]) -> Option<(u32, u32)> {
    if bytes.len() < 30 || &bytes[0..4] != b"RIFF" || &bytes[8..12] != b"WEBP" {
        return None;
    }
    let b = |at: usize| bytes[at] as u32;
    match &bytes[12..16] {
        b"VP8L" if b(20) == 0x2f => Some((1 + (b(21) | (b(22) & 0x3f) << 8), 1 + ((b(22) >> 6) | b(23) << 2 | (b(24) & 0x0f) << 10))),
        b"VP8X" => Some((1 + (b(24) | b(25) << 8 | b(26) << 16), 1 + (b(27) | b(28) << 8 | b(29) << 16))),
        b"VP8 " if bytes[23..26] == [0x9d, 0x01, 0x2a] => Some(((b(26) | b(27) << 8) & 0x3fff, (b(28) | b(29) << 8) & 0x3fff)),
        _ => None,
    }
}

/// The strip's bytes when they are the PNG (or, `webp`, the WebP) the manifest describes: its hash and its size
/// (`width` × `frames × height`).
fn checked(animation: &Animation, strip: &Strip, bytes: &[u8], webp: bool) -> Result<(), &'static str> {
    if sha256_hex(bytes) != strip.sha256 {
        return Err(HASH_MISMATCH);
    }
    let size = if webp { webp_size(bytes) } else { png_size(bytes) };
    if size != Some((animation.width, strip.frames * animation.height)) {
        return Err("This cape's animation isn't the size the Flint Store listed, so Flint shows it without moving.");
    }
    Ok(())
}

/// Strip `index` of the animated cape `cosmetic_id` this account owns, as the Store last listed it: from the shared cache by
/// SHA-256 when it still matches, otherwise downloaded (without the Store session), checked and only then kept.
pub async fn strip(state: &AppState, uuid: &str, cosmetic_id: &str, index: usize, preview: bool) -> CmdResult<Vec<u8>> {
    let cached = load_cache(state, uuid).ok_or("Flint has no Store inventory for this account yet.")?;
    let animation = cached
        .inventory
        .owned
        .iter()
        .find(|o| o.cosmetic_id == cosmetic_id)
        .and_then(|o| o.asset.as_ref())
        .and_then(|a| a.animation.clone())
        .ok_or("This item isn't animated.")?;
    verified_strip(state, pick(&animation, preview)?, index).await
}

/// The animation, or its preview (`preview`; an error when it has none).
pub(crate) fn pick(animation: &Animation, preview: bool) -> CmdResult<&Animation> {
    if !preview {
        return Ok(animation);
    }
    animation.preview.as_deref().ok_or_else(|| "This animation has no preview.".to_owned())
}

/// Strip `index` of `animation`: from the shared cache (by SHA-256) when it still matches, otherwise downloaded (without the
/// Store session; Flint's CDN first when the Store names it), checked against the manifest's hash and size and only then kept.
pub(crate) async fn verified_strip(state: &AppState, animation: &Animation, index: usize) -> CmdResult<Vec<u8>> {
    let strip = animation.strips.get(index).ok_or("This animation has no such part.")?;
    // The WebP copy first when the Store lists one (the interface decodes either); anything wrong with it, the PNG.
    if let Some(webp) = animation.webp.as_ref().and_then(|w| w.get(index)) {
        let check = |bytes: &[u8]| checked(animation, webp, bytes, true).map_err(str::to_owned);
        match super::asset_cache::fetch(state, &webp.sha256, webp.cdn_url.as_deref(), &webp.url, webp.bytes as usize, "animation", check).await {
            Ok(bytes) => return Ok(bytes),
            Err(error) => eprintln!("[flint] animation: the WebP strip {index} didn't load ({error}); the PNG instead"),
        }
    }
    let check = |bytes: &[u8]| checked(animation, strip, bytes, false).map_err(str::to_owned);
    super::asset_cache::fetch(state, &strip.sha256, strip.cdn_url.as_deref(), &strip.url, strip.bytes as usize, "animation", check).await
}

/// What a strip command hands the interface: the PNG bytes, or nothing for `warm` (owner round 13: the Store page has the
/// strips of the animated capes on screen fetched into the disk cache ahead of a hover, without sending them over).
pub(crate) fn strip_response(bytes: Vec<u8>, warm: Option<bool>) -> tauri::ipc::Response {
    tauri::ipc::Response::new(if warm.unwrap_or(false) { Vec::new() } else { bytes })
}

/// Strip `index` of an animated cape the account owns, as raw PNG bytes (an `ArrayBuffer` in the interface); `warm`: only
/// into the disk cache.
#[tauri::command]
pub async fn store_cape_strip(
    state: State<'_, AppState>,
    uuid: String,
    cosmetic_id: String,
    index: usize,
    preview: Option<bool>,
    warm: Option<bool>,
) -> CmdResult<tauri::ipc::Response> {
    let (uuid, _) = flint_account(&state, &uuid)?;
    strip(&state, &uuid, &cosmetic_id, index, preview.unwrap_or(false)).await.map(|b| strip_response(b, warm))
}
