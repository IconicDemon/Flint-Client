package com.flintclient.client.ui.widget;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.MaskAtlas;

/**
 * The real three-facet Flint mark as pixel art (lead 12-20), for the title's lockup and the kit's top bar: the brand's shape on the
 * pixel grid with hard edges, never a smoothed raster. Built as the app icon's Pixel marks are (app/src-tauri/src/appicon.rs
 * {@code PIXEL_MASTERS}), so the two read as one family: a stepped diamond cap with a one-pixel point on the apex column, its
 * light face right of the ridge, one brim row, and the core a kite under it, symmetric about the apex column with its tip on it.
 * Five drawings, 8 to 15 cells tall; each is drawn at a whole number of screen pixels per cell, the largest that fits the height
 * asked for. Facets in the theme's colours ({@link MaskAtlas#markFacets}); the core cream on the title's dark scene, or as the
 * logo rule has it (ink on a light theme) in a kit surface.
 */
public final class PixelMark {
	/** d the dark facet, l the light one, c the core, '.' clear. Row strings, top to bottom (kept equal to appicon.rs PIXEL_MASTERS). */
	static final String[][] MASTERS = {
		{"..l..", ".dll.", ".dcl.", "dcccl", ".ccc.", ".ccc.", "..c..", "..c.."},
		{"..l..", "..l..", ".dll.", ".dll.", ".dcl.", "dcccl", ".ccc.", ".ccc.", "..c..", "..c.."},
		{"...l...", "..dll..", "..dll..", ".ddlll.", ".ddcll.", "ddcccll", ".ccccc.", ".ccccc.", "..ccc..", "..ccc..", "...c...", "...c..."},
		{"...l...", "..dll..", "..dll..", ".ddlll.", ".ddlll.", ".ddcll.", "ddcccll", ".ccccc.", ".ccccc.", "..ccc..", "..ccc..",
			"...c...", "...c..."},
		{"....l....", "...dll...", "...dll...", "..ddlll..", "..ddlll..", ".dddllll.", ".dddclll.", "dddccclll", ".ccccccc.",
			".ccccccc.", "..ccccc..", "..ccccc..", "...ccc...", "...ccc...", "....c...."},
	};
	/** The brand's cream core. */
	static final int CREAM = 0xFEF3E2;
	private static final int[][] RUNS = new int[MASTERS.length][];
	/** Fill rectangles, reused every frame (x0, y0, x1, y1, argb). */
	private static final int[] RECTS;

	static {
		int most = 0;
		for (int i = 0; i < MASTERS.length; i++) {
			RUNS[i] = runs(MASTERS[i]);
			most = Math.max(most, RUNS[i].length / 4);
		}
		RECTS = new int[5 * most];
	}

	private PixelMark() {
	}

	/**
	 * The drawing and the pixels per cell for a mark at most {@code targetPx} tall: of the drawings within 15 % of the tallest that
	 * fits, the one with the most cells (the finest steps), never under the smallest drawing at one pixel a cell. The drawing in the
	 * high bits, the cell size in the low byte.
	 */
	static int choose(int targetPx) {
		int tallest = 0;
		for (String[] grid : MASTERS) {
			tallest = Math.max(tallest, grid.length * Math.max(1, targetPx / grid.length));
		}
		int best = 0;
		int bestK = Math.max(1, targetPx / MASTERS[0].length);
		for (int i = 0; i < MASTERS.length; i++) {
			int n = MASTERS[i].length;
			int k = Math.max(1, targetPx / n);
			int h = n * k;
			if (h <= Math.max(targetPx, MASTERS[0].length) && h >= tallest * 0.85F && n > MASTERS[best].length) {
				best = i;
				bestK = k;
			}
		}
		return (best << 8) | bestK;
	}

	/** How tall the mark is drawn for a target height, in pixels. */
	public static int height(int targetPx) {
		int pick = choose(targetPx);
		return MASTERS[pick >> 8].length * (pick & 0xFF);
	}

	/** How wide the mark is drawn for a target height, in pixels. */
	public static int width(int targetPx) {
		int pick = choose(targetPx);
		return MASTERS[pick >> 8][0].length() * (pick & 0xFF);
	}

	/** Draws the mark with its top left at (x, y), about {@code targetPx} tall ({@link #height}), its core cream (the title). */
	public static void paint(Canvas c, int x, int y, int targetPx, float alpha) {
		paint(c, x, y, targetPx, alpha, true);
	}

	/**
	 * Draws the mark with its top left at (x, y), about {@code targetPx} tall; {@code cream}: the core in the brand's cream (on a
	 * dark picture), else in the theme's own core colour (ink on a light theme).
	 */
	public static void paint(Canvas c, int x, int y, int targetPx, float alpha, boolean cream) {
		int a = Math.round(Math.clamp(alpha, 0.0F, 1.0F) * 255);
		if (a == 0) {
			return;
		}
		int pick = choose(targetPx);
		int k = pick & 0xFF;
		int[] runs = RUNS[pick >> 8];
		int[] facets = MaskAtlas.markFacets();
		int n = 0;
		for (int i = 0; i < runs.length; i += 4) {
			int rgb = runs[i + 3] == 2 && cream ? CREAM : facets[runs[i + 3]];
			int r = n * 5;
			RECTS[r] = x + runs[i] * k;
			RECTS[r + 1] = y + runs[i + 1] * k;
			RECTS[r + 2] = x + runs[i + 2] * k;
			RECTS[r + 3] = y + (runs[i + 1] + 1) * k;
			RECTS[r + 4] = (a << 24) | (rgb & 0xFFFFFF);
			n++;
		}
		c.fills(RECTS, n);
	}

	/** Each row's runs of one colour: x0, row, x1 (exclusive), facet (0 dark, 1 light, 2 core), four ints each. */
	static int[] runs(String[] rows) {
		int count = 0;
		int[] out = new int[4 * rows.length * rows[0].length()];
		for (int row = 0; row < rows.length; row++) {
			String s = rows[row];
			int x = 0;
			while (x < s.length()) {
				char ch = s.charAt(x);
				int end = x + 1;
				while (end < s.length() && s.charAt(end) == ch) {
					end++;
				}
				int facet = ch == 'd' ? 0 : ch == 'l' ? 1 : ch == 'c' ? 2 : -1;
				if (facet >= 0) {
					out[count++] = x;
					out[count++] = row;
					out[count++] = end;
					out[count++] = facet;
				}
				x = end;
			}
		}
		return java.util.Arrays.copyOf(out, count);
	}
}
