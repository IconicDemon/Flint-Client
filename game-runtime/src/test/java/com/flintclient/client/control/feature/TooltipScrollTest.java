package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TooltipScrollTest {
	private static final long T = 1_000_000_000L;

	/** A 400-unit tooltip in a 240-unit window, placed as Minecraft does (bottom at the window's edge minus 3). */
	private static TooltipScroll tall(boolean snap) {
		TooltipScroll s = new TooltipScroll();
		s.begin(100, 400, 40, T, snap, 1);
		s.place(50, 240 - 403, 100, 400, 320, 240, false, T, false);
		return s;
	}

	@Test
	void aTallTooltipOpensAtItsTop() {
		TooltipScroll s = tall(true);
		assertEquals(4 - (240 - 403), s.offsetY(), "top edge 4 units from the window's top");
		assertTrue(s.overflows(true));
		assertFalse(s.overflows(false));
	}

	@Test
	void withoutSnapItStaysWhereMinecraftPutIt() {
		assertEquals(0, tall(false).offsetY());
	}

	@Test
	void scrollingStopsAtTheOtherEdge() {
		TooltipScroll s = tall(true);
		for (int i = 0; i < 100; i++) {
			s.scroll(true, -1, false);
		}
		s.place(50, 240 - 403, 100, 400, 320, 240, false, T, false);
		int y = 240 - 403 + s.offsetY();
		assertEquals(240 - 4, y + 400, "bottom edge 4 units from the window's bottom");
		assertFalse(s.scroll(false, 1, false), "it fits sideways, so it doesn't move sideways");
	}

	@Test
	void aFittingTooltipOnlyMovesInFreeMode() {
		TooltipScroll s = new TooltipScroll();
		s.begin(100, 50, 5, T, true, 1);
		s.place(60, 60, 100, 50, 320, 240, false, T, false);
		assertFalse(s.scroll(true, 1, false));
		s.place(60, 60, 100, 50, 320, 240, true, T, false);
		assertTrue(s.scroll(true, -3, false));
		s.place(60, 60, 100, 50, 320, 240, true, T, false);
		assertEquals(-30, s.offsetY());
		for (int i = 0; i < 100; i++) {
			s.scroll(true, -1, false);
		}
		s.place(60, 60, 100, 50, 320, 240, true, T, false);
		assertEquals(16, 60 + s.offsetY() + 50, "16 units stay on screen");
	}

	@Test
	void lineShiftMovesWholeLines() {
		TooltipScroll s = tall(false);
		// Minecraft shows its bottom; the wheel up reveals what's above.
		s.scroll(true, 0.3, true);
		s.place(50, 240 - 403, 100, 400, 320, 240, false, T, false);
		assertEquals(TooltipScroll.LINE, s.offsetY(), 0.001);
	}

	@Test
	void smoothScrollingGlides() {
		TooltipScroll s = tall(false);
		s.scroll(true, 2, false);
		s.place(50, 240 - 403, 100, 400, 320, 240, false, T + 16_000_000L, true);
		assertTrue(s.offsetY() > 0 && s.offsetY() < 20, "part of the way after one frame: " + s.offsetY());
		s.place(50, 240 - 403, 100, 400, 320, 240, false, T + 216_000_000L, true);
		assertEquals(20, s.offsetY());
	}

	@Test
	void scaleIsClampedAndResetForANewTooltip() {
		TooltipScroll s = tall(true);
		for (int i = 0; i < 50; i++) {
			s.zoom(-1);
		}
		assertEquals(TooltipScroll.MIN_SCALE, s.scale(), 0.0001);
		s.begin(100, 400, 40, T + 1, true, 1);
		assertEquals(TooltipScroll.MIN_SCALE, s.scale(), 0.0001, "the same tooltip keeps its scale");
		s.begin(120, 80, 8, T + 2, true, 0.75F);
		assertEquals(0.75F, s.scale(), 0.0001, "a new tooltip starts at the default");
		assertEquals(TooltipScroll.MAX_SCALE, TooltipScroll.clampScale(9), 0.0001);
	}

	@Test
	void showingExpiresShortlyAfterTheLastFrame() {
		TooltipScroll s = tall(true);
		assertTrue(s.showing(T + 100_000_000L));
		assertFalse(s.showing(T + 200_000_000L));
	}

	@Test
	void scrollSpeedAndInvertScaleTheNotches() {
		assertEquals(1, TooltipScroll.notches(1, 1, false), 0.0001);
		assertEquals(3, TooltipScroll.notches(1, 3, false), 0.0001);
		assertEquals(-3, TooltipScroll.notches(1, 3, true), 0.0001);
		assertEquals(2, TooltipScroll.notches(-2, 1, true), 0.0001);
		assertEquals(1, TooltipScroll.notches(1, 0, false), 0.0001, "below 1 counts as 1");
		assertEquals(TooltipScroll.MAX_SPEED, TooltipScroll.notches(1, 99, false), 0.0001, "capped");
		assertEquals(0, TooltipScroll.notches(0, 4, true), 0.0001);
	}

	@Test
	void fasterScrollingMovesFurtherPerNotch() {
		TooltipScroll slow = tall(false);
		TooltipScroll fast = tall(false);
		slow.scroll(true, TooltipScroll.notches(1, 1, false), false);
		fast.scroll(true, TooltipScroll.notches(1, 3, false), false);
		slow.place(50, 240 - 403, 100, 400, 320, 240, false, T, false);
		fast.place(50, 240 - 403, 100, 400, 320, 240, false, T, false);
		assertEquals(10, slow.offsetY());
		assertEquals(30, fast.offsetY());
	}

	@Test
	void heldArrowKeysMoveByTheTimeSinceTheLastFrame() {
		TooltipScroll s = tall(false);
		int before = s.offsetY();
		assertFalse(s.keys(false, true, false, false, 1, T), "the first frame only starts the clock");
		assertTrue(s.keys(false, true, false, false, 1, T + 50_000_000L), "Down held for 50 ms");
		s.place(50, 240 - 403, 100, 400, 320, 240, false, T + 50_000_000L, false);
		assertTrue(s.offsetY() < before && s.offsetY() >= before - 6, "12 lines a second for 0.05 s: at most 0.6 lines of 10 units, up the window");
		assertFalse(s.keys(true, true, false, false, 1, T + 60_000_000L), "Up and Down together cancel out");
		assertFalse(s.keys(false, false, false, false, 1, T + 70_000_000L), "nothing held");
	}
}
