package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class SkyClockTest {
	private static final LocalTime TWO_PM = LocalTime.of(14, 30);

	@Test
	void eachTimeSource() {
		assertEquals(6000, SkyClock.timeOfDay(SkyClock.FIXED, 12, TWO_PM, 10, 0), "noon is tick 6000");
		assertEquals(18000, SkyClock.timeOfDay(SkyClock.FIXED, 0, TWO_PM, 10, 0), "midnight");
		assertEquals(8500, SkyClock.timeOfDay(SkyClock.REAL, 12, TWO_PM, 10, 0), "14:30 real-world");
		assertEquals(20, SkyClock.timeOfDay(SkyClock.RUNNING, 12, TWO_PM, 1, 1000), "one second at 1x: 20 ticks");
		assertEquals(200, SkyClock.timeOfDay(SkyClock.RUNNING, 12, TWO_PM, 10, 1000), "at 10x: 200 ticks");
		assertEquals(Math.floorMod(Math.round(3_600_000 / 50.0 * 100 % SkyClock.DAY), SkyClock.DAY),
			SkyClock.timeOfDay(SkyClock.RUNNING, 12, TWO_PM, 100, 3_600_000), "wraps round the day");
	}

	@Test
	void theWorldsDayOrAChosenMoon() {
		assertEquals(5 * 24000 + 6000, SkyClock.ticks(5 * 24000 + 100, 6000, 0), "the world's day keeps its moon");
		assertEquals(6000, SkyClock.ticks(5 * 24000 + 100, 6000, 1), "full moon: day 0");
		assertEquals(4 * 24000 + 18000, SkyClock.ticks(100, 18000, 5), "new moon: day 4");
		assertEquals(7 * 24000 + 1, SkyClock.ticks(100, 24001, 8), "a time past the day wraps; waxing gibbous: day 7");
	}

	@Test
	void heldKeysMoveTheClockByTime() {
		SkyClock clock = new SkyClock();
		clock.keys(true, false, 1_000_000_000L);
		assertEquals(0, clock.offset(), "the first look only starts the clock");
		clock.keys(true, false, 1_050_000_000L);
		assertEquals(200, clock.offset(), "50 ms forward at 4000 ticks a second");
		clock.keys(false, true, 1_100_000_000L);
		assertEquals(0, clock.offset(), "and 50 ms back");
		clock.keys(true, true, 1_150_000_000L);
		assertEquals(0, clock.offset(), "both keys: nothing");
		clock.keys(true, false, 9_000_000_000L);
		assertEquals(400, clock.offset(), "a long pause counts as a tenth of a second at most");
	}

	@Test
	void theRealSkysMoon() {
		long newMoon = 947182440000L;
		long day = 86_400_000L;
		assertEquals(4, SkyClock.realMoonPhase(newMoon), "a known new moon");
		assertEquals(0, SkyClock.realMoonPhase(newMoon + Math.round(14.765 * day)), "half a month later: full");
		assertEquals(6, SkyClock.realMoonPhase(newMoon + Math.round(7.38 * day)), "a quarter on: first quarter");
		assertEquals(2, SkyClock.realMoonPhase(newMoon + Math.round(22.15 * day)), "three quarters: last quarter");
		// 2024-04-08 18:21 UTC was a new moon (the total solar eclipse); 2024-04-23 23:49 UTC a full moon.
		assertEquals(4, SkyClock.realMoonPhase(1712600460000L));
		assertEquals(0, SkyClock.realMoonPhase(1713916140000L));
		assertEquals(0 * 24000 + 18000, SkyClock.ticks(5 * 24000, 18000, SkyClock.REAL_MOON, 1713916140000L), "full: day 0");
	}
}
