package com.flintclient.qa;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeCocoa;
import org.lwjgl.system.JNI;
import org.lwjgl.system.macosx.ObjCRuntime;

/**
 * macOS fullscreen checks for the GLFW lines (1.19 to 26.2; the SDL lines have their own copy), as tour steps
 * ("call com.flintclient.qa.QaMac.sample"): how long F11 takes to reach the new size (mark, then one sample per tick), another
 * app in front and the game back (as Command-Tab does), and the window's green button. No Flint classes: it runs in vanilla too.
 */
public final class QaMac {
	/** NSWindowStyleMaskFullScreen: the window is in its full-screen Space. */
	private static final long STYLE_FULL_SCREEN = 1L << 14;
	private static long mark;

	private QaMac() {
	}

	/** The moment the next samples count from (just before F11 is pressed). */
	public static String mark() {
		mark = System.nanoTime();
		return "mark";
	}

	/**
	 * Milliseconds since mark, the real window and framebuffer, the Space, the window in front (focused), Minecraft's switch and
	 * option, focus, mouse and keys held.
	 */
	public static String sample() {
		Minecraft mc = Minecraft.getInstance();
		Window w = mc.getWindow();
		long h = handle(w);
		int[] a = new int[1];
		int[] b = new int[1];
		GLFW.glfwGetFramebufferSize(h, a, b);
		String fb = a[0] + "x" + b[0];
		GLFW.glfwGetWindowSize(h, a, b);
		int held = 0;
		for (KeyMapping key : mc.options.keyMappings) {
			if (key.isDown()) {
				held++;
			}
		}
		int cursor = GLFW.glfwGetInputMode(h, GLFW.GLFW_CURSOR);
		return "t=" + (System.nanoTime() - mark) / 1_000_000 + "ms fb=" + fb + " win=" + a[0] + "x" + b[0] + " space=" + inSpace(h)
			+ " focused=" + (GLFW.glfwGetWindowAttrib(h, GLFW.GLFW_FOCUSED) != 0) + " monitor="
			+ (GLFW.glfwGetWindowMonitor(h) != 0) + " mcFullscreen=" + w.isFullscreen() + " option=" + mc.options.fullscreen().get() + " active="
			+ mc.isWindowActive() + " grabbed=" + mc.mouseHandler.isMouseGrabbed() + " cursor=" + (cursor == GLFW.GLFW_CURSOR_DISABLED ? "disabled"
			: cursor == GLFW.GLFW_CURSOR_NORMAL ? "normal" : Integer.toHexString(cursor)) + " keysDown=" + held + " screen="
			+ QaNames.simpleName(QaGame.screen(mc) == null ? Void.class : QaGame.screen(mc).getClass());
	}

	/** The pause menu (opened when the game lost focus) closed, as Esc does; any other screen stays. */
	public static String unpause() {
		Minecraft mc = Minecraft.getInstance();
		net.minecraft.client.gui.screens.Screen s = QaGame.screen(mc);
		if (s instanceof net.minecraft.client.gui.screens.PauseScreen) {
			QaGame.setScreen(mc, null);
			return "pause menu closed";
		}
		return "no pause menu (" + (s == null ? "none" : QaNames.simpleName(s.getClass())) + ")";
	}

	/** Another app in front (Finder), as Command-Tab away: the game's Space slides away. */
	public static String away() throws Exception {
		new ProcessBuilder("/usr/bin/open", "-a", "Finder").start().waitFor();
		return "Finder in front";
	}

	/** The game in front again, as Command-Tab back (GLFW activates the app and makes the window key). */
	public static String back() {
		GLFW.glfwFocusWindow(handle(Minecraft.getInstance().getWindow()));
		return "game asked to the front";
	}

	/** The window's green button: toggleFullScreen: on its NSWindow, what the button sends. */
	public static String green() {
		long ns = GLFWNativeCocoa.glfwGetCocoaWindow(handle(Minecraft.getInstance().getWindow()));
		JNI.invokePPPV(ns, ObjCRuntime.sel_getUid("toggleFullScreen:"), 0L, msgSend());
		return "green button";
	}

	private static boolean inSpace(long h) {
		long ns = GLFWNativeCocoa.glfwGetCocoaWindow(h);
		return ns != 0L && (JNI.invokePPJ(ns, ObjCRuntime.sel_getUid("styleMask"), msgSend()) & STYLE_FULL_SCREEN) != 0L;
	}

	private static long msgSend() {
		return ObjCRuntime.getLibrary().getFunctionAddress("objc_msgSend");
	}

	/** The GLFW window: Window.handle() (26.x, 1.21.11) or getWindow() (older). */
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
}
