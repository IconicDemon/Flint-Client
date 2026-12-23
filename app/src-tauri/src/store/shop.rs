//! The Flint Store's other cosmetics, for the game's wardrobe: what a player could get, shown locked with its real picture.
//!
//! - `GET /api/v1/catalog/cosmetics/` (public, nothing per player): every listed cosmetic, with its kind, Merit price and the
//!   same `asset` object the inventory has. Asked for at most once a minute, with its ETag. A Store without the route (a 404)
//!   lists nothing, so the game simply shows no locked items.
//! - The community rewards (`community.rs`, `/catalog/community/`) join them: a Discord or event cape the player hasn't earned
//!   is shown locked too.
//! - A listed item's picture comes through the same checks as an owned one: the texture, or a 3D cosmetic's thumbnail,
//!   downloaded without any session from an address the Store allowlist accepts, checked against the catalog's SHA-256 (and
//!   size), and kept in Flint's shared cache of verified files (`asset_cache`, by hash; Flint's CDN first when the Store names
//!   it). A WebP thumbnail is turned into a PNG for the game.
use super::*;
use std::sync::OnceLock;

/// Listed cosmetics sent to a game at most.
pub const MAX_SHOP: usize = 300;
const EVERY_MS: u64 = 60_000;

/// One listed cosmetic.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ShopItem {
    pub cosmetic_id: String,
    pub slug: String,
    /// The Store's kind ([`kinds`]), never one Flint doesn't know.
    pub kind: String,
    pub slot: Option<String>,
    pub name: String,
    /// The Merit price, when it can be bought with Merit.
    pub price_coins: Option<i64>,
    /// The card price in the currency's minor unit (`direct_price_minor`: 499 is $4.99), when it is sold for money.
    pub direct_price_minor: Option<i64>,
    /// Its ISO 4217 currency (`direct_currency`: `USD`); none without a money price.
    pub direct_currency: Option<String>,
    pub animated: bool,
    /// `reward`: a community reward (earned, not bought); `store`: for sale.
    pub source: &'static str,
    /// A reward's requirement (the community catalog's `requirement.type`: `discord_member`, `discord_booster`,
    /// `first_launch`…): how it unlocks, never "buy it". None for an item for sale.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub unlock: Option<String>,
    #[serde(skip)]
    pub asset: Option<Asset>,
    /// What the 1.0.5 Store pages show besides (`storefront.rs`): creator, list price, sale, tags. Empty for a reward.
    #[serde(skip)]
    pub listing: Listing,
    /// The Store's picture for its Featured card ([`featured_art`]), checked; none when it has none.
    #[serde(skip)]
    pub featured_art: Option<Value>,
}

/// Frames of a featured picture at most, and a frame's side at most (px).
pub const MAX_FEATURED_FRAMES: u64 = 120;
pub const MAX_FEATURED_SIDE: u64 = 2048;
/// One featured picture file at most (bytes).
pub const MAX_FEATURED_FILE: u64 = 8 * 1024 * 1024;

/// A catalog item's `featured_art` (present while it is featured and its picture matches its texture): `url_strips`,
/// `sha256`, `bytes` and `durations_ms` (exactly `frame_count` each), `frame_width`, `frame_height`, `frame_count`,
/// `frames_per_strip` (1: one file per frame). Checked whole, else none (the game then crops the cape's front): https
/// addresses only (the game checks the host too), 64-hex hashes, sizes in range, a frame at most 2048 px each way, at most
/// 120 frames. For the game: `{frame_width, frame_height, frame_count, durations_ms, strips: [{url, sha256, bytes, frames}]}`
/// plus `version` when the Store sends a number. Any other field is ignored.
pub(crate) fn featured_art(v: &Value) -> Option<Value> {
    let side = |k: &str| v[k].as_u64().filter(|n| (1..=MAX_FEATURED_SIDE).contains(n));
    let (w, h) = (side("frame_width")?, side("frame_height")?);
    let count = v["frame_count"].as_u64().filter(|n| (1..=MAX_FEATURED_FRAMES).contains(n))? as usize;
    if v["frames_per_strip"].as_u64() != Some(1) {
        return None;
    }
    let list = |k: &str| v[k].as_array().filter(|a| a.len() == count);
    let (urls, hashes, sizes, durations) = (list("url_strips")?, list("sha256")?, list("bytes")?, list("durations_ms")?);
    let mut strips = Vec::with_capacity(count);
    for i in 0..count {
        let url = urls[i].as_str().filter(|u| u.len() <= 2048 && u.starts_with("https://"))?;
        let sha = hashes[i].as_str().filter(|x| x.len() == 64 && x.bytes().all(|b| b.is_ascii_hexdigit()))?.to_ascii_lowercase();
        let bytes = sizes[i].as_u64().filter(|n| (1..=MAX_FEATURED_FILE).contains(n))?;
        strips.push(json!({ "url": url, "sha256": sha, "bytes": bytes, "frames": 1 }));
    }
    let durations: Vec<u64> = durations.iter().map(|d| d.as_u64().filter(|d| *d <= 60_000)).collect::<Option<_>>()?;
    let mut out = json!({ "frame_width": w, "frame_height": h, "frame_count": count, "durations_ms": durations, "strips": strips });
    if let Some(version) = v["version"].as_i64() {
        out["version"] = json!(version);
    }
    Some(out)
}

/// The catalog's Store-page fields (store-api-105.md, Item): all optional, so an older Store simply sends none.
#[derive(Clone, Debug, PartialEq, Default)]
pub struct Listing {
    /// The creator's `handle` and `display_name`; none: Flint's own.
    pub creator: Option<(String, String)>,
    /// The staff collections it is in, by slug (`collections`; [] = none).
    pub collections: Vec<String>,
    pub description: Option<String>,
    /// `released_at` as the Store wrote it, and in seconds since the epoch (newest first sorts on it).
    pub released_at: Option<String>,
    pub released_secs: Option<i64>,
    /// The Merit and card prices before the markdown.
    pub list_price_coins: Option<i64>,
    pub list_direct_price_minor: Option<i64>,
    /// 0-99; a sale when above 0.
    pub markdown_percent: u8,
    pub hd: bool,
    pub limited: bool,
    pub seasonal: bool,
    pub season_label: Option<String>,
    /// The Store's `season_until` as written: the player's LOCAL wall-clock end ("2027-01-02T00:00:00", exclusive), which only
    /// the app can judge (lib/season.ts reads a zone-less time as local); an RFC 3339 time with a zone is judged here too.
    pub season_until: Option<String>,
    pub tags: Vec<String>,
}

/// `season_until` when it looks like a date-time (digits and `-:.T+Z` only, at most 40 bytes), else none.
fn season_until(v: &Value) -> Option<String> {
    v.as_str()
        .map(str::trim)
        .filter(|t| (16..=40).contains(&t.len()) && t.bytes().all(|b| b.is_ascii_digit() || b"-:.T+Zz ".contains(&b)))
        .map(str::to_owned)
}

/// One-line plain text from the Store, at most `max` characters (longer is cut first); none when empty or not text.
pub(crate) fn plain_text(raw: &Value, max: usize) -> Option<String> {
    // Line breaks read as spaces (a description of several lines stays readable on one).
    let cut = clip(&raw.as_str()?.replace(['\n', '\r', '\t'], " "), max);
    crate::partners::game::plain(&Value::String(cut), max).filter(|t| !t.is_empty())
}

/// The Store-page fields of one catalog item, checked: text plain and short, numbers in range, at most 12 short tags.
pub(crate) fn listing(v: &Value) -> Listing {
    listing_at(v, crate::core::now_secs() as i64)
}

/// [`listing`] at `now` (seconds since the epoch). A seasonal label ends with the Store's `season_until` (RFC 3339): once it
/// has passed the item is just an item, never "Winter 2026" in March (owner, 12-20: the winter look is gone after January 1). The
/// item itself stays, owned or for sale. With no `season_until` the label is kept here; the app hides a winter one once the
/// player's own winter dates are over (lib/season.ts, local time).
pub(crate) fn listing_at(v: &Value, now: i64) -> Listing {
    let creator = v["creator"].as_object().and_then(|c| {
        let handle = c.get("handle").and_then(Value::as_str).filter(|h| storefront::is_handle(h))?.to_owned();
        let name = c.get("display_name").and_then(|n| plain_text(n, 64)).unwrap_or_else(|| handle.clone());
        Some((handle, name))
    });
    let mut collections: Vec<String> = Vec::new();
    for slug in v["collections"].as_array().into_iter().flatten().filter_map(Value::as_str).filter(|s| is_slug(s)) {
        if collections.len() < 24 && !collections.iter().any(|c| c == slug) {
            collections.push(slug.to_owned());
        }
    }
    let released_at = v["released_at"].as_str().filter(|t| t.len() <= 40).map(str::to_owned);
    let season_over = v["season_until"].as_str().filter(|t| t.len() <= 40).and_then(rfc3339_secs).is_some_and(|until| now >= until);
    let price = |raw: &Value| raw.as_i64().filter(|p| *p >= 0);
    let mut tags: Vec<String> = Vec::new();
    for tag in v["tags"].as_array().into_iter().flatten().filter_map(|t| plain_text(t, 32)) {
        if tags.len() < 12 && !tags.contains(&tag) {
            tags.push(tag);
        }
    }
    Listing {
        creator,
        collections,
        description: plain_text(&v["description"], 500),
        released_secs: released_at.as_deref().and_then(rfc3339_secs),
        released_at,
        list_price_coins: price(&v["list_price_coins"]),
        list_direct_price_minor: price(&v["list_direct_price_minor"]),
        markdown_percent: v["markdown_percent"].as_u64().filter(|m| *m <= 99).unwrap_or(0) as u8,
        hd: v["hd"].as_bool().unwrap_or(false),
        limited: v["limited_edition"].as_bool().unwrap_or(false),
        seasonal: !season_over && v["seasonal"].as_bool().unwrap_or(false),
        season_label: if season_over { None } else { plain_text(&v["season_label"], 40) },
        season_until: if season_over { None } else { season_until(&v["season_until"]) },
        tags,
    }
}

/// A collection's slug as the Store writes it: 1 to 80 letters, digits, `-` and `_`.
pub fn is_slug(text: &str) -> bool {
    (1..=80).contains(&text.len()) && text.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

/// A staff collection (Admin › Store › Merchandising › Collections): its items in staff's order.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Collection {
    pub slug: String,
    pub title: String,
    pub description: Option<String>,
    /// Cosmetic ids, in staff's order.
    pub ids: Vec<String>,
}

/// The `collections` list of a catalog or featured answer, checked: at most 50, each with a slug and a title, at most 300 ids.
pub fn parse_collections(raw: &Value) -> Vec<Collection> {
    let mut out: Vec<Collection> = Vec::new();
    for c in raw.as_array().into_iter().flatten() {
        let Some(slug) = c["slug"].as_str().filter(|s| is_slug(s)) else { continue };
        let Some(title) = plain_text(&c["title"], 80) else { continue };
        if out.len() >= 50 || out.iter().any(|known| known.slug == slug) {
            continue;
        }
        let mut ids: Vec<String> = Vec::new();
        for id in c["cosmetic_ids"].as_array().into_iter().flatten().filter_map(Value::as_str).filter(|id| is_uuid(id)) {
            if ids.len() < MAX_SHOP && !ids.iter().any(|known| known == id) {
                ids.push(id.to_owned());
            }
        }
        out.push(Collection { slug: slug.to_owned(), title, description: plain_text(&c["description"], 300), ids });
    }
    out
}

struct Cached {
    asked_at: u64,
    etag: Option<String>,
    items: Vec<ShopItem>,
    collections: Vec<Collection>,
}

/// By the Store's origin (tests run several Stores in one process).
fn cache() -> &'static Mutex<HashMap<String, Cached>> {
    static CACHE: OnceLock<Mutex<HashMap<String, Cached>>> = OnceLock::new();
    CACHE.get_or_init(Default::default)
}

/// The asset as the inventory checks it: a texture with a well-formed hash, and/or a 3D model with usable files.
fn checked_asset(value: &Value, kind: &str) -> Option<Asset> {
    let mut a: Asset = serde_json::from_value(value.clone()).ok()?;
    if !is_uuid(&a.id) || a.version < 0 {
        return None;
    }
    a.has_texture = !a.url.is_empty() && a.sha256.len() == 64 && a.sha256.bytes().all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f'));
    if !a.has_texture {
        a.animation = None;
    }
    a.model = a.model.take().and_then(|m| m.checked(kind));
    (a.has_texture || a.model.is_some()).then_some(a)
}

/// The money price (`direct_price_minor` + `direct_currency`), both or neither: a whole, non-negative amount (a number, or
/// text the database sent for `numeric`) in a three-letter upper-case currency.
fn money(v: &Value) -> Option<(i64, String)> {
    let minor = match &v["direct_price_minor"] {
        Value::Number(n) => n.as_i64(),
        Value::String(t) => t.trim().parse::<i64>().ok(),
        _ => None,
    }
    .filter(|m| (0..=100_000_000).contains(m))?;
    let currency = v["direct_currency"].as_str().filter(|c| c.len() == 3 && c.bytes().all(|b| b.is_ascii_uppercase()))?;
    Some((minor, currency.to_owned()))
}

/// The catalog as the Store sent it, checked; items Flint can't show are left out. None when it isn't the contract's shape.
pub(crate) fn parse(body: &Value) -> Option<Vec<ShopItem>> {
    if body["schema"].as_i64() != Some(1) {
        return None;
    }
    let mut seen = HashSet::new();
    let items = body["items"]
        .as_array()?
        .iter()
        .filter_map(|v| {
            let cosmetic_id = v["cosmetic_id"].as_str().filter(|id| is_uuid(id))?.to_owned();
            let kind = v["kind"].as_str().and_then(kinds::normalize).filter(|k| kinds::is_known(k))?;
            let name = v["name"].as_str().map(|n| clip(n, 120)).filter(|n| !n.trim().is_empty())?;
            seen.insert(cosmetic_id.clone()).then_some(())?;
            Some(ShopItem {
                slot: kinds::slot_of(&kind).map(str::to_owned),
                slug: v["slug"].as_str().map(|s| clip(s, 80)).unwrap_or_default(),
                price_coins: v["price_coins"].as_i64().filter(|p| *p >= 0),
                direct_price_minor: money(v).map(|m| m.0),
                direct_currency: money(v).map(|m| m.1),
                animated: v["animated"].as_bool().unwrap_or(false),
                asset: checked_asset(&v["asset"], &kind),
                source: "store",
                unlock: None,
                listing: listing(v),
                featured_art: v.get("featured_art").and_then(featured_art),
                cosmetic_id,
                kind,
                name,
            })
        })
        .take(MAX_SHOP)
        .collect();
    Some(items)
}

/// The Store's listed cosmetics (its last answer while it can't be reached; none from a Store without the route).
pub async fn listed(state: &AppState) -> Vec<ShopItem> {
    listed_with_collections(state).await.0
}

/// [`listed`] and the catalog's top-level `collections` (store-api-105.md 7: unfiltered, staff's order).
pub async fn listed_with_collections(state: &AppState) -> (Vec<ShopItem>, Vec<Collection>) {
    let key = state.store.endpoints.origin_key();
    let now = now_millis();
    let etag = {
        let cached = cache().lock().unwrap();
        match cached.get(&key) {
            Some(c) if now.saturating_sub(c.asked_at) < EVERY_MS => return (c.items.clone(), c.collections.clone()),
            Some(c) => c.etag.clone(),
            None => None,
        }
    };
    let answer = send(state, Method::GET, "/api/v1/catalog/cosmetics/", None, None, etag.as_deref()).await;
    let mut cached = cache().lock().unwrap();
    let previous = cached.get(&key).map(|c| (c.items.clone(), c.collections.clone())).unwrap_or_default();
    let ((items, collections), etag) = match answer {
        Ok(raw) if raw.status == 304 && etag.is_some() => (previous, raw.etag.or(etag)),
        Ok(raw) if (200..300).contains(&raw.status) => match parse(&raw.body) {
            Some(items) => ((items, parse_collections(&raw.body["collections"])), raw.etag),
            None => (Default::default(), None),
        },
        Ok(raw) if matches!(raw.status, 404 | 405 | 410 | 501) => (Default::default(), None),
        // Offline, rate limited, unavailable: the last answer, asked again in a minute.
        _ => (previous, etag),
    };
    cached.insert(key, Cached { asked_at: now, etag, items: items.clone(), collections: collections.clone() });
    (items, collections)
}

/// Tests only: the next [`listed`] asks the Store again.
#[cfg(test)]
pub(crate) fn age(state: &AppState) {
    if let Some(c) = cache().lock().unwrap().get_mut(&state.store.endpoints.origin_key()) {
        c.asked_at = 0;
    }
}

/// What a game shows locked: the Store's listed cosmetics and the community rewards, minus what the account owns (`owned`),
/// rewards first among capes as the Store lists them.
pub async fn for_game(state: &AppState, owned: &HashSet<String>) -> Vec<ShopItem> {
    let mut out: Vec<ShopItem> = Vec::new();
    for r in community::catalog(state).await.rewards {
        if owned.contains(&r.cosmetic_id) || out.iter().any(|s| s.cosmetic_id == r.cosmetic_id) {
            continue;
        }
        out.push(ShopItem {
            slot: kinds::slot_of(&r.kind).map(str::to_owned),
            cosmetic_id: r.cosmetic_id,
            slug: r.slug,
            kind: r.kind,
            name: r.name,
            price_coins: None,
            direct_price_minor: None,
            direct_currency: None,
            animated: r.animated,
            source: "reward",
            unlock: Some(r.requirement.kind),
            asset: Some(r.asset),
            listing: Listing::default(),
            featured_art: None,
        });
    }
    for item in listed(state).await {
        if !owned.contains(&item.cosmetic_id) && !out.iter().any(|s| s.cosmetic_id == item.cosmetic_id) {
            out.push(item);
        }
    }
    out.truncate(MAX_SHOP);
    out
}

/// A WebP picture as a PNG the game reads; a PNG as it is.
pub(crate) fn as_png(bytes: Vec<u8>) -> CmdResult<Vec<u8>> {
    if bytes.starts_with(PNG_SIGNATURE) {
        return Ok(bytes);
    }
    crate::partners::game::webp_to_png(&bytes, 512, 512).ok_or_else(|| "This item's picture isn't one Flint can show.".to_owned())
}

/// The PNG picture of a listed item (`id`, which the account doesn't own): its texture, else its thumbnail; checked against
/// the catalog's SHA-256 and kept in Flint's shared cache.
pub async fn art(state: &AppState, id: &str) -> CmdResult<Vec<u8>> {
    let known: Option<Vec<ShopItem>> = {
        let cached = cache().lock().unwrap();
        cached.get(&state.store.endpoints.origin_key()).map(|c| c.items.clone())
    };
    // The launcher shows the Store page from the catalog it kept from its last run (app/src/lib/storeKept.ts), so a card can
    // ask for its picture before this run has the catalog: ask the Store for it first rather than answer "not listed".
    let items = match known {
        Some(items) => items,
        None => listed(state).await,
    };
    if let Some(item) = items.into_iter().find(|i| i.cosmetic_id == id) {
        let asset = item.asset.ok_or("This item has no picture.")?;
        if asset.has_texture {
            return verified_texture(state, &asset).await;
        }
        let thumb = asset.model.as_ref().and_then(|m| m.thumbnail.as_ref()).ok_or("This item has no picture.")?;
        let expected = thumb.bytes.unwrap_or(0) as usize;
        let bytes = verified_download(state, &thumb.url, thumb.cdn_url.as_deref(), &thumb.sha256, model::MAX_THUMBNAIL as usize, |bytes| {
            if bytes.len() != expected {
                return Err("This item's picture isn't the size the Flint Store listed, so Flint didn't use it.".into());
            }
            let webp = bytes.len() > 12 && bytes.starts_with(b"RIFF") && &bytes[8..12] == b"WEBP";
            (bytes.starts_with(PNG_SIGNATURE) || webp).then_some(()).ok_or_else(|| "This item's picture isn't a PNG or WebP image.".to_owned())
        })
        .await?;
        return tokio::task::spawn_blocking(move || as_png(bytes)).await.unwrap_or_else(|_| Err("internal error".into()));
    }
    // A community reward: its texture, as the launcher's Rewards page shows it.
    let url = community::reward_asset(state, id).await?;
    url.strip_prefix("data:image/png;base64,")
        .and_then(|b| STANDARD.decode(b).ok())
        .ok_or_else(|| "This item has no PNG picture.".to_owned())
}

// ---------- the launcher's wardrobe ----------

/// A listed cosmetic as the launcher's wardrobe shows it, locked: the item's shape the inventory has (`asset` without
/// addresses or hashes), with its prices.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct LauncherShopItem {
    pub cosmetic_id: String,
    pub slug: String,
    pub kind: String,
    pub slot: Option<String>,
    pub name: String,
    pub price_coins: Option<i64>,
    pub direct_price_minor: Option<i64>,
    pub direct_currency: Option<String>,
    pub asset: Option<Asset>,
    /// The staff collections it is in, by slug (1.0.5).
    pub collections: Vec<String>,
}

/// The Store's listed cosmetics for sale (community rewards come from `community.rs`), in the launcher's shape.
pub async fn for_launcher(state: &AppState) -> Vec<LauncherShopItem> {
    listed(state)
        .await
        .into_iter()
        .map(|s| LauncherShopItem {
            cosmetic_id: s.cosmetic_id,
            slug: s.slug,
            kind: s.kind,
            slot: s.slot,
            name: s.name,
            price_coins: s.price_coins,
            direct_price_minor: s.direct_price_minor,
            direct_currency: s.direct_currency,
            asset: s.asset,
            collections: s.listing.collections,
        })
        .collect()
}

fn listed_item(state: &AppState, id: &str) -> CmdResult<ShopItem> {
    let cached = cache().lock().unwrap();
    cached
        .get(&state.store.endpoints.origin_key())
        .and_then(|c| c.items.iter().find(|i| i.cosmetic_id == id).cloned())
        .ok_or_else(|| "The Flint Store doesn't list that item.".to_owned())
}

/// Strip `index` of a listed animated cape (PNG bytes), checked against the catalog's hash and size.
pub async fn strip(state: &AppState, id: &str, index: usize, preview: bool) -> CmdResult<Vec<u8>> {
    let animation = listed_item(state, id)?.asset.and_then(|a| a.animation).ok_or("This item isn't animated.")?;
    anim::verified_strip(state, anim::pick(&animation, preview)?, index).await
}

#[tauri::command]
pub async fn store_shop(state: State<'_, AppState>) -> CmdResult<Vec<LauncherShopItem>> {
    Ok(for_launcher(&state).await)
}

/// A listed item's picture as a data URL (its texture, else its thumbnail as a PNG), checked against the catalog.
#[tauri::command]
pub async fn store_shop_asset(state: State<'_, AppState>, cosmetic_id: String) -> CmdResult<String> {
    art(&state, &cosmetic_id).await.map(|bytes| data_url(&bytes))
}

#[tauri::command]
pub async fn store_shop_strip(state: State<'_, AppState>, cosmetic_id: String, index: usize, preview: Option<bool>, warm: Option<bool>) -> CmdResult<tauri::ipc::Response> {
    strip(&state, &cosmetic_id, index, preview.unwrap_or(false)).await.map(|b| anim::strip_response(b, warm))
}
