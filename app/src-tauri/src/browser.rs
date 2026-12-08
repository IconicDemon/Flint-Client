//! Opening web pages in the player's browser.
//!
//! Windows and macOS use the opener plugin as before. Linux has its own chain, because the plugin there starts `xdg-open`
//! detached and never looks at how it ended: with no default browser `xdg-open` exits 3 or 4 and nothing opens, yet the
//! plugin reports success. Run from the AppImage it is worse: the AppImage's launcher points the app at its own bundled
//! libraries and settings (`LD_LIBRARY_PATH`, `GTK_PATH`, `GIO_MODULE_DIR`, `PYTHONHOME`, ... all under `$APPDIR`), and the
//! browser `xdg-open` starts inherits them, so it loads Flint's GLib and GTK instead of the system's and fails on any
//! distro whose versions differ. So on Linux each opener runs with the host's own environment, its exit is checked, and a
//! failed one falls through to the next: the desktop portal (also works in sandboxes), `xdg-open`, `gio open`,
//! `$BROWSER`, `sensible-browser`.
#![cfg_attr(not(target_os = "linux"), allow(dead_code))]

use tauri::AppHandle;

/// Opens `url` without waiting to learn whether a browser came up (links, Store pages). On Linux the opener chain runs
/// on its own thread; a failure is only logged there.
pub fn open(app: &AppHandle, url: &str) -> Result<(), String> {
    #[cfg(target_os = "linux")]
    {
        let _ = app;
        let url = url.to_owned();
        std::thread::spawn(move || {
            if let Err(error) = linux::open(&url) {
                eprintln!("[flint] could not open a browser: {error}");
            }
        });
        Ok(())
    }
    #[cfg(not(target_os = "linux"))]
    {
        use tauri_plugin_opener::OpenerExt;
        app.opener().open_url(url, None::<&str>).map_err(|e| e.to_string())
    }
}

/// Opens `url` and says whether an opener took it (on Linux: one that didn't fail). Sign-in uses it to tell the player
/// when nothing opened.
pub async fn open_checked(app: &AppHandle, url: &str) -> Result<(), String> {
    #[cfg(target_os = "linux")]
    {
        let _ = app;
        let url = url.to_owned();
        tauri::async_runtime::spawn_blocking(move || linux::open(&url).map(|_| ()))
            .await
            .map_err(|e| e.to_string())?
    }
    #[cfg(not(target_os = "linux"))]
    {
        use tauri_plugin_opener::OpenerExt;
        app.opener().open_url(url, None::<&str>).map_err(|e| e.to_string())
    }
}

/// How one opener ended.
#[derive(Debug, PartialEq, Eq)]
pub(crate) enum Launch {
    Opened,
    Failed(String),
}

/// Runs the openers. The real one is [`linux::System`]; tests use a fake.
pub(crate) trait Runner {
    /// The desktop portal's OpenURI.
    fn portal(&self, url: &str) -> Launch;
    fn run(&self, program: &str, args: &[String]) -> Launch;
}

/// The command-line openers after the portal, in order: `xdg-open`, `gio open`, each `$BROWSER` entry (`%s` is the
/// page, else the page is the last argument), `sensible-browser`.
pub(crate) fn commands(url: &str, browser_var: Option<&str>) -> Vec<(String, Vec<String>)> {
    let mut list = vec![
        ("xdg-open".to_owned(), vec![url.to_owned()]),
        ("gio".to_owned(), vec!["open".to_owned(), url.to_owned()]),
    ];
    for entry in browser_var.unwrap_or("").split(':').map(str::trim).filter(|e| !e.is_empty()) {
        let mut words = entry.split_whitespace().map(str::to_owned);
        let Some(program) = words.next() else { continue };
        let mut args: Vec<String> = words.collect();
        if args.iter().any(|a| a.contains("%s")) {
            args.iter_mut().for_each(|a| *a = a.replace("%s", url));
        } else {
            args.push(url.to_owned());
        }
        list.push((program, args));
    }
    list.push(("sensible-browser".to_owned(), vec![url.to_owned()]));
    list
}

/// Tries each opener in order until one opens the page; returns which one did, or every failure.
pub(crate) fn open_with(runner: &dyn Runner, url: &str, browser_var: Option<&str>) -> Result<String, String> {
    let mut failures = Vec::new();
    match runner.portal(url) {
        Launch::Opened => return Ok("portal".into()),
        Launch::Failed(why) => failures.push(format!("portal: {why}")),
    }
    for (program, args) in commands(url, browser_var) {
        match runner.run(&program, &args) {
            Launch::Opened => return Ok(program),
            Launch::Failed(why) => failures.push(format!("{program}: {why}")),
        }
    }
    Err(format!("no browser opened ({})", failures.join("; ")))
}

/// Variables the AppImage launchers set that mean nothing outside it (or override the desktop's theme).
const APPIMAGE_ONLY: &[&str] = &[
    "APPDIR",
    "APPIMAGE",
    "ARGV0",
    "OWD",
    "GTK_THEME",
    "PYTHONDONTWRITEBYTECODE",
    "APPIMAGE_GTK_THEME",
];

/// The environment a program Flint starts should get: the host's, as it was before the AppImage launcher changed it.
/// Outside an AppImage (no `APPDIR`) it is `vars` unchanged. Inside, a variable the launcher saved as
/// `APPIMAGE_ORIGINAL_<NAME>` gets that value back; the launcher's own variables go; and every other value that points
/// into the AppImage loses those entries (path lists keep their other entries, a variable left empty goes).
pub(crate) fn host_env(vars: Vec<(String, String)>) -> Vec<(String, String)> {
    let Some(appdir) = vars
        .iter()
        .find(|(k, _)| k == "APPDIR")
        .map(|(_, v)| v.trim_end_matches('/').to_owned())
        .filter(|v| !v.is_empty())
    else {
        return vars;
    };
    let originals: Vec<(String, String)> = vars
        .iter()
        .filter_map(|(k, v)| k.strip_prefix("APPIMAGE_ORIGINAL_").map(|name| (name.to_owned(), v.clone())))
        .collect();
    let inside = |entry: &str| entry == appdir || entry.starts_with(&format!("{appdir}/"));
    let mut out = Vec::new();
    for (key, value) in vars {
        if key.starts_with("APPIMAGE_ORIGINAL_") || APPIMAGE_ONLY.contains(&key.as_str()) {
            continue;
        }
        if let Some((_, original)) = originals.iter().find(|(name, _)| *name == key) {
            if !original.is_empty() {
                out.push((key, original.clone()));
            }
            continue;
        }
        if !value.contains(appdir.as_str()) {
            out.push((key, value));
            continue;
        }
        let kept: Vec<&str> = value.split(':').filter(|e| !e.is_empty() && !inside(e)).collect();
        // The GTK hook prepends "$APPDIR/usr/share:/usr/share:" to XDG_DATA_DIRS; a bare "/usr/share" left over was
        // the hook's, and the default without the variable already includes it.
        let only_hook_default = key == "XDG_DATA_DIRS" && kept == ["/usr/share"];
        if !kept.is_empty() && !only_hook_default {
            out.push((key, kept.join(":")));
        }
    }
    // Saved originals of variables the AppImage had removed come back too.
    for (name, original) in originals {
        if !original.is_empty() && !out.iter().any(|(k, _)| *k == name) {
            out.push((name, original));
        }
    }
    out
}

#[cfg(target_os = "linux")]
mod linux {
    use super::{host_env, open_with, Launch, Runner};
    use std::process::{Command, Stdio};
    use std::time::{Duration, Instant};

    /// How long an opener gets to fail. One still running after it has started something that stays (some run the
    /// browser itself in the foreground), which counts as opened.
    const SETTLE: Duration = Duration::from_secs(4);

    pub fn open(url: &str) -> Result<String, String> {
        let env = host_env(std::env::vars().collect());
        let browser = env.iter().find(|(k, _)| k == "BROWSER").map(|(_, v)| v.clone());
        let system = System { env };
        let opened = open_with(&system, url, browser.as_deref());
        match &opened {
            Ok(by) => eprintln!("[flint] opened the page with {by}"),
            Err(why) => eprintln!("[flint] {why}"),
        }
        opened
    }

    pub(super) struct System {
        env: Vec<(String, String)>,
    }

    impl Runner for System {
        fn portal(&self, url: &str) -> Launch {
            match portal_open(url) {
                Ok(()) => Launch::Opened,
                Err(why) => Launch::Failed(why),
            }
        }

        fn run(&self, program: &str, args: &[String]) -> Launch {
            use std::os::unix::process::CommandExt;
            let mut command = Command::new(program);
            command
                .args(args)
                .env_clear()
                .envs(self.env.iter().map(|(k, v)| (k, v)))
                .stdin(Stdio::null())
                .stdout(Stdio::null())
                .stderr(Stdio::null())
                // Its own process group: a browser it starts outlives Flint and isn't stopped with it.
                .process_group(0);
            let mut child = match command.spawn() {
                Ok(child) => child,
                Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Launch::Failed("not installed".into()),
                Err(e) => return Launch::Failed(e.to_string()),
            };
            let started = Instant::now();
            loop {
                match child.try_wait() {
                    Ok(Some(status)) if status.success() => return Launch::Opened,
                    Ok(Some(status)) => return Launch::Failed(format!("exited with {status}")),
                    Ok(None) if started.elapsed() >= SETTLE => {
                        // Still running: reap it whenever it ends.
                        std::thread::spawn(move || child.wait());
                        return Launch::Opened;
                    }
                    Ok(None) => std::thread::sleep(Duration::from_millis(50)),
                    Err(e) => return Launch::Failed(e.to_string()),
                }
            }
        }
    }

    /// org.freedesktop.portal.OpenURI over the session bus, waiting briefly for the portal's answer: 0 opened, 1 the
    /// player closed the portal's app chooser (they saw it, so it counts as opened), 2 failed. No answer within
    /// [`SETTLE`] falls through to the next opener: a portal that is installed but can't open anything (no backend for
    /// the desktop) accepts the call and never answers, which must not count as opened.
    fn portal_open(url: &str) -> Result<(), String> {
        use dbus::arg::{PropMap, RefArg, Variant};
        use dbus::blocking::Connection;
        use dbus::message::MatchRule;
        use std::sync::{Arc, Mutex};

        let conn = Connection::new_session().map_err(|e| e.to_string())?;
        let token = format!("flint{}", std::process::id());
        let sender = conn.unique_name().trim_start_matches(':').replace('.', "_");
        let handle = format!("/org/freedesktop/portal/desktop/request/{sender}/{token}");
        let answer: Arc<Mutex<Option<u32>>> = Arc::default();
        let seen = answer.clone();
        let rule = MatchRule::new_signal("org.freedesktop.portal.Request", "Response").with_path(handle);
        conn.add_match(rule, move |(code, _): (u32, PropMap), _, _| {
            *seen.lock().unwrap() = Some(code);
            false
        })
        .map_err(|e| e.to_string())?;

        let mut options = PropMap::new();
        options.insert("handle_token".into(), Variant(Box::new(token) as Box<dyn RefArg>));
        let proxy = conn.with_proxy("org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop", SETTLE);
        let _: (dbus::Path,) = proxy
            .method_call("org.freedesktop.portal.OpenURI", "OpenURI", ("", url, options))
            .map_err(|e| e.to_string())?;
        let started = Instant::now();
        while started.elapsed() < SETTLE {
            conn.process(Duration::from_millis(200)).map_err(|e| e.to_string())?;
            match *answer.lock().unwrap() {
                Some(0 | 1) => return Ok(()),
                Some(code) => return Err(format!("the portal answered {code}")),
                None => {}
            }
        }
        Err("the portal didn't answer".into())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::RefCell;

    fn vars(list: &[(&str, &str)]) -> Vec<(String, String)> {
        list.iter().map(|(k, v)| (k.to_string(), v.to_string())).collect()
    }

    fn get<'a>(env: &'a [(String, String)], key: &str) -> Option<&'a str> {
        env.iter().find(|(k, _)| k == key).map(|(_, v)| v.as_str())
    }

    /// What the 1.0.5 AppImage hands its children (captured from /proc/<pid>/environ on Ubuntu 24.04).
    fn appimage_env() -> Vec<(String, String)> {
        let m = "/tmp/.mount_Flint_LmDIDJ";
        vars(&[
            ("APPDIR", m),
            ("APPIMAGE", "/home/p/Flint_Client_1.0.5_amd64.AppImage"),
            ("ARGV0", "/home/p/Flint_Client_1.0.5_amd64.AppImage"),
            ("OWD", "/home/p"),
            ("HOME", "/home/p"),
            ("DISPLAY", ":0"),
            ("BROWSER", "firefox"),
            ("GDK_PIXBUF_MODULE_FILE", &format!("{m}//usr/lib/gdk-pixbuf-2.0/2.10.0/loaders.cache")),
            ("GIO_MODULE_DIR", &format!("{m}//usr/lib/gio/modules")),
            ("GSETTINGS_SCHEMA_DIR", &format!("{m}/usr/share/glib-2.0/schemas/:{m}//usr/share/glib-2.0/schemas")),
            ("GTK_PATH", &format!("{m}//usr/lib/gtk-3.0")),
            ("GTK_THEME", "Adwaita:light"),
            ("LD_LIBRARY_PATH", &format!("{m}/usr/lib/:{m}/usr/lib/x86_64-linux-gnu/:{m}/lib64/:")),
            ("PATH", &format!("{m}/usr/bin/:{m}/usr/sbin/:/usr/local/bin:/usr/bin:/bin")),
            ("PYTHONHOME", &format!("{m}/usr/")),
            ("PYTHONDONTWRITEBYTECODE", "1"),
            ("QT_PLUGIN_PATH", &format!("{m}/usr/lib/qt5/plugins/:")),
            ("XDG_DATA_DIRS", &format!("{m}/usr/share/:{m}/usr/share:/usr/share:/usr/share/ubuntu:/var/lib/snapd/desktop")),
        ])
    }

    #[test]
    fn outside_an_appimage_the_environment_is_untouched() {
        let env = vars(&[("PATH", "/usr/bin"), ("LD_LIBRARY_PATH", "/opt/lib"), ("GTK_THEME", "Arc")]);
        assert_eq!(host_env(env.clone()), env);
    }

    #[test]
    fn the_appimage_environment_is_cleaned_to_the_hosts() {
        let env = host_env(appimage_env());
        for gone in [
            "APPDIR",
            "APPIMAGE",
            "ARGV0",
            "OWD",
            "GDK_PIXBUF_MODULE_FILE",
            "GIO_MODULE_DIR",
            "GSETTINGS_SCHEMA_DIR",
            "GTK_PATH",
            "GTK_THEME",
            "LD_LIBRARY_PATH",
            "PYTHONHOME",
            "PYTHONDONTWRITEBYTECODE",
            "QT_PLUGIN_PATH",
        ] {
            assert_eq!(get(&env, gone), None, "{gone} must not reach the browser");
        }
        assert_eq!(get(&env, "PATH"), Some("/usr/local/bin:/usr/bin:/bin"));
        assert_eq!(get(&env, "XDG_DATA_DIRS"), Some("/usr/share:/usr/share/ubuntu:/var/lib/snapd/desktop"));
        assert_eq!(get(&env, "HOME"), Some("/home/p"));
        assert_eq!(get(&env, "DISPLAY"), Some(":0"));
        assert_eq!(get(&env, "BROWSER"), Some("firefox"));
        assert!(env.iter().all(|(_, v)| !v.contains("/tmp/.mount_Flint")), "nothing points into the AppImage: {env:?}");
    }

    #[test]
    fn the_hosts_own_entries_and_saved_originals_come_back() {
        let m = "/tmp/.mount_x";
        let env = host_env(vars(&[
            ("APPDIR", m),
            ("LD_LIBRARY_PATH", &format!("{m}/usr/lib:/opt/cuda/lib64")),
            ("XDG_DATA_DIRS", &format!("{m}/usr/share:/usr/share:")),
            ("GTK_THEME", "Adwaita:dark"),
            ("APPIMAGE_ORIGINAL_GTK_THEME", "Arc-Dark"),
            ("APPIMAGE_ORIGINAL_QT_QPA_PLATFORM", "wayland"),
            ("LD_PRELOAD", &format!("{m}/usr/lib/libhook.so")),
        ]));
        assert_eq!(get(&env, "LD_LIBRARY_PATH"), Some("/opt/cuda/lib64"));
        // Only the hook's "/usr/share" was left: the variable goes, so the XDG default applies.
        assert_eq!(get(&env, "XDG_DATA_DIRS"), None);
        assert_eq!(get(&env, "LD_PRELOAD"), None);
        assert_eq!(get(&env, "GTK_THEME"), Some("Arc-Dark"));
        assert_eq!(get(&env, "QT_QPA_PLATFORM"), Some("wayland"));
        assert!(env.iter().all(|(k, _)| !k.starts_with("APPIMAGE_ORIGINAL_")));
    }

    #[test]
    fn browser_variable_entries_follow_xdg_open_and_gio() {
        let url = "https://login.example/a?b=c";
        let list = commands(url, Some("firefox -new-window:my-browser --open %s::"));
        let programs: Vec<&str> = list.iter().map(|(p, _)| p.as_str()).collect();
        assert_eq!(programs, ["xdg-open", "gio", "firefox", "my-browser", "sensible-browser"]);
        assert_eq!(list[1].1, ["open", url]);
        assert_eq!(list[2].1, ["-new-window", url]);
        assert_eq!(list[3].1, ["--open", url]);
        assert_eq!(commands(url, None).len(), 3);
    }

    struct Fake {
        portal: Launch,
        works: &'static [&'static str],
        tried: RefCell<Vec<String>>,
    }

    impl Runner for Fake {
        fn portal(&self, _url: &str) -> Launch {
            self.tried.borrow_mut().push("portal".into());
            match &self.portal {
                Launch::Opened => Launch::Opened,
                Launch::Failed(why) => Launch::Failed(why.clone()),
            }
        }
        fn run(&self, program: &str, _args: &[String]) -> Launch {
            self.tried.borrow_mut().push(program.into());
            if self.works.contains(&program) {
                Launch::Opened
            } else {
                Launch::Failed("exited with exit status: 3".into())
            }
        }
    }

    #[test]
    fn the_portal_comes_first_and_ends_the_chain() {
        let fake = Fake { portal: Launch::Opened, works: &[], tried: RefCell::default() };
        assert_eq!(open_with(&fake, "https://x", Some("firefox")), Ok("portal".into()));
        assert_eq!(*fake.tried.borrow(), ["portal"]);
    }

    #[test]
    fn a_failed_opener_falls_through_to_the_next() {
        let fake = Fake { portal: Launch::Failed("no portal".into()), works: &["firefox"], tried: RefCell::default() };
        assert_eq!(open_with(&fake, "https://x", Some("firefox")), Ok("firefox".into()));
        assert_eq!(*fake.tried.borrow(), ["portal", "xdg-open", "gio", "firefox"]);
    }

    #[test]
    fn when_nothing_opens_every_failure_is_reported() {
        let fake = Fake { portal: Launch::Failed("no portal".into()), works: &[], tried: RefCell::default() };
        let error = open_with(&fake, "https://x", None).unwrap_err();
        assert_eq!(*fake.tried.borrow(), ["portal", "xdg-open", "gio", "sensible-browser"]);
        assert!(error.contains("portal: no portal") && error.contains("xdg-open: exited"), "{error}");
    }
}
