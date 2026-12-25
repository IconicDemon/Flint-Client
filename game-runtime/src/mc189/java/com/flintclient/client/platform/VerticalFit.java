package com.flintclient.client.platform;

import java.awt.Font;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Fits a glyph's outline to the pixel grid up and down only, as FreeType's light hinting does for the same files on 26.x:
 * baseline, x-height, cap height, ascender and descender land on whole rows (with the overshoot of round letters), and so does
 * every flat top and bottom of a bar, while left and right stay exactly as designed. Java's own hinting also moves stems
 * sideways and changes each glyph's width, so glyphs placed by their design advances opened false gaps ("dis tribute") and
 * touched their neighbours. Pure (java.awt.geom only).
 */
final class VerticalFit {
	/** Unhinted outlines and design advances. */
	static final FontRenderContext DESIGN = new FontRenderContext(null, true, true);
	private static final Map<Font, float[]> ZONES = new HashMap<>();
	/** How flat a line or a curve's tangent must be to be an edge, in pixels. */
	private static final double FLAT = 0.02;
	/** The alignment heights at the start of {@link #zones} (the overshoot follows them). */
	static final int HEIGHTS = 5;
	/** Room past a face's own overshoot (its outline's curve tops sit a little past the 'o' measured). */
	static final double OVERSHOOT_MARGIN = 0.05;

	private VerticalFit() {
	}

	/**
	 * The face's alignment heights, y down from the baseline: baseline, x-height, cap height, ascender, descender; then (not a
	 * height) how far its round letters overshoot the x-height, in pixels ({@link #overshoot}).
	 */
	static synchronized float[] zones(Font font) {
		float[] known = ZONES.get(font);
		if (known != null) {
			return known;
		}
		float xHeight = top(font, 'x', true);
		float[] zones = {0, xHeight, top(font, 'H', true), top(font, 'd', true), top(font, 'p', false),
			font.canDisplay('o') ? Math.max(0, xHeight - top(font, 'o', true)) : 0};
		ZONES.put(font, zones);
		return zones;
	}

	private static float top(Font font, char c, boolean top) {
		if (!font.canDisplay(c)) {
			return 0;
		}
		Rectangle2D box = font.createGlyphVector(DESIGN, new char[] {c}).getGlyphOutline(0).getBounds2D();
		return (float) (top ? box.getMinY() : box.getMaxY());
	}

	/** {@code outline} (pixels, y down, baseline at 0) with its horizontal edges on whole rows; x untouched. */
	static Shape fit(Shape outline, float[] zones, float px) {
		double[] edges = edges(outline);
		if (edges.length == 0) {
			return outline;
		}
		double[] snapped = snap(edges, zones, px);
		Path2D.Double out = new Path2D.Double(Path2D.WIND_NON_ZERO);
		double[] c = new double[6];
		for (PathIterator it = outline.getPathIterator(null); !it.isDone(); it.next()) {
			int type = it.currentSegment(c);
			switch (type) {
				case PathIterator.SEG_MOVETO -> out.moveTo(c[0], map(c[1], edges, snapped));
				case PathIterator.SEG_LINETO -> out.lineTo(c[0], map(c[1], edges, snapped));
				case PathIterator.SEG_QUADTO -> out.quadTo(c[0], map(c[1], edges, snapped), c[2], map(c[3], edges, snapped));
				case PathIterator.SEG_CUBICTO -> out.curveTo(c[0], map(c[1], edges, snapped), c[2], map(c[3], edges, snapped), c[4],
					map(c[5], edges, snapped));
				default -> out.closePath();
			}
		}
		return out;
	}

	/** The heights of the outline's flat lines and of its curves' tops and bottoms, sorted, near ones merged. */
	static double[] edges(Shape outline) {
		double[] found = new double[64];
		int n = 0;
		double[] c = new double[6];
		double x = 0;
		double y = 0;
		double startX = 0;
		double startY = 0;
		for (PathIterator it = outline.getPathIterator(null); !it.isDone(); it.next()) {
			int type = it.currentSegment(c);
			double[] add = {Double.NaN, Double.NaN};
			switch (type) {
				case PathIterator.SEG_MOVETO -> {
					x = startX = c[0];
					y = startY = c[1];
					continue;
				}
				case PathIterator.SEG_LINETO -> {
					if (Math.abs(c[1] - y) < FLAT && Math.abs(c[0] - x) > 0.3) {
						add[0] = y;
					}
					x = c[0];
					y = c[1];
				}
				case PathIterator.SEG_QUADTO -> {
					if (Math.abs(c[1] - y) < FLAT) {
						add[0] = y;
					}
					if (Math.abs(c[1] - c[3]) < FLAT) {
						add[1] = c[3];
					}
					x = c[2];
					y = c[3];
				}
				case PathIterator.SEG_CUBICTO -> {
					if (Math.abs(c[1] - y) < FLAT) {
						add[0] = y;
					}
					if (Math.abs(c[3] - c[5]) < FLAT) {
						add[1] = c[5];
					}
					x = c[4];
					y = c[5];
				}
				default -> {
					if (Math.abs(startY - y) < FLAT && Math.abs(startX - x) > 0.3) {
						add[0] = y;
					}
					x = startX;
					y = startY;
				}
			}
			for (double e : add) {
				if (!Double.isNaN(e)) {
					if (n == found.length) {
						found = Arrays.copyOf(found, n * 2);
					}
					found[n++] = e;
				}
			}
		}
		Arrays.sort(found, 0, n);
		double[] merged = new double[n];
		int m = 0;
		for (int i = 0; i < n; i++) {
			if (m > 0 && found[i] - merged[m - 1] < 0.05) {
				continue;
			}
			merged[m++] = found[i];
		}
		return Arrays.copyOf(merged, m);
	}

	/**
	 * Each edge's whole row. An edge within overshoot of an alignment height takes that height's row and never moves. The
	 * others between two of those take their nearest rows, kept in order: edges half a pixel or more apart (a bar's top and
	 * bottom) a row apart at least, nearer ones at their own distance; where the rows between two heights can't hold them so,
	 * they are spread in proportion instead (unfitted, never squashed).
	 */
	static double[] snap(double[] edges, float[] zones, float px) {
		int n = edges.length;
		double tolerance = tolerance(zones, px);
		int heights = Math.min(HEIGHTS, zones.length);
		double[] snapped = new double[n];
		boolean[] fixed = new boolean[n];
		for (int i = 0; i < n; i++) {
			snapped[i] = Math.round(edges[i]);
			for (int z = 0; z < heights; z++) {
				float zone = zones[z];
				if (Math.abs(edges[i] - zone) <= tolerance) {
					snapped[i] = Math.round(zone);
					fixed[i] = true;
					break;
				}
			}
		}
		// Fixed edges out of order (two heights a row apart, rounded onto each other's side) keep their design distance.
		for (int i = 1; i < n; i++) {
			if (fixed[i] && fixed[i - 1] && snapped[i] < snapped[i - 1]) {
				snapped[i] = snapped[i - 1] + edges[i] - edges[i - 1];
			}
		}
		int i = 0;
		while (i < n) {
			if (fixed[i]) {
				i++;
				continue;
			}
			int a = i;
			while (i < n && !fixed[i]) {
				i++;
			}
			int b = i;
			for (int k = a; k < b; k++) {
				if (k > 0) {
					snapped[k] = Math.max(snapped[k], snapped[k - 1] + apart(edges[k] - edges[k - 1]));
				}
			}
			for (int k = b - 1; k >= a; k--) {
				if (k + 1 < n) {
					snapped[k] = Math.min(snapped[k], snapped[k + 1] - apart(edges[k + 1] - edges[k]));
				}
			}
			boolean ordered = true;
			for (int k = a; k < b && ordered; k++) {
				ordered = k == 0 || snapped[k] >= snapped[k - 1] + apart(edges[k] - edges[k - 1]) - 1.0E-9;
			}
			if (!ordered) {
				for (int k = a; k < b; k++) {
					snapped[k] = a == 0 ? edges[k] + snapped[b] - edges[b]
						: b == n ? edges[k] + snapped[a - 1] - edges[a - 1]
						: snapped[a - 1] + (edges[k] - edges[a - 1]) * (snapped[b] - snapped[a - 1]) / (edges[b] - edges[a - 1]);
				}
			}
		}
		return snapped;
	}

	/**
	 * How near an alignment height an edge is that height's: the usual overshoot of round letters (0.3 px, 1.8 % of the size),
	 * or a face's own when it overshoots further (Sora, the Old UI's face, whose round letters rose a row above the x-height
	 * at some sizes). Poppins and Space Grotesk stay within the usual one (VerticalFitTest), so their fitting is unchanged.
	 */
	static double tolerance(float[] zones, float px) {
		double usual = Math.max(0.3, px * 0.018);
		return zones.length > HEIGHTS ? Math.max(usual, overshoot(zones) + OVERSHOOT_MARGIN) : usual;
	}

	/** How far the face's round letters overshoot its x-height, in pixels (0 for zones without it). */
	static double overshoot(float[] zones) {
		return zones.length > HEIGHTS ? zones[HEIGHTS] : 0;
	}

	/** The least distance two fitted edges keep: a row once they are half a pixel apart, else their own. */
	private static double apart(double design) {
		return design >= 0.5 ? 1 : design;
	}

	/** {@code y} moved as the edges around it moved (in proportion between two, by the nearest one's move outside them). */
	static double map(double y, double[] edges, double[] snapped) {
		int last = edges.length - 1;
		if (y <= edges[0]) {
			return y + snapped[0] - edges[0];
		}
		if (y >= edges[last]) {
			return y + snapped[last] - edges[last];
		}
		int hi = 1;
		while (edges[hi] < y) {
			hi++;
		}
		int lo = hi - 1;
		double t = (y - edges[lo]) / (edges[hi] - edges[lo]);
		return snapped[lo] + t * (snapped[hi] - snapped[lo]);
	}
}
