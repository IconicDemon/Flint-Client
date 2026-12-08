package com.flintclient.client.control.sound;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SoundGateTest {
	private static final boolean OPEN = true;
	private static final boolean CLOSE = false;

	@Test
	void theSameCueSoonAfterDoesNotPlayTwice() {
		SoundGate gate = new SoundGate();
		assertTrue(gate.allow(OPEN, 1_000), "the first sound plays");
		assertFalse(gate.allow(OPEN, 1_100), "one opening reported twice sounds once");
		assertFalse(gate.allow(OPEN, 1_149));
		assertTrue(gate.allow(OPEN, 1_150), "150 ms on, it plays");
	}

	/** The bug: a close right after an open (or an open right after a close) was held back, so the menu went in silence. */
	@Test
	void theOtherCueAlwaysPlays() {
		SoundGate gate = new SoundGate();
		assertTrue(gate.allow(OPEN, 1_000));
		assertTrue(gate.allow(CLOSE, 1_080), "a quick tap closes it again: the close is heard");
		assertTrue(gate.allow(OPEN, 1_130), "opened again the moment it had gone: the open is heard");
		assertTrue(gate.allow(CLOSE, 1_140), "turned round mid-open");
	}

	@Test
	void onlySoundsThatPlayedCount() {
		SoundGate gate = new SoundGate();
		assertTrue(gate.allow(CLOSE, 0));
		assertFalse(gate.allow(CLOSE, 100));
		assertTrue(gate.allow(CLOSE, 160), "measured from the last one that played, not the one held back");
		assertFalse(gate.allow(CLOSE, 300));
	}

	@Test
	void aClockThatWentBackDoesNotSilenceEverything() {
		SoundGate gate = new SoundGate();
		assertTrue(gate.allow(OPEN, 10_000));
		assertTrue(gate.allow(OPEN, 5_000));
	}

	@Test
	void forgettingStartsAfresh() {
		SoundGate gate = new SoundGate();
		assertTrue(gate.allow(OPEN, 1_000));
		gate.reset();
		assertTrue(gate.allow(OPEN, 1_010));
	}
}
