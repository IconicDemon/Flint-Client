package com.flintclient.client.backdrop;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.Locale;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;

/**
 * What Flint Live shows once it has turned itself off (a slow machine, or a scene that couldn't be built): the last still of
 * the title's place it kept on disk, drawn as it is, with nothing moving and nothing built; or, when there is none yet (a
 * slow machine's first start), nothing at all, and the caller fills the theme's flat backdrop. Never the old menu artwork.
 * Pure JDK (every line).
 */
final class LiveRestingStill {
	/** A still read from disk: {@code w × h} ARGB pixels, row by row. */
	record Picture(int w, int h, int[] argb) {
	}

	private LiveRestingStill() {
	}

	/**
	 * The still of the title's place in {@code dir} for a {@code w × h} window: that size's when it is kept, else the largest
	 * one of the current look (the caller covers the window with it, cropped, never stretched). Null when there is none.
	 */
	static @Nullable File pick(Path dir, int w, int h) {
		String prefix = "look" + LiveEngine.LOOK + "-";
		File[] stills = dir.toFile().listFiles((d, n) -> n.startsWith(prefix) && n.endsWith("-title.png"));
		if (stills == null) {
			return null;
		}
		File best = null;
		long bestPixels = -1;
		for (File f : stills) {
			int[] size = size(f.getName());
			if (size == null) {
				continue;
			}
			if (size[0] == w && size[1] == h) {
				return f;
			}
			long pixels = (long) size[0] * size[1];
			if (pixels > bestPixels) {
				bestPixels = pixels;
				best = f;
			}
		}
		return best;
	}

	/** The {@code W×H} in a still's name ("look7-<textures>[-snow]-1920x1080-title.png"), or null. */
	static int @Nullable [] size(String name) {
		String[] parts = name.split("-");
		for (int i = parts.length - 1; i >= 0; i--) {
			String p = parts[i].toLowerCase(Locale.ROOT);
			int x = p.indexOf('x');
			if (x > 0 && x < p.length() - 1) {
				try {
					int w = Integer.parseInt(p.substring(0, x));
					int h = Integer.parseInt(p.substring(x + 1));
					if (w >= 16 && h >= 16 && w <= 16384 && h <= 16384) {
						return new int[] {w, h};
					}
				} catch (NumberFormatException e) {
					// Not the size part.
				}
			}
		}
		return null;
	}

	/** The still {@link #pick} finds, read; null when there is none or it can't be read (the flat backdrop then). */
	static @Nullable Picture read(Path dir, int w, int h) {
		File f = pick(dir, w, h);
		if (f == null) {
			return null;
		}
		try {
			BufferedImage img = ImageIO.read(f);
			if (img == null || img.getWidth() < 16 || img.getHeight() < 16) {
				return null;
			}
			int iw = img.getWidth();
			int ih = img.getHeight();
			int[] argb = img.getRGB(0, 0, iw, ih, null, 0, iw);
			for (int k = 0; k < argb.length; k++) {
				argb[k] |= 0xFF000000;
			}
			return new Picture(iw, ih, argb);
		} catch (Exception | LinkageError e) {
			return null;
		}
	}
}
