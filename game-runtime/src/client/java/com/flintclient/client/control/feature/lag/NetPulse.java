package com.flintclient.client.control.feature.lag;

/**
 * When the server's packets reach this client, as the network thread receives them (before the game handles them, so a busy
 * game never looks like a quiet connection). Only packets for the game's own play listener are timed. Per packet: a clock read
 * and a few field writes; nothing allocated, nothing changed, nothing sent. The render thread takes the longest gap since it
 * last looked ({@link #takeGap}) and how many packets came in the rush right after a gap ({@link #burstAfter}): packets held up
 * on the way arrive all at once when the way clears, while a quiet spell ends with one or two. Lag Source's input.
 */
public final class NetPulse {
	/** A gap at least this long starts counting the rush after it. */
	static final long BIG_GAP_NS = 150_000_000L;
	/** Packets this soon after a gap's end are its rush. */
	static final long BURST_NS = 40_000_000L;

	private static volatile long last;
	private static volatile long worstGap;
	private static volatile long worstGapEnd;
	private static volatile long bigGapEnd;
	private static volatile int burst;
	private static volatile int count;

	private NetPulse() {
	}

	/** A packet for the game arrived at {@code now} ({@link System#nanoTime()}). Network thread (one writer). */
	public static void arrived(long now) {
		long prev = last;
		last = now;
		count++;
		if (prev != 0) {
			long gap = now - prev;
			if (gap > worstGap) {
				worstGap = gap;
				worstGapEnd = now;
			}
			if (gap >= BIG_GAP_NS) {
				bigGapEnd = now;
				burst = 1;
			} else if (now - bigGapEnd <= BURST_NS) {
				burst++;
			}
		}
	}

	/** A new world or server: the time since the last one's packets is no gap. */
	public static void reset() {
		last = 0;
		worstGap = 0;
		bigGapEnd = 0;
		burst = 0;
	}

	/** Packets received so far (wraps; differences only). */
	public static int count() {
		return count;
	}

	/** When the newest packet came ({@link System#nanoTime()}), or 0 before the first. */
	public static long last() {
		return last;
	}

	/** The longest gap between two packets since the last call (nanoseconds; 0: none yet), and resets it. {@link #gapEnd} says when it ended. */
	public static long takeGap() {
		long g = worstGap;
		worstGap = 0;
		return g;
	}

	/** When the gap {@link #takeGap} returned ended. */
	public static long gapEnd() {
		return worstGapEnd;
	}

	/**
	 * Packets that arrived within {@link #BURST_NS} of the gap that ended at {@code gapEnd} (the one that ended it included), or
	 * -1 when another gap has come since. Final once {@link #BURST_NS} has passed.
	 */
	public static int burstAfter(long gapEnd) {
		return bigGapEnd == gapEnd ? burst : -1;
	}
}
