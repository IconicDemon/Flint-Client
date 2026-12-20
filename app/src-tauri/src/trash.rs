//! A deleted profile goes to the system's Recycle Bin (Windows) or Trash (macOS, Linux), never straight off the disk: its
//! worlds (and everything else in it) can be brought back the way any deleted file can. A move that can't happen (Windows
//! finds it too big for the Recycle Bin and the player keeps it, another disk on Linux) leaves the folder where it was.

use std::path::Path;

/// Moves `path` (a file or a folder) to the Recycle Bin or the Trash. An error leaves it where it was.
pub fn to_trash(path: &Path) -> Result<(), String> {
    if !path.exists() {
        return Ok(());
    }
    let absolute = std::path::absolute(path).map_err(|e| e.to_string())?;
    platform::to_trash(&absolute)?;
    if absolute.exists() {
        return Err("it is still there".into());
    }
    Ok(())
}

#[cfg(windows)]
mod platform {
    use std::os::windows::ffi::OsStrExt;
    use std::path::Path;
    use windows_sys::Win32::UI::Shell::{
        SHFileOperationW, FOF_ALLOWUNDO, FOF_NOCONFIRMATION, FOF_NOERRORUI, FOF_SILENT, FOF_WANTNUKEWARNING, FO_DELETE, SHFILEOPSTRUCTW,
    };

    /// Windows' own delete with undo (the Recycle Bin), quietly; a folder too big for the Recycle Bin asks the player first
    /// instead of being deleted for good (FOF_WANTNUKEWARNING), and keeping it is an error here.
    pub fn to_trash(path: &Path) -> Result<(), String> {
        // A list of paths, each ended by a NUL, the list by another.
        let mut from: Vec<u16> = path.as_os_str().encode_wide().collect();
        from.extend([0, 0]);
        let mut op = SHFILEOPSTRUCTW {
            wFunc: FO_DELETE,
            pFrom: from.as_ptr(),
            fFlags: (FOF_ALLOWUNDO | FOF_NOCONFIRMATION | FOF_NOERRORUI | FOF_SILENT | FOF_WANTNUKEWARNING) as u16,
            ..Default::default()
        };
        // SAFETY: `op` points at `from`, a NUL-NUL ended path list alive for the call.
        let code = unsafe { SHFileOperationW(&mut op) };
        if code != 0 {
            return Err(format!("Windows couldn't move it to the Recycle Bin (error {code:#x})"));
        }
        if op.fAnyOperationsAborted != 0 {
            return Err("it was kept (too big for the Recycle Bin)".into());
        }
        Ok(())
    }
}

#[cfg(target_os = "macos")]
mod platform {
    use std::path::Path;

    /// Into ~/.Trash under a name not taken there.
    pub fn to_trash(path: &Path) -> Result<(), String> {
        let home = std::env::var_os("HOME").ok_or("no home folder")?;
        let trash = Path::new(&home).join(".Trash");
        std::fs::create_dir_all(&trash).map_err(|e| e.to_string())?;
        let name = super::free_name(path, |n| trash.join(n).exists());
        std::fs::rename(path, trash.join(name)).map_err(|e| format!("couldn't move it to the Trash: {e}"))
    }
}

#[cfg(all(unix, not(target_os = "macos")))]
mod platform {
    use std::io::Write;
    use std::path::{Path, PathBuf};

    /// The freedesktop.org Trash in the home data folder ($XDG_DATA_HOME/Trash, else ~/.local/share/Trash): the folder in
    /// files/, and in info/ where it was and when, so the file manager can put it back.
    pub fn to_trash(path: &Path) -> Result<(), String> {
        let data = std::env::var_os("XDG_DATA_HOME")
            .filter(|v| !v.is_empty())
            .map(PathBuf::from)
            .or_else(|| std::env::var_os("HOME").map(|h| Path::new(&h).join(".local").join("share")))
            .ok_or("no home folder")?;
        let (files, info) = (data.join("Trash").join("files"), data.join("Trash").join("info"));
        std::fs::create_dir_all(&files).map_err(|e| e.to_string())?;
        std::fs::create_dir_all(&info).map_err(|e| e.to_string())?;
        let name = super::free_name(path, |n| files.join(n).exists() || info.join(format!("{n}.trashinfo")).exists());
        let info_file = info.join(format!("{name}.trashinfo"));
        let seconds = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
        let record = super::trash_info(path, seconds);
        let mut out = std::fs::OpenOptions::new().write(true).create_new(true).open(&info_file).map_err(|e| e.to_string())?;
        out.write_all(record.as_bytes()).map_err(|e| e.to_string())?;
        drop(out);
        if let Err(e) = std::fs::rename(path, files.join(&name)) {
            let _ = std::fs::remove_file(&info_file);
            return Err(format!("couldn't move it to the Trash: {e}"));
        }
        Ok(())
    }
}

/// The name `path` gets in the Trash: its own, else with " 2", " 3"… until `taken` says it is free.
#[allow(dead_code)]
fn free_name(path: &Path, taken: impl Fn(&str) -> bool) -> String {
    let base = path.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_else(|| "Flint profile".into());
    if !taken(&base) {
        return base;
    }
    (2..).map(|n| format!("{base} {n}")).find(|n| !taken(n)).unwrap_or(base)
}

/// The freedesktop.org `.trashinfo` record for `path` deleted at `seconds` (Unix time, written as UTC).
#[allow(dead_code)]
fn trash_info(path: &Path, seconds: u64) -> String {
    let encoded = url::Url::from_file_path(path).map(|u| u.path().to_owned()).unwrap_or_else(|_| path.to_string_lossy().into_owned());
    let (days, rest) = ((seconds / 86_400) as i64, seconds % 86_400);
    // Civil date from days since 1970-01-01 (Howard Hinnant's algorithm).
    let z = days + 719_468;
    let era = z.div_euclid(146_097);
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let day = doy - (153 * mp + 2) / 5 + 1;
    let month = if mp < 10 { mp + 3 } else { mp - 9 };
    let year = yoe + era * 400 + i64::from(month <= 2);
    format!(
        "[Trash Info]\nPath={encoded}\nDeletionDate={year:04}-{month:02}-{day:02}T{:02}:{:02}:{:02}\n",
        rest / 3_600,
        rest % 3_600 / 60,
        rest % 60
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_name_already_in_the_trash_gets_a_number() {
        let p = Path::new("profiles").join("Bench-1.21.11");
        assert_eq!(free_name(&p, |_| false), "Bench-1.21.11");
        assert_eq!(free_name(&p, |n| n == "Bench-1.21.11" || n == "Bench-1.21.11 2"), "Bench-1.21.11 3");
    }

    #[cfg(unix)]
    #[test]
    fn the_trash_record_says_where_it_was_and_when() {
        let record = trash_info(Path::new("/home/me/.local/share/Flint Client/profiles/My World"), 1_797_465_600);
        assert_eq!(record, "[Trash Info]\nPath=/home/me/.local/share/Flint%20Client/profiles/My%20World\nDeletionDate=2026-12-17T00:00:00\n");
    }

    #[test]
    fn nothing_there_is_nothing_to_do() {
        assert_eq!(to_trash(Path::new("this-folder-is-not-there-0b7f")), Ok(()));
    }
}
