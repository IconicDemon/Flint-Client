package com.flintclient.client.season;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The season's snow keeps out of what the UI drew the frame before (audits G10, A9). */
class SnowShieldTest {
	@AfterEach
	void reset() {
		SnowShield.stop();
	}

	@Test
	void aFlakeNeverLandsInABoxTheUiDrew() {
		long t = 1_000_000_000L;
		SnowShield.take(1920, 1080, t);
		SnowShield.open(t);
		assertTrue(SnowShield.recording);
		// A button and a line of text ("1.0.8" in the title's footer), then the next frame's snowfall.
		SnowShield.add(760, 500, 1160, 548, 0xCC202020);
		SnowShield.add(900, 1040, 960, 1060, 0xFFFFFFFF);
		SnowShield.take(1920, 1080, t + 16_000_000L);
		assertFalse(SnowShield.recording, "nothing is recorded while the snow draws");
		assertEquals(2, SnowShield.boxes());
		assertTrue(SnowShield.covered(800, 520, 2), "on the button");
		assertTrue(SnowShield.covered(905, 1045, 2), "in the version text");
		assertTrue(SnowShield.covered(757, 497, 2), "the padding around it");
		assertFalse(SnowShield.covered(300, 300, 2), "the open sky keeps its snow");
	}

	@Test
	void veilsAndFaintWashesAreNotUi() {
		long t = 5_000_000_000L;
		SnowShield.take(1920, 1080, t);
		SnowShield.open(t);
		SnowShield.add(0, 0, 1920, 1080, 0x99000000);
		SnowShield.add(0, 0, 1920, 400, 0x10000000);
		SnowShield.take(1920, 1080, t + 16_000_000L);
		assertEquals(0, SnowShield.boxes());
		assertFalse(SnowShield.covered(960, 540, 2));
	}

	@Test
	void oldBoxesAreNotUsedAndAFullFrameStopsRecording() {
		long t = 9_000_000_000L;
		SnowShield.take(1920, 1080, t);
		SnowShield.open(t);
		SnowShield.add(10, 10, 50, 50, 0xFFFFFFFF);
		// A world was played in between: the boxes are a long time old.
		SnowShield.take(1920, 1080, t + 5_000_000_000L);
		assertEquals(0, SnowShield.boxes());
		SnowShield.open(t);
		for (int i = 0; i < SnowShield.MAX + 10; i++) {
			SnowShield.add(i, 0, i + 2, 2, 0xFFFFFFFF);
		}
		assertFalse(SnowShield.recording, "full: the canvas stops asking");
		SnowShield.take(1920, 1080, t + 16_000_000L);
		assertEquals(SnowShield.MAX, SnowShield.boxes());
	}
}
