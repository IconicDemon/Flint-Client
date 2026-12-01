package com.flintclient.legacy.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MenuFramerateTest {
	@Test
	void menusFollowTheScreenNotMinecraftsThirtyAndNeverPassThePlayersLimit() {
		assertEquals(144, MenuFramerate.of(144, 260), "a 144 Hz screen, frame limit Unlimited");
		assertEquals(60, MenuFramerate.of(60, 260));
		assertEquals(60, MenuFramerate.of(30, 260), "60 at least, as 26.x and 1.21.x menus");
		assertEquals(120, MenuFramerate.of(240, 120), "the player's own limit wins");
		assertEquals(30, MenuFramerate.of(144, 30), "a player who chose 30 keeps 30");
		assertEquals(60, MenuFramerate.of(0, 260), "an unknown refresh rate");
	}
}
