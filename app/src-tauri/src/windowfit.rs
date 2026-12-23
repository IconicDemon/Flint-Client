//! The main window looks the same on every screen. Flint's interface is laid out for a 1440 × 900 window (in logical
//! pixels); a bigger window zooms the whole interface up evenly, by the smaller of its width and height ratios, so a
//! maximized window on a 1920 × 1080 monitor and on a 2560 × 1440 one at 125% shows the same layout, only larger and
//! sharper. A window at or below the design size isn't zoomed out: the pages already fit down to the minimum size.
//! Extra width beyond that (a wide or ultrawide screen) is spread evenly on both sides of the pages (CSS
//! `--page-max`), never left as a gap on the right.
//!
//! On start the window takes a size that fits its monitor (`default_size`) and is centred there, instead of one
//! fixed size that is large on a laptop and small on a big monitor. It is shown only after that, so it never jumps.

use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use tauri::{LogicalSize, WebviewWindow, WindowEvent};

const DESIGN_WIDTH: f64 = 1440.0;
const DESIGN_HEIGHT: f64 = 900.0;
/// 940 wide, so the window snaps to half of a 1920 × 1080 screen (960 × 1080, owner 12-20): every page reflows there.
const MIN_WIDTH: f64 = 940.0;
/// A new window is never narrower than this by default; only a snap or a drag takes it down to `MIN_WIDTH`.
const MIN_DEFAULT_WIDTH: f64 = 1080.0;
/// 560 tall, so the window fits a 1366 × 768 laptop at 125% (about 1093 × 582 free) with room to spare.
const MIN_HEIGHT: f64 = 560.0;
/// A new window is never shorter than this by default (where the screen has the room).
const MIN_DEFAULT_HEIGHT: f64 = 660.0;
/// The share of the screen's free width a new window takes, at 16:10.
const SCREEN_SHARE: f64 = 0.78;
/// Its height stays within this share of the free height (room for the window's own edge and shadow).
const HEIGHT_SHARE: f64 = 0.9;
const RATIO: f64 = 16.0 / 10.0;
const MAX_ZOOM: f64 = 2.0;
/// Zoom moves in steps this big, so dragging a window's edge doesn't re-zoom the page on every pixel.
const ZOOM_STEP: f64 = 0.02;
/// How long the window must have stood still (no move, no scale change) before it is fitted to the screen it ended on.
/// Dragged from a 125% screen to a 100% one (the owner's 2560 × 1440 and portrait 1080 × 1920), the window gets its
/// scale change in the middle of the drag; fitting it right then (shrinking and re-centring it) fought the pointer and
/// pulled the window back, so it could hardly be moved to the second screen.
const SETTLE_MS: u64 = 400;

/// Whether a window that last moved `since_ms` ago may be fitted to its screen now: it has stood still for
/// `SETTLE_MS` and the pointer isn't holding it (`dragging`: the system's move or size loop, on Windows).
pub fn settled(since_ms: u64, dragging: bool) -> bool {
    since_ms >= SETTLE_MS && !dragging
}

/// Whether the window is being moved or resized by the pointer right now (Windows' move/size loop). Elsewhere the
/// window manager runs the drag and the stand-still time alone decides.
#[cfg(windows)]
fn in_move_loop(window: &WebviewWindow) -> bool {
    use windows_sys::Win32::UI::WindowsAndMessaging::{GetGUIThreadInfo, GetWindowThreadProcessId, GUITHREADINFO, GUI_INMOVESIZE};
    let Ok(hwnd) = window.hwnd() else { return false };
    // SAFETY: plain Win32 queries on our own window handle; the info struct is zeroed and sized as the call requires.
    unsafe {
        let thread = GetWindowThreadProcessId(hwnd.0 as _, std::ptr::null_mut());
        if thread == 0 {
            return false;
        }
        let mut info: GUITHREADINFO = std::mem::zeroed();
        info.cbSize = std::mem::size_of::<GUITHREADINFO>() as u32;
        GetGUIThreadInfo(thread, &mut info) != 0 && info.flags & GUI_INMOVESIZE != 0
    }
}

#[cfg(not(windows))]
fn in_move_loop(_window: &WebviewWindow) -> bool {
    false
}

/// Fitting the window to its screen after a move, put off until the window has settled there (`settled`).
struct Settle {
    epoch: std::time::Instant,
    last_ms: AtomicU64,
    shrink: AtomicBool,
    waiting: AtomicBool,
}

impl Settle {
    fn new() -> Self {
        Settle { epoch: std::time::Instant::now(), last_ms: AtomicU64::new(0), shrink: AtomicBool::new(false), waiting: AtomicBool::new(false) }
    }

    fn now_ms(&self) -> u64 {
        u64::try_from(self.epoch.elapsed().as_millis()).unwrap_or(u64::MAX)
    }

    /// The window moved, or its scale changed (`shrink`): fit it to its screen once it has settled there, from a short-lived
    /// watcher thread (one at a time). Never moves or resizes a window that is still being dragged.
    fn moved(self: &Arc<Self>, window: &WebviewWindow, last_min: &Arc<Mutex<(f64, f64)>>, shrink: bool) {
        self.last_ms.store(self.now_ms(), Ordering::SeqCst);
        if shrink {
            self.shrink.store(true, Ordering::SeqCst);
        }
        if self.waiting.swap(true, Ordering::SeqCst) {
            return;
        }
        let (settle, window, last_min) = (Arc::clone(self), window.clone(), Arc::clone(last_min));
        std::thread::spawn(move || loop {
            std::thread::sleep(std::time::Duration::from_millis(100));
            let since = settle.now_ms().saturating_sub(settle.last_ms.load(Ordering::SeqCst));
            if !settled(since, in_move_loop(&window)) {
                continue;
            }
            settle.waiting.store(false, Ordering::SeqCst);
            let shrink = settle.shrink.swap(false, Ordering::SeqCst);
            fit_monitor(&window, &last_min, shrink);
            return;
        });
    }
}

/// A new window's size (logical pixels) for a monitor whose free area (without the taskbar or Dock) is `work_width`
/// × `work_height` logical pixels: 78% of the width at 16:10, at most 90% of the height, never below Flint's minimum
/// and never larger than the screen.
pub fn default_size(work_width: f64, work_height: f64) -> (f64, f64) {
    let mut width = (work_width * SCREEN_SHARE).max(MIN_DEFAULT_WIDTH);
    let mut height = width / RATIO;
    let tallest = (work_height * HEIGHT_SHARE).max(MIN_DEFAULT_HEIGHT);
    if height > tallest {
        height = tallest;
        width = (height * RATIO).max(MIN_DEFAULT_WIDTH);
    }
    (width.min(work_width).round(), height.min(work_height).max(MIN_DEFAULT_HEIGHT.min(work_height)).round())
}

/// The smallest the window may be (logical pixels) on a monitor whose free area is `work_width` × `work_height`:
/// Flint's minimum, or the free area where that is smaller (a 1366 × 768 laptop at 125% has 1093 × 582 free; 1920 ×
/// 1080 at 175%, 1097 × 617; a projector or a lowered desktop resolution, less), so the window always fits its screen
/// and can be moved and resized there instead of running past the screen's edge.
pub fn min_size_for(work_width: f64, work_height: f64) -> (f64, f64) {
    let fit = |min: f64, free: f64| if free > 0.0 { min.min(free.floor()) } else { min };
    (fit(MIN_WIDTH, work_width), fit(MIN_HEIGHT, work_height))
}

/// Whether the window may be fitted to its screen now: only while it is shown as a window (`visible`, not `minimized`,
/// not `maximized`). The window system setting a minimum size sizes the window again, and sizing a maximized window
/// restores it (ShowWindow SW_RESTORE), which also brings it forward. A game in exclusive fullscreen at a mode below
/// Flint's minimum (1024 × 576, 800 × 600; 1280 × 720 still fits) shrinks the screen's free area under the launcher,
/// minimized or in the tray while the game runs: fitting it then pulled it in front of the game, which lost focus and
/// minimized itself (GLFW's auto-iconify), and the player saw a black screen. The minimum follows the screen once the
/// window is shown again (that resize runs this again).
pub fn may_fit(visible: bool, minimized: bool, maximized: bool) -> bool {
    visible && !minimized && !maximized
}

/// Keeps the window's minimum size within the free area of the monitor it is on now (`min_size_for`), and when the
/// window is larger than that area after its scale changed (`shrink`: the desktop's resolution or scale was lowered
/// while it was open, or it went to a smaller screen), fits it inside. A window being dragged is never moved.
fn fit_monitor(window: &WebviewWindow, last_min: &std::sync::Mutex<(f64, f64)>, shrink: bool) {
    if !may_fit(window.is_visible().unwrap_or(false), window.is_minimized().unwrap_or(false), window.is_maximized().unwrap_or(false)) {
        return;
    }
    let Some(monitor) = window.current_monitor().ok().flatten() else { return };
    let scale = monitor.scale_factor();
    if scale.is_nan() || scale <= 0.0 {
        return;
    }
    let work = monitor.work_area();
    let (free_w, free_h) = (work.size.width as f64 / scale, work.size.height as f64 / scale);
    let min = min_size_for(free_w, free_h);
    {
        let mut last = last_min.lock().unwrap_or_else(|e| e.into_inner());
        if *last != min && window.set_min_size(Some(LogicalSize::new(min.0, min.1))).is_ok() {
            *last = min;
        }
    }
    if !shrink || window.is_maximized().unwrap_or(false) || window.is_fullscreen().unwrap_or(false) || window.is_minimized().unwrap_or(false) {
        return;
    }
    if let Some((width, height)) = logical_size(window) {
        if width > free_w + 1.0 || height > free_h + 1.0 {
            let (width, height) = (width.min(free_w), height.min(free_h));
            let _ = window.set_size(LogicalSize::new(width, height));
            centre(window, &monitor, width, height);
        }
    }
}

/// Where a `width` × `height` window goes to stand in the middle of a monitor's free area that starts at `work_x`,
/// `work_y` and is `work_width` × `work_height` (all logical pixels; points on macOS). A window larger than the area
/// starts at its top-left corner, never above or left of it (under the menu bar, or on the screen to its left).
#[cfg_attr(not(any(target_os = "macos", target_os = "linux")), allow(dead_code))]
pub fn centred_in(work_x: f64, work_y: f64, work_width: f64, work_height: f64, width: f64, height: f64) -> (f64, f64) {
    (
        (work_x + ((work_width - width) / 2.0).max(0.0)).round(),
        (work_y + ((work_height - height) / 2.0).max(0.0)).round(),
    )
}

/// Centres a `width` × `height` (logical) window in `monitor`'s free area. On macOS the position is set in points
/// from the screen's own visible frame (below the menu bar, beside the Dock), not through the hidden window's screen,
/// which a window that hasn't been shown yet may not have: that left the window at the top-left of a MacBook's screen.
/// On Linux the same: the system's centring reads a hidden GTK window's size as 0 × 0 and asks for the screen's middle
/// point, which the window manager then pushed back on screen flush with the bottom-right corner (under KDE's panel).
/// The position is a request on X11; on Wayland the compositor places windows itself and ignores it.
/// On Windows the system's own centring (which knows the window's frame and the monitor's scale) is used.
fn centre(window: &WebviewWindow, monitor: &tauri::Monitor, width: f64, height: f64) {
    #[cfg(any(target_os = "macos", target_os = "linux"))]
    {
        let scale = monitor.scale_factor();
        if scale.is_finite() && scale > 0.0 {
            let work = monitor.work_area();
            let (x, y) = centred_in(
                work.position.x as f64 / scale,
                work.position.y as f64 / scale,
                work.size.width as f64 / scale,
                work.size.height as f64 / scale,
                width,
                height,
            );
            let _ = window.set_position(tauri::LogicalPosition::new(x, y));
            return;
        }
    }
    let _ = (monitor, width, height);
    let _ = window.center();
}

/// The interface zoom for a window of `width` × `height` logical pixels: how many times larger than the design size
/// it is, by its tighter side, from 1 (the design size and smaller) to 2, in `ZOOM_STEP`s.
pub fn zoom_for(width: f64, height: f64) -> f64 {
    if !(width > 0.0 && height > 0.0) {
        return 1.0;
    }
    let raw = (width / DESIGN_WIDTH).min(height / DESIGN_HEIGHT).clamp(1.0, MAX_ZOOM);
    ((raw / ZOOM_STEP).floor() * ZOOM_STEP * 100.0).round() / 100.0
}

/// The window's size in logical pixels.
fn logical_size(window: &WebviewWindow) -> Option<(f64, f64)> {
    let scale = window.scale_factor().ok()?;
    let size = window.inner_size().ok()?;
    Some((size.width as f64 / scale, size.height as f64 / scale))
}

fn apply_zoom(window: &WebviewWindow, current: &std::sync::Mutex<f64>) {
    let Some((width, height)) = logical_size(window) else { return };
    let zoom = zoom_for(width, height);
    let mut last = current.lock().unwrap_or_else(|e| e.into_inner());
    if (zoom - *last).abs() >= ZOOM_STEP / 2.0 && window.set_zoom(zoom).is_ok() {
        *last = zoom;
    }
}

/// Sizes the main window for its monitor, centres and shows it, and keeps the interface's zoom in step with the
/// window's size from then on (resizing, maximizing, moving to a screen with another scale).
pub fn start(window: WebviewWindow, show: bool) {
    if let Some(monitor) = window.current_monitor().ok().flatten().or_else(|| window.primary_monitor().ok().flatten()) {
        let scale = monitor.scale_factor();
        let work = monitor.work_area();
        let (width, height) = default_size(work.size.width as f64 / scale, work.size.height as f64 / scale);
        let min = min_size_for(work.size.width as f64 / scale, work.size.height as f64 / scale);
        let _ = window.set_min_size(Some(LogicalSize::new(min.0, min.1)));
        let _ = window.set_size(LogicalSize::new(width, height));
        centre(&window, &monitor, width, height);
    }
    let current = Arc::new(Mutex::new(1.0));
    let last_min = Arc::new(Mutex::new((MIN_WIDTH, MIN_HEIGHT)));
    let settle = Arc::new(Settle::new());
    apply_zoom(&window, &current);
    let follower = window.clone();
    window.on_window_event(move |event| {
        if matches!(event, WindowEvent::Resized(_) | WindowEvent::ScaleFactorChanged { .. }) {
            apply_zoom(&follower, &current);
        }
        match event {
            // Moved to another screen or its scale changed: fitted once it has settled there, never mid-drag.
            WindowEvent::Moved(_) | WindowEvent::ScaleFactorChanged { .. } => {
                settle.moved(&follower, &last_min, matches!(event, WindowEvent::ScaleFactorChanged { .. }));
            }
            // Resized (by the player, or by Windows after a desktop resolution change): only the minimum size follows the
            // screen, which never moves the window.
            WindowEvent::Resized(_) if !in_move_loop(&follower) => fit_monitor(&follower, &last_min, false),
            _ => {}
        }
    });
    if show {
        let _ = window.show();
        let _ = window.set_focus();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_new_window_fits_its_monitor() {
        // 1920 × 1080 at 100%, taskbar 48 px: 78% of the width at 16:10, within the height.
        assert_eq!(default_size(1920.0, 1032.0), (1486.0, 929.0));
        // 2560 × 1440 at 125% (2048 × 1152 logical, taskbar 38 logical px): the same share of a larger screen.
        assert_eq!(default_size(2048.0, 1114.0), (1597.0, 998.0));
        // A small laptop (1366 × 728 free): Flint's minimum, which still fits.
        assert_eq!(default_size(1366.0, 728.0), (1080.0, 660.0));
        // A screen smaller than the minimum: the window never outgrows it.
        let (w, h) = default_size(1024.0, 600.0);
        assert!(w <= 1024.0 && h <= 600.0, "{w}×{h}");
    }

    #[test]
    fn a_new_window_stands_in_the_middle_of_its_screen() {
        // A 13-inch MacBook Air (1470 × 956 points; menu bar 37, Dock 70 below): the default window, centred in the
        // free area, below the menu bar.
        let (w, h) = default_size(1470.0, 849.0);
        let (x, y) = centred_in(0.0, 37.0, 1470.0, 849.0, w, h);
        assert_eq!((w, h), (1147.0, 717.0));
        assert_eq!((x, y), (162.0, 103.0));
        // A second screen to the left (negative origin) at 125%: still inside that screen.
        assert_eq!(centred_in(-2048.0, 0.0, 2048.0, 1114.0, 1597.0, 998.0), (-1823.0, 58.0));
        // A window larger than the area starts at its corner, never above the menu bar.
        assert_eq!(centred_in(0.0, 37.0, 1000.0, 600.0, 1080.0, 660.0), (0.0, 37.0));
    }

    #[test]
    fn the_minimum_size_never_outgrows_the_screen() {
        // A desktop monitor: Flint's own minimum.
        assert_eq!(min_size_for(1920.0, 1032.0), (MIN_WIDTH, MIN_HEIGHT));
        // 1366 × 768 at 125% (1093 × 582 free) and 1920 × 1080 at 175% (1097 × 590 free): Flint's minimum fits them.
        assert_eq!(min_size_for(1092.8, 582.4), (MIN_WIDTH, MIN_HEIGHT));
        assert_eq!(min_size_for(1097.1, 589.7), (MIN_WIDTH, MIN_HEIGHT));
        // A screen shorter still (a projector at 1024 × 600, taskbar 40): the height fits it.
        assert_eq!(min_size_for(1024.0, 540.0), (MIN_WIDTH, 540.0));
        // Half of a 1920 × 1080 screen (960 × 1032 free): the window snaps there.
        assert!(min_size_for(960.0, 1032.0).0 <= 960.0);
        // A lowered desktop resolution (900 × 600, taskbar 40): both sides fit.
        assert_eq!(min_size_for(900.0, 560.0), (900.0, 560.0));
        // No monitor information: Flint's minimum.
        assert_eq!(min_size_for(0.0, 0.0), (MIN_WIDTH, MIN_HEIGHT));
    }

    #[test]
    fn the_interface_zooms_with_the_window_by_its_tighter_side() {
        assert_eq!(zoom_for(1440.0, 900.0), 1.0);
        // Smaller than the design size: never zoomed out.
        assert_eq!(zoom_for(1080.0, 660.0), 1.0);
        // The 940 × 660 minimum and half of a 1920 × 1080 screen: laid out at their own size.
        assert_eq!(zoom_for(940.0, 660.0), 1.0);
        assert_eq!(zoom_for(960.0, 1080.0), 1.0);
        // Maximized on 1920 × 1080 (1920 × 1032 free) and on 2560 × 1440 at 125% (2048 × 1114 free): both lay out about
        // 900 logical pixels tall, so the same page shows the same way on both screens.
        let a = zoom_for(1920.0, 1032.0);
        let b = zoom_for(2048.0, 1114.0);
        assert!((1032.0 / a - 900.0).abs() < 20.0 && (1114.0 / b - 900.0).abs() < 20.0, "{a} {b}");
        // An ultrawide screen is limited by its height; a 4K screen at 100% stops at 2.
        assert_eq!(zoom_for(3440.0, 1392.0), zoom_for(2600.0, 1392.0));
        assert_eq!(zoom_for(3840.0, 2112.0), 2.0);
        // Steps, so a drag doesn't re-zoom on every pixel.
        assert_eq!(zoom_for(1500.0, 950.0), zoom_for(1501.0, 951.0));
        assert_eq!(zoom_for(0.0, 0.0), 1.0);
    }

    #[test]
    fn a_window_out_of_sight_is_never_fitted() {
        // Shown as a window: fitted (its minimum follows the screen).
        assert!(may_fit(true, false, false));
        // Minimized or in the tray while a game runs, or maximized: a game's low exclusive mode must not pull it forward.
        assert!(!may_fit(true, true, false));
        assert!(!may_fit(false, false, false));
        assert!(!may_fit(false, false, true));
        assert!(!may_fit(true, false, true));
    }

    #[test]
    fn a_window_is_fitted_to_its_screen_only_after_the_drag() {
        // Still held by the pointer: never, however long it has stood.
        assert!(!settled(10_000, true));
        // Just moved (a scale change in the middle of a drag between screens): not yet.
        assert!(!settled(0, false));
        assert!(!settled(SETTLE_MS - 1, false));
        // Let go and still for the settle time: fitted on the screen it ended on.
        assert!(settled(SETTLE_MS, false));
    }
}
