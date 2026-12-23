package com.flintclient.client.control.platform;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;

/**
 * Which fullscreen Minecraft's Fullscreen (F11, Video Settings) gets, on every line: Flint's Borderless fullscreen while the
 * resolution is the screen's own ("Current", or the desktop's own mode picked from the list), and real exclusive fullscreen
 * at the video mode the player picked otherwise, so the display really switches to it (its resolution and refresh rate), as
 * in vanilla Minecraft: a borderless window can't be another resolution than the screen, and drawing one there left the
 * picture stretched and the mouse off. Borderless fullscreen off: always exclusive. Pure logic; the lines' window code asks
 * it (26.3: FullscreenWindowMixin over SDL; 26.1, 26.2, 1.21.x and 1.19.x: FullscreenModeMixin over GLFW; 1.8.9 has no
 * Fullscreen Resolution, so its fullscreen is always the desktop's).
 */
public final class FullscreenMode {
	private static String lastLogged = "";

	private FullscreenMode() {
	}

	/** Flint's Borderless fullscreen switch (on by default). */
	public static boolean borderlessOn() {
		return ControlState.settings().gameBool(GameOptions.BORDERLESS_FULLSCREEN);
	}

	private static final String OS = System.getProperty("os.name", "");

	/** Whether this computer gets Flint's own borderless window ({@link #ownWindow(String)}). */
	public static boolean ownWindow() {
		return ownWindow(OS);
	}

	/**
	 * Whether Borderless fullscreen is Flint's own undecorated window over the monitor ({@code osName}: Java's os.name): only on
	 * Windows, where it is what keeps Alt+Tab instant and a capture (Discord, OBS) seeing every frame, and where the window can
	 * be placed and sized exactly. Elsewhere it is the window system's own fullscreen at the desktop's mode (no mode change):
	 * on Linux a window manager takes an undecorated screen-sized window for fullscreen itself (measured on GNOME: Mutter gave
	 * 1.0.7's window _NET_WM_STATE_FULLSCREEN and kept it at the screen's size when the game asked for its windowed size back,
	 * so F11 could never leave it), and Wayland lets no client place its window; macOS draws its menu bar and Dock over a plain
	 * window (there: {@link #fullscreenSpace}). The window system's fullscreen is left again by the same call that entered it.
	 */
	public static boolean ownWindow(String osName) {
		return osName.startsWith("Windows");
	}

	/**
	 * Whether the window system's fullscreen (not {@link #ownWindow}) minimises when the game loses focus, GLFW's auto-iconify:
	 * not on Linux, where the window manager lowers an unfocused fullscreen window as it would Flint's borderless one (Alt+Tab
	 * leaves the game where it is, as on Windows); on macOS yes, Minecraft's own behaviour, as GLFW keeps a fullscreen window
	 * above the menu bar there and only minimising takes it out of the way of the other apps.
	 */
	public static boolean minimiseOnFocusLoss(String osName) {
		return osName.startsWith("Mac") || osName.startsWith("Darwin");
	}

	public static boolean minimiseOnFocusLoss() {
		return minimiseOnFocusLoss(OS);
	}

	/**
	 * Whether Borderless fullscreen is the system's full-screen Space (the window's green button; what 26.3+ gets from SDL on its
	 * own): on macOS. GLFW's monitor fullscreen, Minecraft's own there, switches a Retina panel to a scaled non-Retina mode
	 * (measured on an M2: the 1470 × 956 Retina desktop became 1920 × 1200 while fullscreen) and needs minimising on Cmd+Tab; a
	 * Space keeps the screen's own resolution, shows the menu bar at the top edge, and Cmd+Tab, Mission Control and a second
	 * display work as for any app. An exclusive resolution the player picks stays GLFW's (MacFullscreen, the GLFW lines' window
	 * mixins).
	 */
	public static boolean fullscreenSpace(String osName) {
		return osName.startsWith("Mac") || osName.startsWith("Darwin");
	}

	public static boolean fullscreenSpace() {
		return fullscreenSpace(OS);
	}

	/**
	 * Whether the windowed place and size are asked for once more after leaving fullscreen, once the window manager has the window
	 * back as a window: on Linux. GLFW asks for them while the window manager still has the window fullscreen, and GNOME then
	 * puts the title bar back inside that size (measured, as vanilla does: 1280 × 720 at 320,180 came back 1280 × 683 at
	 * 320,217, one title bar less on each F11). Asked again after that, the window is the size and place Minecraft keeps.
	 */
	public static boolean askWindowedAgain(String osName) {
		return !osName.startsWith("Windows") && !osName.startsWith("Mac") && !osName.startsWith("Darwin");
	}

	public static boolean askWindowedAgain() {
		return askWindowedAgain(OS);
	}

	/**
	 * Whether a picked video mode ({@code chosen}: one was picked; else "Current") of {@code w} × {@code h} at {@code hz} is the
	 * screen's own, the desktop mode {@code desktopW} × {@code desktopH} at {@code desktopHz}.
	 */
	public static boolean screensOwn(boolean chosen, int w, int h, int hz, int desktopW, int desktopH, int desktopHz) {
		return !chosen || (w == desktopW && h == desktopH && hz == desktopHz);
	}

	/** Whether fullscreen is the borderless window: the switch on and the resolution the screen's own ({@link #screensOwn}). */
	public static boolean borderless(boolean switchOn, boolean chosen, int w, int h, int hz, int desktopW, int desktopH, int desktopHz) {
		return switchOn && screensOwn(chosen, w, h, hz, desktopW, desktopH, desktopHz);
	}

	/** What Minecraft's window is (or is to be): its own windowed or exclusive mode, or Flint's borderless window. */
	public enum Kind {
		WINDOWED, BORDERLESS, EXCLUSIVE
	}

	/**
	 * What Minecraft's fullscreen flag ({@code fullscreen}) and its Fullscreen Resolution make the window, with Flint's switch
	 * {@code switchOn}: windowed, the borderless window at the screen's own mode ({@link #borderless}), or exclusive.
	 */
	public static Kind kind(boolean fullscreen, boolean switchOn, boolean chosen, int w, int h, int hz, int desktopW, int desktopH, int desktopHz) {
		if (!fullscreen) {
			return Kind.WINDOWED;
		}
		return borderless(switchOn, chosen, w, h, hz, desktopW, desktopH, desktopHz) ? Kind.BORDERLESS : Kind.EXCLUSIVE;
	}

	/**
	 * Whether the fullscreen window must be made again after Flint's switch changed (through Minecraft's own
	 * changeFullscreenVideoMode, as when Video Settings closes): only while fullscreen, and only when what it would be now
	 * ({@code wanted}) differs from what it is ({@code applied}). Windowed, nothing happens: the next F11 makes the right one.
	 */
	public static boolean reapply(Kind applied, Kind wanted) {
		return applied != Kind.WINDOWED && wanted != Kind.WINDOWED && applied != wanted;
	}

	/** Where the screen's own (desktop) mode of a monitor is read from (GLFW reports the exclusive mode while one is on). */
	public enum DesktopSource {
		/** The window isn't on a monitor: GLFW's mode of the monitor is the desktop's. */
		LIVE,
		/** On a monitor already seen from a window: the mode kept from then. */
		KEPT,
		/** On a monitor never seen from a window (Minecraft started in fullscreen): Minecraft's own record of it, made before. */
		MINECRAFTS_RECORD
	}

	public static DesktopSource desktopSource(boolean onMonitor, boolean keptForThisMonitor) {
		if (!onMonitor) {
			return DesktopSource.LIVE;
		}
		return keptForThisMonitor ? DesktopSource.KEPT : DesktopSource.MINECRAFTS_RECORD;
	}

	/** What the GLFW lines' window mixins do next about a full-screen Space Flint asked for on macOS ({@link #spaceStep}). */
	public enum SpaceStep {
		/** Nothing yet: the Space's time isn't up, or the game is still in the background. */
		WAIT,
		/** Nothing more to do: the window is in the Space, or Minecraft is windowed again. */
		DONE,
		/** Not taken with the game in the background: asked again once the game is in front. */
		LATER,
		/** The game is in front now: the Space is asked for again. */
		ASK_AGAIN,
		/** Not taken with the game in front: Minecraft's own fullscreen for the rest of the session, so F11 never does nothing. */
		REFUSED
	}

	/**
	 * macOS: the next step for a full-screen Space Flint asked for. {@code later}: waiting for the game to come to the front;
	 * {@code timeUp}: the time the Space had is up (MacFullscreen.SPACE_WAIT_NANOS); {@code inSpace}: the window is in it;
	 * {@code fullscreen}: Minecraft's switch; {@code focused}: the game's window is the one in front; {@code askedAgain}: the
	 * Space was already asked for a second time. macOS takes a window into a Space only with its app in front: on the owner's M2
	 * with the screen locked, toggleFullScreen: did nothing (1.21.11) or was undone at once (26.2), so the Space is judged when
	 * its time is up, not when it first shows. Missed with the game in front, it is asked once more (a request sent while the
	 * game was still being brought to the front at start) before Minecraft's own fullscreen takes over.
	 */
	public static SpaceStep spaceStep(boolean later, boolean timeUp, boolean inSpace, boolean fullscreen, boolean focused, boolean askedAgain) {
		if (!fullscreen || inSpace && (later || timeUp)) {
			return SpaceStep.DONE;
		}
		if (later) {
			return focused ? SpaceStep.ASK_AGAIN : SpaceStep.WAIT;
		}
		if (!timeUp) {
			return SpaceStep.WAIT;
		}
		if (!focused) {
			return SpaceStep.LATER;
		}
		return askedAgain ? SpaceStep.REFUSED : SpaceStep.ASK_AGAIN;
	}

	/** How many times exclusive fullscreen is fitted back to its mode after one setMode ({@link #exclusiveOff}): never a fight. */
	public static final int EXCLUSIVE_FITS = 4;
	/** For how long after exclusive fullscreen is made its window is checked each frame; once a second after that. */
	public static final long EXCLUSIVE_WATCH_NANOS = 3_000_000_000L;

	/**
	 * Whether exclusive fullscreen's window is kept on its mode ({@link #exclusiveOff}): on Windows, where the display's mode
	 * change reaches the other windows afterwards (Windows fits them to the smaller desktop, and Flint's own launcher was sized
	 * then: windowfit.rs) and Windows was measured resizing the game's window after a mode change (the borderless settle: 2578 ×
	 * 1458 on a 2560 × 1440 monitor). Elsewhere the window manager places the fullscreen window itself.
	 */
	public static boolean holdExclusive(String osName) {
		return osName.startsWith("Windows");
	}

	public static boolean holdExclusive() {
		return holdExclusive(OS);
	}

	/**
	 * Whether an exclusive fullscreen window at {@code winX}, {@code winY} of {@code winW} × {@code winH} is off its monitor's
	 * mode, the display now {@code modeW} × {@code modeH} with the monitor at {@code monX}, {@code monY}: not exactly over it.
	 * A window larger than a low mode (1024 × 576, 800 × 600) shows its bottom-left corner only, the picture drawn at the
	 * window's size; one smaller or moved leaves part of the screen black. Unknown sizes (0) never count.
	 */
	public static boolean exclusiveOff(int winX, int winY, int winW, int winH, int monX, int monY, int modeW, int modeH) {
		if (winW <= 0 || winH <= 0 || modeW <= 0 || modeH <= 0) {
			return false;
		}
		return winW != modeW || winH != modeH || winX != monX || winY != monY;
	}

	/** Logs what fullscreen became, once per change (no log line per frame or per repeated apply). */
	public static void log(String what) {
		if (!what.equals(lastLogged)) {
			lastLogged = what;
			FlintLog.LOGGER.info("Flint: fullscreen: {}", what);
		}
	}
}
