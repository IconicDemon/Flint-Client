package com.flintclient.client.control.rshift;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.ds.DsTheme;

/**
 * The favourite heart from Flint's own pixel set (the heart of the Minecraft HUD icon, 15 x 12 texels), drawn in whole pixels per
 * texel (nearest, never smoothed): its outline alone in the ink when not a favourite; filled in the accent, shaded on its right
 * like every icon of the set, with a darker accent outline, when it is.
 */
final class PixelHeart {
	/** o: outline, w: fill, g: the fill's shade. */
	private static final String[] ROWS = {
		"..ooo.....ooo..",
		".owwwo...owwgo.",
		"owwwwwooowwwwgo",
		"owwwwwwwwwwwwgo",
		"owwwwwwwwwwwwgo",
		"owwwwwwwwwwwwgo",
		".owwwwwwwwwwgo.",
		"..owwwwwwwwgo..",
		"...owwwwwwgo...",
		"....owwwwgo....",
		".....ogggo.....",
		"......ooo......",
	};
	/** The same heart at 7 x 6 texels, for boxes smaller than the large one at a pixel a texel (854 x 480). */
	private static final String[] SMALL = {
		".oo.oo.",
		"owwowgo",
		"owwwwgo",
		".owwgo.",
		"..ogo..",
		"...o...",
	};

	private PixelHeart() {
	}

	/**
	 * The heart centred on ({@code cx}, {@code cy}) (units), as large as {@code size} units across allows in whole pixels per texel
	 * (one at least), at {@code alpha}.
	 */
	static void draw(Canvas c, float cx, float cy, float size, boolean filled, int ink, float alpha) {
		int box = c.px(size);
		String[] rows = box >= ROWS[0].length() ? ROWS : SMALL;
		int tw = rows[0].length();
		int th = rows.length;
		int t = Math.max(1, box / tw);
		int x0 = c.px(cx) - tw * t / 2;
		int y0 = c.px(cy) - th * t / 2;
		int accent = DsTheme.ACCENT | 0xFF000000;
		int outline = DsTheme.alpha(filled ? DsTheme.mix(accent, 0xFF000000, 0.45F) : ink, alpha);
		int fill = DsTheme.alpha(accent, alpha);
		int shade = DsTheme.alpha(DsTheme.mix(accent, 0xFF000000, 0.22F), alpha);
		for (int r = 0; r < th; r++) {
			String row = rows[r];
			int run = 0;
			char last = '.';
			// Runs of one colour as one fill (a row is at most a few).
			for (int i = 0; i <= tw; i++) {
				char ch = i < tw ? row.charAt(i) : '.';
				char key = !filled && ch != 'o' ? '.' : ch;
				if (key != last) {
					if (last != '.' && run > 0) {
						int col = last == 'o' ? outline : last == 'g' ? shade : fill;
						int a = x0 + (i - run) * t;
						c.fill(a, y0 + r * t, a + run * t, y0 + (r + 1) * t, col);
					}
					last = key;
					run = 0;
				}
				run++;
			}
		}
	}
}
