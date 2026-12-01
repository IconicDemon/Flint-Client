package com.flintclient.client.control.fx;

import java.lang.reflect.Method;
import java.nio.IntBuffer;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryStack;

/**
 * Visual Polish's <b>Render quality</b> resolve: the world drawn at 1.25x, 1.5x or 2x, shrunk into the frame at its own size by
 * an exact area filter. Each output pixel averages the source texels its footprint covers, weighted by how much of each it
 * covers: an exact 2x2 box at 2x, and at 1.25x and 1.5x a fixed-phase area average (never a bilinear tap that lands between
 * texels differently from one pixel to the next), so distant terrain doesn't crawl. At most 3x3 taps per pixel. Every GL
 * binding it touches is put back. Render thread.
 */
public final class SuperSampleGl {
	private static final String FRAGMENT = "#version 150\n"
		+ "uniform sampler2D src;\n"
		+ "uniform vec2 scale;\n"
		+ "uniform ivec2 limit;\n"
		+ "out vec4 color;\n"
		+ "void main() {\n"
		+ "    vec2 o = floor(gl_FragCoord.xy);\n"
		+ "    vec2 a = o * scale;\n"
		+ "    vec2 b = (o + 1.0) * scale;\n"
		+ "    ivec2 hi = limit;\n"
		+ "    int x0 = int(floor(a.x));\n"
		+ "    int y0 = int(floor(a.y));\n"
		+ "    vec4 sum = vec4(0.0);\n"
		+ "    float total = 0.0;\n"
		+ "    for (int j = 0; j < 4; j++) {\n"
		+ "        float y = float(y0 + j);\n"
		+ "        float wy = min(b.y, y + 1.0) - max(a.y, y);\n"
		+ "        if (wy <= 0.0) continue;\n"
		+ "        for (int i = 0; i < 4; i++) {\n"
		+ "            float x = float(x0 + i);\n"
		+ "            float wx = min(b.x, x + 1.0) - max(a.x, x);\n"
		+ "            if (wx <= 0.0) continue;\n"
		+ "            float w = wx * wy;\n"
		+ "            sum += texelFetch(src, clamp(ivec2(x0 + i, y0 + j), ivec2(0), hi), 0) * w;\n"
		+ "            total += w;\n"
		+ "        }\n"
		+ "    }\n"
		+ "    color = sum / max(total, 1e-6);\n"
		+ "}\n";

	private static boolean failed;
	// Asked on first use (render thread, OpenGL current), never in the static initialiser: that also runs on another backend
	// (Vulkan), where there is no GL context and GL.getCapabilities() throws.
	private static int samplersKnown;
	private static int program;
	private static int scaleUniform;
	private static int limitUniform;
	private static int vao;
	private static int drawFbo;

	private SuperSampleGl() {
	}

	/** Shrinks {@code srcTex} ({@code sw} x {@code sh}) into {@code dstTex} ({@code dw} x {@code dh}); false if it couldn't. */
	public static boolean resolve(int srcTex, int sw, int sh, int dstTex, int dw, int dh) {
		if (failed || srcTex == 0 || dstTex == 0 || sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0) {
			return false;
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			IntBuffer viewport = stack.mallocInt(4);
			GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
			int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
			int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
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
				setUp();
				GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
				GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, dstTex, 0);
				if (GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
					return false;
				}
				GL11.glViewport(0, 0, dw, dh);
				GL11.glDisable(GL11.GL_BLEND);
				GL11.glDisable(GL11.GL_DEPTH_TEST);
				GL11.glDisable(GL11.GL_CULL_FACE);
				GL11.glDisable(GL11.GL_SCISSOR_TEST);
				GL20.glUseProgram(program);
				GL20.glUniform2f(scaleUniform, sw / (float) dw, sh / (float) dh);
				// Only the drawn corner of a larger texture ({@code sw} x {@code sh}) is read.
				GL20.glUniform2i(limitUniform, sw - 1, sh - 1);
				GL11.glBindTexture(GL11.GL_TEXTURE_2D, srcTex);
				if (samplers()) {
					GL33.glBindSampler(0, 0);
				}
				GL30.glBindVertexArray(vao);
				GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
				return true;
			} finally {
				GL30.glBindVertexArray(prevVao);
				GL20.glUseProgram(prevProgram);
				GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
				if (samplers()) {
					GL33.glBindSampler(0, prevSampler);
				}
				GL13.glActiveTexture(prevActive);
				GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
				GL11.glViewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
				toggle(GL11.GL_BLEND, blend);
				toggle(GL11.GL_DEPTH_TEST, depth);
				toggle(GL11.GL_CULL_FACE, cull);
				toggle(GL11.GL_SCISSOR_TEST, scissor);
			}
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			com.flintclient.client.FlintLog.LOGGER.warn("Flint Visual Polish: Render quality is off for this session", e);
			return false;
		}
	}

	/**
	 * Clears a target made ahead of an Auto change ({@code colorTex}, and {@code depthTex} unless 0), so the driver backs its memory
	 * on this calm frame rather than on the frame the scale changes. Every GL binding it touches is put back; false if it couldn't.
	 */
	public static boolean touch(int colorTex, int depthTex) {
		if (failed || colorTex == 0) {
			return false;
		}
		int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
		boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
		try {
			setUp();
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
			GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colorTex, 0);
			GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depthTex, 0);
			boolean ok = GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE;
			if (ok) {
				GL11.glDisable(GL11.GL_SCISSOR_TEST);
				// Colour and depth write masks are Minecraft's and normally all on; a masked clear only leaves the memory untouched.
				GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | (depthTex != 0 ? GL11.GL_DEPTH_BUFFER_BIT : 0));
			}
			// The resolve's framebuffer has no depth attachment.
			GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, 0, 0);
			return ok;
		} catch (RuntimeException | LinkageError e) {
			return false; // only a head start: the change still works without it
		} finally {
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
			toggle(GL11.GL_SCISSOR_TEST, scissor);
		}
	}

	private static int refresh;
	private static long refreshAt;
	private static boolean refreshAsked;
	private static @Nullable Method primaryMonitor;
	private static @Nullable Method videoMode;

	/**
	 * The primary monitor's refresh rate (asked again every 5 s; 0 if unknown). An unknown rate (no monitor, as on a hidden
	 * desktop) also waits the 5 s: asked every frame, the GLFW lookup by name walked every mod jar each time (Fabric's class
	 * loader searches the mods before handing an LWJGL class to its parent), about 0.15 ms a frame on 26.3 with 7 mods.
	 */
	public static int refreshRate() {
		long now = System.nanoTime();
		if (!refreshAsked || now - refreshAt > 5_000_000_000L) {
			refreshAsked = true;
			refreshAt = now;
			try {
				Method primary = primaryMonitor;
				Method modeOf = videoMode;
				if (primary == null || modeOf == null) {
					// GLFW by name, once: every line runs it, but not every line compiles the shared code against it.
					Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
					primary = glfw.getMethod("glfwGetPrimaryMonitor");
					modeOf = glfw.getMethod("glfwGetVideoMode", long.class);
					primaryMonitor = primary;
					videoMode = modeOf;
				}
				long monitor = (long) primary.invoke(null);
				Object mode = monitor == 0 ? null : modeOf.invoke(null, monitor);
				refresh = mode == null ? 0 : (int) mode.getClass().getMethod("refreshRate").invoke(mode);
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				refresh = 0;
			}
		}
		return refresh;
	}

	/** Compiles the resolve now (render thread), so its first use costs no frame. */
	public static void prepare() {
		if (program != 0 || failed) {
			return;
		}
		try {
			setUp();
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			com.flintclient.client.FlintLog.LOGGER.warn("Flint Visual Polish: Render quality is off for this session", e);
		}
	}

	/** Whether the resolve failed and was turned off for the session. */
	public static boolean failed() {
		return failed;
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

	private static void setUp() {
		if (program != 0) {
			return;
		}
		int vs = shader(GL20.GL_VERTEX_SHADER, ClarityShader.VERTEX);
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
			throw new IllegalStateException("Render quality's shader didn't link: " + log);
		}
		int prev = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
		GL20.glUseProgram(p);
		GL20.glUniform1i(GL20.glGetUniformLocation(p, "src"), 0);
		GL20.glUseProgram(prev);
		scaleUniform = GL20.glGetUniformLocation(p, "scale");
		limitUniform = GL20.glGetUniformLocation(p, "limit");
		program = p;
		vao = GL30.glGenVertexArrays();
		drawFbo = GL30.glGenFramebuffers();
	}

	private static int shader(int type, String source) {
		int s = GL20.glCreateShader(type);
		GL20.glShaderSource(s, source);
		GL20.glCompileShader(s);
		if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0) {
			String log = GL20.glGetShaderInfoLog(s);
			GL20.glDeleteShader(s);
			throw new IllegalStateException("Render quality's shader didn't compile: " + log);
		}
		return s;
	}
}
