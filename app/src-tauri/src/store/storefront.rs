//! The 1.0.5 Store pages, for the game (gamelink.rs: `wallet`, `storeCatalog`, `storeHome`, `creators`, `creator`,
//! `storeArt`, `storeBuy`, `giftLink`) and for the launcher (the `store_*` commands at the end). The contract is the 1.0.5
//! in-game store spec ("Game <-> launcher protocol") and the Store's API (store-api-105.md).
//!
//! - **Catalog**: the same `GET /api/v1/catalog/cosmetics/` answer the wardrobe's locked items use (`shop.rs`, one fetch a
//!   minute with its ETag), each item in the game's shape plus its Store-page fields and whether the account owns it.
//! - **Home**: `GET /api/v1/catalog/featured/` (banners, featured ids, collections), public, once a minute with its ETag.
//!   When it errors or isn't there (production until the Store's deploy): no banners, the newest [`FEATURED`] items for
//!   sale, and the catalog's collections. A banner's picture is a `storeArt` id; its `linkUrl` only on the Store's host.
//! - **Creators**: `GET /api/v1/creators/` and `/api/v1/creators/<handle>/`, public, at most once a minute each with their
//!   ETags; the last good answer while the Store can't be reached.
//! - **Pictures** (avatars, banners): the game never sees an address. Each picture is an opaque id (the first 32 hex digits
//!   of its address's SHA-256); `storeArt` downloads it here (https and a public host name only, or the Store's own
//!   origin; at most [`MAX_ART`] bytes; PNG, JPEG or WebP by its first bytes, a WebP turned into a PNG) and keeps it in
//!   Flint's cache folder by that id for a day.
//! - **Buying** with Store Merit: `POST /api/v1/me/coins/buy/` with the account's Store session and a fresh idempotency key
//!   (a UUID) for every Confirm, so a retried request can never buy twice. The Store's refusals reach the game as their
//!   codes. After a purchase the account's inventory is read again (without its ETag), so `cosmetics` lists the item at once.
//! - Tokens are never logged: errors carry codes and fixed messages only.
use super::*;
use crate::partners::game::{safe_link, LinkKind};
use std::sync::OnceLock;

/// Items on the Store's Home page until the website has a featured list.
pub const FEATURED: usize = 8;
/// A creator's avatar or banner, at most.
pub const MAX_ART: usize = 4 * 1024 * 1024;
/// A Merit price Flint passes on, at most.
pub const MAX_PRICE: i64 = 1_000_000_000;
const ART_TIMEOUT: Duration = Duration::from_secs(20);
/// A kept picture is downloaded again after a day (a creator may replace their avatar at the same address).
const ART_FRESH_MS: u64 = 24 * 60 * 60 * 1000;
/// Picture addresses remembered at most (cleared beyond: the next `creators` names them again).
const MAX_ART_URLS: usize = 4096;
const MAX_CREATORS: usize = 200;
const PUBLIC_EVERY_MS: u64 = 60_000;

/// A creator's handle as the Store writes it: 1 to 40 letters, digits, `_`, `-` and `.`, starting with a letter or digit.
pub fn is_handle(text: &str) -> bool {
    (1..=40).contains(&text.len())
        && text.as_bytes()[0].is_ascii_alphanumeric()
        && text.bytes().all(|b| b.is_ascii_alphanumeric() || matches!(b, b'_' | b'-' | b'.'))
}

/// A picture's opaque id: 32 lowercase hex digits.
pub fn is_art_id(text: &str) -> bool {
    text.len() == 32 && text.bytes().all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f'))
}

/// A Minecraft UUID (any spelling) with dashes, as the Store's gift link takes it.
pub fn dashed(uuid: &str) -> Option<String> {
    let hex = canonical(uuid)?;
    Some(format!("{}-{}-{}-{}-{}", &hex[..8], &hex[8..12], &hex[12..16], &hex[16..20], &hex[20..]))
}

// ---------- the catalog ----------

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CreatorRef {
    pub handle: String,
    pub name: String,
}

/// One item as the Store pages show it: the wardrobe's locked item ([`game::GameShopItem`]: id, slug, kind, slot, name,
/// priceCoins, priceMinor, currency, art, animated, animation, model, source, unlock) and the Store-page fields.
#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct StoreItem {
    #[serde(flatten)]
    pub item: game::GameShopItem,
    /// None: one of Flint's own.
    pub creator: Option<CreatorRef>,
    /// The staff collections it is in, by slug (a catalog's or Home's `collections` names them).
    pub collections: Vec<String>,
    /// The first of [`StoreItem::collections`] (the spec's single `collection`), none when in none.
    pub collection: Option<String>,
    /// The Merit price before the markdown (the price itself when it isn't on sale).
    pub list_price: Option<i64>,
    /// The card price before the markdown, in minor units.
    pub list_price_minor: Option<i64>,
    /// 0-99: on sale when above 0.
    pub markdown_percent: u8,
    pub limited: bool,
    pub seasonal: bool,
    pub season_label: Option<String>,
    /// The season's local wall-clock end as the Store wrote it (the app hides the label from then on), none: no end.
    pub season_until: Option<String>,
    pub tags: Vec<String>,
    pub hd: bool,
    pub description: Option<String>,
    pub released_at: Option<String>,
    /// The account owns it (always false without an account, or before its Store sign-in).
    pub owned: bool,
}

fn store_item(s: shop::ShopItem, owned: &HashSet<String>, budget: &mut usize) -> StoreItem {
    let listing = s.listing.clone();
    let is_owned = owned.contains(&s.cosmetic_id);
    let (price, minor) = (s.price_coins, s.direct_price_minor);
    StoreItem {
        item: game::game_shop_item(s, budget),
        creator: listing.creator.map(|(handle, name)| CreatorRef { handle, name }),
        collection: listing.collections.first().cloned(),
        collections: listing.collections,
        list_price: listing.list_price_coins.or(price),
        list_price_minor: listing.list_direct_price_minor.or(minor),
        markdown_percent: listing.markdown_percent,
        limited: listing.limited,
        seasonal: listing.seasonal,
        season_label: listing.season_label,
        season_until: listing.season_until,
        tags: listing.tags,
        hd: listing.hd,
        description: listing.description,
        released_at: listing.released_at,
        owned: is_owned,
    }
}

fn store_items(items: Vec<shop::ShopItem>, owned: &HashSet<String>) -> Vec<StoreItem> {
    let mut budget = game::GAME_SHOP_ANIMATION_BYTES;
    items.into_iter().map(|s| store_item(s, owned, &mut budget)).collect()
}

/// What the account owns, by cosmetic id.
fn owned_ids(inventory: Option<&Inventory>) -> HashSet<String> {
    inventory.map(|i| i.owned.iter().map(|o| o.cosmetic_id.clone()).collect()).unwrap_or_default()
}

/// What the account owns as Flint last heard from the Store (no request).
pub fn owned_cached(state: &AppState, uuid: &str) -> HashSet<String> {
    owned_ids(load_cache(state, uuid).as_ref().map(|c| &c.inventory))
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Catalog {
    pub items: Vec<StoreItem>,
    /// The staff collections (the catalog's top-level list), in staff's order.
    pub collections: Vec<shop::Collection>,
    /// The account is signed in to the Store (otherwise nothing is marked owned and buying asks to sign in in the app).
    pub signed_in: bool,
    /// What it owns is the last list Flint has (the Store couldn't be reached).
    pub stale: bool,
}

/// Every listed cosmetic and community reward, each marked owned or not for `uuid` (none: no account).
pub async fn catalog(state: &AppState, uuid: Option<&str>) -> Catalog {
    let (owned, signed_in, stale) = match uuid {
        Some(uuid) => {
            let view = view(state, uuid, false).await;
            (owned_ids(view.inventory.as_ref()), view.signed_in, view.stale)
        }
        None => (HashSet::new(), false, false),
    };
    let items = store_items(shop::for_game(state, &HashSet::new()).await, &owned);
    let collections = shop::listed_with_collections(state).await.1;
    Catalog { items, collections, signed_in, stale }
}

// ---------- Home ----------

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Banner {
    pub id: String,
    pub title: String,
    pub alt: String,
    /// A picture id for `storeArt` ([`art_id`]), from the banner's `image_url`.
    pub art: String,
    pub width: Option<i64>,
    pub height: Option<i64>,
    /// Where it leads in the Store: a collection (by slug) or an item, each only when this answer lists it.
    pub collection: Option<String>,
    pub link_cosmetic_id: Option<String>,
    /// Any other target, to open in the browser: https on the Store's own host only (otherwise dropped).
    pub link_url: Option<String>,
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct StoreHome {
    pub banners: Vec<Banner>,
    /// Cosmetic ids, in rank order.
    pub featured: Vec<String>,
    pub collections: Vec<shop::Collection>,
    pub rotate_ms: u64,
}

/// How long a banner shows before the next, when the Store doesn't say.
pub const ROTATE_MS: u64 = 6000;
const MAX_BANNERS: usize = 12;

/// A banner's link, kept only when it is https on the Store's own host (or the Store's own origin, as in development).
fn store_link(endpoints: &Endpoints, raw: &str) -> Option<String> {
    let url = Url::parse(raw).ok()?;
    if raw.len() > 2048 || !url.username().is_empty() || url.password().is_some() {
        return None;
    }
    let same_origin = url.origin() == endpoints.store.origin();
    let store_host = url.scheme() == "https" && url.port().is_none() && url.host_str().is_some() && url.host_str() == endpoints.store.host_str();
    (same_origin || store_host).then(|| url.to_string())
}

/// `GET /api/v1/catalog/featured/` (store-api-105.md 6), checked: banners with a picture Flint may download, at most
/// [`MAX_BANNERS`]; featured and collection ids only once each. Err: the route's error code (`not_found` before the deploy).
async fn featured_from_website(state: &AppState) -> CmdResult<StoreHome> {
    let body = public_get(state, "/api/v1/catalog/featured/").await?;
    let collections = shop::parse_collections(&body["collections"]);
    let mut featured: Vec<String> = Vec::new();
    for id in body["featured"].as_array().into_iter().flatten().filter_map(Value::as_str).filter(|id| is_uuid(id)) {
        if featured.len() < shop::MAX_SHOP && !featured.iter().any(|f| f == id) {
            featured.push(id.to_owned());
        }
    }
    let size = |v: &Value| v.as_i64().filter(|n| (1..=16384).contains(n));
    let banners = body["banners"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|b| {
            let id = b["id"].as_str().filter(|id| (1..=64).contains(&id.len()) && id.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'-' || c == b'_'))?;
            Some(Banner {
                id: id.to_owned(),
                title: shop::plain_text(&b["title"], 120).unwrap_or_default(),
                alt: shop::plain_text(&b["alt"], 200).unwrap_or_default(),
                art: b["image_url"].as_str().and_then(|u| art_id(state, u))?,
                width: size(&b["width"]),
                height: size(&b["height"]),
                collection: b["collection"].as_str().filter(|c| shop::is_slug(c)).map(str::to_owned),
                link_cosmetic_id: b["link_cosmetic_id"].as_str().filter(|id| is_uuid(id)).map(str::to_owned),
                link_url: b["link_url"].as_str().and_then(|u| store_link(&state.store.endpoints, u)),
            })
        })
        .take(MAX_BANNERS)
        .collect();
    let rotate_ms = body["rotate_ms"].as_u64().map(|r| r.clamp(2000, 60_000)).unwrap_or(ROTATE_MS);
    Ok(StoreHome { banners, featured, collections, rotate_ms })
}

/// The Store's Home page: the website's featured endpoint; when it errors or isn't there (production until the deploy), no
/// banners, the newest [`FEATURED`] items for sale and the catalog's collections.
pub async fn home(state: &AppState) -> StoreHome {
    if let Ok(home) = featured_from_website(state).await {
        return home;
    }
    let (items, collections) = shop::listed_with_collections(state).await;
    StoreHome { banners: Vec::new(), featured: newest_buyable(&items, FEATURED), collections, rotate_ms: ROTATE_MS }
}

/// The `n` newest items for sale (Merit or card), newest first by `released_at`; undated ones last, in the Store's order.
pub(crate) fn newest_buyable(items: &[shop::ShopItem], n: usize) -> Vec<String> {
    let mut buyable: Vec<&shop::ShopItem> =
        items.iter().filter(|i| i.source == "store" && (i.price_coins.is_some() || i.direct_price_minor.is_some())).collect();
    buyable.sort_by_key(|i| std::cmp::Reverse(i.listing.released_secs.unwrap_or(i64::MIN)));
    buyable.into_iter().take(n).map(|i| i.cosmetic_id.clone()).collect()
}

// ---------- public routes ----------

struct Public {
    asked_at: u64,
    etag: Option<String>,
    body: Value,
}

/// By the Store's origin and path.
fn public_cache() -> &'static Mutex<HashMap<String, Public>> {
    static CACHE: OnceLock<Mutex<HashMap<String, Public>>> = OnceLock::new();
    CACHE.get_or_init(Default::default)
}

/// A public Store route answering `{schema: 1, …}`: asked at most once a minute, with its ETag; its last good answer while
/// the Store can't be reached. Errors are the protocol's codes: `not_found` (404), `offline`, `unavailable`.
async fn public_get(state: &AppState, path: &str) -> CmdResult<Value> {
    let key = format!("{} {path}", state.store.endpoints.origin_key());
    let now = now_millis();
    let (etag, last) = {
        let cache = public_cache().lock().unwrap();
        match cache.get(&key) {
            Some(p) if now.saturating_sub(p.asked_at) < PUBLIC_EVERY_MS => return Ok(p.body.clone()),
            Some(p) => (p.etag.clone(), Some(p.body.clone())),
            None => (None, None),
        }
    };
    let answer = send(state, Method::GET, path, None, None, etag.as_deref()).await;
    let fresh = match answer {
        Ok(raw) if raw.status == 304 && last.is_some() => Ok((last.clone().unwrap_or_default(), raw.etag.or(etag))),
        Ok(raw) if (200..300).contains(&raw.status) && raw.body["schema"].as_i64() == Some(1) => Ok((raw.body, raw.etag)),
        Ok(raw) if raw.status == 404 => {
            public_cache().lock().unwrap().remove(&key);
            return Err("not_found".into());
        }
        Ok(_) | Err(Failure::Invalid | Failure::Refused { .. } | Failure::SignedOut) => Err("unavailable"),
        Err(Failure::Offline) => Err("offline"),
    };
    match fresh {
        Ok((body, etag)) => {
            public_cache().lock().unwrap().insert(key, Public { asked_at: now, etag, body: body.clone() });
            Ok(body)
        }
        // The last good answer, asked again in a minute.
        Err(code) => match last {
            Some(body) => {
                if let Some(p) = public_cache().lock().unwrap().get_mut(&key) {
                    p.asked_at = now;
                }
                Ok(body)
            }
            None => Err(code.into()),
        },
    }
}

/// Tests only: the next [`public_get`] of every route asks the Store again.
#[cfg(test)]
pub(crate) fn age(state: &AppState) {
    let prefix = format!("{} ", state.store.endpoints.origin_key());
    for (key, p) in public_cache().lock().unwrap().iter_mut() {
        if key.starts_with(&prefix) {
            p.asked_at = 0;
        }
    }
}

// ---------- creators ----------

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CreatorLink {
    pub url: String,
    pub label: String,
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Creator {
    pub handle: String,
    pub name: String,
    /// `#rrggbb`, lower case.
    pub accent: Option<String>,
    pub bio: Option<String>,
    /// https links to public hosts only.
    pub links: Vec<CreatorLink>,
    pub item_count: i64,
    /// Picture ids for `storeArt`.
    pub avatar: Option<String>,
    pub banner: Option<String>,
    /// The newest items (at most 3), in the list only.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub preview_ids: Option<Vec<String>>,
    /// The checked addresses behind `avatar` and `banner`: the launcher's page shows them (never sent to a game).
    #[serde(skip)]
    pub avatar_url: Option<String>,
    #[serde(skip)]
    pub banner_url: Option<String>,
}

fn accent(raw: &Value) -> Option<String> {
    raw.as_str().filter(|a| a.len() == 7 && a.starts_with('#') && a[1..].bytes().all(|b| b.is_ascii_hexdigit())).map(str::to_ascii_lowercase)
}

/// A creator as the Store sent it, checked; none without a usable handle.
fn parse_creator(state: &AppState, v: &Value, previews: bool) -> Option<Creator> {
    let handle = v["handle"].as_str().filter(|h| is_handle(h))?.to_owned();
    let links = v["links"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|l| {
            let url = safe_link(l["url"].as_str()?, LinkKind::Url)?;
            let label = shop::plain_text(&l["label"], 40).or_else(|| Url::parse(&url).ok()?.host_str().map(str::to_owned))?;
            Some(CreatorLink { url, label })
        })
        .take(8)
        .collect();
    let preview_ids = previews.then(|| {
        let mut ids: Vec<String> = Vec::new();
        for id in v["preview_items"].as_array().into_iter().flatten().filter_map(|i| i["cosmetic_id"].as_str()).filter(|id| is_uuid(id)) {
            if ids.len() < 3 && !ids.iter().any(|known| known == id) {
                ids.push(id.to_owned());
            }
        }
        ids
    });
    Some(Creator {
        name: shop::plain_text(&v["display_name"], 64).unwrap_or_else(|| handle.clone()),
        accent: accent(&v["accent"]),
        bio: shop::plain_text(&v["bio"], 600),
        links,
        item_count: v["item_count"].as_i64().filter(|n| *n >= 0).unwrap_or(0),
        avatar: v["avatar_url"].as_str().and_then(|u| art_id(state, u)),
        banner: v["banner_url"].as_str().and_then(|u| art_id(state, u)),
        avatar_url: v["avatar_url"].as_str().and_then(|u| art_url(&state.store.endpoints, u)).map(|u| u.to_string()),
        banner_url: v["banner_url"].as_str().and_then(|u| art_url(&state.store.endpoints, u)).map(|u| u.to_string()),
        preview_ids,
        handle,
    })
}

/// Every creator the Store lists (none from a Store without the route).
pub async fn creators(state: &AppState) -> CmdResult<Vec<Creator>> {
    Ok(creators_listed(state).await?.unwrap_or_default())
}

/// The Store's creators; none when the Store has no creators route (a 404: production before the deploy).
pub async fn creators_listed(state: &AppState) -> CmdResult<Option<Vec<Creator>>> {
    let body = match public_get(state, "/api/v1/creators/").await {
        Ok(body) => body,
        Err(code) if code == "not_found" => return Ok(None),
        Err(code) => return Err(code),
    };
    let mut out: Vec<Creator> = Vec::new();
    for c in body["creators"].as_array().into_iter().flatten().filter_map(|c| parse_creator(state, c, true)) {
        if out.len() < MAX_CREATORS && !out.iter().any(|known| known.handle.eq_ignore_ascii_case(&c.handle)) {
            out.push(c);
        }
    }
    Ok(Some(out))
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Section {
    pub title: String,
    pub ids: Vec<String>,
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CreatorPage {
    pub creator: Creator,
    /// Newest first, as the Store lists them.
    pub items: Vec<StoreItem>,
    pub featured: Vec<String>,
    pub sections: Vec<Section>,
}

/// One creator's page: their items (marked owned from `owned`), featured ids and sections, each id one of the items.
pub async fn creator_page(state: &AppState, handle: &str, owned: &HashSet<String>) -> CmdResult<CreatorPage> {
    if !is_handle(handle) {
        return Err("bad request".into());
    }
    let body = public_get(state, &format!("/api/v1/creators/{handle}/")).await?;
    let creator = parse_creator(state, &body["creator"], false).filter(|c| c.handle.eq_ignore_ascii_case(handle)).ok_or("unavailable")?;
    // Their pictures come from the catalog (`cosmeticArt`), so it is read first.
    shop::listed(state).await;
    let items = shop::parse(&json!({ "schema": 1, "items": body["cosmetics"] })).unwrap_or_default();
    let known: HashSet<String> = items.iter().map(|i| i.cosmetic_id.clone()).collect();
    let ids = |raw: &Value, max: usize| -> Vec<String> {
        let mut out: Vec<String> = Vec::new();
        for id in raw.as_array().into_iter().flatten().filter_map(Value::as_str).filter(|id| known.contains(*id)) {
            if out.len() < max && !out.iter().any(|o| o == id) {
                out.push(id.to_owned());
            }
        }
        out
    };
    let featured = ids(&body["featured"], 24);
    let sections = body["sections"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|s| Some(Section { title: shop::plain_text(&s["title"], 60)?, ids: ids(&s["cosmetic_ids"], 60) }))
        .filter(|s| !s.ids.is_empty())
        .take(12)
        .collect();
    Ok(CreatorPage { creator, items: store_items(items, owned), featured, sections })
}

// ---------- pictures ----------

/// Picture id → its address.
fn art_urls() -> &'static Mutex<HashMap<String, String>> {
    static URLS: OnceLock<Mutex<HashMap<String, String>>> = OnceLock::new();
    URLS.get_or_init(Default::default)
}

/// An address a picture may come from: https on a public host name (no IP, user, password or port), or the Store's own origin.
fn art_url(endpoints: &Endpoints, raw: &str) -> Option<Url> {
    let url = Url::parse(raw).ok()?;
    if raw.len() > 2048 || !url.username().is_empty() || url.password().is_some() {
        return None;
    }
    if url.origin() == endpoints.store.origin() {
        return Some(url);
    }
    safe_link(raw, LinkKind::Url).and_then(|link| Url::parse(&link).ok())
}

/// The opaque id a game asks `storeArt` for: none for an address Flint wouldn't download.
pub fn art_id(state: &AppState, raw: &str) -> Option<String> {
    let url = art_url(&state.store.endpoints, raw)?;
    let id = hex::encode(Sha256::digest(url.as_str().as_bytes()))[..32].to_owned();
    let mut urls = art_urls().lock().unwrap();
    if urls.len() >= MAX_ART_URLS && !urls.contains_key(&id) {
        urls.clear();
    }
    urls.insert(id.clone(), url.to_string());
    Some(id)
}

/// A picture as the game reads it: a PNG or JPEG as it is.
fn typed(bytes: Vec<u8>) -> Option<(&'static str, Vec<u8>)> {
    match crate::partners::media::content_type(&bytes)? {
        "image/png" => Some(("png", bytes)),
        "image/jpeg" => Some(("jpeg", bytes)),
        _ => None,
    }
}

async fn download(state: &AppState, url: &str) -> CmdResult<(&'static str, Vec<u8>)> {
    let response = state.http.get(url).timeout(ART_TIMEOUT).send().await.map_err(|_| "offline".to_owned())?;
    // A redirect may not lead anywhere a picture couldn't come from.
    if art_url(&state.store.endpoints, response.url().as_str()).is_none() {
        return Err("unavailable".into());
    }
    match response.status().as_u16() {
        200..=299 => {}
        404 | 410 => return Err("not_found".into()),
        _ => return Err("unavailable".into()),
    }
    let bytes = read_capped(response, MAX_ART).await.map_err(|f| if f == Failure::Offline { "offline" } else { "too_large" }.to_owned())?;
    tokio::task::spawn_blocking(move || crate::showcase::game::for_game(bytes)).await.ok().flatten().ok_or_else(|| "not_an_image".to_owned())
}

/// The picture `id` names (`png` or `jpeg`, and its bytes): Flint's copy from the last day, else downloaded and kept; an
/// older copy when the download fails.
pub async fn art(state: &AppState, id: &str) -> CmdResult<(&'static str, Vec<u8>)> {
    if !is_art_id(id) {
        return Err("bad request".into());
    }
    let mut url = art_urls().lock().unwrap().get(id).cloned();
    if url.is_none() {
        // A launcher restarted since the game read the list: the list names its pictures again.
        let _ = creators(state).await;
        url = art_urls().lock().unwrap().get(id).cloned();
    }
    let url = url.ok_or("not_found")?;
    let path = state.paths.cache().join("store-art").join(id);
    let age = std::fs::metadata(&path).ok().and_then(|m| m.modified().ok()).and_then(|m| m.elapsed().ok());
    if age.is_some_and(|a| (a.as_millis() as u64) < ART_FRESH_MS) {
        if let Some(found) = std::fs::read(&path).ok().and_then(typed) {
            return Ok(found);
        }
    }
    match download(state, &url).await {
        Ok(found) => {
            if let Some(dir) = path.parent() {
                let _ = std::fs::create_dir_all(dir);
            }
            let _ = std::fs::write(&path, &found.1);
            Ok(found)
        }
        Err(code) => std::fs::read(&path).ok().and_then(typed).ok_or(code),
    }
}

/// `storeArt`'s answer: `{png}` for a PNG (base64), and always `{type, data}` (a JPEG avatar comes as `type: "jpeg"`).
pub fn art_reply(kind: &str, bytes: &[u8]) -> Value {
    let data = STANDARD.encode(bytes);
    if kind == "png" {
        json!({ "png": data, "type": kind, "data": data })
    } else {
        json!({ "type": kind, "data": data })
    }
}

// ---------- Merit ----------

/// The account's Store Merit, the balance the launcher's Store page shows (`GET /me/wallet/`): `{merits, stale}`; the last
/// balance Flint has (`stale: true`) when the Store can't be reached. `account`: not signed in to the Store.
pub async fn merits(state: &AppState, uuid: &str) -> CmdResult<Value> {
    let session = session_for_action(state, uuid).map_err(|_| "account".to_owned())?;
    let failure = match call(state, Method::GET, "/api/v1/me/wallet/", Some(&session.token), None, None).await {
        Ok(answer) => {
            let wallet: Wallet = serde_json::from_value(answer.body).map_err(|_| "unavailable".to_owned())?;
            let balance = wallet.balance.or_else(|| load_cache(state, uuid).and_then(|c| c.inventory.balance)).unwrap_or(0);
            return Ok(json!({ "merits": balance, "stale": false }));
        }
        Err(Failure::SignedOut) => {
            action_failure(state, uuid, Failure::SignedOut);
            return Err("account".into());
        }
        Err(failure) => failure,
    };
    match load_cache(state, uuid).and_then(|c| c.inventory.balance) {
        Some(balance) => Ok(json!({ "merits": balance, "stale": true })),
        None if failure == Failure::Offline => Err("offline".into()),
        None => Err("unavailable".into()),
    }
}

// ---------- buying ----------

/// An idempotency key the Store takes: `[\w-]{8,128}`.
pub fn is_idempotency_key(text: &str) -> bool {
    (8..=128).contains(&text.len()) && text.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
}

/// A fresh random UUID (v4): the idempotency key of one Confirm.
pub fn idempotency_key() -> String {
    let mut b: [u8; 16] = rand::random();
    b[6] = (b[6] & 0x0f) | 0x40;
    b[8] = (b[8] & 0x3f) | 0x80;
    let h = hex::encode(b);
    format!("{}-{}-{}-{}-{}", &h[..8], &h[8..12], &h[12..16], &h[16..20], &h[20..])
}

/// Forgets the inventory copy's ETag, so the next read is the Store's whole answer (a purchase is in it at once).
fn forget_inventory_etag(state: &AppState, uuid: &str) {
    let path = cache_path(state, uuid);
    if let Some(mut file) = read_json_opt::<CacheFile>(&path) {
        file.etag = None;
        let _ = write_json(&path, &file);
    }
}

/// The inventory read again after a purchase.
async fn refreshed(state: &AppState, uuid: &str) -> StoreView {
    forget_inventory_etag(state, uuid);
    view(state, uuid, false).await
}

/// A purchase's answer for the game and the launcher, and the inventory read after it (for the launcher's Store page).
pub struct Bought {
    pub reply: Value,
    pub view: Option<StoreView>,
}

fn refused(code: &str, message: &str) -> Value {
    json!({ "ok": false, "error": code, "message": message })
}

/// Buys `id` with Store Merit for `uuid` at `expected` (the price the player saw). Success:
/// `{ok: true, balance, orderId, replay}`. Refused: `{ok: false, error, message}` with `error` one of `insufficient_coins`
/// (+ `balance`), `price_changed` (+ `price`), `already_owned`, `not_for_sale`, `gift_requires_cart`, `invalid`,
/// `rate_limited`, `account` (not signed in to the Store), `offline`, `unavailable`.
pub async fn buy(state: &AppState, uuid: &str, id: &str, expected: Option<i64>, key: Option<&str>) -> Bought {
    let done = |reply: Value| Bought { reply, view: None };
    if !is_uuid(id) || expected.is_some_and(|p| !(0..=MAX_PRICE).contains(&p)) || key.is_some_and(|k| !is_idempotency_key(k)) {
        return done(refused("invalid", "That isn't a Flint Store item or price."));
    }
    let session = match session_for_action(state, uuid) {
        Ok(session) => session,
        Err(_) => return done(refused("account", game::SIGN_IN_IN_APP)),
    };
    // The launcher's dialog keeps one key (a retry after `price_changed` reuses it); a game's Confirm gets a fresh one.
    let key = key.map_or_else(idempotency_key, str::to_owned);
    let mut body = json!({ "cosmeticId": id, "idempotencyKey": key });
    if let Some(price) = expected {
        body["expectedPrice"] = json!(price);
    }
    let raw = match send(state, Method::POST, "/api/v1/me/coins/buy/", Some(&session.token), Some(body), None).await {
        Ok(raw) => raw,
        Err(Failure::Offline) => return done(refused("offline", OFFLINE)),
        Err(_) => return done(refused("unavailable", "The Flint Store isn't available right now. Try again in a few minutes.")),
    };
    let number = |v: &Value| v.as_i64().or_else(|| v.as_str().and_then(|s| s.trim().parse().ok()));
    match (raw.status, error_code(&raw.body).as_str()) {
        (200..=299, _) if raw.body["ok"] == true => {
            let view = refreshed(state, uuid).await;
            let balance = number(&raw.body["balance"]).or_else(|| view.inventory.as_ref().and_then(|i| i.balance));
            let order = raw.body["order_id"].as_str().map(|o| clip(o, 64));
            let reply = json!({ "ok": true, "balance": balance, "orderId": order, "replay": raw.body["replay"] == true });
            Bought { reply, view: Some(view) }
        }
        (401, _) => {
            action_failure(state, uuid, Failure::SignedOut);
            done(refused("account", SIGN_IN_AGAIN))
        }
        (409, "insufficient_coins") => {
            let mut reply = refused("insufficient_coins", "You don't have enough Merit for this item.");
            reply["balance"] = json!(number(&raw.body["balance"]));
            done(reply)
        }
        (409, "price_changed") => {
            let mut reply = refused("price_changed", "This item's price changed. Check the new price and confirm again.");
            reply["price"] = json!(number(&raw.body["price_coins"]));
            done(reply)
        }
        (409, "already_owned") => {
            // The inventory may be behind the Store: read it again, so the item shows as owned.
            let view = refreshed(state, uuid).await;
            Bought { reply: refused("already_owned", "You already own this item."), view: Some(view) }
        }
        (409, "not_for_sale") => done(refused("not_for_sale", "This item can't be bought with Merit right now.")),
        (400, "gift_requires_cart") => done(refused("gift_requires_cart", "Gifts are bought in the Flint Store's cart.")),
        (400, _) => done(refused("invalid", "The Flint Store didn't accept that purchase.")),
        (429, _) => done(refused("rate_limited", "Too many purchases for now. Wait a minute and try again.")),
        _ => done(refused("unavailable", "The Flint Store isn't available right now. Try again in a few minutes.")),
    }
}

// ---------- gifts ----------

/// The Store page that gifts listed item `id` (to the player `to`, a Minecraft UUID; none: the item's page, whose Gift
/// button picks the friend).
pub async fn gift_link(state: &AppState, id: &str, to: Option<&str>) -> CmdResult<String> {
    if !is_uuid(id) {
        return Err("bad request".into());
    }
    let to = match to {
        Some(to) => Some(dashed(to).ok_or("bad request")?),
        None => None,
    };
    let slug = shop::listed(state).await.into_iter().find(|i| i.cosmetic_id == id).map(|i| i.slug).filter(|s| !s.is_empty()).ok_or("not_found")?;
    let mut url = state.store.endpoints.store.clone();
    url.path_segments_mut().map_err(|_| "unavailable".to_owned())?.clear().extend(["cosmetics", slug.as_str(), ""]);
    if let Some(to) = to {
        url.query_pairs_mut().append_pair("for", "gift").append_pair("to", &to);
    }
    Ok(url.to_string())
}

// ---------- the launcher's commands ----------

/// An account the launcher names, in Flint's form.
fn account(state: &AppState, uuid: Option<String>) -> CmdResult<Option<String>> {
    uuid.map(|u| flint_account(state, &u).map(|(id, _)| id)).transpose()
}

/// The catalog with what `uuid` owns (none: nothing marked owned).
#[tauri::command]
pub async fn store_catalog(state: State<'_, AppState>, uuid: Option<String>) -> CmdResult<Catalog> {
    let uuid = account(&state, uuid)?;
    Ok(catalog(&state, uuid.as_deref()).await)
}

/// Home for the launcher: as the game's, but each banner's `art` (and `imageUrl`) is the picture itself, a data URL
/// (downloaded, checked and kept as for `storeArt`); null when it couldn't be had.
#[tauri::command]
pub async fn store_home(state: State<'_, AppState>) -> CmdResult<Value> {
    let home = home(&state).await;
    let pictures = futures_util::future::join_all(home.banners.iter().map(|b| art(&state, &b.art))).await;
    let mut out = serde_json::to_value(&home).map_err(|_| "internal error".to_owned())?;
    if let Some(banners) = out["banners"].as_array_mut() {
        for (banner, picture) in banners.iter_mut().zip(pictures) {
            let data = picture.ok().map(|(kind, bytes)| format!("data:image/{kind};base64,{}", STANDARD.encode(bytes)));
            banner["art"] = json!(data);
            banner["imageUrl"] = json!(data);
        }
    }
    Ok(out)
}

/// A creator for the launcher's page: the game's shape with `avatarUrl`/`bannerUrl` (the checked https addresses: the
/// window's CSP allows https pictures) and `previewItems` (the catalog's items for `previewIds`).
fn launcher_creator(creator: &Creator, catalog: &[StoreItem]) -> Value {
    let mut v = serde_json::to_value(creator).unwrap_or_default();
    v["avatarUrl"] = json!(creator.avatar_url);
    v["bannerUrl"] = json!(creator.banner_url);
    v["displayName"] = json!(creator.name);
    if let Some(ids) = &creator.preview_ids {
        v["previewItems"] = json!(ids.iter().filter_map(|id| catalog.iter().find(|i| &i.item.id == id)).collect::<Vec<_>>());
    }
    v
}

/// `{available, creators}`: `available` false when the Store has no creators route, or can't be reached now (the launcher
/// hides Partners then). Never an error.
#[tauri::command]
pub async fn store_creators(state: State<'_, AppState>) -> CmdResult<Value> {
    let listed = creators_listed(&state).await.ok().flatten();
    let catalog = store_items(shop::for_game(&state, &HashSet::new()).await, &HashSet::new());
    let available = listed.is_some();
    let creators: Vec<Value> = listed.unwrap_or_default().iter().map(|c| launcher_creator(c, &catalog)).collect();
    Ok(json!({ "available": available, "creators": creators }))
}

/// One creator's page (`creator`, `items`, `featured`, `sections` with `ids`). Errors: `not_found`, `offline`,
/// `unavailable`, `bad request`. `uuid`: mark what that account owns.
#[tauri::command]
pub async fn store_creator(state: State<'_, AppState>, handle: String, uuid: Option<String>) -> CmdResult<Value> {
    let owned = account(&state, uuid)?.map(|u| owned_cached(&state, &u)).unwrap_or_default();
    let page = creator_page(&state, &handle, &owned).await?;
    let mut out = serde_json::to_value(&page).map_err(|_| "internal error".to_owned())?;
    out["creator"] = launcher_creator(&page.creator, &[]);
    Ok(out)
}

/// A creator's avatar or banner (an id from `creators`) as a data URL.
#[tauri::command]
pub async fn store_art(state: State<'_, AppState>, id: String) -> CmdResult<String> {
    let (kind, bytes) = art(&state, &id).await?;
    Ok(format!("data:image/{kind};base64,{}", STANDARD.encode(bytes)))
}

/// Buys with Store Merit; the answer is [`buy`]'s (never an Err: `ok` says), with `signed_out` where a game hears
/// `account`. `idempotency_key`: the dialog's own key (`[\w-]{8,128}`), reused for its retries; none: a fresh one.
#[tauri::command]
pub async fn store_buy(
    app: AppHandle,
    state: State<'_, AppState>,
    uuid: String,
    cosmetic_id: String,
    expected_price: Option<i64>,
    idempotency_key: Option<String>,
) -> CmdResult<Value> {
    let Ok((uuid, _)) = flint_account(&state, &uuid) else {
        return Ok(refused("signed_out", "That account isn't signed in to Flint any more."));
    };
    let mut bought = buy(&state, &uuid, &cosmetic_id, expected_price, idempotency_key.as_deref()).await;
    if let Some(view) = &bought.view {
        announce(&app, view);
    }
    if bought.reply["error"] == "account" {
        bought.reply["error"] = json!("signed_out");
    }
    Ok(bought.reply)
}

#[tauri::command]
pub async fn store_gift_link(state: State<'_, AppState>, cosmetic_id: String, to: Option<String>) -> CmdResult<String> {
    gift_link(&state, &cosmetic_id, to.as_deref()).await
}
