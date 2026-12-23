package com.flintclient.client.backdrop;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.backdrop.live.LiveShots.Spot;
import org.junit.jupiter.api.Test;

/** Live's glides: none toward a world load or a connection, and the session's slow-glide verdict. */
class LiveEngineGlideTest {
	private static final double SLOW = LiveEngine.WEAK_GLIDE_FPS - 10;
	private static final double SMOOTH = LiveEngine.WEAK_GLIDE_FPS + 30;

	@Test
	void noGlideTowardTheJoin() {
		assertFalse(LiveEngine.glides(Spot.JOIN));
		assertTrue(LiveEngine.glides(Spot.TITLE));
		assertTrue(LiveEngine.glides(Spot.SINGLEPLAYER));
		assertTrue(LiveEngine.glides(Spot.MULTIPLAYER));
	}

	@Test
	void threeSlowMenuGlidesInARowTurnGlidesOff() {
		LiveEngine.GlideJudge j = new LiveEngine.GlideJudge();
		assertFalse(j.note(Spot.TITLE, Spot.SINGLEPLAYER, false, SLOW));
		assertFalse(j.note(Spot.SINGLEPLAYER, Spot.TITLE, false, SLOW));
		assertFalse(j.off());
		assertTrue(j.note(Spot.TITLE, Spot.MULTIPLAYER, false, SLOW));
		assertTrue(j.off());
	}

	@Test
	void aSmoothGlideStartsTheCountAgain() {
		LiveEngine.GlideJudge j = new LiveEngine.GlideJudge();
		j.note(Spot.TITLE, Spot.SINGLEPLAYER, false, SLOW);
		j.note(Spot.SINGLEPLAYER, Spot.TITLE, false, SLOW);
		j.note(Spot.TITLE, Spot.MULTIPLAYER, false, SMOOTH);
		j.note(Spot.MULTIPLAYER, Spot.TITLE, false, SLOW);
		j.note(Spot.TITLE, Spot.SINGLEPLAYER, false, SLOW);
		assertFalse(j.off());
	}

	@Test
	void glidesCutOrBesideAWorldLoadAreNotJudged() {
		LiveEngine.GlideJudge j = new LiveEngine.GlideJudge();
		for (int k = 0; k < 5; k++) {
			// Cut by a world load or a connection, cut by another click, or to and from the join: a busy moment, not the machine.
			j.note(Spot.TITLE, Spot.SINGLEPLAYER, true, 1);
			j.note(Spot.TITLE, Spot.JOIN, false, 1);
			j.note(Spot.JOIN, Spot.TITLE, false, 1);
		}
		assertFalse(j.off());
		// And they don't break a count either: two slow menu glides before them and one after still make three in a row.
		j.note(Spot.TITLE, Spot.SINGLEPLAYER, false, SLOW);
		j.note(Spot.SINGLEPLAYER, Spot.TITLE, false, SLOW);
		j.note(Spot.TITLE, Spot.JOIN, false, SMOOTH);
		assertTrue(j.note(Spot.TITLE, Spot.MULTIPLAYER, false, SLOW));
	}
}
