package com.flintclient.client.control.feature;

import java.time.LocalTime;

/**
 * Time Changer's clock, the same on every line: the time of day your sky is drawn at (a fixed hour, the real-world clock, or a
 * clock running at a speed of its own), moved by the time keys, and the day it falls on (the world's own, or one chosen for its
 * moon phase). Only what the sky, light and fog read is changed; the world's real time is never touched. Platform-free.
 */
public final class SkyClock {
	/** Ticks in a Minecraft day; tick 0 is 6:00, 6000 noon. */
	public static final long DAY = 24000;
	/** Time source choices. */
	public static final int FIXED = 0;
	public static final int REAL = 1;
	public static final int RUNNING = 2;
	/** How fast a held time key moves the clock: a sixth of a day a second. */
	public static final double KEY_TICKS_PER_SECOND = 4000;

	/** What the time keys added, in ticks (this session only). */
	private double offset;
	/** When {@link #keys} last looked (0: never). */
	private long keysAt;

	/**
	 * The time of day (0 to 23999) for {@code source}: {@code hour}:00 when fixed, {@code now} for the real-world clock, or
	 * {@code millis} of wall time at {@code speed} times Minecraft's own pace (20 ticks a second) when running.
	 */
	public static long timeOfDay(int source, int hour, LocalTime now, int speed, long millis) {
		long ticks = switch (source) {
			case REAL -> (now.getHour() - 6) * 1000L + now.getMinute() * 1000L / 60;
			case RUNNING -> Math.round(millis / 50.0 * Math.max(1, speed) % DAY);
			default -> (hour - 6) * 1000L;
		};
		return Math.floorMod(ticks, DAY);
	}

	/** Moon phase choice for the real sky's moon (after the world's and the eight fixed phases). */
	public static final int REAL_MOON = 9;
	/** Days from new moon to new moon (the mean synodic month). */
	static final double SYNODIC_DAYS = 29.530588853;
	/** A new moon: 2000-01-06 18:14 UTC, in epoch milliseconds. */
	static final long NEW_MOON_MILLIS = 947182440000L;

	/**
	 * The moon phase in the real sky at {@code millis} (epoch milliseconds), as Minecraft counts phases: 0 full, 2 last quarter,
	 * 4 new, 6 first quarter (the nearest of the eight).
	 */
	public static int realMoonPhase(long millis) {
		double age = (millis - NEW_MOON_MILLIS) / 86_400_000.0 / SYNODIC_DAYS;
		double fraction = age - Math.floor(age);
		return (int) ((Math.round(fraction * 8) + 4) % 8);
	}

	/** {@link #ticks(long, long, int, long)} now. */
	public static long ticks(long vanilla, long timeOfDay, int moon) {
		return ticks(vanilla, timeOfDay, moon, System.currentTimeMillis());
	}

	/**
	 * The clock the sky reads: {@code timeOfDay} on the world's own day ({@code moon} 0, so its moon phase stays), on the
	 * first day with moon phase {@code moon - 1} (0 full, 4 new, as Minecraft counts them), or ({@link #REAL_MOON}) on the day
	 * with the real sky's phase at {@code millis}.
	 */
	public static long ticks(long vanilla, long timeOfDay, int moon, long millis) {
		long day = moon <= 0 ? Math.floorDiv(vanilla, DAY) : moon == REAL_MOON ? realMoonPhase(millis) : Math.min(moon, 8) - 1;
		return day * DAY + Math.floorMod(timeOfDay, DAY);
	}

	/** The time keys held now (called as the sky is worked out): moves this session's offset by the time since the last look. */
	public void keys(boolean forward, boolean back, long nanos) {
		long last = keysAt;
		keysAt = nanos;
		if (forward == back || last == 0) {
			return;
		}
		double seconds = Math.min(0.1, Math.max(0, (nanos - last) / 1e9));
		offset = (offset + (forward ? 1 : -1) * seconds * KEY_TICKS_PER_SECOND) % DAY;
	}

	/** What the time keys added so far, in ticks. */
	public long offset() {
		return Math.round(offset);
	}
}
