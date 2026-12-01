package com.flintclient.legacy.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Tablist's 1.8.9 logic: Ping View's colour bands. */
class TablistTest {
	@Test
	void pingBandsAsPingView() {
		assertEquals(4, Tablist.band(-1));
		assertEquals(4, Tablist.band(0), "a server hiding pings sends 0");
		assertEquals(4, Tablist.band(1), "or 1");
		assertEquals(0, Tablist.band(2));
		assertEquals(0, Tablist.band(49));
		assertEquals(1, Tablist.band(50));
		assertEquals(1, Tablist.band(99));
		assertEquals(2, Tablist.band(100));
		assertEquals(2, Tablist.band(199));
		assertEquals(3, Tablist.band(200));
	}

	@Test
	void minecraftsListColoursAreTheOnesReplaced() {
		assertEquals(0x80000000, Tablist.VANILLA_BACKGROUND);
		assertEquals(0x20FFFFFF, Tablist.VANILLA_ROW);
	}
}
