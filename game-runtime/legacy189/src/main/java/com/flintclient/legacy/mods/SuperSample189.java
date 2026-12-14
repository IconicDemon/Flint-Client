package com.flintclient.legacy.mods;

import com.flintclient.legacy.mixin.RenderTarget189Accessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.pipeline.RenderTarget;

/**
 * Visual Polish's <b>Render quality</b> on 1.8.9: the world (and the hand) drawn into a target 1.25x, 1.5x or 2x the window's
 * size (Minecraft's render target and size swapped for {@code renderWorld}, as the POV export draws at its own size), then shrunk
 * into Minecraft's own target by {@link SuperSampleGl189}'s area filter before the HUD, so the HUD and screens stay at the
 * window's size. The target is made at exactly the scale drawn (remade when Auto steps), so the world fills all of it: a mod that
 * sets its own viewport from the target draws at the same size as Minecraft's passes. Kept 10 s at Native, freed
 * after that or with Visual Polish off. Render thread.
 */
public final class SuperSample189 {
	private static final long FREE_AFTER = 10_000_000_000L;
	private static RenderTarget big;
	/** The target drawn into and a spare: Auto's next size made ahead, or the size it just left (a step back is then a swap). */
	private static final com.flintclient.client.control.fx.TargetPair<RenderTarget> TARGETS = new com.flintclient.client.control.fx.TargetPair<>(
		(w, h) -> new RenderTarget(w, h, true), RenderTarget::destroyBuffers);
	private static RenderTarget main;
	private static int savedWidth;
	private static int savedHeight;
	private static int maxW;
	private static int maxH;
	private static int activeW;
	private static int activeH;
	private static long lastBegin;
	private static long lastScaled;
	private static boolean active;
	private static boolean failed;
	/** QA: world passes begun, and resolves. */
	public static int qaBegins;
	public static int qaResolved;

	private SuperSample189() {
	}

	/** Before the world is drawn. */
	public static void begin() {
		qaBegins++;
		end(); // a frame whose world draw threw: Minecraft's target and size back first
		Minecraft mc = Minecraft.getInstance();
		long now = System.nanoTime();
		long frame = lastBegin == 0 ? 0 : now - lastBegin;
		lastBegin = now;
		VisualPolish polish = com.flintclient.legacy.Flint.ready() ? com.flintclient.legacy.Flint.modules().visualPolish : null;
		// The frame rate to keep and the card's timing are only for Render quality Auto: with Visual Polish off or a fixed scale, no
		// display-mode lookup and no GL timer query (its result reads are sync points) every frame.
		boolean auto = polish != null && polish.autoQuality();
		float scale = polish == null ? 1F : polish.frameScale(now, frame, GpuTimer189.lastNanos(), auto ? targetFps(mc) : 0,
			mc.player == null ? Float.NaN : mc.player.yaw, mc.player == null ? Float.NaN : mc.player.pitch);
		if (auto) {
			GpuTimer189.begin();
		}
		if (failed || SuperSampleGl189.failed() || scale <= 1F || mc.width <= 0 || mc.height <= 0) {
			ahead(mc, polish, now);
			return;
		}
		try {
			int[] size = size(mc, scale);
			if (size == null) {
				return;
			}
			int w = size[0];
			int h = size[1];
			if (big == null || maxW != w || maxH != h) {
				long t0 = System.nanoTime();
				big = TARGETS.use(w, h, now);
				org.apache.logging.log4j.LogManager.getLogger("Flint").info(String.format(java.util.Locale.ROOT, "Flint Visual Polish: world target %dx%d %s in %.2f ms",
					w, h, TARGETS.made() ? "made" : "ready", (System.nanoTime() - t0) / 1e6));
				maxW = w;
				maxH = h;
			} else {
				ahead(mc, polish, now);
			}
			RenderTarget189Accessor access = (RenderTarget189Accessor) mc;
			main = access.flint$renderTarget();
			savedWidth = mc.width;
			savedHeight = mc.height;
			access.flint$setRenderTarget(big);
			// The scale's size: the world pass's viewport (Minecraft's size, the target's view size); the textures are this size.
			big.viewWidth = w;
			big.viewHeight = h;
			mc.width = w;
			mc.height = h;
			activeW = w;
			activeH = h;
			lastScaled = now;
			// clear() ends by unbinding the target (the window's framebuffer is bound after it): bound again for the world pass.
			big.clear();
			big.bindWrite(true);
			active = true;
		} catch (RuntimeException e) {
			failed = true;
			org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint Visual Polish: Render quality is off for this session", e);
		}
	}

	/**
	 * A frame not drawn at the scale's target: the target Auto is about to change to is made now (a calm frame, seconds before the
	 * change), not on the frame the picture changes; targets unused for 10 s, and all of them with Visual Polish off, are freed.
	 */
	private static void ahead(Minecraft mc, VisualPolish polish, long now) {
		if (polish == null || !polish.renderScaleWanted()) {
			TARGETS.freeAll();
			big = null;
			return;
		}
		if (!failed && !SuperSampleGl189.failed() && mc.width > 0 && mc.height > 0) {
			float next = polish.upcomingScale();
			int[] size = next > 1F ? size(mc, next) : null;
			if (size != null && TARGETS.prewarm(size[0], size[1], now)) {
				// Making a target leaves the window's framebuffer bound: Minecraft's own target is bound again for the world pass.
				((RenderTarget189Accessor) mc).flint$renderTarget().bindWrite(true);
				org.apache.logging.log4j.LogManager.getLogger("Flint").info("Flint Visual Polish: world target " + size[0] + "x" + size[1] + " made ahead of Auto's change");
			}
		}
		TARGETS.tidy(now, FREE_AFTER);
		big = TARGETS.current();
	}

	/** The world target's size at {@code scale}: at most twice the window, within the card's texture limit; null if not larger. */
	private static int[] size(Minecraft mc, float scale) {
		int max = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_MAX_TEXTURE_SIZE);
		int w = Math.min(Math.min(max, mc.width * 2), Math.round(mc.width * scale));
		int h = Math.min(Math.min(max, mc.height * 2), Math.round(mc.height * scale));
		return w <= mc.width || h <= mc.height ? null : new int[] {w, h};
	}

	/** QA: the pass's state now. */
	public static String debug() {
		return "active=" + active + " big=" + (big == null ? "none" : big.frameBufferId + "/" + big.colorTextureId + " view " + big.viewWidth + "x" + big.viewHeight
			+ " tex " + big.width + "x" + big.height) + " scaled=" + activeW + "x" + activeH + " main=" + (main == null ? "none" : main.frameBufferId + "/" + main.colorTextureId);
	}

	/** Whether the world is being drawn larger now. */
	public static boolean active() {
		return active;
	}

	/** After the world is drawn: Minecraft's own target and size back, the drawn corner shrunk into it. */
	public static void end() {
		GpuTimer189.end();
		if (!active) {
			return;
		}
		active = false;
		Minecraft mc = Minecraft.getInstance();
		((RenderTarget189Accessor) mc).flint$setRenderTarget(main);
		mc.width = savedWidth;
		mc.height = savedHeight;
		main.bindWrite(true);
		SuperSampleGl189.resolve(big.colorTextureId, activeW, activeH, main.colorTextureId, main.width, main.height);
		qaResolved++;
		main.bindWrite(true);
		// Minecraft's own target missed this frame's world pass, and with it the depth clear that pass starts with: the HUD (the
		// crosshair drawn depth-tested, say) must not meet depth left over from an earlier frame.
		net.minecraft.client.render.platform.GlStateManager.depthMask(true);
		net.minecraft.client.render.platform.GlStateManager.clearDepth(1.0);
		net.minecraft.client.render.platform.GlStateManager.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT);
	}

	/** The frame rate Auto keeps: the Max Framerate, or the display's refresh up to 144 when it is unlimited or VSync is on. */
	private static int targetFps(Minecraft mc) {
		long now = System.nanoTime();
		if (refreshAt == 0 || now - refreshAt > 5_000_000_000L) {
			// The display's refresh, asked again every 5 s (not every frame).
			refreshAt = now;
			try {
				refresh = org.lwjgl.opengl.Display.getDesktopDisplayMode().getFrequency();
			} catch (RuntimeException | LinkageError e) {
				refresh = 0; // unknown: the default applies
			}
		}
		return com.flintclient.client.control.fx.AutoScale.target(mc.options.fpsLimit, mc.options.vsync, refresh);
	}

	private static int refresh;
	private static long refreshAt;
}
