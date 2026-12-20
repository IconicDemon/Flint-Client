//! Minecraft 1.8.9 natively on Apple silicon Macs, without Rosetta 2.
//!
//! 1.8.9's version file gives macOS LWJGL 2.9.2-nightly-20140822, whose native library is Intel-only, so the game ran as
//! x86_64 under Rosetta 2 (game.rs `needs_rosetta`) with Mojang's Intel Java. Flint carries an arm64 build of that same
//! LWJGL native (`natives/lwjgl2-macos`: built from LWJGL's BSD-licensed source by its build.sh, checked against every
//! export of Mojang's build, SHA-256 pinned here) and plays sound through Mojang's own arm64 OpenAL Soft (LWJGL 3.3.3's,
//! the one 1.21.x uses on the same Mac; a library from Mojang's server, SHA-1 checked like every other). Java is then
//! Mojang's arm64 build of the same runtime.
//!
//! The game's natives for this go in their own folder ([NATIVES_FOLDER]) so a Rosetta launch and a native one never share
//! (or rewrite) each other's files. Off for players until proven on an unlocked Mac ([ENABLED]; `FLINT_LWJGL2_ARM64=1`
//! turns it on for that test); `FLINT_LWJGL2_ROSETTA=1` starts it under Rosetta 2 as before.

use serde_json::Value;
use sha2::{Digest, Sha256};
use std::path::Path;

/// The whole path on or off for players. Off until it has been played on an unlocked Mac (title, world, F11 in and out,
/// sound, ten minutes of play, frame rate against Rosetta on the same world); [ARM64_ENV] turns it on for that test.
pub const ENABLED: bool = false;

/// Set (to anything) to run 1.8.9 natively while [ENABLED] is off: the test of this path.
const ARM64_ENV: &str = "FLINT_LWJGL2_ARM64";

/// Set (to anything) to start 1.8.9 under Rosetta 2 as before: Mojang's Intel Java and natives (wins over [ARM64_ENV]).
const ROSETTA_ENV: &str = "FLINT_LWJGL2_ROSETTA";

/// Mojang's macOS LWJGL 2 natives for 1.8.9: Flint's arm64 build replaces their liblwjgl.dylib, Mojang's arm64 OpenAL Soft
/// their openal.dylib (both Intel-only).
const LWJGL_PLATFORM: &str = "org.lwjgl.lwjgl:lwjgl-platform:2.9.2-nightly-20140822";
const REPLACED: [&str; 2] = ["liblwjgl.dylib", "openal.dylib"];

/// The other Intel-only macOS natives in 1.8.9's version file, which nothing needs to start or play: jinput only serves
/// LWJGL's Controllers (Minecraft 1.8.9 never creates them), twitch only the Twitch stream, which Minecraft replaces with
/// no stream when its library doesn't load.
const NOT_NEEDED: [&str; 2] = ["net.java.jinput:jinput-platform:2.0.5", "tv.twitch:twitch-platform:6.5"];

/// The natives folder of a native arm64 launch, beside the version's `natives` (Rosetta's).
pub const NATIVES_FOLDER: &str = "natives-arm64";

/// Flint's arm64 liblwjgl.dylib and its SHA-256 (printed by build.sh).
const LIBLWJGL_SHA256: &str = "16dbf0461737af0cc4b50f5616070a8af900b0f7e014b046b903d1282c6cc988";
#[cfg(all(target_os = "macos", target_arch = "aarch64"))]
static LIBLWJGL: &[u8] = include_bytes!("../natives/lwjgl2-macos/liblwjgl-arm64.dylib");
#[cfg(not(all(target_os = "macos", target_arch = "aarch64")))]
static LIBLWJGL: &[u8] = &[];
/// LWJGL's BSD license, which goes beside the library wherever it is put.
const LICENSE: &str = include_str!("../natives/lwjgl2-macos/LICENSE-LWJGL");
const LICENSE_FILE: &str = "LICENSE-LWJGL.txt";

/// Mojang's arm64 OpenAL Soft 1.23.1 (LWJGL 3.3.3's natives, as in 1.21.x's version files), under the game's libraries.
pub const OPENAL_JAR: &str = "org/lwjgl/lwjgl-openal/3.3.3/lwjgl-openal-3.3.3-natives-macos-arm64.jar";
pub const OPENAL_URL: &str = "https://libraries.minecraft.net/org/lwjgl/lwjgl-openal/3.3.3/lwjgl-openal-3.3.3-natives-macos-arm64.jar";
pub const OPENAL_SHA1: &str = "0c78b078de2fb52f45aa55d04db889a560f3544f";
pub const OPENAL_SIZE: u64 = 471_012;
const OPENAL_ENTRY: &str = "macos/arm64/org/lwjgl/openal/libopenal.dylib";

/// Whether a launch runs natively on this Apple silicon Mac with Flint's arm64 LWJGL 2: the version's macOS natives are
/// exactly 1.8.9's (LWJGL 2.9.2-nightly-20140822 plus the two it never needs), the loader brings none, and its Java
/// (`java_component`, Mojang's runtime name) has an arm64 build (Mojang has none of Java 8, `jre-legacy`).
pub fn applies(version: &Value, loader: Option<&Value>, java_component: &str) -> bool {
    cfg!(all(target_os = "macos", target_arch = "aarch64"))
        && (ENABLED || std::env::var_os(ARM64_ENV).is_some())
        && std::env::var_os(ROSETTA_ENV).is_none()
        && replaceable(version, loader, java_component)
}

fn replaceable(version: &Value, loader: Option<&Value>, java_component: &str) -> bool {
    if java_component == "jre-legacy" {
        return false;
    }
    let mac_classifier = |lib: &Value| lib["name"].as_str().and_then(|n| n.split(':').nth(3)).is_some_and(|c| c.starts_with("natives-macos") || c.starts_with("natives-osx"));
    if loader.and_then(|l| l["libraries"].as_array()).into_iter().flatten().any(mac_classifier) {
        return false;
    }
    let mut lwjgl = false;
    for lib in version["libraries"].as_array().into_iter().flatten() {
        let Some(allowed) = allowed_on_mac(lib.get("rules")) else { return false };
        if !allowed {
            continue;
        }
        if mac_classifier(lib) {
            return false;
        }
        if lib["natives"]["osx"].is_null() {
            continue;
        }
        match lib["name"].as_str().unwrap_or_default() {
            LWJGL_PLATFORM => lwjgl = true,
            name if NOT_NEEDED.contains(&name) => {}
            _ => return false,
        }
    }
    lwjgl
}

/// Mojang's library rules for macOS, by OS name; `None` for a rule this doesn't read (an OS version or architecture), so
/// such a version keeps Rosetta.
fn allowed_on_mac(rules: Option<&Value>) -> Option<bool> {
    let Some(rules) = rules.and_then(Value::as_array) else { return Some(true) };
    let mut allowed = false;
    for rule in rules {
        let os = &rule["os"];
        if os.as_object().is_some_and(|o| o.keys().any(|k| k != "name")) || rule.as_object().is_some_and(|r| r.keys().any(|k| k != "action" && k != "os")) {
            return None;
        }
        if os.is_null() || os["name"].as_str() == Some("osx") {
            allowed = rule["action"].as_str() == Some("allow");
        }
    }
    Some(allowed)
}

/// For the natives jar `library` (a version file's library name): the files Flint puts in place itself, left out of the
/// jar's unpacking.
pub fn skip_replaced(library: &str, exclude: &mut Vec<String>) {
    if library == LWJGL_PLATFORM {
        exclude.extend(REPLACED.iter().map(|f| (*f).to_owned()));
    }
}

/// Puts the arm64 liblwjgl.dylib and openal.dylib in a native launch's natives folder, after the version's natives jars are
/// unpacked there. `lib_root`: the game's libraries folder (holding [OPENAL_JAR], downloaded and SHA-1 checked by then).
pub fn install(natives_dir: &Path, lib_root: &Path) -> Result<(), String> {
    let lwjgl = checked(LIBLWJGL)?;
    put(&natives_dir.join(REPLACED[0]), lwjgl)?;
    put(&natives_dir.join(LICENSE_FILE), LICENSE.as_bytes())?;
    let openal = read_entry(&lib_root.join(OPENAL_JAR), OPENAL_ENTRY)?;
    put(&natives_dir.join(REPLACED[1]), &openal)
}

fn checked(bytes: &[u8]) -> Result<&[u8], String> {
    if hex::encode(Sha256::digest(bytes)) == LIBLWJGL_SHA256 {
        Ok(bytes)
    } else {
        Err("Flint's Apple silicon LWJGL library is damaged. Reinstall Flint, then press Play.".into())
    }
}

/// Writes `bytes` to `path` unless it already holds them. Through a new file renamed over the old one: a game of this
/// version still running keeps the file it loaded untouched.
fn put(path: &Path, bytes: &[u8]) -> Result<(), String> {
    if std::fs::read(path).is_ok_and(|current| current == bytes) {
        return Ok(());
    }
    let name = path.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let temp = path.with_file_name(format!(".{name}.flint-new"));
    std::fs::write(&temp, bytes).map_err(|e| format!("Could not write {name}: {e}"))?;
    std::fs::rename(&temp, path).map_err(|e| {
        let _ = std::fs::remove_file(&temp);
        format!("Could not put {name} in place: {e}")
    })
}

fn read_entry(jar: &Path, entry: &str) -> Result<Vec<u8>, String> {
    let file = std::fs::File::open(jar).map_err(|e| format!("Could not open Mojang's arm64 OpenAL ({e})"))?;
    let mut archive = zip::ZipArchive::new(std::io::BufReader::new(file)).map_err(|e| format!("Could not read Mojang's arm64 OpenAL ({e})"))?;
    let mut found = archive.by_name(entry).map_err(|e| format!("Mojang's arm64 OpenAL has no {entry} ({e})"))?;
    let mut bytes = Vec::with_capacity(usize::try_from(found.size()).unwrap_or(0));
    std::io::Read::read_to_end(&mut found, &mut bytes).map_err(|e| e.to_string())?;
    Ok(bytes)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    /// 1.8.9's libraries with natives, as in Mojang's version file (trimmed to what matters here).
    fn v189() -> Value {
        let natives = json!({ "linux": "natives-linux", "osx": "natives-osx", "windows": "natives-windows" });
        let mac = json!([{ "action": "allow", "os": { "name": "osx" } }]);
        let not_mac = json!([{ "action": "allow" }, { "action": "disallow", "os": { "name": "osx" } }]);
        json!({ "libraries": [
            { "name": "com.mojang:netty:1.6" },
            { "name": "org.lwjgl.lwjgl:lwjgl:2.9.4-nightly-20150209", "rules": not_mac },
            { "name": "org.lwjgl.lwjgl:lwjgl-platform:2.9.4-nightly-20150209", "rules": not_mac, "natives": natives },
            { "name": "org.lwjgl.lwjgl:lwjgl:2.9.2-nightly-20140822", "rules": mac },
            { "name": "org.lwjgl.lwjgl:lwjgl-platform:2.9.2-nightly-20140822", "rules": mac, "natives": natives, "extract": { "exclude": ["META-INF/"] } },
            { "name": "net.java.jinput:jinput-platform:2.0.5", "natives": natives },
            { "name": "tv.twitch:twitch-platform:6.5", "rules": [{ "action": "allow" }, { "action": "disallow", "os": { "name": "linux" } }], "natives": { "osx": "natives-osx", "windows": "natives-windows-${arch}" } }
        ] })
    }

    #[test]
    fn the_bundled_library_is_the_pinned_build() {
        let file = std::fs::read(Path::new(env!("CARGO_MANIFEST_DIR")).join("natives/lwjgl2-macos/liblwjgl-arm64.dylib")).unwrap();
        assert_eq!(hex::encode(Sha256::digest(&file)), LIBLWJGL_SHA256);
        assert!(checked(&file).is_ok());
        assert!(checked(b"not it").is_err());
        if cfg!(all(target_os = "macos", target_arch = "aarch64")) {
            assert_eq!(LIBLWJGL, &file[..]);
        } else {
            assert!(LIBLWJGL.is_empty(), "carried only by the Apple silicon build");
        }
    }

    #[test]
    fn only_1_8_9s_lwjgl_2_on_an_arm_java_is_replaced() {
        assert!(replaceable(&v189(), None, "java-runtime-delta"));
        // Mojang has no arm64 Java 8: vanilla 1.8.9 on its own Java keeps Rosetta.
        assert!(!replaceable(&v189(), None, "jre-legacy"));
        // Ornithe's profile is pure Java.
        let ornithe = json!({ "libraries": [{ "name": "net.fabricmc:fabric-loader:0.17.2" }] });
        assert!(replaceable(&v189(), Some(&ornithe), "java-runtime-delta"));
        // Any other Intel-only native keeps Rosetta, so does a loader bringing macOS natives.
        let mut other = v189();
        other["libraries"].as_array_mut().unwrap().push(json!({ "name": "com.example:native-thing:1.0", "natives": { "osx": "natives-osx" } }));
        assert!(!replaceable(&other, None, "java-runtime-delta"));
        let loader = json!({ "libraries": [{ "name": "org.lwjgl:lwjgl:3.3.3:natives-macos-arm64" }] });
        assert!(!replaceable(&v189(), Some(&loader), "java-runtime-delta"));
        // Another LWJGL 2 build (not the one the arm64 library matches) keeps Rosetta.
        let mut newer = v189();
        newer["libraries"][4]["name"] = json!("org.lwjgl.lwjgl:lwjgl-platform:2.9.4-nightly-20150209");
        assert!(!replaceable(&newer, None, "java-runtime-delta"));
        // LWJGL 3 versions (already native) and versions without macOS natives aren't touched.
        let lwjgl3 = json!({ "libraries": [{ "name": "org.lwjgl:lwjgl:3.3.3:natives-macos" }, { "name": "org.lwjgl:lwjgl:3.3.3:natives-macos-arm64" }] });
        assert!(!replaceable(&lwjgl3, None, "java-runtime-delta"));
        assert!(!replaceable(&json!({ "libraries": [{ "name": "com.google.guava:guava:21.0" }] }), None, "java-runtime-delta"));
        // A rule this doesn't read (an OS version) keeps Rosetta rather than guessing.
        let mut versioned = v189();
        versioned["libraries"][4]["rules"] = json!([{ "action": "allow", "os": { "name": "osx", "version": "^10\\.5\\.\\d$" } }]);
        assert!(!replaceable(&versioned, None, "java-runtime-delta"));
    }

    #[test]
    fn never_off_apple_silicon() {
        if !cfg!(all(target_os = "macos", target_arch = "aarch64")) {
            assert!(!applies(&v189(), None, "java-runtime-delta"));
        }
    }

    #[test]
    fn mac_rules() {
        assert_eq!(allowed_on_mac(None), Some(true));
        assert_eq!(allowed_on_mac(Some(&json!([{ "action": "allow", "os": { "name": "osx" } }]))), Some(true));
        assert_eq!(allowed_on_mac(Some(&json!([{ "action": "allow" }, { "action": "disallow", "os": { "name": "osx" } }]))), Some(false));
        assert_eq!(allowed_on_mac(Some(&json!([{ "action": "allow", "os": { "name": "windows" } }]))), Some(false));
        assert_eq!(allowed_on_mac(Some(&json!([{ "action": "allow", "os": { "name": "osx", "arch": "x86" } }]))), None);
        assert_eq!(allowed_on_mac(Some(&json!([{ "action": "allow", "features": { "is_demo_user": true } }]))), None);
    }

    #[test]
    fn only_the_lwjgl_platform_jar_leaves_its_two_files_out() {
        let mut exclude = vec!["META-INF/".to_owned()];
        skip_replaced("net.java.jinput:jinput-platform:2.0.5", &mut exclude);
        assert_eq!(exclude, ["META-INF/"]);
        skip_replaced(LWJGL_PLATFORM, &mut exclude);
        assert_eq!(exclude, ["META-INF/", "liblwjgl.dylib", "openal.dylib"]);
    }

    #[test]
    fn install_puts_both_libraries_in_place_and_keeps_them() {
        let dir = std::env::temp_dir().join(format!("flint-lwjgl2-mac-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let (natives, libs) = (dir.join("natives-arm64"), dir.join("libraries"));
        std::fs::create_dir_all(&natives).unwrap();
        let jar = libs.join(OPENAL_JAR);
        std::fs::create_dir_all(jar.parent().unwrap()).unwrap();
        {
            let mut zip = zip::ZipWriter::new(std::fs::File::create(&jar).unwrap());
            zip.start_file(OPENAL_ENTRY, zip::write::SimpleFileOptions::default()).unwrap();
            std::io::Write::write_all(&mut zip, b"openal soft arm64").unwrap();
            zip.finish().unwrap();
        }
        // Mojang's Intel files from an older unpacking are replaced.
        std::fs::write(natives.join("openal.dylib"), b"intel openal").unwrap();
        let file = std::fs::read(Path::new(env!("CARGO_MANIFEST_DIR")).join("natives/lwjgl2-macos/liblwjgl-arm64.dylib")).unwrap();
        let result = install(&natives, &libs);
        if cfg!(all(target_os = "macos", target_arch = "aarch64")) {
            result.unwrap();
            assert_eq!(std::fs::read(natives.join("liblwjgl.dylib")).unwrap(), file);
            assert!(std::fs::read_to_string(natives.join(LICENSE_FILE)).unwrap().contains("Lightweight Java Game Library"));
        } else {
            // Off Apple silicon the library isn't carried, so nothing is written (applies() is never true there).
            assert!(result.unwrap_err().contains("damaged"));
            put(&natives.join("liblwjgl.dylib"), &file).unwrap();
            put(&natives.join("openal.dylib"), &read_entry(&jar, OPENAL_ENTRY).unwrap()).unwrap();
        }
        assert_eq!(std::fs::read(natives.join("openal.dylib")).unwrap(), b"openal soft arm64");
        // A second time changes nothing (same file, same modification time) and leaves no temporary files.
        let before = std::fs::metadata(natives.join("openal.dylib")).unwrap().modified().unwrap();
        put(&natives.join("openal.dylib"), b"openal soft arm64").unwrap();
        assert_eq!(std::fs::metadata(natives.join("openal.dylib")).unwrap().modified().unwrap(), before);
        let names: Vec<String> = std::fs::read_dir(&natives).unwrap().map(|e| e.unwrap().file_name().to_string_lossy().into_owned()).collect();
        assert!(names.iter().all(|n| !n.contains("flint-new")), "{names:?}");
        assert!(read_entry(&jar, "missing").is_err());
        let _ = std::fs::remove_dir_all(&dir);
    }
}
