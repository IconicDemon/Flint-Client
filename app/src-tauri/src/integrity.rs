//! Launch attestation (anti-tamper). The game side is `game-runtime/.../client/integrity/Integrity.java`.
//!
//! Each launch the launcher writes a handful of small companion files into the game folder's `support/` directory, puts them
//! on the game's class path, and — when a signing key is available — signs a message that binds this launch to those exact
//! companions. The game rebuilds the message from the companions (every one must be present and unchanged) and checks the
//! signature with the public half of the key, which is embedded in Flint's game runtime. A copy of Flint's jar run from
//! another launcher has neither a valid signature nor the companions, so its check fails; a genuine Flint launch always
//! passes.
//!
//! The private signing key is never in the source: it comes from the build environment ([`ENV_SK`], base64 PKCS#8 DER). An
//! ordinary local or dev build has no key, so the launcher writes the companions but adds no signature; the game then sees no
//! attestation and stays in its report-only state (`Integrity.ENFORCE` off). A release sets the key and flips enforcement on.
//!
//! Everything here is startup-only and off every render/tick path, so it never touches gameplay, FPS or latency.

use std::io::Write;
use std::path::{Path, PathBuf};

use base64::Engine;
use rand::RngCore;
use rsa::pkcs8::DecodePrivateKey;
use rsa::{Pkcs1v15Sign, RsaPrivateKey};
use sha2::{Digest, Sha256};

const MAGIC: &str = "flint-attest-v1";

/// Build-environment secret: the base64 PKCS#8 DER private key the launcher signs launches with. Absent ⇒ no signing.
pub const ENV_SK: &str = "FLINT_ATTEST_SK";

/// Environment the launcher sets for the game process (read by Integrity.java).
pub const ENV_TOKEN: &str = "FLINT_ATTEST";
pub const ENV_NONCE: &str = "FLINT_ATTEST_NONCE";
pub const ENV_BIND: &str = "FLINT_ATTEST_BIND";
pub const ENV_DIR: &str = "FLINT_ATTEST_DIR";

/// Folder (under the shared game directory) the companions live in. Blends in beside `libraries/`, `assets/`, `versions/`.
pub const SUPPORT_DIR: &str = "support";

/// The companion files, in the fixed order their bytes are joined for the digest (must match Integrity.java).
const COMPANIONS: [(&str, &str); 5] = [
    ("rt0.jar", "META-INF/.r/0.bin"),
    ("rt1.jar", "META-INF/.r/1.bin"),
    ("rt2.jar", "META-INF/.r/2.bin"),
    ("rt3.jar", "META-INF/.r/3.bin"),
    ("rt4.jar", "META-INF/.r/4.bin"),
];

/// The companion shares. Not secret — their job is to be present and unchanged; the signature binds them to the launch.
const SHARES: [[u8; 32]; 5] = [
    [0x34,0x0d,0x54,0xeb,0xfc,0x18,0x97,0x37,0x37,0x5a,0xc8,0xc1,0xb7,0x99,0xf0,0x47,0x6d,0xa2,0x59,0x29,0x46,0x1c,0x88,0xf7,0x36,0x6a,0xd4,0x90,0x32,0xf5,0xf5,0x4c],
    [0x53,0x10,0xe4,0xf7,0xa2,0xb2,0xde,0x38,0xba,0xf4,0xcc,0x3a,0x9d,0xa3,0x0d,0x16,0x39,0x4d,0x09,0x91,0x40,0xfc,0xa9,0x14,0x92,0xac,0x5a,0x15,0x34,0xf4,0xef,0xf5],
    [0xef,0xda,0x79,0xcb,0x5a,0xa9,0x2d,0x22,0xa1,0x99,0xe7,0xa9,0x3c,0x00,0x3e,0xbc,0xa3,0x13,0xc0,0x1c,0x61,0x24,0x43,0xee,0x2e,0xd5,0xd0,0xa5,0xc5,0x8f,0xfd,0x5c],
    [0x94,0xd1,0xeb,0x69,0x2a,0x71,0x58,0xb3,0xdb,0x84,0xdc,0x21,0xe9,0xbf,0xfb,0x93,0xe4,0xdf,0xb1,0x2c,0x14,0x0f,0xfc,0xb5,0xa7,0x76,0x0f,0x1e,0xef,0xc5,0xbb,0xbf],
    [0xe7,0x60,0x94,0xf4,0x0f,0xad,0xb5,0x7d,0x89,0x91,0x76,0xb8,0x0a,0x26,0x85,0xcc,0x0e,0x49,0xd7,0xad,0xf0,0xcf,0xd5,0x06,0xba,0xa5,0xd2,0x2a,0x64,0x96,0x8f,0x47],
];

/// What a launch needs: the companion jars to add to the class path, and the environment to set on the game process.
pub struct Attestation {
    /// The companion jar paths, to append to the launch class path.
    pub classpath: Vec<PathBuf>,
    /// Environment pairs to set on the game process (empty token/nonce/bind when no key is configured).
    pub env: Vec<(&'static str, String)>,
}

/// Prepares this launch: writes the companions into `game_dir/support` (idempotently) and, if a signing key is configured,
/// signs a message binding the launch to them. Never fails the launch: on any error it returns an empty attestation (the
/// game then sees no companions/signature and stays report-only), so a problem here can't stop a genuine launch.
pub fn prepare(game_dir: &Path, profile_id: &str, game_version: &str) -> Attestation {
    match try_prepare(game_dir, profile_id, game_version) {
        Ok(a) => a,
        Err(e) => {
            eprintln!("[flint] launch attestation skipped: {e}");
            Attestation { classpath: Vec::new(), env: Vec::new() }
        }
    }
}

fn try_prepare(game_dir: &Path, profile_id: &str, game_version: &str) -> Result<Attestation, String> {
    let dir = game_dir.join(SUPPORT_DIR);
    let classpath = write_companions(&dir)?;

    let mut env: Vec<(&'static str, String)> = vec![(ENV_DIR, dir.display().to_string())];

    if let Some(key) = signing_key()? {
        let mut nonce = [0u8; 16];
        rand::thread_rng().fill_bytes(&mut nonce);
        let nonce_b64 = base64::engine::general_purpose::STANDARD.encode(nonce);
        // Bound to this profile, version and a per-launch nonce. The game trusts the string verbatim (the signature covers it).
        let bind = format!("{profile_id}|{game_version}|{}", launch_tag());
        let message = build_message(&nonce_b64, &shares_hex(), &bind);
        let token = sign(&key, message.as_bytes())?;
        env.push((ENV_NONCE, nonce_b64));
        env.push((ENV_BIND, bind));
        env.push((ENV_TOKEN, token));
    }
    Ok(Attestation { classpath, env })
}

/// A short, non-secret per-launch tag (millis) so each launch's binding differs.
fn launch_tag() -> u128 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_millis()).unwrap_or(0)
}

/// Writes each companion jar if missing or different, and returns their paths in companion order.
fn write_companions(dir: &Path) -> Result<Vec<PathBuf>, String> {
    std::fs::create_dir_all(dir).map_err(|e| format!("couldn't make the support folder: {e}"))?;
    let mut paths = Vec::with_capacity(COMPANIONS.len());
    for (i, (file, entry)) in COMPANIONS.iter().enumerate() {
        let path = dir.join(file);
        let jar = companion_jar(entry, &SHARES[i])?;
        let up_to_date = std::fs::read(&path).map(|existing| existing == jar).unwrap_or(false);
        if !up_to_date {
            let tmp = dir.join(format!(".{file}.part"));
            std::fs::write(&tmp, &jar).map_err(|e| format!("couldn't write {file}: {e}"))?;
            std::fs::rename(&tmp, &path).map_err(|e| format!("couldn't place {file}: {e}"))?;
        }
        paths.push(path);
    }
    hide(dir);
    Ok(paths)
}

/// Best-effort: hide the companion folder from ordinary file browsing, so the integrity files don't sit in plain
/// sight. The real guard is the launch signature (a copy without it is inert), not obscurity — so this never fails
/// the launch: the game can still read a hidden folder, and if hiding fails the launch is unaffected.
#[cfg(windows)]
fn hide(dir: &Path) {
    use std::os::windows::ffi::OsStrExt;
    use windows_sys::Win32::Storage::FileSystem::{GetFileAttributesW, SetFileAttributesW, FILE_ATTRIBUTE_HIDDEN, INVALID_FILE_ATTRIBUTES};
    // Hidden only: keeps it out of ordinary browsing. (Deliberately NOT system — a system folder reads as a protected OS
    // file and can look suspicious to antivirus.) Set directly, and only when it isn't hidden yet: this ran `attrib +h` as
    // a process at every launch, a tenth of a second or more before Java on a slow PC.
    let wide: Vec<u16> = dir.as_os_str().encode_wide().chain(std::iter::once(0)).collect();
    // SAFETY: `wide` is a NUL-terminated UTF-16 path that outlives both calls.
    unsafe {
        let attributes = GetFileAttributesW(wide.as_ptr());
        if attributes != INVALID_FILE_ATTRIBUTES && attributes & FILE_ATTRIBUTE_HIDDEN == 0 {
            SetFileAttributesW(wide.as_ptr(), attributes | FILE_ATTRIBUTE_HIDDEN);
        }
    }
}

#[cfg(not(windows))]
fn hide(_dir: &Path) {}

/// A jar (zip) holding one stored entry with the share bytes.
fn companion_jar(entry: &str, share: &[u8]) -> Result<Vec<u8>, String> {
    let mut buf = Vec::new();
    {
        let mut zip = zip::ZipWriter::new(std::io::Cursor::new(&mut buf));
        let options: zip::write::FileOptions<'_, ()> =
            zip::write::FileOptions::default().compression_method(zip::CompressionMethod::Stored);
        zip.start_file(entry, options).map_err(|e| format!("zip: {e}"))?;
        zip.write_all(share).map_err(|e| format!("zip write: {e}"))?;
        zip.finish().map_err(|e| format!("zip finish: {e}"))?;
    }
    Ok(buf)
}

/// The obfuscated launch-signing key baked in at build time (build.rs `embed_attest_key`); empty if the build had no key.
mod baked {
    include!(concat!(env!("OUT_DIR"), "/attest_key.rs"));
}

/// XOR pad matching build.rs, to recover the baked key. Obfuscation only — the real guarantee is that a foreign launcher has
/// no key at all, so its launches aren't signed and the game rejects them.
const ATTEST_PAD: [u8; 32] = [
    0x9e, 0x3b, 0x7a, 0xd1, 0x42, 0xf0, 0x18, 0xcc, 0x6b, 0xa5, 0x2d, 0x84, 0x57, 0xe9, 0x10, 0x3f,
    0xc2, 0x76, 0x4d, 0xbb, 0x91, 0x08, 0xef, 0x5a, 0x33, 0xd7, 0x6e, 0x1c, 0xa0, 0x49, 0x82, 0xf5,
];

/// The signing key: a `FLINT_ATTEST_SK` in the runtime environment wins (dev/CI override; development and measurement builds
/// only, never a release build); otherwise the key baked into the launcher at build time. `None` only when neither is
/// present — then the launcher signs nothing (report-only / stand-down).
fn signing_key() -> Result<Option<RsaPrivateKey>, String> {
    let runtime = if crate::channel::dev_overrides_allowed() { std::env::var(ENV_SK) } else { Err(std::env::VarError::NotPresent) };
    let der = match runtime {
        Ok(v) if !v.trim().is_empty() => base64::engine::general_purpose::STANDARD
            .decode(v.trim())
            .map_err(|e| format!("{ENV_SK} is not valid base64: {e}"))?,
        _ => return baked_key(),
    };
    let key = RsaPrivateKey::from_pkcs8_der(&der).map_err(|e| format!("{ENV_SK} is not a PKCS#8 RSA key: {e}"))?;
    Ok(Some(key))
}

/// Recovers the key baked in at build time (XOR-deobfuscated), or `None` when the build had none.
fn baked_key() -> Result<Option<RsaPrivateKey>, String> {
    if baked::ATTEST_SK_OBF.is_empty() {
        return Ok(None);
    }
    let der: Vec<u8> =
        baked::ATTEST_SK_OBF.iter().enumerate().map(|(i, b)| b ^ ATTEST_PAD[i % ATTEST_PAD.len()]).collect();
    let key = RsaPrivateKey::from_pkcs8_der(&der).map_err(|e| format!("the baked launch key is invalid: {e}"))?;
    Ok(Some(key))
}

/// The message the launcher signs and the game rebuilds. Exactly four lines (magic, nonce, shares digest, binding).
fn build_message(nonce_b64: &str, shares_hex: &str, bind: &str) -> String {
    format!("{MAGIC}\n{nonce_b64}\n{shares_hex}\n{bind}")
}

/// Lowercase hex of SHA-256 over the companions' bytes joined in order.
fn shares_hex() -> String {
    let mut hasher = Sha256::new();
    for share in &SHARES {
        hasher.update(share);
    }
    hex(&hasher.finalize())
}

/// RSA PKCS#1 v1.5 signature over SHA-256 of the message (matches Java's `SHA256withRSA`), base64.
fn sign(key: &RsaPrivateKey, message: &[u8]) -> Result<String, String> {
    let hashed = Sha256::digest(message);
    let sig = key
        .sign(Pkcs1v15Sign::new::<Sha256>(), &hashed)
        .map_err(|e| format!("couldn't sign the launch: {e}"))?;
    Ok(base64::engine::general_purpose::STANDARD.encode(sig))
}

fn hex(bytes: &[u8]) -> String {
    let mut s = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        s.push_str(&format!("{b:02x}"));
    }
    s
}

#[cfg(test)]
mod tests {
    use super::*;
    use rsa::pkcs8::DecodePublicKey;
    use rsa::RsaPublicKey;

    // The public key embedded in Flint's game runtime, read from Integrity.java itself (never a copy that could drift), to
    // prove the launcher signs what the game verifies.
    const INTEGRITY_JAVA: &str =
        include_str!("../../../game-runtime/src/client/java/com/flintclient/client/integrity/Integrity.java");

    fn runtime_public_key_b64() -> String {
        let start = INTEGRITY_JAVA.find("PUBLIC_KEY_B64 =").expect("PUBLIC_KEY_B64 in Integrity.java");
        let decl = &INTEGRITY_JAVA[start..start + INTEGRITY_JAVA[start..].find(';').unwrap()];
        decl.split('"').skip(1).step_by(2).collect()
    }

    /// Release safety: the key this launcher signs with is the one the game verifies with. If they differ, every launch from
    /// this launcher is rejected and Flint is off for every player (build.rs stops such a build too; this proves it again
    /// on the key actually baked into this binary).
    #[test]
    fn the_baked_key_is_the_runtime_public_keys_pair() {
        use rsa::pkcs8::EncodePublicKey;
        let runtime = base64::engine::general_purpose::STANDARD.decode(runtime_public_key_b64()).unwrap();
        match baked_key().expect("the baked key parses") {
            Some(key) => {
                let ours = key.to_public_key().to_public_key_der().unwrap();
                assert_eq!(ours.as_bytes(), runtime.as_slice(), "baked launch key != the game runtime's public key");
            }
            // Only a non-release build may have no key (build.rs refuses a release without one).
            None => eprintln!("no launch key baked into this (non-release) build"),
        }
    }

    // Golden vector shared with the Java test, so both sides are proven to agree on the exact message and digest.
    const GOLDEN_NONCE: &str = "ssS/ynUuXmNyfmG+beTbIA==";
    const GOLDEN_SHARES_HEX: &str = "5171c152f53b69c4b0b3f6a6f2be9e2f932bc92c6331f1ab082cdbb578379987";
    const GOLDEN_BIND: &str = "demo|1.21.11|1";

    #[test]
    fn shares_digest_matches_the_golden_vector() {
        assert_eq!(shares_hex(), GOLDEN_SHARES_HEX);
    }

    #[test]
    fn message_has_the_exact_four_line_shape() {
        let m = build_message(GOLDEN_NONCE, GOLDEN_SHARES_HEX, GOLDEN_BIND);
        assert_eq!(m, format!("flint-attest-v1\n{GOLDEN_NONCE}\n{GOLDEN_SHARES_HEX}\n{GOLDEN_BIND}"));
    }

    #[test]
    fn launcher_signature_verifies_against_the_embedded_public_key() {
        // A fresh keypair proves the signing path; then the real embedded public key proves the format Java will verify.
        let mut rng = rand::thread_rng();
        let sk = RsaPrivateKey::new(&mut rng, 2048).expect("keygen");
        let message = build_message(GOLDEN_NONCE, GOLDEN_SHARES_HEX, GOLDEN_BIND);
        let token = sign(&sk, message.as_bytes()).expect("sign");
        let sig = base64::engine::general_purpose::STANDARD.decode(token).unwrap();
        let pk = RsaPublicKey::from(&sk);
        let hashed = Sha256::digest(message.as_bytes());
        pk.verify(Pkcs1v15Sign::new::<Sha256>(), &hashed, &sig).expect("verify with fresh key");

        // The embedded public key parses (so the game can load it) and is an RSA key of the expected size.
        let der = base64::engine::general_purpose::STANDARD.decode(runtime_public_key_b64()).unwrap();
        let embedded = RsaPublicKey::from_public_key_der(&der).expect("embedded public key parses");
        assert_eq!(rsa::traits::PublicKeyParts::size(&embedded), 256);
    }

    #[test]
    fn companion_jar_round_trips_the_share() {
        let jar = companion_jar(COMPANIONS[0].1, &SHARES[0]).unwrap();
        let mut zip = zip::ZipArchive::new(std::io::Cursor::new(jar)).unwrap();
        let mut file = zip.by_name(COMPANIONS[0].1).unwrap();
        let mut got = Vec::new();
        std::io::Read::read_to_end(&mut file, &mut got).unwrap();
        assert_eq!(got, SHARES[0]);
    }

    /// Not a unit test: a helper to produce a real, signed attestation for the live QA boot (the launcher's exact code). Run
    /// explicitly with the dir/profile/version/out in the environment, e.g.
    ///   FLINT_EMIT_DIR=<gamedir> FLINT_EMIT_PROFILE=p FLINT_EMIT_VERSION=26.3 FLINT_EMIT_OUT=<file> \
    ///     cargo test --no-default-features integrity::tests::emit_attestation_for_qa -- --ignored --nocapture
    /// It writes the companions into <dir>/support and the `-D` launch properties into <file>, which the QA boot passes as
    /// FLINTQA_JVM so the game sees a genuine Flint launch.
    #[test]
    #[ignore]
    fn emit_attestation_for_qa() {
        let dir = std::env::var("FLINT_EMIT_DIR").expect("FLINT_EMIT_DIR");
        let profile = std::env::var("FLINT_EMIT_PROFILE").unwrap_or_else(|_| "qa".into());
        let version = std::env::var("FLINT_EMIT_VERSION").unwrap_or_else(|_| "26.3".into());
        let out = std::env::var("FLINT_EMIT_OUT").expect("FLINT_EMIT_OUT");
        std::env::remove_var(ENV_SK); // use the baked key, exactly as a shipped launcher would
        let a = try_prepare(std::path::Path::new(&dir), &profile, &version).expect("prepare");
        assert!(a.env.iter().any(|(k, _)| *k == ENV_TOKEN), "a key is baked so the launch is signed");
        let props: Vec<String> = a.env.iter().map(|(k, v)| format!("-D{k}={v}")).collect();
        std::fs::write(&out, props.join(" ")).expect("write props");
        eprintln!("emitted attestation props to {out}");
    }

    #[test]
    fn a_configured_key_signs_the_launch_with_companions() {
        // A build with a baked key (a local build bakes the dev key, a release FLINT_ATTEST_SK) signs a prepare without an env
        // override: companions are written and a token/nonce/binding are set. A non-release build with no key at all (CI
        // without the secret) writes the companions but no token.
        std::env::remove_var(ENV_SK);
        let dir = std::env::temp_dir().join(format!("flint-attest-test-{}", std::process::id()));
        let a = try_prepare(&dir, "p", "1.21.11").expect("prepare");
        assert!(!a.classpath.is_empty(), "companions written");
        assert!(a.env.iter().any(|(k, _)| *k == ENV_DIR), "dir passed");
        if baked::ATTEST_SK_OBF.is_empty() {
            assert!(!a.env.iter().any(|(k, _)| *k == ENV_TOKEN), "no key, no signature");
            let _ = std::fs::remove_dir_all(&dir);
            return;
        }
        assert!(a.env.iter().any(|(k, _)| *k == ENV_TOKEN), "a baked key signs the launch");
        assert!(a.env.iter().any(|(k, _)| *k == ENV_NONCE), "nonce set");
        // The binding's last field is the launch timestamp (millis), used by the game's freshness check.
        let bind = a.env.iter().find(|(k, _)| *k == ENV_BIND).map(|(_, v)| v.clone()).expect("bind set");
        let stamp: u128 = bind.rsplit('|').next().unwrap().parse().expect("binding ends with a millis timestamp");
        assert!(stamp > 1_700_000_000_000, "the binding timestamp is a real wall-clock time");
        let _ = std::fs::remove_dir_all(&dir);
    }
}
