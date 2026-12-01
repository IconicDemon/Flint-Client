package com.flintclient.legacy.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Time Changer on 1.8.9: only the time of day the sky reads moves; the day is kept. */
class TimeChanger189Test {
	@Test
	void timeChangerMovesOnlyTheTimeOfDayAndKeepsTheDay() {
		// Hour 12 is noon (6000), hour 0 midnight (18000), hour 6 the day's start.
		assertEquals(6000, TimeChanger.skyTicks(1000, 12, 0));
		assertEquals(18000, TimeChanger.skyTicks(1000, 0, 0));
		assertEquals(0, TimeChanger.skyTicks(23999, 6, 0));
		// Day 3 (the moon phase) is kept.
		assertEquals(3 * 24000 + 12000, TimeChanger.skyTicks(3 * 24000 + 500, 18, 0));
		// Minutes for the real-world clock: 6:30 is 500 ticks in.
		assertEquals(500, TimeChanger.skyTicks(0, 6, 30));
	}
}
