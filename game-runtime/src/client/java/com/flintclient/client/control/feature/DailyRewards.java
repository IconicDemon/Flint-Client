package com.flintclient.client.control.feature;

import com.flintclient.client.control.store.PresenceClient;
import com.flintclient.client.control.store.RewardsClient;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Daily rewards and the Merit balance, as the main menu's card and the Daily Rewards window
 * show them: read from Flint's servers ({@link RewardsClient}) once the account is proven ({@link FlintPresence}), again
 * every {@link #REFRESH_MILLIS} while something shows them and as soon as the next reward is due; {@link #claim} claims it.
 * Times come from the server and are kept against this computer's clock (the difference is measured at each answer), so a
 * wrong clock can't bring a reward early or late.
 *
 * <p>Game thread: {@link #update} picks up answers (they arrive on request threads) and asks again when due. A claim's
 * success bumps {@link #claims}, so a view can play its moment once. Pure Java.
 *
 * <p>1.9.1 (owner: "it takes so much time to click on those buttons"): a click shows the claim at once (the Merits counting
 * up, the day checked, Claim gone) while the request travels, and the server's answer then replaces that prediction; a
 * refusal or no answer puts the rewards back as they were and says why. A click while the account's proof is being renewed
 * (it expired, or Flint's servers asked for a new one) is kept and sent the moment the proof is back, instead of being
 * dropped (it used to do nothing, so players clicked again and again); an "expired" answer to the claim renews the proof and
 * sends the claim once more by itself.
 */
public final class DailyRewards {
	static final long REFRESH_MILLIS = 5 * 60_000L;
	static final long RETRY_MILLIS = 30_000L;
	/** After a claim the balance counts up to its new total: starting this long after the answer (as the Merits arrive), over COUNT_MILLIS. */
	public static final long COUNT_DELAY_MILLIS = 250;
	public static final long COUNT_MILLIS = 600;
	/** A claim refused for a reason the server didn't say lasts all day: not offered again for this long. */
	static final long REFUSED_MILLIS = 10 * 60_000L;
	/** A claim kept while the proof is renewed is given up after this long (the rewards go back, "Couldn't reach Flint"). */
	static final long CLAIM_WAIT_MILLIS = 15_000L;
	/** A claim that got no answer: "Couldn't reach Flint" shows this long before Claim is offered again. */
	static final long NO_ANSWER_MILLIS = 4_000L;
	/** The refusal code for a claim that got no answer (the views' words for it: RewardsPage). */
	public static final String NO_ANSWER = "no_answer";
	/** Times a claim is sent at most for one click (the second after an expired proof was renewed). */
	static final int CLAIM_TRIES = 2;

	/** What can be shown. */
	public enum State {
		/** This Flint was built without Flint's servers. */
		UNAVAILABLE,
		/** Proving the account or reading the rewards. */
		LOADING,
		/** Mojang won't confirm this account (an offline account): it can't collect rewards. */
		NO_ACCOUNT,
		/** Flint's servers can't be reached right now (tried again by itself). */
		OFFLINE,
		/** Flint's servers have daily rewards switched off (or closed for this account); read again by itself. */
		PAUSED,
		/** The account hasn't signed in to the Flint Store yet, where its Merit is kept. */
		STORE_ACCOUNT,
		/** {@link #rewards} is there. */
		READY
	}

	private final RewardsClient client;
	private final FlintPresence presence;
	// ---------- game thread ----------
	private RewardsClient.@Nullable Rewards rewards;
	private @Nullable UUID rewardsFor;
	/** Server time minus this computer's, at the last answer. */
	private long offset;
	private long nextAsk;
	private long lastAsk = Long.MIN_VALUE / 2;
	private boolean asking;
	private boolean claiming;
	private boolean offline;
	private int claims;
	private int failures;
	private long balanceBefore;
	private int claimedDay;
	private int claimedReward;
	/** When the last claim's answer came (this computer's epoch milliseconds), for the count up; 0 before any. */
	private long claimedAt;
	/** Why the server refused the last claim (its code), and until when (server time) it isn't offered again. */
	private @Nullable String refusal;
	private long refusedUntil = Long.MIN_VALUE;
	/** Claim answers taken so far: a status answer asked before the latest one is older than it and is dropped. */
	private int claimAnswers;
	/** Claims that came back without Merits (refused, or no answer): a view plays its error cue when this changes. */
	private int claimFailures;
	/**
	 * The reward day today's reward was claimed on (a claim answered OK, or "already claimed"), or null: a status answer that
	 * still offers that day's reward (asked before the claim landed) never brings Claim back.
	 */
	private java.time.@Nullable LocalDate claimedOn;
	/** The rewards as the server last said, while {@link #rewards} shows a claim predicted at the click (null otherwise). */
	private RewardsClient.@Nullable Rewards confirmed;
	/** A click waiting for the account's proof (it is being renewed): sent as soon as the token is back. */
	private boolean wantClaim;
	private long wantSince;
	/** Times this click's claim was sent. */
	private int claimTries;
	// ---------- answers, from the request threads ----------
	private volatile @Nullable Reply statusAnswer;
	private volatile @Nullable Reply claimAnswer;

	/** An answer and the account it was asked for: one for an account the game no longer plays as is dropped. */
	private record Reply(UUID account, RewardsClient.Answer answer, int claimAnswers) {
	}

	public DailyRewards(RewardsClient client, FlintPresence presence) {
		this.client = client;
		this.presence = presence;
	}

	private static volatile @Nullable DailyRewards shared;

	public static DailyRewards get() {
		DailyRewards rewards = shared;
		if (rewards == null) {
			rewards = new DailyRewards(new RewardsClient(PresenceClient.get()), FlintPresence.get());
			shared = rewards;
		}
		return rewards;
	}

	/** Picks up answers and asks again when due; {@code now} is this computer's time in epoch milliseconds. */
	public void update(long now) {
		if (demo != null || demoState != null) {
			return;
		}
		if (!client.configured()) {
			return;
		}
		take(now);
		if (wantClaim && !claiming && (now - wantSince >= CLAIM_WAIT_MILLIS || presence.proof() == FlintPresence.Proof.REFUSED)) {
			// The proof didn't come back in time: the click is given up, said so, and can be made again.
			unclaim(now, NO_ANSWER);
		}
		FlintPresence.Account account = presence.account();
		String token = presence.token();
		if (account == null || token == null) {
			return;
		}
		if (!account.id().equals(rewardsFor)) {
			// Another account: its own rewards, read now.
			rewards = null;
			rewardsFor = account.id();
			refusal = null;
			refusedUntil = Long.MIN_VALUE;
			claimedOn = null;
			confirmed = null;
			wantClaim = false;
			nextAsk = now;
		}
		if (wantClaim && !claiming) {
			sendClaim(now);
		}
		boolean due = now - nextAsk >= 0 || rewards != null && !rewards.canClaim() && rewards.nextClaimAt() >= 0
			&& serverNow(now) >= rewards.nextClaimAt() && now - lastAsk >= 5_000;
		if (!asking && !claiming && !wantClaim && confirmed == null && due) {
			asking = true;
			lastAsk = now;
			nextAsk = now + REFRESH_MILLIS;
			UUID asked = account.id();
			int stamp = claimAnswers;
			client.status(asked, token).thenAccept(a -> statusAnswer = new Reply(asked, a, stamp));
		}
	}

	/**
	 * The player asked to try again (the window's Retry): the rewards are read at the next {@link #update}, and an account
	 * not proven yet (Flint's servers were out of reach) is proven again now instead of after its back-off.
	 */
	public void retry(long now) {
		nextAsk = now;
		failures = 0;
		if (presence.token() == null) {
			presence.tokenExpired();
		}
	}

	/** Claims today's reward (nothing while a claim is on its way or there is nothing to claim). */
	public void claim(long now) {
		if (demo != null) {
			claimDemo(now);
			return;
		}
		RewardsClient.Rewards was = rewards;
		if (claiming || wantClaim || confirmed != null || presence.account() == null || was == null || !claimable(now)) {
			return;
		}
		// Shown at once: the Merits count up, today's day is checked, Claim goes; the server's answer replaces it.
		confirmed = was;
		balanceBefore = was.balance();
		claimedDay = was.nextDay();
		claimedReward = was.nextReward();
		claimedAt = now;
		claims++;
		rewards = predicted(was, serverNow(now));
		claimTries = 0;
		wantSince = now;
		sendClaim(now);
	}

	/** Sends the claim now, or keeps it until the account's proof is back. */
	private void sendClaim(long now) {
		FlintPresence.Account account = presence.account();
		String token = presence.token();
		if (account == null || token == null) {
			if (!wantClaim) {
				wantClaim = true;
				wantSince = now;
			}
			return;
		}
		wantClaim = false;
		claiming = true;
		claimTries++;
		UUID asked = account.id();
		client.claim(asked, token).thenAccept(a -> claimAnswer = new Reply(asked, a, 0));
	}

	/**
	 * The rewards as a claim of {@code r}'s waiting reward at server time {@code server} leaves them: the Merits added, the
	 * streak a day longer, the next day's reward (the week's track, the week starting again after day 7) at the next reset
	 * (4:00 PM Pacific). Shown until the server's answer comes. Pure.
	 */
	static RewardsClient.Rewards predicted(RewardsClient.Rewards r, long server) {
		int day = r.nextDay();
		int next = day + 1;
		int nextReward = -1;
		for (RewardsClient.Day each : r.track()) {
			if (each.day() == next) {
				nextReward = each.reward();
			}
		}
		if (nextReward < 0) {
			nextReward = r.track().isEmpty() ? r.nextReward() : r.track().get(Math.floorMod(next - 1, r.track().size())).reward();
		}
		return new RewardsClient.Rewards(r.balance() + r.nextReward(), day, Math.max(r.best(), day), false, next, nextReward,
			com.flintclient.client.control.store.RewardDay.nextReset(r.rewardDate(), server), -1, r.serverTime(), r.maxReward(),
			r.track(), day, r.nextReward(), r.unavailable(), r.rewardDate());
	}

	/**
	 * The claim shown at the click didn't happen: the rewards go back to the server's, the count up stops, the error cue
	 * plays, and {@code why} (a server refusal, or {@link #NO_ANSWER}) is shown until it can have changed.
	 */
	private void unclaim(long now, @Nullable String why) {
		if (confirmed != null) {
			rewards = confirmed;
		}
		confirmed = null;
		wantClaim = false;
		claimedAt = 0;
		claimedDay = 0;
		claimedReward = 0;
		claimFailures++;
		if (why != null) {
			refusal = why;
			refusedUntil = NO_ANSWER.equals(why) ? serverNow(now) + NO_ANSWER_MILLIS
				: refusedUntil(why, rewards == null ? null : rewards.rewardDate(), serverNow(now));
		}
	}

	private void take(long now) {
		// Answers asked for another account (the game switched accounts meanwhile) are dropped: never shown as this one's.
		FlintPresence.Account current = presence.account();
		UUID playing = current == null ? null : current.id();
		Reply sr = statusAnswer;
		if (sr != null) {
			statusAnswer = null;
			asking = false;
			// Asked before a claim was answered, or still offering a reward day already claimed: older than what is shown, dropped.
			if (sr.account().equals(playing) && sr.claimAnswers() == claimAnswers && confirmed == null && !wantClaim && !claiming
				&& !offersClaimed(sr.answer(), now)) {
				accept(sr.answer(), now);
			}
		}
		Reply cr = claimAnswer;
		if (cr != null) {
			claimAnswer = null;
			claiming = false;
			claimAnswers++;
			if (!cr.account().equals(playing)) {
				return;
			}
			RewardsClient.Answer c = cr.answer();
			if (c.refusal() != null) {
				// The server answered and said no (this network's daily limit, today's total, rewards switched off…): the rewards
				// go back, the button isn't offered again until that can have changed, the reason is shown, and the rewards are
				// read again now.
				unclaim(now, c.refusal());
				nextAsk = now;
				return;
			}
			if (c.status() == PresenceClient.Status.EXPIRED && claimTries < CLAIM_TRIES) {
				// The proof expired on the way: renewed now, and this click's claim goes again the moment it is back.
				presence.tokenExpired();
				wantClaim = true;
				wantSince = now;
				return;
			}
			RewardsClient.Rewards predicted = rewards;
			accept(c, now);
			if (c.status() == PresenceClient.Status.OK && c.rewards() != null) {
				// Claimed now, or already claimed today (no Merits twice): this reward day is done either way. The server's
				// rewards replace the prediction; the count up shown at the click goes on to the server's total.
				confirmed = null;
				claimedOn = dayOf(c.rewards(), now);
				if (c.rewards().claimedReward() > 0) {
					claimedDay = c.rewards().claimedDay();
					claimedReward = c.rewards().claimedReward();
				}
			} else if (predicted != null && confirmed != null) {
				// Not claimed (no answer): the rewards go back, "Couldn't reach Flint" shows a moment, and the rewards are read
				// again soon (a claim the server took after all comes back with them).
				unclaim(now, NO_ANSWER);
				nextAsk = now + RETRY_MILLIS;
			}
		}
	}

	/**
	 * Until when (server time) a refused claim isn't offered again: a refusal for the day ({@code ip_daily_limit}, {@code
	 * daily_cap_reached}) holds until the next reward day opens (4:00 PM Pacific, from the server's {@code rewardDate} when it
	 * sent one), any other for {@link #REFUSED_MILLIS}. Pure.
	 */
	static long refusedUntil(String refusal, java.time.@Nullable LocalDate rewardDate, long server) {
		boolean allDay = "ip_daily_limit".equals(refusal) || "daily_cap_reached".equals(refusal);
		return allDay ? com.flintclient.client.control.store.RewardDay.nextReset(rewardDate, server) : server + REFUSED_MILLIS;
	}

	/** The reward day an answer speaks for: the server's {@code reward_date}, else its clock's (or ours) by the Pacific rule. */
	private java.time.LocalDate dayOf(RewardsClient.Rewards r, long now) {
		return r.rewardDate() != null ? r.rewardDate()
			: com.flintclient.client.control.store.RewardDay.at(r.serverTime() > 0 ? r.serverTime() : serverNow(now));
	}

	/** Whether a status answer still offers the reward of a day already claimed (it was asked before the claim landed). */
	private boolean offersClaimed(RewardsClient.Answer answer, long now) {
		RewardsClient.Rewards r = answer.rewards();
		return claimedOn != null && answer.status() == PresenceClient.Status.OK && r != null && r.canClaim() && claimedOn.equals(dayOf(r, now));
	}

	private void accept(RewardsClient.Answer answer, long now) {
		switch (answer.status()) {
			case OK -> {
				rewards = answer.rewards();
				offline = false;
				failures = 0;
				if (rewards != null && rewards.serverTime() > 0) {
					offset = rewards.serverTime() - now;
				}
			}
			case EXPIRED -> {
				presence.tokenExpired();
				nextAsk = now;
			}
			default -> {
				offline = true;
				failures++;
				nextAsk = now + Math.min(RETRY_MILLIS << Math.min(failures - 1, 4), REFRESH_MILLIS);
			}
		}
	}

	public State state() {
		if (demoState != null) {
			return demoState;
		}
		if (demo != null) {
			return State.READY;
		}
		if (!client.configured()) {
			return State.UNAVAILABLE;
		}
		if (rewards != null && presence.account() != null && presence.account().id().equals(rewardsFor)) {
			String closed = rewards.unavailable();
			return closed == null ? State.READY : "store_account_required".equals(closed) ? State.STORE_ACCOUNT : State.PAUSED;
		}
		return switch (presence.proof()) {
			case NOT_CONFIGURED -> State.UNAVAILABLE;
			case REFUSED -> State.NO_ACCOUNT;
			case OFFLINE -> State.OFFLINE;
			default -> offline ? State.OFFLINE : State.LOADING;
		};
	}

	/** The rewards last read (null before the first answer, or for another account). */
	public RewardsClient.@Nullable Rewards rewards() {
		if (demo != null || demoState != null) {
			return demo;
		}
		return state() == State.READY ? rewards : null;
	}

	/** Today's reward can be claimed now (not while a refusal still holds). */
	public boolean claimable(long now) {
		if (demo != null) {
			return demo.canClaim();
		}
		RewardsClient.Rewards r = rewards();
		return r != null && serverNow(now) >= refusedUntil && (r.canClaim() || r.nextClaimAt() >= 0 && serverNow(now) >= r.nextClaimAt());
	}

	/** Why the last claim was refused, while that still holds ({@code "ip_daily_limit"}, {@code "daily_cap_reached"}…). */
	public @Nullable String refusal(long now) {
		if (demo != null || demoState != null) {
			return null;
		}
		return refusal != null && serverNow(now) < refusedUntil ? refusal : null;
	}

	/** Why the server closed rewards for this account ({@code "disabled"}, {@code "locked"}, {@code "account_too_new"}…), or null. */
	public @Nullable String closedReason() {
		if (demo != null || demoState != null) {
			return null;
		}
		RewardsClient.Rewards r = rewards;
		return r == null ? null : r.unavailable();
	}

	/** How long until the next reward, in milliseconds (0 when it is there). */
	public long untilNext(long now) {
		if (demo != null) {
			return demo.canClaim() ? 0 : Math.max(0, demo.nextClaimAt() - now);
		}
		RewardsClient.Rewards r = rewards();
		if (r == null || claimable(now) || r.nextClaimAt() < 0) {
			return 0;
		}
		return Math.max(0, r.nextClaimAt() - serverNow(now));
	}

	/**
	 * Whether a claim is on its way with nothing shown for it yet. A click shows its claim at once ({@link #claim}), so views
	 * never wait on a spinner for the network: false whenever the prediction is shown.
	 */
	public boolean claiming() {
		return (claiming || wantClaim) && confirmed == null;
	}

	/** How many claims came back without Merits (refused, or no answer) this session: a view plays its error cue when this changes. */
	public int claimFailures() {
		return claimFailures;
	}

	/** How many claims succeeded this session: a view plays its moment when this changes. */
	public int claims() {
		return claims;
	}

	/** The streak day the last claim was for. */
	public int claimedDay() {
		return claimedDay;
	}

	/** The Merits the last claim gave. */
	public int claimedReward() {
		return claimedReward;
	}

	/**
	 * The balance to show at {@code now}: the balance, except just after a claim, when it counts up eased from the old total
	 * to the new one, the same on every view.
	 */
	public long shownBalance(long now) {
		RewardsClient.Rewards r = rewards();
		if (r == null) {
			return -1;
		}
		long since = now - claimedAt - COUNT_DELAY_MILLIS;
		if (claimedAt == 0 || since >= COUNT_MILLIS) {
			return r.balance();
		}
		float t = Math.clamp(since / (float) COUNT_MILLIS, 0, 1);
		float eased = 1 - (1 - t) * (1 - t) * (1 - t);
		return balanceBefore + Math.round((r.balance() - balanceBefore) * eased);
	}

	/** The balance before the last claim, for counting up to the new one. */
	public long balanceBefore() {
		return balanceBefore;
	}

	/** The server's time now. */
	private long serverNow(long now) {
		return now + offset;
	}

	// ---------- QA captures ----------

	/** QA captures: made-up rewards shown instead of the account's, or a state without rewards (both null: the real ones). */
	private RewardsClient.@Nullable Rewards demo;
	private @Nullable State demoState;

	/**
	 * QA tours: shows the Daily Rewards views without Flint's servers. {@code which}: "ready" (day 4 waiting, a 3-day streak),
	 * "claimed" (a 4-day streak, the next at the Store's next reset), "lost" (a 7-day best, back to day 1), "day7" (the week's big reward
	 * waiting), "loading", "offline",
	 * "no_account", "paused", "store_account", "unavailable"; anything else goes back to the real rewards. A demo claim
	 * succeeds at once (nothing is sent).
	 */
	public static String qaDemo(String which) {
		DailyRewards r = get();
		long now = System.currentTimeMillis();
		r.demo = null;
		r.demoState = null;
		switch (which) {
			// The v2 pictures' states (designs 14 and 15): day 4 ready, day 4 claimed, a missed day, and day 7 ready.
			case "ready" -> r.demo = new RewardsClient.Rewards(1250, 3, 7, true, 4, 15, -1, -1, now, 40, DEMO_WEEK, 0, 0);
			case "claimed" -> r.demo = new RewardsClient.Rewards(1265, 4, 7, false, 5, 20, demoNextClaimAt(now), -1, now,
				40, DEMO_WEEK, 0, 0);
			case "lost" -> r.demo = new RewardsClient.Rewards(1250, 0, 7, true, 1, 5, -1, -1, now, 40, DEMO_WEEK, 0, 0);
			case "day7" -> r.demo = new RewardsClient.Rewards(1330, 6, 7, true, 7, 40, -1, -1, now, 40, DEMO_WEEK, 0, 0);
			case "loading", "offline", "no_account", "paused", "store_account", "unavailable" -> r.demoState = State.valueOf(which.toUpperCase(Locale.ROOT));
			default -> {
				return "daily rewards demo off";
			}
		}
		return "daily rewards demo: " + which;
	}

	/** The server's week (migration daily_rewards_weekly_cycle: 5, 5, 10, 15, 20, 25, 40; day 8 starts a new week). */
	private static final List<RewardsClient.Day> DEMO_WEEK = List.of(new RewardsClient.Day(1, 5), new RewardsClient.Day(2, 5),
		new RewardsClient.Day(3, 10), new RewardsClient.Day(4, 15), new RewardsClient.Day(5, 20), new RewardsClient.Day(6, 25),
		new RewardsClient.Day(7, 40));

	/**
	 * When a demo's next reward opens after a claim at {@code now}: the Store's own rule, the next
	 * 4:00 PM Pacific (RewardDay, all year), never a fixed wait after the claim, so the countdown and "New rewards every day at
	 * 4:00 PM" always agree (review 12-20: "19 hr 59 min" at 6:42 PM came from a 20-hour demo wait). Pure.
	 */
	public static long demoNextClaimAt(long now) {
		return com.flintclient.client.control.store.RewardDay.nextReset(now);
	}

	/** A demo claim: today's Merits in at once, the streak a day longer, the next reward at the next reset. */
	private void claimDemo(long now) {
		RewardsClient.Rewards d = demo;
		if (d == null || !d.canClaim()) {
			return;
		}
		int day = d.nextDay();
		int next = day + 1;
		int nextReward = 0;
		for (RewardsClient.Day each : d.track()) {
			if (each.day() == next) {
				nextReward = each.reward();
			}
		}
		balanceBefore = d.balance();
		claimedDay = day;
		claimedReward = d.nextReward();
		claimedAt = now;
		demo = new RewardsClient.Rewards(d.balance() + d.nextReward(), day, Math.max(d.best(), day), false, next, nextReward,
			demoNextClaimAt(now), -1, now, d.maxReward(), d.track(), day, d.nextReward());
		claims++;
	}
}
