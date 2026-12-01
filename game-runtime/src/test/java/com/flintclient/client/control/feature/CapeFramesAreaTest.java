package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** {@link CapeFrames#area}: the Cosmetics preview's frames, area-averaged to any size (owner round 8, shot 185). */
class CapeFramesAreaTest {
	@Test
	void halvingIsTheTwoByTwoAverage() {
		int[] src = {0xFF000000, 0xFFFFFFFF, 0xFF102030, 0xFF102030, 0xFF000000, 0xFFFFFFFF, 0xFF102030, 0xFF102030};
		int[] out = CapeFrames.area(src, 4, 2, CapeFrames.Layout.ARGB, 2, 1);
		assertArrayEquals(new int[] {0xFF808080, 0xFF102030}, out);
	}

	@Test
	void anyRatioKeepsAFlatColourAndWeighsPartialPixels() {
		int w = 704;
		int h = 544;
		int[] flat = new int[w * h];
		java.util.Arrays.fill(flat, 0xFF336699);
		for (CapeFrames.Layout layout : CapeFrames.Layout.values()) {
			int[] in = flat.clone();
			for (int i = 0; i < in.length; i++) {
				in[i] = layout.from(0xFF336699);
			}
			int[] out = CapeFrames.area(in, w, h, layout, 22 * 21, 17 * 21);
			for (int p : out) {
				assertEquals(layout.from(0xFF336699), p);
			}
		}
		// 3 → 2: the middle source pixel is shared half and half.
		int[] row = {0xFF000000, 0xFFFFFFFF, 0xFF000000};
		int[] out = CapeFrames.area(row, 3, 1, CapeFrames.Layout.ARGB, 2, 1);
		assertEquals(0xFF555555, out[0]);
		assertEquals(0xFF555555, out[1]);
	}

	@Test
	void transparentPixelsAddNoColour() {
		int[] src = {0x00FF0000, 0xFF0000FF};
		int[] out = CapeFrames.area(src, 2, 1, CapeFrames.Layout.ARGB, 1, 1);
		assertEquals(0x800000FF, out[0]);
		assertEquals(0, CapeFrames.area(new int[] {0, 0}, 2, 1, CapeFrames.Layout.ARGB, 1, 1)[0]);
	}
}
