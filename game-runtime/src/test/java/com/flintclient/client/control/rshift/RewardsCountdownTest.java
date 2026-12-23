package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.flintclient.client.control.feature.DailyRewards;
import com.flintclient.client.control.store.RewardDay;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * The Daily Rewards countdown on fixed clocks around 4:00 PM Pacific (the Store's reset, all year): the wait and "New rewards
 * every day at 4:00 PM" always point at the same instant, and two claims either side of 4 PM on one local date stay two reward
 * days (the Dec 13 double entry).
 */
class RewardsCountdownTest {
	private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");

	private static long pacific(int month, int day, int hour, int minute) {
		return ZonedDateTime.of(2026, month, day, hour, minute, 0, 0, PACIFIC).toInstant().toEpochMilli();
	}

	private static String waitAfterClaim(long claimedAt, long now) {
		return RewardsPage.waitText(DailyRewards.demoNextClaimAt(claimedAt) - now);
	}

	@Test
	void theWaitRunsToTheNext4pmPacific() {
		long at642 = pacific(12, 20, 18, 42);
		assertEquals("Next reward in 21 hr 18 min", waitAfterClaim(at642, at642), "the review's 6:42 PM case (it said 19 hr 59 min)");
		assertEquals("4:00 PM", RewardDay.resetTime(at642, PACIFIC, Locale.US), "and the footer names that same instant");
		long at359 = pacific(12, 13, 15, 59);
		assertEquals("Next reward in 1 min", waitAfterClaim(at359, at359), "a claim at 3:59 PM: the new day opens at 4");
		long at401 = pacific(12, 13, 16, 1);
		assertEquals("Next reward in 23 hr 59 min", waitAfterClaim(at401, at401), "a claim at 4:01 PM: tomorrow's 4 PM");
		assertEquals("Next reward in 3 hr 20 min", waitAfterClaim(pacific(12, 20, 12, 40), pacific(12, 20, 12, 40)));
	}

	@Test
	void theWaitKeepsCountingDownToTheSameInstant() {
		long claimed = pacific(12, 20, 18, 42);
		assertEquals("Next reward in 20 hr 18 min", waitAfterClaim(claimed, pacific(12, 20, 19, 42)));
		assertEquals("Next reward in 1 min", waitAfterClaim(claimed, pacific(12, 21, 15, 59)));
	}

	@Test
	void claimsEitherSideOf4pmOnOneLocalDateAreTwoRewardDays() {
		long before = pacific(12, 13, 15, 59);
		long after = pacific(12, 13, 16, 1);
		assertNotEquals(RewardDay.at(before), RewardDay.at(after), "Dec 13 3:59 PM and 4:01 PM: two reward days, never one date twice");
		assertEquals(RewardDay.nextReset(before), RewardDay.start(RewardDay.at(after)));
		assertEquals(DailyRewards.demoNextClaimAt(after), RewardDay.nextReset(after), "the demo follows the Store's reset, not a fixed wait");
	}

	@Test
	void summerTimeKeepsTheResetAt4pm() {
		long july = pacific(7, 1, 18, 0);
		assertEquals("4:00 PM", RewardDay.resetTime(july, PACIFIC, Locale.US), "4 PM to 4 PM Pacific all year, as the launcher");
		assertEquals("Next reward in 22 hr", waitAfterClaim(july, july), "a 6 PM claim: tomorrow's 4 PM PDT");
	}
}
