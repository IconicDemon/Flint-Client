// The packed runtime jars' layout, shared with the app (src/runtime.rs unpacks with the same code).
#[path = "src/runtime_pack.rs"]
#[allow(dead_code)]
mod runtime_pack;

fn main() {
    println!("cargo:rerun-if-env-changed=FLINT_AI_GATEWAY_URL");
    println!("cargo:rerun-if-env-changed=FLINT_DISCORD_URL");
    // Friends' server (src/social.rs), as the game runtime's services get it (game-runtime/flint-services.gradle).
    println!("cargo:rerun-if-env-changed=FLINT_SUPABASE_URL");
    println!("cargo:rerun-if-env-changed=FLINT_SUPABASE_ANON_KEY");
    // Set by scripts/release-build.mjs; plain `cargo build` and dev builds have no build number.
    println!("cargo:rerun-if-env-changed=FLINT_BUILD");
    println!("cargo:rerun-if-env-changed=FLINT_COMMIT");
    // Which services a build talks to (src/channel.rs): production, or Flint's staging project and staging Store.
    println!("cargo:rerun-if-env-changed=FLINT_CHANNEL");
    println!("cargo:rerun-if-env-changed=FLINT_STORE_URL");
    println!("cargo:rerun-if-env-changed=FLINT_ATTEST_SK");
    check_channel();
    check_sqlite_flags();
    embed_game_runtime();
    embed_attest_key();
    tauri_build::build()
}

/// XOR pad (also in src/integrity.rs) so the baked launch-signing key isn't a plain literal in the binary. This is
/// obfuscation, not encryption: a determined reverse-engineer can recover the key; it defeats a `strings` grep and casual
/// extraction. The real guarantee is that a foreign launcher has no key at all — see src/integrity.rs and Integrity.java.
const ATTEST_PAD: [u8; 32] = [
    0x9e, 0x3b, 0x7a, 0xd1, 0x42, 0xf0, 0x18, 0xcc, 0x6b, 0xa5, 0x2d, 0x84, 0x57, 0xe9, 0x10, 0x3f,
    0xc2, 0x76, 0x4d, 0xbb, 0x91, 0x08, 0xef, 0x5a, 0x33, 0xd7, 0x6e, 0x1c, 0xa0, 0x49, 0x82, 0xf5,
];

/// The development signing key's file, for local builds that don't set `FLINT_ATTEST_SK`: `FLINT_ATTEST_SK_FILE` when set,
/// else `%USERPROFILE%\FlintQA\.integrity-keys\attest-dev-sk.pkcs8.b64` (the development computer's layout, found the same
/// way it always was, without a user name written into the source). Absent on CI and elsewhere, so those build without it.
fn dev_attest_key_file() -> Option<std::path::PathBuf> {
    println!("cargo:rerun-if-env-changed=FLINT_ATTEST_SK_FILE");
    println!("cargo:rerun-if-env-changed=USERPROFILE");
    if let Some(file) = std::env::var_os("FLINT_ATTEST_SK_FILE").filter(|v| !v.is_empty()) {
        return Some(file.into());
    }
    let home = std::env::var_os("USERPROFILE").filter(|v| !v.is_empty())?;
    Some(std::path::Path::new(&home).join("FlintQA").join(".integrity-keys").join("attest-dev-sk.pkcs8.b64"))
}

/// Bakes the launcher's launch-signing key into the binary (obfuscated) so a shipped launcher signs genuine launches with
/// no environment set on the player's PC. The key comes from `FLINT_ATTEST_SK` (base64 PKCS#8 DER) in the build environment
/// — a release build sets it to the production key; a local build falls back to the development key file when present. The
/// private key never reaches the repo: only its XOR-obfuscated bytes land in `OUT_DIR`, and the public half is already in
/// the game runtime. With no key at all the baked slice is empty and the launcher signs nothing, so with enforcement on
/// such an unofficial build runs with Flint's features off (intended — only real Flint builds carry the key).
///
/// Release safety (a mismatch would turn Flint off for every real player, with nothing visibly wrong in the launcher):
/// - the baked key's public half must equal the public key the game runtime verifies with (`PUBLIC_KEY_B64` in
///   Integrity.java, read from this repo) — otherwise the build stops here;
/// - a release-profile build (`cargo build --release`, `tauri build`) with no key at all stops too, unless
///   `FLINT_ATTEST_ALLOW_UNSIGNED=1` says that is intended (an unofficial build that will run with Flint off).
fn embed_attest_key() {
    use base64::Engine;
    let dev_key_file = dev_attest_key_file();
    if let Some(file) = &dev_key_file {
        println!("cargo:rerun-if-changed={}", file.display());
    }
    println!("cargo:rerun-if-env-changed=FLINT_ATTEST_ALLOW_UNSIGNED");
    let out_dir = std::path::PathBuf::from(std::env::var("OUT_DIR").unwrap());
    let from_env = std::env::var("FLINT_ATTEST_SK").ok().filter(|v| !v.trim().is_empty());
    let source = match (&from_env, &dev_key_file) {
        (Some(_), _) | (None, None) => "FLINT_ATTEST_SK".to_owned(),
        (None, Some(file)) => file.display().to_string(),
    };
    let b64 = from_env.or_else(|| dev_key_file.and_then(|file| std::fs::read_to_string(file).ok()));
    let obf: Vec<u8> = match b64 {
        Some(b64) => {
            let der = base64::engine::general_purpose::STANDARD
                .decode(b64.trim())
                .expect("FLINT_ATTEST_SK / the dev key must be valid base64 PKCS#8 DER");
            check_attest_key_matches_runtime(&der, &source);
            der.iter().enumerate().map(|(i, b)| b ^ ATTEST_PAD[i % ATTEST_PAD.len()]).collect()
        }
        None => {
            let release = std::env::var("PROFILE").is_ok_and(|p| p == "release");
            let allowed = std::env::var("FLINT_ATTEST_ALLOW_UNSIGNED").is_ok_and(|v| v.trim() == "1");
            if release && !allowed {
                panic!(
                    "release build without a launch-signing key: set FLINT_ATTEST_SK (base64 PKCS#8 DER of the key whose public \
                     half is PUBLIC_KEY_B64 in game-runtime/.../integrity/Integrity.java). Without it every launch from this \
                     launcher is unsigned and the game turns Flint's features off for every player. (Set \
                     FLINT_ATTEST_ALLOW_UNSIGNED=1 only for an unofficial build that should run with Flint off.)"
                );
            }
            println!("cargo:warning=no launch-signing key (FLINT_ATTEST_SK unset and no dev key file); this build signs no launches, so with enforcement on it runs with Flint's features off");
            Vec::new()
        }
    };
    std::fs::write(out_dir.join("attest_key.rs"), format!("pub const ATTEST_SK_OBF: &[u8] = &{obf:?};\n"))
        .expect("write the baked attest key");
}

/// The game runtime's copy of the launch key's public half (shared by every line, 1.8.9 included).
const RUNTIME_INTEGRITY_JAVA: &str = "../../game-runtime/src/client/java/com/flintclient/client/integrity/Integrity.java";

/// Stops the build unless the key being baked is the one the game runtime verifies with. Never prints key material.
fn check_attest_key_matches_runtime(private_der: &[u8], source: &str) {
    use base64::Engine;
    use rsa::pkcs8::{DecodePrivateKey, EncodePublicKey};
    let manifest = std::path::PathBuf::from(std::env::var("CARGO_MANIFEST_DIR").unwrap());
    let java_path = manifest.join(RUNTIME_INTEGRITY_JAVA);
    println!("cargo:rerun-if-changed={}", java_path.display());
    let java = std::fs::read_to_string(&java_path).unwrap_or_else(|e| {
        panic!("can't read the game runtime's launch public key at {} ({e}); refusing to bake an unchecked key", java_path.display())
    });
    let runtime_b64 = runtime_public_key_b64(&java)
        .unwrap_or_else(|| panic!("no PUBLIC_KEY_B64 string in {}; refusing to bake an unchecked key", java_path.display()));
    let runtime_der = base64::engine::general_purpose::STANDARD
        .decode(runtime_b64)
        .expect("Integrity.java PUBLIC_KEY_B64 must be valid base64");
    let key = rsa::RsaPrivateKey::from_pkcs8_der(private_der)
        .unwrap_or_else(|_| panic!("the launch-signing key from {source} is not a PKCS#8 RSA private key"));
    let baked_public = key.to_public_key().to_public_key_der().expect("encode the launch key's public half");
    if baked_public.as_bytes() != runtime_der.as_slice() {
        panic!(
            "the launch-signing key from {source} does NOT match the game runtime's public key (PUBLIC_KEY_B64 in {}). \
             A launcher built like this would sign launches the game rejects, turning Flint off for every player. Use the \
             matching key, or rotate both halves together.",
            java_path.display()
        );
    }
}

/// The `PUBLIC_KEY_B64` value from Integrity.java: its string literals joined (`"..." + "..."` up to the `;`).
fn runtime_public_key_b64(java: &str) -> Option<String> {
    let start = java.find("PUBLIC_KEY_B64 =")?;
    let decl = &java[start..start + java[start..].find(';')?];
    let joined: String = decl.split('"').skip(1).step_by(2).collect();
    (!joined.is_empty()).then_some(joined)
}

/// Flint's production Supabase project and Store, and its staging project: a build never mixes them up.
const PRODUCTION_SUPABASE_REF: &str = "vkqzlqjbpvxrskwpvijt";
const STAGING_SUPABASE_REF: &str = "mxgeolovubvnjjhwihsi";
const PRODUCTION_STORE_HOST: &str = "store.flintclient.com";

/// The bundled SQLite's build flags (.cargo/config.toml `[env] LIBSQLITE3_FLAGS`, which leave out FTS, R-tree, dbstat,
/// STAT4 and soundex) only reach the build scripts when cargo runs from app/src-tauri: cargo reads `.cargo/config.toml`
/// from its working directory, not from `--manifest-path`. Run from elsewhere, SQLite keeps those extensions (about 430 KB)
/// with no other sign, so say it here, and hand the flags to the import adapter test, which names the cause.
fn check_sqlite_flags() {
    println!("cargo:rerun-if-env-changed=LIBSQLITE3_FLAGS");
    let flags = std::env::var("LIBSQLITE3_FLAGS").unwrap_or_default();
    if flags.trim().is_empty() {
        println!(
            "cargo:warning=LIBSQLITE3_FLAGS is not set: run cargo from app/src-tauri so its .cargo/config.toml applies (else the bundled SQLite keeps FTS and R-tree, about 430 KB)"
        );
    }
    println!("cargo:rustc-env=FLINT_SQLITE_FLAGS={}", flags.trim());
}

/// A staging build (`FLINT_CHANNEL=staging`) must have every staging service and none of production's, or it stops here:
/// it can never fall back to production because something was left unset. A release build of the production channel
/// refuses the staging project, so a test build can't go out as a release by mistake.
fn check_channel() {
    let env = |name: &str| std::env::var(name).unwrap_or_default().trim().to_owned();
    let channel = env("FLINT_CHANNEL");
    let supabase = env("FLINT_SUPABASE_URL");
    let key = env("FLINT_SUPABASE_ANON_KEY");
    let store = env("FLINT_STORE_URL");
    let release = std::env::var("PROFILE").is_ok_and(|p| p == "release");
    match channel.as_str() {
        "staging" => {
            let mut missing = Vec::new();
            if supabase.is_empty() || key.is_empty() {
                missing.push("FLINT_SUPABASE_URL and FLINT_SUPABASE_ANON_KEY (the staging project's address and publishable key)");
            }
            if store.is_empty() {
                missing.push("FLINT_STORE_URL (the staging Store's https origin)");
            }
            if !missing.is_empty() {
                panic!("A staging build (FLINT_CHANNEL=staging) needs {}: stopping rather than talk to production.", missing.join(" and "));
            }
            if supabase.contains(PRODUCTION_SUPABASE_REF) || store.contains(PRODUCTION_STORE_HOST) {
                panic!("A staging build (FLINT_CHANNEL=staging) was given a production address: stopping.");
            }
            if !store.starts_with("https://") {
                panic!("FLINT_STORE_URL must be the staging Store's https origin.");
            }
        }
        "" | "production" => {
            if release && supabase.contains(STAGING_SUPABASE_REF) {
                panic!("A release build was given Flint's staging project: set FLINT_CHANNEL=staging for a staging build.");
            }
        }
        other => panic!("Unknown FLINT_CHANNEL {other:?}: use staging, or leave it unset for production."),
    }
}

/// The Minecraft lines `game-runtime/` builds a jar for (src/runtime.rs embeds one per line), each with
/// the Minecraft version it is compiled against. 26.4 is the main build (`./gradlew build`); the other
/// 26.x lines are built with `-Pminecraft_version=<version>` (26.1's one jar, built against 26.1.2, serves
/// every 26.1 release; 26.4's, the main build against 26.4.1, serves 26.4 and 26.4.1), and the obfuscated 1.21.x and 1.19.x lines by the `legacy` build
/// (`./gradlew -p legacy build -Pminecraft_version=<version>`); 1.8.9 has a code base of its own (`./gradlew -p legacy189 build`).
const RUNTIME_LINES: &[(&str, &str)] = &[
    ("26.4", "26.4.1"),
    ("26.3", "26.3"),
    ("26.2", "26.2"),
    ("26.1", "26.1.2"),
    ("1.21.11", "1.21.11"),
    ("1.21.10", "1.21.10"),
    ("1.21.1", "1.21.1"),
    ("1.19.2", "1.19.2"),
    ("1.19", "1.19"),
    ("1.8.9", "1.8.9"),
];

/// The order the jars are packed in. src/runtime.rs unpacks a line by reading the stream up to the end of its jar, so the
/// lines players start most come first (the newest line, then 1.8.9), and the rest sit beside the lines they share most
/// of their files with.
const PACK_ORDER: &[&str] = &["26.4", "1.8.9", "26.3", "26.2", "26.1", "1.21.11", "1.21.10", "1.21.1", "1.19.2", "1.19"];

/// Brotli at quality 9 with a 32 MiB window ("large window" brotli, which src/runtime.rs's decoder reads): each jar's
/// files are stored uncompressed first (`stored_jar`), so brotli sees the class files themselves and finds what a line
/// shares with the lines packed before it, even where the bytecode differs a little. The seven jars (about 66 MB stored,
/// 33 MB as Gradle builds them) pack into about 5 MB; packing the jars as built, with a 16 MiB window, gave 11.7 MB.
/// Higher qualities pack smaller but unpack slower, and a launch waits for the unpack: measured on the 1.0.4 jars (71 MB
/// stored) with this decoder, quality 9 packs to 5.58 MB, 10 to 5.20 MB and 11 to 5.04 MB (also with a larger block
/// size or without literal context modelling, 5.07 and 5.08 MB), but every line then unpacks about 30% slower (26.3:
/// 29 -> 40 ms, 1.21.1: 64 -> 83 ms). Reading the skipped lines in 1 MiB pieces instead of std::io::copy's 8 KiB
/// didn't make it faster either.
///
/// Since 1.0.5 round 13 the stream holds each file once (runtime_pack.rs): with nine lines of about 13 MB stored each,
/// lines further apart than the window (26.3 and 1.21.x, 1.8.9 and 1.19) each carried their own copy of the files they
/// share. Measured on the round-13 jars (108 MB of files, 44 MB of them distinct): jar after jar packed to 10.65 MB in
/// the app (9.86 MB in the node experiment), each file once to 7.87 MB in the same experiment, and every line but the first
/// decodes less to unpack. Quality 10 / 11 would pack that to 7.19 / 6.96 MB (FLINT_PACK_QUALITY, measurements only).
///
/// Since 1.0.7 the stream starts with a media part (runtime_pack::LEAD_PARTS): the sounds and JPEG/PNG images (12 MB
/// of winter music among them), which brotli can't shrink, go first, so they no longer sit in the window between the
/// class files the lines share. Measured on the 1.0.7 jars (68.4 MB of distinct files): 24.90 MB -> 23.77 MB, the jars
/// byte-identical, and every line decodes the same amount as before.
///
/// Since 1.0.8, quality 11: the jar a session plays is unpacked once, in the background when Flint opens (game.rs
/// `prepare_first_play`, runtime::warm), so a Play no longer waits for the decoder. Measured on the 1.0.7 jars (73.8 MB
/// stored): 23.88 MB at quality 9, 22.49 MB at 11 (1.30 MB less in every installer), every line unpacking in 179 ms at
/// 9 and 225 ms at 11 (all nine, on a loaded 12-core PC); a larger window (26 bits) gained nothing. Packing takes about two
/// and a half minutes instead of half a minute, once per change of the jars.
const PACK_QUALITY: i32 = 11;
const PACK_WINDOW_BITS: i32 = 25;

/// The jar as Gradle built it, with every entry stored instead of deflated: the same files, names, order and times, which
/// Fabric and Java load exactly as before (a stored entry is only read, never inflated). This is the jar the app installs
/// in a profile's `mods` folder, about twice the size of Gradle's on disk.
fn stored_jar(line: &str, jar: &[u8]) -> Vec<u8> {
    use std::io::{Read, Write};
    if jar.is_empty() {
        return Vec::new();
    }
    let mut archive = zip::ZipArchive::new(std::io::Cursor::new(jar)).unwrap_or_else(|e| panic!("the {line} runtime jar can't be read: {e}"));
    let mut out = zip::ZipWriter::new(std::io::Cursor::new(Vec::with_capacity(jar.len() * 2)));
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i).expect("a runtime jar entry");
        let mut options = zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Stored);
        if let Some(time) = entry.last_modified() {
            options = options.last_modified_time(time);
        }
        let name = entry.name().to_owned();
        if entry.is_dir() {
            out.add_directory(name, options).expect("store a runtime jar folder");
        } else {
            let mut bytes = Vec::with_capacity(entry.size() as usize);
            entry.read_to_end(&mut bytes).expect("read a runtime jar entry");
            out.start_file(name, options).expect("store a runtime jar entry");
            out.write_all(&bytes).expect("store a runtime jar entry");
        }
    }
    out.finish().expect("write the stored runtime jar").into_inner()
}

/// Whether a stored runtime jar's `assets/flintclient/flint-services.json` names Flint's services (game-runtime/flint-services.gradle).
fn jar_names_services(jar: &[u8]) -> bool {
    let Ok(mut archive) = zip::ZipArchive::new(std::io::Cursor::new(jar)) else {
        return false;
    };
    let Ok(mut entry) = archive.by_name("assets/flintclient/flint-services.json") else {
        return false;
    };
    let mut text = String::new();
    std::io::Read::read_to_string(&mut entry, &mut text).is_ok() && text.replace(char::is_whitespace, "").contains("\"configured\":true")
}

/// Where each file's data sits in a stored jar (start, length): what runtime_pack.rs shares between lines.
fn file_ranges(line: &str, jar: &[u8]) -> Vec<(usize, usize)> {
    if jar.is_empty() {
        return Vec::new();
    }
    let mut archive = zip::ZipArchive::new(std::io::Cursor::new(jar)).unwrap_or_else(|e| panic!("the stored {line} runtime jar can't be read: {e}"));
    (0..archive.len())
        .filter_map(|i| {
            let entry = archive.by_index_raw(i).expect("a stored runtime jar entry");
            (!entry.is_dir()).then(|| (entry.data_start() as usize, entry.compressed_size() as usize))
        })
        .collect()
}

/// Where each already-compressed file's data (sounds, JPEG and PNG images) sits in a stored jar: the media part.
fn media_ranges(line: &str, jar: &[u8]) -> Vec<(usize, usize)> {
    if jar.is_empty() {
        return Vec::new();
    }
    let mut archive = zip::ZipArchive::new(std::io::Cursor::new(jar)).unwrap_or_else(|e| panic!("the stored {line} runtime jar can't be read: {e}"));
    (0..archive.len())
        .filter_map(|i| {
            let entry = archive.by_index_raw(i).expect("a stored runtime jar entry");
            let name = entry.name().to_ascii_lowercase();
            let media = [".ogg", ".jpg", ".jpeg", ".png"].iter().any(|ext| name.ends_with(ext));
            (media && !entry.is_dir()).then(|| (entry.data_start() as usize, entry.compressed_size() as usize))
        })
        .collect()
}

/// Embeds Flint's in-game runtime jars (built by `game-runtime/`, versioned with the app), one per Minecraft line, packed
/// into one brotli stream (`flint-runtimes.br`) with the list of what is in it (`flint-runtimes.rs`: each line's jar size
/// and SHA-256, in stream order). The stream is unpacked again here and checked against that list before the app is
/// built. Without a jar the app still builds; profiles on that line then simply don't get Flint's in-game menu.
fn embed_game_runtime() {
    use sha2::Digest;
    use std::io::Read;

    println!("cargo:rerun-if-changed=src/runtime_pack.rs");
    assert_eq!(PACK_ORDER.len(), RUNTIME_LINES.len(), "every runtime line is packed once");
    let manifest = std::path::PathBuf::from(std::env::var("CARGO_MANIFEST_DIR").unwrap());
    let version = std::env::var("CARGO_PKG_VERSION").unwrap();
    let out_dir = std::path::PathBuf::from(std::env::var("OUT_DIR").unwrap());
    let mut stream = Vec::new();
    let mut known = std::collections::HashMap::new();
    let mut own_total = 0usize;
    let mut stored_jars = Vec::new();
    let mut listing = String::from("&[\n");
    for line in PACK_ORDER {
        let i = RUNTIME_LINES.iter().position(|(l, _)| l == line).expect("every packed line is a runtime line");
        let minecraft = RUNTIME_LINES[i].1;
        let jar = if i == 0 {
            manifest.join(format!("../../game-runtime/build/libs/flint-game-runtime-{version}.jar"))
        } else {
            manifest.join(format!("../../game-runtime/build/mc-{line}/libs/flint-game-runtime-{version}+{line}.jar"))
        };
        println!("cargo:rerun-if-changed={}", jar.display());
        let bytes = std::fs::read(&jar).unwrap_or_else(|_| {
            let build = if i == 0 {
                "./gradlew build".to_string()
            } else if minecraft == "1.8.9" {
                "./gradlew -p legacy189 build".to_string()
            } else if minecraft.starts_with("1.") {
                format!("./gradlew -p legacy build -Pminecraft_version={minecraft}")
            } else {
                format!("./gradlew build -Pminecraft_version={minecraft}")
            };
            println!("cargo:warning=game-runtime jar for Minecraft {line} not found at {}; building without Flint's in-game menu on {line} (run {build} in game-runtime/)", jar.display());
            Vec::new()
        });
        let bytes = stored_jar(line, &bytes);
        if !bytes.is_empty() && !jar_names_services(&bytes) {
            // The game then uses the app's own project, passed at launch (social.rs game_args); said so a release can check.
            println!("cargo:warning=the {line} runtime jar was built without Flint's services (FLINT_SUPABASE_URL unset for gradle): the game will use the app's own at launch");
        }
        let sha256: [u8; 32] = sha2::Sha256::digest(&bytes).into();
        listing.push_str(&format!("    ({line:?}, {}, {sha256:?}),\n", bytes.len()));
        stored_jars.push(bytes);
    }
    listing.push(']');

    // The media part first (runtime_pack::LEAD_PARTS): every line's already-compressed files, each once.
    let mut media = Vec::new();
    let mut media_files = Vec::new();
    let mut media_seen = std::collections::HashSet::new();
    for (index, jar) in stored_jars.iter().enumerate() {
        for (start, len) in media_ranges(PACK_ORDER[index], jar) {
            let data = &jar[start..start + len];
            if len >= runtime_pack::SHARED_MIN && media_seen.insert(<[u8; 32]>::from(sha2::Sha256::digest(data))) {
                media_files.push((media.len(), len));
                media.extend_from_slice(data);
            }
        }
    }
    let (steps, own) = runtime_pack::split(&media, &media_files, &mut known, own_total, |data| <[u8; 32]>::from(sha2::Sha256::digest(data)));
    own_total += own.len();
    runtime_pack::write_part(&mut stream, &steps, &own);
    for (index, bytes) in stored_jars.iter().enumerate() {
        // Each file's bytes go into the stream once (runtime_pack.rs): a later line copies what an earlier one holds.
        let files = file_ranges(PACK_ORDER[index], bytes);
        let (steps, own) = runtime_pack::split(bytes, &files, &mut known, own_total, |data| <[u8; 32]>::from(sha2::Sha256::digest(data)));
        own_total += own.len();
        runtime_pack::write_part(&mut stream, &steps, &own);
    }
    assert!(u32::try_from(own_total).is_ok(), "the packed jars' offsets fit in 32 bits");

    // FLINT_PACK_QUALITY: measurements only, ignored by release builds (always PACK_QUALITY).
    println!("cargo:rerun-if-env-changed=FLINT_PACK_QUALITY");
    let quality = std::env::var("FLINT_PACK_QUALITY").ok().and_then(|q| q.trim().parse().ok()).filter(|q| (0..=11).contains(q) && std::env::var("PROFILE").is_ok_and(|p| p != "release")).unwrap_or(PACK_QUALITY);
    let params = brotli::enc::BrotliEncoderParams { quality, lgwin: PACK_WINDOW_BITS, large_window: true, size_hint: stream.len(), ..Default::default() };
    let mut packed = Vec::new();
    brotli::BrotliCompress(&mut stream.as_slice(), &mut packed, &params).expect("pack the runtime jars");
    let mut unpacked = Vec::with_capacity(stream.len());
    brotli::Decompressor::new(packed.as_slice(), 64 * 1024).read_to_end(&mut unpacked).expect("unpack the runtime jars");
    assert!(unpacked == stream, "the packed runtime jars unpack to exactly what was packed");
    // And every line rebuilds to exactly its jar, the way the app unpacks it.
    for (index, jar) in stored_jars.iter().enumerate() {
        let rebuilt = runtime_pack::unpack_part(unpacked.as_slice(), index + runtime_pack::LEAD_PARTS, jar.len()).unwrap_or_else(|e| panic!("the {} runtime jar doesn't unpack: {e}", PACK_ORDER[index]));
        assert!(&rebuilt == jar, "the {} runtime jar unpacks to exactly what was packed", PACK_ORDER[index]);
    }

    std::fs::write(out_dir.join("flint-runtimes.br"), &packed).expect("write the packed runtime jars");
    std::fs::write(out_dir.join("flint-runtimes.rs"), listing).expect("write the runtime jar listing");
}
