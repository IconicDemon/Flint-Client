//! The 1.0.5 Store pages (storefront.rs) against the fake Store (fake.rs).
use super::fake::dashed;
use super::storefront::*;
use super::tests::{owned, rig, Rig, ALEX, STEVE};
use super::*;

fn priced(rig: &Rig) {
    rig.fake.with(|w| {
        w.catalog = true;
        w.prices.insert(rig.ember.clone(), 300);
        w.prices.insert(rig.frost.clone(), 500);
    });
}

fn balance(rig: &Rig, uuid: &str, merits: i64) {
    rig.fake.with(|w| w.players.entry(dashed(uuid)).or_default().balance = merits);
}

#[tokio::test]
async fn the_catalog_carries_the_store_pages_fields_and_what_the_account_owns() {
    let rig = rig().await;
    priced(&rig);
    rig.fake.with(|w| {
        w.listing.insert(
            rig.frost.clone(),
            json!({ "creator": { "handle": "ember_studio", "display_name": "Ember Studio", "avatar_url": null }, "collections": ["winter", "bad slug!", "winter"],
                "markdown_percent": 20, "list_price_coins": 625, "limited_edition": true, "seasonal": true, "season_label": "Winter 2026",
                "tags": ["fire", "fire", ""], "released_at": "2026-11-01T10:00:00Z", "description": "Cold.\nVery cold.", "hd": true }),
        );
        w.collections = vec![json!({ "slug": "winter", "title": "Winter", "description": null, "cosmetic_ids": [rig.frost, "not-a-uuid"] }), json!({ "slug": "no title" })];
    });
    rig.sign_in(STEVE).await;
    rig.grant(STEVE, &rig.ember);
    let catalog = catalog(&rig.state, Some(STEVE)).await;
    assert!(catalog.signed_in && !catalog.stale);
    let ember = catalog.items.iter().find(|i| i.item.id == rig.ember).expect("owned items are listed too");
    assert!(ember.owned);
    assert_eq!((ember.list_price, ember.markdown_percent, ember.creator.as_ref()), (Some(300), 0, None), "no markdown: the list price is the price");
    let frost = catalog.items.iter().find(|i| i.item.id == rig.frost).unwrap();
    assert!(!frost.owned && frost.limited && frost.seasonal && frost.hd);
    assert_eq!((frost.item.price_coins, frost.list_price, frost.markdown_percent), (Some(500), Some(625), 20));
    assert_eq!(frost.creator, Some(CreatorRef { handle: "ember_studio".into(), name: "Ember Studio".into() }));
    assert_eq!((frost.collections.clone(), frost.collection.as_deref()), (vec!["winter".to_owned()], Some("winter")));
    assert_eq!(frost.tags, vec!["fire".to_owned()]);
    assert_eq!(frost.description.as_deref(), Some("Cold. Very cold."));
    assert_eq!(catalog.collections, vec![shop::Collection { slug: "winter".into(), title: "Winter".into(), description: None, ids: vec![rig.frost.clone()] }]);
    // The protocol's names.
    let wire = serde_json::to_value(&catalog).unwrap();
    let item = wire["items"].as_array().unwrap().iter().find(|i| i["id"] == rig.frost.as_str()).unwrap().clone();
    for key in ["id", "kind", "priceCoins", "art", "creator", "collection", "collections", "listPrice", "markdownPercent", "limited", "seasonal", "tags", "owned"] {
        assert!(item.get(key).is_some(), "{key} in {item}");
    }
    assert_eq!(wire["collections"][0]["ids"][0], rig.frost.as_str());
    // The launcher's wardrobe list has the collections too.
    let launcher = shop::for_launcher(&rig.state).await;
    assert_eq!(launcher.iter().find(|i| i.cosmetic_id == rig.frost).unwrap().collections, vec!["winter".to_owned()]);

    // Without an account (or a Store sign-in) nothing is owned.
    let anonymous = super::storefront::catalog(&rig.state, None).await;
    assert!(!anonymous.signed_in && anonymous.items.iter().all(|i| !i.owned));
    assert!(!super::storefront::catalog(&rig.state, Some(ALEX)).await.signed_in);
}

#[tokio::test]
async fn home_is_the_featured_endpoint_or_else_the_newest_items_for_sale() {
    let rig = rig().await;
    priced(&rig);
    let third = rig.fake.with(|w| {
        let id = w.add_cosmetic("third-cape", "cape", b"\x89PNG\r\n\x1a\nthird");
        w.prices.insert(id.clone(), 50);
        w.listing.insert(rig.frost.clone(), json!({ "released_at": "2026-11-10T00:00:00Z" }));
        w.listing.insert(id.clone(), json!({ "released_at": "2026-11-12T00:00:00Z" }));
        w.featured_down = true;
        id
    });
    // 503: the fallback, newest first, undated last.
    let fallback = home(&rig.state).await;
    assert!(fallback.banners.is_empty());
    assert_eq!(fallback.featured, vec![third.clone(), rig.frost.clone(), rig.ember.clone()]);
    assert_eq!(fallback.rotate_ms, ROTATE_MS);
    // 404 (production before the deploy): the same.
    rig.fake.with(|w| w.featured_down = false);
    assert_eq!(home(&rig.state).await.featured.len(), 3);

    let base = rig.fake.with(|w| w.base.clone());
    rig.fake.with(|w| {
        w.files.insert("/banners/winter.png".into(), b"\x89PNG\r\n\x1a\nbanner".to_vec());
        w.featured = Some(json!({
            "banners": [
                { "id": "b1", "title": "Winter", "alt": "Snowy capes", "image_url": format!("{base}/banners/winter.png"), "width": 1920, "height": 1080,
                  "link_url": format!("{base}/cosmetics/?collection=winter"), "collection": "winter", "link_cosmetic_id": null },
                { "id": "b2", "title": "Partner", "alt": "", "image_url": format!("{base}/banners/winter.png"), "width": 1920, "height": 1080,
                  "link_url": "https://partner.example.com/sale", "collection": null, "link_cosmetic_id": rig.frost },
                { "id": "b3", "title": "No picture", "image_url": "http://10.0.0.5/x.png" }
            ],
            "featured": [rig.frost, rig.frost, "nope", rig.ember],
            "collections": [{ "slug": "winter", "title": "Winter", "description": "Cold ones", "cosmetic_ids": [rig.frost] }],
            "rotate_ms": 8000
        }));
    });
    let home = home(&rig.state).await;
    assert_eq!(home.featured, vec![rig.frost.clone(), rig.ember.clone()]);
    assert_eq!(home.rotate_ms, 8000);
    assert_eq!(home.collections[0].description.as_deref(), Some("Cold ones"));
    assert_eq!(home.banners.len(), 2, "a banner without a picture Flint may download is left out");
    let (b1, b2) = (&home.banners[0], &home.banners[1]);
    assert_eq!((b1.collection.as_deref(), b1.width, b1.alt.as_str()), (Some("winter"), Some(1920), "Snowy capes"));
    assert_eq!(b1.link_url.as_deref(), Some(format!("{base}/cosmetics/?collection=winter").as_str()), "a link on the Store is kept");
    assert_eq!((b2.link_url.as_deref(), b2.link_cosmetic_id.as_deref()), (None, Some(rig.frost.as_str())), "another host's link is dropped");
    assert!(is_art_id(&b1.art));
    let (kind, bytes) = art(&rig.state, &b1.art).await.unwrap();
    assert_eq!((kind, bytes.as_slice()), ("png", b"\x89PNG\r\n\x1a\nbanner".as_slice()));
    let wire = serde_json::to_value(&home).unwrap();
    for key in ["id", "title", "alt", "art", "width", "height", "collection", "linkCosmeticId", "linkUrl"] {
        assert!(wire["banners"][0].get(key).is_some(), "{key}");
    }
    assert!(wire.get("rotateMs").is_some());
}

#[tokio::test]
async fn creators_their_pages_and_pictures() {
    let rig = rig().await;
    priced(&rig);
    assert!(creators(&rig.state).await.unwrap().is_empty(), "a Store without the route lists no creators");
    let base = rig.fake.with(|w| w.base.clone());
    let avatar = b"\x89PNG\r\n\x1a\navatar".to_vec();
    rig.fake.with(|w| {
        w.files.insert("/avatars/ember.png".into(), avatar.clone());
        w.creators = Some(vec![
            json!({ "handle": "ember_studio", "display_name": "Ember Studio", "avatar_url": format!("{base}/avatars/ember.png"), "banner_url": "http://evil.example/b.png",
                "accent": "#FF7A1A", "bio": "Capes.", "item_count": 2,
                "links": [{ "url": "https://youtube.com/@ember", "label": "YouTube" }, { "url": "http://insecure.example", "label": "x" }, { "url": "javascript:alert(1)", "label": "y" }],
                "preview_items": [{ "cosmetic_id": rig.frost }, { "cosmetic_id": rig.ember }] }),
            json!({ "handle": "../etc", "display_name": "Bad" }),
        ]);
        w.creator_pages.insert(
            "ember_studio".into(),
            json!({ "creator": { "handle": "ember_studio", "display_name": "Ember Studio", "accent": "#ff7a1a", "item_count": 2 },
                "cosmetics": [{ "cosmetic_id": rig.frost, "slug": "frost-cape", "kind": "cape", "name": "Frost", "price_coins": 500 },
                              { "cosmetic_id": rig.ember, "slug": "ember-cape", "kind": "cape", "name": "Ember", "price_coins": 300 }],
                "featured": [rig.frost, "00000000-0000-4000-8000-0000000000ff"],
                "sections": [{ "title": "Capes", "cosmetic_ids": [rig.ember, rig.frost] }, { "title": "Empty", "cosmetic_ids": [] }] }),
        );
    });
    storefront::age(&rig.state);
    let list = creators(&rig.state).await.unwrap();
    assert_eq!(list.len(), 1, "a creator without a usable handle is left out");
    let c = &list[0];
    assert_eq!((c.name.as_str(), c.accent.as_deref(), c.item_count), ("Ember Studio", Some("#ff7a1a"), 2));
    assert_eq!(c.links, vec![CreatorLink { url: "https://youtube.com/@ember".into(), label: "YouTube".into() }], "https links to public hosts only");
    assert_eq!(c.preview_ids.as_deref(), Some([rig.frost.clone(), rig.ember.clone()].as_slice()));
    assert!(c.banner.is_none(), "a picture Flint wouldn't download gets no id");
    let wire = serde_json::to_value(c).unwrap();
    for key in ["handle", "name", "accent", "bio", "links", "itemCount", "avatar", "banner", "previewIds"] {
        assert!(wire.get(key).is_some(), "{key}");
    }
    assert!(!wire.to_string().contains("/avatars/"), "the game never sees a picture's address");

    // The avatar, downloaded once and then from Flint's copy.
    let id = c.avatar.clone().unwrap();
    assert_eq!(art(&rig.state, &id).await.unwrap(), ("png", avatar.clone()));
    assert_eq!(art(&rig.state, &id).await.unwrap().1, avatar);
    assert_eq!(rig.fake.with(|w| w.count("GET /avatars/ember.png 200")), 1);
    assert_eq!(art(&rig.state, &"0".repeat(32)).await.unwrap_err(), "not_found");
    assert_eq!(art(&rig.state, "../../x").await.unwrap_err(), "bad request");
    let reply = art_reply("png", &avatar);
    assert_eq!((reply["png"].is_string(), reply["type"].as_str()), (true, Some("png")));
    assert!(art_reply("jpeg", b"\xff\xd8\xff").get("png").is_none(), "a JPEG isn't sent as a PNG");

    // The page: its items, featured and sections only with ids it lists; empty sections dropped.
    rig.sign_in(STEVE).await;
    rig.grant(STEVE, &rig.ember);
    view(&rig.state, STEVE, false).await;
    let page = creator_page(&rig.state, "ember_studio", &owned_cached(&rig.state, STEVE)).await.unwrap();
    assert_eq!(page.items.len(), 2);
    assert!(page.items.iter().find(|i| i.item.id == rig.ember).unwrap().owned);
    assert_eq!(page.featured, vec![rig.frost.clone()]);
    assert_eq!(page.sections, vec![Section { title: "Capes".into(), ids: vec![rig.ember.clone(), rig.frost.clone()] }]);
    assert!(serde_json::to_value(&page.creator).unwrap().get("previewIds").is_none());
    assert_eq!(creator_page(&rig.state, "nobody", &HashSet::new()).await.unwrap_err(), "not_found");
    assert_eq!(creator_page(&rig.state, "../me", &HashSet::new()).await.unwrap_err(), "bad request");

    // The Store gone: the last answer.
    storefront::age(&rig.state);
    rig.fake.with(|w| w.offline = true);
    assert_eq!(creators(&rig.state).await.unwrap().len(), 1);
}

#[tokio::test]
async fn buying_with_merit_sends_a_fresh_key_and_the_item_is_owned_at_once() {
    let rig = rig().await;
    priced(&rig);
    rig.sign_in(STEVE).await;
    balance(&rig, STEVE, 1000);
    assert!(game::cosmetics(&rig.state, STEVE).await.unwrap().items.is_empty());

    let bought = buy(&rig.state, STEVE, &rig.frost, Some(500), None).await;
    assert_eq!((bought.reply["ok"].as_bool(), bought.reply["balance"].as_i64(), bought.reply["replay"].as_bool()), (Some(true), Some(500), Some(false)), "{}", bought.reply);
    assert!(bought.reply["orderId"].as_str().is_some_and(is_uuid));
    assert!(bought.view.is_some_and(|v| owned(&v).contains(&"frost-cape".to_owned())));
    let shown = game::cosmetics(&rig.state, STEVE).await.unwrap();
    assert!(shown.items.iter().any(|i| i.id == rig.frost), "`cosmetics` lists it at once");
    assert!(shown.shop.iter().all(|s| s.id != rig.frost), "and no longer locked");

    let again = buy(&rig.state, STEVE, &rig.frost, Some(500), None).await.reply;
    assert_eq!((again["ok"].as_bool(), again["error"].as_str()), (Some(false), Some("already_owned")));
    let changed = buy(&rig.state, STEVE, &rig.ember, Some(1), None).await.reply;
    assert_eq!((changed["error"].as_str(), changed["price"].as_i64()), (Some("price_changed"), Some(300)));
    balance(&rig, STEVE, 10);
    let poor = buy(&rig.state, STEVE, &rig.ember, Some(300), None).await.reply;
    assert_eq!((poor["error"].as_str(), poor["balance"].as_i64()), (Some("insufficient_coins"), Some(10)));
    assert!(poor["message"].is_string());
    let unknown = buy(&rig.state, STEVE, "00000000-0000-4000-8000-0000000000ff", None, None).await.reply;
    assert_eq!(unknown["error"], "not_for_sale");

    // Every Confirm had its own UUID key, and the price the player saw.
    let (keys, bodies) = rig.fake.with(|w| (w.buy_keys.clone(), w.buy_bodies.clone()));
    assert_eq!(keys.len(), 5);
    assert!(keys.iter().all(|k| is_uuid(k)));
    assert_eq!(keys.iter().collect::<HashSet<_>>().len(), 5, "a fresh key per call");
    assert_eq!(bodies[0]["expectedPrice"], 500);
    assert!(bodies[4].get("expectedPrice").is_none());

    // The launcher's dialog keeps its own key: a retry after price_changed reuses it, and the Store answers a replay once bought.
    balance(&rig, STEVE, 1000);
    let key = "dialog-0123456789";
    assert_eq!(buy(&rig.state, STEVE, &rig.ember, Some(1), Some(key)).await.reply["error"], "price_changed");
    assert_eq!(buy(&rig.state, STEVE, &rig.ember, Some(300), Some(key)).await.reply["ok"], true);
    let replay = buy(&rig.state, STEVE, &rig.ember, Some(300), Some(key)).await.reply;
    assert_eq!((replay["ok"].as_bool(), replay["replay"].as_bool()), (Some(true), Some(true)));
    assert_eq!(rig.fake.with(|w| w.buy_keys[5..].to_vec()), vec![key.to_owned(); 3]);
    assert_eq!(buy(&rig.state, STEVE, &rig.ember, Some(300), Some("bad key!")).await.reply["error"], "invalid");
    assert!(is_idempotency_key("abc_DEF-12") && !is_idempotency_key("short") && !is_idempotency_key(&"k".repeat(129)));

    // Not signed in to the Store; and offline.
    assert_eq!(buy(&rig.state, ALEX, &rig.frost, Some(500), None).await.reply["error"], "account");
    assert_eq!(buy(&rig.state, STEVE, "nope", None, None).await.reply["error"], "invalid");
    assert_eq!(buy(&rig.state, STEVE, &rig.ember, Some(-1), None).await.reply["error"], "invalid");
    rig.fake.with(|w| w.offline = true);
    assert_eq!(buy(&rig.state, STEVE, &rig.ember, Some(300), None).await.reply["error"], "offline");
}

#[tokio::test]
async fn merits_are_the_store_wallet_and_the_last_balance_offline() {
    let rig = rig().await;
    rig.sign_in(STEVE).await;
    balance(&rig, STEVE, 1234);
    assert_eq!(merits(&rig.state, STEVE).await.unwrap(), json!({ "merits": 1234, "stale": false }));
    view(&rig.state, STEVE, false).await;
    rig.fake.with(|w| w.offline = true);
    assert_eq!(merits(&rig.state, STEVE).await.unwrap(), json!({ "merits": 1234, "stale": true }));
    assert_eq!(merits(&rig.state, ALEX).await.unwrap_err(), "account");
}

#[tokio::test]
async fn a_gift_link_is_the_items_store_page_for_the_friend() {
    let rig = rig().await;
    priced(&rig);
    let base = rig.fake.with(|w| w.base.clone());
    assert_eq!(gift_link(&rig.state, &rig.frost, Some(ALEX)).await.unwrap(), format!("{base}/cosmetics/frost-cape/?for=gift&to=ec561538-f3fd-461d-aff5-086b22154bce"));
    assert_eq!(gift_link(&rig.state, &rig.frost, None).await.unwrap(), format!("{base}/cosmetics/frost-cape/"));
    assert_eq!(gift_link(&rig.state, "00000000-0000-4000-8000-0000000000ff", None).await.unwrap_err(), "not_found");
    assert_eq!(gift_link(&rig.state, &rig.frost, Some("x")).await.unwrap_err(), "bad request");
}

#[test]
fn ids_handles_and_keys() {
    assert!(is_handle("ember_studio") && is_handle("A.b-c") && !is_handle("") && !is_handle("../x") && !is_handle(".x") && !is_handle(&"a".repeat(41)));
    assert!(is_art_id(&"a1".repeat(16)) && !is_art_id(&"A1".repeat(16)) && !is_art_id("abc"));
    let key = idempotency_key();
    assert!(is_uuid(&key) && key.as_bytes()[14] == b'4');
    assert_ne!(key, idempotency_key());
    assert_eq!(storefront::dashed("ec561538f3fd461daff5086b22154bce").as_deref(), Some("ec561538-f3fd-461d-aff5-086b22154bce"));
    let items = shop::parse(&json!({ "schema": 1, "items": [
        { "cosmetic_id": "00000000-0000-4000-8000-000000000001", "kind": "cape", "name": "Old", "price_coins": 1, "released_at": "2025-01-01T00:00:00Z" },
        { "cosmetic_id": "00000000-0000-4000-8000-000000000002", "kind": "cape", "name": "Card only", "direct_price_minor": 499, "direct_currency": "USD" },
        { "cosmetic_id": "00000000-0000-4000-8000-000000000003", "kind": "cape", "name": "Free?", "released_at": "2026-01-01T00:00:00Z" },
        { "cosmetic_id": "00000000-0000-4000-8000-000000000004", "kind": "cape", "name": "New", "price_coins": 5, "released_at": "2026-06-01T00:00:00Z" },
    ]}))
    .unwrap();
    assert_eq!(
        newest_buyable(&items, 8),
        vec!["00000000-0000-4000-8000-000000000004", "00000000-0000-4000-8000-000000000001", "00000000-0000-4000-8000-000000000002"],
        "for sale only, newest first, undated last"
    );
    assert_eq!(newest_buyable(&items, 1).len(), 1);
}

#[test]
fn a_local_wall_clock_season_until_goes_to_the_app_as_written() {
    // The Store's contract (backend 0d280b8): "YYYY-MM-DDTHH:MM:00", the player's LOCAL end, exclusive. No zone, so the
    // launcher can't judge it here: the label stays and the time goes to the app (lib/season.ts reads it as local time).
    let item = json!({ "seasonal": true, "season_label": "Winter 2026", "season_until": "2027-01-02T00:00:00", "future_key": [1, 2] });
    let far = rfc3339_secs("2030-01-01T00:00:00Z").unwrap();
    let listing = shop::listing_at(&item, far);
    assert!(listing.seasonal);
    assert_eq!(listing.season_label.as_deref(), Some("Winter 2026"));
    assert_eq!(listing.season_until.as_deref(), Some("2027-01-02T00:00:00"));
    // Missing key: no end. Junk: dropped, never passed on.
    assert_eq!(shop::listing_at(&json!({ "seasonal": true }), far).season_until, None);
    assert_eq!(shop::listing_at(&json!({ "seasonal": true, "season_until": "<script>" }), far).season_until, None);
    assert_eq!(shop::listing_at(&json!({ "seasonal": true, "season_until": 20270102 }), far).season_until, None);
}

#[test]
fn a_seasonal_label_ends_with_its_season_until_and_the_item_stays() {
    let item = json!({ "seasonal": true, "season_label": "Winter 2026", "season_until": "2027-01-02T08:00:00Z", "limited_edition": true });
    let until = rfc3339_secs("2027-01-02T08:00:00Z").unwrap();
    let before = shop::listing_at(&item, until - 1);
    assert!(before.seasonal);
    assert_eq!(before.season_label.as_deref(), Some("Winter 2026"));
    let after = shop::listing_at(&item, until);
    assert!(!after.seasonal, "past season_until: no Seasonal badge");
    assert_eq!(after.season_label, None, "past season_until: no season label");
    assert!(after.limited, "the rest of the item is untouched");
    // No season_until (an older Store): kept here; the app decides by the player's own winter dates.
    let open = shop::listing_at(&json!({ "seasonal": true, "season_label": "Winter 2026" }), until + 86_400 * 60);
    assert!(open.seasonal && open.season_label.is_some());
    // Not a date: ignored, as if missing.
    let bad = shop::listing_at(&json!({ "seasonal": true, "season_label": "Winter 2026", "season_until": "soon" }), until);
    assert!(bad.seasonal);
}
