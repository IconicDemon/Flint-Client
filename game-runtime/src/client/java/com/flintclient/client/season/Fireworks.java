package com.flintclient.client.season;

import com.flintclient.client.render.Canvas;

/**
 * New Year's pixel fireworks, for the first {@link #LENGTH} seconds of Jan 1: a rocket rises, bursts into a ring of square
 * sparks that slow, fall a little and fade. Each rocket's place, colour and moment come from its number alone, so the show is a
 * function of the time since midnight (any frame rate, no state, nothing allocated). Platform-free.
 */
final class Fireworks {
	/** How long the show lasts after midnight, in seconds. */
	static final double LENGTH = 75.0;
	/** A rocket every this many seconds (several in the air at once). */
	private static final double EVERY = 0.42;
	private static final double RISE = 0.7;
	private static final double BURST = 1.7;
	private static final int SPARKS = 36;
	private static final int[] COLOURS = {0xFFF08A24, 0xFFFFFFFF, 0xFFFFC857, 0xFFBFE3FF, 0xFFF08A24, 0xFFFFE9C7};

	private Fireworks() {
	}

	private static int hash(int n) {
		n ^= n >>> 16;
		n *= 0x7feb352d;
		n ^= n >>> 15;
		n *= 0x846ca68b;
		n ^= n >>> 16;
		return n;
	}

	private static float unit(int n) {
		return (hash(n) >>> 8) / (float) (1 << 24);
	}

	static void paint(Canvas c, int w, int h, double since) {
		int u = Math.max(1, Math.round(h / 540.0F));
		// The last seconds thin out, so the show ends softly.
		double fade = since > LENGTH - 8 ? Math.max(0.0, (LENGTH - since) / 8.0) : 1.0;
		int newest = (int) Math.floor(since / EVERY);
		int oldest = Math.max(0, (int) Math.floor((since - RISE - BURST) / EVERY));
		for (int i = oldest; i <= newest; i++) {
			double age = since - i * EVERY;
			if (age < 0) {
				continue;
			}
			float bx = 0.12F + 0.76F * unit(i * 7 + 1);
			float by = 0.14F + 0.30F * unit(i * 7 + 2);
			int colour = COLOURS[(hash(i * 7 + 3) >>> 1) % COLOURS.length];
			int px = Math.round(bx * w);
			int py = Math.round(by * h);
			if (age < RISE) {
				// The rocket: a short pixel trail climbing from below the window.
				double p = age / RISE;
				double ease = 1 - (1 - p) * (1 - p);
				int y = (int) Math.round(h + (py - h) * ease);
				for (int k = 0; k < 4; k++) {
					int a = (int) ((0.85 - k * 0.2) * 255 * fade);
					c.fill(px, y + k * u * 3, px + u * 2, y + k * u * 3 + u * 2, a << 24 | 0xFFE9C7);
				}
				continue;
			}
			double b = (age - RISE) / BURST;
			if (b >= 1) {
				continue;
			}
			double spread = h * (0.10 + 0.07 * unit(i * 7 + 4));
			double reach = spread * (1 - (1 - b) * (1 - b) * (1 - b));
			double drop = h * 0.035 * b * b;
			int alpha = (int) (255 * (1 - b) * (1 - b * 0.4) * fade);
			if (alpha <= 2) {
				continue;
			}
			int size = b < 0.45 ? u * 3 : b < 0.75 ? u * 2 : u;
			int inner = (hash(i * 7 + 6) >>> 1) % 2 == 0 ? 0xFFF4E0 : colour == 0xFFFFFFFF ? 0xF08A24 : 0xFFFFFF;
			float turn = unit(i * 7 + 5) * 6.2831855F;
			for (int s = 0; s < SPARKS; s++) {
				double a = turn + s * (Math.PI * 2 / SPARKS);
				double r = reach * (0.82 + 0.18 * unit(i * 131 + s));
				int x = (int) Math.round(px + Math.cos(a) * r);
				int y = (int) Math.round(py + Math.sin(a) * r + drop);
				// A short trail behind each spark, back towards the heart.
				for (int k = 1; k <= 2; k++) {
					double rt = r * (1 - 0.09 * k);
					int tx = (int) Math.round(px + Math.cos(a) * rt);
					int ty = (int) Math.round(py + Math.sin(a) * rt + drop * (1 - 0.1 * k));
					c.fill(tx, ty, tx + u, ty + u, (alpha * (3 - k) / 5) << 24 | colour & 0xFFFFFF);
				}
				c.fill(x, y, x + size, y + size, alpha << 24 | colour & 0xFFFFFF);
				if ((s & 1) == 0) {
					// A second, smaller ring inside, in a lighter ink.
					int ix = (int) Math.round(px + Math.cos(a + 0.09) * r * 0.55);
					int iy = (int) Math.round(py + Math.sin(a + 0.09) * r * 0.55 + drop);
					c.fill(ix, iy, ix + Math.max(u, size - u), iy + Math.max(u, size - u), (alpha * 4 / 5) << 24 | inner);
				}
			}
			if (b < 0.12) {
				// The flash at the heart of the burst.
				int fa = (int) (200 * (1 - b / 0.12) * fade);
				c.fill(px - u * 3, py - u * 3, px + u * 3, py + u * 3, fa << 24 | 0xFFF4E0);
			}
		}
	}
}
