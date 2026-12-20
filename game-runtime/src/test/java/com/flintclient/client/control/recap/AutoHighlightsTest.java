package com.flintclient.client.control.recap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.feature.fight.FightReport;
import org.junit.jupiter.api.Test;

/** Which fights Fight Highlights keeps, and what it calls them. */
class AutoHighlightsTest {
	@Test
	void aWinWithACombo() {
		FightReport won = FightReport.sample();
		assertEquals("Won vs Steve · 5-hit combo", AutoHighlights.title(won));
		assertTrue(AutoHighlights.keep(0, 5, true, won), "wins");
		assertTrue(AutoHighlights.keep(1, 6, true, won), "wins and big combos: a win");
		assertTrue(AutoHighlights.keep(2, 15, true, won), "every reviewed fight");
	}
}
