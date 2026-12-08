//! Which of Flint's services this build talks to, fixed when it is built (`FLINT_CHANNEL`, checked by build.rs).
//!
//! - Production (the default): Flint's production project and store.flintclient.com.
//! - Staging (`FLINT_CHANNEL=staging`): a private test build. It talks to Flint's staging project (`FLINT_SUPABASE_URL`)
//!   and the staging Store (`FLINT_STORE_URL`), both baked in, and installs beside the real Flint as "Flint Client Staging"
//!   (tauri.staging.conf.json, applied by scripts/release-build.mjs) with its own data folder and its own saved sign-ins, so
//!   it never touches the real app's data. build.rs refuses a staging build missing any staging address or given a
//!   production one, so it can't fall back to production.

/// A staging test build.
pub const STAGING: bool = match option_env!("FLINT_CHANNEL") {
    Some(channel) => same(channel, "staging"),
    None => false,
};

/// String equality a constant can use.
const fn same(a: &str, b: &str) -> bool {
    let (a, b) = (a.as_bytes(), b.as_bytes());
    if a.len() != b.len() {
        return false;
    }
    let mut i = 0;
    while i < a.len() {
        if a[i] != b[i] {
            return false;
        }
        i += 1;
    }
    true
}

/// The staging Store's origin (staging builds only; empty otherwise).
pub const STAGING_STORE: &str = match option_env!("FLINT_STORE_URL") {
    Some(url) if STAGING => url,
    _ => "",
};

/// The data folder's name (datadir.rs): the staging build keeps its own. Always the build's product name
/// (tauri.conf.json, tauri.staging.conf.json `productName`): the uninstaller removes the data folder by that name
/// (installer/hooks.nsh), so each channel's uninstaller removes only its own.
pub const DATA_FOLDER: &str = data_folder(STAGING);

const fn data_folder(staging: bool) -> &'static str {
    if staging {
        "Flint Client Staging"
    } else {
        "Flint Client"
    }
}

/// The system keychain's service for saved sign-ins: the staging build keeps its own.
pub const KEYRING_SERVICE: &str = if STAGING { "com.flintclient.desktop.staging" } else { "com.flintclient.desktop" };

/// Run-time overrides by environment variable (another Store, Supabase project, CurseForge proxy, Mojang endpoints, AI
/// gateway or its access key, attestation key, forced onboarding, the QA start page): development and measurement (`perf`)
/// builds only. A release build reads none of them, whatever is set; an isolated `FLINT_DATA_DIR` still gives it its own data
/// folder but unlocks nothing else. The addresses build.rs bakes in (`option_env!`) are unaffected.
pub const fn dev_overrides_allowed() -> bool {
    overrides_allowed(cfg!(debug_assertions), cfg!(feature = "perf"))
}

/// The overrides that also need an isolated data folder (`FLINT_DATA_DIR`) outside development builds: a measurement build
/// takes them only with isolated data; a release build never.
pub const fn isolated_overrides_allowed(isolated: bool) -> bool {
    isolated_allowed(cfg!(debug_assertions), cfg!(feature = "perf"), isolated)
}

const fn overrides_allowed(debug: bool, perf: bool) -> bool {
    debug || perf
}

const fn isolated_allowed(debug: bool, perf: bool, isolated: bool) -> bool {
    debug || (perf && isolated)
}

/// `FLINT_DATA_DIR` is set (an isolated data folder).
pub fn isolated() -> bool {
    std::env::var_os("FLINT_DATA_DIR").is_some()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn release_builds_take_no_overrides() {
        assert!(!overrides_allowed(false, false));
        assert!(!isolated_allowed(false, false, true), "an isolated data folder unlocks nothing in a release build");
        assert!(!isolated_allowed(false, false, false));
    }

    #[test]
    fn development_and_measurement_builds_do() {
        assert!(overrides_allowed(true, false) && overrides_allowed(false, true));
        assert!(isolated_allowed(true, false, false));
        assert!(isolated_allowed(false, true, true) && !isolated_allowed(false, true, false));
        // This test binary is a development build.
        assert_eq!(dev_overrides_allowed(), cfg!(debug_assertions) || cfg!(feature = "perf"));
    }

    /// Uninstalling with "Delete the application data" removes `$APPDATA\${PRODUCTNAME}` (Tauri's template defines
    /// PRODUCTNAME from `productName`), so each channel's product name must be its data folder's, and the hook must
    /// name no folder of its own: uninstalling Staging once removed the real Flint's data.
    #[test]
    fn the_uninstaller_removes_only_its_own_data_folder() {
        let product = |conf: &str| serde_json::from_str::<serde_json::Value>(conf).unwrap()["productName"].as_str().unwrap().to_string();
        assert_eq!(product(include_str!("../tauri.conf.json")), data_folder(false));
        assert_eq!(product(include_str!("../tauri.staging.conf.json")), data_folder(true));
        let hooks = include_str!("../installer/hooks.nsh");
        let code: Vec<&str> = hooks.lines().map(str::trim).filter(|l| !l.is_empty() && !l.starts_with(';')).collect();
        assert!(code.contains(&r#"RmDir /r "$APPDATA\${PRODUCTNAME}""#), "the data folder is removed by the product's name");
        for line in &code {
            assert!(!line.contains("Flint Client"), "hooks.nsh names a folder or value itself: {line}");
            // The one exception: a graphics preference Flint wrote, named by the product's own record (gpupref.rs).
            let gpu_preference = *line == r#"DeleteRegValue HKCU "Software\Microsoft\DirectX\UserGpuPreferences" $R2"#;
            if (line.starts_with("RmDir") || line.starts_with("Delete")) && !gpu_preference {
                assert!(line.contains("${PRODUCTNAME}"), "removes something not named after the product: {line}");
            }
        }
        assert!(code.contains(&r#"EnumRegValue $R2 HKCU "Software\${PRODUCTNAME}\GpuPreferences" $R1"#), "only the preferences Flint recorded");
        assert!(code.contains(&r#"StrCmp $R3 "GpuPreference=2;" 0 +2"#), "and only while they still say what Flint wrote");
        assert_eq!(crate::gpupref::owned_key(), format!(r"Software\{}\GpuPreferences", data_folder(STAGING)));
        assert_eq!(crate::gpupref::HIGH_PERFORMANCE, "GpuPreference=2;");
    }
}
