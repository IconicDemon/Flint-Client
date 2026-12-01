package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Always sharpness and Always crits show only on hits the server confirms, on the entity you swung at. */
class HitConfirmTest {
	private static final int BOTH = HitConfirm.SHARPNESS | HitConfirm.CRIT;

	@Test
	void aConfirmedHitShowsItsParticlesOnce() {
		HitConfirm hits = new HitConfirm();
		hits.swung(42, 1_000, BOTH);
		assertEquals(BOTH, hits.landed(42, 1_050));
		assertEquals(0, hits.landed(42, 1_100), "one swing, one burst");
	}

	@Test
	void aSwingTheServerNeverConfirmsShowsNothing() {
		HitConfirm hits = new HitConfirm();
		// A hologram or NPC: no hurt comes back, then something else nearby is hurt.
		hits.swung(7, 1_000, HitConfirm.SHARPNESS);
		assertEquals(0, hits.landed(8, 1_050), "another entity's hurt");
		hits.swung(7, 2_000, HitConfirm.SHARPNESS);
		assertEquals(0, hits.landed(7, 2_000 + HitConfirm.WINDOW_MS + 1), "too late: not this swing's");
	}

	@Test
	void theLatestSwingCounts() {
		HitConfirm hits = new HitConfirm();
		hits.swung(1, 1_000, HitConfirm.CRIT);
		hits.swung(2, 1_100, HitConfirm.CRIT);
		assertEquals(0, hits.landed(1, 1_150));
		hits.swung(2, 1_200, HitConfirm.CRIT);
		assertEquals(HitConfirm.CRIT, hits.landed(2, 1_250));
		hits.swung(3, 1_300, 0);
		assertEquals(0, hits.landed(3, 1_310), "nothing asked for");
		hits.swung(-5, 1_400, HitConfirm.SHARPNESS);
		assertEquals(HitConfirm.SHARPNESS, hits.landed(-5, 1_401), "a server's own negative entity id");
		hits.swung(4, 1_500, BOTH);
		hits.reset();
		assertEquals(0, hits.landed(4, 1_510), "a world change forgets it");
	}
}
