package com.flintclient.client.ui.screen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.util.FlintCredits;
import org.junit.jupiter.api.Test;

/** The gallery's and the credits' pure rules (owner-eye pass, 12-20). */
class ScreenshotsAndCreditsTest {
	/** The page's content width in units at a window size (unit scale = height / 540 on half steps; 16-unit margins). */
	private static float content(float windowW, float unitScale) {
		return windowW / unitScale - 32;
	}

	@Test
	void theGridFillsTheWidth() {
		assertEquals(6, ScreenshotsScreen.columnsFor(content(1920, 2)), "1920 x 1080");
		assertEquals(5, ScreenshotsScreen.columnsFor(content(1280, 1.5F)), "1280 x 720");
		assertEquals(3, ScreenshotsScreen.columnsFor(content(854, 1.5F)), "854 x 480");
		assertEquals(6, ScreenshotsScreen.columnsFor(content(3840, 4)), "3840 x 2160");
		assertTrue(ScreenshotsScreen.columnsFor(100000) <= ScreenshotsScreen.MAX_COLUMNS);
	}

	@Test
	void thumbnailsAreDecodedAtTheirSizeOnScreen() {
		assertEquals(320, ScreenshotsScreen.thumbWidthFor(290));
		assertEquals(576, ScreenshotsScreen.thumbWidthFor(573), "sharp at 4K");
		assertEquals(ScreenshotsScreen.THUMB_MIN_W, ScreenshotsScreen.thumbWidthFor(10));
		assertEquals(ScreenshotsScreen.THUMB_MAX_W, ScreenshotsScreen.thumbWidthFor(5000));
	}

	@Test
	void theViewerSaysSizeNotWhere() {
		assertEquals("1920 × 1080 · 1.7 MB", ScreenshotsScreen.metaText(1920, 1080, 1_782_580));
		assertEquals("820 KB", ScreenshotsScreen.metaText(0, 0, 839_680));
	}

	@Test
	void itScrollsAndPagesOnlyPastTwoHundred() {
		assertEquals(1, ScreenshotsScreen.pages(200, ScreenshotsScreen.PAGE_SIZE));
		assertEquals(2, ScreenshotsScreen.pages(201, ScreenshotsScreen.PAGE_SIZE));
		assertArrayEquals(new int[] {0, 1, 2}, ScreenshotsScreen.pageButtons(0, 3));
	}

	@Test
	void creditsShowShortLicensesInAmericanSpelling() {
		assertEquals("OFL 1.1", FlintCreditsScreen.shortLicense("SIL Open Font License 1.1"));
		assertEquals("MPL 2.0", FlintCreditsScreen.shortLicense("Mozilla Public License 2.0"));
		assertEquals("LGPL-3.0", FlintCreditsScreen.shortLicense("LGPL-3.0"));
		assertFalse(FlintCreditsScreen.spelled(FlintCredits.LICENSE).toLowerCase().contains("licence"));
		String intro = FlintCreditsScreen.sentences(FlintCredits.LICENSE);
		assertFalse(intro.contains(";"), intro);
		assertTrue(intro.contains("its own license. Every license text"), intro);
		for (FlintCredits.Section s : FlintCredits.SECTIONS) {
			for (FlintCredits.Entry e : s.entries()) {
				String shown = FlintCreditsScreen.shortLicense(e.license());
				assertFalse(shown.toLowerCase().contains("licence"), shown);
				assertTrue(shown.length() <= 14, "the license column never wraps: " + shown);
			}
		}
	}

	@Test
	void aLastLineIsNeverOneWordAlone() {
		assertFalse(FlintCreditsScreen.severalWords("Microsoft."));
		assertTrue(FlintCreditsScreen.severalWords("or Microsoft."));
	}
}
