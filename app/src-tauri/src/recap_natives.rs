//! Recap's video encoder (Flint's instant replay, in game): FFmpeg run in-process through bytedeco JavaCV/JavaCPP, the
//! stack Flashback uses. None of it ships in the app: the first Fabric launch on Windows or Linux x86-64 fetches the Java
//! API jars and that system's natives from Maven Central once (about 38 MB on Windows, 33 MB on Linux), each checked against
//! the SHA-256 pinned here, into `<data>/recap/bytedeco-1.5.14/`, and every launch after that puts them on the game's class
//! path. FFmpeg's natives are unpacked once by JavaCPP into `<data>/recap/cache` (shared by every profile). A failed fetch
//! never stops the launch: the game starts without Recap's encoder and the next launch tries again.
//!
//! Versions must match `game-runtime/recap-deps.gradle` (what the runtime compiles against).

use crate::core::*;
use crate::jobs::{download_verified, Expected, Fetch};
use std::path::{Path, PathBuf};
use tauri::AppHandle;

/// Whether this release ships Recap (the game runtime's `FlintFeatures.RECAP`, the same switch). Off in 1.0.5 (owner,
/// 11-26): no launch fetches the encoder or puts it on the class path, and nothing is written under `<data>/recap`.
/// 1.0.6 turns it back on here and in the runtime.
pub const ENABLED: bool = false;

const MAVEN: &str = "https://repo1.maven.org/maven2/org/bytedeco";
const HOSTS: &[&str] = &["repo1.maven.org"];
const FOLDER: &str = "bytedeco-1.5.14";

/// One Maven artifact: its path under org/bytedeco, its size and its SHA-256 (checked by Flint on 2026-11-20 against Maven
/// Central's own SHA-1 for each file as well).
pub struct Artifact {
    pub path: &'static str,
    pub size: u64,
    pub sha256: &'static str,
}

/// Windows x86-64: the Java API jars plus the Windows natives.
pub static WINDOWS_X64: [Artifact; 5] = [
    Artifact {
        path: "javacpp/1.5.14/javacpp-1.5.14.jar",
        size: 543_106,
        sha256: "cb95a82ce1c337690436017eb8886597de71c1463dc16a3570f6a96b7c98a82b",
    },
    Artifact {
        path: "javacpp/1.5.14/javacpp-1.5.14-windows-x86_64.jar",
        size: 2_031_831,
        sha256: "69bb4b0322aa807199485a9bf394ffe2117bb9ef5c34762b7d6567d7053087b5",
    },
    Artifact {
        path: "ffmpeg/8.1.2-1.5.14/ffmpeg-8.1.2-1.5.14.jar",
        size: 289_137,
        sha256: "1bc7d6db5ef4d8fee1b3be8cd6b2e3ef8409cb7be630f290c4d5d82d2a2fa079",
    },
    // The GPL build: x264 for computers without a hardware encoder (Flint is GPL-3.0).
    Artifact {
        path: "ffmpeg/8.1.2-1.5.14/ffmpeg-8.1.2-1.5.14-windows-x86_64-gpl.jar",
        size: 34_915_619,
        sha256: "9c4bbdecba752fb2d0a8e537e69d330c6db6b02087f5035f88decad0050e5550",
    },
    Artifact {
        path: "javacv/1.5.14/javacv-1.5.14.jar",
        size: 444_567,
        sha256: "bb421c3d3476843e78f62768a3a3b3e1bdc373efd019dc02987035d0ea036810",
    },
];

/// Linux x86-64: the same Java API jars plus the Linux natives (hashed by Flint on 2026-11-21 from Maven Central's files,
/// whose own SHA-1s, c680537786a2dd853a5cc79a40232b527d88da4a and 9229d2a97e7fbab652c3d657eb97d3b31b72fa7d, matched).
pub static LINUX_X64: [Artifact; 5] = [
    Artifact {
        path: "javacpp/1.5.14/javacpp-1.5.14.jar",
        size: 543_106,
        sha256: "cb95a82ce1c337690436017eb8886597de71c1463dc16a3570f6a96b7c98a82b",
    },
    Artifact {
        path: "javacpp/1.5.14/javacpp-1.5.14-linux-x86_64.jar",
        size: 47_603,
        sha256: "1efab617735a44529bb85daaaefabe46c8686582989c46593c36569e9786fdaa",
    },
    Artifact {
        path: "ffmpeg/8.1.2-1.5.14/ffmpeg-8.1.2-1.5.14.jar",
        size: 289_137,
        sha256: "1bc7d6db5ef4d8fee1b3be8cd6b2e3ef8409cb7be630f290c4d5d82d2a2fa079",
    },
    // The GPL build (x264, NVENC); its libavdevice links the system's libpulse.so.0 and libasound.so.2.
    Artifact {
        path: "ffmpeg/8.1.2-1.5.14/ffmpeg-8.1.2-1.5.14-linux-x86_64-gpl.jar",
        size: 31_151_721,
        sha256: "3c56835c2675ed4fae638268588896a00e1dd109ccdea5aacc3056d6330a669e",
    },
    Artifact {
        path: "javacv/1.5.14/javacv-1.5.14.jar",
        size: 444_567,
        sha256: "bb421c3d3476843e78f62768a3a3b3e1bdc373efd019dc02987035d0ea036810",
    },
];

/// The jars for this computer's system (Windows' list where Recap isn't [`supported`]; nothing is fetched there).
pub fn artifacts() -> &'static [Artifact] {
    if cfg!(all(target_os = "linux", target_arch = "x86_64")) {
        &LINUX_X64
    } else {
        &WINDOWS_X64
    }
}

/// Whether this computer gets Recap's encoder (the natives Flint pins are Windows and Linux x86-64).
pub fn supported() -> bool {
    cfg!(all(any(windows, target_os = "linux"), target_arch = "x86_64"))
}

pub fn folder(root: &Path) -> PathBuf {
    root.join("recap").join(FOLDER)
}

/// Where JavaCPP unpacks FFmpeg's natives (one copy for every profile).
pub fn cache(root: &Path) -> PathBuf {
    root.join("recap").join("cache")
}

fn file_name(a: &Artifact) -> &'static str {
    a.path.rsplit('/').next().unwrap_or(a.path)
}

/// The jars when all of them are in place (each was verified when it was fetched; a size check guards a truncated copy).
pub fn installed(root: &Path) -> Option<Vec<PathBuf>> {
    let dir = folder(root);
    artifacts()
        .iter()
        .map(|a| {
            let path = dir.join(file_name(a));
            std::fs::metadata(&path).ok().filter(|m| m.len() == a.size).map(|_| path)
        })
        .collect()
}

/// The jars for this launch: fetched first when missing, all at once and without a progress of their own (a first Play
/// fetches them beside the game's files, whose download the launch shows). Errors are the caller's to log; the launch goes
/// on without them.
pub async fn ensure(app: &AppHandle, state: &AppState, job: &str) -> CmdResult<Vec<PathBuf>> {
    let root = state.paths.root.clone();
    if let Some(jars) = installed(&root) {
        return Ok(jars);
    }
    let dir = folder(&root);
    let missing: Vec<(String, PathBuf, &Artifact)> = artifacts()
        .iter()
        .map(|a| (format!("{MAVEN}/{}", a.path), dir.join(file_name(a)), a))
        .filter(|(_, target, a)| !std::fs::metadata(target).is_ok_and(|m| m.len() == a.size))
        .collect();
    futures_util::future::try_join_all(missing.iter().map(|(url, target, a)| {
        download_verified(app, state, job, Fetch { url, expected: Expected::Sha256(a.sha256), max_bytes: a.size, allowed_hosts: HOSTS, quiet: true }, target)
    }))
    .await?;
    installed(&root).ok_or_else(|| "Recap's encoder files are incomplete".to_owned())
}

/// The JVM option that points JavaCPP's unpacked natives at Flint's shared cache.
pub fn cache_arg(root: &Path) -> String {
    format!("-Dorg.bytedeco.javacpp.cachedir={}", cache(root).display())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pins_are_complete_and_unique() {
        for list in [&WINDOWS_X64, &LINUX_X64] {
            let mut names = std::collections::HashSet::new();
            for a in list {
                assert_eq!(a.sha256.len(), 64, "{}", a.path);
                assert!(a.sha256.chars().all(|c| c.is_ascii_hexdigit() && !c.is_ascii_uppercase()));
                assert!(a.size > 0);
                assert!(names.insert(file_name(a)));
                assert!(a.path.ends_with(".jar"));
            }
        }
    }

    #[test]
    fn each_system_gets_its_own_natives() {
        let natives = |list: &[Artifact]| list.iter().filter(|a| a.path.contains("x86_64")).map(|a| a.path).collect::<Vec<_>>();
        assert_eq!(
            natives(&WINDOWS_X64[..]),
            ["javacpp/1.5.14/javacpp-1.5.14-windows-x86_64.jar", "ffmpeg/8.1.2-1.5.14/ffmpeg-8.1.2-1.5.14-windows-x86_64-gpl.jar"]
        );
        assert_eq!(
            natives(&LINUX_X64[..]),
            ["javacpp/1.5.14/javacpp-1.5.14-linux-x86_64.jar", "ffmpeg/8.1.2-1.5.14/ffmpeg-8.1.2-1.5.14-linux-x86_64-gpl.jar"]
        );
        // the Java API jars are the same on both
        let api = |list: &[Artifact]| list.iter().filter(|a| !a.path.contains("x86_64")).map(|a| (a.path, a.size, a.sha256)).collect::<Vec<_>>();
        assert_eq!(api(&WINDOWS_X64[..]), api(&LINUX_X64[..]));
        if cfg!(windows) {
            assert_eq!(artifacts()[1].path, WINDOWS_X64[1].path);
        }
        if cfg!(target_os = "linux") {
            assert_eq!(artifacts()[1].path, LINUX_X64[1].path);
        }
        assert_eq!(supported(), cfg!(all(any(windows, target_os = "linux"), target_arch = "x86_64")));
    }

    #[test]
    fn installed_needs_every_jar_at_its_size() {
        let root = std::env::temp_dir().join(format!("flint-recap-test-{}", std::process::id()));
        let dir = folder(&root);
        std::fs::create_dir_all(&dir).unwrap();
        assert!(installed(&root).is_none());
        for a in artifacts() {
            std::fs::write(dir.join(file_name(a)), vec![0u8; a.size as usize]).unwrap();
        }
        assert_eq!(installed(&root).unwrap().len(), artifacts().len());
        std::fs::write(dir.join(file_name(&artifacts()[0])), b"short").unwrap();
        assert!(installed(&root).is_none(), "a truncated jar is fetched again");
        let _ = std::fs::remove_dir_all(&root);
    }
}
