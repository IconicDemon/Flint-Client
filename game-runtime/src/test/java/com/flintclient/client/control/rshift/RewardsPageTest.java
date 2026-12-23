package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.feature.DailyRewards;
import com.flintclient.client.control.store.RewardsClient;
import java.util.List;
import org.junit.jupiter.api.Test;

class RewardsPageTest {
	@Test
	void everyRefusalHasAShorterLineForTheButton() {
		for (String code : new String[] {"ip_daily_limit", "daily_cap_reached", "disabled", "store_account_required", "something_new"}) {
			String full = RewardsPage.refusalText(code);
			String brief = RewardsPage.refusalShort(code);
			assertFalse(brief.isBlank(), code);
			assertTrue(brief.length() < full.length(), code + ": the short line is shorter");
		}
	}

	@Test
	void theStreakAndTheBestReadAsDaysInSentenceCase() {
		assertEquals("Start your streak", RewardsPage.streakHeadline(0));
		assertEquals("1-day streak", RewardsPage.streakHeadline(1));
		assertEquals("12-day streak", RewardsPage.streakHeadline(12));
		assertEquals("Best 9 days", RewardsPage.bestText(9));
		assertEquals("Best 1 day", RewardsPage.bestText(1));
		assertEquals("Best 0 days", RewardsPage.bestText(-1));
	}

	@Test
	void theDaysAreNamedTodayTomorrowOrByNumber() {
		assertEquals("Today", RewardsPage.dayLabel(3, 3, true));
		assertEquals("Tomorrow", RewardsPage.dayLabel(3, 3, false));
		assertEquals("Day 4", RewardsPage.dayLabel(4, 3, true));
		assertEquals("Day 1", RewardsPage.dayLabel(1, 3, false));
		assertEquals("Day 2", RewardsPage.dayLabel(9, 10, true), "day 9 is the second day of the second week");
	}

	@Test
	void theWeekRunsOneToSevenThenStartsAgain() {
		assertEquals(1, RewardsPage.weekDay(1));
		assertEquals(7, RewardsPage.weekDay(7));
		assertEquals(1, RewardsPage.weekDay(8), "day 8 starts a new week");
		assertEquals(7, RewardsPage.weekDay(14));
	}

	@Test
	void theFooterAndTheButtonSayItInWords() {
		assertEquals("Claim 15 Merits", RewardsPage.claimLabel(15));
		assertEquals("Merit", RewardsPage.merits(1));
		assertEquals("Merits", RewardsPage.merits(1250));
		assertEquals("Next reward in 21 hr 14 min", RewardsPage.waitText(((21 * 60 + 14) * 60 + 8) * 1000L));
		assertEquals("Next reward in 3 hr", RewardsPage.waitText(3 * 3600_000L + 30_000));
		assertEquals("Next reward in 45 min", RewardsPage.waitText(45 * 60_000L + 59_000));
		assertEquals("Next reward in 1 min", RewardsPage.waitText(20_000));
		assertEquals("New rewards every day at 4:00 PM.", RewardsPage.resetsText("4:00 PM"));
	}

	@Test
	void aStreakIsLostOnlyWhenOneWasThereAndTodayWaits() {
		assertTrue(RewardsPage.streakLost(0, 7, true));
		assertFalse(RewardsPage.streakLost(0, 0, true), "never had one: a first streak, not a lost one");
		assertFalse(RewardsPage.streakLost(2, 7, true));
		assertFalse(RewardsPage.streakLost(0, 7, false));
	}

	@Test
	void todaysClaimIsTheSessionsOrTheStreakDaysReward() {
		RewardsClient.Rewards data = new RewardsClient.Rewards(120, 2, 7, false, 3, 10, -1, -1, 0, 50,
			List.of(new RewardsClient.Day(1, 5), new RewardsClient.Day(2, 5), new RewardsClient.Day(3, 10)), 0, 0);
		assertEquals(5, RewardsPage.claimedToday(data, 0));
		assertEquals(25, RewardsPage.claimedToday(data, 25));
	}

	@Test
	void retryIsOfferedWhereAskingAgainCanHelp() {
		assertTrue(RewardsPage.retryable(DailyRewards.State.OFFLINE));
		assertTrue(RewardsPage.retryable(DailyRewards.State.PAUSED));
		assertTrue(RewardsPage.retryable(DailyRewards.State.STORE_ACCOUNT));
		assertFalse(RewardsPage.retryable(DailyRewards.State.NO_ACCOUNT));
		assertFalse(RewardsPage.retryable(DailyRewards.State.UNAVAILABLE));
	}
}
