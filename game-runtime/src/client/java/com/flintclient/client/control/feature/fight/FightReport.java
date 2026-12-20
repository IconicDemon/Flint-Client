package com.flintclient.client.control.feature.fight;

/**
 * One finished fight, as Fight Review shows it and Fight Highlights judges it: only what your own client saw (your swings and
 * clicks, the hits the server confirmed both ways, your sprint), worked out once when the fight ends. Immutable. The timeline
 * holds each confirmed hit's place in the fight (0 at its start, 1 at its end) and whose it was.
 */
public final class FightReport {
	/** Whose hit a timeline mark is. */
	public static final byte YOURS = 1;
	public static final byte THEIRS = 2;

	/** The opponent's entity id, or {@link Integer#MIN_VALUE} when you never touched them (only hit). */
	public final int opponent;
	/** Whether the opponent was a player (not a mob). */
	public final boolean opponentPlayer;
	/** The opponent's name as the game showed it, or "" when it never came under your crosshair. */
	public final String opponentName;
	/** The server announced the opponent's death within moments of your hit: you won. */
	public final boolean won;
	public final long durationMs;
	/** Hits the server confirmed you landed on the opponent, and hits you took. */
	public final int landed;
	public final int taken;
	/** Your longest run of hits without being hit in between, and theirs on you. */
	public final int bestCombo;
	public final int theirBestCombo;
	/** Who landed the first hit: {@link #YOURS}, {@link #THEIRS} or 0 (neither, only swings). */
	public final byte firstHit;
	/**
	 * Follow-up hits (a hit of yours within {@link FightLog#FOLLOW_UP_MS} of your previous one) and how many of them carried sprint
	 * knockback: your sprint went off and on again after the last hit (a W-tap, S-tap or sprint re-press) and was on as you swung.
	 */
	public final int followUps;
	public final int sprintResets;
	/** The average time from a hit's swing to sprinting again, over the follow-ups that had it, or -1. */
	public final int resetMs;
	/** Left clicks while fighting, and clicks per second over the time you were clicking, with how even the clicks were (the spread of the gaps as a share of the average gap, 0.12 = ±12%), or -1. */
	public final int clicks;
	public final float cps;
	public final float cpsSpread;
	/**
	 * The average gap between your hits that came less than a second apart, or -1: how tight your combos were (a target can be hurt
	 * again every 500 ms, so 500 is the floor).
	 */
	public final int rhythmMs;
	/** Timeline: per confirmed hit, where it fell (0..1) and whose it was. */
	public final float[] marks;
	public final byte[] markKinds;

	FightReport(int opponent, boolean opponentPlayer, String opponentName, boolean won, long durationMs, int landed, int taken, int bestCombo,
		int theirBestCombo, byte firstHit, int followUps, int sprintResets, int resetMs, int clicks, float cps, float cpsSpread, int rhythmMs,
		float[] marks, byte[] markKinds) {
		this.opponent = opponent;
		this.opponentPlayer = opponentPlayer;
		this.opponentName = opponentName;
		this.won = won;
		this.durationMs = durationMs;
		this.landed = landed;
		this.taken = taken;
		this.bestCombo = bestCombo;
		this.theirBestCombo = theirBestCombo;
		this.firstHit = firstHit;
		this.followUps = followUps;
		this.sprintResets = sprintResets;
		this.resetMs = resetMs;
		this.clicks = clicks;
		this.cps = cps;
		this.cpsSpread = cpsSpread;
		this.rhythmMs = rhythmMs;
		this.marks = marks;
		this.markKinds = markKinds;
	}

	/** The card's line for the opponent: "Won vs Steve", "vs Steve", "Won", or "" when there's nothing to say. */
	public String headline() {
		if (opponentName.isEmpty()) {
			return won ? "Won" : "";
		}
		return (won ? "Won vs " : "vs ") + opponentName;
	}

	/** A fight the card shows in its settings preview and the HUD editor: plausible numbers, never presented as yours. */
	public static FightReport sample() {
		float[] marks = {0.02F, 0.1F, 0.16F, 0.24F, 0.3F, 0.35F, 0.47F, 0.52F, 0.58F, 0.66F, 0.72F, 0.79F, 0.86F, 0.93F, 0.99F};
		byte[] kinds = {YOURS, YOURS, THEIRS, YOURS, YOURS, YOURS, THEIRS, THEIRS, YOURS, YOURS, YOURS, YOURS, THEIRS, YOURS, YOURS};
		return new FightReport(0, true, "Steve", true, 14_200, 11, 4, 5, 2, YOURS, 9, 6, 190, 112, 9.6F, 0.14F, 540, marks, kinds);
	}

	/** What a fight says to work on first ({@link #focus}): nothing in particular, or one of four habits. */
	public static final int FOCUS_NONE = 0;
	public static final int FOCUS_SPRINT = 1;
	public static final int FOCUS_COMBOS = 2;
	public static final int FOCUS_RHYTHM = 3;
	public static final int FOCUS_OPENING = 4;

	/**
	 * The habit this fight's numbers say costs the most, in this order: sprint resets (under half the follow-ups), their combos (one
	 * of 4 or more, longer than yours), your hit rhythm (6 or more hits, over 750 ms apart), the opening (they hit first and out-hit
	 * you); or {@link #FOCUS_NONE}.
	 */
	public int focus() {
		if (followUps >= 3 && sprintResets * 2 < followUps) {
			return FOCUS_SPRINT;
		}
		if (theirBestCombo >= 4 && theirBestCombo > bestCombo) {
			return FOCUS_COMBOS;
		}
		if (landed >= 6 && rhythmMs > 750) {
			return FOCUS_RHYTHM;
		}
		if (firstHit == THEIRS && taken > landed) {
			return FOCUS_OPENING;
		}
		return FOCUS_NONE;
	}

	/** A focus's headline, as the tip and Fight Progress word it, or "". */
	public static String focusName(int focus) {
		switch (focus) {
			case FOCUS_SPRINT:
				return "Reset your sprint after each hit";
			case FOCUS_COMBOS:
				return "Break their combos";
			case FOCUS_RHYTHM:
				return "Tighten your combos";
			case FOCUS_OPENING:
				return "Win the first hit";
			default:
				return "";
		}
	}

	/**
	 * The one thing most worth working on after this fight, or the thing that went best: a short headline and a line of detail
	 * ({@code [headline, detail]}). Picked from the numbers in order of how much each costs a fight; every claim is one the
	 * numbers above show.
	 */
	public String[] tip() {
		switch (focus()) {
			case FOCUS_SPRINT:
				return new String[] {focusName(FOCUS_SPRINT), sprintResets + " of " + followUps + " follow-up hits had sprint knockback"};
			case FOCUS_COMBOS:
				return new String[] {focusName(FOCUS_COMBOS), "they hit you " + theirBestCombo + " times in a row: strafe, or jump as you're hit"};
			case FOCUS_RHYTHM:
				return new String[] {focusName(FOCUS_RHYTHM), "your hits came " + rhythmMs + " ms apart; they can be hit again every 500 ms"};
			case FOCUS_OPENING:
				return new String[] {focusName(FOCUS_OPENING), "come in at an angle, not straight at them"};
			default:
				break;
		}
		if (followUps >= 3 && sprintResets * 4 >= followUps * 3) {
			return new String[] {"Strong sprint resets", sprintResets + " of " + followUps + " follow-up hits had full knockback"};
		}
		if (bestCombo >= 4) {
			return new String[] {"Best combo " + bestCombo, "keep resetting sprint the same way"};
		}
		if (landed > taken) {
			return new String[] {"You out-hit them " + landed + " to " + taken, "keep the pressure on"};
		}
		return new String[] {"Close fight", "swing just as their hurt flash ends"};
	}
}
