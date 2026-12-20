package com.flintclient.client.control.feature.fight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Fight Review's numbers, worked out from the same events the game sends the shared log. */
class FightLogTest {
	private static final int FOE = 7;

	/** {@code hits} hits on FOE, one every 550 ms from {@code t0}; with {@code wtap} you let go of sprint and sprint again before each follow-up. */
	private static long hits(FightLog log, long t0, int hits, boolean wtap) {
		long t = t0;
		for (int i = 0; i < hits; i++) {
			if (wtap && i > 0) {
				log.frame(t - 300, false);
			}
			log.frame(t - 150, true);
			log.swing(FOE, t);
			log.landed(FOE, true, t + 50);
			t += 550;
		}
		return t;
	}

	private static FightReport end(FightLog log, long lastHit) {
		log.frame(lastHit + FightLog.END_MS, false);
		FightReport r = log.latest();
		assertNotNull(r, "the fight was reviewed");
		return r;
	}

	@Test
	void wTapsCountAsSprintResetsAndSayHowSoon() {
		FightLog log = new FightLog();
		long t = hits(log, 10_000, 8, true);
		FightReport r = end(log, t - 500);
		assertEquals(8, r.landed);
		assertEquals(0, r.taken);
		assertEquals(7, r.followUps);
		assertEquals(7, r.sprintResets);
		assertEquals(400, r.resetMs, "sprinting again 400 ms after the previous hit's swing");
		assertEquals(8, r.bestCombo);
		assertEquals(550, r.rhythmMs);
		assertEquals(FightReport.YOURS, r.firstHit);
		assertEquals("Strong sprint resets", r.tip()[0]);
	}

	@Test
	void swingsAtTheFallenOpponentDontHideTheReview() {
		FightLog log = new FightLog();
		long t = hits(log, 10_000, 4, true);
		log.killed(FOE, t - 450);
		log.frame(t - 450 + FightLog.KILL_END_MS, false);
		FightReport r = log.latest();
		assertNotNull(r, "the kill ended the fight");
		assertTrue(r.won);
		// Clicking on at the falling body: a swing starts a fight, but with no hit either way it isn't one the card gives way to.
		log.swing(FOE, t + 1000);
		log.swing(FOE, t + 1300);
		assertTrue(log.active());
		assertFalse(log.engaged());
		// A hit is a new fight under way: the card steps aside.
		log.hurt(t + 1500);
		assertTrue(log.engaged());
	}

	@Test
	void holdingSprintIsNotAReset() {
		// The game drops your sprint as a sprint hit lands and picks it up again on its own while the key is held; the server never
		// hears you stopped, so the next hit has no sprint knockback. Frames never see the sprint off: no reset.
		FightLog log = new FightLog();
		long t = hits(log, 10_000, 8, false);
		FightReport r = end(log, t - 500);
		assertEquals(7, r.followUps);
		assertEquals(0, r.sprintResets);
		assertEquals(-1, r.resetMs);
		assertEquals("Reset your sprint after each hit", r.tip()[0]);
		assertEquals("0 of 7 follow-up hits had sprint knockback", r.tip()[1]);
	}

	@Test
	void combosBreakWhenYouAreHit() {
		FightLog log = new FightLog();
		long t = hits(log, 10_000, 3, true);
		log.hurt(t);
		log.hurt(t + 500);
		t = hits(log, t + 1000, 4, true);
		FightReport r = end(log, t - 500);
		assertEquals(7, r.landed);
		assertEquals(2, r.taken);
		assertEquals(4, r.bestCombo);
		assertEquals(2, r.theirBestCombo);
		assertEquals(9, r.marks.length);
		assertEquals(FightReport.THEIRS, r.markKinds[3]);
		assertTrue(r.marks[0] >= 0 && r.marks[8] <= 1);
	}

	@Test
	void theirLongCombosComeFirstInTheTipWhenYourResetsAreFine() {
		FightLog log = new FightLog();
		long t = 10_000;
		log.swing(FOE, t);
		log.landed(FOE, true, t + 50);
		for (int i = 0; i < 5; i++) {
			log.hurt(t + 600 + i * 520L);
		}
		log.swing(FOE, t + 4000);
		log.landed(FOE, true, t + 4050);
		FightReport r = end(log, t + 4050);
		assertEquals(5, r.theirBestCombo);
		assertEquals("Break their combos", r.tip()[0]);
	}

	@Test
	void aKillEndsTheFightAtOnceAsAWin() {
		FightLog log = new FightLog();
		long t = hits(log, 10_000, 4, true);
		log.killed(FOE, t);
		log.frame(t + FightLog.KILL_END_MS - 1, false);
		assertTrue(log.active(), "not yet");
		log.frame(t + FightLog.KILL_END_MS, false);
		assertFalse(log.active());
		assertTrue(log.latest().won);
	}

	@Test
	void someoneElsesDeathIsNoWin() {
		FightLog log = new FightLog();
		long t = hits(log, 10_000, 4, true);
		log.killed(99, t);
		assertFalse(end(log, t - 500).won);
	}

	@Test
	void tooSmallAFightIsNotReviewed() {
		FightLog log = new FightLog();
		long t = hits(log, 10_000, 2, true);
		log.frame(t + FightLog.END_MS, false);
		assertNull(log.latest());
		assertFalse(log.active());
	}

	@Test
	void leavingTheWorldEndsTheFight() {
		FightLog log = new FightLog();
		hits(log, 10_000, 5, true);
		log.worldChanged(13_000);
		assertFalse(log.active());
		assertEquals(5, log.latest().landed);
		assertEquals(13_000, log.latestAt());
	}

	@Test
	void clicksDuringTheFightGiveItsPaceAndSteadiness() {
		FightLog log = new FightLog();
		// Clicks well before the fight don't count; then every 100 ms through it.
		for (long c = 2_000; c < 3_000; c += 100) {
			log.click(c);
		}
		for (long c = 9_800; c <= 12_000; c += 100) {
			log.click(c);
		}
		long t = hits(log, 10_000, 4, true);
		FightReport r = end(log, t - 500);
		assertEquals(10.0F, r.cps, 0.01F);
		assertEquals(0.0F, r.cpsSpread, 0.01F);
		assertTrue(r.clicks >= 20 && r.clicks <= 23, "clicks " + r.clicks);
	}

	@Test
	void theOpponentIsWhoYouHitMost() {
		FightLog log = new FightLog();
		long t = 10_000;
		log.swing(3, t);
		log.landed(3, false, t + 50);
		hits(log, t + 600, 4, true);
		log.sawName(FOE, "Steve");
		FightReport r = end(log, t + 600 + 3 * 550 + 50);
		assertEquals(FOE, r.opponent);
		assertEquals(4, r.landed);
		assertTrue(r.opponentPlayer);
		assertEquals("vs Steve", r.headline());
	}

	@Test
	void theSampleReadsWell() {
		FightReport s = FightReport.sample();
		assertEquals("Won vs Steve", s.headline());
		assertEquals(s.marks.length, s.markKinds.length);
		assertEquals(2, s.tip().length);
	}
}
