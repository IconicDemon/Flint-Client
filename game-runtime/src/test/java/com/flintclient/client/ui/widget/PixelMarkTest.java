package com.flintclient.client.ui.widget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The pixel mark is the real three-facet mark on the grid: a symmetric silhouette and core about the apex column. */
class PixelMarkTest {
	@Test
	void everyDrawingIsSymmetricAboutTheApexColumn() {
		for (String[] grid : PixelMark.MASTERS) {
			int w = grid[0].length();
			assertEquals(1, w % 2, "an odd width, so the point sits on one column");
			int apex = w / 2;
			assertTrue(grid[0].charAt(apex) != '.', "the point is on the apex column");
			for (String row : grid) {
				assertEquals(w, row.length());
				for (int x = 0; x < w; x++) {
					char a = row.charAt(x);
					char b = row.charAt(w - 1 - x);
					assertEquals(a == '.', b == '.', "silhouette symmetric: " + row);
					assertEquals(a == 'c', b == 'c', "core symmetric: " + row);
				}
			}
			assertTrue(grid[grid.length - 1].charAt(apex) == 'c', "the core's tip is on the apex column");
		}
	}

	@Test
	void theLargestDrawingThatFitsAtWholePixels() {
		assertEquals(60, PixelMark.height(64), "15 cells at 4 px (1080p lockup)");
		assertEquals(120, PixelMark.height(128), "15 cells at 8 px (4K)");
		assertEquals(20, PixelMark.height(20), "10 cells at 2 px (the kit's top bar)");
		for (int t = 8; t <= 200; t++) {
			int h = PixelMark.height(t);
			assertTrue(h <= t, t + " -> " + h);
			assertTrue(h >= t * 0.7F || t < 16, t + " -> " + h);
		}
	}
}
