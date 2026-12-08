//! "Open at login" on Windows: Flint's own value in the per-user `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`,
//! named after the product ("Flint Client"; the staging build "Flint Client Staging"), holding the app's path in quotes.
//! macOS and Linux keep tauri-plugin-autostart (data.rs).
//!
//! Why not the plugin on Windows: it tries the all-users key (HKLM) first, so a Flint ever run as administrator put its
//! entry there, where only an administrator can remove it and the uninstaller can't; and it writes the path unquoted.
//! The path has a space (`…\AppData\Local\Flint Client\flint-app.exe`), so Windows would first try to start
//! `…\AppData\Local\Flint.exe`. Flint writes only the per-user key, under the name the plugin used, so the entry players
//! already have is the one Flint reads and changes, and Tauri's uninstaller (which removes that value) still finds it.
//!
//! At start-up (`migrate_at_start`), keeping the player's choice:
//! - a per-user entry with an unquoted path is rewritten with the same program and arguments, quoted;
//! - Task Manager's record for it (`Explorer\StartupApproved\Run`, where its Startup tab's "Disable" is kept) is never
//!   touched, so an entry turned off there stays off;
//! - an all-users entry is never changed silently: Settings → Troubleshooting offers to remove it
//!   (`login_item_machine_entry_remove`), and only when the player clicks does Windows ask for an administrator's
//!   permission, once, to run its own reg.exe with fixed arguments that delete that one value.
//!
//! The rules are written against `Registry`, so tests check them on a fake registry and never touch the real one.

// The rules are only used on Windows; elsewhere their tests still run.
#![cfg_attr(not(windows), allow(dead_code))]

use serde::Serialize;
use std::io;

/// Programs started at sign-in (per user under HKCU, for every user under HKLM).
pub const RUN: &str = r"Software\Microsoft\Windows\CurrentVersion\Run";
/// Task Manager's Startup tab: per entry of `RUN`, whether the player turned it off there.
pub const APPROVED: &str = r"Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run";

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Hive {
    /// HKEY_CURRENT_USER: the only one Flint writes.
    User,
    /// HKEY_LOCAL_MACHINE: only read, to find an old all-users entry.
    Machine,
}

/// The registry as login items need it: the real one on Windows (`System`), a fake in tests. A missing key or value
/// reads as `None` and removes as done.
pub trait Registry {
    fn string(&self, hive: Hive, key: &str, name: &str) -> io::Result<Option<String>>;
    fn bytes(&self, hive: Hive, key: &str, name: &str) -> io::Result<Option<Vec<u8>>>;
    /// Writes a per-user value (Flint never writes an all-users one).
    fn set_user_string(&mut self, key: &str, name: &str, value: &str) -> io::Result<()>;
    /// Removes a per-user value.
    fn remove_user(&mut self, key: &str, name: &str) -> io::Result<()>;
}

/// The Run command for the app: its path in quotes, so a space in it can't make Windows start another program.
pub fn quoted(exe: &str) -> String {
    format!("\"{exe}\"")
}

/// An existing Run command with its program put in quotes, when it isn't: `C:\…\Flint Client\flint-app.exe ` (the
/// plugin's, with the space it left after the path) becomes `"C:\…\Flint Client\flint-app.exe"`, and anything after
/// the program's `.exe` is kept as its arguments. None when it is already quoted, empty, or not a program Flint can
/// tell apart (left as it is).
pub fn requoted(command: &str) -> Option<String> {
    let command = command.trim();
    if command.is_empty() || command.starts_with('"') {
        return None;
    }
    let lower = command.to_ascii_lowercase();
    let end = if lower.ends_with(".exe") {
        command.len()
    } else {
        // The last ".exe" followed by a space: the path may have spaces, the plugin gave no arguments.
        lower.rmatch_indices(".exe").map(|(at, _)| at + 4).find(|&end| command[end..].starts_with(char::is_whitespace))?
    };
    let (program, arguments) = command.split_at(end);
    let arguments = arguments.trim();
    Some(if arguments.is_empty() { quoted(program) } else { format!("{} {arguments}", quoted(program)) })
}

/// Whether Task Manager's record says the entry is turned off. Its first byte is even when on (2, or 6) and odd when
/// off (3, or 7); the eight bytes after it are when it was turned off. A missing or empty record means on.
pub fn disabled_in_task_manager(record: Option<&[u8]>) -> bool {
    record.and_then(|r| r.first()).is_some_and(|first| first & 1 == 1)
}

/// Whether Flint opens at login for this user: its per-user entry is there and not turned off in Task Manager.
pub fn is_enabled(registry: &impl Registry, name: &str) -> io::Result<bool> {
    if registry.string(Hive::User, RUN, name)?.is_none() {
        return Ok(false);
    }
    Ok(!disabled_in_task_manager(registry.bytes(Hive::User, APPROVED, name)?.as_deref()))
}

/// Turns "Open at login" on: the per-user entry with the app's path quoted. The player asked for it in Flint just now,
/// so an "off" Task Manager kept from before is cleared (as its own "Enable" would): otherwise the switch couldn't turn
/// on. Returns whether it is on.
pub fn enable(registry: &mut impl Registry, name: &str, exe: &str) -> io::Result<bool> {
    registry.set_user_string(RUN, name, &quoted(exe))?;
    if disabled_in_task_manager(registry.bytes(Hive::User, APPROVED, name)?.as_deref()) {
        registry.remove_user(APPROVED, name)?;
    }
    is_enabled(registry, name)
}

/// Turns "Open at login" off: removes the per-user entry and Task Manager's record of it. An all-users entry stays
/// (only an administrator can remove it: Troubleshooting offers that).
pub fn disable(registry: &mut impl Registry, name: &str) -> io::Result<bool> {
    registry.remove_user(RUN, name)?;
    registry.remove_user(APPROVED, name)?;
    is_enabled(registry, name)
}

/// What start-up changed.
#[derive(Debug, PartialEq, Eq)]
pub enum Migration {
    /// Nothing to change.
    None,
    /// The per-user entry's path was put in quotes.
    Quoted,
}

/// At start-up: puts the per-user entry's path in quotes when it isn't, keeping its program, its arguments and whether
/// it is on. Never touches Task Manager's record or an all-users entry.
pub fn migrate(registry: &mut impl Registry, name: &str) -> io::Result<Migration> {
    let Some(command) = registry.string(Hive::User, RUN, name)? else { return Ok(Migration::None) };
    match requoted(&command) {
        Some(fixed) => {
            registry.set_user_string(RUN, name, &fixed)?;
            Ok(Migration::Quoted)
        }
        None => Ok(Migration::None),
    }
}

/// Whether there is an all-users entry for Flint (made by the old plugin while Flint ran as administrator).
pub fn has_machine_entry(registry: &impl Registry, name: &str) -> io::Result<bool> {
    Ok(registry.string(Hive::Machine, RUN, name)?.is_some())
}

/// reg.exe's arguments that delete the all-users entry `name` and nothing else. None for a name that couldn't be passed
/// safely (Flint's are fixed product names: "Flint Client", "Flint Client Staging").
pub fn machine_delete_arguments(name: &str) -> Option<String> {
    let safe = !name.is_empty() && name.chars().all(|c| c.is_ascii_alphanumeric() || c == ' ' || c == '-' || c == '_' || c == '.');
    safe.then(|| format!("delete \"HKLM\\{RUN}\" /v \"{name}\" /f"))
}

/// The all-users entry, for Settings → Troubleshooting.
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct MachineEntry {
    /// There is one (Windows only).
    pub present: bool,
}

#[tauri::command]
pub fn login_item_machine_entry(app: tauri::AppHandle) -> MachineEntry {
    #[cfg(windows)]
    {
        MachineEntry { present: has_machine_entry(&System, &app.package_info().name).unwrap_or(false) }
    }
    #[cfg(not(windows))]
    {
        let _ = app;
        MachineEntry { present: false }
    }
}

/// Removes the all-users entry, after Windows asks the player for an administrator's permission (only when they clicked
/// "Remove" in Troubleshooting). Returns whether one is still there.
#[tauri::command]
pub async fn login_item_machine_entry_remove(app: tauri::AppHandle, window: tauri::Window) -> crate::core::CmdResult<MachineEntry> {
    #[cfg(windows)]
    {
        let name = app.package_info().name.clone();
        // The administrator prompt belongs to Flint's window, so it comes up in front of it.
        let owner = window.hwnd().map(|h| h.0 as isize).unwrap_or(0);
        tokio::task::spawn_blocking(move || {
            if has_machine_entry(&System, &name).unwrap_or(false) {
                win::delete_machine_entry(&name, owner)?;
            }
            Ok(MachineEntry { present: has_machine_entry(&System, &name).unwrap_or(false) })
        })
        .await
        .map_err(|e| format!("Background task failed: {e}"))?
    }
    #[cfg(not(windows))]
    {
        let _ = (app, window);
        Ok(MachineEntry { present: false })
    }
}

/// Start-up: the per-user entry's path in quotes (`migrate`). Never fails start-up.
#[cfg(windows)]
pub fn migrate_at_start(name: &str) {
    if let Err(error) = migrate(&mut System, name) {
        eprintln!("[flint] login item: {error}");
    }
}

/// "Open at login" on Windows (data.rs).
#[cfg(windows)]
pub fn get(name: &str) -> io::Result<bool> {
    is_enabled(&System, name)
}

/// "Open at login" on Windows (data.rs): turns it on for this copy of Flint, or off.
#[cfg(windows)]
pub fn set(name: &str, on: bool) -> io::Result<bool> {
    if on {
        let exe = std::env::current_exe()?;
        enable(&mut System, name, &exe.display().to_string())
    } else {
        disable(&mut System, name)
    }
}

/// The real registry.
#[cfg(windows)]
pub struct System;

#[cfg(windows)]
impl Registry for System {
    fn string(&self, hive: Hive, key: &str, name: &str) -> io::Result<Option<String>> {
        win::read(hive, key, |k| k.get_string(name))
    }

    fn bytes(&self, hive: Hive, key: &str, name: &str) -> io::Result<Option<Vec<u8>>> {
        win::read(hive, key, |k| k.get_value(name).map(|v| v.to_vec()))
    }

    fn set_user_string(&mut self, key: &str, name: &str, value: &str) -> io::Result<()> {
        Ok(windows_registry::CURRENT_USER.create(key)?.set_string(name, value)?)
    }

    fn remove_user(&mut self, key: &str, name: &str) -> io::Result<()> {
        let removed = windows_registry::CURRENT_USER.options().read().write().open(key).and_then(|k| k.remove_value(name));
        match removed {
            result if win::missing(&result) => Ok(()),
            other => Ok(other?),
        }
    }
}

#[cfg(windows)]
mod win {
    use super::Hive;
    use std::io;
    use std::os::windows::ffi::OsStrExt;
    use windows_sys::Win32::Foundation::{CloseHandle, GetLastError, ERROR_CANCELLED, WAIT_OBJECT_0};
    use windows_sys::Win32::System::SystemInformation::GetSystemDirectoryW;
    use windows_sys::Win32::System::Threading::{GetExitCodeProcess, WaitForSingleObject};
    use windows_sys::Win32::UI::Shell::{ShellExecuteExW, SEE_MASK_FLAG_NO_UI, SEE_MASK_NOASYNC, SEE_MASK_NOCLOSEPROCESS, SHELLEXECUTEINFOW};
    use windows_sys::Win32::UI::WindowsAndMessaging::SW_HIDE;

    /// The key or value isn't there (ERROR_FILE_NOT_FOUND, ERROR_PATH_NOT_FOUND).
    pub fn missing<T>(result: &windows_registry::Result<T>) -> bool {
        matches!(result, Err(e) if [0x8007_0002_u32 as i32, 0x8007_0003_u32 as i32].contains(&e.code().0))
    }

    pub fn read<T>(hive: Hive, key: &str, value: impl FnOnce(&windows_registry::Key) -> windows_registry::Result<T>) -> io::Result<Option<T>> {
        let root = match hive {
            Hive::User => windows_registry::CURRENT_USER,
            Hive::Machine => windows_registry::LOCAL_MACHINE,
        };
        match root.open(key).and_then(|k| value(&k)) {
            Ok(found) => Ok(Some(found)),
            result if missing(&result) => Ok(None),
            Err(error) => Err(error.into()),
        }
    }

    fn wide(text: &str) -> Vec<u16> {
        std::ffi::OsStr::new(text).encode_wide().chain(Some(0)).collect()
    }

    /// Windows' own reg.exe, from the system folder (never looked up through PATH).
    fn reg_exe() -> io::Result<std::path::PathBuf> {
        let mut buffer = [0u16; 260];
        let len = unsafe { GetSystemDirectoryW(buffer.as_mut_ptr(), buffer.len() as u32) } as usize;
        if len == 0 || len >= buffer.len() {
            return Err(io::Error::last_os_error());
        }
        Ok(std::path::PathBuf::from(String::from_utf16_lossy(&buffer[..len])).join("reg.exe"))
    }

    /// Runs `reg.exe delete "HKLM\…\Run" /v "<name>" /f` as administrator: Windows shows its permission prompt (the
    /// player may say no), then Flint waits for it to finish. Nothing else runs elevated.
    pub fn delete_machine_entry(name: &str, owner: isize) -> Result<(), String> {
        let arguments = super::machine_delete_arguments(name).ok_or("Flint couldn't name its startup entry.")?;
        let reg = reg_exe().map_err(|e| format!("Windows' registry tool couldn't be found: {e}"))?;
        let (verb, file, parameters) = (wide("runas"), wide(&reg.display().to_string()), wide(&arguments));
        let mut info: SHELLEXECUTEINFOW = unsafe { std::mem::zeroed() };
        info.cbSize = std::mem::size_of::<SHELLEXECUTEINFOW>() as u32;
        info.fMask = SEE_MASK_NOCLOSEPROCESS | SEE_MASK_NOASYNC | SEE_MASK_FLAG_NO_UI;
        info.hwnd = owner as _;
        info.lpVerb = verb.as_ptr();
        info.lpFile = file.as_ptr();
        info.lpParameters = parameters.as_ptr();
        info.nShow = SW_HIDE;
        if unsafe { ShellExecuteExW(&mut info) } == 0 {
            let error = unsafe { GetLastError() };
            return Err(if error == ERROR_CANCELLED {
                "Windows didn't get permission, so the entry stays.".into()
            } else {
                format!("Windows couldn't start its registry tool: {}", io::Error::from_raw_os_error(error as i32))
            });
        }
        if info.hProcess.is_null() {
            return Err("Windows didn't report whether the entry was removed.".into());
        }
        let mut code = 1u32;
        let finished = unsafe { WaitForSingleObject(info.hProcess, 60_000) } == WAIT_OBJECT_0 && unsafe { GetExitCodeProcess(info.hProcess, &mut code) } != 0;
        unsafe { CloseHandle(info.hProcess) };
        if !finished {
            return Err("Windows' registry tool didn't finish.".into());
        }
        if code != 0 {
            return Err(format!("Windows' registry tool couldn't remove the entry (code {code})."));
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashMap;

    const NAME: &str = "Flint Client";
    const EXE: &str = r"C:\Users\Player\AppData\Local\Flint Client\flint-app.exe";
    /// Task Manager's records: turned off (with when), turned on.
    const OFF: [u8; 12] = [3, 0, 0, 0, 0x5c, 0x1b, 0x2f, 0x7a, 0x31, 0x4e, 0xdb, 0x01];
    const ON: [u8; 12] = [2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0];

    #[derive(Clone, Debug, PartialEq)]
    enum Data {
        Text(String),
        Bytes(Vec<u8>),
    }

    /// A registry in memory: (hive, key, value name) → data. Records every write.
    #[derive(Default, Clone)]
    struct Fake {
        values: HashMap<(Hive, String, String), Data>,
        writes: usize,
    }

    impl Fake {
        fn with(mut self, hive: Hive, key: &str, name: &str, data: Data) -> Self {
            self.values.insert((hive, key.to_string(), name.to_string()), data);
            self
        }
        fn get(&self, hive: Hive, key: &str, name: &str) -> Option<&Data> {
            self.values.get(&(hive, key.to_string(), name.to_string()))
        }
    }

    impl Registry for Fake {
        fn string(&self, hive: Hive, key: &str, name: &str) -> io::Result<Option<String>> {
            Ok(match self.get(hive, key, name) {
                Some(Data::Text(text)) => Some(text.clone()),
                Some(Data::Bytes(_)) => return Err(io::Error::other("not a string")),
                None => None,
            })
        }
        fn bytes(&self, hive: Hive, key: &str, name: &str) -> io::Result<Option<Vec<u8>>> {
            Ok(match self.get(hive, key, name) {
                Some(Data::Bytes(bytes)) => Some(bytes.clone()),
                Some(Data::Text(_)) => return Err(io::Error::other("not bytes")),
                None => None,
            })
        }
        fn set_user_string(&mut self, key: &str, name: &str, value: &str) -> io::Result<()> {
            self.writes += 1;
            self.values.insert((Hive::User, key.to_string(), name.to_string()), Data::Text(value.to_string()));
            Ok(())
        }
        fn remove_user(&mut self, key: &str, name: &str) -> io::Result<()> {
            self.writes += 1;
            self.values.remove(&(Hive::User, key.to_string(), name.to_string()));
            Ok(())
        }
    }

    fn text(s: &str) -> Data {
        Data::Text(s.to_string())
    }

    #[test]
    fn the_path_is_quoted() {
        assert_eq!(quoted(EXE), format!("\"{EXE}\""));
        // The plugin's own entry: the path, then a space.
        assert_eq!(requoted(&format!("{EXE} ")).as_deref(), Some(format!("\"{EXE}\"").as_str()));
        assert_eq!(requoted(EXE).as_deref(), Some(format!("\"{EXE}\"").as_str()));
        assert_eq!(requoted(&format!("{EXE} --hidden --x=1")).as_deref(), Some(format!("\"{EXE}\" --hidden --x=1").as_str()));
        assert_eq!(requoted(r"C:\Program Files\Flint Client\FLINT-APP.EXE").as_deref(), Some(r#""C:\Program Files\Flint Client\FLINT-APP.EXE""#));
        // Already quoted, empty, or not a program: left alone.
        assert_eq!(requoted(&format!("\"{EXE}\"")), None);
        assert_eq!(requoted(&format!("  \"{EXE}\" --hidden")), None);
        assert_eq!(requoted("   "), None);
        assert_eq!(requoted(r"C:\Tools\script.bat"), None);
        assert_eq!(requoted(r"C:\a.exesomething"), None);
    }

    #[test]
    fn task_manager_records_are_read() {
        assert!(disabled_in_task_manager(Some(&OFF)));
        assert!(disabled_in_task_manager(Some(&[7, 0, 0, 0, 1, 2, 3, 4, 5, 6, 7, 8])));
        assert!(!disabled_in_task_manager(Some(&ON)));
        assert!(!disabled_in_task_manager(Some(&[6, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0])));
        assert!(!disabled_in_task_manager(Some(&[])));
        assert!(!disabled_in_task_manager(None));
    }

    /// The plugin's unquoted entry is quoted at start-up, once; a second start changes nothing.
    #[test]
    fn an_unquoted_entry_is_quoted_at_start() {
        let mut registry = Fake::default().with(Hive::User, RUN, NAME, text(&format!("{EXE} ")));
        assert_eq!(migrate(&mut registry, NAME).unwrap(), Migration::Quoted);
        assert_eq!(registry.get(Hive::User, RUN, NAME), Some(&text(&format!("\"{EXE}\""))));
        assert!(is_enabled(&registry, NAME).unwrap());
        let writes = registry.writes;
        assert_eq!(migrate(&mut registry, NAME).unwrap(), Migration::None);
        assert_eq!(registry.writes, writes, "a quoted entry is left as it is");
    }

    /// An entry turned off in Task Manager is quoted but stays off: its record isn't touched.
    #[test]
    fn an_entry_turned_off_in_task_manager_stays_off() {
        let mut registry = Fake::default().with(Hive::User, RUN, NAME, text(&format!("{EXE} "))).with(Hive::User, APPROVED, NAME, Data::Bytes(OFF.to_vec()));
        assert!(!is_enabled(&registry, NAME).unwrap());
        assert_eq!(migrate(&mut registry, NAME).unwrap(), Migration::Quoted);
        assert_eq!(registry.get(Hive::User, APPROVED, NAME), Some(&Data::Bytes(OFF.to_vec())), "Task Manager's choice is kept");
        assert!(!is_enabled(&registry, NAME).unwrap());
    }

    /// No entry, or only someone else's: nothing is written.
    #[test]
    fn nothing_is_written_without_an_entry() {
        let mut registry = Fake::default().with(Hive::User, RUN, "Other App", text(r"C:\Program Files\Other\other.exe"));
        assert_eq!(migrate(&mut registry, NAME).unwrap(), Migration::None);
        assert_eq!(registry.writes, 0);
        assert!(!is_enabled(&registry, NAME).unwrap());
    }

    /// An all-users entry is found but never changed by start-up, and the per-user switch doesn't count it.
    #[test]
    fn an_all_users_entry_is_left_for_the_player() {
        let mut registry = Fake::default().with(Hive::Machine, RUN, NAME, text(&format!("{EXE} ")));
        assert!(has_machine_entry(&registry, NAME).unwrap());
        assert_eq!(migrate(&mut registry, NAME).unwrap(), Migration::None);
        assert_eq!(registry.writes, 0, "nothing is written");
        assert!(!is_enabled(&registry, NAME).unwrap());
        // Turning the switch on and off changes only the per-user entry.
        assert!(enable(&mut registry, NAME, EXE).unwrap());
        assert!(!disable(&mut registry, NAME).unwrap());
        assert_eq!(registry.get(Hive::Machine, RUN, NAME), Some(&text(&format!("{EXE} "))));
        assert!(!has_machine_entry(&Fake::default(), NAME).unwrap());
    }

    #[test]
    fn turning_it_on_and_off() {
        let mut registry = Fake::default();
        assert!(enable(&mut registry, NAME, EXE).unwrap());
        assert_eq!(registry.get(Hive::User, RUN, NAME), Some(&text(&format!("\"{EXE}\""))));
        assert!(!disable(&mut registry, NAME).unwrap());
        assert_eq!(registry.get(Hive::User, RUN, NAME), None);
        // Turned on in Flint after being turned off in Task Manager: the player's latest choice wins.
        let mut registry = Fake::default().with(Hive::User, RUN, NAME, text(&format!("\"{EXE}\""))).with(Hive::User, APPROVED, NAME, Data::Bytes(OFF.to_vec()));
        assert!(enable(&mut registry, NAME, EXE).unwrap());
        assert_eq!(registry.get(Hive::User, APPROVED, NAME), None);
        // A record that says "on" is kept.
        let mut registry = Fake::default().with(Hive::User, APPROVED, NAME, Data::Bytes(ON.to_vec()));
        assert!(enable(&mut registry, NAME, EXE).unwrap());
        assert_eq!(registry.get(Hive::User, APPROVED, NAME), Some(&Data::Bytes(ON.to_vec())));
        // Off removes Task Manager's record too.
        assert!(!disable(&mut registry, NAME).unwrap());
        assert_eq!(registry.get(Hive::User, APPROVED, NAME), None);
    }

    /// The administrator's reg.exe gets fixed arguments naming only Flint's value.
    #[test]
    fn the_elevated_removal_names_only_flints_value() {
        assert_eq!(machine_delete_arguments("Flint Client").as_deref(), Some(r#"delete "HKLM\Software\Microsoft\Windows\CurrentVersion\Run" /v "Flint Client" /f"#));
        assert!(machine_delete_arguments("Flint Client Staging").is_some());
        for bad in ["", "Flint\" /va /f \"", "Flint & calc", "Flint\nClient", r"Flint\Client"] {
            assert_eq!(machine_delete_arguments(bad), None, "{bad:?}");
        }
    }
}
