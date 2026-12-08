package com.flintclient.client.control.fx;

import com.flintclient.client.platform.GuiSharp;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Sharp half-step GUI scales on Minecraft 1.19.x, which draws its GUI at once (no GuiRenderer). At the GUI Scale module's 1.5,
 * 2.5 and 3.5 ({@link GuiSharp}) the HUD and the open screen are drawn at the next whole scale (3 for 2.5) into a target
 * {@code guiWidth * 3} x {@code guiHeight * 3} pixels, larger than the window, and shrunk onto the window by the exact area
 * filter {@link SuperSampleGl#composite} uses (its own copy, set up through GlStateManager so nothing is asked of GL), over the
 * world. The GUI's projection stays in GUI units (only the viewport is
 * the target's), so layout and mouse positions are exactly as before.
 *
 * <p>The target holds premultiplied colour: cleared to (0, 0, 0, 0), and while the pass runs every blend writes alpha as
 * {@code ONE, ONE_MINUS_SRC_ALPHA} ({@code mixin.feature.SharpGuiGlStateMixin}). Window-pixel drawing goes straight onto the
 * window, in order (what the GUI drew so far is shrunk there first): Flint's own frames ({@link GuiSharp.Segments}) and the
 * crosshair (it inverts what is behind it). Viewports and scissor boxes set in window pixels while the target is bound are
 * scaled to it.
 *
 * <p>Nothing at whole scales, under VulkanMod (GuiSharp.drawScale is 0 there: no GL call at all), with
 * unless {@code -Dflint.sharpGui=true} (off by default), and after a failure (the session goes back to drawing straight at the fraction). Render thread.
 */
public final class SharpGui119 implements GuiSharp.Segments {
	private static final SharpGui119 SEGMENTS = new SharpGui119();
	private static RenderTarget big;
	private static RenderTarget main;
	private static int bigW;
	private static int bigH;
	private static boolean active;
	private static boolean onBig;
	private static int windowDepth;
	private static int askedSrcAlpha = GL11.GL_ONE;
	private static int askedDstAlpha = GL11.GL_ZERO;

	/** QA: passes run and shrinks drawn; the last frame's CPU time in the pass (ns). */
	public static int qaPasses;
	public static int qaShrinks;
	public static long qaNanos;
	/** QA: the pass switched off at run time (frame-time comparisons in one session). */
	private static boolean qaOff;

	/** QA: switches the pass off ({@code true}) or back on; returns {@link #debug}. */
	public static String qaOff(boolean off) {
		qaOff = off;
		return debug();
	}
	private static long frameNanos;

	private SharpGui119() {
	}

	/** Whether the GUI goes into the larger target this frame. */
	public static boolean active() {
		return active;
	}

	public static void askedAlpha(int src, int dst) {
		askedSrcAlpha = src;
		askedDstAlpha = dst;
	}

	/**
	 * The colour blend factors in GL now, as GlStateManager last set them ({@code SharpGuiGlStateMixin} notes every blend call
	 * that reaches GL): the pass sets and puts back the alpha factors without asking GL (a query stalls the driver).
	 */
	private static int glSrcRgb = GL11.GL_ONE;
	private static int glDstRgb = GL11.GL_ZERO;
	/** The framebuffer bound for drawing now, as GlStateManager last bound it (noted by the mixin, never asked of GL). */
	private static int boundFbo;
	/** Something was drawn into the larger target since it was last cleared (a shrink of a clear target is skipped). */
	private static boolean dirty;
	private static int maxTexture;
	private static int program;
	private static int scaleUniform;
	private static int limitUniform;
	private static int vao;

	/** GL state as GlStateManager last set it ({@code SharpGuiGlStateMixin}): what a shrink changes is put back from here. */
	public static final class GlState {
		public boolean scissor;
		public boolean depth;
		public boolean cull;
		public boolean blend;
		public int program;
	}

	public static final GlState STATE = new GlState();
	/** The clip Minecraft last gave in window pixels: set again for whichever target is bound after a switch. */
	public static final com.flintclient.client.render.SharpScissor CLIP = new com.flintclient.client.render.SharpScissor();
	private static final int[] CLIP_BOX = new int[4];

	/** After a switch of target: the clip set again in the bound target's pixels (a box set before is in the old one's). */
	private static void clipAgain() {
		Window window = Minecraft.getInstance().getWindow();
		if (CLIP.forTarget(bigBound(), bigW, bigH, window.getWidth(), window.getHeight(), CLIP_BOX)) {
			GL11.glScissor(CLIP_BOX[0], CLIP_BOX[1], CLIP_BOX[2], CLIP_BOX[3]); // straight to GL: the box is already the target's
		}
	}

	public static void blendRgb(int src, int dst) {
		glSrcRgb = src;
		glDstRgb = dst;
	}

	public static void boundFramebuffer(int target, int fbo) {
		if (target == GL30.GL_FRAMEBUFFER || target == GL30.GL_DRAW_FRAMEBUFFER) {
			boundFbo = fbo;
		}
	}

	/** A draw call (VertexBuffer.draw): while the larger target is bound, it now holds something to shrink. */
	public static void drew() {
		if (active && onBig) {
			dirty = true;
		}
	}

	/** Whether the larger target is the one bound now (viewports and scissor boxes in window pixels are scaled to it). */
	private static boolean bigBound() {
		return active && onBig && big != null && boundFbo == big.frameBufferId;
	}

	/** A viewport or scissor box Minecraft gives in window pixels, scaled to the larger target while it is bound. */
	public static int[] toTarget(int x, int y, int w, int h, int[] out) {
		if (bigBound()) {
			Window window = Minecraft.getInstance().getWindow();
			return com.flintclient.client.render.SharpScissor.scale(x, y, w, h, bigW / (double) Math.max(1, window.getWidth()),
				bigH / (double) Math.max(1, window.getHeight()), out);
		}
		out[0] = x;
		out[1] = y;
		out[2] = w;
		out[3] = h;
		return out;
	}

	/** Once the GUI's projection is set, before the HUD and the screen: at a half step, the GUI goes into the larger target. */
	public static void begin() {
		int whole = qaOff ? 0 : GuiSharp.drawScale();
		Minecraft mc = Minecraft.getInstance();
		Window window = mc.getWindow();
		if (whole == 0 || window.getWidth() <= 0 || window.getHeight() <= 0) {
			free();
			return;
		}
		long t0 = System.nanoTime();
		frameNanos = 0;
		try {
			double scale = window.getGuiScale();
			int w = Math.max(1, (int) Math.round(window.getWidth() / scale * whole));
			int h = Math.max(1, (int) Math.round(window.getHeight() / scale * whole));
			if (maxTexture == 0) {
				maxTexture = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
			}
			if (w > maxTexture || h > maxTexture) {
				free();
				return;
			}
			main = mc.getMainRenderTarget();
			if (big == null || bigW != w || bigH != h) {
				if (big != null) {
					big.destroyBuffers();
				}
				big = new TextureTarget(w, h, true, Minecraft.ON_OSX);
				bigW = w;
				bigH = h;
				com.flintclient.client.FlintLog.LOGGER.info("Flint: sharp GUI target {}x{} (GUI scale {} drawn at {})", w, h, scale, whole);
			}
			bindBig(true);
			active = true;
			onBig = true;
			windowDepth = 0;
			clipAgain();
			GuiSharp.segments(SEGMENTS);
			GlStateManager.glBlendFuncSeparate(glSrcRgb, glDstRgb, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
			qaPasses++;
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		} finally {
			frameNanos += System.nanoTime() - t0;
		}
	}

	/** The larger target bound with its viewport, cleared to (0, 0, 0, 0) ({@code depth}: its depth too). */
	private static void bindBig(boolean depth) {
		GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, big.frameBufferId);
		GL11.glViewport(0, 0, bigW, bigH);
		if (!dirty && !depth) {
			return; // still clear
		}
		// Minecraft sets the clear colour before each clear of its own; the window's target is cleared each frame with it.
		GlStateManager._clearColor(0, 0, 0, 0);
		GlStateManager._colorMask(true, true, true, true);
		if (depth) {
			GlStateManager._depthMask(true);
		}
		GlStateManager._clear(depth ? GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT : GL11.GL_COLOR_BUFFER_BIT, false);
		dirty = false;
	}

	/**
	 * What the GUI drew so far, shrunk over Minecraft's target by the exact area filter (premultiplied over), which is left bound
	 * at the window's size. Every state goes through GlStateManager's own setters (its caches stay right; nothing is asked of GL),
	 * and what it changes is put back after from GlStateManager's known values: tests, blend, program, texture (the vertex array
	 * is unbound, as Minecraft's draws expect).
	 */
	private static void shrink() {
		// What the shrink changes, as GlStateManager holds it now: put back after (nothing asked of GL).
		boolean scissor = STATE.scissor;
		boolean depth = STATE.depth;
		boolean cull = STATE.cull;
		boolean blend = STATE.blend;
		int program = STATE.program;
		int srcRgb = glSrcRgb;
		int dstRgb = glDstRgb;
		int srcAlpha = askedSrcAlpha;
		int dstAlpha = askedDstAlpha;
		setUp();
		int activeTexture = GlStateManager._getActiveTexture();
		GlStateManager._activeTexture(GL13.GL_TEXTURE0);
		int texture = GlStateManager._getTextureId(0);
		GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, main.frameBufferId);
		GL11.glViewport(0, 0, main.width, main.height);
		GlStateManager._disableDepthTest();
		GlStateManager._disableCull();
		GlStateManager._disableScissorTest();
		GlStateManager._colorMask(true, true, true, true);
		GlStateManager._enableBlend();
		GlStateManager._blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager._glUseProgram(SharpGui119.program);
		GL20.glUniform2f(scaleUniform, bigW / (float) main.width, bigH / (float) main.height);
		GL20.glUniform2i(limitUniform, bigW - 1, bigH - 1);
		GlStateManager._bindTexture(big.getColorTextureId());
		GlStateManager._glBindVertexArray(vao);
		GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
		GlStateManager._glBindVertexArray(0);
		com.mojang.blaze3d.vertex.BufferUploader.invalidate();
		GlStateManager._glUseProgram(program);
		GlStateManager._bindTexture(texture);
		GlStateManager._activeTexture(activeTexture);
		if (depth) {
			GlStateManager._enableDepthTest();
		}
		if (cull) {
			GlStateManager._enableCull();
		}
		if (scissor) {
			GlStateManager._enableScissorTest();
		}
		if (!blend) {
			GlStateManager._disableBlend();
		}
		GlStateManager._blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
		qaShrinks++;
	}

	private static final String FRAGMENT = "#version 150\n"
		+ "uniform sampler2D src;\n"
		+ "uniform vec2 scale;\n"
		+ "uniform ivec2 limit;\n"
		+ "out vec4 color;\n"
		+ "void main() {\n"
		+ "    vec2 o = floor(gl_FragCoord.xy);\n"
		+ "    vec2 a = o * scale;\n"
		+ "    vec2 b = (o + 1.0) * scale;\n"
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
		+ "            sum += texelFetch(src, clamp(ivec2(x0 + i, y0 + j), ivec2(0), limit), 0) * w;\n"
		+ "            total += w;\n"
		+ "        }\n"
		+ "    }\n"
		+ "    color = sum / max(total, 1e-6);\n"
		+ "}\n";

	/** The area filter's program (made once). */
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
			throw new IllegalStateException("the sharp GUI shader didn't link: " + log);
		}
		GlStateManager._glUseProgram(p);
		GL20.glUniform1i(GL20.glGetUniformLocation(p, "src"), 0);
		GlStateManager._glUseProgram(0);
		scaleUniform = GL20.glGetUniformLocation(p, "scale");
		limitUniform = GL20.glGetUniformLocation(p, "limit");
		vao = GL30.glGenVertexArrays();
		program = p;
	}

	private static int shader(int type, String source) {
		int sh = GL20.glCreateShader(type);
		GL20.glShaderSource(sh, source);
		GL20.glCompileShader(sh);
		if (GL20.glGetShaderi(sh, GL20.GL_COMPILE_STATUS) == 0) {
			String log = GL20.glGetShaderInfoLog(sh);
			GL20.glDeleteShader(sh);
			throw new IllegalStateException("the sharp GUI shader didn't compile: " + log);
		}
		return sh;
	}

	@Override
	public void flintBegins(Object graphics) {
		windowBegin();
	}

	@Override
	public void flintEnds(Object graphics) {
		windowEnd();
	}

	/** Window-pixel drawing begins: what the GUI drew so far goes onto the window, which is bound for it. */
	public static void windowBegin() {
		if (!active) {
			return;
		}
		if (windowDepth++ == 0 && onBig) {
			long t0 = System.nanoTime();
			try {
				if (dirty) {
					shrink();
				}
				onBig = false;
				main.bindWrite(true);
				clipAgain();
			} catch (RuntimeException | LinkageError e) {
				fail(e);
			} finally {
				frameNanos += System.nanoTime() - t0;
			}
		}
	}

	/** The outermost window-pixel drawing ended: the GUI goes back into the (cleared) larger target. */
	public static void windowEnd() {
		if (!active || windowDepth <= 0) {
			return;
		}
		if (--windowDepth == 0 && !onBig) {
			long t0 = System.nanoTime();
			try {
				bindBig(false);
				onBig = true;
				clipAgain();
			} catch (RuntimeException | LinkageError e) {
				fail(e);
			} finally {
				frameNanos += System.nanoTime() - t0;
			}
		}
	}

	/** The GUI is drawn: shrunk onto the window, Minecraft's target bound again. */
	public static void end() {
		if (!active) {
			return;
		}
		long t0 = System.nanoTime();
		active = false;
		GuiSharp.segments(null);
		try {
			if (onBig && dirty) {
				shrink();
			}
			onBig = false;
			main.bindWrite(true);
			clipAgain();
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		} finally {
			onBig = false;
			windowDepth = 0;
			GlStateManager.glBlendFuncSeparate(glSrcRgb, glDstRgb, askedSrcAlpha, askedDstAlpha);
			qaNanos = frameNanos + System.nanoTime() - t0;
		}
	}

	private static void fail(Throwable e) {
		active = false;
		onBig = false;
		windowDepth = 0;
		GuiSharp.segments(null);
		GuiSharp.fail(e);
		try {
			if (main != null) {
				main.bindWrite(true);
			}
		} catch (RuntimeException | LinkageError ignored) {
			// the window's framebuffer stays bound
		}
	}

	private static void free() {
		if (big != null) {
			big.destroyBuffers();
			big = null;
			bigW = 0;
			bigH = 0;
			Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
		}
	}

	/** QA: the pass's state now. */
	public static String debug() {
		return "active=" + active + " failed=" + GuiSharp.failed() + " big=" + (big == null ? "none" : bigW + "x" + bigH) + " passes=" + qaPasses
			+ " shrinks=" + qaShrinks + " cpu=" + qaNanos / 1000 + "us";
	}
}
