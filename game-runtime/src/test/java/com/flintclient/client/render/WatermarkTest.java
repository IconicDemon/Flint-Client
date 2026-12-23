package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WatermarkTest {
	private static final int[] W = {200, 150, 30};
	private static final int[] H = {30, 22, 30};

	@Test
	void fullSizeAtTheBottomRightOfAnEmptyScreen() {
		assertEquals(0, Watermark.choose(1920, 1080, 15, 6, W, H, new int[0], 0));
	}

	@Test
	void somethingElsewhereDoesNotMoveIt() {
		// A pause menu's column in the middle of a 1080p window.
		int[] column = {760, 300, 1160, 800};
		assertEquals(0, Watermark.choose(1920, 1080, 15, 6, W, H, column, 1));
	}

	@Test
	void shrinksThenMarkOnlyThenHidesWhenTheCornerIsTaken() {
		// The full one (x 1705..1905, y 1035..1065) is hit; the smaller one (x 1755..1905, y 1043..1065) clears a box ending at x 1740.
		int[] left = {0, 1000, 1700, 1080};
		assertEquals(1, Watermark.choose(1920, 1080, 15, 6, W, H, left, 1));
		// A box up to x 1800: only the mark (x 1875..1905) clears it.
		int[] wider = {0, 1000, 1800, 1080};
		assertEquals(2, Watermark.choose(1920, 1080, 15, 6, W, H, wider, 1));
		// The whole corner taken: nothing.
		int[] corner = {1500, 900, 1920, 1080};
		assertEquals(-1, Watermark.choose(1920, 1080, 15, 6, W, H, corner, 1));
	}

	@Test
	void clearanceCountsAsOverlap() {
		// A box ending 4 px above the full watermark's top (1035): inside the 6 px clearance, so the full size gives way.
		int[] above = {1600, 900, 1920, 1031};
		assertEquals(1, Watermark.choose(1920, 1080, 15, 6, W, H, above, 1));
		// 7 px away: clear.
		int[] further = {1600, 900, 1920, 1028};
		assertEquals(0, Watermark.choose(1920, 1080, 15, 6, W, H, further, 1));
	}

	@Test
	void neverLeavesTheScreen() {
		// A window too narrow for the full and smaller ones (with a margin either side): the mark alone.
		assertEquals(2, Watermark.choose(160, 400, 15, 6, W, H, new int[0], 0));
		// Too short for anything.
		assertEquals(-1, Watermark.choose(1920, 40, 15, 6, W, H, new int[0], 0));
	}

	@Test
	void hitsIsStrictOverlap() {
		int[] box = {10, 10, 20, 20};
		assertTrue(Watermark.hits(15, 15, 25, 25, box, 1));
		assertFalse(Watermark.hits(20, 10, 30, 20, box, 1));
		assertFalse(Watermark.hits(10, 20, 20, 30, box, 1));
		assertFalse(Watermark.hits(15, 15, 25, 25, box, 0));
	}

	@Test
	void minecraftFontAtTheNearestWholePixelScale() {
		// Capitals are 7 font pixels: 19 px (1080p) is x3, 14 px x2, tiny windows never under x1.
		assertEquals(3, Watermark.pixelScale(19));
		assertEquals(2, Watermark.pixelScale(14));
		assertEquals(1, Watermark.pixelScale(3));
	}

	@Test
	void sizedToTheWindowAsTheReference() {
		// The reference at about 1780 x 1000: capitals ~18 px, logo ~50 px, ~22 px from the edges.
		assertEquals(12, Watermark.capPx(1000, 1));
		assertEquals(22, Watermark.markPx(1000, 1));
		assertEquals(22, Watermark.marginPx(1000, 1));
		// 1080p, and the smaller size.
		assertEquals(13, Watermark.capPx(1080, 1));
		assertEquals(23, Watermark.markPx(1080, 1));
		assertEquals(24, Watermark.marginPx(1080, 1));
		assertEquals(17, Watermark.markPx(1080, 0.75F));
		// Never zero.
		assertEquals(1, Watermark.capPx(10, 0.75F));
	}

	@Test
	void pointerBoxReachesLeftAndUpToTheEdges() {
		// The watermark at x 1700..1900, y 1000..1060; the box reaches 160 left and 80 up, and to the screen's edges.
		assertTrue(Watermark.near(1800, 1030, 1700, 1000, 1900, 1060, 160, 80));
		assertTrue(Watermark.near(1540, 920, 1700, 1000, 1900, 1060, 160, 80));
		assertTrue(Watermark.near(1915, 1075, 1700, 1000, 1900, 1060, 160, 80));
		assertFalse(Watermark.near(1539, 1030, 1700, 1000, 1900, 1060, 160, 80));
		assertFalse(Watermark.near(1800, 919, 1700, 1000, 1900, 1060, 160, 80));
	}

	@Test
	void fadesOutNearThePointerAndBackIn() {
		assertEquals(0.5F, Watermark.fade(1, true, Watermark.FADE_MS / 2), 1e-4F);
		assertEquals(0, Watermark.fade(0.2F, true, Watermark.FADE_MS), 1e-4F);
		assertEquals(1, Watermark.fade(0.9F, false, Watermark.FADE_MS), 1e-4F);
		assertEquals(0.3F, Watermark.fade(0.3F, false, 0), 1e-4F);
	}

	@Test
	void eachSizeKeepsItsOwnMargin() {
		int[] margins = {24, 18, 24};
		assertEquals(0, Watermark.choose(1920, 1080, margins, 6, W, H, new int[0], 0));
	}

	@Test
	void keepsItsSizeBesideMinecraftsButtonsAtALowGuiScale() {
		// Auto GUI scales and 1080p at GUI 2: the window height, as before.
		assertEquals(1080, Watermark.basisPx(1080, 4));
		assertEquals(1080, Watermark.basisPx(1080, 2));
		assertEquals(768, Watermark.basisPx(768, 3));
		assertEquals(2160, Watermark.basisPx(2160, 9));
		// 3840 x 2160 at GUI 1: sized as a 540 px window, its mark about half a vanilla button (20 px) tall, not 46 px.
		assertEquals(540, Watermark.basisPx(2160, 1));
		assertTrue(Watermark.markPx(Watermark.basisPx(2160, 1), 1) <= 12);
		assertEquals(1080, Watermark.basisPx(2160, 2));
	}
}
