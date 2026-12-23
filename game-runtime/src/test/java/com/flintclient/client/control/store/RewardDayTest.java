package com.flintclient.client.control.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Reward days as the Backend and the launcher count them: 4:00 PM to 4:00 PM Pacific all year (America/Los_Angeles, daylight
 * saving counted); the reward day of a moment is the Los Angeles date of the moment + 8 h.
 */
class RewardDayTest {
	private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
	private static final long HOUR = 3_600_000L;

	/** A Pacific wall-clock time, in epoch ms. */
	private static long pacific(int year, int month, int day, int hour, int minute) {
		return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, PACIFIC).toInstant().toEpochMilli();
	}

	@Test
	void winterA3pmAnd5pmClaimOnOneDateAreTwoRewardDays() {
		long three = pacific(2026, 12, 20, 15, 0);
		long five = pacific(2026, 12, 20, 17, 0);
		assertEquals(LocalDate.of(2026, 12, 20), RewardDay.at(three));
		assertEquals(LocalDate.of(2026, 12, 21), RewardDay.at(five));
		assertEquals(pacific(2026, 12, 20, 16, 0), RewardDay.nextReset(three));
		assertEquals(pacific(2026, 12, 21, 16, 0), RewardDay.nextReset(five));
		// The Dec 13 double entry: 3:59 PM and 4:01 PM are two reward days, never one date twice.
		assertNotEquals(RewardDay.at(pacific(2026, 12, 13, 15, 59)), RewardDay.at(pacific(2026, 12, 13, 16, 1)));
		assertEquals(24 * HOUR, RewardDay.end(LocalDate.of(2026, 12, 21)) - RewardDay.start(LocalDate.of(2026, 12, 21)));
	}

	@Test
	void summerStillTurnsOverAt4pmPacificNot5pm() {
		long three = pacific(2027, 7, 6, 15, 0);
		long half4 = pacific(2027, 7, 6, 16, 30);
		long five = pacific(2027, 7, 6, 17, 0);
		assertEquals(LocalDate.of(2027, 7, 6), RewardDay.at(three));
		assertEquals(LocalDate.of(2027, 7, 7), RewardDay.at(half4), "4:30 PM PDT is already the next reward day (a UTC day would say not yet)");
		assertEquals(LocalDate.of(2027, 7, 7), RewardDay.at(five));
		assertEquals(pacific(2027, 7, 6, 16, 0), RewardDay.nextReset(three));
		assertEquals(pacific(2027, 7, 7, 16, 0), RewardDay.nextReset(five));
		assertEquals("4:00 PM", RewardDay.resetTime(three, PACIFIC, Locale.US));
		assertEquals("7:00 PM", RewardDay.resetTime(three, ZoneId.of("America/New_York"), Locale.US));
		assertEquals("01:00", RewardDay.resetTime(three, ZoneId.of("Europe/Berlin"), Locale.GERMANY));
		assertEquals("00:00", RewardDay.resetTime(three, ZoneId.of("Europe/London"), Locale.UK));
	}

	@Test
	void theSpringChangeDayIs23HoursAndStillEndsAt4pm() {
		// Sunday Mar 14, 2027: clocks go from 2:00 to 3:00 AM.
		assertEquals(LocalDate.of(2027, 3, 13), RewardDay.at(pacific(2027, 3, 13, 15, 0)));
		assertEquals(pacific(2027, 3, 13, 16, 0), RewardDay.nextReset(pacific(2027, 3, 13, 15, 0)), "4:00 PM PST the day before");
		assertEquals(LocalDate.of(2027, 3, 14), RewardDay.at(pacific(2027, 3, 13, 17, 0)));
		assertEquals(pacific(2027, 3, 14, 16, 0), RewardDay.nextReset(pacific(2027, 3, 13, 17, 0)), "4:00 PM PDT on the day");
		assertEquals(LocalDate.of(2027, 3, 14), RewardDay.at(pacific(2027, 3, 14, 15, 0)));
		assertEquals(LocalDate.of(2027, 3, 15), RewardDay.at(pacific(2027, 3, 14, 17, 0)));
		LocalDate change = LocalDate.of(2027, 3, 14);
		assertEquals(23 * HOUR, RewardDay.end(change) - RewardDay.start(change));
		assertEquals("4:00 PM", RewardDay.resetTime(pacific(2027, 3, 14, 1, 0), PACIFIC, Locale.US));
		assertEquals("4:00 PM", RewardDay.resetTime(pacific(2027, 3, 14, 9, 0), PACIFIC, Locale.US));
	}

	@Test
	void theAutumnChangeDayIs25HoursAndStillEndsAt4pm() {
		// Sunday Nov 7, 2027: clocks go from 2:00 back to 1:00 AM.
		assertEquals(LocalDate.of(2027, 11, 6), RewardDay.at(pacific(2027, 11, 6, 15, 0)));
		assertEquals(pacific(2027, 11, 6, 16, 0), RewardDay.nextReset(pacific(2027, 11, 6, 15, 0)), "4:00 PM PDT the day before");
		assertEquals(LocalDate.of(2027, 11, 7), RewardDay.at(pacific(2027, 11, 6, 17, 0)));
		assertEquals(pacific(2027, 11, 7, 16, 0), RewardDay.nextReset(pacific(2027, 11, 6, 17, 0)), "4:00 PM PST on the day");
		assertEquals(LocalDate.of(2027, 11, 7), RewardDay.at(pacific(2027, 11, 7, 15, 0)));
		assertEquals(LocalDate.of(2027, 11, 8), RewardDay.at(pacific(2027, 11, 7, 17, 0)));
		LocalDate change = LocalDate.of(2027, 11, 7);
		assertEquals(25 * HOUR, RewardDay.end(change) - RewardDay.start(change));
		assertEquals("4:00 PM", RewardDay.resetTime(pacific(2027, 11, 7, 0, 30), PACIFIC, Locale.US));
		assertEquals("4:00 PM", RewardDay.resetTime(pacific(2027, 11, 7, 9, 0), PACIFIC, Locale.US));
	}

	@Test
	void theServersRewardDateWinsOverTheComputersClock() {
		// The computer is a minute slow: it's 3:59 PM here, the server already counts Dec 21.
		long slow = pacific(2026, 12, 20, 15, 59);
		LocalDate server = RewardDay.parse("2026-12-21");
		assertEquals(LocalDate.of(2026, 12, 21), server);
		assertEquals(pacific(2026, 12, 21, 16, 0), RewardDay.nextReset(server, slow));
		assertEquals(pacific(2026, 12, 20, 16, 0), RewardDay.nextReset(null, slow), "no reward_date: the clock's own day");
		// A reward day already over by this clock (an old answer): the clock's next reset, never a time in the past.
		assertEquals(pacific(2026, 12, 20, 16, 0), RewardDay.nextReset(LocalDate.of(2026, 12, 19), slow));
		assertEquals("4:00 PM", RewardDay.resetTime(server, slow, PACIFIC, Locale.US));
		assertNull(RewardDay.parse(null));
		assertNull(RewardDay.parse("tomorrow"));
		assertNull(RewardDay.parse("2026-13-01"));
	}

	@Test
	void theResetShowsInThePlayersOwnTime() {
		long now = pacific(2026, 12, 13, 17, 0);
		assertEquals("4:00 PM", RewardDay.resetTime(now, PACIFIC, Locale.US));
		assertEquals("7:00 PM", RewardDay.resetTime(now, ZoneId.of("America/New_York"), Locale.US));
		assertEquals("01:00", RewardDay.resetTime(now, ZoneId.of("Europe/Berlin"), Locale.GERMANY));
		assertEquals("00:00", RewardDay.resetTime(now, ZoneId.of("Europe/London"), Locale.UK));
	}

	@Test
	void twelveOrTwentyFourHoursAsTheComputerWritesTimes() {
		assertTrue(RewardDay.twelveHour(Locale.US));
		assertFalse(RewardDay.twelveHour(Locale.GERMANY));
		assertFalse(RewardDay.twelveHour(Locale.FRANCE));
	}
}
