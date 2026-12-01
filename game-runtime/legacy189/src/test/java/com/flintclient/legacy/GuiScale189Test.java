package com.flintclient.legacy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The 1.8.9 GUI Scale math: the half steps fitted into 1.8.9's scaled resolution, the chat mouse fix and viewports. */
class GuiScale189Test {
	/** Catalog indices (GuiScaleChoice): 0 Auto, 1 ×1, 2 ×1.5, 3 ×2, 4 ×2.5, 5 ×3, 6 ×3.5, 7 ×4, 8 ×5. */
	private static final int AUTO = 0;
	private static final int X15 = 2;
	private static final int X2 = 3;
	private static final int X25 = 4;
	private static final int X35 = 6;

	@Test
	void halfStepsApplyWhenTheWindowHoldsThem() {
		assertEquals(1.5, GuiScale189.applied(X15, 1600, 1000), 1e-9);
		assertEquals(2.5, GuiScale189.applied(X25, 1600, 1000), 1e-9);
		// 3.5 needs 1120×840: a 1600×1000 window (limit min(5, 4.17)) holds it.
		assertEquals(3.5, GuiScale189.applied(X35, 1600, 1000), 1e-9);
	}

	@Test
	void aScaleTheWindowCantHoldIsClampedLikeMinecraftDoes() {
		// 854×480 (Minecraft's default window): limit min(2.67, 2) = 2.
		assertEquals(2.0, GuiScale189.applied(X35, 854, 480), 1e-9);
		assertEquals(2.0, GuiScale189.applied(X25, 854, 480), 1e-9);
		assertEquals(1.5, GuiScale189.applied(X15, 854, 480), 1e-9);
		// Auto: the largest step that fits, half steps included (1920×1080: min(6, 4.5) → 4).
		assertEquals(4.0, GuiScale189.applied(AUTO, 1920, 1080), 1e-9);
		assertEquals(3.5, GuiScale189.applied(AUTO, 1600, 900), 1e-9);
	}

	@Test
	void wholeScalesMatchMinecraftsOwnMath() {
		// Minecraft 1.8.9: scaled = pixels / scale, size = ceil(scaled), field = the scale.
		assertEquals(2, GuiScale189.wholeField(2.0));
		assertEquals(427.0, GuiScale189.units(854, 2.0), 1e-9);
		assertEquals(427, GuiScale189.unitsCeil(854, 2.0));
		assertEquals(240, GuiScale189.unitsCeil(480, 2.0));
		assertEquals(285, GuiScale189.unitsCeil(854, 3.0));
	}

	@Test
	void halfStepsGiveTheExactSizeAndTheWholeFieldAbove() {
		assertEquals(2, GuiScale189.wholeField(1.5));
		assertEquals(3, GuiScale189.wholeField(2.5));
		assertEquals(4, GuiScale189.wholeField(3.5));
		assertEquals(1600 / 1.5, GuiScale189.units(1600, 1.5), 1e-9);
		assertEquals(1067, GuiScale189.unitsCeil(1600, 1.5));
		assertEquals(667, GuiScale189.unitsCeil(1000, 1.5));
		assertEquals(640, GuiScale189.unitsCeil(1600, 2.5));
		assertEquals(458, GuiScale189.unitsCeil(1600, 3.5));
		assertEquals(286, GuiScale189.unitsCeil(1000, 3.5));
	}

	@Test
	void theGuiAlwaysFillsTheWindowWithNoOverflow() {
		for (double s : new double[] {1, 1.5, 2, 2.5, 3, 3.5, 4, 5}) {
			for (int px : new int[] {854, 1000, 1366, 1600, 1920, 2560}) {
				int units = GuiScale189.unitsCeil(px, s);
				// The last unit reaches the window's edge (no gap) and starts inside it (no unit wholly off screen).
				assertEquals(true, units * s >= px - 1e-6, s + "x at " + px);
				assertEquals(true, (units - 1) * s < px, s + "x at " + px);
			}
		}
	}

	@Test
	void chatMouseLandsOnTheLineDrawnThere() {
		// 1.8.9 divides the mouse's pixels by the whole field; the re-expressed pixels give the exact-scale position.
		for (double s : new double[] {1.5, 2.5, 3.5}) {
			int whole = GuiScale189.wholeField(s);
			for (int px = 0; px < 2000; px += 7) {
				int expected = (int) Math.floor(px / s);
				assertEquals(expected, GuiScale189.pixelsForWhole(px, s) / whole, s + "x at " + px);
			}
		}
	}

	@Test
	void viewportsAreWholePixelsAtTheExactScale() {
		assertEquals(480, GuiScale189.pixels(320, 1.5));
		assertEquals(360, GuiScale189.pixels(240, 1.5));
		assertEquals(800, GuiScale189.pixels(320, 2.5));
		assertEquals(1120, GuiScale189.pixels(320, 3.5));
		assertEquals(373, GuiScale189.pixels((1067 - 320) / 2, 1.0));
	}
}
