package com.flintclient.client.season;

import com.flintclient.client.render.Canvas;

/**
 * Small seasonal surprises in Flint's menus. Menu drawing only: nothing in a world's play, nothing sent anywhere, nothing done
 * until one shows, and only while a season is on. QA can force them with {@code -Dflint.season.egg=<name>[,<name>...]}.
 * Platform-free.
 */
final class Eggs {
	private static final long T0 = System.nanoTime();
	private static final String FORCED = String.valueOf(System.getProperty("flint.season.egg"));

	private Eggs() {
	}

	private static boolean forced(String name) {
		return FORCED.contains(name);
	}

	private static double now() {
		return (System.nanoTime() - T0) / 1.0e9;
	}

	private static int hash(int n) {
		n ^= n >>> 16;
		n *= 0x7feb352d;
		n ^= n >>> 15;
		n *= 0x846ca68b;
		n ^= n >>> 16;
		return n;
	}

	// ---------- a squall, from a few quick clicks on the logo ----------

	private static final double[] CLICKS = new double[5];
	private static int clickAt;
	private static double squallFrom = -100;
	private static final double SQUALL = 7.0;

	/** A click at ({@code dx}, {@code dy}) units from the logo's top centre; five on it within 2.5 s start a squall. */
	static void logoClick(double dx, double dy, double markH) {
		if (Math.abs(dx) > markH * 2.4 || dy < -markH * 0.3 || dy > markH * 1.3) {
			return;
		}
		double t = now();
		CLICKS[clickAt] = t;
		clickAt = (clickAt + 1) % CLICKS.length;
		// The oldest of the last five, now next in the ring.
		if (t - CLICKS[clickAt] < 2.5 && CLICKS[clickAt] > 0) {
			squallFrom = t;
			java.util.Arrays.fill(CLICKS, 0);
		}
	}

	/** The squall over the title screen, when there is one. */
	static void paintSquall(Canvas c, int w, int h) {
		double age = forced("squall") ? 3.0 : now() - squallFrom;
		if (age < 0 || age >= SQUALL) {
			return;
		}
		float strength = (float) Math.min(1.0, Math.min(age / 0.8, (SQUALL - age) / 1.5));
		c.fill(0, 0, w, h, Math.round(strength * 0x2A) << 24 | 0xE8F0FA);
		Snow.paint(c, w, h, 1.0F, strength, 3.2F, 0.35F);
	}

	// ---------- a sleigh across the sky, now and then ----------

	private static final double SLEIGH_EVERY = 150.0;
	private static final double SLEIGH_CROSS = 16.0;

	/** Now and then (one window in three, a few minutes apart) a sleigh crosses high over the Village. */
	static void paintSleigh(Canvas c, int w, int h) {
		double t = now();
		long window = (long) Math.floor(t / SLEIGH_EVERY);
		double phase = t - window * SLEIGH_EVERY;
		boolean force = forced("sleigh");
		if (force) {
			phase = t % 20.0 * (SLEIGH_CROSS / 20.0);
		} else if (phase >= SLEIGH_CROSS || window == 0 || (hash((int) window * 31 + 7) >>> 1) % 3 != 0) {
			return;
		}
		int s = Math.max(2, Math.round(h / 270.0F));
		int span = 36 * s;
		double p = phase / SLEIGH_CROSS;
		int x = (int) Math.round(-span + p * (w + span * 2));
		int y = Math.round(h * 0.13F) + (int) Math.round(Math.sin(p * Math.PI * 3) * s * 3 - p * h * 0.05);
		boolean stride = ((int) (phase * 6)) % 2 == 0;
		// A trail of fading gold sparkles behind it.
		for (int k = 1; k <= 10; k++) {
			int tx = x - k * s * 3;
			int ty = y + s * 6 + (int) Math.round(Math.sin((p * 30) + k) * s);
			int a = Math.max(0, 0xB0 - k * 0x10);
			c.fill(tx, ty, tx + s, ty + s, a << 24 | 0xFFD27A);
		}
		// Moonlight along its top edges first, then the shape itself.
		sleigh(c, x, y - 1, s, 0x70D6E6FF, stride);
		sleigh(c, x, y, s, 0xF00B0E14, stride);
		// The lead reindeer's nose.
		c.fill(x + 36 * s, y + 2 * s, x + 37 * s, y + 3 * s, 0xFFE8572A);
	}

	private static void box(Canvas c, int x, int y, int s, int x0, int y0, int x1, int y1, int ink) {
		c.fill(x + x0 * s, y + y0 * s, x + x1 * s, y + y1 * s, ink);
	}

	private static void sleigh(Canvas c, int x, int y, int s, int ink, boolean stride) {
		// The sleigh: runner with an upturned front, the box, the rider and his hat.
		box(c, x, y, s, 0, 8, 12, 9, ink);
		box(c, x, y, s, 12, 7, 13, 8, ink);
		box(c, x, y, s, 13, 6, 14, 7, ink);
		box(c, x, y, s, 1, 4, 11, 8, ink);
		box(c, x, y, s, 3, 1, 7, 4, ink);
		box(c, x, y, s, 5, 0, 8, 1, ink);
		// The harness.
		box(c, x, y, s, 11, 5, 17, 6, ink);
		// Two reindeer, mid-gallop.
		for (int r = 0; r < 2; r++) {
			int o = 17 + r * 11;
			box(c, x, y, s, o, 4, o + 6, 6, ink);
			box(c, x, y, s, o + 5, 2, o + 7, 4, ink);
			box(c, x, y, s, o + 6, 2, o + 8, 3, ink);
			box(c, x, y, s, o + 5, 0, o + 6, 2, ink);
			box(c, x, y, s, o + 7, 0, o + 8, 1, ink);
			boolean a = stride ^ r == 1;
			box(c, x, y, s, a ? o : o + 1, 6, a ? o + 1 : o + 2, 8, ink);
			box(c, x, y, s, a ? o + 5 : o + 4, 6, a ? o + 6 : o + 5, 8, ink);
		}
	}

	// ---------- a snowman peeking into the pause menu ----------

	private static int lastOpening;
	private static double pauseOpened;
	private static boolean snowmanHere;

	/**
	 * Now and then (one opening of the pause menu in six) a small snowman peeks up from its lower left corner. {@code opening}
	 * is the pause screen being drawn: each opening is a new one, so a long frame (a world still loading) never restarts it.
	 */
	static void paintSnowman(Canvas c, int w, int h, Object opening) {
		int id = System.identityHashCode(opening);
		if (id != lastOpening) {
			lastOpening = id;
			pauseOpened = now();
			snowmanHere = forced("snowman") || (hash((int) (System.nanoTime() >>> 20)) >>> 1) % 6 == 0;
		}
		if (!snowmanHere) {
			return;
		}
		double age = now() - pauseOpened - 1.2;
		if (age <= 0) {
			return;
		}
		int s = Math.max(2, Math.round(h / 180.0F));
		float rise = (float) Math.min(1.0, age / 0.7);
		rise = 1 - (1 - rise) * (1 - rise);
		int x = Math.round(w * 0.035F);
		// It stands just inside the bottom edge once up (14 cells tall).
		int y = h - Math.round(14 * s * rise);
		int snow = 0xF2F4F8FF;
		int shade = 0xFFC9D6E6;
		box(c, x, y, s, 2, 9, 10, 14, snow);
		box(c, x, y, s, 1, 10, 11, 14, snow);
		box(c, x, y, s, 3, 5, 9, 9, snow);
		box(c, x, y, s, 4, 1, 8, 5, snow);
		box(c, x, y, s, 2, 13, 10, 14, shade);
		// A coal hat, eyes, buttons; a carrot nose and a scarf in the brand's orange.
		box(c, x, y, s, 3, 0, 9, 1, 0xFF141414);
		box(c, x, y, s, 4, -3, 8, 0, 0xFF141414);
		box(c, x, y, s, 5, 2, 6, 3, 0xFF141414);
		box(c, x, y, s, 7, 2, 8, 3, 0xFF141414);
		box(c, x, y, s, 8, 3, 10, 4, 0xFFF08A24);
		box(c, x, y, s, 3, 5, 9, 6, 0xFFE07A1C);
		box(c, x, y, s, 7, 6, 8, 8, 0xFFE07A1C);
		box(c, x, y, s, 6, 7, 7, 8, 0xFF141414);
		box(c, x, y, s, 6, 11, 7, 12, 0xFF141414);
		// It waves: one stick arm up, then down.
		boolean up = ((int) (age * 2.5)) % 2 == 0;
		box(c, x, y, s, 9, up ? 5 : 7, 10, up ? 6 : 8, 0xFF5A3A22);
		box(c, x, y, s, 10, up ? 4 : 7, 11, up ? 5 : 8, 0xFF5A3A22);
		box(c, x, y, s, 2, 7, 3, 8, 0xFF5A3A22);
		box(c, x, y, s, 1, 8, 2, 9, 0xFF5A3A22);
	}
}
