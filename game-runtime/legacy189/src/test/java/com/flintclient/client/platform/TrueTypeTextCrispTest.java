package com.flintclient.client.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.font.GlyphVector;
import java.awt.geom.Rectangle2D;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

/**
 * 1.8.9's TrueType glyphs are fitted as FreeType's light hinting fits the same files on 26.x: whole-pixel sizes and advances,
 * flat tops, bottoms and bars on whole rows (crisp, not two grey rows), and left and right exactly as designed, so glyphs
 * placed by their design advances keep the design's spacing.
 */
class TrueTypeTextCrispTest {
	private static final String TEXT = "The colours of every Flint menu, as in the app. Copyright Mojang AB. Do not distribute!";
	private static final String[] FILES = {"poppins-regular.ttf", "poppins-medium.ttf", "poppins-semibold.ttf", "spacegrotesk-medium.ttf", "sora-medium.ttf",
		"inter-semibold.ttf"};

	private static Font face(String file, float px) throws Exception {
		try (InputStream in = TrueTypeTextCrispTest.class.getResourceAsStream("/assets/flintclient/font/" + file)) {
			return Font.createFont(Font.TRUETYPE_FONT, in).deriveFont(px);
		}
	}

	private static Shape outline(Font font, char c, boolean fitted) {
		Shape outline = font.createGlyphVector(TrueTypeText.FRC, new char[] {c}).getGlyphOutline(0);
		return fitted ? VerticalFit.fit(outline, VerticalFit.zones(font), font.getSize2D()) : outline;
	}

	@Test
	void pixelSizeIsWholeAsOn26x() {
		assertEquals(9.0F, FontRef.pixelSize(4.6F, 2));
		assertEquals(12.0F, FontRef.pixelSize(6.0F, 2));
		assertEquals(8.0F, FontRef.pixelSize(7.5F, 1));
		assertEquals(15.0F, FontRef.pixelSize(7.5F, 2));
		assertEquals(1.0F, FontRef.pixelSize(0.1F, 1));
	}

	@Test
	void advancesAreWholePixels() throws Exception {
		for (String file : FILES) {
			for (float px : new float[] {7, 9, 11, 12, 15}) {
				Font font = face(file, px);
				for (int i = 0; i < TEXT.length(); i++) {
					GlyphVector gv = font.createGlyphVector(TrueTypeText.FRC, new char[] {TEXT.charAt(i)});
					float advance = TrueTypeText.advance(gv);
					assertEquals(Math.round(advance), advance, 0.0F, file + " " + px + " '" + TEXT.charAt(i) + "'");
					assertEquals(gv.getGlyphMetrics(0).getAdvanceX(), advance, 0.5F, "the design advance, rounded");
				}
			}
		}
	}

	/** Left and right are never moved (spacing by design advances stays the design's); nothing is lost or stretched. */
	@Test
	void fittingMovesOnlyUpAndDown() throws Exception {
		for (String file : FILES) {
			for (int px = 5; px <= 36; px++) {
				Font font = face(file, px);
				for (char c = 33; c < 127; c++) {
					Rectangle2D design = outline(font, c, false).getBounds2D();
					if (design.isEmpty()) {
						continue;
					}
					Rectangle2D fitted = outline(font, c, true).getBounds2D();
					String what = file + " " + px + " '" + c + "'";
					assertEquals(design.getMinX(), fitted.getMinX(), 1.0E-9, what);
					assertEquals(design.getMaxX(), fitted.getMaxX(), 1.0E-9, what);
					assertTrue(fitted.getHeight() >= Math.min(1.0, design.getHeight()) - 1.0E-9, what + " lost its height");
				}
			}
		}
	}

	/** The faces of the New UI fit exactly as before Sora came back: their overshoot stays inside the usual tolerance. */
	@Test
	void theNewFacesKeepTheUsualTolerance() throws Exception {
		// Only the files above: the bundled Space Grotesk weights all carry one font name, which Java takes for one font.
		for (String file : new String[] {"poppins-regular.ttf", "poppins-medium.ttf", "poppins-semibold.ttf", "poppins-bold.ttf",
			"spacegrotesk-medium.ttf"}) {
			for (int px = 5; px <= 36; px++) {
				double usual = Math.max(0.3, px * 0.018);
				assertEquals(usual, VerticalFit.tolerance(VerticalFit.zones(face(file, px)), px), 1.0E-9, file + " " + px);
			}
		}
	}

	/** Round and flat lower-case letters alike sit on the baseline's row and reach the x-height's. */
	@Test
	void lowerCaseSitsOnTheBaselineAndXHeightRows() throws Exception {
		for (String file : FILES) {
			for (int px = 7; px <= 36; px++) {
				Font font = face(file, px);
				float xHeight = Math.round(VerticalFit.zones(font)[1]);
				for (char c : "acemnorsuvwxz".toCharArray()) {
					Rectangle2D fitted = outline(font, c, true).getBounds2D();
					String what = file + " " + px + " '" + c + "'";
					assertEquals(0.0, fitted.getMaxY(), 0.12, what + " baseline");
					assertEquals(xHeight, fitted.getMinY(), 0.12, what + " x-height");
				}
			}
		}
	}

	/** Share of ink pixels (coverage 15% and up) at full ink (85% and up) over the line's glyphs. */
	private static double solidShare(String file, float px, boolean fitted) throws Exception {
		Font font = face(file, px);
		int ink = 0;
		int solid = 0;
		for (int i = 0; i < TEXT.length(); i++) {
			char c = TEXT.charAt(i);
			if (Character.isWhitespace(c)) {
				continue;
			}
			Shape outline = outline(font, c, fitted);
			Rectangle box = TrueTypeText.box(outline);
			if (box.width <= 0 || box.height <= 0) {
				continue;
			}
			for (int argb : TrueTypeText.rasterise(outline, box)) {
				int a = argb >>> 24;
				if (a >= 38) {
					ink++;
					if (a >= 217) {
						solid++;
					}
				}
			}
		}
		return solid / (double) ink;
	}

	@Test
	void fittedGlyphsHaveMoreFullInk() throws Exception {
		double gain = 0;
		int n = 0;
		for (String file : FILES) {
			for (float px : new float[] {9, 10, 12, 15}) {
				double fitted = solidShare(file, px, true);
				double unfitted = solidShare(file, px, false);
				assertTrue(fitted > unfitted + 0.005, file + " " + px + " px: fitted " + fitted + ", unfitted " + unfitted);
				gain += fitted - unfitted;
				n++;
			}
		}
		// Measured: 0.064 more of the ink at full ink on average (0.012 to 0.115).
		assertTrue(gain / n >= 0.05, "mean gain " + gain / n);
	}

	/** The capital T's bar is fitted onto whole rows: some row of its ink is full ink right across its middle. */
	@Test
	void barIsOneSolidRow() throws Exception {
		for (float px : new float[] {9, 10, 12, 15}) {
			Font font = face("poppins-medium.ttf", px);
			Shape outline = outline(font, 'T', true);
			Rectangle box = TrueTypeText.box(outline);
			int[] argb = TrueTypeText.rasterise(outline, box);
			boolean solidRow = false;
			for (int y = 0; y < box.height && !solidRow; y++) {
				int full = 0;
				for (int x = 0; x < box.width; x++) {
					if ((argb[y * box.width + x] >>> 24) >= 217) {
						full++;
					}
				}
				solidRow = full >= box.width - 2;
			}
			assertTrue(solidRow, "no full-ink row in T's bar at " + px + " px");
		}
	}

	/** Dark ink's raised coverage, the curve 26.x draws it with: empty and full kept, half covered at about 71%. */
	@Test
	void darkInkCurve() {
		assertEquals(0, TrueTypeText.DARK_INK[0] & 255);
		assertEquals(255, TrueTypeText.DARK_INK[255] & 255);
		assertEquals(182, TrueTypeText.DARK_INK[128] & 255, 1);
		for (int c = 1; c < 256; c++) {
			assertTrue((TrueTypeText.DARK_INK[c] & 255) >= (TrueTypeText.DARK_INK[c - 1] & 255) && (TrueTypeText.DARK_INK[c] & 255) >= c);
		}
	}
}
