package com.flintclient.legacy.mods;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.BufferUtils;

/**
 * Visual Polish's <b>Render quality</b> resolve on 1.8.9 (as {@code control.fx.SuperSampleGl}): the world drawn at 1.25x, 1.5x or 2x, shrunk into the frame at its own size by
 * an exact area filter. Each output pixel averages the source texels its footprint covers, weighted by how much of each it
 * covers: an exact 2x2 box at 2x, and at 1.25x and 1.5x a fixed-phase area average (never a bilinear tap that lands between
 * texels differently from one pixel to the next), so distant terrain doesn't crawl. At most 3x3 taps per pixel. Every GL
 * binding it touches is put back. Render thread.
 */
public final class SuperSampleGl189 {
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
	private static int program;
	private static int scaleUniform;
	private static int limitUniform;
	private static int vao;
	private static int drawFbo;

	private SuperSampleGl189() {
	}

	/** Shrinks {@code srcTex} ({@code sw} x {@code sh}) into {@code dstTex} ({@code dw} x {@code dh}); false if it couldn't. */
	public static boolean resolve(int srcTex, int sw, int sh, int dstTex, int dw, int dh) {
		return resolve(srcTex, sw, sh, dstTex, dw, dh, false);
	}

	/**
	 * As {@link #resolve(int, int, int, int, int, int)}; with {@code over}, the source holds premultiplied colour and goes over
	 * what {@code dstTex} holds ({@code ONE, ONE_MINUS_SRC_ALPHA}) instead of replacing it (sharp half-step GUI, {@code SharpGui189}).
	 */
	public static boolean resolve(int srcTex, int sw, int sh, int dstTex, int dw, int dh, boolean over) {
		if (failed() || srcTex == 0 || dstTex == 0 || sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0) {
			return false;
		}
		try {
			IntBuffer viewport = BufferUtils.createIntBuffer(16);
			GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
			int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
			int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
			int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
			int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
			GL13.glActiveTexture(GL13.GL_TEXTURE0);
			int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
			boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
			int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
			int dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
			int srcA = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
			int dstA = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
			boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
			boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
			boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
			// 1.8.9's fixed-function per-fragment state applies to a shader's output too, and the world pass can leave it set: with it,
			// every other frame's resolve didn't land, so the frame before (its inverted crosshair included) showed through and the new
			// crosshair cancelled the old one out. The alpha test, the stencil test and the colour mask are opened for the resolve.
			boolean alpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
			boolean stencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
			ByteBuffer mask = BufferUtils.createByteBuffer(16);
			GL11.glGetBoolean(GL11.GL_COLOR_WRITEMASK, mask);
			try {
				setUp();
				GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
				GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, dstTex, 0);
				if (GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
					return false;
				}
				GL11.glViewport(0, 0, dw, dh);
				if (over) {
					GL11.glEnable(GL11.GL_BLEND);
					GL14.glBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
				} else {
					GL11.glDisable(GL11.GL_BLEND);
				}
				GL11.glDisable(GL11.GL_DEPTH_TEST);
				GL11.glDisable(GL11.GL_CULL_FACE);
				GL11.glDisable(GL11.GL_SCISSOR_TEST);
				GL11.glDisable(GL11.GL_ALPHA_TEST);
				GL11.glDisable(GL11.GL_STENCIL_TEST);
				GL11.glColorMask(true, true, true, true);
				GL20.glUseProgram(program);
				GL20.glUniform2f(scaleUniform, sw / (float) dw, sh / (float) dh);
				GL20.glUniform2i(limitUniform, sw - 1, sh - 1);
				GL11.glBindTexture(GL11.GL_TEXTURE_2D, srcTex);
				GL30.glBindVertexArray(vao);
				GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
				return true;
			} finally {
				GL30.glBindVertexArray(prevVao);
				GL20.glUseProgram(prevProgram);
				GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
				GL13.glActiveTexture(prevActive);
				GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
				GL11.glViewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
				toggle(GL11.GL_BLEND, blend);
				if (over) {
					GL14.glBlendFuncSeparate(srcRgb, dstRgb, srcA, dstA);
				}
				toggle(GL11.GL_DEPTH_TEST, depth);
				toggle(GL11.GL_CULL_FACE, cull);
				toggle(GL11.GL_SCISSOR_TEST, scissor);
				toggle(GL11.GL_ALPHA_TEST, alpha);
				toggle(GL11.GL_STENCIL_TEST, stencil);
				GL11.glColorMask(mask.get(0) != 0, mask.get(1) != 0, mask.get(2) != 0, mask.get(3) != 0);
			}
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint Visual Polish: Render quality is off for this session", e);
			return false;
		}
	}

	/** Whether the resolve failed and was turned off for the session. */
	public static boolean failed() {
		return failed || !ShaderSupport189.usable();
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
		int vs = shader(GL20.GL_VERTEX_SHADER, com.flintclient.client.control.fx.ClarityShader.VERTEX);
		int fs = shader(GL20.GL_FRAGMENT_SHADER, FRAGMENT);
		int p = GL20.glCreateProgram();
		GL20.glAttachShader(p, vs);
		GL20.glAttachShader(p, fs);
		GL30.glBindFragDataLocation(p, 0, "color");
		GL20.glLinkProgram(p);
		GL20.glDeleteShader(vs);
		GL20.glDeleteShader(fs);
		if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == 0) {
			String log = GL20.glGetProgramInfoLog(p, 4096);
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
			String log = GL20.glGetShaderInfoLog(s, 4096);
			GL20.glDeleteShader(s);
			throw new IllegalStateException("Render quality's shader didn't compile: " + log);
		}
		return s;
	}
}
