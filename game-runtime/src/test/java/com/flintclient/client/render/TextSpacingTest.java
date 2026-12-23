package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

/**
 * Glyphs land where the font's design advances put them, at every size the menus use: no false spaces ("reque s ts") and no
 * glyph run into its neighbour ("Fint" for "Flint", "Right Shit"), and no gap inside a word wider than the design's by more
 * than half a pixel ("dis tribute"). The engines' hinted advances (each rounded to whole
 * pixels) are stood in for by Java's hinted advances of the same files, the rasteriser 1.8.9 draws with.
 */
class TextSpacingTest {
	private static final String[] TEXTS = {"Flint", "Right Shift", "requests", "accessibility", "1.0.9",
		"Copyright Mojang AB. Do not distribute!", "Singleplayer", "Partnered Servers", "Flint Friends: your friends, requests and chats", "Capes",
		"Click one to try it on. Click it again to wear it.", "$5.94", "You have 1,200 Merits"};
	private static final float[] SCALES = {0.9F, 1, 1.5F, 2, 2.5F, 3, 4};
	/** The menus' text sizes in units (FlintFonts caps, small, label, ui; the Store's caption 6.5; the kit 7.5), at unit scales down to 0.9 (854x480). */
	private static final float[] SIZES = {2.9F, 3.6F, 4.6F, 6.0F, 6.5F, 7.5F};
	private static final String[] FILES = {"poppins-medium.ttf", "spacegrotesk-medium.ttf", "poppins-semibold.ttf"};
	private static final FontRenderContext HINTED = new FontRenderContext(null, true, false);

	private static Font awt(String file, float px) throws Exception {
		try (InputStream in = TextSpacingTest.class.getResourceAsStream("/assets/flintclient/font/" + file)) {
			return Font.createFont(Font.TRUETYPE_FONT, in).deriveFont(px);
		}
	}

	/** Each glyph's origin in whole pixels as laid out: by design advances ({@code design}) or the old way (hinted, added up). */
	private static int[] origins(FontMetrics metrics, Font font, float emPx, int[] cps, boolean design) {
		int n = cps.length;
		int[] hinted = new int[n];
		float[] pen = new float[n + 1];
		for (int i = 0; i < n; i++) {
			hinted[i] = Math.round(font.createGlyphVector(HINTED, Character.toChars(cps[i])).getGlyphMetrics(0).getAdvanceX());
			pen[i + 1] = pen[i] + FontMetrics.advanceEm(metrics, cps[i]) * emPx;
		}
		int[] out = new int[n];
		if (!design) {
			for (int i = 1; i < n; i++) {
				out[i] = out[i - 1] + hinted[i - 1];
			}
			return out;
		}
		int[] starts = new int[n + 1];
		int[] at = new int[n + 1];
		int count = TextLine.segments(pen, hinted, wordStarts(cps), false, starts, at);
		for (int k = 0; k < count; k++) {
			int end = k + 1 < count ? starts[k + 1] : n;
			int x = at[k];
			for (int i = starts[k]; i < end; i++) {
				out[i] = x;
				x += hinted[i];
			}
		}
		return out;
	}

	private static boolean[] wordStarts(int[] cps) {
		boolean[] out = new boolean[cps.length];
		for (int i = 0; i < cps.length; i++) {
			out[i] = Character.isWhitespace(cps[i]) || i > 0 && Character.isWhitespace(cps[i - 1]);
		}
		return out;
	}

	/** The worst error, in pixels, of any glyph's origin against its unrounded design place, over every text, file and size. */
	private static float worstError(boolean design, StringBuilder report) throws Exception {
		float worst = 0;
		for (String file : FILES) {
			FontMetrics metrics = FontMetrics.of(file);
			assertNotNull(metrics, file);
			for (float size : SIZES) {
				for (float scale : SCALES) {
					float emPx = Math.max(1, Math.round(size * scale));
					Font font = awt(file, emPx);
					for (String text : TEXTS) {
						int[] cps = text.codePoints().toArray();
						int[] at = origins(metrics, font, emPx, cps, design);
						float pen = 0;
						for (int i = 0; i < cps.length; i++) {
							float error = Math.abs(at[i] - pen);
							if (error > worst) {
								worst = error;
								report.setLength(0);
								report.append(file).append(' ').append(size).append('x').append(scale).append(" \"").append(text).append("\" at ")
									.append(i).append(": ").append(at[i]).append(" for ").append(pen);
							}
							pen += FontMetrics.advanceEm(metrics, cps[i]) * emPx;
						}
					}
				}
			}
		}
		return worst;
	}

	/**
	 * A space never closes below its design width (audit r8 P1-3: the chat's small "Not sent" read "Notsent" at 1280x720 and
	 * 854x480, its space snapped a pixel narrower, as narrow as the gaps between its letters).
	 */
	@Test
	void aSpaceNeverClosesBelowItsDesign() throws Exception {
		String[] texts = {"Not sent", "Right Shift to answer", "9:53 AM", "Wants to be friends", "Sent · Seen"};
		for (String file : FILES) {
			FontMetrics metrics = FontMetrics.of(file);
			for (float size : new float[] {7.5F, 8.0F, 10.0F}) { // the kit's caption and body text (DsType), where words sit closest
				for (float scale : SCALES) {
					float emPx = Math.max(1, Math.round(size * scale));
					Font font = awt(file, emPx);
					for (String text : texts) {
						int[] cps = text.codePoints().toArray();
						int[] at = origins(metrics, font, emPx, cps, true);
						for (int i = 1; i + 1 < cps.length; i++) {
							if (cps[i] != ' ') {
								continue;
							}
							// The last letter's origin to the next word's: never more than about half a pixel under the design (it closed by a
							// whole pixel before; a narrow "·" between two spaces may take 0.6).
							float design = (FontMetrics.advanceEm(metrics, cps[i - 1]) + FontMetrics.advanceEm(metrics, cps[i])) * emPx;
							int gap = at[i + 1] - at[i - 1];
							assertTrue(gap >= design - 0.6F, file + " " + size + "x" + scale + " \"" + text + "\" at " + i
								+ ": " + gap + " px for a design " + design);
						}
					}
				}
			}
		}
	}

	@Test
	void everyGlyphStaysNearItsDesignPlace() throws Exception {
		StringBuilder where = new StringBuilder();
		float worst = worstError(true, where);
		assertTrue(worst <= 2.0F + 1.0E-3F, "worst " + worst + " px: " + where);
		// The old layout (hinted advances added up) drifts by whole pixels: what the test is there to catch.
		StringBuilder old = new StringBuilder();
		assertTrue(worstError(false, old) >= 1.0F, "the engines' own advances drift: " + old);
	}

	/**
	 * Inside a word no gap between two glyphs' ink opens more than half a pixel past the design's (it would read as a space,
	 * "dis tribute") or closes by a whole pixel, and a gap of a pixel or more never closes into an overlap. The glyphs' ink is
	 * where the design puts it from their origins: 26.x's FreeType and 1.8.9's {@code VerticalFit} fit glyphs up and down only.
	 */
	@Test
	void neighboursNeitherMergeNorSplit() throws Exception {
		for (String file : FILES) {
			FontMetrics metrics = FontMetrics.of(file);
			for (float size : SIZES) {
				for (float scale : SCALES) {
					float emPx = Math.max(1, Math.round(size * scale));
					Font font = awt(file, emPx);
					for (String text : TEXTS) {
						int[] cps = text.codePoints().toArray();
						int[] at = origins(metrics, font, emPx, cps, true);
						float pen = 0;
						for (int i = 0; i + 1 < cps.length; i++) {
							float advance = FontMetrics.advanceEm(metrics, cps[i]) * emPx;
							float[] a = metrics.inkEm(cps[i]);
							float[] b = metrics.inkEm(cps[i + 1]);
							boolean inWord = !Character.isWhitespace(cps[i]) && !Character.isWhitespace(cps[i + 1]);
							if (inWord && a != null && b != null) {
								float designGap = (pen + advance + b[0] * emPx) - (pen + a[1] * emPx);
								float gap = (at[i + 1] + b[0] * emPx) - (at[i] + a[1] * emPx);
								String what = file + " " + size + "x" + scale + " \"" + text + "\" glyphs " + i + "-" + (i + 1);
								assertTrue(gap - designGap <= 0.5F + 1.0E-3F, what + " opens: gap " + gap + " for " + designGap);
								assertTrue(gap - designGap > -1.0F, what + " closes: gap " + gap + " for " + designGap);
								if (designGap >= 1.0F) {
									assertTrue(gap >= 0.0F, what + " merge: gap " + gap + " for " + designGap);
								}
							}
							pen += advance;
						}
					}
				}
			}
		}
	}

	@Test
	void metricsAreTheFilesOwn() {
		FontMetrics poppins = FontMetrics.of("poppins-medium.ttf");
		assertNotNull(poppins);
		// Poppins: 1000 units per em; "l" is narrow, "m" wide, the period about a quarter em.
		assertTrue(poppins.advanceEm('l') < 0.3F && poppins.advanceEm('m') > 0.8F);
		assertTrue(poppins.advanceEm('.') > 0.15F && poppins.advanceEm('.') < 0.35F);
		float[] dot = poppins.inkEm('.');
		assertNotNull(dot);
		assertTrue(dot[1] > dot[0], "the period has ink");
		assertTrue(Float.isNaN(poppins.advanceEm(0x65E5)), "no CJK in Poppins");
		assertEquals(poppins.advanceEm('a'), FontMetrics.advanceEm(poppins, 'a'), 0.0F);
	}

	@Test
	void segmentsKeepEachGapWithinHalfAPixelInsideAWord() {
		// Three glyphs at ideal 0, 2.4, 4.8: a step of 3 would open a gap 0.6 px past the design, so inside a word each step is 2
		// (0, 2, 4: the engine's hinted 2, one run). A word's own first glyph goes on its nearest pixel (5 for 4.8).
		float[] pen = {0, 2.4F, 4.8F, 7.2F};
		int[] hinted = {2, 2, 2};
		int[] starts = new int[4];
		int[] origins = new int[4];
		assertEquals(1, TextLine.segments(pen, hinted, null, false, starts, origins));
		assertEquals(0, origins[0]);
		boolean[] words = {true, false, true};
		assertEquals(2, TextLine.segments(pen, hinted, words, false, starts, origins));
		assertEquals(0, origins[0]);
		assertEquals(2, starts[1]);
		assertEquals(5, origins[1]);
		// Advances of 2.6: placed 0, 3, 5 (gaps +0.4, -0.6); the engine's 2 can't make the first step, so two runs.
		float[] wide = {0, 2.6F, 5.2F, 7.8F};
		assertEquals(2, TextLine.segments(wide, hinted, null, false, starts, origins));
		assertEquals(1, starts[1]);
		assertEquals(3, origins[1]);
		assertEquals(3, TextLine.segments(pen, hinted, null, true, starts, origins), "tracked text: one run per glyph");
	}

	/** Dark ink (Ice Cream's text, black on an accent) draws in the raised-coverage faces; light ink as it is. */
	@Test
	void darkInkIsTheLightSurfacesText() {
		assertTrue(TextLine.darkInk(0xFF2A211C), "Ice Cream ink");
		assertTrue(TextLine.darkInk(0xAD2A211C), "Ice Cream muted ink (alpha aside)");
		assertTrue(TextLine.darkInk(0xFF000000));
		assertTrue(!TextLine.darkInk(0xFFF3EDE5), "dark theme ink");
		assertTrue(!TextLine.darkInk(0xFFFFFFFF));
		assertTrue(!TextLine.darkInk(0xFFE37C8E), "an accent");
	}
}
