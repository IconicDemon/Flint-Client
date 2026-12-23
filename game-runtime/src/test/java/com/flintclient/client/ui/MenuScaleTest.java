package com.flintclient.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.ui.kit.UiScale;
import org.junit.jupiter.api.Test;

class MenuScaleTest {
	@Test
	void aMenuUnitIsAKitUnit() {
		assertEquals(2.0F, MenuScale.forWindow(1920, 1080), "1080p: 2 px, as every Flint screen");
		assertEquals(2.5F, MenuScale.forWindow(2560, 1440));
		assertEquals(4.0F, MenuScale.forWindow(3840, 2160));
		assertEquals(1.5F, MenuScale.forWindow(1280, 720));
		assertEquals(1.5F, MenuScale.forWindow(1366, 768));
		for (int[] w : new int[][] {{1920, 1080}, {1280, 720}, {854, 480}, {960, 1080}, {640, 480}, {2560, 1080}}) {
			assertEquals(UiScale.flint(0, w[0], w[1], 520, 240), MenuScale.forWindow(w[0], w[1]), w[0] + "×" + w[1]);
		}
	}

	@Test
	void theInterfaceSizeApplies() {
		assertEquals(2.5F, MenuScale.forWindow(1, 1920, 1080), "Larger");
		assertEquals(1.5F, MenuScale.forWindow(-1, 1920, 1080), "Smaller");
	}

	@Test
	void smallWindowsStayLegibleAndStillFitTheLayout() {
		assertEquals(1.5F, MenuScale.forWindow(854, 480), "Minecraft's default window: legible, and the layout fits");
		assertEquals(1.5F, MenuScale.forWindow(960, 1080), "half-screen: the width decides");
		assertEquals(1.0F, MenuScale.forWindow(640, 480), "too narrow for the pages at 1.5");
		assertEquals(1.0F, MenuScale.forWindow(320, 240), "never under 1");
	}

	@Test
	void scalesComeInHalfStepsAndAlwaysFit() {
		for (int w = 320; w <= 3840; w += 97) {
			for (int h = 240; h <= 2160; h += 61) {
				float scale = MenuScale.forWindow(w, h);
				assertEquals(0.0F, scale * 2 - Math.round(scale * 2), 1e-5F, w + "×" + h);
				assertTrue(scale <= 1.0F || (w / scale >= MenuScale.MIN_WIDTH && h / scale >= MenuScale.MIN_HEIGHT), w + "×" + h);
			}
		}
	}

	/**
	 * The black bars: GLFW on Windows reports a resize to the framebuffer before the window size, and the menu was laid out in
	 * between. Each step below is that moment (framebuffer new, window size old) for a grow, a maximise, a half-snap and a
	 * restore. The scale reads the framebuffer alone, so the layout scale is the one every later frame draws at.
	 */
	@Test
	void aResizeReportedInTwoStepsLaysTheMenuOutAtTheScaleItDrawsAt() {
		// {old window w, h, new framebuffer w, h}
		int[][] steps = {{1280, 720, 1300, 732}, {1279, 719, 2560, 1351}, {1280, 720, 942, 1033}, {2560, 1351, 1279, 719}, {854, 480, 1920, 1080}};
		for (int[] s : steps) {
			String what = s[0] + "x" + s[1] + " -> " + s[2] + "x" + s[3];
			// The scale reads the framebuffer alone (and the Interface size), never the window size or a backing ratio between
			// them, so the moment between the two reports lays out at the scale every later frame draws at.
			float drawn = MenuScale.forWindow(s[2], s[3]);
			assertEquals(UiScale.flint(0, s[2], s[3], (int) MenuScale.MIN_WIDTH, (int) MenuScale.MIN_HEIGHT), drawn, what);
			// A layout still made for the old window is caught, and the fresh one is not.
			float old = MenuScale.forWindow(s[0], s[1]);
			assertTrue(MenuScale.stale((int) (s[0] / old), (int) (s[1] / old), s[2], s[3], drawn), what + ": the old layout");
			assertFalse(MenuScale.stale((int) (s[2] / drawn), (int) (s[3] / drawn), s[2], s[3], drawn), what + ": the new one");
		}
	}

	/** A layout made at another scale than now is caught (and the menu lays itself out again before it draws). */
	@Test
	void aLayoutForAnotherScaleIsStale() {
		// Laid out at 4.9 on the maximised window, drawn at 3.7: 522 x 275 units where 691 x 365 fill it.
		assertTrue(MenuScale.stale(522, 275, 2560, 1351, 3.7F));
		assertFalse(MenuScale.stale(691, 365, 2560, 1351, 3.7F));
		// 1300 x 732, laid out at 2.5 and drawn at 2: the 80 % fill.
		assertTrue(MenuScale.stale(520, 292, 1300, 732, 2.0F));
		assertFalse(MenuScale.stale(650, 366, 1300, 732, 2.0F));
		// A shrink with no new layout yet is stale too (the menu would hang past the window's edge).
		assertTrue(MenuScale.stale(691, 365, 1279, 719, 2.0F));
	}
}
