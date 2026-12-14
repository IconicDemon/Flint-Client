package com.flintclient.qa;

import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import java.nio.IntBuffer;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_DisplayMode;
import org.lwjgl.system.MemoryStack;

/**
 * Fullscreen Resolution as Video Settings picks it, on 26.3 (SDL): {@code call com.flintclient.qa.QaFullscreen.mode
 * 1920x1080@180} (or {@code native}: "Current"; a bare "current" is the tour's screen) sets the window's preferred mode and applies it as the screen does when it closes;
 * {@code call com.flintclient.qa.QaFullscreen.state} logs what Minecraft keeps (window and framebuffer size, the mouse's scale)
 * against what SDL and the display really have. Dev-only.
 */
public final class QaFullscreen {
	private QaFullscreen() {
	}

	public static String mode(String spec) {
		Minecraft mc = Minecraft.getInstance();
		Window w = mc.getWindow();
		Optional<VideoMode> m = Optional.empty();
		if (!("current".equals(spec) || "native".equals(spec))) {
			// WxH@R: the monitor's own mode of that size and rate (as Video Settings offers it).
			String[] p = spec.split("[x@]");
			int width = Integer.parseInt(p[0]);
			int height = Integer.parseInt(p[1]);
			float hz = Float.parseFloat(p[2]);
			var monitor = w.findBestMonitor();
			for (int i = 0; monitor != null && i < monitor.modeCount(); i++) {
				VideoMode v = monitor.mode(i);
				if (v.getWidth() == width && v.getHeight() == height && Math.round(v.getRefreshRate()) == Math.round(hz)) {
					m = Optional.of(v);
					break;
				}
			}
			if (m.isEmpty()) {
				return "no mode " + spec + " on " + monitor;
			}
		}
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

	public static String state() {
		Minecraft mc = Minecraft.getInstance();
		Window w = mc.getWindow();
		long h = w.handle();
		int winW;
		int winH;
		int fbW;
		int fbH;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			IntBuffer a = stack.mallocInt(1);
			IntBuffer b = stack.mallocInt(1);
			SDLVideo.SDL_GetWindowSize(h, a, b);
			winW = a.get(0);
			winH = b.get(0);
			SDLVideo.SDL_GetWindowSizeInPixels(h, a, b);
			fbW = a.get(0);
			fbH = b.get(0);
		}
		SDL_DisplayMode exclusive = SDLVideo.SDL_GetWindowFullscreenMode(h);
		SDL_DisplayMode display = SDLVideo.SDL_GetCurrentDisplayMode(SDLVideo.SDL_GetDisplayForWindow(h));
		String shown = display == null ? "?" : display.w() + "x" + display.h() + "@" + display.refresh_rate();
		boolean fullscreenFlag = (SDLVideo.SDL_GetWindowFlags(h) & 1L) != 0L;
		String kind = exclusive != null && fullscreenFlag ? "exclusive" : mc.options.fullscreen().get() ? "borderless" : "windowed";
		boolean sizesMatch = w.getScreenWidth() == winW && w.getScreenHeight() == winH;
		boolean modeMatch = !"exclusive".equals(kind) || display != null && display.w() == fbW && display.h() == fbH;
		return "FS " + kind + " display " + shown + " | sdl window " + winW + "x" + winH + " pixels " + fbW + "x" + fbH + " | minecraft window "
			+ w.getScreenWidth() + "x" + w.getScreenHeight() + " framebuffer " + w.getWidth() + "x" + w.getHeight() + " gui " + w.getGuiScaledWidth() + "x"
			+ w.getGuiScaledHeight() + " | mouse scale " + String.format(java.util.Locale.ROOT, "%.4f", w.getGuiScaledWidth() / (double) w.getScreenWidth())
			+ " gui/pt (true " + String.format(java.util.Locale.ROOT, "%.4f", w.getGuiScaledWidth() / (double) winW) + ") | sizes " + (sizesMatch ? "MATCH" : "MISMATCH")
			+ ", mode " + (modeMatch ? "MATCH" : "MISMATCH");
	}

	/**
	 * {@code call com.flintclient.qa.QaFullscreen.staleDesktop W H}: while the borderless window is up, as if the player changed
	 * the desktop's resolution after it was made at W × H: the window is W × H. Within a second it must cover the display again.
	 */
	public static String staleDesktop(int width, int height) {
		long h = Minecraft.getInstance().getWindow().handle();
		SDLVideo.SDL_SetWindowSize(h, width, height);
		SDLVideo.SDL_SyncWindow(h);
		return "stale desktop " + width + "x" + height + ": " + state();
	}
}
