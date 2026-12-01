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

	/** Logs what fullscreen became, once per change (no log line per frame or per repeated apply). */
	public static void log(String what) {
		if (!what.equals(lastLogged)) {
			lastLogged = what;
			FlintLog.LOGGER.info("Flint: fullscreen: {}", what);
		}
	}
}
