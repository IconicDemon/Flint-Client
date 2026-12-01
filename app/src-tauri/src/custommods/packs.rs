//! Resource packs and shader packs the player drops on a profile's Content tab (or picks with Add from file), next to
//! their mod jars. What a file is comes from its zip's central directory only (the names in it; nothing is extracted):
//! `pack.mcmeta` at the top is a resource pack (into `resourcepacks`), a `shaders` folder at the top is a shader pack
//! (into `shaderpacks`, which Iris reads). A folder holding `pack.mcmeta` (or `shaders`) is the unzipped form of the
//! same and is copied whole. Anything else is refused with the reason. Nothing in the profile is overwritten: a pack
//! whose name is taken goes in under a free one ("Pack (2).zip"), and the very same pack already there is left as it is.

use super::{added, Added};
use std::path::{Path, PathBuf};

/// The largest pack added (the biggest 512x resource packs are a few hundred MB), and the most files a pack folder holds.
const MAX_PACK: u64 = 1024 * 1024 * 1024;
const MAX_FOLDER_FILES: usize = 100_000;
/// The most names read from one zip's central directory.
const MAX_ZIP_ENTRIES: usize = 200_000;

/// What a dropped file or folder holds.
#[derive(Clone, Debug, PartialEq)]
pub enum Kind {
    ResourcePack,
    Shader,
    /// Not a pack: why.
    Not(String),
}

const NOT_A_PACK: &str = "This zip isn't a resource pack (no pack.mcmeta at its top) or a shader pack (no shaders folder at its top), so Flint can't tell where it goes.";

/// What a zip with these entry names is (names as the central directory lists them).
pub fn classify_names<'a>(names: impl IntoIterator<Item = &'a str>) -> Kind {
    let (mut pack, mut shaders, mut fabric) = (false, false, false);
    let mut nested_pack: Option<String> = None;
    let mut nested_shaders: Option<String> = None;
    let mut holds_archives = false;
    for raw in names {
        let name = raw.replace('\\', "/");
        let name = name.trim_start_matches("./").trim_start_matches('/');
        let lower = name.to_ascii_lowercase();
        let parts: Vec<&str> = lower.split('/').collect();
        match parts.as_slice() {
            ["pack.mcmeta"] => pack = true,
            ["fabric.mod.json"] => fabric = true,
            ["shaders", ..] => shaders = true,
            [_, "pack.mcmeta"] => nested_pack = nested_pack.or_else(|| name.split('/').next().map(str::to_owned)),
            [_, "shaders", ..] => nested_shaders = nested_shaders.or_else(|| name.split('/').next().map(str::to_owned)),
            _ => {}
        }
        holds_archives |= [".zip", ".jar", ".rar", ".7z"].iter().any(|ext| lower.ends_with(ext));
    }
    if pack {
        Kind::ResourcePack
    } else if shaders {
        Kind::Shader
    } else if fabric {
        Kind::Not("It's a Fabric mod with a .zip name. Rename it to .jar and add it again.".into())
    } else if let Some(folder) = nested_pack {
        Kind::Not(format!("The resource pack is inside the folder “{folder}” in this zip, so Minecraft wouldn't find it. Unzip it and drop the “{folder}” folder instead."))
    } else if let Some(folder) = nested_shaders {
        Kind::Not(format!("The shader pack is inside the folder “{folder}” in this zip, so Iris wouldn't find it. Unzip it and drop the “{folder}” folder instead."))
    } else if holds_archives {
        Kind::Not("This zip holds other archives (.zip or .jar files) rather than one pack. Unzip it and add those.".into())
    } else {
        Kind::Not(NOT_A_PACK.into())
    }
}

/// What a zip file is, from its central directory alone.
pub fn classify_zip(path: &Path) -> Kind {
    let Ok(file) = std::fs::File::open(path) else { return Kind::Not("Flint couldn't read this file. Check that it still exists and try again.".into()) };
    let Ok(archive) = zip::ZipArchive::new(std::io::BufReader::new(file)) else {
        return Kind::Not("This zip is damaged or only partly downloaded, so Flint couldn't read it.".into());
    };
    if archive.len() > MAX_ZIP_ENTRIES {
        return Kind::Not("This zip holds too many files to be a pack.".into());
    }
    classify_names(archive.file_names())
}

/// What a folder is: the unzipped form of a resource pack or shader pack.
pub fn classify_folder(path: &Path) -> Kind {
    if path.join("pack.mcmeta").is_file() {
        Kind::ResourcePack
    } else if path.join("shaders").is_dir() {
        Kind::Shader
    } else {
        Kind::Not("This folder isn't a resource pack (no pack.mcmeta in it) or a shader pack (no shaders folder in it).".into())
    }
}

/// A name a pack can have in its folder (Windows' reserved characters replaced, no folders). `zip`: it must end in .zip.
pub fn pack_name(name: &str, zip: bool) -> Option<String> {
    let base = name.rsplit(['/', '\\']).next().unwrap_or(name).trim();
    let clean: String = base.chars().map(|c| if matches!(c, '<' | '>' | ':' | '"' | '|' | '?' | '*') || c.is_control() { '_' } else { c }).collect();
    let clean = clean.trim_end_matches(['.', ' ']).to_owned();
    let fits = !clean.is_empty() && !clean.starts_with('.') && clean.len() <= 200 && clean != "..";
    (fits && (!zip || clean.to_ascii_lowercase().ends_with(".zip"))).then_some(clean)
}

/// "name (2).zip" (or "name (2)" for a folder) free in `dir`.
fn free_name(dir: &Path, name: &str, zip: bool) -> String {
    if !dir.join(name).exists() {
        return name.to_owned();
    }
    let (stem, ext) = if zip { (&name[..name.len() - 4], &name[name.len() - 4..]) } else { (name, "") };
    (2u32..).map(|i| format!("{stem} ({i}){ext}")).find(|n| !dir.join(n).exists()).expect("a free name")
}

/// Every file under `dir` (relative path, size), without following links; an error over the size or file limits.
fn tree(dir: &Path) -> Result<Vec<(PathBuf, u64)>, String> {
    let mut out = Vec::new();
    let mut total = 0u64;
    let mut stack = vec![PathBuf::new()];
    while let Some(rel) = stack.pop() {
        let entries = std::fs::read_dir(dir.join(&rel)).map_err(|e| format!("Flint couldn't read the folder: {e}"))?;
        for entry in entries.flatten() {
            let Ok(kind) = entry.file_type() else { continue };
            let path = rel.join(entry.file_name());
            if kind.is_symlink() {
                continue;
            } else if kind.is_dir() {
                stack.push(path);
            } else if kind.is_file() {
                let size = entry.metadata().map(|m| m.len()).unwrap_or(0);
                total += size;
                out.push((path, size));
                if total > MAX_PACK {
                    return Err("It is larger than 1 GB, which is too big for a pack.".into());
                }
                if out.len() > MAX_FOLDER_FILES {
                    return Err("This folder holds too many files to be a pack.".into());
                }
            }
        }
    }
    out.sort();
    Ok(out)
}

fn same_file(a: &Path, b: &Path) -> bool {
    let (Ok(ma), Ok(mb)) = (std::fs::metadata(a), std::fs::metadata(b)) else { return false };
    mb.is_file() && ma.len() == mb.len() && std::fs::read(a).ok().zip(std::fs::read(b).ok()).is_some_and(|(x, y)| x == y)
}

/// The very same pack already in `dir` (a zip with the same bytes, or a folder of the same name with the same files).
fn already_in(dir: &Path, source: &Path, name: &str, files: Option<&[(PathBuf, u64)]>) -> Option<String> {
    match files {
        Some(files) => {
            let there = dir.join(name);
            (there.is_dir() && tree(&there).ok().as_deref() == Some(files)).then(|| name.to_owned())
        }
        None => {
            let size = std::fs::metadata(source).ok()?.len();
            std::fs::read_dir(dir).ok()?.flatten().filter(|e| e.metadata().is_ok_and(|m| m.is_file() && m.len() == size)).find(|e| same_file(source, &e.path())).and_then(|e| e.file_name().into_string().ok())
        }
    }
}

/// Copies a pack (a .zip or a folder already classified as `kind`) into `dir`.
pub fn add_pack(source: &Path, kind_name: &'static str, dir: &Path) -> Added {
    let refuse = |why: String| Added { kind: kind_name, ..added(source, "refused", Some(why)) };
    let Ok(meta) = std::fs::symlink_metadata(source) else { return refuse("Flint couldn't read this file. Check that it still exists and try again.".into()) };
    let folder = meta.is_dir();
    let Some(name) = source.file_name().and_then(|n| n.to_str()).and_then(|n| pack_name(n, !folder)) else {
        return refuse("Flint can't use this name for a pack. Rename it and try again.".into());
    };
    let files = if folder {
        match tree(source) {
            Ok(files) => Some(files),
            Err(why) => return refuse(why),
        }
    } else {
        if !meta.is_file() {
            return refuse("Flint couldn't read this file. Check that it still exists and try again.".into());
        }
        if meta.len() > MAX_PACK {
            return refuse("It is larger than 1 GB, which is too big for a pack.".into());
        }
        None
    };
    let mut out = Added { kind: kind_name, ..added(source, "added", None) };
    if let Some(there) = already_in(dir, source, &name, files.as_deref()) {
        out.status = "same";
        out.reason = Some("It is already in this profile.".into());
        out.file_name = Some(there);
        return out;
    }

    // Copied under a hidden name first, then put in place whole (a failure leaves nothing half-copied in the folder).
    let target = free_name(dir, &name, !folder);
    let part = dir.join(format!(".{target}.part"));
    let copied = std::fs::create_dir_all(dir).map_err(|e| e.to_string()).and_then(|_| match &files {
        None => std::fs::copy(source, &part).map(drop).map_err(|e| e.to_string()),
        Some(files) => {
            if part.exists() {
                let _ = std::fs::remove_dir_all(&part);
            }
            files.iter().try_for_each(|(rel, _)| {
                let to = part.join(rel);
                if let Some(parent) = to.parent() {
                    std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
                }
                std::fs::copy(source.join(rel), &to).map(drop).map_err(|e| e.to_string())
            })
        }
    });
    let placed = copied.and_then(|_| std::fs::rename(&part, dir.join(&target)).map_err(|e| e.to_string()));
    if let Err(e) = placed {
        let _ = if folder { std::fs::remove_dir_all(&part) } else { std::fs::remove_file(&part) };
        return refuse(format!("Could not copy it into the profile: {e}"));
    }
    if target != name {
        out.notes.push(format!("A different pack named {name} is already there, so this one is {target}."));
    }
    out.file_name = Some(target);
    out
}
