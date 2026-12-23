package com.flintclient.client.ui.kit;

import java.lang.reflect.Method;

/**
 * Framebuffer pixels per window point from the window system's live sizes, not the game's copies (which a resize updates one
 * callback at a time). It asks GLFW's public static API, by its library name (LWJGL is never remapped, so this works on every
 * runtime, named or intermediary): the render thread's current context is the game window on the GLFW lines. Where there is no
 * GLFW (the SDL lines) or no current context it answers 0, and the caller keeps the game's own sizes. Render thread.
 */
public final class LiveBacking {
	/** GLFW's class, by name (not every line compiles against it). */
	static final String GLFW = "org.lwjgl.glfw.GLFW";

	private static final LiveBacking GAME = new LiveBacking(GLFW);

	private final int[] fbW = new int[1];
	private final int[] fbH = new int[1];
	private final int[] winW = new int[1];
	private final int[] winH = new int[1];
	private final Method context;
	private final Method framebufferSize;
	private final Method windowSize;

	LiveBacking(String className) {
		Method c = null;
		Method f = null;
		Method w = null;
		try {
			Class<?> glfw = Class.forName(className, false, LiveBacking.class.getClassLoader());
			c = glfw.getMethod("glfwGetCurrentContext");
			f = glfw.getMethod("glfwGetFramebufferSize", long.class, int[].class, int[].class);
			w = glfw.getMethod("glfwGetWindowSize", long.class, int[].class, int[].class);
		} catch (Throwable e) {
			c = null;
		}
		context = c;
		framebufferSize = f;
		windowSize = w;
	}

	/** The game window's live backing scale, or 0 where it can't be read (no GLFW, no current context, no size yet). */
	public static float now() {
		return GAME.read();
	}

	/** Whether this runtime has GLFW to ask. */
	boolean available() {
		return context != null;
	}

	float read() {
		if (context == null) {
			return 0.0F;
		}
		try {
			long handle = (long) context.invoke(null);
			if (handle == 0L) {
				return 0.0F;
			}
			framebufferSize.invoke(null, handle, fbW, fbH);
			windowSize.invoke(null, handle, winW, winH);
			return fbW[0] > 0 && winW[0] > 0 ? UiScale.backing(fbW[0], winW[0]) : 0.0F;
		} catch (Throwable e) {
			return 0.0F;
		}
	}
}
