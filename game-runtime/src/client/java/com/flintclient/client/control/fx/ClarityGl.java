package com.flintclient.client.control.fx;

import java.nio.IntBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryStack;

/**
 * Visual Polish's <b>Clarity</b> on the OpenGL lines: contrast-adaptive sharpening (after AMD's FidelityFX CAS) of the finished
 * world, once a frame, after the world and the hand are drawn and before the HUD. Luma only (every channel moves by the same
 * amount, so hues stay Minecraft's), adaptive (flat areas and strong edges are sharpened less, so nothing rings), and the result
 * never leaves the range of the five pixels it was made from. One copy of the frame (a framebuffer blit) and one full-screen
 * triangle: a fraction of a millisecond at 1080p. Every GL binding it touches is put back, so Minecraft's state cache stays right.
 * Render thread; a failure turns it off for the session, never the game.
 *
 * <p>On 1.21.11 and 26.x Minecraft binds sampler objects to the texture units; one with mipmapped filtering on unit 0 made
 * Clarity's one-level copy texture incomplete, so it read as black and the whole frame came out black. The sampler binding is
 * cleared for the draw (and put back), and both framebuffers are checked before the frame is touched: if either isn't complete
 * the frame is left exactly as drawn.
 */
public final class ClarityGl {
	private static final String VERTEX = com.flintclient.client.control.fx.ClarityShader.VERTEX;
	private static final String FRAGMENT = com.flintclient.client.control.fx.ClarityShader.FRAGMENT;

	// Off from the start when another mod draws instead of OpenGL (VulkanMod: ModConflicts): its GL calls would crash the game.
	private static boolean failed = !com.flintclient.client.ModConflicts.openGl();
	private static boolean warnedIncomplete;
	/** Whether this OpenGL has sampler objects (3.3 and newer: every line Minecraft 1.17+ runs on). */
	// Asked on first use (render thread, OpenGL current), never in the static initialiser: that also runs on another backend
	// (Vulkan), where there is no GL context and GL.getCapabilities() throws.
	private static int samplersKnown;
	private static int program;
	private static int amountUniform;
	private static int aaUniform;
	private static int vao;
	private static int readFbo;
	private static int copyFbo;
	private static int copyTex;
	private static int copyW;
	private static int copyH;
	/** Frames sharpened (QA). */
	public static long frames;

	private ClarityGl() {
	}

	/**
	 * Sharpens the colour texture {@code colorTex} ({@code w} x {@code h}) in place by {@code amount} (0..1), if Clarity is on.
	 * Returns false when it did nothing.
	 */
	public static boolean apply(int colorTex, int w, int h) {
		float amount = VisualPolish.clarity();
		boolean aa = VisualPolish.antiAliasing() && VisualPolish.renderScale() <= 1F; // a supersampled world is already smooth
		if (failed || amount <= 0 && !aa || colorTex == 0 || w <= 0 || h <= 0) {
			return false;
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			IntBuffer viewport = stack.mallocInt(4);
			GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
			int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
			int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
			int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
			int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
			int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
			GL13.glActiveTexture(GL13.GL_TEXTURE0);
			int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
			int prevSampler = samplers() ? GL11.glGetInteger(GL33.GL_SAMPLER_BINDING) : 0;
			boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
			boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
			boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
			boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
			try {
				setUp(w, h);
				beginTimer();
				// The frame as drawn, copied (a shader can't read the texture it writes).
				GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
				GL30.glFramebufferTexture2D(GL30.GL_READ_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colorTex, 0);
				GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copyFbo);
				// Both ends must be complete, or nothing is touched (never a black frame).
				int read = GL30.glCheckFramebufferStatus(GL30.GL_READ_FRAMEBUFFER);
				int draw = GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER);
				if (read != GL30.GL_FRAMEBUFFER_COMPLETE || draw != GL30.GL_FRAMEBUFFER_COMPLETE) {
					if (!warnedIncomplete) {
						warnedIncomplete = true;
						com.flintclient.client.FlintLog.LOGGER.warn("Flint Visual Polish: Clarity skipped (framebuffers 0x{} / 0x{})", Integer.toHexString(read),
							Integer.toHexString(draw));
					}
					return false;
				}
				if (scissor) {
					GL11.glDisable(GL11.GL_SCISSOR_TEST);
				}
				GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
				GL11.glBindTexture(GL11.GL_TEXTURE_2D, copyTex);
				// Sharpened back into the frame.
				GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, readFbo);
				GL11.glViewport(0, 0, w, h);
				GL11.glDisable(GL11.GL_BLEND);
				GL11.glDisable(GL11.GL_DEPTH_TEST);
				GL11.glDisable(GL11.GL_CULL_FACE);
				GL20.glUseProgram(program);
				GL20.glUniform1f(amountUniform, amount);
				GL20.glUniform1f(aaUniform, aa ? 1F : 0F);
				GL11.glBindTexture(GL11.GL_TEXTURE_2D, copyTex);
				if (samplers()) {
					GL33.glBindSampler(0, 0);
				}
				GL30.glBindVertexArray(vao);
				GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
				frames++;
				return true;
			} finally {
				endTimer();
				GL30.glBindVertexArray(prevVao);
				GL20.glUseProgram(prevProgram);
				GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
				if (samplers()) {
					GL33.glBindSampler(0, prevSampler);
				}
				GL13.glActiveTexture(prevActive);
				GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
				GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
				GL11.glViewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
				toggle(GL11.GL_BLEND, blend);
				toggle(GL11.GL_DEPTH_TEST, depth);
				toggle(GL11.GL_CULL_FACE, cull);
				toggle(GL11.GL_SCISSOR_TEST, scissor);
			}
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			com.flintclient.client.FlintLog.LOGGER.warn("Flint Visual Polish: Clarity is off for this session", e);
			return false;
		}
	}

	/** Whether this GL has sampler objects (OpenGL 3.3), asked once. Render thread, OpenGL current. */
	private static boolean samplers() {
		if (samplersKnown == 0) {
			samplersKnown = org.lwjgl.opengl.GL.getCapabilities().OpenGL33 ? 1 : -1;
		}
		return samplersKnown > 0;
	}

	private static void toggle(int cap, boolean on) {
		if (on) {
			GL11.glEnable(cap);
		} else {
			GL11.glDisable(cap);
		}
	}

	private static void setUp(int w, int h) {
		if (program == 0) {
			int vs = shader(GL20.GL_VERTEX_SHADER, VERTEX);
			int fs = shader(GL20.GL_FRAGMENT_SHADER, FRAGMENT);
			int p = GL20.glCreateProgram();
			GL20.glAttachShader(p, vs);
			GL20.glAttachShader(p, fs);
			GL30.glBindFragDataLocation(p, 0, "color");
			GL20.glLinkProgram(p);
			GL20.glDeleteShader(vs);
			GL20.glDeleteShader(fs);
			if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == 0) {
				String log = GL20.glGetProgramInfoLog(p);
				GL20.glDeleteProgram(p);
				throw new IllegalStateException("Clarity's shader didn't link: " + log);
			}
			int prev = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
			GL20.glUseProgram(p);
			GL20.glUniform1i(GL20.glGetUniformLocation(p, "frame"), 0);
			GL20.glUseProgram(prev);
			amountUniform = GL20.glGetUniformLocation(p, "amount");
			aaUniform = GL20.glGetUniformLocation(p, "aa");
			program = p;
			vao = GL30.glGenVertexArrays();
			readFbo = GL30.glGenFramebuffers();
			copyFbo = GL30.glGenFramebuffers();
			copyTex = GL11.glGenTextures();
			com.flintclient.client.FlintLog.LOGGER.info("Flint Visual Polish: Clarity ready");
		}
		if (copyW != w || copyH != h) {
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, copyTex);
			GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copyFbo);
			GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, copyTex, 0);
			copyW = w;
			copyH = h;
		}
	}

	private static int shader(int type, String source) {
		int s = GL20.glCreateShader(type);
		GL20.glShaderSource(s, source);
		GL20.glCompileShader(s);
		if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0) {
			String log = GL20.glGetShaderInfoLog(s);
			GL20.glDeleteShader(s);
			throw new IllegalStateException("Clarity's shader didn't compile: " + log);
		}
		return s;
	}

	// ---- QA: the pass's GPU time (GL timer queries, read back a few frames later, never waited on) ----
	private static final int[] QUERIES = new int[4];
	private static final boolean[] PENDING = new boolean[4];
	private static boolean queriesMade;
	private static int queryNext;
	private static int queryActive = -1;
	private static long gpuNanos;
	private static int gpuFrames;
	/** QA: time the pass on the GPU. */
	public static volatile boolean timing;

	private static void beginTimer() {
		if (!timing) {
			return;
		}
		if (!queriesMade) {
			for (int i = 0; i < QUERIES.length; i++) {
				QUERIES[i] = org.lwjgl.opengl.GL15.glGenQueries();
			}
			queriesMade = true;
		}
		for (int i = 0; i < QUERIES.length; i++) {
			if (PENDING[i] && org.lwjgl.opengl.GL15.glGetQueryObjecti(QUERIES[i], 0x8867) != 0) {
				gpuNanos += org.lwjgl.opengl.GL33.glGetQueryObjecti64(QUERIES[i], 0x8866);
				gpuFrames++;
				PENDING[i] = false;
			}
		}
		if (!PENDING[queryNext]) {
			org.lwjgl.opengl.GL15.glBeginQuery(0x88BF, QUERIES[queryNext]);
			queryActive = queryNext;
		}
	}

	private static void endTimer() {
		if (queryActive < 0) {
			return;
		}
		org.lwjgl.opengl.GL15.glEndQuery(0x88BF);
		PENDING[queryActive] = true;
		queryNext = (queryActive + 1) % QUERIES.length;
		queryActive = -1;
	}

	/** QA: starts (or stops) timing the pass, from zero. */
	public static String qaTiming(boolean on) {
		timing = on;
		gpuNanos = 0;
		gpuFrames = 0;
		return "timing " + timing;
	}

	/** QA: the pass's average GPU time so far. */
	public static String qaGpu() {
		return gpuFrames == 0 ? "no samples (frames " + frames + ")"
			: String.format(java.util.Locale.ROOT, "%.3f ms over %d frames", gpuNanos / 1e6 / gpuFrames, gpuFrames);
	}
}
