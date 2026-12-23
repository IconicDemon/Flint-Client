package com.flintclient.client.control.rshift;

import com.flintclient.client.platform.Images;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Pixels;
import com.flintclient.client.ui.kit.ds.DsTheme;
import java.io.InputStream;
import org.jspecify.annotations.Nullable;

/**
 * The picture behind the Right Shift preview stages (a HUD mod's page, Music, the training mods, the crosshair's Scene): a
 * real Minecraft day, captured in game (vanilla, HUD hidden), bundled at {@code assets/flintclient/textures/gui/preview/}
 * in two sizes. Drawn cover-fit: scaled to fill the box and centre-cropped, never stretched, made at the box's own pixel size
 * (an area average from the smallest picture that covers it, so it stays sharp at every GUI scale and resolution) and drawn
 * one texel a pixel. The pictures are decoded once, off the render thread; until then a box shows the theme's surface.
 * Platform-free (the platform's {@link Texture} and {@link Images}); allocation-free while a box keeps its size.
 */
final class PreviewBackdrop {
	/** 1920 x 1080 and 960 x 540, the same frame. */
	private static final String LARGE = "/assets/flintclient/textures/gui/preview/day.jpg";
	private static final String SMALL = "/assets/flintclient/textures/gui/preview/day_small.jpg";
	/** How far down the crop sits when a box is wider than the picture (0 top, 1 bottom): the horizon stays in its upper part. */
	static final float FOCUS_Y = 0.55F;

	private static final Source LARGE_SOURCE = new Source(LARGE);
	private static final Source SMALL_SOURCE = new Source(SMALL);

	private PreviewBackdrop() {
	}

	/** One decoded picture, read once by a worker thread at its first use. */
	private static final class Source {
		private final String path;
		private volatile @Nullable Pixels pixels;
		private volatile boolean started;
		private volatile boolean failed;

		Source(String path) {
			this.path = path;
		}

		@Nullable Pixels get() {
			Pixels p = pixels;
			if (p != null || failed) {
				return p;
			}
			if (!started) {
				started = true;
				Thread t = new Thread(this::load, "Flint preview picture");
				t.setDaemon(true);
				t.setPriority(Thread.MIN_PRIORITY);
				t.start();
			}
			return null;
		}

		private void load() {
			try (InputStream in = PreviewBackdrop.class.getResourceAsStream(path)) {
				Pixels p = in == null ? null : Images.decode(in.readAllBytes());
				if (p == null || p.width() <= 0 || p.height() <= 0) {
					failed = true;
				} else {
					pixels = p;
				}
			} catch (Exception | LinkageError e) {
				failed = true;
			}
		}
	}

	/**
	 * The picture cover-fit to {@code w × h} pixels (ARGB, opaque), or null while it is still being read (or this jar
	 * doesn't carry it). For a preview that reads the colours behind what it draws (the crosshair's).
	 */
	static int @Nullable [] pixels(int w, int h) {
		if (w <= 0 || h <= 0) {
			return null;
		}
		// The smaller picture when it covers the box without being enlarged, else the larger.
		Pixels small = SMALL_SOURCE.get();
		float need = Math.max(w, h * 16F / 9F);
		Pixels src = need <= 960 && small != null ? small : LARGE_SOURCE.get();
		if (src == null) {
			src = small;
		}
		return src == null ? null : cover(src, w, h, FOCUS_Y);
	}

	/** {@code src} scaled to cover {@code w × h} and cropped there (centred across, at {@code focusY} down). Pure. */
	static int[] cover(Pixels src, int w, int h, float focusY) {
		int sw = src.width();
		int sh = src.height();
		float s = Math.max(w / (float) sw, h / (float) sh);
		float cw = w / s;
		float ch = h / s;
		float cx = (sw - cw) / 2;
		float cy = (sh - ch) * Math.max(0, Math.min(1, focusY));
		Taps tx = Taps.of(w, cx, cw, sw);
		Taps ty = Taps.of(h, cy, ch, sh);
		int rows0 = ty.first();
		int rows1 = ty.last() + 1;
		int[] in = src.argb();
		// Across first, only the rows the second pass reads: three floats a pixel.
		float[] mid = new float[(rows1 - rows0) * w * 3];
		for (int r = rows0; r < rows1; r++) {
			int at = r * sw;
			int o = (r - rows0) * w * 3;
			for (int x = 0; x < w; x++) {
				float red = 0;
				float green = 0;
				float blue = 0;
				for (int k = tx.start[x]; k < tx.start[x + 1]; k++) {
					int p = in[at + tx.index[k]];
					float wt = tx.weight[k];
					red += (p >>> 16 & 0xFF) * wt;
					green += (p >>> 8 & 0xFF) * wt;
					blue += (p & 0xFF) * wt;
				}
				mid[o++] = red;
				mid[o++] = green;
				mid[o++] = blue;
			}
		}
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				float red = 0;
				float green = 0;
				float blue = 0;
				for (int k = ty.start[y]; k < ty.start[y + 1]; k++) {
					int o = ((ty.index[k] - rows0) * w + x) * 3;
					float wt = ty.weight[k];
					red += mid[o] * wt;
					green += mid[o + 1] * wt;
					blue += mid[o + 2] * wt;
				}
				out[y * w + x] = 0xFF000000 | clamp(red) << 16 | clamp(green) << 8 | clamp(blue);
			}
		}
		return out;
	}

	private static int clamp(float v) {
		return Math.max(0, Math.min(255, Math.round(v)));
	}

	/**
	 * One axis's resampling taps: each output pixel's source pixels and weights (summing to 1). Smaller: the area each output
	 * pixel covers (a box, so nothing aliases and nothing blurs more than it must); larger: between the two nearest (linear).
	 */
	private static final class Taps {
		final int[] start;
		final int[] index;
		final float[] weight;

		private Taps(int[] start, int[] index, float[] weight) {
			this.start = start;
			this.index = index;
			this.weight = weight;
		}

		int first() {
			int m = Integer.MAX_VALUE;
			for (int i = 0; i < start[start.length - 1]; i++) {
				m = Math.min(m, index[i]);
			}
			return m == Integer.MAX_VALUE ? 0 : m;
		}

		int last() {
			int m = 0;
			for (int i = 0; i < start[start.length - 1]; i++) {
				m = Math.max(m, index[i]);
			}
			return m;
		}

		static Taps of(int n, float from, float len, int srcN) {
			float ratio = len / n;
			int per = ratio >= 1 ? (int) Math.ceil(ratio) + 2 : 2;
			int[] start = new int[n + 1];
			int[] index = new int[n * per];
			float[] weight = new float[n * per];
			int k = 0;
			for (int i = 0; i < n; i++) {
				start[i] = k;
				float centre = from + (i + 0.5F) * ratio;
				int begin = k;
				float total = 0;
				if (ratio >= 1) {
					float a = centre - ratio / 2;
					float b = centre + ratio / 2;
					for (int j = (int) Math.floor(a); j < (int) Math.ceil(b); j++) {
						float wt = Math.min(b, j + 1) - Math.max(a, j);
						if (wt <= 0) {
							continue;
						}
						index[k] = Math.max(0, Math.min(srcN - 1, j));
						weight[k++] = wt;
						total += wt;
					}
				} else {
					float p = centre - 0.5F;
					int j = (int) Math.floor(p);
					float f = p - j;
					index[k] = Math.max(0, Math.min(srcN - 1, j));
					weight[k++] = 1 - f;
					index[k] = Math.max(0, Math.min(srcN - 1, j + 1));
					weight[k++] = f;
					total = 1;
				}
				for (int q = begin; q < k; q++) {
					weight[q] /= total;
				}
			}
			start[n] = k;
			return new Taps(start, index, weight);
		}
	}

	/** One preview box's picture: made again only when the box's pixel size changes, drawn one texel a pixel. Render thread. */
	static final class Stage {
		private final String path;
		private @Nullable Texture texture;
		private int texW;
		private int texH;

		/** {@code path}: the texture's name, one per box (two boxes on screen never share one). */
		Stage(String path) {
			this.path = path;
		}

		/** The picture over the pixel box (the caller clips and rounds it); the theme's surface while it is being read. */
		void draw(Canvas c, int x, int y, int w, int h) {
			if (w <= 0 || h <= 0) {
				return;
			}
			if (texture == null || texW != w || texH != h) {
				int[] argb = pixels(w, h);
				if (argb == null) {
					c.fill(x, y, x + w, y + h, DsTheme.SURFACE_2);
					return;
				}
				Texture old = texture;
				if (old != null) {
					old.release();
				}
				texture = Texture.upload(path, w, h, argb, false);
				texW = w;
				texH = h;
			}
			c.texture(texture, x, y, w, h, texW, texH, 0xFFFFFFFF);
		}

		/**
		 * The picture over the pixel box with its corners rounded by {@code radius} pixels: the corner rows drawn one pixel row at a
		 * time, each as wide as the curve allows, so the surface under it shows at the corners (no corner fill painted over it).
		 */
		void drawRounded(Canvas c, int x, int y, int w, int h, int radius) {
			if (w <= 0 || h <= 0) {
				return;
			}
			int rad = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
			if (rad == 0) {
				draw(c, x, y, w, h);
				return;
			}
			if (texture == null || texW != w || texH != h) {
				int[] argb = pixels(w, h);
				if (argb == null) {
					c.roundRect(x, y, w, h, rad, DsTheme.SURFACE_2);
					return;
				}
				Texture old = texture;
				if (old != null) {
					old.release();
				}
				texture = Texture.upload(path, w, h, argb, false);
				texW = w;
				texH = h;
			}
			Texture tex = texture;
			for (int i = 0; i < rad; i++) {
				float dy = rad - i - 0.5F;
				int inset = Math.round(rad - (float) Math.sqrt(Math.max(0, rad * (float) rad - dy * dy)));
				int rw = w - 2 * inset;
				if (rw <= 0) {
					continue;
				}
				c.textureRegion(tex, x + inset, y + i, rw, 1, inset, i, rw, 1, texW, texH, 0xFFFFFFFF);
				c.textureRegion(tex, x + inset, y + h - i - 1, rw, 1, inset, h - i - 1, rw, 1, texW, texH, 0xFFFFFFFF);
			}
			c.textureRegion(tex, x, y + rad, w, h - 2 * rad, 0, rad, w, h - 2 * rad, texW, texH, 0xFFFFFFFF);
		}
	}
}
