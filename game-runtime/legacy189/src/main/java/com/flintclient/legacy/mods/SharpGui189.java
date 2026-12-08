package com.flintclient.legacy.mods;

import com.flintclient.legacy.GuiScale189;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.pipeline.RenderTarget;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * Sharp half-step GUI scales on 1.8.9. At the GUI Scale module's 1.5, 2.5 and 3.5 ({@link GuiScale189}) Minecraft's pixel-art
 * GUI drawn straight at the fraction comes out uneven (at 2.5 one texel is 2 window pixels, the next 3): jagged text and icons.
 * Instead the HUD and the open screen are drawn at the next whole scale (3 for 2.5) into a target {@code guiWidth * 3} x {@code
 * guiHeight * 3} pixels, larger than the window, and shrunk onto the window by {@link SuperSampleGl189}'s exact area filter,
 * blended over the world. Never the other way round (a smaller target stretched up is soft everywhere).
 *
 * <p>Nothing else changes: the GUI's projection stays in GUI units (only the viewport is the target's), so layout and mouse
 * positions are exactly as before. The target holds premultiplied colour: it starts clear (0, 0, 0, 0) and while the pass runs
 * every blend writes the alpha channel as {@code ONE, ONE_MINUS_SRC_ALPHA} ({@code mixin.SharpGuiGlState189Mixin}), so it
 * holds how much of each pixel the GUI covers and goes over the world with {@code ONE, ONE_MINUS_SRC_ALPHA}.
 *
 * <p>What is drawn in window pixels goes straight onto the window, in order (what the GUI drew before it is shrunk there
 * first): Flint's own drawing ({@code Frame.beginPixels}, {@code ui.Gfx}: the Right Shift menu, Flint screens, Flint's
 * crosshair and waypoints) and Minecraft's crosshair (it inverts the colour behind it, which a separate target can't). A
 * viewport set in window pixels while the target is bound (the enchanting table's book) is scaled to it.
 *
 * <p>Off at whole scales (no pass, no GL), without framebuffers ({@code fboEnable:false} or a GPU without them: Minecraft draws
 * straight to the window there), unless {@code -Dflint.sharpGui=true} (off by default), and for the session after a failure. Nothing is asked of GL
 * during a frame: the state the pass puts back is noted as Minecraft sets it. Render thread.
 */
public final class SharpGui189 {
	private static RenderTarget big;
	private static RenderTarget main;
	private static int bigW;
	private static int bigH;
	/** The pass runs this frame (between {@link #begin} and {@link #end}). */
	private static boolean active;
	/** The larger target is bound now (false inside a window-pixel segment). */
	private static boolean onBig;
	/** How deep window-pixel drawing is nested now ({@link #windowBegin}). */
	private static int windowDepth;
	/** The alpha blend factors Minecraft asked for last (put back at the end of the pass). */
	private static int askedSrcAlpha = GL11.GL_ONE;
	private static int askedDstAlpha = GL11.GL_ZERO;
	private static boolean failed;
	/**
	 * GL state as GlStateManager and GLX last sent it ({@code SharpGuiGlState189Mixin}, {@code SharpGuiGlx189Mixin} note each
	 * call that reaches GL): the colour blend factors, the clear colour and the framebuffer bound for drawing.
	 */
	private static int glSrcRgb = GL11.GL_ONE;
	private static int glDstRgb = GL11.GL_ZERO;
	private static float clearR;
	private static float clearG;
	private static float clearB;
	private static float clearA;
	private static int boundFbo;
	/** GL_MAX_TEXTURE_SIZE, asked once. */
	private static int maxTexture;

	/** QA: passes run, and shrinks drawn (segments included). */
	public static int qaPasses;
	public static int qaShrinks;
	/** QA: GPU-free CPU time of the last frame's pass (nanoseconds; begin, segments and end). */
	public static long qaNanos;
	/** QA: Flint clips set while the larger target was bound (scaled to it). */
	public static int qaClips;
	/** QA: the pass switched off at run time (frame-time comparisons in one session). */
	private static boolean qaOff;

	/** QA: switches the pass off ({@code true}) or back on; returns {@link #debug}. */
	public static String qaOff(boolean off) {
		qaOff = off;
		return debug();
	}
	private static long frameNanos;

	private SharpGui189() {
	}

	/** The larger target's size along one axis: the window's exact GUI size ({@code pixels / scale}) at the whole scale. */
	public static int targetSize(int pixels, double scale, int whole) {
		return Math.max(1, (int) Math.round(pixels / scale * whole));
	}

	/** Whether the pass runs now (a GUI drawn into the larger target this frame). */
	public static boolean active() {
		return active;
	}

	/** Whether blends write the target's coverage now ({@code SharpGuiGlState189Mixin}). */
	public static boolean blendsCoverage() {
		return active;
	}

	/** Notes the alpha factors Minecraft asked for (the mixin writes the target's own while the pass runs). */
	public static void askedAlpha(int src, int dst) {
		askedSrcAlpha = src;
		askedDstAlpha = dst;
	}

	/** Notes the colour blend factors sent to GL. */
	public static void blendRgb(int src, int dst) {
		glSrcRgb = src;
		glDstRgb = dst;
	}

	/** Notes the clear colour sent to GL. */
	public static void clearColor(float r, float g, float b, float a) {
		clearR = r;
		clearG = g;
		clearB = b;
		clearA = a;
	}

	/** Notes a framebuffer bound through GLX (every RenderTarget bind goes there). */
	public static void boundFramebuffer(int target, int fbo) {
		if (target == GL30.GL_FRAMEBUFFER || target == GL30.GL_DRAW_FRAMEBUFFER) {
			boundFbo = fbo;
		}
	}

	/** The clip Flint's own code last set in window pixels ({@link #scissor}): set again for the bound target after a switch. */
	private static final com.flintclient.client.render.SharpScissor CLIP = new com.flintclient.client.render.SharpScissor();
	private static final int[] CLIP_BOX = new int[4];

	/** Whether the larger target is the framebuffer bound now. */
	private static boolean bigBound() {
		return active && onBig && big != null && boundFbo == big.frameBufferId;
	}

	/**
	 * A clip (scissor box) Flint's own code sets in window pixels ({@code glScissor}'s arguments): scaled to the larger target while
	 * it is bound, as given otherwise, and noted so a switch of target sets it again. Vanilla 1.8.9 never clips; another mod's raw
	 * {@code glScissor} is left as it is (it lands 1.2x off inside the target at 2.5).
	 */
	public static void scissor(int x, int y, int w, int h) {
		CLIP.set(x, y, w, h);
		if (bigBound()) {
			qaClips++;
			Minecraft mc = Minecraft.getInstance();
			com.flintclient.client.render.SharpScissor.scale(x, y, w, h, bigW / (double) Math.max(1, mc.width),
				bigH / (double) Math.max(1, mc.height), CLIP_BOX);
			GL11.glScissor(CLIP_BOX[0], CLIP_BOX[1], CLIP_BOX[2], CLIP_BOX[3]);
		} else {
			GL11.glScissor(x, y, w, h);
		}
	}

	/** Flint's code switched its clip off: nothing to set again on a switch. */
	public static void scissorOff() {
		CLIP.clear();
	}

	/** After a switch of target: Flint's clip, if on, set again in the bound target's pixels. */
	private static void clipAgain() {
		Minecraft mc = Minecraft.getInstance();
		if (CLIP.forTarget(bigBound(), bigW, bigH, mc.width, mc.height, CLIP_BOX)) {
			GL11.glScissor(CLIP_BOX[0], CLIP_BOX[1], CLIP_BOX[2], CLIP_BOX[3]);
		}
	}

	/**
	 * A viewport Minecraft sets in window pixels: scaled to the larger target while it is bound (the enchanting table's book),
	 * unchanged otherwise.
	 */
	public static void viewport(int x, int y, int w, int h) {
		if (bigBound()) {
			Minecraft mc = Minecraft.getInstance();
			double kx = bigW / (double) Math.max(1, mc.width);
			double ky = bigH / (double) Math.max(1, mc.height);
			int x0 = (int) Math.round(x * kx);
			int y0 = (int) Math.round(y * ky);
			GL11.glViewport(x0, y0, (int) Math.round((x + w) * kx) - x0, (int) Math.round((y + h) * ky) - y0);
			return;
		}
		GL11.glViewport(x, y, w, h);
	}

	/** Before the HUD or a screen is drawn: at a half-step GUI scale, the GUI goes into the larger target from here. */
	public static void begin() {
		if (active || failed || qaOff || !com.flintclient.client.render.SharpGui.enabled()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		double scale = GuiScale189.fractional();
		int whole = com.flintclient.client.render.SharpGui.drawScale(scale);
		// No framebuffers (fboEnable:false, or a GPU without them): Minecraft draws straight to the window, there is nothing to bind.
		if (whole == 0 || mc.width <= 0 || mc.height <= 0 || SuperSampleGl189.failed() || !GLX.useFbo()) {
			free();
			return;
		}
		long t0 = System.nanoTime();
		frameNanos = 0;
		try {
			int w = targetSize(mc.width, scale, whole);
			int h = targetSize(mc.height, scale, whole);
			if (maxTexture == 0) {
				maxTexture = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
			}
			if (w > maxTexture || h > maxTexture) {
				free();
				return;
			}
			main = mc.getRenderTarget();
			if (main == null || main.frameBufferId < 0) {
				free();
				return;
			}
			// The GUI starts on a depth buffer of its own: Minecraft's (the world's depth) is cleared as setupGuiState would.
			GlStateManager.depthMask(true);
			GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
			if (big == null || bigW != w || bigH != h) {
				create(w, h);
				org.apache.logging.log4j.LogManager.getLogger("Flint").info("Flint: sharp GUI target " + w + "x" + h + " (GUI scale " + scale + " drawn at " + whole + ")");
			}
			bindBig(true);
			active = true;
			onBig = true;
			windowDepth = 0;
			clipAgain();
			// The target's coverage from here: alpha blends as ONE, ONE_MINUS_SRC_ALPHA.
			GLX.blendFuncSeparate(glSrcRgb, glDstRgb, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
			qaPasses++;
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		} finally {
			frameNanos += System.nanoTime() - t0;
		}
	}

	/**
	 * Makes the larger target ({@code w} x {@code h}) and checks it once: a framebuffer, complete, and no GL error while it was
	 * made. Anything else throws (the pass is off for the session).
	 */
	private static void create(int w, int h) {
		RenderTarget old = big;
		big = null;
		bigW = 0;
		bigH = 0;
		if (old != null) {
			old.destroyBuffers();
		}
		for (int i = 0; i < 16 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) {
			// errors left by earlier drawing are not the target's
		}
		RenderTarget made = new RenderTarget(w, h, true);
		if (made.frameBufferId < 0) {
			made.destroyBuffers();
			throw new IllegalStateException("the sharp GUI target has no framebuffer");
		}
		made.setFilterMode(GL11.GL_NEAREST);
		GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, made.frameBufferId);
		int status = GLX.checkFramebufferStatus(GLX.GL_FRAMEBUFFER);
		int error = GL11.glGetError();
		if (status != GLX.GL_FRAMEBUFFER_COMPLETE || error != GL11.GL_NO_ERROR) {
			made.destroyBuffers();
			throw new IllegalStateException("the sharp GUI target is unusable (status " + status + ", GL error " + error + ")");
		}
		big = made;
		bigW = w;
		bigH = h;
	}

	/** The larger target bound with its viewport; cleared to (0, 0, 0, 0) ({@code depth}: its depth too). */
	private static void bindBig(boolean depth) {
		GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, big.frameBufferId);
		GL11.glViewport(0, 0, bigW, bigH);
		float r = clearR;
		float g = clearG;
		float b = clearB;
		float a = clearA;
		GlStateManager.clearColor(0, 0, 0, 0);
		GlStateManager.colorMask(true, true, true, true);
		if (depth) {
			GlStateManager.depthMask(true);
		}
		GlStateManager.clear(depth ? GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT : GL11.GL_COLOR_BUFFER_BIT);
		GlStateManager.clearColor(r, g, b, a);
	}

	/** What the GUI drew so far, shrunk over Minecraft's target (which is bound afterwards, at the window's size). */
	private static void shrink() {
		SuperSampleGl189.resolve(big.colorTextureId, bigW, bigH, main.colorTextureId, main.width, main.height, true);
		qaShrinks++;
		main.bindWrite(true);
	}

	/** Window-pixel drawing begins (Flint's, or Minecraft's crosshair): what the GUI drew so far goes onto the window first. */
	public static void windowBegin() {
		if (!active) {
			return;
		}
		if (windowDepth++ == 0 && onBig) {
			long t0 = System.nanoTime();
			try {
				shrink();
				onBig = false;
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

	/** The GUI is drawn (the screen, or the HUD with no screen): shrunk onto the window, Minecraft's target bound again. */
	public static void end() {
		if (!active) {
			return;
		}
		long t0 = System.nanoTime();
		active = false;
		try {
			if (onBig) {
				SuperSampleGl189.resolve(big.colorTextureId, bigW, bigH, main.colorTextureId, main.width, main.height, true);
				qaShrinks++;
			}
			onBig = false;
			main.bindWrite(true);
			clipAgain();
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		} finally {
			onBig = false;
			windowDepth = 0;
			GLX.blendFuncSeparate(glSrcRgb, glDstRgb, askedSrcAlpha, askedDstAlpha);
			qaNanos = frameNanos + System.nanoTime() - t0;
		}
	}

	private static void fail(Throwable e) {
		failed = true;
		active = false;
		onBig = false;
		windowDepth = 0;
		org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint: sharp half-step GUI scaling is off for this session", e);
		try {
			GLX.blendFuncSeparate(glSrcRgb, glDstRgb, askedSrcAlpha, askedDstAlpha);
			free();
			RenderTarget target = Minecraft.getInstance().getRenderTarget();
			if (target != null) {
				target.bindWrite(true);
			}
		} catch (RuntimeException | LinkageError ignored) {
			// the window's framebuffer stays bound
		}
	}

	private static void free() {
		if (big != null) {
			RenderTarget old = big;
			big = null;
			bigW = 0;
			bigH = 0;
			old.destroyBuffers();
			Minecraft.getInstance().getRenderTarget().bindWrite(true);
		}
	}

	/** QA: the pass's state now. */
	public static String debug() {
		return "active=" + active + " failed=" + failed + " fbo=" + GLX.useFbo() + " big=" + (big == null ? "none" : bigW + "x" + bigH)
			+ " passes=" + qaPasses + " shrinks=" + qaShrinks + " clipsScaled=" + qaClips + " cpu=" + qaNanos / 1000 + "us";
	}
}
