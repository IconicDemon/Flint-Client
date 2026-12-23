package com.flintclient.client.ui.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UiScaleTest {
	/** The Control Center's minimum layout. */
	private static final int MIN_W = 480;
	private static final int MIN_H = 300;

	@Test
	void fitIsTheLargestScaleWhoseMinimumLayoutFits() {
		assertEquals(4, UiScale.fit(1920, 1200, MIN_W, MIN_H));
		assertEquals(3, UiScale.fit(1920, 1080, MIN_W, MIN_H), "1080 / 300 = 3.6");
		assertEquals(1, UiScale.fit(854, 480, MIN_W, MIN_H));
		assertEquals(0, UiScale.fit(320, 240, MIN_W, MIN_H), "not even scale 1 fits");
	}

	@Test
	void automaticComesFromTheWindowNotTheGuiScale() {
		assertEquals(3, UiScale.automatic(1920, 1080), "1080p: 640 × 360 units");
		assertEquals(4, UiScale.automatic(2560, 1440), "1440p");
		assertEquals(4, UiScale.automatic(2560, 1600), "2560 × 1600: 640 × 400 units");
		assertEquals(2, UiScale.automatic(1280, 720));
		assertEquals(1, UiScale.automatic(800, 500));
		assertEquals(8, UiScale.automatic(9000, 9000), "at most 8");
	}

	@Test
	void theScreenIsRoughlySixHundredToTwelveHundredUnitsWide() {
		int[][] windows = {{1280, 720}, {1600, 900}, {1920, 1080}, {2560, 1440}, {2560, 1600}, {3200, 1800}, {3840, 2160}, {2048, 1280}};
		for (int[] window : windows) {
			int scale = UiScale.compute(0, window[0], window[1], MIN_W, MIN_H);
			float width = (float) window[0] / scale;
			assertTrue(width >= 600 && width <= 1200, window[0] + "×" + window[1] + " gives " + width + " units");
		}
	}

	@Test
	void smallerAndLargerStepFromTheAutomaticScale() {
		assertEquals(2, UiScale.compute(-1, 1920, 1080, MIN_W, MIN_H));
		assertEquals(3, UiScale.compute(0, 1920, 1080, MIN_W, MIN_H));
		assertEquals(3, UiScale.compute(1, 1920, 1080, MIN_W, MIN_H), "4 would leave 480 × 270 units, under 300 tall");
		assertEquals(8, UiScale.compute(1, 5120, 3200, MIN_W, MIN_H), "at most 8");
		assertEquals(1, UiScale.compute(-1, 1280, 720, MIN_W, MIN_H));
		assertEquals(1, UiScale.compute(-1, 1000, 700, MIN_W, MIN_H), "never below 1");
	}

	@Test
	void largerIsUsedOnlyWhenTheMinimumLayoutStillFits() {
		assertEquals(5, UiScale.compute(1, 2560, 1600, MIN_W, MIN_H), "5 leaves 512 × 320 units: it fits");
		assertEquals(2, UiScale.compute(1, 1280, 720, MIN_W, MIN_H), "3 would leave 426 units");
	}

	@Test
	void aWindowTooSmallForScaleOneStillGetsOne() {
		assertEquals(1, UiScale.compute(0, 320, 240, MIN_W, MIN_H));
		assertEquals(1, UiScale.compute(1, 320, 240, MIN_W, MIN_H));
	}

	@Test
	void backingIsFramebufferPixelsPerWindowPoint() {
		assertEquals(2.0F, UiScale.backing(2940, 1470), "Retina Mac");
		assertEquals(1.0F, UiScale.backing(2560, 2560), "Windows at any display scaling: the window is in pixels");
		assertEquals(1.0F, UiScale.backing(0, 0), "no window yet");
		assertEquals(1.5F, UiScale.backing(1920, 1280), "a 150% Wayland desktop");
	}

	/**
	 * Windows reports a resize to the framebuffer before the window size, so for a moment the two disagree (a maximise from
	 * 1279 wide: 2560 / 1279 = 2.0) and looked like a Retina screen. On Windows the window is always in pixels: the backing is 1.
	 */
	@Test
	void onWindowsTheBackingIsOneWhateverTheSizesSay() {
		assertEquals(1.0F, UiScale.backing(true, 2560, 1279), "maximise, framebuffer told first");
		assertEquals(1.0F, UiScale.backing(true, 1300, 1280), "a grow");
		assertEquals(1.0F, UiScale.backing(true, 942, 1280), "a half-snap (a shrink)");
		assertEquals(2.0F, UiScale.backing(false, 2940, 1470), "a Retina Mac still reads its sizes");
		assertEquals(1.5F, UiScale.backing(false, 1920, 1280), "a 150% Wayland desktop still reads its sizes");
		// And so the hi-DPI raise never fires on Windows, mid-resize or not.
		assertEquals(3.7F, UiScale.hiDpi(3.7F, 5, UiScale.backing(true, 2560, 1279), 4.9F));
		assertEquals(4.9F, UiScale.hiDpi(3.7F, 5, UiScale.backing(2560, 1279), 4.9F), "what it did before");
	}

	@Test
	void ordinaryScreensKeepTheirScaleAtEveryWindowsDisplayScaling() {
		for (int[] px : new int[][] {{1920, 1080}, {2400, 1350}, {2880, 1620}, {3840, 2160}, {1280, 720}, {2560, 1440}}) {
			int gui = Math.min(px[0] / 320, px[1] / 240);
			assertEquals(UiScale.compute(0, px[0], px[1], MIN_W, MIN_H), UiScale.compute(0, px[0], px[1], MIN_W, MIN_H, gui, 1.0F));
		}
	}

	@Test
	void retinaFollowsMinecraftsGuiScaleAsFarAsTheLayoutFits() {
		// 1470 x 956 points = 2940 x 1912 pixels: Minecraft's automatic GUI scale is 7; Flint's pixel rule alone gave 4.
		assertEquals(4, UiScale.compute(0, 2940, 1912, MIN_W, MIN_H));
		assertEquals(6, UiScale.compute(0, 2940, 1912, MIN_W, MIN_H, 7, 2.0F), "2940 / 480 = 6: the minimum layout still fits");
		// The default 854 x 480 point window, 1708 x 960 pixels, GUI scale 4: the layout fits 3.
		assertEquals(3, UiScale.compute(0, 1708, 960, MIN_W, MIN_H, 4, 2.0F));
		// A player's smaller GUI scale is respected: never below the pixel rule, never above their choice.
		assertEquals(4, UiScale.compute(0, 2940, 1912, MIN_W, MIN_H, 2, 2.0F));
		assertEquals(5, UiScale.compute(-1, 2940, 1912, MIN_W, MIN_H, 6, 2.0F), "Smaller interface size: one step under the GUI scale");
	}

	/** The Right Shift menu's minimum layout. */
	private static final int MENU_W = 640;
	private static final int MENU_H = 360;

	@Test
	void flintScreensSizeByTheWindowHeightOnHalfSteps() {
		assertEquals(1.5F, UiScale.flint(0, 1280, 720, MENU_W, MENU_H), "720 / 540 = 1.33: the nearest half step");
		assertEquals(2.0F, UiScale.flint(0, 1920, 1080, MENU_W, MENU_H), "1080p: the mockups 1:1");
		assertEquals(2.5F, UiScale.flint(0, 2560, 1440, MENU_W, MENU_H), "1440 / 540 = 2.67");
		assertEquals(4.0F, UiScale.flint(0, 3840, 2160, MENU_W, MENU_H), "4K: 960 x 540 units, like 1080p");
		assertEquals(1.5F, UiScale.flint(0, 1366, 768, MENU_W, MENU_H));
		assertEquals(1.5F, UiScale.flint(0, 1600, 900, MENU_W, MENU_H));
		assertEquals(2.0F, UiScale.flint(0, 1920, 1200, MENU_W, MENU_H));
		assertEquals(3.5F, UiScale.flint(0, 3024, 1964, MENU_W, MENU_H), "a 14-inch Retina Mac counts its real pixels");
		assertEquals(UiScale.MAX, UiScale.flint(0, 20000, 9000, MENU_W, MENU_H), "at most MAX");
	}

	@Test
	void theSameShareOfTheWindowAtEveryHeight() {
		for (int[] px : new int[][] {{1280, 720}, {1366, 768}, {1600, 900}, {1920, 1080}, {2560, 1440}, {3840, 2160}, {5120, 2880}}) {
			float units = px[1] / UiScale.flint(0, px[0], px[1], MENU_W, MENU_H);
			assertTrue(units >= 470 && units <= 620, px[0] + "x" + px[1] + " is " + units + " units tall");
		}
	}

	@Test
	void minecraftsGuiScaleNoLongerChangesFlintScreens() {
		// The scale takes no GUI scale at all: 4K at GUI 2 and 1080p at Auto (GUI 4) draw the menu at the same share of the window.
		assertEquals(UiScale.flint(0, 3840, 2160, MENU_W, MENU_H) / 2, UiScale.flint(0, 1920, 1080, MENU_W, MENU_H));
	}

	@Test
	void interfaceSizeIsAFactorOnHalfSteps() {
		assertEquals(1.5F, UiScale.flint(-1, 1920, 1080, MENU_W, MENU_H), "Smaller: 2 x 0.85 = 1.7");
		assertEquals(2.5F, UiScale.flint(1, 1920, 1080, MENU_W, MENU_H), "Larger: 2 x 1.15 = 2.3");
		assertEquals(3.5F, UiScale.flint(-1, 3840, 2160, MENU_W, MENU_H));
		assertEquals(4.5F, UiScale.flint(1, 3840, 2160, MENU_W, MENU_H));
	}

	@Test
	void smallAndOddWindowsKeepTheMinimumLayout() {
		assertEquals(1.0F, UiScale.flint(0, 854, 480, MENU_W, MENU_H), "under 540 tall, and 1.5 doesn't fit 640 x 360: 1");
		assertEquals(1.5F, UiScale.flint(0, 854, 480, 520, 300), "a smaller minimum (a dialog) fits at 1.5: legible, not 1");
		assertEquals(1.0F, UiScale.flint(-1, 854, 480, 520, 300), "Smaller may still go to 1");
		assertEquals(1.0F, UiScale.flint(0, 640, 480, MENU_W, MENU_H));
		assertEquals(1.0F, UiScale.flint(0, 320, 240, MENU_W, MENU_H), "never below 1, even when nothing fits");
		assertEquals(1.0F, UiScale.flint(1, 320, 240, MENU_W, MENU_H));
		assertEquals(1.5F, UiScale.flint(0, 1920, 600, MENU_W, MENU_H), "short and wide: 600 / 540 is 1, but 1.5 fits (400 units tall)");
		assertEquals(1.5F, UiScale.flint(0, 960, 1080, MENU_W, MENU_H), "half a 1080p screen: 960 / 640 = 1.5 fits, 2 doesn't");
		assertEquals(2.0F, UiScale.flint(0, 1280, 1440, MENU_W, MENU_H), "half a 1440p screen: 1280 / 640 = 2");
		assertEquals(2.0F, UiScale.flint(1, 1300, 1080, MENU_W, MENU_H), "Larger (2.5) only where it fits: 1300 / 640 = 2.03");
	}

	/**
	 * On a dense framebuffer (a Retina Mac, Wayland at 150 % and up) the legible least counts points: a small window's text is the
	 * same physical size as the same window on an ordinary screen. Large windows, and every 1x screen, are unchanged.
	 */
	@Test
	void theLegibleLeastCountsPointsOnADenseScreen() {
		// Minecraft's default window, 854 x 480 points on a Retina Mac (1708 x 960 pixels): 3 px per unit, 1.5 per point.
		assertEquals(3.0F, UiScale.flint(0, 1708, 960, 520, 240, 2.0F), "854 x 480 pt at 2x");
		assertEquals(2 * UiScale.flint(0, 854, 480, 520, 240), UiScale.flint(0, 1708, 960, 520, 240, 2.0F), "as 854 x 480 at 1x, physically");
		// 1280 x 800 points (2560 x 1600 pixels): 3 px per unit, as 1280 x 800 at 1x draws 1.5.
		assertEquals(3.0F, UiScale.flint(0, 2560, 1600, 520, 240, 2.0F), "1280 x 800 pt at 2x");
		assertEquals(1.5F, UiScale.flint(0, 1280, 800, 520, 240, 1.0F));
		// A fullscreen MacBook (1440 x 900 pt, 2880 x 1800 px) already asks for more: unchanged.
		assertEquals(UiScale.flint(0, 2880, 1800, 520, 240), UiScale.flint(0, 2880, 1800, 520, 240, 2.0F));
		// Still never past what fits, and Smaller may still go lower.
		assertEquals(2.5F, UiScale.flint(0, 1708, 960, 640, 360, 2.0F), "3 asked, 2.5 fits a 640 x 360 layout");
		assertEquals(UiScale.flint(-1, 1708, 960, 520, 240), UiScale.flint(-1, 1708, 960, 520, 240, 2.0F), "Smaller: the player's choice");
		// 1x (Windows always, X11): exactly the rule without a backing.
		for (int w = 320; w <= 3840; w += 131) {
			for (int h = 240; h <= 2160; h += 97) {
				assertEquals(UiScale.flint(0, w, h, 520, 240), UiScale.flint(0, w, h, 520, 240, 1.0F), w + "×" + h);
			}
		}
	}

	@Test
	void gridsReflowByWidth() {
		assertEquals(3, UiScale.columns(928, 280, 16, 3), "1080p page: three columns");
		assertEquals(2, UiScale.columns(608, 280, 16, 3), "half-screen 960 x 1080 (640 units) less margins: two");
		assertEquals(1, UiScale.columns(240, 280, 16, 3), "never under one");
		assertEquals(3, UiScale.columns(1888, 280, 16, 3), "never over the max");
	}

	@Test
	void halfStepsAndTheirFit() {
		assertEquals(1.5F, UiScale.halfStep(1.33F));
		assertEquals(2.5F, UiScale.halfStep(2.67F));
		assertEquals(2.0F, UiScale.halfStep(2.2F));
		assertEquals(1.5F, UiScale.fitHalf(1000, 1000, 640, 360), "1000 / 640 = 1.56");
		assertEquals(0.0F, UiScale.fitHalf(300, 200, 640, 360));
		assertEquals((float) UiScale.MAX, UiScale.fitHalf(300, 200, 0, 0), "no minimum layout");
	}

	@Test
	void fractionalHiDpiScaleStaysInsideTheFit() {
		assertEquals(2.6F, UiScale.hiDpi(2.6F, 4, 1.0F, 3.2F), "ordinary screen: unchanged");
		assertEquals(3.2F, UiScale.hiDpi(2.6F, 4, 2.0F, 3.2F), "Retina: up to the GUI scale, kept to the fit");
		assertEquals(4.0F, UiScale.hiDpi(2.6F, 4, 2.0F, 5.0F));
	}
}
