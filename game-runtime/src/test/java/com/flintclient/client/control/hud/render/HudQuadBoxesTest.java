package com.flintclient.client.control.hud.render;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The HUD's one-quad boxes stay bounded: small sizes only, at most KEPT of them, a size kept once taken. */
class HudQuadBoxesTest {
	@Test
	void boundedAndStable() {
		assertFalse(HudPen.QuadBoxes.take(400, 400, 6), "a large box keeps the corner masks");
		assertTrue(HudPen.QuadBoxes.take(80, 80, 6));
		int taken = 1;
		for (int w = 1; taken < HudPen.QuadBoxes.KEPT + 20; w++) {
			if (HudPen.QuadBoxes.take(w, 33, 4)) {
				taken++;
			} else {
				break;
			}
		}
		assertTrue(taken <= HudPen.QuadBoxes.KEPT, "no more than KEPT sizes");
		assertTrue(HudPen.QuadBoxes.take(80, 80, 6), "a size taken earlier stays a quad");
		assertFalse(HudPen.QuadBoxes.take(500 % 157 + 3, 101, 7), "a new size past the cap draws with corner masks");
	}
}
