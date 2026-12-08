package com.flintclient.legacy.mods;

/**
 * Whether this GL context runs Flint's GLSL 150 passes on 1.8.9 (Render quality's resolve, the sharp half-step GUI, Clarity):
 * they need OpenGL 3.2 (GLSL 150, vertex array objects, GL30 framebuffers). 1.8.9 asks LWJGL 2 for no profile, so macOS gives it
 * a legacy OpenGL 2.1 context (GLSL 120) on every Mac, Intel and Apple Silicon: there the passes are off from the start, with a
 * reason, instead of failing mid-frame. Asked by capability, not by OS. Render thread.
 */
public final class ShaderSupport189 {
	private static String reason;
	private static boolean known;

	private ShaderSupport189() {
	}

	/** Null when the context runs them; otherwise why not, for the log and the module's card. */
	static String reason(boolean openGl32, String version) {
		return openGl32 ? null : "needs OpenGL 3.2; this game's context is OpenGL " + (version == null || version.isEmpty() ? "?" : version)
			+ " (macOS gives 1.8.9 OpenGL 2.1)";
	}

	/** Whether the context runs Flint's GLSL 150 passes; asked once a context is current, logged once when it doesn't. */
	public static boolean usable() {
		if (!known) {
			org.lwjgl.opengl.ContextCapabilities caps;
			try {
				caps = org.lwjgl.opengl.GLContext.getCapabilities();
			} catch (RuntimeException | LinkageError e) {
				caps = null;
			}
			if (caps == null) {
				return true; // no context on this thread yet (or off the render thread): asked again later, nothing latched
			}
			known = true;
			reason = reason(caps.OpenGL32, org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_VERSION));
			if (reason != null) {
				org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint: Render quality, sharp GUI and Clarity are off: {}", reason);
			}
		}
		return reason == null;
	}

	/** Why they are off ({@link #usable} false), or null. */
	public static String offReason() {
		return usable() ? null : reason;
	}
}
