package com.flintclient.client.control.hud.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FpsHistoryTest {
	private static final long START = 10_000_000_000L;

	@BeforeEach
	@AfterEach
	void clear() {
		FpsHistory.clear();
	}

	/** Frames every {@code frameNanos} from {@code from} for {@code span}; returns the time after the last. */
	private static long run(long from, long span, long frameNanos) {
		long t = from;
		for (; t <= from + span; t += frameNanos) {
			FpsHistory.hudFrame(t);
		}
		return t;
	}

	@Test
	void oneReadingEveryQuarterSecondAtTheRealRate() {
		run(START, 1_000_000_000L, 10_000_000L);
		assertEquals(4, FpsHistory.count());
		for (int i = 0; i < FpsHistory.count(); i++) {
			assertEquals(100, FpsHistory.at(i), 1);
		}
	}

	@Test
	void keepsTheLastTwentySecondsOldestFirst() {
		long t = run(START, 10_000_000_000L, 10_000_000L);
		run(t, 15_000_000_000L, 5_000_000L);
		assertEquals(FpsHistory.SIZE, FpsHistory.count());
		assertEquals(200, FpsHistory.latest(), 1);
		// 25 s recorded, 20 kept: the first 5 s are gone; 5 s at 100 fps remain, then 15 s at 200.
		assertEquals(100, FpsHistory.at(0), 1);
		assertEquals(200, FpsHistory.at(FpsHistory.SIZE - 1), 1);
	}

	@Test
	void aLongGapStartsAgainInsteadOfReadingALowValue() {
		long t = run(START, 500_000_000L, 10_000_000L);
		int before = FpsHistory.count();
		run(t + 3_000_000_000L, 500_000_000L, 10_000_000L);
		for (int i = 0; i < FpsHistory.count(); i++) {
			assertEquals(100, FpsHistory.at(i), 1);
		}
		assertEquals(before + 2, FpsHistory.count(), 1);
	}

	@Test
	void theMenuCountsOnlyWhileTheHudDoesNot() {
		run(START, 1_000_000_000L, 10_000_000L);
		int n = FpsHistory.count();
		// Menu frames right after HUD frames: not counted twice.
		FpsHistory.menuFrame(START + 1_010_000_000L);
		assertEquals(n, FpsHistory.count());
		// The HUD stopped (hidden): the menu's frames count.
		long t = START + 2_000_000_000L;
		for (int i = 0; i < 100; i++) {
			FpsHistory.menuFrame(t + i * 10_000_000L);
		}
		assertEquals(n + 3, FpsHistory.count(), 1);
	}
}
