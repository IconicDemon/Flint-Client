package com.flintclient.client.control.feature.fight;

import com.flintclient.client.control.feature.CombatTracker;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * Fight Review's and Fight Highlights' record of your fights, from what your own client already knows: your swings and left
 * clicks, the hits the server confirmed both ways ({@link CombatTracker}, fed on every line), when your sprint went off and on,
 * the death the server announced for someone you just hit. Nothing is asked of the server and nothing changes how you
 * fight: a fight is only looked at once it is over.
 *
 * <p>A fight starts with your first swing at an entity or the first hit you take, and ends {@link #END_MS} after the last hit
 * either way, moments after your kill, or when you leave the world (a duel's end sends you to the lobby). Its {@link FightReport}
 * is worked out then, once. Recording is a few array writes per event and nothing per frame beyond a sprint check, and it
 * allocates only the report. Times are {@code Features.nowMs()}. Render thread.
 */
public final class FightLog implements CombatTracker.Listener {
	/** The log every line feeds (through {@code Features.COMBAT}) and the views read. */
	public static final FightLog SHARED = new FightLog();
	/** A fight ends this long after the last hit either way. */
	public static final long END_MS = 4000;
	/** ...or this long after your kill (its last hits and the death screen settle). */
	static final long KILL_END_MS = 800;
	/** A hit this soon after your previous one is a follow-up: one a sprint reset gives full knockback. */
	public static final long FOLLOW_UP_MS = 1500;
	/** A combo ends after this long without a hit of yours (as Combo Counter counts). */
	static final long COMBO_MS = CombatTracker.COMBO_TIMEOUT_MS;
	/** A confirmed hit belongs to your last swing at that target within this long. */
	static final long SWING_MATCH_MS = 1000;
	/** Click gaps longer than this are a pause, not part of clicking. */
	static final long CLICK_GAP_MS = 400;
	/** Fights shorter than this many confirmed hits either way aren't worth a review. */
	public static final int MIN_HITS = 3;
	static final int CAP = 512;
	static final byte SWING = 0;
	static final byte HIT = 1;
	static final byte TAKEN = 2;

	private final long[] at = new long[CAP];
	private final byte[] kind = new byte[CAP];
	private final int[] target = new int[CAP];
	private final boolean[] sprint = new boolean[CAP];
	private final boolean[] player = new boolean[CAP];
	/** For a hit: when its swing was. */
	private final long[] swingAt = new long[CAP];
	private int n;
	/** Every left click and every start of sprinting, kept in rings whether or not a fight is on (the first click comes before the fight's first swing). */
	private final long[] clickRing = new long[CAP];
	private int clickNext;
	private int clickCount;
	private final long[] sprintRing = new long[CAP];
	private int sprintNext;
	private int sprintCount;
	/** Names seen under your crosshair during the fight, by entity id. */
	private final int[] nameIds = new int[8];
	private final String[] names = new String[8];
	private int nameNext;

	private boolean active;
	/** A hit either way in this fight (a swing alone, at a falling corpse say, is no fight yet). */
	private boolean contact;
	private long startAt;
	private long lastAt;
	private boolean won;
	private long wonAt;
	private boolean sprinting;
	private @Nullable FightReport latest;
	private long latestAt;
	private long latestLastHitAt;
	private int revision;
	private final List<Consumer<FightReport>> listeners = new ArrayList<>();

	public FightLog() {
		java.util.Arrays.fill(nameIds, Integer.MIN_VALUE);
		java.util.Arrays.fill(names, "");
	}

	/** {@code listener} hears of each finished fight worth a review (Fight Highlights). */
	public void listen(Consumer<FightReport> listener) {
		listeners.add(listener);
	}

	// ---------- what happens ----------

	@Override
	public void swing(int entity, long now) {
		begin(now);
		add(SWING, entity, sprinting, false, now, now);
	}

	@Override
	public void landed(int entity, boolean isPlayer, long now) {
		begin(now);
		boolean sprinted = sprinting;
		long swung = now;
		for (int i = n - 1; i >= 0 && now - at[i] <= SWING_MATCH_MS; i--) {
			if (kind[i] == SWING && target[i] == entity) {
				sprinted = sprint[i];
				swung = at[i];
				break;
			}
		}
		add(HIT, entity, sprinted, isPlayer, now, swung);
		lastAt = now;
		contact = true;
	}

	@Override
	public void hurt(long now) {
		begin(now);
		add(TAKEN, Integer.MIN_VALUE, false, false, now, now);
		lastAt = now;
		contact = true;
	}

	@Override
	public void killed(int entity, long now) {
		if (!active) {
			return;
		}
		for (int i = 0; i < n; i++) {
			if (kind[i] == HIT && target[i] == entity) {
				won = true;
				wonAt = now;
				return;
			}
		}
	}

	/** A left click in the world (the CPS count's). */
	public void click(long now) {
		clickRing[clickNext] = now;
		clickNext = (clickNext + 1) % CAP;
		clickCount = Math.min(clickCount + 1, CAP);
	}

	/** The crosshair is on entity {@code id}, called {@code name}: remembered while a fight is on, for the card. */
	public void sawName(int id, String name) {
		if (!active || name.isEmpty()) {
			return;
		}
		for (int i = 0; i < nameIds.length; i++) {
			if (nameIds[i] == id) {
				names[i] = name;
				return;
			}
		}
		nameIds[nameNext] = id;
		names[nameNext] = name;
		nameNext = (nameNext + 1) % nameIds.length;
	}

	/** Whether a fight is on now. */
	public boolean active() {
		return active;
	}

	/** Whether a fight with a hit either way is on now: the card stays away then (swings alone don't hide it). */
	public boolean engaged() {
		return active && contact;
	}

	/**
	 * Every frame in a world: whether you are sprinting. Ends the fight when its time is up.
	 */
	public void frame(long now, boolean sprintingNow) {
		if (sprintingNow && !sprinting) {
			sprintRing[sprintNext] = now;
			sprintNext = (sprintNext + 1) % CAP;
			sprintCount = Math.min(sprintCount + 1, CAP);
		}
		sprinting = sprintingNow;
		if (active && (won && now - wonAt >= KILL_END_MS || now - lastAt >= END_MS)) {
			finish(now);
		}
	}

	/** The world changed or was left: the fight (a duel sends you to the lobby as it ends) is over now. */
	public void worldChanged(long now) {
		if (active) {
			finish(now);
		}
		sprinting = false;
	}

	// ---------- what the card reads ----------

	/** The last fight worth a review, or null before the first. */
	public @Nullable FightReport latest() {
		return latest;
	}

	/** When {@link #latest}'s last hit was ({@code Features.nowMs()}). */
	public long latestLastHitAt() {
		return latestLastHitAt;
	}

	/** When {@link #latest} finished ({@code Features.nowMs()}). */
	public long latestAt() {
		return latestAt;
	}

	/** Bumped with every new report. */
	public int revision() {
		return revision;
	}

	// ---------- inside ----------

	private void begin(long now) {
		if (!active) {
			active = true;
			contact = false;
			startAt = now;
			lastAt = now;
			n = 0;
			won = false;
			java.util.Arrays.fill(nameIds, Integer.MIN_VALUE);
			java.util.Arrays.fill(names, "");
		}
	}

	private void add(byte k, int entity, boolean sprinted, boolean isPlayer, long now, long swung) {
		if (n == CAP) {
			// A brawl longer than the record: review what there is, and go on with a new fight.
			finish(now);
			begin(now);
		}
		at[n] = now;
		kind[n] = k;
		target[n] = entity;
		sprint[n] = sprinted;
		player[n] = isPlayer;
		swingAt[n] = swung;
		n++;
	}

	private void finish(long now) {
		active = false;
		FightReport report = report();
		n = 0;
		if (report == null) {
			return;
		}
		latest = report;
		latestAt = now;
		latestLastHitAt = lastAt;
		revision++;
		for (Consumer<FightReport> l : listeners) {
			l.accept(report);
		}
	}

	/** The fight's report, or null when it was too small to review. Package-private for tests. */
	@Nullable FightReport report() {
		int opponent = opponent();
		int landed = 0;
		int taken = 0;
		boolean isPlayer = false;
		for (int i = 0; i < n; i++) {
			if (kind[i] == HIT && target[i] == opponent) {
				landed++;
				isPlayer |= player[i];
			} else if (kind[i] == TAKEN) {
				taken++;
			}
		}
		if (landed + taken < MIN_HITS) {
			return null;
		}
		long end = lastAt;
		long duration = Math.max(1, end - startAt);
		int best = 0;
		int theirBest = 0;
		int run = 0;
		int theirRun = 0;
		long lastMine = Long.MIN_VALUE / 2;
		byte first = 0;
		int followUps = 0;
		int resets = 0;
		long resetTotal = 0;
		int resetCount = 0;
		long rhythmTotal = 0;
		int rhythmCount = 0;
		long prevSwing = Long.MIN_VALUE / 2;
		int marks = 0;
		for (int i = 0; i < n; i++) {
			if (kind[i] == HIT && target[i] == opponent || kind[i] == TAKEN) {
				marks++;
			}
		}
		float[] markAt = new float[marks];
		byte[] markKind = new byte[marks];
		int m = 0;
		for (int i = 0; i < n; i++) {
			long t = at[i];
			if (kind[i] == HIT && target[i] == opponent) {
				if (first == 0) {
					first = FightReport.YOURS;
				}
				long gap = t - lastMine;
				run = gap <= COMBO_MS ? run + 1 : 1;
				best = Math.max(best, run);
				theirRun = 0;
				if (gap <= FOLLOW_UP_MS) {
					followUps++;
					// A sprint hit drops your sprint (the server's copy of it too); holding the key brings it back on your screen
					// the same tick, but the server is never told, so the next hit has no sprint knockback. It only counts when
					// your sprint went off and on again (a W-tap, S-tap or sprint re-press) between the last hit and this swing.
					long on = sprint[i] ? sprintOnBetween(prevSwing, swingAt[i]) : -1;
					if (on >= 0) {
						resets++;
						resetTotal += on - prevSwing;
						resetCount++;
					}
				}
				if (gap <= 1000) {
					rhythmTotal += gap;
					rhythmCount++;
				}
				lastMine = t;
				prevSwing = swingAt[i];
				markAt[m] = (t - startAt) / (float) duration;
				markKind[m++] = FightReport.YOURS;
			} else if (kind[i] == TAKEN) {
				if (first == 0) {
					first = FightReport.THEIRS;
				}
				theirRun++;
				theirBest = Math.max(theirBest, theirRun);
				run = 0;
				lastMine = Long.MIN_VALUE / 2;
				markAt[m] = (t - startAt) / (float) duration;
				markKind[m++] = FightReport.THEIRS;
			}
		}
		// Clicks: those from just before the first swing to the end; their pace over the time spent clicking.
		int clicks = 0;
		int gaps = 0;
		double gapSum = 0;
		double gapSq = 0;
		long prev = Long.MIN_VALUE;
		for (int i = clickCount; i > 0; i--) {
			long t = clickRing[(clickNext - i + CAP) % CAP];
			if (t < startAt - 300 || t > end + 100) {
				continue;
			}
			clicks++;
			if (prev != Long.MIN_VALUE && t - prev <= CLICK_GAP_MS && t > prev) {
				double g = t - prev;
				gaps++;
				gapSum += g;
				gapSq += g * g;
			}
			prev = t;
		}
		float cps = -1;
		float spread = -1;
		if (gaps >= 6) {
			double mean = gapSum / gaps;
			cps = (float) (1000.0 / mean);
			double var = Math.max(0, gapSq / gaps - mean * mean);
			spread = (float) (Math.sqrt(var) / mean);
		}
		return new FightReport(opponent, isPlayer, nameOf(opponent), won, duration, landed, taken, best, theirBest, first, followUps, resets,
			resetCount == 0 ? -1 : (int) (resetTotal / resetCount), clicks, cps, spread,
			rhythmCount < 2 ? -1 : (int) (rhythmTotal / rhythmCount), markAt, markKind);
	}

	/** The entity you landed most hits on (the latest on a tie), else the one you swung at most, else none. */
	private int opponent() {
		int best = Integer.MIN_VALUE;
		int bestHits = 0;
		int bestSwings = 0;
		for (int i = n - 1; i >= 0; i--) {
			if (kind[i] == TAKEN || target[i] == best) {
				continue;
			}
			int hits = 0;
			int swung = 0;
			for (int j = 0; j < n; j++) {
				if (target[j] == target[i]) {
					if (kind[j] == HIT) {
						hits++;
					} else if (kind[j] == SWING) {
						swung++;
					}
				}
			}
			if (hits > bestHits || hits == bestHits && swung > bestSwings) {
				best = target[i];
				bestHits = hits;
				bestSwings = swung;
			}
		}
		return best;
	}

	/** The first time you started sprinting after {@code after} and no later than {@code until}, or -1. */
	private long sprintOnBetween(long after, long until) {
		for (int i = sprintCount; i > 0; i--) {
			long t = sprintRing[(sprintNext - i + CAP) % CAP];
			if (t > after && t <= until) {
				return t;
			}
		}
		return -1;
	}

	private String nameOf(int id) {
		for (int i = 0; i < nameIds.length; i++) {
			if (nameIds[i] == id) {
				return names[i];
			}
		}
		return "";
	}

	/** QA and tests: forgets everything, the last report included. */
	public void clear() {
		active = false;
		n = 0;
		clickCount = 0;
		sprintCount = 0;
		latest = null;
		sprinting = false;
	}
}
