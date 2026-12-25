package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.store.FlintServices;
import com.flintclient.client.control.store.PresenceClient;
import com.flintclient.client.control.store.ProfileShareClient;
import com.flintclient.client.control.store.RewardsClient;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DailyRewardsTest {
	private static final FlintServices SERVICES = new FlintServices("https://example.supabase.co", "sb_publishable_test");
	private static final String TOKEN = "c".repeat(64);
	private static final long HOUR = 3_600_000L;
	private final FlintPresence.Account account = new FlintPresence.Account(UUID.randomUUID(), "Steve", "token");
	private final List<String> calls = new ArrayList<>();
	/** The server's clock, which runs ahead of this computer's by {@link #skew}. */
	private long skew = 7 * 60_000L;
	private long lastClaim = -1;
	private long balance = 100;
	private int day;
	private String claimError;
	/** Added to every status: the server's {@code "enabled"} and {@code "unavailable"} (none, as an older server). */
	private String unavailable = "";
	private long localNow = 1_800_000_000_000L;

	/** While true, status answers wait in {@link #pending} until run (a slow network). */
	private boolean holdStatus;
	/** While true, claim answers wait in {@link #pending} too. */
	private boolean holdClaim;
	/** While true, a claim gets no answer (the connection drops). */
	private boolean claimOffline;
	/** Claims answered "expired" before the real answer. */
	private int expiredClaims;
	private final List<Runnable> pending = new ArrayList<>();
	private final ProfileShareClient.Transport transport = (URI uri, Map<String, String> headers, String body) -> {
		String path = uri.getPath();
		String name = path.substring(path.lastIndexOf('/') + 1);
		calls.add(name);
		if (name.equals("merit_daily_claim") && claimOffline) {
			return CompletableFuture.failedFuture(new java.io.IOException("connection reset"));
		}
		if (name.equals("merit_daily_claim") && expiredClaims > 0) {
			expiredClaims--;
			return CompletableFuture.completedFuture(new ProfileShareClient.Reply(200, "{\"ok\":false,\"error\":\"expired\"}"));
		}
		String answer = switch (name) {
			case "join" -> "";
			case "flint_signin_challenge" -> "{\"ok\":true,\"challenge\":\"6f1c2e0a-8f4b-4d55-9a7e-2b3c4d5e6f70\",\"server_id\":\"0123456789abcdef0123456789abcdef01234567\"}";
			case "flint_presence_announce_v2" -> "{\"ok\":true,\"token\":\"" + TOKEN + "\",\"tag\":\"default\"}";
			case "merit_daily_status" -> view(false);
			case "merit_daily_claim" -> claimError != null ? "{\"ok\":false,\"error\":\"" + claimError + "\"}" : claim();
			default -> "{\"ok\":true}";
		};
		if (holdStatus && name.equals("merit_daily_status") || holdClaim && name.equals("merit_daily_claim")) {
			CompletableFuture<ProfileShareClient.Reply> later = new CompletableFuture<>();
			String held = answer;
			pending.add(() -> later.complete(new ProfileShareClient.Reply(200, held)));
			return later;
		}
		return CompletableFuture.completedFuture(new ProfileShareClient.Reply(name.equals("join") ? 204 : 200, answer));
	};
	private final PresenceClient presenceClient = new PresenceClient(SERVICES, transport);
	private final FlintPresence presence = new FlintPresence(presenceClient, 0, now -> true);
	private final DailyRewards rewards = new DailyRewards(new RewardsClient(presenceClient), presence);

	@AfterEach
	void forget() {
		FlintPlayers.setOwn(FlintPlayers.Tag.DEFAULT);
	}

	private long serverNow() {
		return localNow + skew;
	}

	private String claim() {
		if (lastClaim >= 0 && serverNow() < lastClaim + 24 * HOUR) {
			return view(false).replace("\"ok\":true", "\"ok\":false,\"error\":\"already_claimed\"");
		}
		day = lastClaim >= 0 && serverNow() < lastClaim + 48 * HOUR ? day + 1 : 1;
		lastClaim = serverNow();
		int reward = day <= 2 ? 5 : Math.min(60, 5 * (day - 1));
		balance += reward;
		return view(true);
	}

	private String view(boolean claimed) {
		boolean open = unavailable.isEmpty() || unavailable.endsWith("null");
		boolean can = open && (lastClaim < 0 || serverNow() >= lastClaim + 24 * HOUR);
		int next = lastClaim >= 0 && serverNow() < lastClaim + 48 * HOUR ? day + 1 : 1;
		String claimedPart = claimed ? ",\"claimed\":{\"day\":" + day + ",\"reward\":" + (day <= 2 ? 5 : Math.min(60, 5 * (day - 1))) + "}" : "";
		return "{\"ok\":true,\"balance\":" + balance + ",\"streak\":" + (lastClaim >= 0 ? day : 0) + ",\"best\":" + day + ",\"can_claim\":" + can
			+ ",\"next_day\":" + next + ",\"next_reward\":5" + (can || !open ? "" : ",\"next_claim_at\":\"" + Instant.ofEpochMilli(lastClaim + 24 * HOUR) + "\"")
			+ ",\"server_time\":\"" + Instant.ofEpochMilli(serverNow()) + "\",\"max_reward\":60,\"track\":[{\"day\":1,\"reward\":5},{\"day\":2,\"reward\":5}]"
			+ claimedPart + unavailable + "}";
	}

	/** One second of the game: presence, then the rewards, twice so answers are taken. */
	private void second() {
		second(account);
	}

	private void second(FlintPresence.Account as) {
		localNow += 1000;
		for (int i = 0; i < 2; i++) {
			presence.tick(localNow * 1_000_000L, as, true, false, List.of());
			rewards.update(localNow);
		}
	}

	@Test
	void anAnswerForTheAccountBeforeASwitchIsNeverShownAsTheNewOnes() {
		second();
		second();
		assertEquals(100, rewards.rewards().balance());
		// The rewards are read again on a slow network; the game switches accounts before the answer comes.
		holdStatus = true;
		localNow += DailyRewards.REFRESH_MILLIS;
		second();
		assertEquals(1, pending.size(), "the first account's rewards are being read");
		FlintPresence.Account other = new FlintPresence.Account(UUID.randomUUID(), "Alex", "token");
		balance = 999;
		second(other);
		pending.remove(0).run();
		second(other);
		assertNull(rewards.rewards(), "the first account's answer isn't the new account's");
		while (!pending.isEmpty()) {
			pending.remove(0).run();
		}
		second(other);
		second(other);
		assertEquals(999, rewards.rewards().balance(), "the new account's own rewards");
	}

	@Test
	void switchedOffOrWithoutAStoreSignInTheRewardsSaySoInsteadOfACountdown() {
		unavailable = ",\"enabled\":false,\"unavailable\":\"disabled\"";
		second();
		second();
		assertEquals(DailyRewards.State.PAUSED, rewards.state());
		assertNull(rewards.rewards());
		assertFalse(rewards.claimable(localNow));
		assertEquals(0, rewards.untilNext(localNow));
		rewards.claim(localNow);
		second();
		assertFalse(calls.contains("merit_daily_claim"), "nothing to claim");

		unavailable = ",\"enabled\":true,\"unavailable\":\"store_account_required\"";
		localNow += DailyRewards.REFRESH_MILLIS;
		second();
		assertEquals(DailyRewards.State.STORE_ACCOUNT, rewards.state(), "read again by itself");

		unavailable = ",\"enabled\":true,\"unavailable\":null";
		localNow += DailyRewards.REFRESH_MILLIS;
		second();
		assertEquals(DailyRewards.State.READY, rewards.state(), "switched on: collectable");
		assertTrue(rewards.claimable(localNow));
	}

	@Test
	void readsTheRewardsOnceTheAccountIsProven() {
		assertEquals(DailyRewards.State.LOADING, rewards.state());
		second();
		second();
		assertEquals(DailyRewards.State.READY, rewards.state());
		assertEquals(100, rewards.rewards().balance());
		assertTrue(rewards.claimable(localNow));
	}

	@Test
	void aClaimCountsOnceAndWaitsForTheServersDay() {
		second();
		second();
		rewards.claim(localNow);
		rewards.claim(localNow);
		second();
		assertEquals(1, rewards.claims(), "one claim, however many clicks");
		assertEquals(5, rewards.claimedReward());
		assertEquals(100, rewards.balanceBefore());
		assertEquals(105, rewards.rewards().balance());
		assertFalse(rewards.claimable(localNow));
		assertEquals(24 * HOUR - 1000, rewards.untilNext(localNow), 1500);
		// The computer's clock is 7 minutes behind the server's: the reward comes 24 hours after the claim by the server's
		// clock (read through the measured difference), not 7 minutes late.
		localNow += 24 * HOUR - 2000;
		assertFalse(rewards.claimable(localNow));
		localNow += 4000;
		assertTrue(rewards.claimable(localNow));
	}

	@Test
	void anExpiredProofIsRenewedAndReadAgain() {
		second();
		second();
		calls.clear();
		claimError = "expired";
		rewards.claim(localNow);
		second();
		second();
		assertTrue(calls.containsAll(List.of("merit_daily_claim", "flint_signin_challenge", "join", "flint_presence_announce_v2")), calls.toString());
		assertEquals(2, calls.stream().filter("merit_daily_claim"::equals).count(), "sent once more after the renewal, not again and again");
		assertEquals(100, rewards.rewards().balance(), "nothing was claimed: the Merits shown at the click go back");
		assertEquals(1, rewards.claimFailures());
	}

	@Test
	void aClickShowsTheClaimAtOnceWhileTheRequestTravels() {
		second();
		second();
		holdClaim = true;
		rewards.claim(localNow);
		rewards.update(localNow);
		// No answer yet: the claim is already shown (no spinner to wait on), and a second click sends nothing more.
		assertEquals(1, rewards.claims());
		assertEquals(105, rewards.rewards().balance());
		assertFalse(rewards.claimable(localNow));
		assertFalse(rewards.claiming(), "nothing waits on the network");
		assertEquals(100, rewards.shownBalance(localNow), "the count up starts from the old total");
		assertEquals(105, rewards.shownBalance(localNow + DailyRewards.COUNT_DELAY_MILLIS + DailyRewards.COUNT_MILLIS));
		rewards.claim(localNow);
		assertEquals(1, calls.stream().filter("merit_daily_claim"::equals).count());
		// A status read while the claim travels never brings Claim back.
		localNow += DailyRewards.REFRESH_MILLIS;
		second();
		assertFalse(rewards.claimable(localNow));
		holdClaim = false;
		while (!pending.isEmpty()) {
			pending.remove(0).run();
		}
		second();
		assertEquals(1, rewards.claims(), "the server's answer doesn't play the moment twice");
		assertEquals(105, rewards.rewards().balance());
		assertEquals(0, rewards.claimFailures());
		assertEquals(24 * HOUR, rewards.untilNext(localNow) + (localNow - (lastClaim - skew)), 1500);
	}

	@Test
	void aClaimWithoutAnAnswerGoesBackAndSaysSo() {
		second();
		second();
		claimOffline = true;
		rewards.claim(localNow);
		assertEquals(105, rewards.rewards().balance());
		second();
		assertEquals(100, rewards.rewards().balance(), "back to the server's total");
		assertEquals(1, rewards.claimFailures());
		assertEquals(DailyRewards.NO_ANSWER, rewards.refusal(localNow));
		assertFalse(rewards.claimable(localNow), "a moment to read why");
		localNow += DailyRewards.NO_ANSWER_MILLIS + 100;
		claimOffline = false;
		assertTrue(rewards.claimable(localNow), "then Claim is back");
		rewards.claim(localNow);
		second();
		assertEquals(105, rewards.rewards().balance());
		assertEquals(1, rewards.claimFailures());
	}

	@Test
	void aClickWhileTheProofIsRenewedIsKeptAndSentWhenItIsBack() {
		second();
		second();
		calls.clear();
		presence.tokenExpired();
		assertTrue(rewards.claimable(localNow), "the rewards are still shown while the proof is renewed");
		rewards.claim(localNow);
		assertEquals(105, rewards.rewards().balance(), "shown at once");
		assertFalse(calls.contains("merit_daily_claim"), "no token yet: kept, not dropped");
		second();
		second();
		assertEquals(1, calls.stream().filter("merit_daily_claim"::equals).count(), calls.toString());
		assertEquals(105, rewards.rewards().balance());
		assertEquals(1, rewards.claims());
		assertEquals(0, rewards.claimFailures());
	}

	@Test
	void anExpiredClaimIsSentOnceMoreAfterTheRenewalAndCounts() {
		second();
		second();
		expiredClaims = 1;
		rewards.claim(localNow);
		second();
		second();
		second();
		assertEquals(2, calls.stream().filter("merit_daily_claim"::equals).count(), calls.toString());
		assertEquals(105, rewards.rewards().balance());
		assertEquals(0, rewards.claimFailures());
	}

	@Test
	void aClaimKeptForAProofThatNeverComesIsGivenUp() {
		second();
		second();
		presence.tokenExpired();
		rewards.claim(localNow);
		localNow += DailyRewards.CLAIM_WAIT_MILLIS + 1;
		rewards.update(localNow);
		assertEquals(100, rewards.rewards().balance());
		assertEquals(1, rewards.claimFailures());
		assertEquals(DailyRewards.NO_ANSWER, rewards.refusal(localNow));
	}

	@Test
	void thePredictionAddsTodaysMeritsAndOpensTheNextDayAtTheReset() {
		List<RewardsClient.Day> week = List.of(new RewardsClient.Day(1, 5), new RewardsClient.Day(2, 5), new RewardsClient.Day(3, 10),
			new RewardsClient.Day(4, 15), new RewardsClient.Day(5, 20), new RewardsClient.Day(6, 25), new RewardsClient.Day(7, 40));
		long server = pacific(2026, 12, 23, 19, 0);
		RewardsClient.Rewards day4 = new RewardsClient.Rewards(1250, 3, 7, true, 4, 15, -1, -1, server, 40, week, 0, 0);
		RewardsClient.Rewards p = DailyRewards.predicted(day4, server);
		assertEquals(1265, p.balance());
		assertEquals(4, p.streak());
		assertFalse(p.canClaim());
		assertEquals(5, p.nextDay());
		assertEquals(20, p.nextReward());
		assertEquals(pacific(2026, 12, 24, 16, 0), p.nextClaimAt());
		assertEquals(4, p.claimedDay());
		assertEquals(15, p.claimedReward());
		// Day 7 claimed: the week starts again (day 8 gives day 1's reward).
		RewardsClient.Rewards day7 = new RewardsClient.Rewards(1330, 6, 7, true, 7, 40, -1, -1, server, 40, week, 0, 0);
		assertEquals(5, DailyRewards.predicted(day7, server).nextReward());
		assertEquals(7, DailyRewards.predicted(day7, server).best());
	}

	@Test
	void aClaimRefusedForTheNetworksDailyLimitSaysWhyAndIsntOfferedAgainUntilTheReset() {
		second();
		second();
		claimError = "ip_daily_limit";
		rewards.claim(localNow);
		second();
		assertEquals(DailyRewards.State.READY, rewards.state(), "a refusal isn't a lost connection");
		assertEquals("ip_daily_limit", rewards.refusal(localNow));
		assertFalse(rewards.claimable(localNow), "not offered again for clicking into the same refusal");
		long calls0 = calls.stream().filter("merit_daily_claim"::equals).count();
		rewards.claim(localNow);
		second();
		assertEquals(calls0, calls.stream().filter("merit_daily_claim"::equals).count(), "no second claim is sent");
		// After the server's UTC midnight it may be claimed again.
		long server = serverNow();
		localNow += (Math.floorDiv(server, 24 * HOUR) + 1) * 24 * HOUR - server + 1000;
		claimError = null;
		assertNull(rewards.refusal(localNow));
		assertTrue(rewards.claimable(localNow));
	}

	@Test
	void anUnexplainedRefusalWaitsTenMinutesNotAllDay() {
		second();
		second();
		claimError = "something_new";
		rewards.claim(localNow);
		second();
		assertEquals("something_new", rewards.refusal(localNow));
		localNow += DailyRewards.REFUSED_MILLIS + 1000;
		claimError = null;
		assertNull(rewards.refusal(localNow));
	}

	@Test
	void noServicesMeansUnavailable() {
		DailyRewards none = new DailyRewards(new RewardsClient(new PresenceClient(null, transport)), new FlintPresence(new PresenceClient(null, transport)));
		none.update(localNow);
		assertEquals(DailyRewards.State.UNAVAILABLE, none.state());
		assertNull(none.rewards());
		assertFalse(none.claimable(localNow));
	}

	@Test
	void anOfflineAccountCannotCollect() {
		// Mojang refuses the account (an offline one); Flint's services hand out the challenge as usual.
		ProfileShareClient.Transport refusing = (uri, headers, body) -> CompletableFuture.completedFuture(uri.getPath().endsWith("flint_signin_challenge")
			? new ProfileShareClient.Reply(200, "{\"ok\":true,\"challenge\":\"6f1c2e0a-8f4b-4d55-9a7e-2b3c4d5e6f70\",\"server_id\":\"0123456789abcdef0123456789abcdef01234567\"}")
			: new ProfileShareClient.Reply(403, ""));
		PresenceClient client = new PresenceClient(SERVICES, refusing);
		FlintPresence p = new FlintPresence(client, 0, now -> true);
		DailyRewards r = new DailyRewards(new RewardsClient(client), p);
		p.tick(0, account, true, false, List.of());
		p.tick(1, account, true, false, List.of());
		assertEquals(DailyRewards.State.NO_ACCOUNT, r.state());
	}

	private static long pacific(int year, int month, int day, int hour, int minute) {
		return java.time.ZonedDateTime.of(year, month, day, hour, minute, 0, 0, java.time.ZoneId.of("America/Los_Angeles")).toInstant().toEpochMilli();
	}

	@Test
	void aRefusalForTheDayHoldsUntilTheNext4pmPacificInSummerAndWinter() {
		// July (PDT): a 3 PM refusal clears at 4:00 PM PDT, not at 00:00 UTC (5 PM).
		assertEquals(pacific(2027, 7, 6, 16, 0), DailyRewards.refusedUntil("ip_daily_limit", null, pacific(2027, 7, 6, 15, 0)));
		assertEquals(pacific(2027, 7, 6, 16, 0), DailyRewards.refusedUntil("daily_cap_reached", null, pacific(2027, 7, 6, 15, 0)));
		// December (PST): the same, 4:00 PM PST.
		assertEquals(pacific(2026, 12, 21, 16, 0), DailyRewards.refusedUntil("ip_daily_limit", null, pacific(2026, 12, 21, 15, 0)));
		// After 4 PM it is the next reward day already: its end, tomorrow at 4 PM.
		assertEquals(pacific(2026, 12, 22, 16, 0), DailyRewards.refusedUntil("ip_daily_limit", null, pacific(2026, 12, 21, 17, 0)));
		// The server's reward_date wins over a clock a minute slow.
		assertEquals(pacific(2026, 12, 22, 16, 0),
			DailyRewards.refusedUntil("ip_daily_limit", java.time.LocalDate.of(2026, 12, 22), pacific(2026, 12, 21, 15, 59)));
		// Any other refusal: a short hold.
		assertEquals(pacific(2027, 7, 6, 15, 0) + DailyRewards.REFUSED_MILLIS, DailyRewards.refusedUntil("disabled", null, pacific(2027, 7, 6, 15, 0)));
	}

	@Test
	void aStatusAskedBeforeAClaimNeverBringsClaimBack() {
		second();
		second();
		// The rewards are read again on a slow network, and the player claims while that answer is on its way.
		holdStatus = true;
		localNow += DailyRewards.REFRESH_MILLIS;
		second();
		assertEquals(1, pending.size());
		holdStatus = false;
		rewards.claim(localNow);
		second();
		assertEquals(1, rewards.claims());
		assertFalse(rewards.claimable(localNow));
		pending.remove(0).run();
		second();
		second();
		assertFalse(rewards.claimable(localNow), "the older answer (reward waiting) is dropped");
		assertEquals(105, rewards.rewards().balance());
		assertEquals(0, rewards.claimFailures());
	}

	@Test
	void aLaggingServerStillOfferingTodaysClaimedRewardIsIgnoredUntilTheNextDay() {
		second();
		second();
		rewards.claim(localNow);
		second();
		assertEquals(1, rewards.claims());
		// The next read comes from a server that hasn't seen the claim yet: it still offers today's reward.
		long claimed = lastClaim;
		lastClaim = -1;
		localNow += DailyRewards.REFRESH_MILLIS;
		second();
		second();
		assertFalse(rewards.claimable(localNow), "the claimed reward day stays claimed");
		lastClaim = claimed;
	}
}
