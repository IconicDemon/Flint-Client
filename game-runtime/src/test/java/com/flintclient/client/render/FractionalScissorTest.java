package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

class FractionalScissorTest {
	@Test
	void aClipAtTwoAndAHalfLandsOnTheFractionNotTheWholeStepAbove() {
		// 1920x1080 at 2.5: the GUI is 768x432 units. Units (100, 40)-(300, 140) are pixels (250, 100)-(750, 350); a render pass
		// scissor counts y from the bottom: 1080 - 350 = 730. At the whole step (3) it would have been (300, 120)-(900, 420).
		assertArrayEquals(new int[] {250, 730, 500, 250}, FractionalScissor.box(100, 40, 300, 140, 1920, 1080, 768, 432).clone());
	}

	@Test
	void theFullGuiIsTheFullWindowAndNothingSpillsPastIt() {
		assertArrayEquals(new int[] {0, 0, 1920, 1080}, FractionalScissor.box(0, 0, 768, 432, 1920, 1080, 768, 432).clone());
		// 1366x768 at 2.5: the GUI rounds up to 547x308 units, so its last unit ends past the window: clamped.
		assertArrayEquals(new int[] {0, 0, 1366, 768}, FractionalScissor.box(0, 0, 600, 400, 1366, 768, 547, 308).clone());
	}

	@Test
	void anEmptyOrInvertedRectangleClipsEverything() {
		int[] box = FractionalScissor.box(50, 50, 40, 50, 1920, 1080, 768, 432).clone();
		assertArrayEquals(new int[] {125, 955, 0, 0}, box);
	}
}
