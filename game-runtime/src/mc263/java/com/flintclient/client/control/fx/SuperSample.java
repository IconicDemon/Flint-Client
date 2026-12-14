package com.flintclient.client.control.fx;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;

/**
 * Visual Polish's <b>Render quality</b> on Minecraft 26.3: the world (and the hand) drawn into a target 1.25x,
 * 1.5x or 2x the window's size, then shrunk into Minecraft's own target by {@link SuperSampleGl}'s area filter before the
 * entity outlines, post effects and the HUD, so the HUD and screens stay at the window's size. Minecraft's main target is
 * this one only between {@link #begin} and {@link #end} ({@code mixin/fx/SuperSampleTargetMixin}); it is made once per size
 * and freed when Render quality goes back to Native. Render thread.
 */
public final class SuperSample {
	private static RenderTarget big;
	/** The target drawn into and a spare: Auto's next size made ahead, or the size it just left (a step back is then a swap). */
	private static final TargetPair<RenderTarget> TARGETS = new TargetPair<>(SuperSample::make, RenderTarget::destroyBuffers);
	private static boolean active;
	private static boolean failed;
	private static long lastBegin;
	private static long lastScaled;
	private static int maxW;
	private static int maxH;
	private static int activeW;
	private static int activeH;
	private static final long FREE_AFTER = 10_000_000_000L;

	private SuperSample() {
	}

	/** Before the world is drawn. */
	public static void begin(boolean postEffects) {
		active = false; // a frame whose world draw threw left it on: Minecraft's own target again
		if (otherBackend()) {
			// Not OpenGL (Vulkan): Render quality's resolve and the GPU timer are raw OpenGL, so the world draws at Minecraft's own
			// size and no GL call is made.
			VisualPolish.renderScaleSupported = false;
			return;
		}
		VisualPolish.renderScaleSupported = true;
		// Render quality Auto: this frame's scale from the frame rate (the time since the last world frame) and the target.
		long now = System.nanoTime();
		var looker = Minecraft.getInstance().player; // Auto waits for a still camera to change scale
		VisualPolish.autoFrame(now, lastBegin == 0 ? 0 : now - lastBegin, VisualPolish.autoActive() ? targetFps() : 0, GpuTimer.lastNanos(),
			looker == null ? Float.NaN : looker.getYRot(), looker == null ? Float.NaN : looker.getXRot());
		lastBegin = now;
		// The card's timing is only for Auto: no GL timer query every frame while Render quality is off.
		if (VisualPolish.renderScaleWanted()) {
			GpuTimer.begin();
		}
		if (VisualPolish.renderScaleWanted()) {
			SuperSampleGl.prepare(); // the resolve compiled before Auto's first step needs it, not during it
		}
		float scale = VisualPolish.renderScale();
		// With a post effect on (a spectated creeper, say) the hand draws against a window-sized depth target: native that frame.
		if (failed || SuperSampleGl.failed() || scale <= 1F || postEffects) {
			ahead(now);
			return;
		}
		try {
			RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
			// Made at exactly the scale drawn (a change of scale draws into another target): the world fills the whole target, so a
			// pass that sets its own viewport from the target (Sodium's terrain, say) draws at the same size as Minecraft's own passes.
			// (Drawing a smaller scale into the corner of one 2x target let Sodium's terrain fill all of it, so at 1.25x and 1.5x the
			// terrain came out magnified and out of place under the entities and the hand.)
			int[] size = size(main, scale);
			if (size == null) {
				return;
			}
			int w = size[0];
			int h = size[1];
			if (big == null || maxW != w || maxH != h) {
				big = change(w, h, now);
				maxW = w;
				maxH = h;
			} else {
				ahead(now);
			}
			// The level renderer sizes its passes and its own targets from these; the GL viewport follows them
			// (mixin/fx/SuperSampleViewportMixin) and match the textures.
			big.width = w;
			big.height = h;
			activeW = w;
			activeH = h;
			lastScaled = now;
			active = true;
		} catch (RuntimeException e) {
			failed = true;
			com.flintclient.client.FlintLog.LOGGER.warn("Flint Visual Polish: Render quality is off for this session", e);
		}
	}

	/**
	 * The GL viewport for a render pass of {@code w} x {@code h} (its colour attachment's full size): the drawn corner while the
	 * world goes into the 2x target at a smaller scale, else unchanged ({@code mixin/fx/SuperSampleViewportMixin}).
	 */
	public static int viewportWidth(int w, int h) {
		return active && w == maxW && h == maxH ? activeW : w;
	}

	/** The height to go with {@link #viewportWidth}. */
	public static int viewportHeight(int w, int h) {
		return active && w == maxW && h == maxH ? activeH : h;
	}

	/** The target the world is drawn into now, or null (Minecraft's own). */
	public static RenderTarget target() {
		return active ? big : null;
	}

	/** After the world is drawn: shrunk into Minecraft's target. */
	public static void end() {
		GpuTimer.end();
		if (!active) {
			return;
		}
		active = false;
		RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		SuperSampleGl.resolve(id(big), activeW, activeH, id(main), main.width, main.height);
	}

	/** Whether Minecraft draws with another backend than OpenGL (Vulkan): its frame's colour texture is no GL texture. */
	private static boolean otherBackend() {
		var color = com.flintclient.client.compat.McCompat.mainRenderTarget().getColorTexture();
		return color != null && !(color instanceof com.mojang.renderpearl.backend.opengl.GlTexture);
	}

	private static int id(RenderTarget t) {
		return t.getColorTexture() instanceof com.mojang.renderpearl.backend.opengl.GlTexture gl ? gl.glId() : 0;
	}

	private static int texId(Object texture) {
		return texture instanceof com.mojang.renderpearl.backend.opengl.GlTexture gl ? gl.glId() : 0;
	}

	/**
	 * A frame not drawn at the scale's target: the target Auto is about to change to is made now (a calm frame, seconds before the
	 * change), not on the frame the picture changes; targets unused for 10 s, and all of them with Visual Polish off, are freed.
	 */
	private static void ahead(long now) {
		if (!VisualPolish.renderScaleWanted()) {
			TARGETS.freeAll();
			big = null;
			return;
		}
		if (!failed && !SuperSampleGl.failed()) {
			float next = VisualPolish.upcomingScale();
			int[] size = next > 1F ? size(Minecraft.getInstance().gameRenderer.mainRenderTarget(), next) : null;
			if (size != null && TARGETS.prewarm(size[0], size[1], now)) {
				com.flintclient.client.FlintLog.LOGGER.info("Flint Visual Polish: world target " + size[0] + "x" + size[1] + " made ahead of Auto's change");
			}
		}
		TARGETS.tidy(now, FREE_AFTER);
		big = TARGETS.current();
	}

	/** The scale changed: the target for it (made ahead, kept from before, or made now), logged with what it cost this frame. */
	private static RenderTarget change(int w, int h, long now) {
		long t0 = System.nanoTime();
		RenderTarget t = TARGETS.use(w, h, now);
		com.flintclient.client.FlintLog.LOGGER.info(String.format(java.util.Locale.ROOT, "Flint Visual Polish: world target %dx%d %s in %.2f ms", w, h,
			TARGETS.made() ? "made" : "ready", (System.nanoTime() - t0) / 1e6));
		return t;
	}

	/** The world target's size at {@code scale}: at most twice the window, within the card's texture limit; null if not larger. */
	private static int[] size(RenderTarget main, float scale) {
		int max = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_MAX_TEXTURE_SIZE);
		int w = Math.min(Math.min(max, main.width * 2), Math.round(main.width * scale));
		int h = Math.min(Math.min(max, main.height * 2), Math.round(main.height * scale));
		return w <= main.width || h <= main.height ? null : new int[] {w, h};
	}

	private static RenderTarget make(int w, int h) {
		RenderTarget t = new TextureTarget("Flint render quality", w, h, com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
		SuperSampleGl.touch(texId(t.getColorTexture()), texId(t.getDepthTexture()));
		return t;
	}

	/** The frame rate Auto keeps: the Max Framerate, or the monitor's refresh when it is unlimited or VSync is on. */
	private static int targetFps() {
		Minecraft mc = Minecraft.getInstance();
		return AutoScale.target(mc.options.framerateLimit().get(), mc.options.enableVsync().get(), SuperSampleGl.refreshRate());
	}
}
