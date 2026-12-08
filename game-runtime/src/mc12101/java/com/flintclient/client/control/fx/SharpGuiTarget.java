package com.flintclient.client.control.fx;

import com.flintclient.client.platform.GuiSharp;
import com.flintclient.client.render.SharpGui;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.BufferUploader;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

/**
 * Sharp half-step GUI scaling on Minecraft 1.21.1 ({@link SharpGui}, {@link GuiSharp}), where the GUI draws at once rather than
 * in batches: at 0.5, 1.5, 2.5 or 3.5 the GUI pass draws into a target the next whole scale's size ({@code window / scale *
 * whole}: 2304x1296 for 1920x1080 at 2.5), bound in place of Minecraft's own while the GUI draws ({@code
 * mixin.feature.SharpGuiMixin}), and the area filter shrinks it onto the window at the end. Flint's own drawing (its frames, via
 * {@link GuiSharp.Segments}), the crosshair (it inverts what is behind it) and Minecraft's menu blur go to the window: what the
 * target holds so far is shrunk there first, then drawing goes back into the target. The target keeps its depth across the
 * switches, so later GUI pieces still sort against earlier ones. Nothing at a whole scale or under VulkanMod. Render thread.
 */
public final class SharpGuiTarget {
	private static RenderTarget big;
	private static boolean active;
	/** Whether drawing goes into the target now (else onto the window). */
	private static boolean intoBig;
	/** Something was drawn into the target since it was last shrunk (a shrink of nothing is skipped). */
	private static boolean dirty;
	private static final GuiSharp.Segments SEGMENTS = new GuiSharp.Segments() {
		@Override
		public void flintBegins(Object graphics) {
			toWindow();
		}

		@Override
		public void flintEnds(Object graphics) {
			toTarget();
		}
	};

	/**
	 * The GUI clip last given in window pixels ({@code mixin.feature.SharpGuiScissorMixin}; cleared when the GUI turns its clip
	 * off). GL keeps the box across a switch of target, in the old target's pixels, so after every switch it is set again for the
	 * bound one while the scissor test is on ({@link #scissor}, from the state notes).
	 */
	public static final com.flintclient.client.render.SharpScissor CLIP = new com.flintclient.client.render.SharpScissor();
	private static final int[] CLIP_BOX = new int[4];

	private SharpGuiTarget() {
	}

	/** A clip in window pixels scaled to the target's pixels (into a shared array: use it at once). */
	public static int[] scaledClip(int x, int y, int w, int h) {
		return com.flintclient.client.render.SharpScissor.scale(x, y, w, h, clipScaleX(), clipScaleY(), CLIP_BOX);
	}

	/** After a switch of target: the clip's box set again in the bound target's pixels (the test itself is left as noted). */
	private static void clipAgain() {
		if (big == null || !scissor) {
			return;
		}
		Window window = Minecraft.getInstance().getWindow();
		if (CLIP.forTarget(intoBig, big.width, big.height, window.getWidth(), window.getHeight(), CLIP_BOX)) {
			// Straight to GL: the box is already in the bound target's pixels (the GUI clip mixin must not scale it again).
			GlStateManager._scissorBox(CLIP_BOX[0], CLIP_BOX[1], CLIP_BOX[2], CLIP_BOX[3]);
		}
	}

	/** The GUI pass starts (Minecraft's target bound, the GUI projection set). */
	public static void begin() {
		active = false;
		// For good: Flint's frames switch targets here rather than marking their draws with a clip (no-ops outside the pass).
		GuiSharp.segments(SEGMENTS);
		int whole = GuiSharp.drawScale();
		if (whole <= 0) {
			return;
		}
		try {
			Window window = Minecraft.getInstance().getWindow();
			double scale = window.getGuiScale();
			if (!(scale > 0)) {
				return;
			}
			int w = (int) Math.round(window.getWidth() / scale * whole);
			int h = (int) Math.round(window.getHeight() / scale * whole);
			if (w <= window.getWidth() || h <= window.getHeight()) {
				return;
			}
			if (big == null) {
				big = new TextureTarget(w, h, true, Minecraft.ON_OSX);
				big.setClearColor(0F, 0F, 0F, 0F);
			} else if (big.width != w || big.height != h) {
				big.resize(w, h, Minecraft.ON_OSX);
			}
			big.clear(Minecraft.ON_OSX); // colour to transparent, depth to far (it unbinds)
			big.bindWrite(true);
			active = true;
			intoBig = true;
			dirty = false;
			clipAgain();
		} catch (RuntimeException | LinkageError e) {
			GuiSharp.fail(e);
			Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
		}
	}

	/** The GUI pass ended (everything drawn): the target shrunk onto the window, Minecraft's target bound again. */
	public static void end() {
		if (!active) {
			return;
		}
		toWindow(false); // the target is cleared when the next pass begins
		active = false;
		GuiSharp.frameTimed();
		GuiSharp.newFrame();
	}

	/** What follows draws onto the window (a Flint frame, the crosshair, the menu blur): the target so far shrunk there first. */
	public static void toWindow() {
		toWindow(true);
	}

	private static void toWindow(boolean clear) {
		if (!active || !intoBig) {
			return;
		}
		flushBatches();
		intoBig = false;
		RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
		boolean drawn = dirty;
		dirty = false;
		if (drawn && (!composite(main) || clear && !SuperSampleGl.clear(big.getColorTextureId()))) {
			GuiSharp.fail(new IllegalStateException("the GUI filter couldn't run"));
			active = false;
		}
		main.bindWrite(true);
		clipAgain();
	}

	/** What follows draws into the target again. */
	public static void toTarget() {
		if (!active || intoBig) {
			return;
		}
		flushBatches();
		intoBig = true;
		big.bindWrite(true);
		clipAgain();
	}

	/** After Minecraft's menu blur, which binds its own target again: back into the target if the GUI was drawing there. */
	public static void afterBlur() {
		if (active && !intoBig && blurTook) {
			blurTook = false;
			toTarget();
		}
	}

	private static boolean blurTook;

	/** Before Minecraft's menu blur: it blurs the window, so everything drawn so far goes there. */
	public static void beforeBlur() {
		if (active && intoBig) {
			toWindow();
			blurTook = true;
		}
	}

	/** Whether drawing goes into the target now: clips are converted to its pixels. */
	public static boolean drawingIntoTarget() {
		return active && intoBig;
	}

	/** The target's width over the window's (clips are scaled by it). */
	public static float clipScaleX() {
		return big == null ? 1F : (float) big.width / Minecraft.getInstance().getWindow().getWidth();
	}

	/** The target's height over the window's. */
	public static float clipScaleY() {
		return big == null ? 1F : (float) big.height / Minecraft.getInstance().getWindow().getHeight();
	}

	/** A draw call ({@code mixin.feature.SharpGuiDrawNoteMixin}): while the target is bound, it now holds something to shrink. */
	public static void drew() {
		if (active && intoBig) {
			dirty = true;
		}
	}

	// The state GL holds, as callers last asked the state manager for it ({@code mixin.feature.SharpGuiStateNoteMixin}; GL's
	// defaults to begin with): the filter puts it back after its draw without asking GL.
	public static boolean blend;
	public static boolean depth;
	public static boolean cull;
	public static boolean scissor;
	public static int colorMask = 15;
	public static int blendEquation = GL14.GL_FUNC_ADD;
	private static int srcRgb = GL11.GL_ONE;
	private static int dstRgb = GL11.GL_ZERO;
	private static int srcAlpha = GL11.GL_ONE;
	private static int dstAlpha = GL11.GL_ZERO;

	/** Notes a blend function asked of the state manager. */
	public static void blendFunc(int sRgb, int dRgb, int sAlpha, int dAlpha) {
		srcRgb = sRgb;
		dstRgb = dRgb;
		srcAlpha = sAlpha;
		dstAlpha = dAlpha;
	}

	/**
	 * The target shrunk over Minecraft's ({@code main}, left bound at its size) by the area filter, premultiplied over: every
	 * state through the state manager (its caches stay right) and put back from what was noted, nothing asked of GL.
	 */
	private static boolean composite(RenderTarget main) {
		long t0 = GuiSharp.timing() ? System.nanoTime() : 0;
		int program = SuperSampleGl.filterProgram();
		if (program == 0) {
			return false;
		}
		boolean wasBlend = blend;
		boolean wasDepth = depth;
		boolean wasCull = cull;
		boolean wasScissor = scissor;
		int wasMask = colorMask;
		int wasEquation = blendEquation;
		int wasSrcRgb = srcRgb;
		int wasDstRgb = dstRgb;
		int wasSrcAlpha = srcAlpha;
		int wasDstAlpha = dstAlpha;
		int wasActive = GlStateManager._getActiveTexture();
		try {
			// Each state the filter depends on goes through the state manager (its cache and the notes hold it) and straight on GL
			// too: a mod that changed GL behind the state manager's back would make a cached setter a no-op, and the GUI would
			// come out opaque (a black world) or clipped. Put back the same two ways after, so GL, the cache and the notes agree.
			main.bindWrite(true);
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, main.frameBufferId);
			GL11.glViewport(0, 0, main.width, main.height);
			GlStateManager._disableDepthTest();
			GL11.glDisable(GL11.GL_DEPTH_TEST);
			GlStateManager._disableCull();
			GL11.glDisable(GL11.GL_CULL_FACE);
			GlStateManager._disableScissorTest();
			GL11.glDisable(GL11.GL_SCISSOR_TEST);
			GlStateManager._colorMask(true, true, true, true);
			GL11.glColorMask(true, true, true, true);
			GlStateManager._enableBlend();
			GL11.glEnable(GL11.GL_BLEND);
			GlStateManager._blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
			GL14.glBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
			GlStateManager._blendEquation(GL14.GL_FUNC_ADD);
			GL14.glBlendEquation(GL14.GL_FUNC_ADD);
			GlStateManager._glUseProgram(program);
			SuperSampleGl.filterUniforms(big.width, big.height, main.width, main.height);
			GlStateManager._activeTexture(GL13.GL_TEXTURE0);
			GL13.glActiveTexture(GL13.GL_TEXTURE0);
			GlStateManager._bindTexture(big.getColorTextureId());
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, big.getColorTextureId());
			GlStateManager._glBindVertexArray(SuperSampleGl.filterVao());
			GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
			return true;
		} finally {
			GlStateManager._glBindVertexArray(0);
			BufferUploader.invalidate();
			GlStateManager._glUseProgram(0);
			GlStateManager._bindTexture(0);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
			GlStateManager._activeTexture(wasActive);
			GL13.glActiveTexture(wasActive);
			GlStateManager._blendEquation(wasEquation);
			GL14.glBlendEquation(wasEquation);
			GlStateManager._blendFuncSeparate(wasSrcRgb, wasDstRgb, wasSrcAlpha, wasDstAlpha);
			GL14.glBlendFuncSeparate(wasSrcRgb, wasDstRgb, wasSrcAlpha, wasDstAlpha);
			if (wasBlend) {
				GlStateManager._enableBlend();
				GL11.glEnable(GL11.GL_BLEND);
			} else {
				GlStateManager._disableBlend();
				GL11.glDisable(GL11.GL_BLEND);
			}
			if (wasDepth) {
				GlStateManager._enableDepthTest();
				GL11.glEnable(GL11.GL_DEPTH_TEST);
			} else {
				GL11.glDisable(GL11.GL_DEPTH_TEST);
			}
			if (wasCull) {
				GlStateManager._enableCull();
				GL11.glEnable(GL11.GL_CULL_FACE);
			} else {
				GL11.glDisable(GL11.GL_CULL_FACE);
			}
			if (wasScissor) {
				GlStateManager._enableScissorTest();
				GL11.glEnable(GL11.GL_SCISSOR_TEST);
			} else {
				GL11.glDisable(GL11.GL_SCISSOR_TEST);
			}
			boolean r = (wasMask & 1) != 0;
			boolean g = (wasMask & 2) != 0;
			boolean b = (wasMask & 4) != 0;
			boolean a = (wasMask & 8) != 0;
			GlStateManager._colorMask(r, g, b, a);
			GL11.glColorMask(r, g, b, a);
			if (t0 != 0) {
				GuiSharp.timed(System.nanoTime() - t0);
			}
		}
	}

	/** Draws what the GUI has batched (into whatever is bound now) before the target changes. */
	private static void flushBatches() {
		Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
	}
}
