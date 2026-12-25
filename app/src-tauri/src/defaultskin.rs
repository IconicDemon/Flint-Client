//! The default skin Minecraft gives a player who has none (an offline account), for its head in Flint and the offline
//! account preview. The textures are read from the player's own Minecraft client jar and kept in Flint's cache; Flint
//! never ships them. Minecraft 1.19.3 and later pick one of nine characters, in a slim or a wide model, from the
//! player's UUID (`DefaultPlayerSkin.get`); older versions pick Steve or Alex. With no client jar installed yet there is
//! no texture, and the app shows a neutral placeholder instead.

use std::io::Read;
use std::path::{Path, PathBuf};

/// `DefaultPlayerSkin`'s characters, in the game's order (its table is these nine slim, then the same nine wide).
const NAMES: [&str; 9] = ["alex", "ari", "efe", "kai", "makena", "noor", "steve", "sunny", "zuri"];
/// A default skin is under 2 KB; anything far larger in its place isn't one.
const MAX_TEXTURE: u64 = 64 * 1024;

/// Java's `UUID.hashCode()` for a UUID written as 32 hex digits (with or without dashes).
fn java_hash(uuid: &str) -> Option<i32> {
    let hex: String = uuid.chars().filter(|c| *c != '-').collect();
    if hex.len() != 32 {
        return None;
    }
    let most = u64::from_str_radix(&hex[..16], 16).ok()?;
    let least = u64::from_str_radix(&hex[16..], 16).ok()?;
    let hilo = most ^ least;
    Some(((hilo >> 32) as u32 ^ hilo as u32) as i32)
}

/// A default skin: its texture's name and Flint's name for its model ("slim" or "classic").
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Pick {
    pub name: &'static str,
    pub model: &'static str,
}

/// The skin 1.19.3 and later give this UUID: `DEFAULT_SKINS[floorMod(uuid.hashCode(), 18)]`.
pub fn pick(uuid: &str) -> Option<Pick> {
    let i = java_hash(uuid)?.rem_euclid(18) as usize;
    Some(Pick { name: NAMES[i % 9], model: if i < 9 { "slim" } else { "classic" } })
}

/// The skin older versions give it: Alex for an odd hash, Steve otherwise.
fn pick_old(uuid: &str) -> Option<Pick> {
    let h = java_hash(uuid)?;
    Some(if h & 1 == 1 { Pick { name: "alex", model: "slim" } } else { Pick { name: "steve", model: "classic" } })
}

/// Steve (wide), shown while a name isn't usable yet.
pub const STEVE: Pick = Pick { name: "steve", model: "classic" };

fn modern_entry(p: Pick) -> String {
    format!("assets/minecraft/textures/entity/player/{}/{}.png", if p.model == "slim" { "slim" } else { "wide" }, p.name)
}

fn old_entry(name: &str) -> String {
    format!("assets/minecraft/textures/entity/{name}.png")
}

fn cached(cache: &Path, kind: &str, p: Pick) -> PathBuf {
    cache.join(format!("{kind}-{}-{}.png", p.model, p.name))
}

fn read_entry(archive: &mut zip::ZipArchive<std::io::BufReader<std::fs::File>>, entry: &str) -> Option<Vec<u8>> {
    let file = archive.by_name(entry).ok()?;
    if file.size() > MAX_TEXTURE {
        return None;
    }
    let mut bytes = Vec::with_capacity(file.size() as usize);
    file.take(MAX_TEXTURE).read_to_end(&mut bytes).ok()?;
    bytes.starts_with(b"\x89PNG").then_some(bytes)
}

/// The installed client jars (`versions/<id>/<id>.jar`), newest first.
fn client_jars(game: &Path) -> Vec<PathBuf> {
    let Ok(dirs) = std::fs::read_dir(game.join("versions")) else { return Vec::new() };
    let mut jars: Vec<(std::time::SystemTime, PathBuf)> = dirs
        .flatten()
        .filter_map(|d| {
            let id = d.file_name().to_string_lossy().into_owned();
            let jar = d.path().join(format!("{id}.jar"));
            let meta = std::fs::metadata(&jar).ok()?;
            (meta.len() > 0).then(|| (meta.modified().unwrap_or(std::time::UNIX_EPOCH), jar))
        })
        .collect();
    jars.sort_by_key(|a| std::cmp::Reverse(a.0));
    jars.into_iter().map(|(_, jar)| jar).collect()
}

/// Copies every default skin out of the first jar that has them into `cache`: the 18 of 1.19.3 and later if any jar has
/// them ("modern"), else Steve and Alex ("old"). Returns which set it found.
fn fill_cache(game: &Path, cache: &Path) -> Option<&'static str> {
    let _ = std::fs::create_dir_all(cache);
    let mut old_done = false;
    for jar in client_jars(game) {
        let Ok(file) = std::fs::File::open(&jar) else { continue };
        let Ok(mut archive) = zip::ZipArchive::new(std::io::BufReader::new(file)) else { continue };
        if archive.by_name(&modern_entry(STEVE)).is_ok() {
            // All 18 or none, so a damaged jar never leaves part of a set behind.
            let set: Option<Vec<(Pick, Vec<u8>)>> = NAMES
                .iter()
                .flat_map(|&name| ["slim", "classic"].map(|model| Pick { name, model }))
                .map(|p| read_entry(&mut archive, &modern_entry(p)).map(|bytes| (p, bytes)))
                .collect();
            if let Some(set) = set {
                if set.into_iter().all(|(p, bytes)| std::fs::write(cached(cache, "modern", p), bytes).is_ok()) {
                    return Some("modern");
                }
            }
        } else if !old_done {
            let steve = read_entry(&mut archive, &old_entry("steve"));
            let alex = read_entry(&mut archive, &old_entry("alex"));
            if let (Some(steve), Some(alex)) = (steve, alex) {
                old_done = std::fs::write(cached(cache, "old", Pick { name: "steve", model: "classic" }), steve).is_ok()
                    && std::fs::write(cached(cache, "old", Pick { name: "alex", model: "slim" }), alex).is_ok();
            }
        }
    }
    old_done.then_some("old")
}

/// The default skin's texture and model for `uuid` (or Steve with `None`), from the cache or else the installed jars.
/// `game` is Flint's Minecraft folder, `cache` a folder of Flint's own for the copies.
pub fn texture(game: &Path, cache: &Path, uuid: Option<&str>) -> Option<(Vec<u8>, &'static str)> {
    let modern = match uuid {
        Some(u) => pick(u)?,
        None => STEVE,
    };
    let old = match uuid {
        Some(u) => pick_old(u)?,
        None => STEVE,
    };
    let read = |kind: &str, p: Pick| std::fs::read(cached(cache, kind, p)).ok().map(|b| (b, p.model));
    if let Some(found) = read("modern", modern) {
        return Some(found);
    }
    // Look in the jars again: a newer Minecraft may have been installed since only old textures were found.
    match fill_cache(game, cache) {
        Some("modern") => read("modern", modern),
        _ => read("old", old),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write as _;

    /// Checked against Java itself: `UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(UTF_8))`, then
    /// `Math.floorMod(uuid.hashCode(), 18)` over the 26.2 client's `DEFAULT_SKINS`.
    #[test]
    fn picks_the_skin_minecraft_picks_for_an_offline_name() {
        let cases = [
            ("Steve", "efe", "classic"),
            ("Notch", "makena", "slim"),
            ("IconicDemon", "ari", "slim"),
            ("Practice7", "kai", "classic"),
            ("abc", "steve", "classic"),
            ("Dinnerbone", "efe", "slim"),
            ("xX_Pro_Xx", "kai", "slim"),
        ];
        for (name, skin, model) in cases {
            let p = pick(&crate::auth::offline_uuid(name)).unwrap();
            assert_eq!((p.name, p.model), (skin, model), "{name}");
        }
        assert_eq!(crate::auth::offline_uuid("Steve"), "5627dd98e6be3c21b8a8e92344183641");
        // Before 1.19.3: Steve or Alex by the hash's lowest bit.
        assert_eq!(pick_old(&crate::auth::offline_uuid("Steve")).unwrap().name, "alex");
        assert_eq!(pick_old(&crate::auth::offline_uuid("Notch")).unwrap().name, "steve");
        assert!(pick("not a uuid").is_none());
    }

    fn png(tag: u8) -> Vec<u8> {
        let mut bytes = b"\x89PNG\r\n\x1a\n".to_vec();
        bytes.push(tag);
        bytes
    }

    fn jar(game: &Path, id: &str, entries: &[(String, Vec<u8>)]) {
        let dir = game.join("versions").join(id);
        std::fs::create_dir_all(&dir).unwrap();
        let mut zip = zip::ZipWriter::new(std::fs::File::create(dir.join(format!("{id}.jar"))).unwrap());
        for (name, bytes) in entries {
            zip.start_file(name.as_str(), zip::write::SimpleFileOptions::default()).unwrap();
            zip.write_all(bytes).unwrap();
        }
        zip.finish().unwrap();
    }

    #[test]
    fn reads_the_textures_from_an_installed_client_jar_and_never_without_one() {
        let root = std::env::temp_dir().join(format!("flint-defaultskin-test-{}", crate::core::random_hex(6)));
        let (game, cache) = (root.join("game"), root.join("cache"));

        // Nothing installed: no texture (the app shows its placeholder).
        assert!(texture(&game, &cache, None).is_none());

        // Only an old version: Steve and Alex.
        jar(&game, "1.8.9", &[(old_entry("steve"), png(1)), (old_entry("alex"), png(2))]);
        assert_eq!(texture(&game, &cache, None), Some((png(1), "classic")));
        assert_eq!(texture(&game, &cache, Some(&crate::auth::offline_uuid("Steve"))), Some((png(2), "slim")));

        // A modern version installed later wins, and a jar without the full set is passed over.
        jar(&game, "broken", &[(modern_entry(STEVE), png(9))]);
        let mut entries = Vec::new();
        for (i, name) in NAMES.iter().enumerate() {
            entries.push((modern_entry(Pick { name, model: "slim" }), png(10 + i as u8)));
            entries.push((modern_entry(Pick { name, model: "classic" }), png(30 + i as u8)));
        }
        jar(&game, "26.2", &entries);
        let efe_wide = 30 + NAMES.iter().position(|n| *n == "efe").unwrap() as u8;
        assert_eq!(texture(&game, &cache, Some(&crate::auth::offline_uuid("Steve"))), Some((png(efe_wide), "classic")));
        let steve_wide = 30 + NAMES.iter().position(|n| *n == "steve").unwrap() as u8;
        assert_eq!(texture(&game, &cache, None), Some((png(steve_wide), "classic")));

        // Once copied, the cache answers even after the versions are gone.
        std::fs::remove_dir_all(game.join("versions")).unwrap();
        assert_eq!(texture(&game, &cache, None), Some((png(steve_wide), "classic")));
        let _ = std::fs::remove_dir_all(&root);
    }
}
