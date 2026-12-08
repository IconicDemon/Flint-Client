package com.flintclient.legacy.mods;

import java.nio.IntBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.BufferUtils;

/**
 * Visual Polish's <b>Clarity</b> on the OpenGL lines: contrast-adaptive sharpening (after AMD's FidelityFX CAS) of the finished
 * world, once a frame, after the world and the hand are drawn and before the HUD. Luma only (every channel moves by the same
 * amount, so hues stay Minecraft's), adaptive (flat areas and strong edges are sharpened less, so nothing rings), and the result
 * never leaves the range of the five pixels it was made from. One copy of the frame (a framebuffer blit) and one full-screen
 * triangle: a fraction of a millisecond at 1080p. Every GL binding it touches is put back, so Minecraft's state cache stays right.
 * Render thread; a failure turns it off for the session, never the game.
 */
public final class ClarityGl189 {
	private static final String VERTEX = com.flintclient.client.control.fx.ClarityShader.VERTEX;
	private static final String FRAGMENT = com.flintclient.client.control.fx.ClarityShader.FRAGMENT;

	private static boolean failed;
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

	private ClarityGl189() {
	}

	/**
	 * Sharpens the colour texture {@code colorTex} ({@code w} x {@code h}) in place by {@code amount} (0..1), if Clarity is on.
	 * Returns false when it did nothing.
	 */
	public static boolean apply(float amount, boolean aa, int colorTex, int w, int h) {

		if (failed || !ShaderSupport189.usable() || amount <= 0 && !aa || colorTex <= 0 || w <= 0 || h <= 0) {
			return false;
		}
		try {
			IntBuffer viewport = BufferUtils.createIntBuffer(16);
			GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
			int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
			int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
			int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
			int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
			int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
			GL13.glActiveTexture(GL13.GL_TEXTURE0);
			int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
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
				GL30.glBindVertexArray(vao);
				GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
				frames++;
				return true;
			} finally {
				endTimer();
				GL30.glBindVertexArray(prevVao);
				GL20.glUseProgram(prevProgram);
				GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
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
			org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint Visual Polish: Clarity is off for this session", e);
			return false;
		}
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
				String log = GL20.glGetProgramInfoLog(p, 2048);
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
			org.apache.logging.log4j.LogManager.getLogger("Flint").info("Flint Visual Polish: Clarity ready");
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
			String log = GL20.glGetShaderInfoLog(s, 2048);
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
