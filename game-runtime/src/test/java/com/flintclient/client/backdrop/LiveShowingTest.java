package com.flintclient.client.backdrop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** While Flint Live is the pick, a menu shows Live, the flat backdrop or Live's last still: never the old menu artwork. */
class LiveShowingTest {
	@Test
	void theFirstSecondOfALaunchShowsTheFlatBackdrop() {
		// No still yet (read from disk, or the scene's first): the flat backdrop, whatever the fade says.
		assertEquals(LiveShowing.Picture.FLAT, LiveShowing.of(false, false, false));
		assertEquals(LiveShowing.Picture.FLAT, LiveShowing.of(false, false, true));
	}

	@Test
	void liveFadesInOverTheFlatBackdrop() {
		assertEquals(LiveShowing.Picture.FADE_IN_OVER_FLAT, LiveShowing.of(false, true, true));
		assertEquals(LiveShowing.Picture.LIVE, LiveShowing.of(false, true, false));
	}

	@Test
	void liveOffRestsOnItsLastStillOrTheFlatBackdrop() {
		for (boolean ready : new boolean[] {false, true}) {
			for (boolean fading : new boolean[] {false, true}) {
				assertEquals(LiveShowing.Picture.RESTING, LiveShowing.of(true, ready, fading));
			}
		}
	}
}
