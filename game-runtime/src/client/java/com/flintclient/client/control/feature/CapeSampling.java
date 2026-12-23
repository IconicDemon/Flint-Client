package com.flintclient.client.control.feature;

import com.flintclient.client.control.store.CapeAnimation;

/**
 * How a cape texture is sampled up close: HD artwork smoothly (linear magnification), pixel art as crisp squares (nearest).
 * Far away both use the same mipmaps (trilinear, anisotropic).
 *
 * <p>Why (owner, 1.0.5 round 20): a 32 px per unit artwork cape (Crimson Bloom) seen in third person covers about 16 to 30
 * screen pixels per unit, so most of it is drawn at about 1:1 or larger. With nearest magnification there, its one-pixel lines
 * came out jagged and broken. The Store's 3D view hides the same nearest sampling with 2 to 4 times supersampling plus MSAA,
 * which a game frame doesn't have. Linear magnification draws those lines smoothly. A pixel-art cape (Minecraft's 64×32, or one
 * drawn at a few pixels per unit and then enlarged block for block) must keep its hard pixel edges, which linear would blur.
 *
 * <p>The test, on the cape region only (22 × 17 units; the elytra area may be empty), run once per texture on the loader
 * thread:
 * <ul>
 * <li>its real detail: the pixels per unit divided by the largest block size (a power of two) in which every block is one colour;</li>
 * <li>16 or more real pixels per unit: artwork. 4 or fewer: pixel art. 8: artwork only with more than {@link #ART_COLOURS}
 * colours (painted shading and gradients), else pixel art.</li>
 * </ul>
 * Pure Java; any thread; allocates only a small colour table for the 8 px per unit case.
 */
public final class CapeSampling {
	/** QA's before/after: {@code -Dflint.qa.nearestCapes=true} samples every cape and cosmetic as before round 20 (nearest up close). */
	private static final boolean QA_NEAREST = Boolean.getBoolean("flint.qa.nearestCapes");

	/** A cape with 8 real pixels per unit and more colours than this is painted art, not pixel art. */
	static final int ART_COLOURS = 256;

	private CapeSampling() {
	}

	/** Whether a {@code width × height} cape texture ({@code argb}, row by row, any 64×32 multiple) is HD art: sampled smoothly. */
	public static boolean smooth(int[] argb, int width, int height) {
		if (QA_NEAREST) {
			return false;
		}
		int scale = width / 64;
		if (scale < 8 || width != scale * 64 || height != scale * 32 || argb.length < width * height) {
			return false;
		}
		int detail = scale / blockSize(argb, width, scale);
		if (detail >= 16) {
			return true;
		}
		if (detail < 8) {
			return false;
		}
		return colours(argb, width, scale, ART_COLOURS + 1) > ART_COLOURS;
	}

	/**
	 * Whether a still cape's texture ({@code width × height}, HD art when {@code smooth}) is uploaded {@link #doubled}: HD art at
	 * 8 to 16 px per unit (a Dawn-size 1024 × 512 cape). Sampled linearly as it is, such a cape seen at about its own size or
	 * larger (third person on a 1440p screen covers 16 to 30 screen pixels per unit) is spread over two screen pixels at every
	 * edge: soft (bug 8, 1.0.9). Doubled texel for texel, its top level magnifies with edges a quarter as wide (crisp, and no
	 * jagged steps as nearest gave a painted cape), while its next level is the picture itself, so it looks exactly as before
	 * from further away. Animated capes are not doubled (their frames are written into the texture at their own size).
	 */
	public static boolean doubles(int width, int height, boolean smooth, boolean animated) {
		return doubles(width, height, smooth, animated, CapeMagnification.AS_SAMPLED);
	}

	/**
	 * {@link #doubles(int, int, boolean, boolean)} on a line whose cape textures are magnified as sampled ({@code asSampled}), or
	 * always nearest by Minecraft (1.21.1, 1.19.x: {@link CapeMagnification}), where doubling would change nothing but take four
	 * times the texture memory.
	 */
	static boolean doubles(int width, int height, boolean smooth, boolean animated, boolean asSampled) {
		int scale = width / 64;
		return asSampled && smooth && !animated && !QA_108_STILLS && width == scale * 64 && height == scale * 32 && scale >= 8 && scale <= 16;
	}

	/** QA's before/after ({@code -Dflint.qa.capes108=true}): still HD capes uploaded at their own size, as 1.0.8 did. */
	private static final boolean QA_108_STILLS = Boolean.getBoolean("flint.qa.capes108");

	/** {@code argb} ({@code width × height}) at twice the size, every pixel a 2 × 2 block of itself (nearest). Pure; any thread. */
	public static int[] doubled(int[] argb, int width, int height) {
		int w2 = width * 2;
		int[] out = new int[w2 * height * 2];
		for (int y = 0; y < height; y++) {
			int row = y * width;
			int at = y * 2 * w2;
			for (int x = 0; x < width; x++) {
				int p = argb[row + x];
				out[at + x * 2] = p;
				out[at + x * 2 + 1] = p;
			}
			System.arraycopy(out, at, out, at + w2, w2);
		}
		return out;
	}

	/** The smallest side of a model texture that can be HD art (a pixel-art model's texture is 16 to 128 pixels). */
	static final int MODEL_MIN_SIDE = 256;

	/**
	 * Whether a 3D cosmetic's {@code width × height} texture is HD art: at least {@link #MODEL_MIN_SIDE} on its smaller side once
	 * any block upscale is taken out, with more than {@link #ART_COLOURS} colours. Its model's texel density is unknown, so the
	 * bar is higher than a cape's: a 128 px pixel-art hat enlarged 4 times stays pixel art.
	 */
	public static boolean smoothModel(int[] argb, int width, int height) {
		if (QA_NEAREST || Math.min(width, height) < MODEL_MIN_SIDE || argb.length < width * height) {
			return false;
		}
		int block = 1;
		while (block < 32 && width % (block * 2) == 0 && height % (block * 2) == 0 && uniformArea(argb, width, width, height, block * 2)) {
			block *= 2;
		}
		return Math.min(width, height) / block >= MODEL_MIN_SIDE && countColours(argb, width, width, height, ART_COLOURS + 1) > ART_COLOURS;
	}

	/** The largest power-of-two block (at most {@code scale}) in which every block of the cape region is a single colour. */
	static int blockSize(int[] argb, int width, int scale) {
		int block = 1;
		while (block < scale && uniform(argb, width, scale, block * 2)) {
			block *= 2;
		}
		return block;
	}

	/** Whether every {@code b × b} block of the cape region is one colour (fully transparent pixels count as one colour). */
	private static boolean uniform(int[] argb, int width, int scale, int b) {
		return uniformArea(argb, width, CapeAnimation.ATLAS_WIDTH * scale, CapeAnimation.ATLAS_HEIGHT * scale, b);
	}

	/** Whether every {@code b × b} block of the top left {@code w × h} of a {@code width}-wide picture is one colour. */
	private static boolean uniformArea(int[] argb, int width, int w, int h, int b) {
		for (int y = 0; y < h; y++) {
			int top = y - y % b;
			int row = y * width;
			int topRow = top * width;
			for (int x = 0; x < w; x++) {
				if (norm(argb[row + x]) != norm(argb[topRow + x - x % b])) {
					return false;
				}
			}
		}
		return true;
	}

	private static int norm(int argb) {
		return argb >>> 24 == 0 ? 0 : argb;
	}

	/** How many colours the cape region has, counted up to {@code max} (then it stops). */
	static int colours(int[] argb, int width, int scale, int max) {
		return countColours(argb, width, CapeAnimation.ATLAS_WIDTH * scale, CapeAnimation.ATLAS_HEIGHT * scale, max);
	}

	/** How many colours the top left {@code w × h} of a {@code width}-wide picture has, counted up to {@code max}. */
	private static int countColours(int[] argb, int width, int w, int h, int max) {
		int[] table = new int[1024];
		boolean[] used = new boolean[table.length];
		int count = 0;
		for (int y = 0; y < h; y++) {
			int row = y * width;
			for (int x = 0; x < w; x++) {
				int c = norm(argb[row + x]);
				int i = (c * 0x9E3779B1 >>> 22) & (table.length - 1);
				while (used[i] && table[i] != c) {
					i = (i + 1) & (table.length - 1);
				}
				if (!used[i]) {
					used[i] = true;
					table[i] = c;
					if (++count >= max) {
						return count;
					}
				}
			}
		}
		return count;
	}

	/**
	 * {@code pixels} ({@code width × height}; {@code alphaMask} the alpha byte of their layout) with every fully transparent pixel
	 * next to a visible one given the average colour of its visible neighbours (still fully transparent). Linear filtering blends
	 * a visible pixel with its transparent neighbour: with the neighbour's own colour (usually black) the edge of a cut-out
	 * shape (the elytra drawn from the cape, a hole in a cape) got a dark halo; with this it fades in its own colour. Nothing is
	 * visible that wasn't. Answers {@code pixels} itself when there is no such pixel, else a new array. Pure; any thread.
	 */
	public static int[] bleed(int[] pixels, int width, int height, int alphaMask) {
		int[] out = null;
		int shift = Integer.numberOfTrailingZeros(alphaMask);
		for (int y = 0; y < height; y++) {
			int row = y * width;
			for (int x = 0; x < width; x++) {
				int p = pixels[row + x];
				if ((p & alphaMask) != 0) {
					continue;
				}
				int n = 0;
				int c0 = 0;
				int c1 = 0;
				int c2 = 0;
				for (int k = 0; k < 4; k++) {
					int nx = x + (k == 0 ? -1 : k == 1 ? 1 : 0);
					int ny = y + (k == 2 ? -1 : k == 3 ? 1 : 0);
					if (nx < 0 || ny < 0 || nx >= width || ny >= height) {
						continue;
					}
					int q = pixels[ny * width + nx];
					if ((q & alphaMask) == 0) {
						continue;
					}
					q &= ~alphaMask;
					// The three colour bytes, wherever the alpha byte is: shifted so alpha would be the top byte.
					int r = shift == 24 ? q : q >>> 8;
					c0 += r & 0xFF;
					c1 += r >>> 8 & 0xFF;
					c2 += r >>> 16 & 0xFF;
					n++;
				}
				if (n == 0) {
					continue;
				}
				if (out == null) {
					out = pixels.clone();
				}
				int rgb = (c0 + n / 2) / n | (c1 + n / 2) / n << 8 | (c2 + n / 2) / n << 16;
				out[row + x] = shift == 24 ? rgb : rgb << 8;
			}
		}
		return out == null ? pixels : out;
	}

	/** The average colour of the given transparent pixels that have one (alpha 0 at {@code as}), alpha 0; 0 when none has. */
	public static int transparentAverage(int p0, int p1, int p2, int p3, int as, int s1) {
		int mask = ~(0xFF << as);
		int n = 0;
		int c0 = 0;
		int c1 = 0;
		int c2 = 0;
		for (int i = 0; i < 4; i++) {
			int p = (i == 0 ? p0 : i == 1 ? p1 : i == 2 ? p2 : p3) & mask;
			if (p == 0) {
				continue;
			}
			c0 += p >>> s1 & 0xFF;
			c1 += p >>> s1 + 8 & 0xFF;
			c2 += p >>> s1 + 16 & 0xFF;
			n++;
		}
		return n == 0 ? 0 : (c0 + n / 2) / n << s1 | (c1 + n / 2) / n << s1 + 8 | (c2 + n / 2) / n << s1 + 16;
	}
}
