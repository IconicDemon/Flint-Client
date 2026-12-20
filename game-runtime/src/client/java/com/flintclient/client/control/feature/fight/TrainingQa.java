package com.flintclient.client.control.feature.fight;

import com.flintclient.client.control.feature.Features;
import com.flintclient.client.control.feature.lag.LagSource;

/**
 * QA tours' handles on Fight Review, Fight Progress and Lag Source ({@code call com.flintclient.client.control.feature.fight.TrainingQa.METHOD}):
 * a fight played out through the same log the game feeds (with its times in the recent past, so it ends at once), real hitches
 * for Lag Source to name, and what each engine holds now. Dev tours only; nothing here runs in play.
 */
public final class TrainingQa {
	private TrainingQa() {
	}

	/**
	 * A 1v1 against a player called {@code name}, won just now: 13 hits landed with steady clicking and mostly sprint-reset
	 * follow-ups, 5 taken. Goes through the shared log as the version layer's events would.
	 */
	public static String fight(String name) {
		FightLog log = FightLog.SHARED;
		long now = Features.nowMs();
		long t0 = now - FightLog.END_MS - 12_000;
		int opponent = 9_000_001;
		long t = t0;
		// Clicks every 90 ms from the start to the last hit.
		log.frame(t - 1, true);
		for (int i = 0; i < 20; i++) {
			long swing = t;
			for (long c = swing - 270; c <= swing; c += 90) {
				log.click(c);
			}
			// Sprint off and on again (a W-tap) 340 ms after the previous swing on most hits; four lazy ones.
			boolean resetThisTime = i % 5 != 3;
			log.frame(swing - 400, false);
			if (resetThisTime) {
				log.frame(swing - 220, true);
			}
			log.swing(opponent, swing);
			if (i == 6 || i == 7 || i == 12 || i == 13 || i == 17) {
				log.hurt(swing + 120);
			} else if (i != 9 && i != 15) {
				log.landed(opponent, true, swing + 60);
			}
			log.swing(opponent, swing + 200);
			if (i == 2) {
				log.sawName(opponent, name);
			}
			t += 560;
		}
		// The last hit was the kill.
		log.killed(opponent, t - 560 + 60);
		log.frame(now, false);
		FightReport r = log.latest();
		return r == null ? "no review" : describe(r);
	}

	/**
	 * {@code n} fights against different players, played through the shared log back to back in the recent past, the player
	 * getting better from the first to the last (sprint resets from about one follow-up in three to nearly all, fewer hits taken,
	 * tighter combos; some early ones lost). Fight Progress keeps them as it keeps real ones. Returns the trend it now shows.
	 */
	public static String season(int n) {
		FightLog log = FightLog.SHARED;
		long now = Features.nowMs();
		long span = 14 * 860 + FightLog.END_MS + 1500;
		long t = now - n * span - 1000;
		for (int k = 0; k < n; k++) {
			float skill = n == 1 ? 1 : k / (float) (n - 1);
			int opponent = 9_100_000 + k;
			long gap = 560 + Math.round((1 - skill) * 300);
			boolean win = skill > 0.45F || k % 3 == 1;
			log.frame(t - 1, true);
			long last = t;
			for (int i = 0; i < 14; i++) {
				long swing = t + i * gap;
				for (long c = swing - 270; c <= swing; c += 90) {
					log.click(c + (i * 7 + k * 3) % 23);
				}
				log.frame(swing - 400, false);
				if ((k * 31 + i * 17) % 10 < Math.round(10 * (0.3F + 0.65F * skill))) {
					log.frame(swing - 220, true);
				}
				log.swing(opponent, swing);
				if ((k * 7 + i * 13) % 10 < Math.round(10 * (0.5F - 0.35F * skill))) {
					log.hurt(swing + 120);
				} else {
					log.landed(opponent, true, swing + 60);
				}
				if (i == 1) {
					log.sawName(opponent, "Rival" + (k + 1));
				}
				last = swing;
			}
			if (win) {
				log.killed(opponent, last + 60);
			}
			t = last + FightLog.END_MS + 1500;
			log.frame(t - 500, false);
		}
		log.frame(now, false);
		return progress();
	}

	/** What Fight Progress shows now. */
	public static String progress() {
		FightHistory h = FightHistory.SHARED;
		FightHistory.Summary s = h.summary();
		return String.format(java.util.Locale.ROOT, "progress loaded=%s kept=%d recent=%d before=%d won=%d/%d resets=%.2f/%.2f combo=%.1f/%.1f "
			+ "rhythm=%d/%d trade=%.2f/%.2f spread=%d/%d focus=%s (%d) bars=%d", h.loaded(), s.total, s.recent, s.before, s.wins, s.winsBefore,
			s.resets, s.resetsBefore, s.combo, s.comboBefore, s.rhythmMs, s.rhythmMsBefore, s.trade, s.tradeBefore, s.spreadPct,
			s.spreadPctBefore, FightReport.focusName(s.focus), s.focusFights, s.bars.length);
	}

	/** Forgets Fight Progress's fights (a tour starts from none). */
	public static String forget() {
		FightHistory.SHARED.clear();
		return "progress cleared";
	}

	/**
	 * What the engines cost per frame on this thread: {@code n} frames of the fight log's sprint check and Lag Source's frame step
	 * (the garbage collectors' counters read, the packet gap taken, every comparison), on instances of their own so the game's are
	 * untouched; nanoseconds and bytes allocated per frame.
	 */
	public static String bench(int n) {
		com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
		FightLog log = new FightLog();
		LagSource lag = new LagSource(LagSource.Gc.jvm());
		long t0 = System.nanoTime();
		for (int i = 0; i < 20_000; i++) {
			log.frame(i, (i & 64) != 0);
			lag.frame(t0 + i * 16_000_000L, 16_000_000L, true, true, 40, 20, 150);
		}
		long bytes = mx.getCurrentThreadAllocatedBytes();
		long start = System.nanoTime();
		for (int i = 0; i < n; i++) {
			log.frame(20_000 + i, (i & 64) != 0);
			lag.frame(t0 + (20_000L + i) * 16_000_000L, 16_000_000L, true, true, 40, 20, 150);
		}
		long ns = System.nanoTime() - start;
		bytes = mx.getCurrentThreadAllocatedBytes() - bytes;
		return String.format(java.util.Locale.ROOT, "bench frames=%d ns/frame=%.1f bytes/frame=%.3f", n, ns / (double) n, bytes / (double) n);
	}

	/** What the last review says. */
	public static String last() {
		FightReport r = FightLog.SHARED.latest();
		return r == null ? "none" : describe(r);
	}

	private static String describe(FightReport r) {
		String[] tip = r.tip();
		return "review vs=" + r.opponentName + " player=" + r.opponentPlayer + " won=" + r.won + " landed=" + r.landed + " taken=" + r.taken
			+ " best=" + r.bestCombo + " theirs=" + r.theirBestCombo + " first=" + r.firstHit + " resets=" + r.sprintResets + "/" + r.followUps
			+ " resetMs=" + r.resetMs + " clicks=" + r.clicks + " cps=" + r.cps + " spread=" + r.cpsSpread + " rhythm="
			+ r.rhythmMs + " marks=" + r.marks.length + " tip=" + tip[0] + " | " + tip[1];
	}

	/** Lag Source judges frame times with the window behind (a QA game always is): {@code on} or off. */
	public static String watch(String on) {
		LagSource.qaWatchAlways = on.equals("on");
		return "lag source watches with the window behind: " + LagSource.qaWatchAlways;
	}

	/** Holds the game's thread for {@code ms}: a real hitch of the PC's own. */
	public static String hitch(int ms) throws InterruptedException {
		Thread.sleep(ms);
		return "slept " + ms + " ms";
	}

	/** A full garbage collection now: a real stop-the-world pause. */
	public static String gc() {
		byte[][] junk = new byte[256][];
		for (int i = 0; i < junk.length; i++) {
			junk[i] = new byte[256 * 1024];
		}
		LagSource.Gc counters = LagSource.Gc.jvm();
		long paused = counters.pauseMillis();
		long before = System.nanoTime();
		System.gc();
		return "gc " + (System.nanoTime() - before) / 1_000_000 + " ms, paused " + (counters.pauseMillis() - paused) + " ms (" + junk.length + " blocks)";
	}

	/** A verdict as the detectors would give it: kind 1 PC, 2 memory, 3 connection, 4 ping, 5 server, 6 slow server, 7 world. */
	public static String verdict(int kind, int value) {
		LagSource.SHARED.qaVerdict((byte) kind, value, System.nanoTime());
		return "verdict " + LagSource.who((byte) kind) + ": " + LagSource.what((byte) kind, value);
	}

	/** Whether the packet hook runs on this line: the packets it has timed (0 means Lag Source can't see the connection). */
	public static String net() {
		long last = com.flintclient.client.control.feature.lag.NetPulse.last();
		return "net packets=" + com.flintclient.client.control.feature.lag.NetPulse.count() + " lastAgoMs="
			+ (last == 0 ? -1 : (System.nanoTime() - last) / 1_000_000L);
	}

	/** Lag Source's newest verdicts and this session's counts. */
	public static String lag() {
		LagSource l = LagSource.SHARED;
		StringBuilder b = new StringBuilder("lag verdicts=" + l.size());
		for (int i = 0; i < Math.min(4, l.size()); i++) {
			b.append(" [").append(LagSource.who(l.kind(i))).append(": ").append(LagSource.what(l.kind(i), l.value(i))).append(']');
		}
		return b.toString();
	}

	/** Fight Highlights: what the last highlight came to. */
	public static String highlights() {
		return com.flintclient.client.control.recap.AutoHighlights.qaLast();
	}
}
