//! Windows' version, asked of the system itself: `RtlGetVersion` (ntdll) for major.minor.build, which unlike
//! `GetVersionEx` isn't capped by the app's manifest, and the update revision (`UBR`) from the registry, read-only. It
//! replaces running a hidden `cmd.exe /c ver` and reading its text, which gives the same numbers but is a hidden child
//! process antivirus heuristics dislike. Mojang's Java-runtime rules (game.rs) and Settings → Troubleshooting both use it.
//! Windows only (the module is compiled for Windows).

/// A Windows version: 10.0.26300 and its update revision (7171), when the registry says.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct WindowsVersion {
    pub major: u32,
    pub minor: u32,
    pub build: u32,
    pub revision: Option<u32>,
}

impl WindowsVersion {
    /// "10.0.26300": major.minor.build, which Mojang's OS-version ranges compare.
    pub fn mojang(&self) -> String {
        format!("{}.{}.{}", self.major, self.minor, self.build)
    }

    /// "10.0.26300.7171", the number `ver` prints; without the revision when the registry doesn't have one.
    pub fn full(&self) -> String {
        match self.revision {
            Some(revision) => format!("{}.{revision}", self.mojang()),
            None => self.mojang(),
        }
    }
}

/// This computer's Windows version, or `None` if the system won't say (never on a working Windows).
pub fn current() -> Option<WindowsVersion> {
    use windows_sys::Wdk::System::SystemServices::RtlGetVersion;
    use windows_sys::Win32::System::SystemInformation::OSVERSIONINFOW;
    let mut info = OSVERSIONINFOW { dwOSVersionInfoSize: std::mem::size_of::<OSVERSIONINFOW>() as u32, ..Default::default() };
    // SAFETY: `info` is a valid OSVERSIONINFOW with its size set, as RtlGetVersion requires; it only writes into it.
    let status = unsafe { RtlGetVersion(&mut info) };
    if status < 0 || info.dwMajorVersion == 0 {
        return None;
    }
    Some(WindowsVersion { major: info.dwMajorVersion, minor: info.dwMinorVersion, build: info.dwBuildNumber, revision: update_revision() })
}

/// `HKLM\SOFTWARE\Microsoft\Windows NT\CurrentVersion\UBR`: the cumulative update's revision (7171 in 26300.7171).
fn update_revision() -> Option<u32> {
    use windows_sys::Win32::Foundation::ERROR_SUCCESS;
    use windows_sys::Win32::System::Registry::{RegGetValueW, HKEY_LOCAL_MACHINE, RRF_RT_REG_DWORD};
    let wide = |s: &str| s.encode_utf16().chain(std::iter::once(0)).collect::<Vec<u16>>();
    let (key, name) = (wide(r"SOFTWARE\Microsoft\Windows NT\CurrentVersion"), wide("UBR"));
    let mut value = 0u32;
    let mut size = std::mem::size_of::<u32>() as u32;
    // SAFETY: both names are NUL-terminated UTF-16; `value` has room for the DWORD that RRF_RT_REG_DWORD limits it to, and
    // `size` says so. RegGetValueW opens and closes the key itself (read access only).
    let status = unsafe {
        RegGetValueW(HKEY_LOCAL_MACHINE, key.as_ptr(), name.as_ptr(), RRF_RT_REG_DWORD, std::ptr::null_mut(), (&mut value as *mut u32).cast(), &mut size)
    };
    (status == ERROR_SUCCESS).then_some(value)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn versions_are_written_as_ver_and_mojang_s_rules_write_them() {
        let v = WindowsVersion { major: 10, minor: 0, build: 26300, revision: Some(7171) };
        assert_eq!(v.mojang(), "10.0.26300");
        assert_eq!(v.full(), "10.0.26300.7171");
        let v = WindowsVersion { revision: None, ..v };
        assert_eq!(v.full(), "10.0.26300");
        assert_eq!(WindowsVersion { major: 6, minor: 1, build: 7601, revision: Some(0) }.full(), "6.1.7601.0");
    }

    /// The numbers match what `cmd /c ver` printed before (run here only to compare; Flint itself never runs it).
    #[test]
    fn this_computer_s_version_is_what_ver_prints() {
        use std::os::windows::process::CommandExt;
        let v = current().expect("Windows reports its version");
        assert!(v.major >= 10 && v.build >= 10240, "{v:?}");
        let out = std::process::Command::new("cmd").args(["/c", "ver"]).creation_flags(0x0800_0000).output().unwrap();
        let text = String::from_utf8_lossy(&out.stdout);
        let printed = text.split("Version ").nth(1).unwrap().trim().trim_end_matches(']');
        assert_eq!(v.full(), printed);
    }
}
