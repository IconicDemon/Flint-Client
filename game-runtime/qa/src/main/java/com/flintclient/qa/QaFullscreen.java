package com.flintclient.qa;

import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVidMode;

/**
 * Fullscreen Resolution as Video Settings picks it (GLFW lines: 26.1, 26.2, 1.21.x, 1.19.x; 26.3's SDL one is in src/mc263):
 * {@code call com.flintclient.qa.QaFullscreen.mode 1920x1080@180:24} (or {@code native}: "Current"; a bare "current" is the tour's screen) sets the window's preferred mode and
 * applies it as the screen does when it closes; {@code call com.flintclient.qa.QaFullscreen.state} logs what Minecraft keeps
 * (window and framebuffer size, the mouse's scale) against what GLFW and the monitor really have. Dev-only.
 */
public final class QaFullscreen {
	private QaFullscreen() {
	}

	public static String mode(String spec) {
		Minecraft mc = Minecraft.getInstance();
		Window w = mc.getWindow();
		Optional<VideoMode> m = ("current".equals(spec) || "native".equals(spec)) ? Optional.empty() : VideoMode.read(spec);
		w.setPreferredFullscreenVideoMode(m);
		mc.options.fullscreenVideoModeString = m.map(VideoMode::write).orElse(null);
		w.changeFullscreenVideoMode();
		return "picked " + spec + " (" + m.map(Object::toString).orElse("Current") + "): " + state();
	}

	/** {@code call com.flintclient.qa.QaFullscreen.borderless true|false}: Flint's Borderless fullscreen switch, as its menu sets it. */
	public static String borderless(boolean on) throws ReflectiveOperationException {
		Object setting = Class.forName("com.flintclient.client.control.model.GameOptions").getField("BORDERLESS_FULLSCREEN").get(null);
		Object settings = Class.forName("com.flintclient.client.control.ControlState").getMethod("settings").invoke(null);
		settings.getClass().getMethod("setGame", Class.forName("com.flintclient.client.control.model.SettingDescriptor"), Object.class)
			.invoke(settings, setting, on);
		return "Borderless fullscreen " + (on ? "on" : "off");
	}

	/** The GLFW window (not the current GL context: there is none on 26.2's Vulkan): Window.handle() (26.x) or getWindow() (1.21.x, 1.19.x). */
	private static long handle(Window w) {
		for (String name : new String[] {"handle", "getWindow"}) {
			try {
				return (Long) Window.class.getMethod(name).invoke(w);
			} catch (ReflectiveOperationException | ClassCastException e) {
				// the other name on this line
			}
		}
		return GLFW.glfwGetCurrentContext();
	}

	public static String state() {
		Minecraft mc = Minecraft.getInstance();
		Window w = mc.getWindow();
		long h = handle(w);
		int[] a = new int[1];
		int[] b = new int[1];
		GLFW.glfwGetWindowSize(h, a, b);
		int winW = a[0];
		int winH = b[0];
		GLFW.glfwGetFramebufferSize(h, a, b);
		int fbW = a[0];
		int fbH = b[0];
		long onMonitor = GLFW.glfwGetWindowMonitor(h);
		GLFWVidMode display = GLFW.glfwGetVideoMode(onMonitor != 0 ? onMonitor : GLFW.glfwGetPrimaryMonitor());
		String shown = display == null ? "?" : display.width() + "x" + display.height() + "@" + display.refreshRate();
		boolean decorated = GLFW.glfwGetWindowAttrib(h, GLFW.GLFW_DECORATED) == GLFW.GLFW_TRUE;
		boolean sizesMatch = w.getScreenWidth() == winW && w.getScreenHeight() == winH && w.getWidth() == fbW && w.getHeight() == fbH;
		boolean modeMatch = onMonitor == 0 || display != null && display.width() == winW && display.height() == winH;
		String kind = onMonitor != 0 ? "exclusive" : !decorated && w.isFullscreen() ? "borderless" : w.isFullscreen() ? "fullscreen?" : "windowed";
		return "FS " + kind + " display " + shown + " | glfw window " + winW + "x" + winH + " framebuffer " + fbW + "x" + fbH + " | minecraft window "
			+ w.getScreenWidth() + "x" + w.getScreenHeight() + " framebuffer " + w.getWidth() + "x" + w.getHeight() + " gui " + w.getGuiScaledWidth() + "x"
			+ w.getGuiScaledHeight() + " | mouse scale " + String.format(java.util.Locale.ROOT, "%.4f", w.getGuiScaledWidth() / (double) w.getScreenWidth())
			+ " gui/px (true " + String.format(java.util.Locale.ROOT, "%.4f", w.getGuiScaledWidth() / (double) winW) + ") | sizes " + (sizesMatch ? "MATCH" : "MISMATCH")
			+ ", mode " + (modeMatch ? "MATCH" : "MISMATCH");
	}

	/**
	 * {@code call com.flintclient.qa.QaFullscreen.staleDesktop W H}: while Flint's borderless window is up, as if it had been made
	 * while the desktop was W × H and the player then changed the desktop's resolution: the window is W × H and Flint's record of
	 * the desktop says so. Within a second the window must cover the monitor again (state: sizes MATCH at the monitor's size).
	 */
	public static String staleDesktop(int width, int height) throws ReflectiveOperationException {
		Window w = Minecraft.getInstance().getWindow();
		int set = 0;
		for (java.lang.reflect.Field f : Window.class.getDeclaredFields()) {
			if (f.getType() == int.class && (f.getName().contains("flint$desktopW") || f.getName().contains("flint$desktopH"))) {
				f.setAccessible(true);
				f.setInt(w, f.getName().contains("flint$desktopW") ? width : height);
				set++;
			}
		}
		GLFW.glfwSetWindowSize(handle(w), width, height);
		return "stale desktop " + width + "x" + height + " (" + set + " fields): " + state();
	}
}
