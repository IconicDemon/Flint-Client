package com.flintclient.client.ui.kit.ds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** General › Menu transparency on the 1.0.9 menu's glass (owner 12-21): 0 solid, 60 as designed, every step shows. */
class GlassTrackTest {
	@Test
	void theTrackMovesTheGlassFromSolidToThinner() {
		assertEquals(1F, DsTheme.trackAt(0.6F, 0), 1e-6, "0: solid");
		assertEquals(0.6F, DsTheme.trackAt(0.6F, 60), 1e-6, "the default: as designed");
		assertEquals(0.48F, DsTheme.trackAt(0.6F, 100), 1e-6, "100: a fifth thinner");
		for (int t = 10; t <= 100; t += 10) {
			assertTrue(DsTheme.trackAt(0.6F, t) < DsTheme.trackAt(0.6F, t - 10), t + " thinner than " + (t - 10));
			assertTrue(DsTheme.plainAlpha(t) < DsTheme.plainAlpha(t - 10), "Glass off: " + t + " thinner than " + (t - 10));
		}
		assertEquals(1F, DsTheme.plainAlpha(0), 1e-6, "Glass off, 0: solid");
		assertEquals(0.5F, DsTheme.plainAlpha(100), 1e-6, "Glass off, 100: the readable floor");
	}
}
