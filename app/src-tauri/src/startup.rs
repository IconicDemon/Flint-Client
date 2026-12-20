//! Window start-up safeguards: a development build whose frontend server isn't running shows an
//! explanation instead of an empty window, and self-test runs never show a window at all.

use std::net::{TcpStream, ToSocketAddrs};
use std::time::Duration;
use tauri::{AppHandle, Manager};

/// Custom URL scheme that serves Flint's built-in diagnostic pages.
pub const SCHEME: &str = "flint-diagnostic";

const DEV_SERVER_PAGE: &str = r##"<!doctype html><html><head><meta charset="utf-8"><title>Flint Client (development build)</title>
<style>:root{color-scheme:dark}body{margin:0;min-height:100vh;display:grid;place-items:center;background:#0a0908;color:#fef3e2;font:15px/1.55 -apple-system,"Segoe UI",sans-serif}
main{max-width:520px;padding:40px}h1{font-size:20px;font-weight:600;margin:18px 0 8px}p{margin:0 0 12px;color:rgba(254,243,226,.7)}
code{font:13px ui-monospace,SFMono-Regular,Menlo,monospace;background:rgba(254,243,226,.08);padding:2px 6px;border-radius:5px;color:#fef3e2}</style></head>
<body><main><svg width="36" height="36" viewBox="150 50 212 370" aria-hidden="true"><polygon points="256,60 351,228 256,312 161,228" fill="#B45309"/><polygon points="256,60 351,228 256,186" fill="#D97706"/><polygon points="239,172 318,284 239,410 194,284" fill="#FEF3E2"/></svg>
<h1>This is a development build of Flint</h1>
<p>It loads its interface from the development server at <code>{{URL}}</code>, which isn't running.</p>
<p>Start it with <code>npm run tauri dev</code> in the <code>app</code> folder, or use a packaged build. Your installed Flint Client is not affected.</p>
</main></body></html>"##;

/// Serves the diagnostic pages registered under `SCHEME`.
pub fn diagnostic_page(path: &str, dev_url: &str) -> Option<String> {
    match path {
        "/dev-server" => Some(DEV_SERVER_PAGE.replace("{{URL}}", &html_escape(dev_url))),
        _ => None,
    }
}

fn html_escape(text: &str) -> String {
    text.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;").replace('"', "&quot;")
}

/// Whether something accepts connections at the URL's host and port.
pub fn reachable(url: &url::Url, timeout: Duration) -> bool {
    let (Some(host), Some(port)) = (url.host_str(), url.port_or_known_default()) else { return false };
    let Ok(addresses) = (host, port).to_socket_addrs() else { return false };
    addresses.into_iter().any(|address| TcpStream::connect_timeout(&address, timeout).is_ok())
}

/// The URL of a diagnostic page, in the form the platform's webview expects for custom schemes.
fn page_url(path: &str) -> url::Url {
    let base = if cfg!(windows) || cfg!(target_os = "android") { format!("http://{SCHEME}.localhost") } else { format!("{SCHEME}://localhost") };
    url::Url::parse(&format!("{base}{path}")).expect("diagnostic URL is valid")
}

/// Runs once the main window exists.
pub fn prepare_window(app: &AppHandle, selftest: bool) {
    let Some(window) = app.get_webview_window("main") else { return };
    if selftest {
        // Self-tests exercise the backend only. Never show a window that could be mistaken for
        // the real app, and keep the test process out of the Dock.
        let _ = window.hide();
        let _ = window.set_title("Flint Client (self-test)");
        #[cfg(target_os = "macos")]
        let _ = app.set_activation_policy(tauri::ActivationPolicy::Accessory);
        return;
    }
    if !tauri::is_dev() {
        return;
    }
    let Some(dev_url) = app.config().build.dev_url.clone() else { return };
    let _ = window.set_title("Flint Client (development build)");
    std::thread::spawn(move || {
        if !reachable(&dev_url, Duration::from_millis(500)) {
            let _ = window.navigate(page_url("/dev-server"));
        }
    });
}

/// When this process started Flint (the top of `run`), for the start-up line: the moment on this process's clock and on
/// the wall clock, which the window's page shares (its `performance.timeOrigin`).
static STARTED: std::sync::OnceLock<(std::time::Instant, std::time::SystemTime)> = std::sync::OnceLock::new();

/// Called first thing in `run`.
pub fn started() {
    let _ = STARTED.set((std::time::Instant::now(), std::time::SystemTime::now()));
}

/// Milliseconds since `started` (0 before it).
pub fn since_start_ms() -> u128 {
    STARTED.get().map_or(0, |(at, _)| at.elapsed().as_millis())
}

/// The start-up's native part, for the log: when setup began after Flint started, and where its time went.
pub fn setup_done(steps: &crate::timing::Steps, began_ms: u128) {
    eprintln!("[flint] start-up: setup began {began_ms} ms after Flint started and took {}", steps.summary());
}

/// What the window's page reports once its first screen is painted (`app_started`): milliseconds on the page's own clock,
/// and the wall-clock time its clock started at.
#[derive(serde::Deserialize, Debug, Clone, Copy)]
#[serde(rename_all = "camelCase")]
pub struct FirstScreen {
    pub time_origin: f64,
    pub script: f64,
    pub boot_data: f64,
    pub painted: f64,
}

/// The start-up line: how long after Flint started its page began loading, ran its script, had its first data and
/// painted its first screen. `None` when the clocks can't be compared (before `started`, or a page clock off by a lot).
pub fn first_screen_line(screen: FirstScreen) -> Option<String> {
    let (_, wall) = STARTED.get()?;
    let started_ms = wall.duration_since(std::time::UNIX_EPOCH).ok()?.as_secs_f64() * 1000.0;
    first_screen_line_at(started_ms, screen)
}

fn first_screen_line_at(started_ms: f64, screen: FirstScreen) -> Option<String> {
    let page = screen.time_origin - started_ms;
    // A page that loaded before Flint started, or minutes after, means the two clocks don't agree: no line.
    if !(0.0..600_000.0).contains(&page) || [screen.script, screen.boot_data, screen.painted].iter().any(|v| !v.is_finite() || *v < 0.0) {
        return None;
    }
    let at = |ms: f64| (page + ms).round() as u64;
    Some(format!(
        "[flint] start-up: first screen painted {} ms after Flint started (page loading from {} ms, script {} ms, first data {} ms)",
        at(screen.painted),
        page.round() as u64,
        at(screen.script),
        at(screen.boot_data)
    ))
}

/// The window's page says its first screen is painted: one line in the log, once per page load (a reload says it again).
#[tauri::command]
pub fn app_started(screen: FirstScreen) {
    if let Some(line) = first_screen_line(screen) {
        eprintln!("{line}");
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_first_screen_line_counts_from_flint_starting() {
        let screen = FirstScreen { time_origin: 10_400.0, script: 120.4, boot_data: 180.0, painted: 260.6 };
        let line = first_screen_line_at(10_000.0, screen).unwrap();
        assert!(line.contains("first screen painted 661 ms after Flint started"), "{line}");
        assert!(line.contains("page loading from 400 ms, script 520 ms, first data 580 ms"), "{line}");
        // Clocks that disagree (a page "before" Flint started) or a broken mark give no line.
        assert!(first_screen_line_at(20_000.0, screen).is_none());
        assert!(first_screen_line_at(10_000.0, FirstScreen { painted: f64::NAN, ..screen }).is_none());
    }

    #[test]
    fn detects_whether_a_server_is_listening() {
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        let url = url::Url::parse(&format!("http://127.0.0.1:{port}/")).unwrap();
        assert!(reachable(&url, Duration::from_millis(300)));
        drop(listener);
        assert!(!reachable(&url, Duration::from_millis(300)), "nothing listens once the server is gone");
    }

    #[test]
    fn serves_only_known_pages_with_escaped_content() {
        let page = diagnostic_page("/dev-server", "http://localhost:1420/<x>").unwrap();
        assert!(page.contains("http://localhost:1420/&lt;x&gt;"));
        assert!(page.contains("development build"));
        assert!(diagnostic_page("/anything-else", "").is_none());
    }
}
