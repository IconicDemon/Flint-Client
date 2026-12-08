package com.flintclient.qa.legacy;

import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.DisplayMode;

/**
 * 1.8.9's fullscreen for tours (no Fullscreen Resolution there: Minecraft's fullscreen is the desktop's mode):
 * {@code call com.flintclient.qa.legacy.QaFullscreen189.f11} switches as F11 does (Minecraft's toggleFullscreen),
 * {@code ...borderless true|false} sets Flint's Borderless fullscreen switch, {@code ...state} logs what Minecraft keeps against
 * the real window and display. Dev-only.
 */
public final class QaFullscreen189 {
	private QaFullscreen189() {
	}

	public static String f11() {
		Minecraft.getInstance().toggleFullscreen();
		return "F11: " + state();
	}

	public static String borderless(boolean on) throws ReflectiveOperationException {
		Object setting = Class.forName("com.flintclient.client.control.model.GameOptions").getField("BORDERLESS_FULLSCREEN").get(null);
		Object settings = Class.forName("com.flintclient.client.control.ControlState").getMethod("settings").invoke(null);
		settings.getClass().getMethod("setGame", Class.forName("com.flintclient.client.control.model.SettingDescriptor"), Object.class)
			.invoke(settings, setting, on);
		return "Borderless fullscreen " + (on ? "on" : "off");
	}

	public static String state() {
		Minecraft mc = Minecraft.getInstance();
		boolean active;
		try {
			active = (Boolean) Class.forName("com.flintclient.legacy.BorderlessWindow189").getMethod("active").invoke(null);
		} catch (ReflectiveOperationException e) {
			active = false;
		}
		DisplayMode desktop = Display.getDesktopDisplayMode();
		DisplayMode mode = Display.getDisplayMode();
		String kind = !mc.options.fullscreen ? "windowed" : active ? "borderless" : Display.isFullscreen() ? "exclusive" : "fullscreen?";
		boolean sizes = mc.width == Display.getWidth() && mc.height == Display.getHeight();
		return "FS " + kind + " desktop " + desktop.getWidth() + "x" + desktop.getHeight() + "@" + desktop.getFrequency() + " | display window "
			+ Display.getWidth() + "x" + Display.getHeight() + " at " + Display.getX() + "," + Display.getY() + " mode " + mode.getWidth() + "x" + mode.getHeight()
			+ " | minecraft " + mc.width + "x" + mc.height + " | sizes " + (sizes ? "MATCH" : "MISMATCH");
	}

	/**
	 * {@code call com.flintclient.qa.legacy.QaFullscreen189.staleDesktop W H}: while the borderless window is up, as if it was made
	 * at a W x H desktop before the player changed the desktop resolution: the window is W x H at the monitor's top left and Flint's
	 * record says so. Within a second the window must cover the monitor again and the game take its size (sizes MATCH).
	 */
	public static String staleDesktop(int width, int height) throws Exception {
		Class<?> b = Class.forName("com.flintclient.legacy.BorderlessWindow189");
		java.lang.reflect.Field applied = b.getDeclaredField("applied");
		applied.setAccessible(true);
		int[] was = (int[]) applied.get(null);
		if (was == null) {
			return "borderless not up: " + state();
		}
		applied.set(null, new int[] {was[0], was[1], was[0] + width, was[1] + height});
		Display.setDisplayMode(new DisplayMode(width, height));
		Display.setLocation(was[0], was[1]);
		return "stale desktop " + width + "x" + height + ": " + state();
	}
}
