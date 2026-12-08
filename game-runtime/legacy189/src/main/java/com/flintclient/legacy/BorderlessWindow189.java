package com.flintclient.legacy;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.LWJGLException;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.DisplayMode;

/**
 * Flint's Borderless fullscreen on 1.8.9 (the shared switch, on by default): Minecraft's Fullscreen (F11) becomes an undecorated
 * LWJGL 2 window over the whole monitor the game is on, one pixel wider than it (as Minecraft 26.x does, so Windows doesn't
 * promote it to exclusive presentation), at the desktop's resolution: no display mode change, instant Alt+Tab, and a screen
 * capture (Discord, OBS) sees every frame. Off: LWJGL 2's own fullscreen, unchanged. The window's place and size before are
 * kept and put back. Windows only (the monitor's bounds come from user32 through JNA); elsewhere the switch changes nothing.
 * Render thread only.
 */
public final class BorderlessWindow189 {
	private static final Logger LOG = LogManager.getLogger("Flint");
	private static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");
	private static final String UNDECORATED = "org.lwjgl.opengl.Window.undecorated";
	private static boolean active;
	/** Minecraft started in fullscreen: the borderless window is made once the display exists. */
	private static boolean pending;
	private static int windowedX = -1;
	private static int windowedY = -1;
	/** The monitor bounds (left, top, right, bottom) the borderless window was made at; null while it isn't up. */
	private static int[] applied;
	/** When the borderless window next checks its monitor's bounds (System.nanoTime). */
	private static long nextCheck;
	/** Flint's switch as last seen each tick (null before the first). */
	private static Boolean seen;

	private BorderlessWindow189() {
	}

	/** Whether Fullscreen means Flint's borderless window now. */
	public static boolean wanted() {
		return WINDOWS && ControlState.settings().gameBool(GameOptions.BORDERLESS_FULLSCREEN);
	}

	/** In place of {@code Display.setFullscreen(fullscreen)} when Minecraft switches (F11, Video Settings). */
	public static void setFullscreen(boolean fullscreen) throws LWJGLException {
		if (fullscreen && wanted()) {
			enter();
			return;
		}
		if (active) {
			leave();
		}
		Display.setFullscreen(fullscreen);
	}

	/** In place of {@code Display.setFullscreen(true)} before the display exists: windowed for now, borderless at the first tick. */
	public static void atStart(boolean fullscreen) throws LWJGLException {
		if (fullscreen && wanted()) {
			pending = true;
			return;
		}
		Display.setFullscreen(fullscreen);
	}

	/** Each client tick: the start-up borderless window, once the display exists; true when it was just made (resize the game). */
	public static boolean tick() {
		if (pending && Display.isCreated()) {
			pending = false;
			try {
				enter();
				return true;
			} catch (LWJGLException | RuntimeException | LinkageError e) {
				LOG.warn("Flint: couldn't make the borderless fullscreen window", e);
			}
		}
		return followDesktop();
	}

	/**
	 * Once a second while the borderless window is up: the player changed the desktop's resolution, moved the monitor in the
	 * display layout or unplugged it. The window was made at the old bounds, so it would keep them (the game and Flint's UI in one
	 * corner, or past the screen's edge with clicks off what is drawn; Minecraft's own resize check skips fullscreen). It is made
	 * again at the monitor's bounds now; true then (resize the game). Minimised: checked once it is back.
	 */
	private static boolean followDesktop() {
		if (!active || applied == null) {
			return false;
		}
		long now = System.nanoTime();
		if (now - nextCheck < 0L) {
			return false;
		}
		nextCheck = now + 1_000_000_000L;
		try {
			if (!Display.isVisible()) {
				return false;
			}
			int[] bounds = monitorBounds((applied[0] + applied[2]) / 2, (applied[1] + applied[3]) / 2);
			if (bounds == null || java.util.Arrays.equals(bounds, applied)) {
				return false;
			}
			LOG.info("Flint: borderless fullscreen made again: the monitor is now {} (was {})", java.util.Arrays.toString(bounds),
				java.util.Arrays.toString(applied));
			enterAt(bounds);
			return true;
		} catch (LWJGLException | RuntimeException | LinkageError e) {
			LOG.warn("Flint: couldn't fit the borderless fullscreen window to its monitor", e);
			return false;
		}
	}

	/**
	 * Each client tick: whether Flint's switch was changed while Minecraft is fullscreen ({@code fullscreen}) so that the window
	 * isn't what Minecraft's F11 would make now (the borderless window, or Minecraft's own fullscreen display mode). The first
	 * call only notes the switch.
	 */
	public static boolean switchedWhileFullscreen(boolean fullscreen) {
		boolean want = wanted();
		if (seen == null || seen == want) {
			seen = want;
			return false;
		}
		seen = want;
		return fullscreen && !pending && want != active;
	}

	/** Whether the borderless window is up (Minecraft then skips its own fullscreen display mode). */
	public static boolean active() {
		return active;
	}

	private static void enter() throws LWJGLException {
		int[] bounds = monitorBounds(Display.getX() + Display.getWidth() / 2, Display.getY() + Display.getHeight() / 2);
		if (bounds == null) {
			Display.setFullscreen(true);
			return;
		}
		enterAt(bounds);
	}

	/** The borderless window over {@code bounds} (left, top, right, bottom). */
	private static void enterAt(int[] bounds) throws LWJGLException {
		applied = bounds;
		nextCheck = System.nanoTime() + 1_000_000_000L;
		if (Display.isFullscreen()) {
			Display.setFullscreen(false);
		}
		if (!active) {
			windowedX = Display.getX();
			windowedY = Display.getY();
		}
		int width = bounds[2] - bounds[0];
		int height = bounds[3] - bounds[1];
		if (Pylon189.active()) {
			// Enhanced rendering: Pylon's SDL window. LWJGL 2's undecorated property means nothing to it and its setDisplayMode
			// only notes a size, so SDL takes the border off and sizes and places the window itself.
			Pylon189.bordered(false);
			Pylon189.position(bounds[0], bounds[1]);
			Pylon189.size(width, height);
			Display.setDisplayMode(new DisplayMode(width, height));
			active = true;
			return;
		}
		System.setProperty(UNDECORATED, "true");
		Display.setLocation(bounds[0], bounds[1]);
		Display.setDisplayMode(new DisplayMode(width, height));
		Display.setLocation(bounds[0], bounds[1]);
		active = true;
	}

	private static void leave() throws LWJGLException {
		active = false;
		applied = null;
		DisplayMode mode = Display.getDisplayMode();
		if (Pylon189.active()) {
			// Minecraft has just asked for its windowed size (setDisplayMode): SDL gives the window its border and that size back.
			Pylon189.bordered(true);
			Pylon189.size(mode.getWidth(), mode.getHeight());
			if (windowedX != -1 || windowedY != -1) {
				Pylon189.position(windowedX, windowedY);
			}
			return;
		}
		System.clearProperty(UNDECORATED);
		Display.setDisplayMode(new DisplayMode(mode.getWidth(), mode.getHeight()));
		if (windowedX != -1 || windowedY != -1) {
			Display.setLocation(windowedX, windowedY);
		}
	}

	/** The bounds (left, top, right, bottom) of the monitor nearest to a point, from user32; null where that can't be asked. */
	private static int[] monitorBounds(int x, int y) {
		try {
			Function monitorFromPoint = Function.getFunction("user32", "MonitorFromPoint");
			Function getMonitorInfo = Function.getFunction("user32", "GetMonitorInfoW");
			// POINT by value is one 64-bit argument on x64; MONITOR_DEFAULTTONEAREST.
			long point = (x & 0xFFFFFFFFL) | ((long) y << 32);
			Pointer monitor = monitorFromPoint.invokePointer(new Object[] {point, 2});
			if (monitor == null) {
				return null;
			}
			Memory info = new Memory(40);
			info.setInt(0, 40);
			if (getMonitorInfo.invokeInt(new Object[] {monitor, info}) == 0) {
				return null;
			}
			return new int[] {info.getInt(4), info.getInt(8), info.getInt(12), info.getInt(16)};
		} catch (Throwable e) {
			LOG.warn("Flint: couldn't read the monitor's bounds; using Minecraft's fullscreen", e);
			return null;
		}
	}
}
