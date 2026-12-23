package com.flintclient.client.backdrop.live;

/**
 * The small life in a resting view, drawn over its still each frame at no rendering cost: the camera holds still, the place
 * doesn't. The lake's reflections waver a pixel, a campfire's flame tips flicker, a few crisp smoke squares rise from it and
 * now and then a spark. Each view gets only the touches that suit it, all quiet (nothing in a view's calm middle third moves
 * much). Everything is crisp: whole pixels, flat colours and plain alpha, never added light.
 *
 * <p>Every touch is a function of the clock alone (no state stepped per frame). Platform-free: it draws through
 * {@link Painter}, which the menu backs with the GPU and the offline tool with a pixel array.
 */
public final class LiveAmbient {
	/** What the touches are drawn with. */
	public interface Painter {
		/** A flat rectangle, plain alpha (ARGB). */
		void fill(int x0, int y0, int x1, int y1, int argb);

		/** The still's own pixels from (sx, sy), w × h, drawn at (dx, dy) at {@code alpha} (0..255). */
		void still(int dx, int dy, int sx, int sy, int w, int h, int alpha);
	}

	/** A view's touches: the lake's areas (fractions of the frame: x0, y0, x1, y1, ...), and its fires (x, y, z, ...) with what each does. */
	private static final class Look {
		final float[] water;
		final float[] fires;
		/** Per fire: 1 smoke, 2 sparks, 4 flicker. */
		final int[] does;

		Look(float[] water, float[] fires, int[] does) {
			this.water = water;
			this.fires = fires;
			this.does = does;
		}
	}

	private static final int SMOKE = 1;
	private static final int SPARKS = 2;
	private static final int FLICKER = 4;
	/** The camp's fire and the far shore's (their blocks' corners; mirrors EmberLake). */
	private static final float[] CAMP = {140, 22, 110};
	private static final float[] FAR = {96, 22, 72};

	private static Look look(LiveShots.Spot spot) {
		return switch (spot) {
			// The open lake wavers; the camp's smoke rises at the right edge.
			case TITLE -> new Look(new float[] {0.0F, 0.56F, 0.60F, 1.0F, 0.60F, 0.71F, 1.0F, 1.0F}, CAMP, new int[] {SMOKE});
			// The fire before the cabin: smoke, sparks and its flame.
			case SINGLEPLAYER -> new Look(new float[0], CAMP, new int[] {SMOKE | SPARKS | FLICKER});
			// The lake under the tower.
			case MULTIPLAYER -> new Look(new float[] {0.0F, 0.69F, 1.0F, 0.92F}, FAR, new int[] {SMOKE});
			// The far camp's fire under the tower: its smoke and a spark now and then.
			case SETTINGS -> new Look(new float[0], FAR, new int[] {SMOKE | SPARKS | FLICKER});
			// The lake at the left wavers; the far camp's smoke rises over the water.
			case STORE -> new Look(new float[] {0.0F, 0.47F, 0.22F, 0.70F}, FAR, new int[] {SMOKE});
			// Joining: only the fire's flame moves (the middle stays quiet: no smoke or sparks over the door).
			case JOIN -> new Look(new float[0], CAMP, new int[] {FLICKER});
		};
	}

	private final float[] p = new float[3];
	private final float[] q = new float[3];

	/**
	 * Draws {@code spot}'s touches over its still (w × h pixels, the still drawn one to one), {@code seconds} into the clock, at
	 * {@code strength} (0..1: they fade in after the camera lands).
	 */
	public void draw(Painter out, LiveShots.Spot spot, int w, int h, double seconds, float strength) {
		if (strength <= 0.01F) {
			return;
		}
		Look l = look(spot);
		LiveRenderer.Camera cam = LiveShots.of(spot);
		for (int k = 0; k + 3 < l.water.length; k += 4) {
			water(out, w, h, l.water[k], l.water[k + 1], l.water[k + 2], l.water[k + 3], seconds, strength);
		}
		for (int f = 0; f < l.does.length; f++) {
			float fx = l.fires[f * 3] + 0.5F;
			float fy = l.fires[f * 3 + 1];
			float fz = l.fires[f * 3 + 2] + 0.5F;
			int does = l.does[f];
			if ((does & FLICKER) != 0) {
				flicker(out, cam, w, h, fx, fy, fz, seconds, strength);
			}
			if ((does & SMOKE) != 0) {
				smoke(out, cam, w, h, fx, fy, fz, seconds, strength, f);
			}
			if ((does & SPARKS) != 0) {
				sparks(out, cam, w, h, fx, fy, fz, seconds, strength, f);
			}
		}
	}

	/**
	 * The lake's reflections waver: rows of the still shifted a whole pixel left or right in slow, drifting patches (wider
	 * toward the viewer), the rest left as it is.
	 */
	private static void water(Painter out, int w, int h, float fx0, float fy0, float fx1, float fy1, double t, float strength) {
		int x0 = Math.round(fx0 * w);
		int x1 = Math.round(fx1 * w);
		int y0 = Math.round(fy0 * h);
		int y1 = Math.min(h, Math.round(fy1 * h));
		int strip = Math.max(1, Math.round(h / 540.0F));
		int unit = Math.max(1, Math.round(h / 1080.0F));
		int alpha = Math.round(255 * strength);
		for (int y = y0; y < y1; y += strip) {
			float near = (y - y0) / (float) Math.max(1, h - y0);
			double wave = Math.sin(y * 0.045 / unit + t * 1.25) * Math.sin(y * 0.011 / unit - t * 0.37 + 1.3);
			// Far rows waver one pixel at most, near rows up to two.
			float amp = 0.8F + 1.4F * near;
			int off = (int) Math.round(wave * amp) * unit;
			if (off == 0) {
				continue;
			}
			int sh = Math.min(strip, y1 - y);
			if (off > 0) {
				out.still(x0 + off, y, x0, y, x1 - x0 - off, sh, alpha);
			} else {
				out.still(x0, y, x0 - off, y, x1 - x0 + off, sh, alpha);
			}
		}
	}

	/** The flame's top half drawn again a pixel higher at a wavering strength: its tips lick up and fall back. */
	private void flicker(Painter out, LiveRenderer.Camera cam, int w, int h, float x, float y, float z, double t, float strength) {
		if (!LiveRenderer.project(cam, w, h, x, y + 0.45F, z, p) || !LiveRenderer.project(cam, w, h, x, y + 1.0F, z, q)) {
			return;
		}
		float half = p[2] * 0.5F;
		int x0 = Math.round(p[0] - half);
		int x1 = Math.round(p[0] + half);
		int yTop = Math.round(q[1]);
		int yMid = Math.round(p[1]);
		if (x1 - x0 < 4 || yMid - yTop < 3) {
			return;
		}
		int lift = Math.max(1, Math.round(h / 1080.0F)) * (p[2] > 160 ? 2 : 1);
		double n = Math.sin(t * 9.1) * 0.5 + Math.sin(t * 14.3 + 1.7) * 0.3 + Math.sin(t * 5.3 + 0.4) * 0.2;
		float k = (float) Math.max(0, n) * 0.75F * strength;
		x0 = Math.max(0, x0);
		x1 = Math.min(w, x1);
		yTop = Math.max(lift, yTop);
		if (k > 0.02F && x1 > x0 && yMid > yTop) {
			out.still(x0, yTop - lift, x0, yTop, x1 - x0, yMid - yTop, Math.round(255 * k));
		}
	}

	/** Ten crisp grey squares rising from the fire over seven seconds each, swaying, growing, fading. */
	private void smoke(Painter out, LiveRenderer.Camera cam, int w, int h, float x, float y, float z, double t, float strength, int seed) {
		int puffs = 10;
		double life = 7.0;
		for (int k = 0; k < puffs; k++) {
			double age = (t + k * life / puffs + seed * 1.3) % life / life;
			float rise = (float) (age * 3.4);
			float sway = (float) (Math.sin(age * 4.2 + k * 1.9) * 0.22 + age * 0.55);
			if (!LiveRenderer.project(cam, w, h, x + sway, y + 0.9F + rise, z + (float) Math.cos(k * 2.3) * 0.15F, p)) {
				continue;
			}
			float size = p[2] * (0.13F + 0.17F * (float) age);
			int s = Math.max(2, Math.round(size));
			// In quickly, out slowly.
			float a = (float) (age < 0.15 ? age / 0.15 : 1 - (age - 0.15) / 0.85);
			int alpha = Math.round(0x6C * a * a * strength);
			if (alpha <= 2) {
				continue;
			}
			int sx = Math.round(p[0] - s * 0.5F);
			int sy = Math.round(p[1] - s * 0.5F);
			if (sx + s < 0 || sy + s < 0 || sx >= w || sy >= h) {
				continue;
			}
			// Lighter as it rises into the dusk sky.
			int grey = 0x6E + Math.round(28 * (float) age);
			out.fill(sx, sy, sx + s, sy + s, alpha << 24 | grey << 16 | grey << 8 | (grey + 10));
		}
	}

	/** Now and then a spark: one or two pixels of ember, rising a block and a half and going out. */
	private void sparks(Painter out, LiveRenderer.Camera cam, int w, int h, float x, float y, float z, double t, float strength, int seed) {
		int sparks = 4;
		double life = 1.1;
		int size = h >= 1000 ? 2 : 1;
		for (int k = 0; k < sparks; k++) {
			// Each spark has its own cycle, and is lit in only some of them.
			double period = life * (2.2 + k * 0.7);
			double cyc = (t + k * 0.83 + seed * 0.4) / period;
			long n = (long) Math.floor(cyc);
			double age = (cyc - n) * period / life;
			if (age > 1 || hash(n * 31 + k + seed * 7) < 0.35) {
				continue;
			}
			float jx = (float) (hash(n * 17 + k) - 0.5) * 0.5F;
			float jz = (float) (hash(n * 13 + k + 5) - 0.5) * 0.5F;
			float rise = (float) (age * 1.5 - age * age * 0.3);
			float sway = (float) Math.sin(age * 6 + k) * 0.08F;
			if (!LiveRenderer.project(cam, w, h, x + jx * (float) age + sway, y + 0.7F + rise, z + jz * (float) age, p)) {
				continue;
			}
			float a = (float) (age < 0.6 ? 1 : 1 - (age - 0.6) / 0.4);
			int alpha = Math.round(255 * a * strength);
			if (alpha <= 8) {
				continue;
			}
			int sx = Math.round(p[0]);
			int sy = Math.round(p[1]);
			if (sx < 0 || sy < 0 || sx >= w || sy >= h) {
				continue;
			}
			// The brand's ember, flat: deeper as it cools.
			int colour = age < 0.5 ? 0xF0A040 : 0xD97706;
			out.fill(sx, sy, sx + size, sy + size, alpha << 24 | colour);
		}
	}

	private static double hash(long n) {
		n = (n ^ (n >>> 33)) * 0xFF51AFD7ED558CCDL;
		n = (n ^ (n >>> 33)) * 0xC4CEB9FE1A85EC53L;
		n ^= n >>> 33;
		return (n >>> 11) * 0x1.0p-53;
	}
}
