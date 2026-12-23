package com.flintclient.client.season;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.Motion;

/**
 * A calm pixel snowfall: square flakes in three depths (far ones small, faint and slow; near ones larger, brighter, a little
 * quicker), each drifting on its own slow sway. Every flake's place is a function of the clock alone (no state stepped per
 * frame): the same at any frame rate, never reset by a change of screen, nothing allocated while drawing. At most {@link #MAX}
 * flakes, fewer on a small window. Platform-free.
 */
final class Snow {
	static final int MAX = 170;
	private static final float[] X = new float[MAX];
	private static final float[] Y = new float[MAX];
	private static final float[] SPEED = new float[MAX];
	private static final float[] SWAY = new float[MAX];
	private static final float[] PHASE = new float[MAX];
	private static final int[] DEPTH = new int[MAX];
	/** Per depth: size in units, ink. */
	private static final int[] SIZE = {1, 2, 3};
	private static final int[] INK = {0x66FFFFFF, 0xA8F4F8FF, 0xE6FFFFFF};
	private static final long T0 = System.nanoTime();
	/** The flakes of one paint as rectangles (x0, y0, x1, y1, ink), kept between frames. */
	private static final int[] RECTS = new int[MAX * 5];

	static {
		long seed = 0x5EA50FL;
		for (int i = 0; i < MAX; i++) {
			seed = next(seed);
			X[i] = unit(seed);
			seed = next(seed);
			Y[i] = unit(seed);
			seed = next(seed);
			float r = unit(seed);
			// About half far away, a third in the middle, the rest close.
			DEPTH[i] = r < 0.5F ? 0 : r < 0.83F ? 1 : 2;
			seed = next(seed);
			SPEED[i] = (0.030F + 0.022F * DEPTH[i]) * (0.85F + 0.3F * unit(seed));
			seed = next(seed);
			SWAY[i] = 0.25F + 0.35F * unit(seed);
			seed = next(seed);
			PHASE[i] = unit(seed) * 6.2831855F;
		}
	}

	private Snow() {
	}

	private static long next(long s) {
		s ^= s << 13;
		s ^= s >>> 7;
		s ^= s << 17;
		return s;
	}

	private static float unit(long s) {
		return (s >>> 40) / (float) (1L << 24);
	}

	/** The count for a {@code w × h} window: all of them at 1080p and up, fewer below (at least a third). */
	static int count(int w, int h, float density) {
		float area = Math.max(0.35F, Math.min(1.0F, w * (float) h / (1920.0F * 1080.0F)));
		return Math.max(0, Math.min(MAX, Math.round(MAX * area * density)));
	}

	/** The snowfall over {@code w × h} pixels: {@code density} of the flakes, at {@code alpha}. */
	static void paint(Canvas c, int w, int h, float density, float alpha) {
		paint(c, w, h, density, alpha, 1.0F, 0.0F);
	}

	/** {@link #paint}, falling {@code speed} times as fast and carried sideways by {@code wind} (screen widths a second). */
	static void paint(Canvas c, int w, int h, float density, float alpha, float speed, float wind) {
		int n = count(w, h, density);
		float t = Motion.reduced() ? 0.0F : (float) ((System.nanoTime() - T0) / 1.0e9 % 100000.0) * speed;
		int unit = Math.max(1, Math.round(h / 540.0F));
		int margin = unit * 4;
		int m = 0;
		for (int i = 0; i < n; i++) {
			int d = DEPTH[i];
			int size = SIZE[d] * unit;
			float fy = Y[i] + t * SPEED[i];
			fy -= (float) Math.floor(fy);
			float drift = t * 0.004F * (1 + d) + t * wind / speed * (0.6F + 0.2F * d);
			float fx = X[i] + drift + (float) Math.sin(t * SWAY[i] + PHASE[i]) * (0.006F + 0.004F * d);
			fx -= (float) Math.floor(fx);
			int x = Math.round(fx * (w + margin)) - margin / 2;
			int y = Math.round(fy * (h + margin * 2)) - margin;
			int ink = INK[d];
			if (alpha < 1.0F) {
				ink = Math.round((ink >>> 24) * alpha) << 24 | ink & 0xFFFFFF;
			}
			// Never in a box the UI drew (no flake in a word or on a button: audits G10, A9).
			if (SnowShield.covered(x, y, size)) {
				continue;
			}
			int k = m++ * 5;
			RECTS[k] = x;
			RECTS[k + 1] = y;
			RECTS[k + 2] = x + size;
			RECTS[k + 3] = y + size;
			RECTS[k + 4] = ink;
		}
		// All the flakes in one call: one draw on the lines that would otherwise draw each fill on its own (1.19.x).
		c.fills(RECTS, m);
	}
}
