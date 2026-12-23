package com.flintclient.client.control.feature;

import com.flintclient.client.control.store.CapeAnimation;
import java.nio.ByteOrder;

/**
 * An animated cape's frames as the game keeps them: the cape region (22×17 atlas units) of each frame, at {@link #keptScale}
 * pixels per unit, one {@code int[]} per frame in the layout the engine writes ({@link Layout}), so showing a frame is one copy
 * and one upload of that rectangle.
 *
 * <ul>
 * <li>Scale: the animation's own, up to {@link #MAX_SCALE} (32 px per unit, the Store's HD animations: a 2048×1024 cape, kept
 * pixel for pixel, never box-downscaled), halved only while the frames would take more than the budget they are given
 * ({@link #MAX_BYTES} a cape at the most): a cape seen up close on a 1440p screen covers more than 16 px per unit, so HD art
 * kept at 16 looked soft.</li>
 * <li>Downscaling is a box filter weighted by alpha (a transparent pixel adds no colour; a pixel whose average alpha rounds to
 * 0 is transparent black, as the Store's own strips keep it).</li>
 * </ul>
 * Pure Java; version-neutral.
 */
public final class CapeFrames {
	/** The most pixels per atlas unit frames are kept and drawn at. */
	public static final int MAX_SCALE = 32;
	/**
	 * What one cape's frames may take at most: the longest animation the Store takes ({@link CapeAnimation#MAX_FRAMES} frames)
	 * at {@link #MAX_SCALE}, about 175 MiB, so a worn HD cape is never halved for its length. Before 1.0.9 this was 96 MiB (65
	 * frames at 32), and every HD cape of 66 frames or more (the Store's newer ones run 72 to 120) was worn at 16 px per unit
	 * and magnified: the "blurry again" capes (owner 12-20). The game's own budget ({@code StoreCapes.MAX_FRAME_BYTES}, from the
	 * heap) still caps it: on a small heap a long one is halved, as before.
	 */
	public static final long MAX_BYTES = bytes(CapeAnimation.MAX_FRAMES, MAX_SCALE);
	/** {@link #MAX_BYTES} before 1.0.9 (96 MiB), for QA's before/after ({@code -Dflint.qa.capes108=true}) and the smallest budget. */
	public static final long MAX_BYTES_108 = 96L * 1024 * 1024;
	private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

	/** How frames are kept: the layout an engine's texture writes take. */
	public enum Layout {
		/** {@code 0xAARRGGBB} ints: Minecraft 1.8.9's textures ({@code GL_BGRA}, {@code GL_UNSIGNED_INT_8_8_8_8_REV}). */
		ARGB,
		/**
		 * The bytes R, G, B, A in memory, read as this machine's ints ({@code NativeImage}'s pixels, {@code 0xAABBGGRR} on a
		 * little-endian machine): copied into a native image as they are.
		 */
		RGBA_BYTES;

		/** {@code argb} in this layout. */
		public int from(int argb) {
			if (this == ARGB) {
				return argb;
			}
			return LITTLE_ENDIAN ? argb & 0xFF00FF00 | argb >>> 16 & 0xFF | (argb & 0xFF) << 16 : argb << 8 | argb >>> 24;
		}
	}

	private CapeFrames() {
	}

	/** The scale {@code animation}'s frames are kept at: its own, at most {@link #MAX_SCALE}, halved until they fit {@code maxBytes}. */
	public static int keptScale(CapeAnimation animation, long maxBytes) {
		int scale = Math.min(animation.scale(), MAX_SCALE);
		while (scale > 1 && bytes(animation.frameCount(), scale) > maxBytes) {
			scale /= 2;
		}
		return scale;
	}

	/** The front of a cape (10 × 16 of its 22 × 17 units, from (1, 1)): what the Cosmetics window shows. */
	public static final int FRONT_WIDTH = 10;
	public static final int FRONT_HEIGHT = 16;

	/** The front of {@code frame} (a whole frame at {@code scale} pixels per unit, in any layout): {@code FRONT_WIDTH × scale} wide. */
	public static int[] front(int[] frame, int scale) {
		int width = CapeAnimation.ATLAS_WIDTH * scale;
		int w = FRONT_WIDTH * scale;
		int h = FRONT_HEIGHT * scale;
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			System.arraycopy(frame, (scale + y) * width + scale, out, y * w, w);
		}
		return out;
	}

	/** What {@code frames} frames take at {@code scale} pixels per unit. */
	public static long bytes(int frames, int scale) {
		return (long) frames * CapeAnimation.ATLAS_WIDTH * scale * CapeAnimation.ATLAS_HEIGHT * scale * 4;
	}

	/**
	 * Copies the {@code count} frames of a decoded strip ({@code argb}: frames {@code ATLAS_WIDTH × scale} wide stacked top to
	 * bottom, each {@code ATLAS_HEIGHT × scale} tall) into {@code out[first …]}, each at {@code keptScale} in {@code layout}.
	 * {@code scale} must be {@code keptScale} times a power of two.
	 */
	public static void slice(int[] argb, int scale, int first, int count, int keptScale, Layout layout, int[][] out) {
		int width = CapeAnimation.ATLAS_WIDTH * scale;
		int height = CapeAnimation.ATLAS_HEIGHT * scale;
		for (int k = 0; k < count; k++) {
			out[first + k] = scaled(argb, width, k * height, scale / keptScale, layout);
		}
	}

	/**
	 * {@code src} ({@code sw × sh} pixels in {@code layout}) area-averaged to {@code dw × dh} (each no larger than the source): every
	 * output pixel the average of exactly the source area under it, partial pixels at its edges weighted by how much of them
	 * it covers, each colour weighted by alpha (a transparent pixel adds no colour, as {@link #scaled} and the mip levels do).
	 * Any ratio, not only powers of two: the Cosmetics window's preview player is drawn from frames made this way at the size
	 * it is shown ({@link StoreCapes#preview}), so it is as sharp as the art allows there, with no mipmap blur and no shimmer.
	 * Pure; allocates the output and two small tables.
	 */
	public static int[] area(int[] src, int sw, int sh, Layout layout, int dw, int dh) {
		int alphaShift = layout.from(0xFF000000) == 0xFF000000 ? 24 : 0;
		int firstShift = alphaShift == 24 ? 0 : 8;
		int[] xs = new int[dw + 1];
		float[] xw = new float[dw * (sw / dw + 2) + 2];
		int[] xn = new int[dw];
		spans(sw, dw, xs, xn, xw);
		int[] ys = new int[dh + 1];
		float[] yw = new float[dh * (sh / dh + 2) + 2];
		int[] yn = new int[dh];
		spans(sh, dh, ys, yn, yw);
		int[] out = new int[dw * dh];
		int ywAt = 0;
		for (int y = 0; y < dh; y++) {
			int y0 = ys[y];
			int ny = yn[y];
			int xwAt = 0;
			for (int x = 0; x < dw; x++) {
				int x0 = xs[x];
				int nx = xn[x];
				float a = 0;
				float c0 = 0;
				float c1 = 0;
				float c2 = 0;
				float area = 0;
				for (int j = 0; j < ny; j++) {
					float wy = yw[ywAt + j];
					int row = (y0 + j) * sw + x0;
					for (int i = 0; i < nx; i++) {
						float w = wy * xw[xwAt + i];
						int p = src[row + i];
						float pa = (p >>> alphaShift & 0xFF) * w;
						area += w;
						a += pa;
						c0 += (p >>> firstShift & 0xFF) * pa;
						c1 += (p >>> firstShift + 8 & 0xFF) * pa;
						c2 += (p >>> firstShift + 16 & 0xFF) * pa;
					}
				}
				xwAt += nx;
				int alpha = Math.round(a / area);
				if (alpha <= 0) {
					continue;
				}
				out[y * dw + x] = Math.min(255, alpha) << alphaShift | channel(c0, a) << firstShift | channel(c1, a) << firstShift + 8
					| channel(c2, a) << firstShift + 16;
			}
			ywAt += ny;
		}
		return out;
	}

	private static int channel(float sum, float alpha) {
		return Math.min(255, Math.round(sum / alpha));
	}

	/**
	 * For each of {@code to} output pixels along one axis of {@code from} source pixels: its first source pixel ({@code start}),
	 * how many it covers ({@code count}) and each one's share (into {@code weights}, one run after the other).
	 */
	private static void spans(int from, int to, int[] start, int[] count, float[] weights) {
		double step = (double) from / to;
		int at = 0;
		for (int o = 0; o < to; o++) {
			double lo = o * step;
			double hi = Math.min(from, (o + 1) * step);
			int first = (int) Math.floor(lo);
			int last = Math.min(from - 1, (int) Math.ceil(hi) - 1);
			start[o] = first;
			int n = 0;
			for (int s = first; s <= last; s++) {
				double w = Math.min(s + 1, hi) - Math.max(s, lo);
				if (w > 1e-6) {
					weights[at + n] = (float) w;
				} else {
					weights[at + n] = 0;
				}
				n++;
			}
			count[o] = n;
			at += n;
		}
	}

	/**
	 * The frame of {@code argb} ({@code width} wide) whose top row is {@code top}, a frame {@code ATLAS_WIDTH × ATLAS_HEIGHT}
	 * units of {@code factor × unit} pixels each, box-filtered down by {@code factor}, in {@code layout}.
	 */
	static int[] scaled(int[] argb, int width, int top, int factor, Layout layout) {
		int w = width / factor;
		int h = CapeAnimation.ATLAS_HEIGHT * (width / CapeAnimation.ATLAS_WIDTH) / factor;
		int[] frame = new int[w * h];
		if (factor == 1) {
			for (int y = 0; y < h; y++) {
				int row = (top + y) * width;
				for (int x = 0; x < w; x++) {
					frame[y * w + x] = layout.from(argb[row + x]);
				}
			}
			return frame;
		}
		int n = factor * factor;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int a = 0;
				int r = 0;
				int g = 0;
				int b = 0;
				for (int j = 0; j < factor; j++) {
					int row = (top + y * factor + j) * width + x * factor;
					for (int i = 0; i < factor; i++) {
						int p = argb[row + i];
						int pa = p >>> 24;
						a += pa;
						r += (p >>> 16 & 0xFF) * pa;
						g += (p >>> 8 & 0xFF) * pa;
						b += (p & 0xFF) * pa;
					}
				}
				int alpha = (a + n / 2) / n;
				int pixel = alpha == 0 ? 0 : alpha << 24 | (r + a / 2) / a << 16 | (g + a / 2) / a << 8 | (b + a / 2) / a;
				frame[y * w + x] = layout.from(pixel);
			}
		}
		return frame;
	}
}
