package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Crosshair's ally or enemy colour comes from the server's scoreboard teams, and only when you both have one. */
class CrosshairTeamsTest {
	@Test
	void sameTeamIsAnAllyOtherTeamAnEnemy() {
		Object red = new Object();
		Object blue = new Object();
		assertEquals(CrosshairTeams.ALLY, CrosshairTeams.side(red, red));
		assertEquals(CrosshairTeams.ENEMY, CrosshairTeams.side(red, blue));
		assertEquals(CrosshairTeams.NONE, CrosshairTeams.side(null, blue), "you have no team: the plain player colour");
		assertEquals(CrosshairTeams.NONE, CrosshairTeams.side(red, null), "they have none");
		assertEquals(CrosshairTeams.NONE, CrosshairTeams.side(null, null));
	}
}