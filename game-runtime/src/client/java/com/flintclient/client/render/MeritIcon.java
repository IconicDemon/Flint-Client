package com.flintclient.client.render;

import com.flintclient.client.FlintLog;
import com.flintclient.client.platform.Images;
import com.flintclient.client.platform.Texture;
import org.jspecify.annotations.Nullable;

/**
 * The Merit, Flint's earned currency, in its official pixel art: the owner's 23 × 23 compass star ({@code textures/gui/merit.png},
 * the website's {@code merit-star-23}), the same star in greys, and the 31 × 31 cluster ({@code merit_cluster.png}, the brand's
 * {@code merit-cluster-31}). The one way Flint draws a Merit in game, on every line (1.8.9 included): pixel-exact, at a whole
 * multiple of the art's own pixels in physical pixels (the size asked for rounded down, at least 1×), sampled nearest, never
 * smoothed, in the art's own colours (no tint: a colour passed in keeps only its alpha, which is plain opacity, for a dimmed
 * claimed day).
 *
 * <p>A small GUI only (fewer than {@link #SMALL_GUI} pixels a unit, 854 × 480): a star asked for under 1× is drawn from the
 * hand-pixelled 15, 11, 9 and 7 px stars ({@code merit_<size>.png}, same palette and outline), the largest that fits, so it
 * stands the size of its text with its outline crisp; never smaller than the 7 px star, never averaged (only the cluster is
 * averaged down, once per size). At 720p and up it is the 23 px art as always. Render thread; a missing picture draws nothing.
 */
public final class MeritIcon {
	public static final String PATH = "textures/gui/merit.png";
	public static final String CLUSTER_PATH = "textures/gui/merit_cluster.png";
	/** The star's art, pixels across. */
	public static final int STAR_PIXELS = 23;
	/** The cluster's art, pixels across. */
	public static final int CLUSTER_PIXELS = 31;
	/** Fewer pixels a unit than this is a small GUI (854 × 480 is 1), where a star may be drawn under 1×. */
	public static final float SMALL_GUI = 1.25F;
	/** The hand-pixelled small stars, largest first ({@code textures/gui/merit_<size>.png}). */
	static final int[] SMALL_STARS = {15, 11, 9, 7};

	private static final Art STAR = new Art(PATH, "merit", false, SMALL_STARS);
	private static final Art GREY = new Art(PATH, "merit-grey", true, SMALL_STARS);
	private static final Art CLUSTER = new Art(CLUSTER_PATH, "merit-cluster", false, new int[0]);

	private MeritIcon() {
	}

	/**
	 * The star centred on ({@code centerX}, {@code centerY}) at {@link #crispSize(int, float) crispSize(sizePx, scale)}, in its
	 * own colours at {@code argb}'s alpha.
	 */
	public static void draw(Canvas c, int centerX, int centerY, int sizePx, int argb) {
		STAR.draw(c, centerX, centerY, sizePx, argb);
	}

	/** The star in greys (its own light and shade kept, the gold taken out), drawn as {@link #draw}. */
	public static void drawGrey(Canvas c, int centerX, int centerY, int sizePx, int argb) {
		GREY.draw(c, centerX, centerY, sizePx, argb);
	}

	/** The cluster (a big star with two small ones), drawn as {@link #draw} in multiples of its 31 pixels. */
	public static void drawCluster(Canvas c, int centerX, int centerY, int sizePx, int argb) {
		CLUSTER.draw(c, centerX, centerY, sizePx, argb);
	}

	/**
	 * The star for sizes that change every frame (Merits flying, a pulse): the same pixel-exact drawing as {@link #draw}, so a
	 * changing size steps from one whole multiple to the next.
	 */
	public static void drawMoving(Canvas c, int centerX, int centerY, int sizePx, int argb) {
		STAR.draw(c, centerX, centerY, sizePx, argb);
	}

	/** The size the star is drawn at for {@code sizePx} at 720p and up: its 23 pixels times {@code sizePx / 23} rounded down, at least 1×. */
	public static int crispSize(int sizePx) {
		return snap(sizePx, STAR_PIXELS);
	}

	/** The size the star is drawn at for {@code sizePx} at {@code unitScale} pixels a unit (a small GUI may go under 1×). */
	public static int crispSize(int sizePx, float unitScale) {
		return unitScale < SMALL_GUI && sizePx < STAR_PIXELS ? smallSize(sizePx, SMALL_STARS) : crispSize(sizePx);
	}

	/** The whole multiple of the star's 23 pixels nearest {@code sizePx} (at least one), for a layout to aim at. */
	public static int crispStar(int sizePx) {
		return Math.max(1, Math.round(sizePx / (float) STAR_PIXELS)) * STAR_PIXELS;
	}

	/** {@link #crispStar(int)} at {@code unitScale} pixels a unit: in a small GUI a star well under 1× is aimed at what it draws. */
	public static int crispStar(int sizePx, float unitScale) {
		return unitScale < SMALL_GUI && sizePx < STAR_PIXELS - 3 ? smallSize(sizePx, SMALL_STARS) : crispStar(sizePx);
	}

	/**
	 * The star beside a line of text (a balance, "Claim +20") at {@code unitScale} pixels a kit unit: 23 px, 46 px from 2.5 up
	 * (2560x1440 and larger), so it never looks smaller than the digits next to it (review 12-20). Whole multiples only.
	 */
	public static int textStar(float unitScale) {
		return (unitScale >= TEXT_STAR_DOUBLE ? 2 : 1) * STAR_PIXELS;
	}

	/** Pixels a kit unit from which {@link #textStar} draws the star at 2×. */
	static final float TEXT_STAR_DOUBLE = 2.5F;

	/** The whole multiple of the cluster's 31 pixels nearest {@code sizePx} (at least one). */
	public static int crispCluster(int sizePx) {
		return Math.max(1, Math.round(sizePx / (float) CLUSTER_PIXELS)) * CLUSTER_PIXELS;
	}

	/** {@code artPx} times the whole number of times it fits in {@code sizePx} (rounded down), at least {@code artPx}. */
	static int snap(int sizePx, int artPx) {
		return Math.max(1, sizePx / artPx) * artPx;
	}

	/**
	 * Under 1× in a small GUI: the largest hand-pixelled size that fits {@code sizePx}, else the smallest hand-pixelled one (a
	 * star is never averaged into a smudge); an art with none (the cluster): {@code sizePx} itself, averaged.
	 */
	static int smallSize(int sizePx, int[] sizes) {
		for (int v : sizes) {
			if (v <= sizePx) {
				return v;
			}
		}
		return sizes.length > 0 ? sizes[sizes.length - 1] : Math.max(1, sizePx);
	}

	/** {@code argb}'s alpha over white: the art's own colours at that opacity (no tint). */
	static int opacityOnly(int argb) {
		return argb | 0x00FFFFFF;
	}

	/** One picture of the Merit: read once, uploaded once at its own size (sampled nearest), drawn at whole multiples of it. */
	private static final class Art {
		private final String path;
		private final String name;
		private final boolean grey;
		/** The hand-pixelled sizes under 1× this art has, largest first. */
		private final int[] sizes;
		private @Nullable Pixels pixels;
		private boolean read;
		private @Nullable Texture texture;
		/** Each size under 1× (index = size in pixels): a hand-pixelled star, or the art averaged down; made the first time drawn. */
		private @Nullable Texture @Nullable [] small;

		Art(String path, String name, boolean grey, int[] sizes) {
			this.path = path;
			this.name = name;
			this.grey = grey;
			this.sizes = sizes;
		}

		void draw(Canvas c, int centerX, int centerY, int sizePx, int argb) {
			Pixels art = art();
			if (art == null || sizePx <= 0 || argb >>> 24 == 0) {
				return;
			}
			int n = art.width();
			if (sizePx < n && c.unitScale() < SMALL_GUI) {
				int s = smallSize(sizePx, sizes);
				c.texture(small(art, s), centerX - s / 2, centerY - s / 2, s, s, s, s, opacityOnly(argb));
				return;
			}
			int s = snap(sizePx, n);
			c.texture(texture(art), centerX - s / 2, centerY - s / 2, s, s, n, n, opacityOnly(argb));
		}

		private Texture small(Pixels art, int size) {
			@Nullable Texture[] all = small;
			if (all == null) {
				all = new Texture[art.width()];
				small = all;
			}
			Texture t = all[size];
			if (t == null) {
				Pixels p = null;
				for (int v : sizes) {
					if (v == size) {
						p = hand(size);
					}
				}
				if (p == null || p.width() != size) {
					p = shrink(art, size);
				}
				t = Texture.upload(name + "/x" + size, size, size, p.argb(), false);
				all[size] = t;
			}
			return t;
		}

		/** The hand-pixelled star {@code size} px across (greyed for the grey art), or null where it can't be read. */
		private @Nullable Pixels hand(int size) {
			String p = path.replace(".png", "_" + size + ".png");
			try {
				Pixels px = Images.read(p);
				return grey ? grey(px) : px;
			} catch (java.io.IOException | RuntimeException e) {
				FlintLog.LOGGER.warn("Flint: couldn't read the Merit picture " + p, e);
				return null;
			}
		}

		private Texture texture(Pixels art) {
			Texture t = texture;
			if (t == null) {
				t = Texture.upload(name + "/crisp", art.width(), art.height(), art.argb(), false);
				texture = t;
			}
			return t;
		}

		private @Nullable Pixels art() {
			if (!read) {
				read = true;
				try {
					Pixels p = Images.read(path);
					pixels = grey ? grey(p) : p;
				} catch (java.io.IOException | RuntimeException e) {
					FlintLog.LOGGER.warn("Flint: couldn't read the Merit picture " + path, e);
				}
			}
			return pixels;
		}
	}

	/**
	 * {@code src} (square) averaged down to {@code size} × {@code size}: each new pixel the area-weighted mean of the art's pixels
	 * under it, colour weighted by alpha so the star's edge doesn't darken. Pure.
	 */
	static Pixels shrink(Pixels src, int size) {
		int n = src.width();
		int[] in = src.argb();
		int[] out = new int[size * size];
		double step = n / (double) size;
		for (int oy = 0; oy < size; oy++) {
			double y0 = oy * step;
			double y1 = y0 + step;
			for (int ox = 0; ox < size; ox++) {
				double x0 = ox * step;
				double x1 = x0 + step;
				double a = 0;
				double r = 0;
				double g = 0;
				double b = 0;
				for (int sy = (int) y0; sy < Math.min(n, (int) Math.ceil(y1)); sy++) {
					double wy = Math.min(y1, sy + 1) - Math.max(y0, sy);
					for (int sx = (int) x0; sx < Math.min(n, (int) Math.ceil(x1)); sx++) {
						double w = wy * (Math.min(x1, sx + 1) - Math.max(x0, sx));
						int p = in[sy * n + sx];
						double pa = (p >>> 24) * w;
						a += pa;
						r += (p >> 16 & 0xFF) * pa;
						g += (p >> 8 & 0xFF) * pa;
						b += (p & 0xFF) * pa;
					}
				}
				int oa = (int) Math.round(a / (step * step));
				if (oa == 0) {
					continue;
				}
				out[oy * size + ox] = Math.min(255, oa) << 24 | (int) Math.round(r / a) << 16 | (int) Math.round(g / a) << 8
						| (int) Math.round(b / a);
			}
		}
		return new Pixels(size, size, out);
	}

	/** {@code src} in greys: each pixel's light (Rec. 709) kept, a little lifted so the shape still reads on a dark tile. */
	static Pixels grey(Pixels src) {
		int[] in = src.argb();
		int[] out = new int[in.length];
		for (int i = 0; i < in.length; i++) {
			int p = in[i];
			int a = p >>> 24;
			if (a == 0) {
				continue;
			}
			double l = 0.2126 * (p >> 16 & 0xFF) + 0.7152 * (p >> 8 & 0xFF) + 0.0722 * (p & 0xFF);
			int v = (int) Math.round(Math.min(255, 40 + l * 0.62));
			out[i] = a << 24 | v << 16 | v << 8 | v;
		}
		return new Pixels(src.width(), src.height(), out);
	}
}
