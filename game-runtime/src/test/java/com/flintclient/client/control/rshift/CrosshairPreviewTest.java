package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The crosshair card's preset grid (fit review 12-22: on 1.8.9 at 1366 x 768 the twelve tiles ended two thirds across the card). */
class CrosshairPreviewTest {
	@Test
	void theGridIsAlwaysWholeRows() {
		assertEquals(12, CrosshairPreview.wholeRows(12, 12));
		assertEquals(6, CrosshairPreview.wholeRows(12, 11), "11 fit: 6 + 6, never 11 + 1");
		assertEquals(6, CrosshairPreview.wholeRows(12, 7));
		assertEquals(4, CrosshairPreview.wholeRows(12, 5));
		assertEquals(3, CrosshairPreview.wholeRows(12, 3));
		assertEquals(1, CrosshairPreview.wholeRows(12, 1));
		assertEquals(12, CrosshairPreview.wholeRows(12, 40));
	}

	@Test
	void theTilesFillTheColumnToTheCardsPadding() {
		float gap = 6;
		// 1366 x 768 (the kit at 1.5): about 567 units beside the picture, 12 across, the last tile's edge on the room's.
		for (float room : new float[] {534, 567, 610, 640}) {
			float tile = CrosshairPreview.fillTile(room, 12, gap, 39, 39 * 1.3F);
			assertEquals(room, 12 * tile + 11 * gap, 0.01F, "room " + room);
			assertTrue(tile >= 39);
		}
		// Never smaller than the least (it then goes to fewer columns or the stacked card), never past the most.
		assertEquals(39F, CrosshairPreview.fillTile(300, 12, gap, 39, 50.7F));
		assertEquals(50.7F, CrosshairPreview.fillTile(2000, 12, gap, 39, 50.7F));
	}
}
