package com.flintclient.client.ui.screen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The picker's "when last played" words under a world's name. */
class WorldSwitchScreenTest {
	private static final long NOW = 1_797_800_000_000L;
	private static final long MINUTE = 60_000L;

	@Test
	void agoReadsLikeTheWorldList() {
		assertEquals("", WorldSwitchScreen.ago(0, NOW));
		assertEquals("Just now", WorldSwitchScreen.ago(NOW - 20_000L, NOW));
		assertEquals("12 min ago", WorldSwitchScreen.ago(NOW - 12 * MINUTE, NOW));
		assertEquals("2 h ago", WorldSwitchScreen.ago(NOW - 150 * MINUTE, NOW));
		assertEquals("Yesterday", WorldSwitchScreen.ago(NOW - 30 * 60 * MINUTE, NOW));
		assertEquals("3 days ago", WorldSwitchScreen.ago(NOW - 3 * 24 * 60 * MINUTE, NOW));
		// A clock set back since: never "-5 min ago".
		assertEquals("Just now", WorldSwitchScreen.ago(NOW + 5 * MINUTE, NOW));
	}

	@Test
	void olderThanAMonthIsADate() {
		String shown = WorldSwitchScreen.ago(NOW - 90L * 24 * 60 * MINUTE, NOW);
		assertEquals(true, shown.matches("[A-Z][a-z]{2} \\d{1,2}, \\d{4}"), shown);
	}
}
