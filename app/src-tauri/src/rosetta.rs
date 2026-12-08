//! Rosetta 2 on Apple silicon Macs: versions whose macOS natives are Intel-only (1.8.9's LWJGL 2; game.rs `needs_rosetta`)
//! run as x86_64 under it, on Mojang's Intel Java, as the official launcher runs them. macOS doesn't ship with Rosetta
//! installed: Play says so before anything downloads, and Install Rosetta (Fix-it, repair.rs) installs it with Apple's own
//! `softwareupdate --install-rosetta`, behind macOS's own administrator password prompt.

#[cfg(all(target_os = "macos", target_arch = "aarch64"))]
use std::sync::atomic::{AtomicBool, Ordering};

/// The start of the message a launch fails with when Rosetta 2 is missing (read back by repair.rs and the error state).
pub const MISSING_MARKER: &str = "needs Rosetta 2";

/// What Home shows when a version needs Rosetta 2 and this Mac doesn't have it.
pub fn missing_message(game_version: &str) -> String {
    format!("Minecraft {game_version} {MISSING_MARKER}, Apple's Intel translation, which isn't installed on this Mac. Install Rosetta and the game starts.")
}

/// Whether a launch's error is the missing Rosetta (also macOS's own words when an Intel program is started without it).
pub fn is_missing_error(text: &str) -> bool {
    text.contains(MISSING_MARKER) || text.contains("Bad CPU type in executable")
}

/// Once seen installed, Rosetta stays installed for the run (it can't be removed without a restart).
#[cfg(all(target_os = "macos", target_arch = "aarch64"))]
static SEEN: AtomicBool = AtomicBool::new(false);

/// Whether this Mac can run Intel programs: `arch -x86_64 /usr/bin/true` (a universal binary) fails with "Bad CPU type in
/// executable" without Rosetta. Always true where Rosetta isn't a thing (Intel Macs, Windows, Linux).
pub fn installed() -> bool {
    #[cfg(all(target_os = "macos", target_arch = "aarch64"))]
    {
        if SEEN.load(Ordering::Relaxed) {
            return true;
        }
        let ok = std::process::Command::new("/usr/bin/arch")
            .args(["-x86_64", "/usr/bin/true"])
            .stdin(std::process::Stdio::null())
            .stdout(std::process::Stdio::null())
            .stderr(std::process::Stdio::null())
            .status()
            .is_ok_and(|s| s.success());
        if ok {
            SEEN.store(true, Ordering::Relaxed);
        }
        ok
    }
    #[cfg(not(all(target_os = "macos", target_arch = "aarch64")))]
    {
        true
    }
}

/// The AppleScript that installs Rosetta 2 as an administrator: macOS shows its own password prompt (Flint never sees the
/// password), then Apple's `softwareupdate` downloads and installs it, accepting Apple's licence for it.
#[cfg_attr(not(all(target_os = "macos", target_arch = "aarch64")), allow(dead_code))]
pub const INSTALL_SCRIPT: &str = r#"do shell script "/usr/sbin/softwareupdate --install-rosetta --agree-to-license" with administrator privileges"#;

/// Installs Rosetta 2 (a few minutes on a slow network) and checks it runs Intel programs afterwards.
pub async fn install() -> Result<(), String> {
    #[cfg(all(target_os = "macos", target_arch = "aarch64"))]
    {
        if installed() {
            return Ok(());
        }
        let out = tokio::process::Command::new("/usr/bin/osascript")
            .args(["-e", INSTALL_SCRIPT])
            .stdin(std::process::Stdio::null())
            .output()
            .await
            .map_err(|e| format!("Rosetta's installer couldn't be started: {e}"))?;
        if !out.status.success() {
            let said = String::from_utf8_lossy(&out.stderr);
            // osascript's -128: the password prompt was cancelled.
            if said.contains("-128") || said.contains("User canceled") {
                return Err("Rosetta wasn't installed: the password prompt was cancelled. Press Install Rosetta to try again.".into());
            }
            return Err(format!("Rosetta couldn't be installed: {}", said.trim()));
        }
        if installed() {
            Ok(())
        } else {
            Err("Rosetta's installer finished, but this Mac still can't run Intel programs. Restart the Mac, then press Play.".into())
        }
    }
    #[cfg(not(all(target_os = "macos", target_arch = "aarch64")))]
    {
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_missing_message_is_recognised_as_missing_rosetta() {
        let message = missing_message("1.8.9");
        assert!(message.starts_with("Minecraft 1.8.9 needs Rosetta 2"), "{message}");
        assert!(is_missing_error(&message));
        assert!(is_missing_error("Could not start Java: Bad CPU type in executable (os error 86)"), "macOS's own words");
        assert!(!is_missing_error("Could not start Java: No such file or directory"));
    }

    #[test]
    fn the_installer_is_apples_own_with_its_password_prompt() {
        assert!(INSTALL_SCRIPT.contains("/usr/sbin/softwareupdate --install-rosetta --agree-to-license"));
        assert!(INSTALL_SCRIPT.ends_with("with administrator privileges"));
    }

    #[cfg(not(all(target_os = "macos", target_arch = "aarch64")))]
    #[test]
    fn rosetta_is_never_missing_off_apple_silicon() {
        assert!(installed());
    }
}
