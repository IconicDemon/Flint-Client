//! What happens to the windows when Minecraft starts: Flint steps aside (minimized, hidden to the tray, or
//! left open, as Settings → General asks) and the game opens the way it was when it last closed: fullscreen,
//! maximized, or windowed at the same size and place (kept on a monitor that is still there, never larger than it).
//! A profile that has never been played opens maximized (windowed, filling the work area; never exclusive
//! fullscreen) unless the player set Minecraft's own fullscreen option. While the game runs Flint notes where its
//! window is (a moment after each change, and as it closes) in `flint-window.json` in the profile's game folder,
//! so a crash keeps the last state too.
//!
//! The game's window is found from outside, by its process, so it works the same on every Minecraft
//! version (GLFW on 1.21.x and 26.1/26.2, SDL3 on 26.3 and 26.4, LWJGL 2 on 1.8.9) without anything in the game.
//! On Windows Flint waits for the game's window to appear and then acts, so the player never looks at an
//! empty desktop while Minecraft loads; elsewhere Flint steps aside as soon as the game starts.

use crate::core::*;
use crate::data::load_settings;
use serde_json::Value;
use std::path::Path;
use std::time::Duration;
use tauri::{AppHandle, Manager};

/// How long Flint waits for the game's window at most while the game is still running (Windows waits for it; elsewhere
/// Flint steps aside at once). A cold first start of a big modded profile (a new version's classes, a virus scan of new
/// jars) can take well over a minute: a one-minute limit left Flint open for those starts. The wait also ends as soon as
/// the game's process does.
#[cfg_attr(not(windows), allow(dead_code))]
pub const WINDOW_WAIT: Duration = Duration::from_secs(15 * 60);
/// How long the game's window has to stay on screen before Flint steps aside: a window that only flashes up while the game
/// starts doesn't count, and Flint steps aside well under a second after the game shows.
#[cfg_attr(not(windows), allow(dead_code))]
pub const SHOWN_SETTLE: Duration = Duration::from_millis(250);
pub(crate) const TRAY_ID: &str = "flint-game";

/// What the launch does next while it watches for the game's window.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[cfg_attr(not(windows), allow(dead_code))]
pub enum Watch {
    /// Look again in a moment.
    Wait,
    /// The game's window is up: Flint steps aside now.
    StepAside,
    /// The game ended, or never showed a window in `WINDOW_WAIT`: Flint stays where it is (a crash message stays in sight).
    GiveUp,
}

/// The decision, from how long the game's window has been on screen (`None`: not on screen now), whether the game's
/// process still runs, and how long Flint has waited. Stepping aside never waits for the window to be placed (maximized,
/// sized): that check takes 3 s at the least, and up to a minute while the game keeps resizing its window, which left
/// Flint open beside the game (and on a second monitor) while the player was already in it.
#[cfg_attr(not(windows), allow(dead_code))]
pub fn watch(shown_for: Option<Duration>, running: bool, waited: Duration) -> Watch {
    if !running {
        return Watch::GiveUp;
    }
    match shown_for {
        Some(shown) if shown >= SHOWN_SETTLE => Watch::StepAside,
        _ if waited >= WINDOW_WAIT => Watch::GiveUp,
        _ => Watch::Wait,
    }
}

/// Whether Flint's window is out of the way as `on_start` asks (`minimized`, `visible`: as the window says now).
pub fn aside_holds(on_start: OnStart, minimized: bool, visible: bool) -> bool {
    match on_start {
        OnStart::KeepOpen => true,
        OnStart::Minimize => minimized || !visible,
        OnStart::Tray => !visible,
    }
}

/// How many times Flint asks its window to step aside before it leaves it (the request is carried out on the window's
/// own thread a moment later; one lost while the window was busy, or undone by the system, is asked again).
const ASIDE_TRIES: u32 = 3;

/// Settings → General → "When the game starts".
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum OnStart {
    Minimize,
    KeepOpen,
    Tray,
}

impl OnStart {
    /// Minimize unless the player chose otherwise (also for settings saved before the choice existed).
    pub fn from_settings(settings: &Value) -> OnStart {
        match settings["gameStartBehavior"].as_str() {
            Some("keep") => OnStart::KeepOpen,
            Some("tray") if tray_supported() => OnStart::Tray,
            _ => OnStart::Minimize,
        }
    }
}

/// The tray (Windows' notification area, the menu bar, a Linux status area) is where a hidden Flint waits.
pub fn tray_supported() -> bool {
    cfg!(any(windows, target_os = "macos", target_os = "linux"))
}

/// Settings → General → "Open the game maximized" (on unless turned off), unless Minecraft's own options
/// ask for fullscreen: then the game's choice stands.
pub fn should_maximize(settings: &Value, game_dir: &Path) -> bool {
    settings["gameMaximized"].as_bool().unwrap_or(true) && !wants_fullscreen(&std::fs::read(game_dir.join("options.txt")).unwrap_or_default())
}

/// Whether options.txt has `fullscreen:true` (the same key on 1.8.9 and on every newer version).
pub fn wants_fullscreen(options: &[u8]) -> bool {
    String::from_utf8_lossy(options).lines().any(|line| line.trim_end_matches('\r').split_once(':').is_some_and(|(key, value)| key == "fullscreen" && value.trim() == "true"))
}

/// What the launch decided, carried to the game's exit.
#[derive(Clone, Copy, Debug, Default)]
pub struct SteppedAside {
    pub minimized: bool,
    pub hidden: bool,
}

/// Steps Flint aside as the game starts: on Windows once the game's window shows (placing it first as `place` says),
/// elsewhere right away. Returns at once; the work happens on its own thread, which then keeps noting where the game's
/// window is in `game_dir` until the game ends. `ended` is set by the launch's exit handler (before it reads what `done`
/// recorded) as soon as the game's process is gone: macOS and Linux stop asking Flint's window to step aside then.
pub fn on_game_started(
    app: &AppHandle,
    pid: Option<u32>,
    on_start: OnStart,
    place: Place,
    game_dir: &Path,
    ended: std::sync::Arc<std::sync::atomic::AtomicBool>,
    done: impl FnOnce(SteppedAside) + Send + 'static,
) {
    let app = app.clone();
    #[cfg(windows)]
    if let Some(pid) = pid {
        let game_dir = game_dir.to_path_buf();
        std::thread::spawn(move || {
            windows::physical_pixels();
            let game = windows::Process::open(pid);
            // A game that never showed a window (it failed while loading) leaves Flint where it is.
            let Some(hwnd) = windows::wait_until_shown(pid, &game) else {
                done(SteppedAside::default());
                return;
            };
            // The window is placed once at once (maximized, sized), Flint steps aside right after, and then the placement
            // is checked until it holds. Stepping aside used to wait for those checks (3 s at the least, up to a minute
            // while the game kept resizing its window), so Flint often stayed open beside the game.
            let mut aside = Some(move || {
                // Flint still has the focus (Play was just clicked): the game gets it first, so the minimize can't hand
                // it to another window behind (a fullscreen game that loses its focus minimizes itself).
                if on_start != OnStart::KeepOpen {
                    windows::to_front_from_flint(hwnd);
                }
                let stepped = step_aside(&app, on_start);
                done(stepped);
                // The game ended just now (a crash right as it showed): its exit may have been handled before this step
                // was recorded, so nothing would bring Flint back over the crash message. It comes back here instead.
                if (stepped.minimized || stepped.hidden) && !game.running() {
                    bring_back(&app);
                }
            });
            windows::place(hwnd, place, || {
                if let Some(aside) = aside.take() {
                    aside();
                }
            });
            if let Some(aside) = aside.take() {
                aside();
            }
            windows::keep_noting(pid, &game_dir);
        });
        return;
    }
    let _ = (pid, place, game_dir);
    use std::sync::atomic::Ordering;
    // The game already ended (a first Play's late assets handed over just as it closed): Flint stays where it is.
    if ended.load(Ordering::SeqCst) {
        done(SteppedAside::default());
        return;
    }
    // The first request and its record happen here, before the launch's exit handler can run (as before 1.0.9's thread):
    // a game that fails at once (a bad Java option, no room for its heap) finds Flint recorded as stepped aside, so its
    // crash message comes back into view. Only the checks and re-asks run on their own thread, and they stop as soon as
    // the game has ended, bringing Flint back in case a re-ask landed after the exit handler's own bring_back.
    let Some(first) = ask_aside(&app, on_start) else {
        done(SteppedAside::default());
        return;
    };
    done(first.stepped);
    if !first.asked {
        return;
    }
    std::thread::spawn(move || {
        let Some(window) = app.get_webview_window("main") else { return };
        for attempt in 0..ASIDE_TRIES {
            std::thread::sleep(Duration::from_millis(150 + 150 * attempt as u64));
            let holds = aside_holds(first.wanted, window.is_minimized().unwrap_or(false), window.is_visible().unwrap_or(true));
            match reask(ended.load(Ordering::SeqCst), holds, attempt + 1 < ASIDE_TRIES) {
                Reask::Done => return,
                Reask::BringBack => {
                    bring_back(&app);
                    return;
                }
                Reask::AskAgain => {
                    let _ = if first.wanted == OnStart::Tray { window.hide() } else { window.minimize() };
                    // The game ended between the check and this request: undo it at once.
                    if ended.load(Ordering::SeqCst) {
                        bring_back(&app);
                        return;
                    }
                }
            }
        }
    });
}

/// The first request to step aside, made at once (macOS and Linux): what it records, and how the window should end up.
#[cfg_attr(windows, allow(dead_code))]
struct FirstAside {
    stepped: SteppedAside,
    wanted: OnStart,
    /// The window took the request (otherwise nothing is asked again).
    asked: bool,
}

#[cfg_attr(windows, allow(dead_code))]
fn ask_aside(app: &AppHandle, on_start: OnStart) -> Option<FirstAside> {
    let window = app.get_webview_window("main")?;
    if on_start == OnStart::KeepOpen {
        return None;
    }
    let tray = on_start == OnStart::Tray && show_tray(app);
    let wanted = if tray { OnStart::Tray } else { OnStart::Minimize };
    let asked = if tray { window.hide().is_ok() } else { window.minimize().is_ok() };
    if !asked {
        // The tray couldn't take it: minimized instead.
        return Some(FirstAside { stepped: SteppedAside { minimized: tray && window.minimize().is_ok(), hidden: false }, wanted, asked });
    }
    Some(FirstAside { stepped: SteppedAside { minimized: !tray, hidden: tray }, wanted, asked })
}

/// What the macOS / Linux re-ask thread does after a check.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[cfg_attr(windows, allow(dead_code))]
enum Reask {
    /// Flint is out of the way, or the tries are used up: nothing more to do.
    Done,
    /// The game ended meanwhile: no more requests, and Flint comes back over its message.
    BringBack,
    /// Still in view: ask again.
    AskAgain,
}

/// The decision after a check: an ended game always wins (never minimize Flint over a crash message again).
#[cfg_attr(windows, allow(dead_code))]
fn reask(ended: bool, holds: bool, tries_left: bool) -> Reask {
    if ended {
        Reask::BringBack
    } else if holds || !tries_left {
        Reask::Done
    } else {
        Reask::AskAgain
    }
}

/// After an Instant Swap or Restart now, the new game is the profile's: Flint notes where its window is from then on (the
/// game put its window back where the old one was itself, so nothing is placed).
#[allow(dead_code)] // unused since 1.9.1 (no standby game); deleted in the next version
pub fn follow_game(pid: Option<u32>, game_dir: &Path) {
    #[cfg(windows)]
    if let Some(pid) = pid {
        let game_dir = game_dir.to_path_buf();
        std::thread::spawn(move || {
            windows::physical_pixels();
            let game = windows::Process::open(pid);
            if windows::wait_until_shown(pid, &game).is_some() {
                windows::keep_noting(pid, &game_dir);
            }
        });
        return;
    }
    let _ = (pid, game_dir);
}

/// Steps Flint's window aside as `on_start` asks, and checks that it did: the request is carried out on the window's own
/// thread a moment later, so it is asked again (up to `ASIDE_TRIES` times) while the window still shows. Windows only: macOS
/// and Linux make the first request at once and re-ask on a thread that stops when the game ends (`on_game_started`).
#[cfg_attr(not(windows), allow(dead_code))]
fn step_aside(app: &AppHandle, on_start: OnStart) -> SteppedAside {
    let Some(window) = app.get_webview_window("main") else { return SteppedAside::default() };
    if on_start == OnStart::KeepOpen {
        return SteppedAside::default();
    }
    let tray = on_start == OnStart::Tray && show_tray(app);
    let wanted = if tray { OnStart::Tray } else { OnStart::Minimize };
    let mut asked = false;
    for attempt in 0..ASIDE_TRIES {
        let ok = if tray { window.hide().is_ok() } else { window.minimize().is_ok() };
        asked |= ok;
        std::thread::sleep(Duration::from_millis(150 + 150 * attempt as u64));
        if aside_holds(wanted, window.is_minimized().unwrap_or(false), window.is_visible().unwrap_or(true)) {
            break;
        }
    }
    if !asked {
        // The tray couldn't take it: minimized instead.
        return SteppedAside { minimized: tray && window.minimize().is_ok(), hidden: false };
    }
    SteppedAside { minimized: !tray, hidden: tray }
}

/// Flint's icon in the tray while it is hidden; a click brings Flint back.
fn show_tray(app: &AppHandle) -> bool {
    use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
    if app.tray_by_id(TRAY_ID).is_some() {
        return true;
    }
    // The app icon chosen in Settings, drawn at the tray's size (the program's own icon for the installed look).
    let Some(icon) = crate::appicon::tray_image(app).or_else(|| app.default_window_icon().map(|icon| icon.clone().to_owned())) else { return false };
    TrayIconBuilder::with_id(TRAY_ID)
        .icon(icon)
        .tooltip("Flint Client: Minecraft is running. Click to open Flint.")
        .on_tray_icon_event(|tray, event| {
            if let TrayIconEvent::Click { button: MouseButton::Left, button_state: MouseButtonState::Up, .. } = event {
                bring_back(tray.app_handle());
            }
        })
        .build(app)
        .is_ok()
}

/// Brings Flint back to the front (and takes its tray icon away).
pub fn bring_back(app: &AppHandle) {
    let _ = app.remove_tray_by_id(TRAY_ID);
    // macOS: the app itself may be hidden (Hide Flint Client, or the window hidden to the Dock); unhide it first.
    #[cfg(target_os = "macos")]
    let _ = app.show();
    if let Some(window) = app.get_webview_window("main") {
        let _ = window.show();
        let _ = window.unminimize();
        let _ = window.set_focus();
    }
}

/// How Flint's window was before a game's question brought it forward (gamelink.rs), so it can step aside again after.
#[derive(Clone, Copy, Debug, Default)]
pub struct BeforePrompt {
    minimized: bool,
    hidden: bool,
}

/// Brings Flint's window in front of the running game for a question only the player may answer (a game asking to play as
/// another account). Windows doesn't let a background app take the focus from the game, so the window is also put above
/// other windows while the question is open, and its taskbar button flashes. The tray icon stays: the window goes back.
pub fn forward_for_prompt(app: &AppHandle) -> BeforePrompt {
    let Some(window) = app.get_webview_window("main") else { return BeforePrompt::default() };
    let before = BeforePrompt { minimized: window.is_minimized().unwrap_or(false), hidden: !window.is_visible().unwrap_or(true) };
    let _ = window.show();
    let _ = window.unminimize();
    let _ = window.set_always_on_top(true);
    let _ = window.set_focus();
    let _ = window.request_user_attention(Some(tauri::UserAttentionType::Critical));
    before
}

/// The question is over: Flint's window stops staying on top and, while a game still runs (`step_aside`), steps aside
/// again as it was (minimized, or hidden in the tray), so the game is in front again.
pub fn back_after_prompt(app: &AppHandle, before: BeforePrompt, step_aside: bool) {
    let Some(window) = app.get_webview_window("main") else { return };
    let _ = window.set_always_on_top(false);
    let _ = window.request_user_attention(None);
    if !step_aside {
        return;
    }
    if before.hidden {
        let _ = window.hide();
    } else if before.minimized {
        let _ = window.minimize();
    }
}

/// Whether Flint is hidden in the tray right now (a hidden Flint must come back when its game ends).
pub fn hidden_in_tray(app: &AppHandle) -> bool {
    app.tray_by_id(TRAY_ID).is_some() && app.get_webview_window("main").is_some_and(|w| !w.is_visible().unwrap_or(true))
}

/// The settings for this launch, read once, and where the game's window goes: at the size Settings names (Window size),
/// else as it was when the game last closed (`flint-window.json`), else maximized as Settings asks. A saved state's
/// fullscreen is also written into Minecraft's own options.txt (`fullscreen:`), which every version reads as it opens its
/// window: call before the game starts. Minecraft's fullscreen always wins; a named size is then the size it leaves to.
pub fn launch_choices(state: &AppState, game_dir: &Path) -> (OnStart, Place) {
    let settings = load_settings(state);
    let saved = read_saved(game_dir);
    if let Some(saved) = saved {
        set_fullscreen_option(game_dir, saved.mode == Mode::Fullscreen);
    }
    let place = match window_size(&settings) {
        Some(size) => sized(saved, size, wants_fullscreen(&std::fs::read(game_dir.join("options.txt")).unwrap_or_default())),
        None => plan(saved, should_maximize(&settings, game_dir)),
    };
    (OnStart::from_settings(&settings), place)
}

/// Settings' Window size (`gameWindowSize`, "1920x1080"): the game window's inner size in physical pixels, or `None` for
/// Automatic (as it last was). The launcher offers a fixed list (settings.tsx GAME_WINDOW_SIZES); any sane "WxH" is taken.
pub fn window_size(settings: &Value) -> Option<(i32, i32)> {
    let (w, h) = settings["gameWindowSize"].as_str()?.split_once('x')?;
    let (w, h) = (w.parse::<i32>().ok()?, h.parse::<i32>().ok()?);
    ((MIN_W..=7680).contains(&w) && (MIN_H..=4320).contains(&h)).then_some((w, h))
}

/// Where the window goes at a named size: centered on the monitor it was last on (the primary one when nothing usable is
/// saved), or fullscreen when Minecraft opens so (`fullscreen`: options.txt says so), which then leaves to that size.
pub fn sized(saved: Option<Saved>, (w, h): (i32, i32), fullscreen: bool) -> Place {
    let at = saved.filter(|s| s.w >= MIN_W && s.h >= MIN_H).map_or((0, 0), |s| (s.x + s.w / 2, s.y + s.h / 2));
    Place::Sized { w, h, at, fullscreen }
}

/// The inner size (`--width`, `--height`) the game opens its window at for `place`: the saved window's, kept on its
/// monitor, or the work area's for a maximized one with nothing saved; so the first frame is about the size the window is
/// then placed at. `None`: Minecraft's own size (fullscreen, or left as the game makes it).
#[cfg(windows)]
pub fn opening_size(place: Place) -> Option<(i32, i32)> {
    windows::opening_size(place)
}

/// Elsewhere only a named size is passed (the game opens at it, and the system keeps it on the screen); otherwise the game
/// opens at its own size.
#[cfg(not(windows))]
pub fn opening_size(place: Place) -> Option<(i32, i32)> {
    match place {
        Place::Sized { w, h, .. } => Some((w, h)),
        _ => None,
    }
}

/// The file in a profile's game folder that keeps how its game window was when the game last closed.
pub const STATE_FILE: &str = "flint-window.json";

/// How the game's window was: windowed, maximized, or fullscreen (Minecraft's own: exclusive or Flint's borderless).
#[derive(Clone, Copy, Debug, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Mode {
    Normal,
    Maximized,
    Fullscreen,
}

/// The game's window as Flint last saw it: its mode, and its windowed (restored) rectangle in screen pixels, which a
/// maximized or fullscreen window goes back to when restored.
#[derive(Clone, Copy, Debug, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
pub struct Saved {
    pub mode: Mode,
    pub x: i32,
    pub y: i32,
    pub w: i32,
    pub h: i32,
}

/// The smallest window Flint restores (anything smaller is a broken record: the window is maximized instead).
const MIN_W: i32 = 320;
const MIN_H: i32 = 240;

/// What happens to the game's window once it shows.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Place {
    /// Left as the game made it (the player turned "maximized" off and nothing was saved).
    Leave,
    /// Minecraft opens fullscreen itself (options.txt says so); leaving fullscreen later gives `normal` when one was saved.
    Fullscreen { normal: Option<(i32, i32, i32, i32)> },
    /// Maximized; restoring it later gives `normal` (x, y, width, height) when one was saved.
    Maximize { normal: Option<(i32, i32, i32, i32)> },
    /// Windowed at this rectangle (kept on a monitor when placed).
    Window { x: i32, y: i32, w: i32, h: i32 },
    /// Settings' Window size: an inner size in physical pixels, centered on the monitor around the point `at` and never
    /// larger than its work area. `fullscreen`: Minecraft opens fullscreen itself, and leaving it gives this size.
    Sized { w: i32, h: i32, at: (i32, i32), fullscreen: bool },
}

/// Where the window goes for a saved state (`None`: never played, or the file is unreadable) and the Settings choice.
pub fn plan(saved: Option<Saved>, maximize_by_default: bool) -> Place {
    let usable = |s: &Saved| s.w >= MIN_W && s.h >= MIN_H;
    match saved {
        None if maximize_by_default => Place::Maximize { normal: None },
        None => Place::Leave,
        // Minecraft opens fullscreen itself (options.txt says so now).
        Some(s) if s.mode == Mode::Fullscreen => Place::Fullscreen { normal: usable(&s).then_some((s.x, s.y, s.w, s.h)) },
        Some(s) if s.mode == Mode::Maximized => Place::Maximize { normal: usable(&s).then_some((s.x, s.y, s.w, s.h)) },
        Some(s) if usable(&s) => Place::Window { x: s.x, y: s.y, w: s.w, h: s.h },
        Some(_) => Place::Maximize { normal: None },
    }
}

/// A saved window kept on `work` (a monitor's work area: left, top, right, bottom): never larger than it, and moved
/// inside it when any part would be off it.
#[cfg_attr(not(windows), allow(dead_code))]
pub fn clamp(x: i32, y: i32, w: i32, h: i32, work: (i32, i32, i32, i32)) -> (i32, i32, i32, i32) {
    let (left, top, right, bottom) = work;
    let w = w.min(right - left).max(1);
    let h = h.min(bottom - top).max(1);
    (x.clamp(left, (right - w).max(left)), y.clamp(top, (bottom - h).max(top)), w, h)
}

pub fn read_saved(game_dir: &Path) -> Option<Saved> {
    serde_json::from_slice(&std::fs::read(game_dir.join(STATE_FILE)).ok()?).ok()
}

/// Writes the state through a temporary file, so a crash mid-write never leaves half a file.
#[cfg_attr(not(windows), allow(dead_code))]
pub fn write_saved(game_dir: &Path, saved: &Saved) {
    if let Ok(text) = serde_json::to_vec(saved) {
        let path = game_dir.join(STATE_FILE);
        let temp = game_dir.join(format!("{STATE_FILE}.tmp"));
        if std::fs::write(&temp, text).is_ok() && std::fs::rename(&temp, &path).is_err() {
            let _ = std::fs::remove_file(&temp);
        }
    }
}

/// options.txt with `fullscreen:` set to `on` (the key every version reads; the other lines, their order and line
/// endings kept); `None` when it already says so. A missing key is added.
pub fn with_fullscreen(options: &str, on: bool) -> Option<String> {
    let value = if on { "true" } else { "false" };
    let mut found = false;
    let mut changed = false;
    let mut out = String::with_capacity(options.len() + 20);
    // Every other line is copied byte for byte, its own line ending with it.
    for line in options.split_inclusive('\n') {
        let body = line.trim_end_matches(['\r', '\n']);
        if let Some(("fullscreen", old)) = body.split_once(':') {
            found = true;
            if old.trim() != value {
                changed = true;
                out.push_str("fullscreen:");
                out.push_str(value);
                out.push_str(&line[body.len()..]);
                continue;
            }
        }
        out.push_str(line);
    }
    if !found {
        let end = if options.contains("\r\n") { "\r\n" } else { "\n" };
        if !out.is_empty() && !out.ends_with('\n') {
            out.push_str(end);
        }
        out.push_str("fullscreen:");
        out.push_str(value);
        out.push_str(end);
        changed = true;
    }
    changed.then_some(out)
}

/// Writes the saved fullscreen state into the profile's options.txt, when there is one (a game that has never started
/// writes its own first).
fn set_fullscreen_option(game_dir: &Path, on: bool) {
    let path = game_dir.join("options.txt");
    // A file that isn't UTF-8 is left as it is (rewriting it would change its other text).
    let Some(options) = std::fs::read(&path).ok().and_then(|bytes| String::from_utf8(bytes).ok()) else { return };
    if let Some(text) = with_fullscreen(&options, on) {
        let _ = std::fs::write(&path, text);
    }
}

/// For the self-test: the Minecraft windows on screen (class, maximized) and whether Flint is minimized or
/// hidden, as the launch left them.
pub fn report(app: &AppHandle) -> Value {
    #[cfg(windows)]
    let games: Vec<Value> = windows::game_windows_now().into_iter().map(|(class, zoomed)| serde_json::json!({ "class": class, "maximized": zoomed })).collect();
    #[cfg(not(windows))]
    let games: Vec<Value> = Vec::new();
    let window = app.get_webview_window("main");
    serde_json::json!({
        "gameWindows": games,
        "flintMinimized": window.as_ref().and_then(|w| w.is_minimized().ok()),
        "flintVisible": window.as_ref().and_then(|w| w.is_visible().ok()),
    })
}

#[cfg(windows)]
mod windows {
    use std::time::{Duration, Instant};
    use super::{clamp, write_saved, Mode, Place, Saved};
    use std::path::Path;
    use windows_sys::Win32::Foundation::{CloseHandle, HWND, LPARAM, POINT, RECT, WAIT_TIMEOUT};
    use windows_sys::Win32::Graphics::Gdi::{GetMonitorInfoW, MonitorFromPoint, MonitorFromRect, MonitorFromWindow, HMONITOR, MONITORINFO, MONITOR_DEFAULTTONEAREST, MONITOR_DEFAULTTOPRIMARY};
    use windows_sys::Win32::System::Threading::{OpenProcess, WaitForSingleObject, PROCESS_SYNCHRONIZE};
    use windows_sys::Win32::UI::HiDpi::{AdjustWindowRectExForDpi, GetDpiForMonitor, SetThreadDpiAwarenessContext, DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2, MDT_EFFECTIVE_DPI};
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        AdjustWindowRectEx, EnumWindows, GetClassNameW, GetWindow, GetWindowLongW, GetWindowPlacement, GetWindowRect, GetWindowThreadProcessId, IsIconic, IsWindowVisible, IsZoomed, SetWindowPos, ShowWindow, GWL_EXSTYLE,
        GWL_STYLE, GW_OWNER, SWP_NOACTIVATE, SWP_NOZORDER, SW_MAXIMIZE, SW_RESTORE, WINDOWPLACEMENT, WS_CAPTION, WS_EX_TOOLWINDOW, WS_OVERLAPPEDWINDOW,
    };

    /// The window classes Minecraft's own window has: GLFW (1.21.x, 26.1, 26.2), SDL3 (26.3 and later) and
    /// LWJGL 2 (1.8.9). A loader's error dialog (Swing) or any other window the process opens is never
    /// taken for the game.
    const GAME_CLASSES: &[&str] = &["GLFW30", "SDL_app", "LWJGL"];

    struct Search {
        pid: u32,
        found: HWND,
    }

    fn class_of(hwnd: HWND) -> String {
        let mut buffer = [0u16; 64];
        // SAFETY: the buffer's length is passed with it.
        let len = unsafe { GetClassNameW(hwnd, buffer.as_mut_ptr(), buffer.len() as i32) };
        String::from_utf16_lossy(&buffer[..len.max(0) as usize])
    }

    unsafe extern "system" fn visit(hwnd: HWND, data: LPARAM) -> i32 {
        // SAFETY: `data` is the `Search` handed to EnumWindows below, alive for the whole call.
        let search = unsafe { &mut *(data as *mut Search) };
        let mut pid = 0u32;
        unsafe { GetWindowThreadProcessId(hwnd, &mut pid) };
        if pid != search.pid || unsafe { IsWindowVisible(hwnd) } == 0 || !unsafe { GetWindow(hwnd, GW_OWNER) }.is_null() {
            return 1;
        }
        if unsafe { GetWindowLongW(hwnd, GWL_EXSTYLE) } as u32 & WS_EX_TOOLWINDOW != 0 {
            return 1;
        }
        let mut rect: RECT = unsafe { std::mem::zeroed() };
        let sized = unsafe { GetWindowRect(hwnd, &mut rect) } != 0 && rect.right > rect.left && rect.bottom > rect.top;
        if sized && GAME_CLASSES.contains(&class_of(hwnd).as_str()) {
            search.found = hwnd;
            return 0;
        }
        1
    }

    /// The game's top-level window, once it is visible.
    pub fn game_window(pid: u32) -> Option<HWND> {
        let mut search = Search { pid, found: std::ptr::null_mut() };
        // SAFETY: `visit` only reads `search` through the pointer while EnumWindows runs.
        unsafe { EnumWindows(Some(visit), &mut search as *mut Search as LPARAM) };
        (!search.found.is_null()).then_some(search.found)
    }

    unsafe extern "system" fn collect(hwnd: HWND, data: LPARAM) -> i32 {
        // SAFETY: `data` is the list handed to EnumWindows in `game_windows_now`, alive for the whole call.
        let list = unsafe { &mut *(data as *mut Vec<(String, bool)>) };
        let class = class_of(hwnd);
        if unsafe { IsWindowVisible(hwnd) } != 0 && GAME_CLASSES.contains(&class.as_str()) {
            list.push((class, unsafe { IsZoomed(hwnd) } != 0));
        }
        1
    }

    /// Every Minecraft window on screen now, by class, and whether it is maximized (for the self-test).
    pub fn game_windows_now() -> Vec<(String, bool)> {
        let mut list: Vec<(String, bool)> = Vec::new();
        // SAFETY: `collect` only touches `list` while EnumWindows runs.
        unsafe { EnumWindows(Some(collect), &mut list as *mut Vec<(String, bool)> as LPARAM) };
        list
    }

    /// The game's process, to tell whether it still runs.
    pub struct Process(windows_sys::Win32::Foundation::HANDLE);

    // SAFETY: a process handle may be waited on from any thread.
    unsafe impl Send for Process {}

    impl Process {
        pub fn open(pid: u32) -> Process {
            // SAFETY: the handle is checked before use and closed on drop.
            Process(unsafe { OpenProcess(PROCESS_SYNCHRONIZE, 0, pid) })
        }

        /// Whether the process still runs (a handle that couldn't be opened counts as running: the window decides then).
        pub fn running(&self) -> bool {
            // SAFETY: an open handle, only waited on.
            self.0.is_null() || unsafe { WaitForSingleObject(self.0, 0) } == WAIT_TIMEOUT
        }
    }

    impl Drop for Process {
        fn drop(&mut self) {
            if !self.0.is_null() {
                // SAFETY: opened in `open`, closed once.
                unsafe { CloseHandle(self.0) };
            }
        }
    }

    /// Brings the game's window to the front, only while one of Flint's own windows is in front (never over another app
    /// the player went to meanwhile).
    pub fn to_front_from_flint(hwnd: HWND) {
        use windows_sys::Win32::System::Threading::GetCurrentProcessId;
        use windows_sys::Win32::UI::WindowsAndMessaging::{GetForegroundWindow, SetForegroundWindow};
        // SAFETY: plain window queries; a handle that has since closed fails harmlessly.
        unsafe {
            let front = GetForegroundWindow();
            if front.is_null() || front == hwnd {
                return;
            }
            let mut pid = 0u32;
            GetWindowThreadProcessId(front, &mut pid);
            if pid == GetCurrentProcessId() {
                SetForegroundWindow(hwnd);
            }
        }
    }

    /// Waits until the game's window has been on screen for `SHOWN_SETTLE` (see `super::watch`), while the game runs:
    /// every 50 ms for the first half minute (a window list costs well under a millisecond, so the game is placed within
    /// a few frames of showing), then every quarter second. `None`: the game ended, or never showed a window.
    pub fn wait_until_shown(pid: u32, game: &Process) -> Option<HWND> {
        let start = Instant::now();
        let mut shown_since: Option<Instant> = None;
        loop {
            let found = game_window(pid);
            match found {
                Some(_) => {
                    shown_since.get_or_insert_with(Instant::now);
                }
                None => shown_since = None,
            }
            match super::watch(shown_since.map(|since| since.elapsed()), game.running(), start.elapsed()) {
                super::Watch::StepAside => return found,
                super::Watch::GiveUp => return None,
                super::Watch::Wait => {}
            }
            std::thread::sleep(Duration::from_millis(if start.elapsed() < Duration::from_secs(30) { 50 } else { 250 }));
        }
    }

    fn rect_of(hwnd: HWND) -> Option<RECT> {
        let mut rect: RECT = unsafe { std::mem::zeroed() };
        // SAFETY: a handle that has since closed fails harmlessly.
        (unsafe { GetWindowRect(hwnd, &mut rect) } != 0).then_some(rect)
    }

    /// The work area of the monitor a rectangle is on (the nearest one when none is there any more).
    fn work_near(rect: &RECT) -> Option<RECT> {
        let mut info: MONITORINFO = unsafe { std::mem::zeroed() };
        info.cbSize = std::mem::size_of::<MONITORINFO>() as u32;
        // SAFETY: the struct is sized as the call is told.
        let monitor = unsafe { MonitorFromRect(rect, MONITOR_DEFAULTTONEAREST) };
        (unsafe { GetMonitorInfoW(monitor, &mut info) } != 0).then_some(info.rcWork)
    }

    /// The whole area of the monitor a window is on.
    fn monitor_of(hwnd: HWND) -> Option<RECT> {
        let mut info: MONITORINFO = unsafe { std::mem::zeroed() };
        info.cbSize = std::mem::size_of::<MONITORINFO>() as u32;
        // SAFETY: as above.
        let monitor = unsafe { MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST) };
        (unsafe { GetMonitorInfoW(monitor, &mut info) } != 0).then_some(info.rcMonitor)
    }

    /// Whether the game's window is fullscreen (exclusive, or Flint's borderless window, which can be a pixel wider): no
    /// title bar, covering its whole monitor. 1.8.9 with Pylon (SDL) goes fullscreen as a maximized window without its
    /// title bar: fullscreen too.
    fn fullscreen_now(hwnd: HWND) -> bool {
        // SAFETY: as above.
        let captioned = unsafe { GetWindowLongW(hwnd, GWL_STYLE) } as u32 & WS_CAPTION == WS_CAPTION;
        if captioned {
            return false;
        }
        // SAFETY: as above.
        if unsafe { IsZoomed(hwnd) } != 0 {
            return true;
        }
        let Some(rect) = rect_of(hwnd) else { return false };
        monitor_of(hwnd).is_some_and(|m| rect.left <= m.left && rect.top <= m.top && rect.right >= m.right && rect.bottom >= m.bottom)
    }

    /// A rectangle (x, y, width, height) kept on the work area of the monitor it is on, or the nearest one.
    fn on_a_monitor((x, y, w, h): (i32, i32, i32, i32)) -> (i32, i32, i32, i32) {
        match work_near(&RECT { left: x, top: y, right: x + w, bottom: y + h }) {
            Some(work) => clamp(x, y, w, h, (work.left, work.top, work.right, work.bottom)),
            None => (x, y, w, h),
        }
    }

    /// This thread counts in physical pixels (per-monitor aware), as the game's window does, whatever the process default:
    /// a DPI-virtualized thread would read and place a 150% laptop's game window at two thirds of its real size and place.
    pub fn physical_pixels() {
        // SAFETY: a setting of the calling thread only.
        unsafe { SetThreadDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2) };
    }

    /// See `super::opening_size`: the outer rectangle less a normal window's frame at the DPI of the monitor it opens on (a
    /// 150% monitor's title bar and borders are half again a 100% one's; the plain frame size is the sign-in monitor's, wrong
    /// for a window on another monitor with its own scaling). Physical pixels, as the game's window (GLFW, SDL3) counts them.
    pub fn opening_size(place: Place) -> Option<(i32, i32)> {
        // SAFETY: a setting of this thread only, put back before returning.
        let before = unsafe { SetThreadDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2) };
        let size = opening_size_physical(place);
        if !before.is_null() {
            // SAFETY: as above.
            unsafe { SetThreadDpiAwarenessContext(before) };
        }
        size
    }

    /// A normal window's frame (title bar and borders: extra width, extra height) at the DPI of `monitor`.
    fn frame_size(monitor: HMONITOR) -> (i32, i32) {
        let (mut dpi_x, mut dpi_y) = (0u32, 0u32);
        // SAFETY: the DPI out-parameters are plain integers.
        let dpi = if unsafe { GetDpiForMonitor(monitor, MDT_EFFECTIVE_DPI, &mut dpi_x, &mut dpi_y) } == 0 { dpi_y } else { 0 };
        let mut frame = RECT { left: 0, top: 0, right: 0, bottom: 0 };
        // SAFETY: a plain rectangle in, the same out.
        if dpi == 0 || unsafe { AdjustWindowRectExForDpi(&mut frame, WS_OVERLAPPEDWINDOW, 0, 0, dpi) } == 0 {
            frame = RECT { left: 0, top: 0, right: 0, bottom: 0 };
            // SAFETY: as above.
            unsafe { AdjustWindowRectEx(&mut frame, WS_OVERLAPPEDWINDOW, 0, 0) };
        }
        (frame.right - frame.left, frame.bottom - frame.top)
    }

    /// The outer rectangle of a window whose inner size is `w` x `h`, centered on the work area of the monitor nearest
    /// `at` and never larger than it (a 4K size on a 1080p laptop opens as large as fits).
    fn sized_rect(w: i32, h: i32, at: (i32, i32)) -> Option<(i32, i32, i32, i32)> {
        let mut info: MONITORINFO = unsafe { std::mem::zeroed() };
        info.cbSize = std::mem::size_of::<MONITORINFO>() as u32;
        // SAFETY: the struct is sized as the call is told.
        let monitor = unsafe { MonitorFromPoint(POINT { x: at.0, y: at.1 }, MONITOR_DEFAULTTONEAREST) };
        if unsafe { GetMonitorInfoW(monitor, &mut info) } == 0 {
            return None;
        }
        let work = info.rcWork;
        let (fw, fh) = frame_size(monitor);
        let (ww, wh) = (work.right - work.left, work.bottom - work.top);
        let (ow, oh) = ((w + fw).min(ww), (h + fh).min(wh));
        Some((work.left + (ww - ow) / 2, work.top + (wh - oh) / 2, ow, oh))
    }

    fn opening_size_physical(place: Place) -> Option<(i32, i32)> {
        let (x, y, w, h) = match place {
            Place::Leave | Place::Fullscreen { normal: None } => return None,
            Place::Sized { w, h, at, .. } => sized_rect(w, h, at)?,
            Place::Maximize { normal: Some(rect) } | Place::Fullscreen { normal: Some(rect) } => on_a_monitor(rect),
            Place::Window { x, y, w, h } => on_a_monitor((x, y, w, h)),
            Place::Maximize { normal: None } => {
                let mut info: MONITORINFO = unsafe { std::mem::zeroed() };
                info.cbSize = std::mem::size_of::<MONITORINFO>() as u32;
                // SAFETY: the struct is sized as the call is told.
                let monitor = unsafe { MonitorFromPoint(POINT { x: 0, y: 0 }, MONITOR_DEFAULTTOPRIMARY) };
                if unsafe { GetMonitorInfoW(monitor, &mut info) } == 0 {
                    return None;
                }
                let work = info.rcWork;
                (work.left, work.top, work.right - work.left, work.bottom - work.top)
            }
        };
        // SAFETY: a plain rectangle in.
        let monitor = unsafe { MonitorFromRect(&RECT { left: x, top: y, right: x + w, bottom: y + h }, MONITOR_DEFAULTTONEAREST) };
        let (fw, fh) = frame_size(monitor);
        Some(((w - fw).max(super::MIN_W), (h - fh).max(super::MIN_H)))
    }

    fn set_rect(hwnd: HWND, (x, y, w, h): (i32, i32, i32, i32)) {
        // SAFETY: a handle that has since closed fails harmlessly.
        unsafe { SetWindowPos(hwnd, std::ptr::null_mut(), x, y, w, h, SWP_NOZORDER | SWP_NOACTIVATE) };
    }

    /// Places the game's window as `place` says, calling `placed` right after the first placement (or at once when there is
    /// nothing to place). Minecraft sizes its window once more while it starts on some versions, so the placement is then
    /// checked until it holds (unless the player minimized it meanwhile).
    pub fn place(hwnd: HWND, place: Place, placed: impl FnOnce()) {
        let (target, maximize) = match place {
            Place::Leave | Place::Fullscreen { .. } | Place::Sized { fullscreen: true, .. } => return placed(),
            Place::Maximize { normal } => (normal.map(on_a_monitor), true),
            Place::Window { x, y, w, h } => (Some(on_a_monitor((x, y, w, h))), false),
            Place::Sized { w, h, at, .. } => match sized_rect(w, h, at) {
                Some(rect) => (Some(rect), false),
                None => return placed(),
            },
        };
        let apply = || {
            // The windowed rectangle first, so a maximized window is on that monitor and restores to that size.
            if let Some(rect) = target {
                set_rect(hwnd, rect);
            }
            if maximize {
                // SAFETY: as above.
                unsafe { ShowWindow(hwnd, SW_MAXIMIZE) };
            }
        };
        // Applied until it holds for HOLD (a game still starting can size its window again after it showed, and one whose
        // thread is busy loading takes the change only once it reads its messages: a fixed few seconds left a slow start
        // at Minecraft's own small size), at most RETRIES times and never past LIMIT (a window the game keeps at another
        // size is left to it).
        const HOLD: Duration = Duration::from_secs(3);
        const LIMIT: Duration = Duration::from_secs(60);
        const RETRIES: u32 = 8;
        let start = Instant::now();
        let mut held_since: Option<Instant> = None;
        let mut retries = 0;
        apply();
        placed();
        while start.elapsed() < LIMIT {
            std::thread::sleep(Duration::from_millis(250));
            // SAFETY: as above.
            if unsafe { IsWindowVisible(hwnd) } == 0 || unsafe { IsIconic(hwnd) } != 0 {
                return;
            }
            // The player made it fullscreen meanwhile (F11, or Video Settings' Fullscreen Resolution): it is Minecraft's
            // now, never sized or maximized again (that would pull an exclusive window off its mode).
            if fullscreen_now(hwnd) {
                return;
            }
            let zoomed = unsafe { IsZoomed(hwnd) } != 0;
            // A couple of pixels' rounding (DPI) counts as there.
            let near = |r: RECT| target.is_none_or(|(x, y, w, h)| (r.left - x).abs() <= 2 && (r.top - y).abs() <= 2 && (r.right - r.left - w).abs() <= 2 && (r.bottom - r.top - h).abs() <= 2);
            let there = if maximize { zoomed } else { !zoomed && rect_of(hwnd).is_some_and(near) };
            if there {
                if held_since.get_or_insert_with(Instant::now).elapsed() >= HOLD {
                    return;
                }
                continue;
            }
            held_since = None;
            if retries == RETRIES {
                return;
            }
            retries += 1;
            if !maximize && zoomed {
                // SAFETY: as above.
                unsafe { ShowWindow(hwnd, SW_RESTORE) };
            }
            apply();
        }
    }

    /// How the game's window is now; `None` while it is hidden or minimized (the state before that is the one kept).
    /// `last_normal`: its windowed rectangle as last seen, for a maximized or fullscreen window.
    fn state_of(hwnd: HWND, last_normal: Option<(i32, i32, i32, i32)>) -> Option<Saved> {
        // SAFETY: as above.
        if unsafe { IsWindowVisible(hwnd) } == 0 || unsafe { IsIconic(hwnd) } != 0 {
            return None;
        }
        let rect = rect_of(hwnd)?;
        let (x, y, w, h) = (rect.left, rect.top, rect.right - rect.left, rect.bottom - rect.top);
        if w <= 0 || h <= 0 {
            return None;
        }
        let with_normal = |mode: Mode| {
            // Never seen windowed: the rectangle Windows keeps for a restore (in workspace coordinates, the screen's unless
            // the taskbar is on the left or top; kept on a monitor when placed).
            let (x, y, w, h) = last_normal.unwrap_or_else(|| {
                let mut placement: WINDOWPLACEMENT = unsafe { std::mem::zeroed() };
                placement.length = std::mem::size_of::<WINDOWPLACEMENT>() as u32;
                // SAFETY: the struct is sized as the call is told.
                unsafe { GetWindowPlacement(hwnd, &mut placement) };
                let r = placement.rcNormalPosition;
                (r.left, r.top, r.right - r.left, r.bottom - r.top)
            });
            Saved { mode, x, y, w, h }
        };
        // Fullscreen (exclusive, or Flint's borderless window, which can be a pixel wider): no title bar, covering its whole
        // monitor. Before maximized: a window maximized when it went fullscreen still says it is.
        if fullscreen_now(hwnd) {
            return Some(with_normal(Mode::Fullscreen));
        }
        // SAFETY: as above.
        let zoomed = unsafe { IsZoomed(hwnd) } != 0;
        if zoomed {
            return Some(with_normal(Mode::Maximized));
        }
        Some(Saved { mode: Mode::Normal, x, y, w, h })
    }

    /// Notes where the game's window is until the game ends: a change once it has held for a second (a drag or a resize is
    /// one change), and the last one as the game closes. The window is found again each time (1.8.9 makes a new one when it
    /// goes fullscreen).
    pub fn keep_noting(pid: u32, game_dir: &Path) {
        // SAFETY: the handle is checked, only waited on, and closed below.
        let process = unsafe { OpenProcess(PROCESS_SYNCHRONIZE, 0, pid) };
        if process.is_null() {
            return;
        }
        let mut written: Option<Saved> = super::read_saved(game_dir);
        let mut pending: Option<(Saved, Instant)> = None;
        // The windowed rectangle the launch placed (or kept for a maximized or fullscreen window): a game that opened
        // maximized and then went fullscreen (1.8.9 makes a new window then, which Windows knows no restore size for)
        // still goes back to it.
        let mut last_normal: Option<(i32, i32, i32, i32)> = written.filter(|s| s.w >= super::MIN_W && s.h >= super::MIN_H).map(|s| (s.x, s.y, s.w, s.h));
        loop {
            // SAFETY: as above; a quarter second between looks, and at once when the game ends.
            let ended = unsafe { WaitForSingleObject(process, 250) } != WAIT_TIMEOUT;
            if !ended {
                if let Some(now) = game_window(pid).and_then(|hwnd| state_of(hwnd, last_normal)) {
                    if now.mode == Mode::Normal {
                        last_normal = Some((now.x, now.y, now.w, now.h));
                    }
                    if Some(now) == written {
                        pending = None;
                    } else if pending.is_none_or(|(p, _)| p != now) {
                        pending = Some((now, Instant::now()));
                    }
                }
            }
            if let Some((state, since)) = pending {
                // As the game ends, a change younger than 0.4 s is the window going away, not the player's.
                let held = since.elapsed();
                if held >= Duration::from_secs(1) || (ended && held >= Duration::from_millis(400)) {
                    write_saved(game_dir, &state);
                    written = Some(state);
                    pending = None;
                }
            }
            if ended {
                break;
            }
        }
        // SAFETY: opened above.
        unsafe { CloseHandle(process) };
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn an_ended_game_stops_the_re_asks_and_brings_flint_back() {
        // Ended wins over everything: Flint is never minimized again over a crash message.
        assert_eq!(reask(true, false, true), Reask::BringBack);
        assert_eq!(reask(true, true, true), Reask::BringBack);
        assert_eq!(reask(true, false, false), Reask::BringBack);
        // Running: asked again while it doesn't hold and tries are left; done once it holds or the tries are used up.
        assert_eq!(reask(false, false, true), Reask::AskAgain);
        assert_eq!(reask(false, true, true), Reask::Done);
        assert_eq!(reask(false, false, false), Reask::Done);
    }

    #[test]
    fn minecraft_s_own_fullscreen_wins_over_maximized() {
        assert!(wants_fullscreen(b"version:4671\nfullscreen:true\n"));
        assert!(wants_fullscreen(b"invertYMouse:false\r\nfullscreen:true\r\n"), "1.8.9 writes CRLF on Windows");
        assert!(!wants_fullscreen(b"version:5023\nfullscreen:false\n"));
        assert!(!wants_fullscreen(b"exclusiveFullscreen:true\n"), "another key");
        assert!(!wants_fullscreen(b""), "a profile that hasn't been played");

        let dir = TestDir::new();
        assert!(should_maximize(&json!({}), &dir.0), "on unless turned off");
        assert!(!should_maximize(&json!({ "gameMaximized": false }), &dir.0));
        std::fs::write(dir.0.join("options.txt"), "fullscreen:true\n").unwrap();
        assert!(!should_maximize(&json!({}), &dir.0));
    }

    #[test]
    fn the_game_opens_as_it_closed() {
        let saved = |mode, w, h| Some(Saved { mode, x: 100, y: 50, w, h });
        assert_eq!(plan(None, true), Place::Maximize { normal: None }, "never played: maximized");
        assert_eq!(plan(None, false), Place::Leave, "never played, maximized turned off");
        assert_eq!(plan(saved(Mode::Normal, 1600, 900), true), Place::Window { x: 100, y: 50, w: 1600, h: 900 });
        assert_eq!(plan(saved(Mode::Normal, 1600, 900), false), Place::Window { x: 100, y: 50, w: 1600, h: 900 });
        assert_eq!(plan(saved(Mode::Maximized, 1600, 900), true), Place::Maximize { normal: Some((100, 50, 1600, 900)) });
        assert_eq!(plan(saved(Mode::Maximized, 0, 0), true), Place::Maximize { normal: None });
        assert_eq!(plan(saved(Mode::Fullscreen, 1600, 900), true), Place::Fullscreen { normal: Some((100, 50, 1600, 900)) }, "Minecraft opens fullscreen itself");
        assert_eq!(plan(saved(Mode::Normal, 10, 10), true), Place::Maximize { normal: None }, "a broken record");

        let dir = TestDir::new();
        assert_eq!(read_saved(&dir.0), None);
        let state = Saved { mode: Mode::Maximized, x: -1900, y: 20, w: 1280, h: 720 };
        write_saved(&dir.0, &state);
        assert_eq!(read_saved(&dir.0), Some(state));
        std::fs::write(dir.0.join(STATE_FILE), "{ nonsense").unwrap();
        assert_eq!(read_saved(&dir.0), None, "an unreadable file is ignored");
    }

    #[test]
    fn a_named_window_size_wins_over_the_saved_one() {
        assert_eq!(window_size(&json!({})), None, "Automatic by default");
        assert_eq!(window_size(&json!({ "gameWindowSize": "auto" })), None);
        for (text, size) in [("1280x720", (1280, 720)), ("1366x768", (1366, 768)), ("1600x900", (1600, 900)), ("1920x1080", (1920, 1080)), ("2560x1440", (2560, 1440)), ("3840x2160", (3840, 2160))] {
            assert_eq!(window_size(&json!({ "gameWindowSize": text })), Some(size), "{text}");
        }
        for bad in ["100x100", "99999x1080", "1920*1080", "x1080", "1920x", "-1920x1080", ""] {
            assert_eq!(window_size(&json!({ "gameWindowSize": bad })), None, "{bad}");
        }
        assert_eq!(window_size(&json!({ "gameWindowSize": 1920 })), None, "not text");

        let saved = |mode| Some(Saved { mode, x: -1920, y: 0, w: 1600, h: 900 });
        assert_eq!(sized(None, (1920, 1080), false), Place::Sized { w: 1920, h: 1080, at: (0, 0), fullscreen: false }, "never played: the primary monitor");
        assert_eq!(sized(saved(Mode::Maximized), (1280, 720), false), Place::Sized { w: 1280, h: 720, at: (-1120, 450), fullscreen: false }, "the monitor it was last on, not maximized");
        assert_eq!(sized(saved(Mode::Fullscreen), (1280, 720), true), Place::Sized { w: 1280, h: 720, at: (-1120, 450), fullscreen: true }, "Minecraft's fullscreen wins");
        assert_eq!(sized(Some(Saved { mode: Mode::Normal, x: 5000, y: 5000, w: 10, h: 10 }), (1280, 720), false), Place::Sized { w: 1280, h: 720, at: (0, 0), fullscreen: false }, "a broken record");
    }

    #[test]
    fn a_saved_window_stays_on_a_monitor() {
        let work = (0, 0, 1920, 1040);
        assert_eq!(clamp(100, 50, 1600, 900, work), (100, 50, 1600, 900), "fits: unchanged");
        assert_eq!(clamp(1800, 900, 1600, 900, work), (320, 140, 1600, 900), "moved back on");
        assert_eq!(clamp(-3000, -500, 1600, 900, work), (0, 0, 1600, 900), "a monitor that's gone");
        assert_eq!(clamp(0, 0, 2560, 1440, work), (0, 0, 1920, 1040), "never larger than the screen");
        assert_eq!(clamp(-1700, 10, 1000, 700, (-1920, 0, 0, 1080)), (-1700, 10, 1000, 700), "a left monitor");
    }

    #[test]
    fn options_txt_gets_the_saved_fullscreen() {
        assert_eq!(with_fullscreen("version:4671\nfullscreen:false\nguiScale:2\n", true).as_deref(), Some("version:4671\nfullscreen:true\nguiScale:2\n"));
        assert_eq!(with_fullscreen("invertYMouse:false\r\nfullscreen:true\r\n", false).as_deref(), Some("invertYMouse:false\r\nfullscreen:false\r\n"), "1.8.9 CRLF kept");
        assert_eq!(with_fullscreen("fullscreen:true\n", true), None, "already so: untouched");
        assert_eq!(with_fullscreen("version:4671\n", true).as_deref(), Some("version:4671\nfullscreen:true\n"), "added");
        assert_eq!(with_fullscreen("exclusiveFullscreen:true\nfullscreen:false\n", false), None, "another key left");
        // Every other byte stays: mixed endings, no final newline, odd spacing, non-ASCII text.
        let odd = "lastServer:caf\u{e9}.example\r\nfullscreen:false\nkey_key.jump:key.keyboard.space  \r\nresourcePacks:[\"\u{1F525} pack\"]";
        assert_eq!(with_fullscreen(odd, true).unwrap(), odd.replace("fullscreen:false", "fullscreen:true"));
        assert_eq!(with_fullscreen("a:1\r\nb:2", true).as_deref(), Some("a:1\r\nb:2\r\nfullscreen:true\r\n"));

        let dir = TestDir::new();
        set_fullscreen_option(&dir.0, true);
        assert!(!dir.0.join("options.txt").exists(), "a game that never started writes its own");
        std::fs::write(dir.0.join("options.txt"), "fullscreen:false\n").unwrap();
        set_fullscreen_option(&dir.0, true);
        assert!(wants_fullscreen(&std::fs::read(dir.0.join("options.txt")).unwrap()));
    }

    /// The opening size is the client area of a real window on this machine's monitors: positive, never under the smallest
    /// window, and smaller than the outer rectangle by a frame (any scaling; mixed-DPI monitors take each one's own frame).
    #[cfg(windows)]
    #[test]
    fn the_opening_size_is_a_real_client_area() {
        let (w, h) = opening_size(Place::Maximize { normal: None }).expect("a primary monitor");
        assert!(w >= MIN_W && h >= MIN_H, "{w}x{h}");
        let (w, h) = opening_size(Place::Window { x: 100, y: 100, w: 1280, h: 760 }).unwrap();
        assert!(w < 1280 && h < 760 && w >= 1280 - 120 && h >= 760 - 160, "a frame's worth less: {w}x{h}");
        assert_eq!(opening_size(Place::Leave), None);
        assert_eq!(opening_size(Place::Fullscreen { normal: None }), None);
        let (w, h) = opening_size(Place::Sized { w: 1280, h: 720, at: (0, 0), fullscreen: false }).unwrap();
        assert!((MIN_W..=1280).contains(&w) && (MIN_H..=720).contains(&h), "the named inner size, or as much as fits: {w}x{h}");
        let (w, h) = opening_size(Place::Sized { w: 7680, h: 4320, at: (0, 0), fullscreen: true }).unwrap();
        assert!(w < 7680 && h < 4320, "never larger than the monitor: {w}x{h}");
    }

    #[test]
    fn flint_steps_aside_as_soon_as_the_game_shows() {
        let ms = Duration::from_millis;
        // Java started, no window yet: wait, however long the start takes (a cold start of a big profile is over a minute).
        assert_eq!(watch(None, true, ms(0)), Watch::Wait);
        assert_eq!(watch(None, true, Duration::from_secs(90)), Watch::Wait, "a slow start still gets Flint out of the way");
        // The window has just flashed up: not yet; once it has stayed a moment, at once (never after the placement checks).
        assert_eq!(watch(Some(ms(0)), true, ms(14_000)), Watch::Wait);
        assert_eq!(watch(Some(SHOWN_SETTLE - ms(1)), true, ms(14_000)), Watch::Wait);
        assert_eq!(watch(Some(SHOWN_SETTLE), true, ms(14_000)), Watch::StepAside);
        assert!(SHOWN_SETTLE < Duration::from_secs(1), "well under a second after the game shows");
        // A window that shows after the longest wait still counts; with none by then, Flint stays.
        assert_eq!(watch(Some(SHOWN_SETTLE), true, WINDOW_WAIT + ms(1)), Watch::StepAside);
        assert_eq!(watch(None, true, WINDOW_WAIT), Watch::GiveUp);
        // The game ended (a crash while loading): Flint stays where it is, over the crash message, window or not.
        assert_eq!(watch(None, false, ms(3_000)), Watch::GiveUp);
        assert_eq!(watch(Some(Duration::from_secs(2)), false, ms(3_000)), Watch::GiveUp);
    }

    #[test]
    fn stepping_aside_is_checked_until_it_holds() {
        assert!(aside_holds(OnStart::Minimize, true, true));
        assert!(aside_holds(OnStart::Minimize, false, false), "hidden is out of the way too");
        assert!(!aside_holds(OnStart::Minimize, false, true), "still on screen: asked again");
        assert!(aside_holds(OnStart::Tray, false, false));
        assert!(!aside_holds(OnStart::Tray, true, true), "the tray hides the window");
        assert!(aside_holds(OnStart::KeepOpen, false, true), "left open as Settings asks");
        const { assert!(ASIDE_TRIES >= 2, "a lost request is asked again") };
    }

    #[test]
    fn flint_minimizes_unless_told_otherwise() {
        assert_eq!(OnStart::from_settings(&json!({})), OnStart::Minimize);
        assert_eq!(OnStart::from_settings(&json!({ "minimizeOnLaunch": false })), OnStart::Minimize, "the old switch is retired");
        assert_eq!(OnStart::from_settings(&json!({ "gameStartBehavior": "keep" })), OnStart::KeepOpen);
        assert_eq!(OnStart::from_settings(&json!({ "gameStartBehavior": "tray" })), if tray_supported() { OnStart::Tray } else { OnStart::Minimize });
        assert_eq!(OnStart::from_settings(&json!({ "gameStartBehavior": "nonsense" })), OnStart::Minimize);
    }
}
