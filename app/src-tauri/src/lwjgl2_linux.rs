//! Minecraft 1.8.9 with Flint on Linux: Legacy Fabric's LWJGL 2 in place of Mojang's.
//!
//! Flint's 1.8.9 runs on Mojang's Java 21 (runtime.rs). Mojang's Linux LWJGL 2.9.4-nightly-20150209 native (liblwjgl64.so)
//! needs libjawt.so's `SUNWprivate_1.1` symbol version, which Java 11 and later no longer have, so it can't load
//! ("UnsatisfiedLinkError: ... libjawt.so: version `SUNWprivate_1.1' not found") and the game closed before its window
//! opened, on every Linux desktop (1.0.7; found 12-17 in the Linux test machine). Legacy Fabric's LWJGL 2.9.4 build (the same
//! BSD-licensed LWJGL with fixes for modern Java) has a native without that need (`liblwjgl-linux-amd64.so`, which its jar
//! loads by that name), so on Linux x86_64 with a Java newer than 8 its three files take the place of Mojang's lwjgl,
//! lwjgl_util and lwjgl-platform. They come from Legacy Fabric's own repository, by these exact URLs only (game.rs
//! `check_host`), SHA-1 and size pinned here like every library. Vanilla 1.8.9 on Java 8 keeps Mojang's; Windows and macOS
//! never take this path (no ELF symbol versions there; Apple silicon: lwjgl2_mac.rs). `FLINT_LWJGL2_MOJANG=1` keeps Mojang's.

use serde_json::Value;

/// Set (to anything) to launch with Mojang's LWJGL 2 as 1.0.7 did (the test of the crash this replaces).
const MOJANG_ENV: &str = "FLINT_LWJGL2_MOJANG";

/// Mojang's LWJGL 2 for 1.8.9 on Linux (Windows has the same names; macOS has 2.9.2-nightly-20140822): the libraries replaced.
const REPLACED: [&str; 3] = [
    "org.lwjgl.lwjgl:lwjgl:2.9.4-nightly-20150209",
    "org.lwjgl.lwjgl:lwjgl_util:2.9.4-nightly-20150209",
    "org.lwjgl.lwjgl:lwjgl-platform:2.9.4-nightly-20150209",
];

/// The natives folder of such a launch, beside the version's `natives` (Mojang's), so the two never share files.
pub const NATIVES_FOLDER: &str = "natives-lwjgl2-lf";

/// One of Legacy Fabric's files: where it goes under the game's libraries, where it comes from, its SHA-1 and size.
pub struct Pinned {
    pub key: &'static str,
    pub path: &'static str,
    pub url: &'static str,
    pub sha1: &'static str,
    pub size: u64,
    /// The natives jar, unpacked into [NATIVES_FOLDER] (its META-INF left out, as Mojang's).
    pub natives: bool,
}

/// Legacy Fabric's LWJGL 2.9.4+legacyfabric.15 (SHA-1s as published beside each file; checked 12-17).
pub const FILES: [Pinned; 3] = [
    Pinned {
        key: "org.lwjgl.lwjgl:lwjgl",
        path: "org/lwjgl/lwjgl/lwjgl/2.9.4+legacyfabric.15/lwjgl-2.9.4+legacyfabric.15.jar",
        url: "https://repo.legacyfabric.net/legacyfabric/org/lwjgl/lwjgl/lwjgl/2.9.4+legacyfabric.15/lwjgl-2.9.4+legacyfabric.15.jar",
        sha1: "4aa4a428a0af94c82d4cb700708733a9d448c8d7",
        size: 1_080_569,
        natives: false,
    },
    Pinned {
        key: "org.lwjgl.lwjgl:lwjgl_util",
        path: "org/lwjgl/lwjgl/lwjgl_util/2.9.4+legacyfabric.15/lwjgl_util-2.9.4+legacyfabric.15.jar",
        url: "https://repo.legacyfabric.net/legacyfabric/org/lwjgl/lwjgl/lwjgl_util/2.9.4+legacyfabric.15/lwjgl_util-2.9.4+legacyfabric.15.jar",
        sha1: "9fb7110ce0567de6134365d4b42d1652f215b801",
        size: 180_575,
        natives: false,
    },
    Pinned {
        key: "org.lwjgl.lwjgl:lwjgl-platform:natives",
        path: "org/lwjgl/lwjgl/lwjgl-platform/2.9.4+legacyfabric.15/lwjgl-platform-2.9.4+legacyfabric.15-natives-linux.jar",
        url: "https://repo.legacyfabric.net/legacyfabric/org/lwjgl/lwjgl/lwjgl-platform/2.9.4+legacyfabric.15/lwjgl-platform-2.9.4+legacyfabric.15-natives-linux.jar",
        sha1: "061d5d567dc1eed14f34b4639ab8406363c6eab4",
        size: 4_434_295,
        natives: true,
    },
];

/// Whether a launch uses Legacy Fabric's LWJGL 2: on Linux x86_64, the version's Linux libraries include Mojang's LWJGL
/// 2.9.4 (all three), the loader brings no LWJGL of its own, and the Java (`java_component`, Mojang's runtime name) isn't
/// Java 8 (`jre-legacy`), the only one Mojang's native loads on.
pub fn applies(version: &Value, loader: Option<&Value>, java_component: &str) -> bool {
    cfg!(all(target_os = "linux", target_arch = "x86_64")) && std::env::var_os(MOJANG_ENV).is_none() && replaceable(version, loader, java_component)
}

fn replaceable(version: &Value, loader: Option<&Value>, java_component: &str) -> bool {
    if java_component == "jre-legacy" {
        return false;
    }
    let lwjgl = |lib: &Value| lib["name"].as_str().is_some_and(|n| n.starts_with("org.lwjgl"));
    if loader.and_then(|l| l["libraries"].as_array()).into_iter().flatten().any(lwjgl) {
        return false;
    }
    let mut found = [false; 3];
    for lib in version["libraries"].as_array().into_iter().flatten() {
        let Some(i) = REPLACED.iter().position(|r| lib["name"].as_str() == Some(r)) else { continue };
        match allowed_on_linux(lib.get("rules")) {
            Some(true) => found[i] = true,
            Some(false) => {}
            None => return false,
        }
    }
    found.iter().all(|f| *f)
}

/// Mojang's library rules for Linux, by OS name; `None` for a rule this doesn't read (an OS version, an architecture, a
/// feature), so such a version keeps Mojang's.
fn allowed_on_linux(rules: Option<&Value>) -> Option<bool> {
    let Some(rules) = rules.and_then(Value::as_array) else { return Some(true) };
    let mut allowed = false;
    for rule in rules {
        let os = &rule["os"];
        if os.as_object().is_some_and(|o| o.keys().any(|k| k != "name")) || rule.as_object().is_some_and(|r| r.keys().any(|k| k != "action" && k != "os")) {
            return None;
        }
        if os.is_null() || os["name"].as_str() == Some("linux") {
            allowed = rule["action"].as_str() == Some("allow");
        }
    }
    Some(allowed)
}

/// Whether `library` (a version file's library name) is one of Mojang's LWJGL 2 libraries this replaces.
pub fn replaced(library: &str) -> bool {
    REPLACED.contains(&library)
}

/// Whether `url` is exactly one of the pinned files' URLs (the only Legacy Fabric addresses Flint downloads from).
pub fn pinned_url(url: &str) -> bool {
    FILES.iter().any(|f| f.url == url)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    /// 1.8.9's LWJGL libraries, as in Mojang's version file (trimmed to what matters here).
    fn v189() -> Value {
        let natives = json!({ "linux": "natives-linux", "osx": "natives-osx", "windows": "natives-windows" });
        let mac = json!([{ "action": "allow", "os": { "name": "osx" } }]);
        let not_mac = json!([{ "action": "allow" }, { "action": "disallow", "os": { "name": "osx" } }]);
        json!({ "libraries": [
            { "name": "com.mojang:netty:1.6" },
            { "name": "org.lwjgl.lwjgl:lwjgl:2.9.4-nightly-20150209", "rules": not_mac },
            { "name": "org.lwjgl.lwjgl:lwjgl_util:2.9.4-nightly-20150209", "rules": not_mac },
            { "name": "org.lwjgl.lwjgl:lwjgl-platform:2.9.4-nightly-20150209", "rules": not_mac, "natives": natives, "extract": { "exclude": ["META-INF/"] } },
            { "name": "org.lwjgl.lwjgl:lwjgl:2.9.2-nightly-20140822", "rules": mac },
            { "name": "org.lwjgl.lwjgl:lwjgl_util:2.9.2-nightly-20140822", "rules": mac },
            { "name": "org.lwjgl.lwjgl:lwjgl-platform:2.9.2-nightly-20140822", "rules": mac, "natives": natives },
            { "name": "net.java.jinput:jinput-platform:2.0.5", "natives": natives }
        ] })
    }

    #[test]
    fn mojangs_lwjgl_2_on_a_java_newer_than_8_is_replaced() {
        assert!(replaceable(&v189(), None, "java-runtime-delta"), "Flint's 1.8.9 (Java 21)");
        assert!(replaceable(&v189(), None, "java-runtime-epsilon"));
        assert!(!replaceable(&v189(), None, "jre-legacy"), "vanilla 1.8.9 on Java 8 keeps Mojang's");
        let ornithe = json!({ "libraries": [{ "name": "net.fabricmc:fabric-loader:0.20.1" }] });
        assert!(replaceable(&v189(), Some(&ornithe), "java-runtime-delta"));
        let own = json!({ "libraries": [{ "name": "org.lwjgl.lwjgl:lwjgl:2.9.4+legacyfabric.9" }] });
        assert!(!replaceable(&v189(), Some(&own), "java-runtime-delta"), "a loader with its own LWJGL keeps it");
        let mut partial = v189();
        partial["libraries"].as_array_mut().unwrap().remove(2);
        assert!(!replaceable(&partial, None, "java-runtime-delta"), "all three or none");
        let mut linux_off = v189();
        linux_off["libraries"][3]["rules"] = json!([{ "action": "allow", "os": { "name": "windows" } }]);
        assert!(!replaceable(&linux_off, None, "java-runtime-delta"));
        let mut versioned = v189();
        versioned["libraries"][1]["rules"] = json!([{ "action": "allow", "os": { "name": "linux", "arch": "x86" } }]);
        assert!(!replaceable(&versioned, None, "java-runtime-delta"), "a rule this doesn't read keeps Mojang's");
        let lwjgl3 = json!({ "libraries": [{ "name": "org.lwjgl:lwjgl:3.3.3" }, { "name": "org.lwjgl:lwjgl:3.3.3:natives-linux" }] });
        assert!(!replaceable(&lwjgl3, None, "java-runtime-delta"), "LWJGL 3 versions are untouched");
    }

    #[test]
    fn windows_and_macos_never_take_it() {
        // Their launch plans stay exactly as before: this is the only switch game.rs reads for the Linux replacement.
        if !cfg!(all(target_os = "linux", target_arch = "x86_64")) {
            assert!(!applies(&v189(), None, "java-runtime-delta"));
            assert!(!applies(&v189(), None, "java-runtime-epsilon"));
        }
    }

    #[test]
    fn only_mojangs_three_are_replaced() {
        for name in REPLACED {
            assert!(replaced(name));
        }
        assert!(!replaced("org.lwjgl.lwjgl:lwjgl:2.9.2-nightly-20140822"), "macOS's");
        assert!(!replaced("net.java.jinput:jinput-platform:2.0.5"), "jinput's natives stay Mojang's");
    }

    #[test]
    fn the_files_are_pinned_to_legacy_fabrics_repository() {
        for f in &FILES {
            assert_eq!(f.url, format!("https://repo.legacyfabric.net/legacyfabric/{}", f.path));
            assert_eq!(f.sha1.len(), 40);
            assert!(f.sha1.chars().all(|c| c.is_ascii_hexdigit() && !c.is_ascii_uppercase()));
            assert!(f.size > 100_000);
            assert!(pinned_url(f.url));
        }
        assert_eq!(FILES.iter().filter(|f| f.natives).count(), 1);
        assert!(FILES[2].path.ends_with("-natives-linux.jar") && FILES[2].natives);
        assert!(!pinned_url("https://repo.legacyfabric.net/legacyfabric/org/lwjgl/lwjgl/lwjgl/2.9.4+legacyfabric.16/lwjgl-2.9.4+legacyfabric.16.jar"));
        assert!(!pinned_url("http://repo.legacyfabric.net/legacyfabric/org/lwjgl/lwjgl/lwjgl/2.9.4+legacyfabric.15/lwjgl-2.9.4+legacyfabric.15.jar"));
    }
}
