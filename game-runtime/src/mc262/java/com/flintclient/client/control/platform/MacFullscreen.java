package com.flintclient.client.control.platform;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeCocoa;
import org.lwjgl.system.JNI;
import org.lwjgl.system.macosx.ObjCRuntime;

/**
 * macOS, the GLFW lines (1.19 to 26.2): Borderless fullscreen as the system's full-screen Space ({@link FullscreenMode#fullscreenSpace}),
 * the same as the window's green button. AppKit is called through LWJGL's Objective-C runtime (objc_msgSend on the NSWindow GLFW
 * made), on the main thread, where Minecraft runs its window on macOS. Only called on macOS.
 * The same file in each GLFW overlay (src/mc12111 for 1.19 to 1.21.11, src/mc261, src/mc262): 26.3 and later have no GLFW.
 */
public final class MacFullscreen {
	/** NSWindowStyleMaskFullScreen: the window is in its full-screen Space (or going into it). */
	private static final long STYLE_FULL_SCREEN = 1L << 14;
	/** How long macOS has to take the window into its Space before Flint looks again (FullscreenMode.spaceStep); its slide takes under 1 s. */
	public static final long SPACE_WAIT_NANOS = 2_000_000_000L;
	/** objc_msgSend and the styleMask selector, looked up once (inSpace runs every frame). */
	private static long msgSend;
	private static long styleMask;

	private MacFullscreen() {
	}

	/** Whether the window is in its full-screen Space now (one message to the NSWindow: cheap enough for every frame). */
	public static boolean inSpace(long glfwWindow) {
		long ns = nsWindow(glfwWindow);
		if (ns == 0L) {
			return false;
		}
		if (styleMask == 0L) {
			styleMask = ObjCRuntime.sel_getUid("styleMask");
		}
		return (JNI.invokePPJ(ns, styleMask, msgSend()) & STYLE_FULL_SCREEN) != 0L;
	}

	/**
	 * Into or out of the full-screen Space ({@code toggleFullScreen:}). Animated by macOS; the new size reaches Minecraft through
	 * GLFW's size callbacks, as any resize does.
	 */
	public static void toggle(long glfwWindow) {
		long ns = nsWindow(glfwWindow);
		if (ns != 0L) {
			JNI.invokePPPV(ns, ObjCRuntime.sel_getUid("toggleFullScreen:"), 0L, msgSend());
		}
	}

	/**
	 * The window resizable again with the full-screen collection behaviour, both of which a Space needs (Minecraft clears the
	 * resizable bit right after its own fullscreen call, behind GLFW's back). GLFW sets both when its resizable attribute is set
	 * on; it is set off first, as GLFW skips a value it believes it already has.
	 */
	public static void allowSpace(long glfwWindow) {
		GLFW.glfwSetWindowAttrib(glfwWindow, GLFW.GLFW_RESIZABLE, GLFW.GLFW_FALSE);
		GLFW.glfwSetWindowAttrib(glfwWindow, GLFW.GLFW_RESIZABLE, GLFW.GLFW_TRUE);
	}

	private static long nsWindow(long glfwWindow) {
		return glfwWindow == 0L ? 0L : GLFWNativeCocoa.glfwGetCocoaWindow(glfwWindow);
	}

	private static long msgSend() {
		if (msgSend == 0L) {
			msgSend = ObjCRuntime.getLibrary().getFunctionAddress("objc_msgSend");
		}
		return msgSend;
	}
}
