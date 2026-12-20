use super::*;
use crate::core::TestDir;
use std::io::Write;

/// A jar with these entries (name, bytes).
fn jar_bytes(entries: &[(&str, &[u8])]) -> Vec<u8> {
    let mut zip = zip::ZipWriter::new(std::io::Cursor::new(Vec::new()));
    for (name, bytes) in entries {
        zip.start_file(*name, zip::write::SimpleFileOptions::default()).unwrap();
        zip.write_all(bytes).unwrap();
    }
    zip.finish().unwrap().into_inner()
}

fn write(dir: &Path, name: &str, bytes: &[u8]) -> PathBuf {
    std::fs::create_dir_all(dir).unwrap();
    let path = dir.join(name);
    std::fs::write(&path, bytes).unwrap();
    path
}

fn fabric(json: &str) -> Vec<u8> {
    jar_bytes(&[("fabric.mod.json", json.as_bytes())])
}

/// A class file header for Java `major` (the class version is major + 44).
fn class(major: u16) -> Vec<u8> {
    let v = (major + 44).to_be_bytes();
    vec![0xCA, 0xFE, 0xBA, 0xBE, 0, 0, v[0], v[1]]
}

fn target(game: &str, loader: &str) -> Target {
    Target { game: game.into(), loader: Some(loader.into()) }
}

fn place<'a>(mods: &'a Path, target: &'a Target, tracked: &'a [String]) -> Place<'a> {
    Place { mods, target, tracked, running: false, ornithe: false }
}

const HELLO: &str = r#"{ "schemaVersion": 1, "id": "hello", "version": "1.0.0", "name": "Hello", "depends": { "fabricloader": ">=0.15.0", "minecraft": ">=1.21", "java": ">=21" } }"#;

#[test]
fn reads_fabric_mod_json_as_fabric_does() {
    let m = parse_mod_json(HELLO.as_bytes()).unwrap();
    assert_eq!((m.id.as_str(), m.name.as_str(), m.version.as_str()), ("hello", "Hello", "1.0.0"));
    assert_eq!(m.requires["minecraft"], json!(">=1.21"));
    // A byte-order mark, comments and trailing commas (Fabric's reader takes them), author objects, array predicates.
    let odd = "\u{FEFF}{\n // a comment\n \"id\": \"odd\", /* block */ \"authors\": [{\"name\": \"A\"}, \"B\",],\n \"depends\": { \"minecraft\": [\"1.21.11\", \">=26.1\"], },\n \"url\": \"https://x//y\" }";
    let m = parse_mod_json(odd.as_bytes()).unwrap();
    assert_eq!(m.id, "odd");
    assert_eq!(m.name, "odd", "no name: the id");
    assert_eq!(m.requires["minecraft"], json!(["1.21.11", ">=26.1"]));
    assert!(parse_mod_json(br#"{ "name": "No id" }"#).unwrap_err().contains("id"));
    assert!(parse_mod_json(br#"{ "id": "x", "version": "#).unwrap_err().starts_with("line 1"));
    assert!(parse_mod_json(br#"{ "id": "s", "environment": "server" }"#).unwrap().server_only);
    // Raw line breaks and tabs inside a string (Euphoria Patcher's description), which Fabric's reader takes.
    let multi = "{\n  \"id\": \"euphoria_patcher\",\n  \"description\": \"line one\nline two\r\n\tindented\",\n  \"depends\": { \"minecraft\": \">=1.21\" }\n}";
    let m = parse_mod_json(multi.as_bytes()).unwrap();
    assert_eq!((m.id.as_str(), m.requires["minecraft"].as_str()), ("euphoria_patcher", Some(">=1.21")));
}

#[test]
fn tells_what_a_file_is() {
    let read = |bytes: Vec<u8>| inspect_reader(std::io::Cursor::new(bytes));
    let m = read(jar_bytes(&[("fabric.mod.json", HELLO.as_bytes()), ("a/B.class", &class(21))])).unwrap();
    assert_eq!((m.id.as_str(), m.class_java), ("hello", 21));
    assert_eq!(read(jar_bytes(&[("quilt.mod.json", b"{}")])), Err(NotAMod::Quilt));
    assert_eq!(read(jar_bytes(&[("META-INF/mods.toml", b"")])), Err(NotAMod::Forge));
    assert_eq!(read(jar_bytes(&[("META-INF/neoforge.mods.toml", b"")])), Err(NotAMod::NeoForge));
    assert_eq!(read(jar_bytes(&[("META-INF/MANIFEST.MF", b"Manifest-Version: 1.0\n"), ("lib/X.class", &class(17))])), Err(NotAMod::Library));
    assert_eq!(read(b"not a zip at all".to_vec()), Err(NotAMod::Unreadable));
    assert!(matches!(read(fabric("{ broken")), Err(NotAMod::BadMetadata(_))));
    // A Fabric mod that also carries quilt.mod.json is a Fabric mod.
    assert!(read(jar_bytes(&[("quilt.mod.json", b"{}"), ("fabric.mod.json", HELLO.as_bytes())])).is_ok());
    for not in [NotAMod::Unreadable, NotAMod::Quilt, NotAMod::Forge, NotAMod::NeoForge, NotAMod::Library, NotAMod::BadMetadata("x".into())] {
        assert!(not.reason().len() > 30, "{not:?} says why in words");
    }
}

#[test]
fn judges_minecraft_java_and_loader_as_fabric_does() {
    let m = |json: Value| FabricMod { requires: json.as_object().unwrap().iter().map(|(k, v)| (k.clone(), v.clone())).collect(), ..Default::default() };
    let t263 = target("26.3", "0.20.1");
    let t1211 = target("1.21.11", "0.19.5");
    assert!(problems(&m(json!({ "minecraft": "~26.3", "fabricloader": ">=0.19.5" })), &t263).is_empty());
    assert_eq!(problems(&m(json!({ "minecraft": "~26.3" })), &t1211), vec![Problem::Minecraft("26.3 or a compatible newer one".into())]);
    // Baritone 1.12.0 (GitHub only): 1.21.2 or 1.21.3.
    assert_eq!(problems(&m(json!({ "minecraft": ["1.21.2", "1.21.3"] })), &t1211), vec![Problem::Minecraft("1.21.2 or 1.21.3".into())]);
    assert!(problems(&m(json!({ "minecraft": ["1.21.11", ">=26.1"] })), &t263).is_empty());
    assert!(problems(&m(json!({ "minecraft": "1.21.x" })), &t1211).is_empty());
    assert!(problems(&m(json!({ "minecraft": "*" })), &t1211).is_empty());
    // A predicate Flint can't read never counts against the mod.
    assert!(problems(&m(json!({ "minecraft": "something odd" })), &t1211).is_empty());
    // Java: Flint raises a launch up to Java 25, so ">=25" fits 1.21.11 too; past 25 nothing can run it.
    assert!(problems(&m(json!({ "java": ">=25" })), &t1211).is_empty());
    assert_eq!(problems(&m(json!({ "java": ">=99" })), &t263), vec![Problem::Java("99 or newer".into())]);
    assert_eq!(problems(&m(json!({ "java": "<=17" })), &t263), vec![Problem::Java("17 or older".into())], "26.3 needs Java 25");
    let built_for_30 = FabricMod { class_java: 30, ..Default::default() };
    assert_eq!(problems(&built_for_30, &t263), vec![Problem::Java("30 or newer".into())]);
    // The loader can be moved, so it's a problem that doesn't block.
    let p = problems(&m(json!({ "fabricloader": ">=0.21.0" })), &t263);
    assert_eq!(p, vec![Problem::Loader("0.21.0 or newer".into())]);
    assert!(!p[0].blocks());
    assert!(problems(&m(json!({ "fabricloader": ">=0.21.0" })), &Target { game: "26.3".into(), loader: None }).is_empty(), "loader unknown");
    assert_eq!(problems(&FabricMod { server_only: true, ..Default::default() }, &t263), vec![Problem::ServerOnly]);
    assert_eq!(Problem::Minecraft("1.20.1".into()).reason("1.21.11", None), "Made for Minecraft 1.20.1, and this profile is Minecraft 1.21.11.");
}

#[test]
fn every_line_has_its_java_floor() {
    for (game, java) in [("26.3", 25), ("26.1.2", 25), ("1.21.11", 21), ("1.21.1", 21), ("1.20.6", 21), ("1.20.4", 17), ("1.19.2", 17), ("1.19", 17), ("1.8.9", 21), ("1.16.5", 8)] {
        assert_eq!(java_floor(game), java, "{game}");
    }
}

#[test]
fn file_names_fit_the_mods_folder() {
    assert_eq!(folder_name("C:\\Downloads\\R8 Odd Mod (GitHub build).jar").as_deref(), Some("R8 Odd Mod (GitHub build).jar"));
    assert_eq!(folder_name("a:b?.JAR").as_deref(), Some("a_b_.JAR"));
    assert_eq!(folder_name("pack.zip"), None);
    assert_eq!(folder_name(".hidden.jar"), None);
    assert_eq!(folder_name("x.jar.disabled"), None);
}

#[test]
fn a_mod_that_fits_goes_in_switched_on_and_one_for_another_version_switched_off() {
    let dir = TestDir::new();
    let mods = dir.0.join("mods");
    let downloads = dir.0.join("Downloads");
    let t = target("1.21.11", "0.19.5");
    let hello = write(&downloads, "hello-1.0.0.jar", &fabric(HELLO));
    let old = write(&downloads, "old-mc1.20.1.jar", &fabric(r#"{ "id": "old", "name": "Old", "depends": { "minecraft": "~1.20.1" } }"#));
    let r = add_one(&hello, &place(&mods, &t, &[]));
    assert_eq!((r.status, r.file_name.as_deref(), r.name.as_deref()), ("added", Some("hello-1.0.0.jar"), Some("Hello")));
    assert!(mods.join("hello-1.0.0.jar").is_file() && hello.is_file(), "copied; the player's own file stays where it was");
    let r = add_one(&old, &place(&mods, &t, &[]));
    assert_eq!(r.status, "off");
    assert!(r.reason.as_deref().unwrap().starts_with("Made for Minecraft 1.20.1"), "{:?}", r.reason);
    assert!(mods.join("old-mc1.20.1.jar.disabled").is_file(), "kept, switched off");
    // The same file again: nothing changes.
    let r = add_one(&hello, &place(&mods, &t, &[]));
    assert_eq!(r.status, "same");
    assert_eq!(std::fs::read_dir(&mods).unwrap().count(), 2);
}

#[test]
fn files_that_arent_fabric_mods_are_refused_with_the_reason() {
    let dir = TestDir::new();
    let mods = dir.0.join("mods");
    let src = dir.0.join("src");
    let t = target("26.3", "0.20.1");
    for (name, bytes, words) in [
        ("quilt.jar", jar_bytes(&[("quilt.mod.json", b"{}")]), "Quilt"),
        ("forge.jar", jar_bytes(&[("META-INF/mods.toml", b"")]), "Forge"),
        ("lib.jar", jar_bytes(&[("x/Y.class", &class(21))]), "isn't a Fabric mod"),
        ("broken.jar", b"PK\x03\x04 truncated".to_vec(), "readable"),
        ("bad.jar", fabric("{ \"id\": "), "fabric.mod.json can't be read"),
        ("pack.zip", jar_bytes(&[("pack.mcmeta", b"{}")]), "Fabric mod .jar files, resource packs and shader packs"),
        ("flint-runtime.jar", fabric(r#"{ "id": "flintclient" }"#), "Flint's own"),
        ("sneaky.jar", fabric(r#"{ "id": "flintclient" }"#), "Flint's own"),
    ] {
        let r = add_one(&write(&src, name, &bytes), &place(&mods, &t, &[]));
        assert_eq!(r.status, "refused", "{name}");
        assert!(r.reason.as_deref().unwrap_or_default().contains(words), "{name}: {:?}", r.reason);
    }
    assert!(!mods.exists() || std::fs::read_dir(&mods).unwrap().count() == 0, "nothing refused went in");
    let r = add_one(&dir.0.join("gone.jar"), &place(&mods, &t, &[]));
    assert_eq!(r.status, "refused");
}

#[test]
fn nothing_the_player_had_is_deleted() {
    let dir = TestDir::new();
    let mods = dir.0.join("mods");
    let src = dir.0.join("src");
    let t = target("26.3", "0.20.1");
    // A hand-added file of the same name with other bytes: kept aside in .flint-replaced.
    write(&mods, "zoom.jar", &fabric(r#"{ "id": "zoomold", "version": "1" }"#));
    let r = add_one(&write(&src, "zoom.jar", &fabric(r#"{ "id": "zoom", "version": "2" }"#)), &place(&mods, &t, &[]));
    assert_eq!(r.status, "added");
    assert!(mods.join(REPLACED).join("zoom.jar").is_file(), "the older one is kept");
    assert!(r.notes.iter().any(|n| n.contains(".flint-replaced")), "{:?}", r.notes);
    // A file Flint installed under the same name stays; the new one takes a free name.
    write(&mods, "sodium.jar", &fabric(r#"{ "id": "sodium", "version": "1" }"#));
    let tracked = vec!["sodium.jar".to_owned()];
    let r = add_one(&write(&src, "sodium.jar", &fabric(r#"{ "id": "sodium-fork", "version": "9" }"#)), &place(&mods, &t, &tracked));
    assert_eq!(r.file_name.as_deref(), Some("sodium (2).jar"));
    assert!(mods.join("sodium.jar").is_file());
    // Another copy of the same mod (by id or provides), switched on: switched off, not removed.
    write(&mods, "appleskin-old.jar", &fabric(r#"{ "id": "appleskin", "name": "AppleSkin", "version": "2.0" }"#));
    let r = add_one(&write(&src, "my-appleskin.jar", &fabric(r#"{ "id": "my_skin", "provides": ["appleskin"], "version": "3.0" }"#)), &place(&mods, &t, &[]));
    assert_eq!(r.status, "added");
    assert!(mods.join("appleskin-old.jar.disabled").is_file() && mods.join("my-appleskin.jar").is_file());
    assert!(r.notes.iter().any(|n| n.starts_with("Switched off AppleSkin 2.0")), "{:?}", r.notes);
    // While the game runs, nothing in the folder is renamed: the new jar takes a free name, the clash is only noted.
    write(&mods, "c.jar", &fabric(r#"{ "id": "c", "version": "1" }"#));
    let running = Place { running: true, ..place(&mods, &t, &[]) };
    let r = add_one(&write(&src, "c.jar", &fabric(r#"{ "id": "c", "version": "2" }"#)), &running);
    assert_eq!(r.file_name.as_deref(), Some("c (2).jar"));
    assert!(mods.join("c.jar").is_file(), "the running game's jar is untouched");
    assert!(r.notes.iter().any(|n| n.contains("close Minecraft")), "{:?}", r.notes);
    // An incompatible mod never switches a working copy off.
    write(&mods, "d.jar", &fabric(r#"{ "id": "d", "version": "1" }"#));
    let r = add_one(&write(&src, "d-old.jar", &fabric(r#"{ "id": "d", "depends": { "minecraft": "1.20.1" } }"#)), &place(&mods, &t, &[]));
    assert_eq!(r.status, "off");
    assert!(mods.join("d.jar").is_file());
}

#[test]
fn switching_a_copy_off_never_overwrites_one_already_switched_off() {
    let dir = TestDir::new();
    let mods = dir.0.join("mods");
    let src = dir.0.join("src");
    let t = target("26.3", "0.20.1");
    let older_off = fabric(r#"{ "id": "lamb", "version": "0.9" }"#);
    write(&mods, "lamb.jar", &fabric(r#"{ "id": "lamb", "version": "1.0" }"#));
    write(&mods, "lamb.jar.disabled", &older_off);
    let r = add_one(&write(&src, "lamb-new.jar", &fabric(r#"{ "id": "lamb", "version": "2.0" }"#)), &place(&mods, &t, &[]));
    assert_eq!(r.status, "added");
    assert_eq!(std::fs::read(mods.join("lamb.jar.disabled")).unwrap(), fabric(r#"{ "id": "lamb", "version": "1.0" }"#));
    assert_eq!(std::fs::read(mods.join(REPLACED).join("lamb.jar.disabled")).unwrap(), older_off, "the older switched-off copy is kept aside");
    assert!(mods.join("lamb-new.jar").is_file());
}

#[test]
fn a_copy_that_fails_leaves_the_folder_as_it_was() {
    let dir = TestDir::new();
    let mods = dir.0.join("mods");
    let src = dir.0.join("src");
    let t = target("26.3", "0.20.1");
    let old = fabric(r#"{ "id": "zoom", "version": "1" }"#);
    write(&mods, "zoom.jar", &old);
    write(&mods, "other-zoom.jar", &fabric(r#"{ "id": "zoomer", "provides": ["zoom2"], "version": "1" }"#));
    // The part file's place is taken by a folder: the copy fails.
    std::fs::create_dir_all(mods.join(".zoom.jar.part")).unwrap();
    let r = add_one(&write(&src, "zoom.jar", &fabric(r#"{ "id": "zoom", "provides": ["zoom2"], "version": "2" }"#)), &place(&mods, &t, &[]));
    assert_eq!(r.status, "refused", "{:?}", r.reason);
    assert_eq!(std::fs::read(mods.join("zoom.jar")).unwrap(), old, "the older file was not moved aside");
    assert!(!mods.join(REPLACED).exists());
    assert!(mods.join("other-zoom.jar").is_file() && !mods.join("other-zoom.jar.disabled").exists(), "no copy switched off");
}

#[test]
fn play_names_the_players_jars_fabric_would_stop_at() {
    let dir = TestDir::new();
    let mods = dir.0.join("mods");
    let t = target("1.21.11", "0.19.5");
    write(&mods, "hello.jar", &fabric(HELLO));
    write(&mods, "baritone-api-fabric-1.12.0.jar", &fabric(r#"{ "id": "baritone", "name": "Baritone", "depends": { "minecraft": ["1.21.2", "1.21.3"] } }"#));
    write(&mods, "broken.jar", b"not a jar");
    write(&mods, "quilt.jar", &jar_bytes(&[("quilt.mod.json", b"{}")]));
    write(&mods, "lib.jar", &jar_bytes(&[("x/Y.class", &class(21))]));
    write(&mods, "off.jar.disabled", &fabric(r#"{ "id": "off", "depends": { "minecraft": "1.20.1" } }"#));
    write(&mods, "flint-installed.jar", &fabric(r#"{ "id": "fi", "depends": { "minecraft": "1.20.1" } }"#));
    let tracked = ["flint-installed.jar".to_owned()];
    let off: Vec<String> = unloadable(&mods, &tracked).into_iter().map(|(f, _)| f).collect();
    assert_eq!(off, ["broken.jar"], "Repair switches off only what Fabric stops at whatever the profile");
    let lines = launch_problems(&mods, &tracked, &t);
    assert_eq!(lines.len(), 2, "{lines:#?}");
    assert!(lines[0].starts_with("Baritone (baritone-api-fabric-1.12.0.jar): Made for Minecraft 1.21.2 or 1.21.3, and this profile is Minecraft 1.21.11."), "{}", lines[0]);
    assert!(lines[1].starts_with("broken.jar: It isn't a readable .jar file."), "{}", lines[1]);
    // The rows say it too, and why a file Fabric skips isn't loaded.
    assert!(issue(&mods.join("quilt.jar"), &t).unwrap().contains("Quilt"));
    assert!(issue(&mods.join("off.jar.disabled"), &t).unwrap().contains("1.20.1"));
    assert_eq!(issue(&mods.join("hello.jar"), &t), None);
}

#[test]
fn the_next_run_of_flint_reads_only_hand_added_jars_that_changed() {
    let dir = TestDir::new();
    let mods = dir.0.join("mods");
    write(&mods, "hello.jar", &fabric(HELLO));
    write(&mods, "other.jar", &fabric(r#"{ "schemaVersion": 1, "id": "other", "version": "1" }"#));
    let t = target("1.21.11", "0.19.5");
    assert!(launch_problems(&mods, &[], &t).is_empty());
    let mut record: InspectRecord = read_json_opt(&mods.join(INSPECT_RECORD)).expect("what Play read is kept for the next run");
    assert_eq!(record.jars.iter().map(|j| j.0.as_str()).collect::<Vec<_>>(), ["hello.jar", "other.jar"]);
    // A new run of Flint (nothing in memory) takes the record's answer for a jar that is as it was: made visible here by
    // putting another answer on record for hello.jar.
    for jar in &mut record.jars {
        if jar.0 == "hello.jar" {
            jar.3 = Err(NotAMod::BadMetadata("from the record".into()));
        }
    }
    write_json(&mods.join(INSPECT_RECORD), &record).unwrap();
    let forget = || {
        INSPECTED.lock().unwrap().retain(|path, _| !path.starts_with(&mods));
        INSPECT_LOADED.lock().unwrap().remove(&mods);
    };
    forget();
    let lines = launch_problems(&mods, &[], &t);
    assert_eq!(lines.len(), 1, "{lines:?}");
    assert!(lines[0].contains("from the record"), "{lines:?}");
    // A jar that changed is read again, whatever the record says.
    forget();
    std::thread::sleep(std::time::Duration::from_millis(20));
    write(&mods, "hello.jar", &fabric(&HELLO.replace("1.0.0", "1.0.1")));
    assert!(launch_problems(&mods, &[], &t).is_empty());
    // A record from another Flint version is ignored.
    let mut record: InspectRecord = read_json_opt(&mods.join(INSPECT_RECORD)).unwrap();
    record.flint = "0.0.1".into();
    for jar in &mut record.jars {
        jar.3 = Err(NotAMod::Unreadable);
    }
    write_json(&mods.join(INSPECT_RECORD), &record).unwrap();
    forget();
    assert!(launch_problems(&mods, &[], &t).is_empty());
}

/// Resource packs, shader packs and what isn't either, from the zip's names alone.
#[test]
fn dropped_zips_are_told_apart_by_their_names() {
    use packs::{classify_names, Kind};
    assert_eq!(classify_names(["pack.mcmeta", "pack.png", "assets/minecraft/textures/block/stone.png"]), Kind::ResourcePack);
    assert_eq!(classify_names(["assets/minecraft/shaders/core/x.json", "pack.mcmeta"]), Kind::ResourcePack, "a resource pack's own shaders folder is deeper");
    assert_eq!(classify_names(["shaders/", "shaders/composite.fsh", "shaders/lang/en_us.lang"]), Kind::Shader);
    assert_eq!(classify_names([r"shaders\final.fsh"]), Kind::Shader);
    // A pack inside a folder in the zip: Minecraft (or Iris) wouldn't see it.
    let Kind::Not(why) = classify_names(["Faithful 32x/", "Faithful 32x/pack.mcmeta", "Faithful 32x/assets/x.png"]) else { panic!("a nested pack is refused") };
    assert!(why.contains("Faithful 32x"), "{why}");
    let Kind::Not(why) = classify_names(["Cool/shaders/composite.fsh"]) else { panic!("a nested shader pack is refused") };
    assert!(why.contains("Iris"), "{why}");
    // Junk, a zip of archives, a mod with a .zip name.
    for names in [vec!["readme.txt", "photo.png"], vec![]] {
        assert!(matches!(classify_names(names), Kind::Not(why) if why.contains("isn't a resource pack")));
    }
    assert!(matches!(classify_names(["mods/a.jar", "b.zip"]), Kind::Not(why) if why.contains("other archives")));
    assert!(matches!(classify_names(["fabric.mod.json", "a.class"]), Kind::Not(why) if why.contains(".jar")));
}

#[test]
fn dropped_folders_and_zip_files_are_classified() {
    use packs::{classify_folder, classify_zip, Kind};
    let dir = TestDir::new();
    let pack = dir.0.join("My Pack");
    write(&pack, "pack.mcmeta", b"{}");
    assert_eq!(classify_folder(&pack), Kind::ResourcePack);
    let shader = dir.0.join("My Shader");
    write(&shader.join("shaders"), "final.fsh", b"x");
    assert_eq!(classify_folder(&shader), Kind::Shader);
    let junk = dir.0.join("Junk");
    write(&junk, "notes.txt", b"x");
    assert!(matches!(classify_folder(&junk), Kind::Not(_)));
    assert_eq!(classify_zip(&write(&dir.0, "p.zip", &jar_bytes(&[("pack.mcmeta", b"{}")]))), Kind::ResourcePack);
    assert!(matches!(classify_zip(&write(&dir.0, "broken.zip", b"not a zip")), Kind::Not(why) if why.contains("damaged")));
}

#[test]
fn dropped_packs_go_to_their_folders_and_vanilla_takes_only_resource_packs() {
    let dir = TestDir::new();
    let (mods, rp, sp) = (dir.0.join("p/mods"), dir.0.join("p/resourcepacks"), dir.0.join("p/shaderpacks"));
    let src = dir.0.join("src");
    let pack = write(&src, "Faithful.zip", &jar_bytes(&[("pack.mcmeta", b"{}"), ("assets/a.png", b"png")]));
    let shader = write(&src, "Complementary.zip", &jar_bytes(&[("shaders/final.fsh", b"x")]));
    let junk = write(&src, "photos.zip", &jar_bytes(&[("a.png", b"png")]));
    let jar = write(&src, "hello.jar", &fabric(HELLO));
    let folder = src.join("Folder Pack");
    write(&folder.join("assets/minecraft"), "x.png", b"png");
    write(&folder, "pack.mcmeta", b"{}");
    let t = target("26.3", "0.17.2");
    let tracked: Vec<String> = Vec::new();
    let fabric_place = place(&mods, &t, &tracked);
    let fabric_packs = Packs { resourcepacks: &rp, shaderpacks: &sp, mods: Ok(()), shaders: Ok(()), iris: false };

    let r = add_dropped(&pack, &fabric_place, &fabric_packs);
    assert_eq!((r.status, r.kind, r.file_name.as_deref()), ("added", "resourcepack", Some("Faithful.zip")));
    assert!(rp.join("Faithful.zip").is_file());
    let r = add_dropped(&pack, &fabric_place, &fabric_packs);
    assert_eq!(r.status, "same", "the same pack again changes nothing");
    // Another pack under a taken name goes in beside it, never over it.
    let other = write(&dir.0.join("src2"), "Faithful.zip", &jar_bytes(&[("pack.mcmeta", b"{\"other\":1}")]));
    let r = add_dropped(&other, &fabric_place, &fabric_packs);
    assert_eq!((r.status, r.file_name.as_deref()), ("added", Some("Faithful (2).zip")));
    assert_eq!(std::fs::read(rp.join("Faithful.zip")).unwrap(), std::fs::read(&pack).unwrap());

    let r = add_dropped(&shader, &fabric_place, &fabric_packs);
    assert_eq!((r.status, r.kind), ("added", "shader"));
    assert!(sp.join("Complementary.zip").is_file());
    assert!(r.notes.iter().any(|n| n.contains("Iris")), "no Iris yet: said so");
    let r = add_dropped(&folder, &fabric_place, &fabric_packs);
    assert_eq!((r.status, r.kind), ("added", "resourcepack"));
    assert!(rp.join("Folder Pack/assets/minecraft/x.png").is_file() && rp.join("Folder Pack/pack.mcmeta").is_file());
    assert_eq!(add_dropped(&folder, &fabric_place, &fabric_packs).status, "same");
    assert_eq!(add_dropped(&junk, &fabric_place, &fabric_packs).status, "refused");
    let r = add_dropped(&jar, &fabric_place, &fabric_packs);
    assert_eq!((r.status, r.kind), ("added", "mod"));
    assert!(mods.join("hello.jar").is_file());
    assert!(!rp.read_dir().unwrap().flatten().any(|e| e.file_name().to_string_lossy().ends_with(".part")), "no partial copies left");

    // Vanilla: resource packs yes; mods and shaders refused with the reason.
    let v = TestDir::new();
    let (vmods, vrp, vsp) = (v.0.join("mods"), v.0.join("resourcepacks"), v.0.join("shaderpacks"));
    let vplace = place(&vmods, &t, &tracked);
    let vpacks = Packs { resourcepacks: &vrp, shaderpacks: &vsp, mods: Err("no mods on vanilla"), shaders: Err("Shader packs need Iris, which runs on Fabric."), iris: false };
    assert_eq!(add_dropped(&pack, &vplace, &vpacks).status, "added");
    assert!(vrp.join("Faithful.zip").is_file());
    let r = add_dropped(&jar, &vplace, &vpacks);
    assert_eq!((r.status, r.reason.as_deref()), ("refused", Some("no mods on vanilla")));
    let r = add_dropped(&shader, &vplace, &vpacks);
    assert_eq!(r.status, "refused");
    assert!(r.reason.unwrap().contains("Fabric"));
    assert!(!vmods.exists() && !vsp.exists(), "nothing written for what was refused");
}

/// The compat sweep's look at Flint's own launch check (FlintQA scripts/compat108/preflight.sh): for each folder in
/// FLINT_PREFLIGHT ("<mods folder>|<Minecraft version>", several separated by ';'), what the launch check would refuse
/// before Java starts (`content::launch_preflight`'s Fabric part, with nothing tracked: every jar as a player's own). A
/// folder that starts on plain Fabric must get nothing here, or Flint blocks what Fabric runs. Run with --ignored.
#[test]
#[ignore]
fn sweep_preflight() {
    let Ok(spec) = std::env::var("FLINT_PREFLIGHT") else { return };
    for item in spec.split(';').filter(|s| !s.trim().is_empty()) {
        let (dir, game) = item.split_once('|').expect("<mods folder>|<Minecraft version>");
        let dir = Path::new(dir.trim());
        let game = game.trim();
        let jars = crate::perfcore::scan_mods(dir);
        let loader = crate::game::loader_at_least_runtime(game, crate::game::runtime_min_loader(game));
        let line = loader.split('.').take(2).collect::<Vec<_>>().join(".");
        let mut refused = crate::perfcore::too_old_messages(&jars, &line);
        refused.extend(crate::perfcore::mod_conflicts(&jars));
        refused.extend(launch_problems(dir, &[], &Target { game: game.to_owned(), loader: Some(loader.clone()) }));
        let said = if refused.is_empty() { "nothing refused".to_owned() } else { refused.join(" | ") };
        println!("PREFLIGHT {} ({game}, {} jars): {said}", dir.display(), jars.len());
    }
}
