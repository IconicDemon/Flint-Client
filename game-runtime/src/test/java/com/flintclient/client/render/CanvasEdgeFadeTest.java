package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CanvasEdgeFadeTest {
	@Test
	void theBandFadesFromClearAtTheEdgeToFullAtItsInnerSide() {
		assertEquals(0, Canvas.edgeAlpha(0, 1), 1e-6, "nothing shows right at the edge");
		assertEquals(1, Canvas.edgeAlpha(1, 1), 1e-6, "full where the band meets the rest");
		float last = -1;
		for (int i = 0; i <= 20; i++) {
			float a = Canvas.edgeAlpha(i / 20F, 1);
			assertTrue(a >= last, "never brighter nearer the edge (" + i + ")");
			last = a;
		}
		for (int i = 0; i <= 10; i++) {
			assertEquals(1, Canvas.edgeAlpha(i / 10F, 0), 1e-6, "no fade where there is nothing more to scroll");
		}
		assertEquals(0.5F, Canvas.edgeAlpha(0, 0.5F), 1e-6, "half way into the first band of scrolling: half the fade");
	}

	@Test
	void theFadeFollowsWhereThingsAreDrawnAndEndsWithItsView() {
		Canvas canvas = new Canvas(2);
		assertEquals(1, canvas.fadeAt(5), 1e-6, "no fade open");
		// A view from row 100 to 300 with 20-row bands, more to scroll both ways.
		canvas.pushEdgeFade(100, 120, 1, 280, 300, 1);
		assertEquals(0, canvas.fadeAt(100), 1e-6);
		assertEquals(0.5F, canvas.fadeAt(110), 1e-6, "the middle of the band");
		assertEquals(1, canvas.fadeAt(120), 1e-6);
		assertEquals(1, canvas.fadeAt(200), 1e-6, "between the bands: full");
		assertEquals(0.5F, canvas.fadeAt(290), 1e-6);
		assertEquals(0, canvas.fadeAt(300), 1e-6);
		// At the top of the list: no fade at the top edge.
		canvas.pushEdgeFade(100, 120, 0, 280, 300, 1);
		assertEquals(1, canvas.fadeAt(100), 1e-6, "the innermost fade applies");
		canvas.popEdgeFade();
		assertEquals(0, canvas.fadeAt(100), 1e-6, "popping brings the outer one back");
		canvas.popEdgeFade();
		assertEquals(1, canvas.fadeAt(100), 1e-6);
	}
}
