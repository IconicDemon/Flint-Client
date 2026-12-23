package com.flintclient.client.backdrop;

import com.flintclient.client.backdrop.live.LiveAmbient;
import com.flintclient.client.backdrop.live.LiveShots;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.Motion;
import org.jspecify.annotations.Nullable;

/**
 * Flint Live's resting touches on the GPU ({@link LiveAmbient}): drawn over the still each frame while the camera rests, faded
 * in after it lands and gone the moment it moves. A few flat fills and pieces of the still itself: no rendering, no added light.
 * Off with reduced motion. Render thread. Platform-free.
 */
final class LiveTouches {
	private static final long FADE_IN = 800_000_000L;
	private static final long T0 = System.nanoTime();
	private static final LiveAmbient AMBIENT = new LiveAmbient();
	private static LiveShots.@Nullable Spot restingAt;
	private static long restSince;

	private LiveTouches() {
	}

	/**
	 * The touches of {@code spot} over its still (texture {@code texW × texH}, the picture {@code stillW × stillH} at its top left),
	 * when the still is shown one to one at w × h; {@code alpha} is Live's own (0..1, its fade in). Otherwise nothing, and the
	 * next rest fades in again.
	 */
	static void draw(Canvas c, @Nullable Texture still, int texW, int texH, int stillW, int stillH, LiveShots.@Nullable Spot spot,
		boolean moving, int w, int h, long now, float alpha) {
		if (still == null || spot == null || moving || stillW != w || stillH != h || reduced()) {
			restingAt = null;
			restSince = 0;
			return;
		}
		// Live drawn see-through (the main menu blending with Minecraft's title): no touches. Each is a piece of the still laid over
		// the still, so at any opacity under full it covered what shows through twice: the lake's strips (the left 60 % of the
		// window, its lower half) came out as hard-edged bands across Minecraft's buttons (review 12-22, N2). They fade in again
		// once the picture is whole, as after the camera lands.
		if (c.tint(0xFFFFFFFF) >>> 24 < 255) {
			restingAt = null;
			restSince = 0;
			return;
		}
		if (restingAt != spot || restSince == 0) {
			restingAt = spot;
			restSince = now;
		}
		float strength = Math.min(1, (now - restSince) / (float) FADE_IN) * alpha;
		Texture t = still;
		int opacity = 255;
		AMBIENT.draw(new LiveAmbient.Painter() {
			@Override
			public void fill(int x0, int y0, int x1, int y1, int argb) {
				c.fill(x0, y0, x1, y1, argb);
			}

			@Override
			public void still(int dx, int dy, int sx, int sy, int pw, int ph, int a) {
				int shown = Math.min(255, a) * opacity / 255;
				if (pw > 0 && ph > 0 && shown > 0) {
					c.frame().blit(t, dx, dy, sx, sy, pw, ph, pw, ph, texW, texH, shown << 24 | 0xFFFFFF);
				}
			}
		}, spot, w, h, (now - T0) / 1e9, strength);
	}

	private static boolean reduced() {
		try {
			return Motion.reduced();
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}
}
