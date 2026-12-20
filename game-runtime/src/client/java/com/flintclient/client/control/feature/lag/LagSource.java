package com.flintclient.client.control.feature.lag;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

/**
 * Lag Source: names what caused each hitch the moment it ends, from what the client measures anyway.
 * <ul>
 * <li><b>Your PC</b>: a frame took far longer than the ones around it. When Java's memory clean-up (a garbage collection pause,
 * read from the JVM's own counters) filled most of that frame, it says so: that is the PC's memory, not its graphics.</li>
 * <li><b>Connection</b>: nothing at all arrived from the server for a while ({@link NetPulse}, timed on the network thread), and
 * the server's own clock shows it kept ticking meanwhile (its game time, sent every second, caught up with real time): the
 * packets were held up on the way. Also a jump in the latency the server reports.</li>
 * <li><b>Server</b>: nothing arrived and the server's game time fell behind real time by about as long: the server itself stood
 * still. Also a tick rate that stays low (TPS from the same time updates).</li>
 * </ul>
 * A pause that stops every Java thread (a long garbage collection) stops the network thread too, so a packet gap inside a
 * frame hitch is the PC's, never the connection's. Nothing here asks the server anything or changes how the game runs. In
 * singleplayer the server is this PC's own built-in one. Platform-free; the HUD's frame driver feeds it. Render thread except
 * {@link NetPulse}.
 */
public final class LagSource {
	public static final LagSource SHARED = new LagSource();
	/** QA: judge frame times even with the window behind others (a QA game always is). */
	public static volatile boolean qaWatchAlways;

	/** What a verdict blames. */
	public static final byte PC = 1;
	public static final byte MEMORY = 2;
	public static final byte CONNECTION = 3;
	public static final byte PING = 4;
	public static final byte SERVER = 5;
	public static final byte SERVER_SLOW = 6;
	/** Singleplayer: the world's built-in server (which runs on this PC) stood still. */
	public static final byte WORLD = 7;
	/** Singleplayer: the world's built-in server keeps ticking slowly. */
	public static final byte WORLD_SLOW = 8;

	/** No verdicts this long after joining a world (loading spikes are expected) or after the game was paused. */
	static final long SETTLE_NS = 6_000_000_000L;
	static final long RESUME_NS = 1_500_000_000L;
	/** A frame this long is the game having been stopped (a sleep, a debugger), not a hitch. */
	static final long SUSPENDED_NS = 3_000_000_000L;
	/** A gap classified as the server's when its game time fell behind by at least this share of the gap. */
	static final double SERVER_SHARE = 0.5;
	/** How long a gap waits for the time updates after it before it is called the connection's. */
	static final long DECIDE_NS = 3_000_000_000L;
	/**
	 * A gap shorter than this can be a quiet spell (nothing near you moving; the time update comes only every second), so it counts
	 * as held up only when the packets it held came in a rush as it ended: at least {@link #MIN_RUSH}, and a quarter of what the
	 * stream's pace would have brought meanwhile. A longer one always outlasts a time update.
	 */
	static final long SURE_GAP_NS = 1_200_000_000L;
	static final int MIN_RUSH = 4;
	static final long TICK_NS = 50_000_000L;
	static final int KEEP = 16;
	/** Time updates remembered (one a second). */
	static final int TIMES = 8;

	private final long[] verdictAt = new long[KEEP];
	private final byte[] verdictKind = new byte[KEEP];
	private final int[] verdictValue = new int[KEEP];
	private int verdictNext;
	private int verdictCount;
	private final int[] counts = new int[9];
	private int revision;

	private double typicalNs = -1;
	private long settleUntil;
	private long pausedUntil;
	/** The last frame hitches (start, end), for telling a stop-the-world pause from a quiet connection. */
	private final long[] spikeStart = new long[8];
	private final long[] spikeEnd = new long[8];
	private int spikeNext;

	/** Packet rate (per second, smoothed) and the window it is counted in. */
	private double packetRate = -1;
	private int rateCount;
	private long rateAt;

	/** The server's latest time updates (game time, when handled), and the gap waiting to be judged by them. */
	private final long[] timeGame = new long[TIMES];
	private final long[] timeAt = new long[TIMES];
	private int timeNext;
	private int timeCount;
	private long pendingStart;
	private long pendingEnd;
	private double pendingRate;
	private boolean pendingLocal;
	private boolean pending;

	private int pingBaseline = -1;
	private boolean pingHigh;
	private int lastPing = -1;
	private int slowChecks;
	private boolean slowReported;
	private long slowCheckAt;

	private final Gc gc;
	private long gcMillis = -1;
	private long gcCarry;

	/** A Lag Source of its own, reading pauses from {@code gc} (tests; QA's cost measurement). */
	public LagSource(Gc gc) {
		this.gc = gc;
	}

	private LagSource() {
		this(Gc.jvm());
	}

	/** The JVM's total stop-the-world collection time in milliseconds (a counter), or -1 when it can't be read. */
	public interface Gc {
		long pauseMillis();

		/**
		 * The collectors' own counters, leaving out the ones that time whole cycles run beside the game (ZGC's and Shenandoah's
		 * "Cycles": not pauses). G1's "Concurrent GC" counter is kept: it times its remark and clean-up pauses.
		 */
		static Gc jvm() {
			List<GarbageCollectorMXBean> pausing = new ArrayList<>();
			try {
				for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
					String name = bean.getName();
					if (!name.contains("Cycles")) {
						pausing.add(bean);
					}
				}
			} catch (RuntimeException | Error e) {
				return () -> -1;
			}
			GarbageCollectorMXBean[] beans = pausing.toArray(new GarbageCollectorMXBean[0]);
			return () -> {
				long total = 0;
				for (GarbageCollectorMXBean bean : beans) {
					long t = bean.getCollectionTime();
					if (t > 0) {
						total += t;
					}
				}
				return total;
			};
		}
	}

	// ---------- what happens ----------

	/**
	 * One frame: it took {@code frameNs} and ended at {@code now}. {@code watching}: the window is in front and the game isn't
	 * paused (hitches are judged only then); {@code multiplayer}: on a server, not a world of your own; {@code latencyMs}: the
	 * latency the server reports (-1 unknown); {@code tps}: the server's measured tick rate (-1 unknown); {@code minHitchMs}:
	 * the shortest hitch worth naming.
	 */
	public void frame(long now, long frameNs, boolean watching, boolean multiplayer, int latencyMs, double tps, int minHitchMs) {
		long gcNow = gc.pauseMillis();
		long gcDelta = gcMillis < 0 || gcNow < 0 ? 0 : gcNow - gcMillis;
		gcMillis = gcNow;
		// A frame's length is known only once it has ended (a call later), but a pause inside it can show in the counters at
		// either reading: so a frame's share is what this reading and the one before saw.
		long gcWindow = gcDelta + gcCarry;
		gcCarry = gcDelta;
		if (!watching) {
			pausedUntil = now + RESUME_NS;
		}
		boolean judging = now >= settleUntil && now >= pausedUntil;
		long minHitchNs = minHitchMs * 1_000_000L;
		// Your PC: a frame far longer than the usual ones.
		if (frameNs > 0 && frameNs < SUSPENDED_NS) {
			if (typicalNs < 0) {
				typicalNs = frameNs;
			}
			boolean spike = frameNs >= minHitchNs && frameNs >= 3 * typicalNs;
			if (spike) {
				spikeStart[spikeNext] = now - frameNs;
				spikeEnd[spikeNext] = now;
				spikeNext = (spikeNext + 1) % spikeStart.length;
				if (judging) {
					long ms = frameNs / 1_000_000L;
					boolean memory = gcWindow * 2 >= ms && gcWindow >= 20;
					verdict(now, memory ? MEMORY : PC, (int) (memory ? Math.min(gcWindow, ms) : ms));
				}
				// This frame's pauses are spent: none of them is counted for the next.
				gcCarry = 0;
			} else if (frameNs < 2 * typicalNs || typicalNs < 1_000_000) {
				typicalNs += (frameNs - typicalNs) * 0.05;
			}
		}
		// The packets: the longest gap since the last frame, and how busy the stream is.
		int c = NetPulse.count();
		if (rateAt == 0) {
			rateAt = now;
			rateCount = c;
		} else if (now - rateAt >= 1_000_000_000L) {
			double rate = (c - rateCount) * 1.0E9 / (now - rateAt);
			packetRate = packetRate < 0 ? rate : packetRate + (rate - packetRate) * 0.3;
			rateAt = now;
			rateCount = c;
		}
		long gap = NetPulse.takeGap();
		if (gap > 0 && judging && !pending) {
			long end = NetPulse.gapEnd();
			long threshold = packetRate >= 15 ? Math.max(300_000_000L, minHitchNs * 2) : packetRate >= 3 ? 1_500_000_000L : 2_500_000_000L;
			if (gap >= threshold && gap < 60_000_000_000L && !insideSpike(end - gap, end)) {
				pending = true;
				pendingStart = end - gap;
				pendingEnd = end;
				pendingRate = Math.max(0, packetRate);
				pendingLocal = !multiplayer;
			}
		}
		if (pending) {
			decide(now);
		}
		// The latency the server reports jumping well above its usual.
		if (multiplayer && latencyMs > 0 && latencyMs != lastPing) {
			lastPing = latencyMs;
			if (pingBaseline < 0) {
				pingBaseline = latencyMs;
			} else if (!pingHigh && latencyMs >= pingBaseline + 80 && latencyMs * 10 >= pingBaseline * 16) {
				pingHigh = true;
				if (judging) {
					verdict(now, PING, latencyMs);
				}
			} else if (latencyMs <= pingBaseline + 30) {
				pingHigh = false;
				pingBaseline += (latencyMs - pingBaseline) / 4;
			}
		}
		// A server that keeps ticking slowly (checked once a second).
		if (now - slowCheckAt >= 1_000_000_000L) {
			slowCheckAt = now;
			if (tps >= 0 && tps < 17) {
				slowChecks++;
				if (slowChecks >= 3 && !slowReported && judging) {
					slowReported = true;
					verdict(now, multiplayer ? SERVER_SLOW : WORLD_SLOW, (int) Math.round(tps * 10));
				}
			} else if (tps >= 19 || tps < 0) {
				slowChecks = 0;
				slowReported = false;
			}
		}
	}

	/** The server's time update: its game time {@code gameTime}, handled at {@code now}. */
	public void serverTime(long gameTime, long now) {
		timeGame[timeNext] = gameTime;
		timeAt[timeNext] = now;
		timeNext = (timeNext + 1) % TIMES;
		timeCount = Math.min(timeCount + 1, TIMES);
		if (pending) {
			decide(now);
		}
	}

	/**
	 * Judges the gap waiting since {@link #pendingEnd}, once there's enough to go on.
	 * <ol>
	 * <li>A short gap without the rush of held-up packets at its end was a quiet spell: dropped.</li>
	 * <li>In your own world the built-in server is the only sender: the gap is it standing still.</li>
	 * <li>A short gap ending in a rush: the packets were held up on the way. (A server that freezes this briefly catches its ticks
	 * up as it resumes, which looks the same from here; the connection is by far the usual cause, and nothing arrived either way.)</li>
	 * <li>A longer one: the server's own clock decides. Its time updates are sent every second; measured from the last one before
	 * the gap, a server that stood still is behind by about the gap, while one whose updates were only held up on the way is back
	 * on time by the second update after it (the first may be one of the held-up ones).</li>
	 * </ol>
	 */
	private void decide(long now) {
		long gapNs = pendingEnd - pendingStart;
		int ms = (int) (gapNs / 1_000_000L);
		if (gapNs < SURE_GAP_NS) {
			if (now - pendingEnd < NetPulse.BURST_NS) {
				return;
			}
			int rush = NetPulse.burstAfter(pendingEnd);
			long expected = (long) (pendingRate * gapNs / 1.0E9);
			pending = false;
			if (rush >= Math.max(MIN_RUSH, expected / 4)) {
				verdict(now, pendingLocal ? WORLD : CONNECTION, ms);
			}
			return;
		}
		if (pendingLocal) {
			pending = false;
			verdict(now, WORLD, ms);
			return;
		}
		// The last update before the gap ended, and those after.
		int base = -1;
		int after = 0;
		int latest = -1;
		for (int i = 0; i < timeCount; i++) {
			int k = (timeNext - 1 - i + TIMES) % TIMES;
			if (timeAt[k] >= pendingEnd) {
				after++;
				if (latest < 0) {
					latest = k;
				}
			} else if (base < 0) {
				base = k;
			}
		}
		boolean behind = false;
		if (base >= 0 && latest >= 0 && timeGame[latest] >= timeGame[base]) {
			long behindNs = (timeAt[latest] - timeAt[base]) - (timeGame[latest] - timeGame[base]) * TICK_NS;
			behind = behindNs >= gapNs * SERVER_SHARE;
			if (!behind) {
				pending = false;
				verdict(now, CONNECTION, ms);
				return;
			}
			if (after >= 2) {
				pending = false;
				verdict(now, SERVER, ms);
				return;
			}
		}
		if (now - pendingEnd >= DECIDE_NS) {
			// Not enough updates came to judge by: nothing arrived, that much is sure; the server's clock, if it said anything, said behind.
			pending = false;
			verdict(now, behind ? SERVER : CONNECTION, ms);
		}
	}

	/** A world was joined or left: give it time to load before judging, and forget the last server's numbers. */
	public void worldChanged(long nowMs) {
		settleUntil = nowMs * 1_000_000L + SETTLE_NS;
		pending = false;
		timeCount = 0;
		pingBaseline = -1;
		pingHigh = false;
		lastPing = -1;
		slowChecks = 0;
		slowReported = false;
		packetRate = -1;
		rateAt = 0;
		NetPulse.reset();
	}

	private boolean insideSpike(long from, long to) {
		long gap = to - from;
		for (int i = 0; i < spikeStart.length; i++) {
			long overlap = Math.min(to, spikeEnd[i]) - Math.max(from, spikeStart[i]);
			if (spikeEnd[i] != 0 && overlap * 2 >= gap) {
				return true;
			}
		}
		return false;
	}

	private void verdict(long now, byte kind, int value) {
		verdictAt[verdictNext] = now;
		verdictKind[verdictNext] = kind;
		verdictValue[verdictNext] = value;
		verdictNext = (verdictNext + 1) % KEEP;
		verdictCount = Math.min(verdictCount + 1, KEEP);
		counts[kind]++;
		revision++;
	}

	// ---------- what the card reads ----------

	/** Bumped with every verdict. */
	public int revision() {
		return revision;
	}

	/** Verdicts kept (newest first by {@link #kind}(0)...). */
	public int size() {
		return verdictCount;
	}

	/** The {@code back}-th newest verdict's kind (0: the newest). */
	public byte kind(int back) {
		return verdictKind[(verdictNext - 1 - back + 2 * KEEP) % KEEP];
	}

	public int value(int back) {
		return verdictValue[(verdictNext - 1 - back + 2 * KEEP) % KEEP];
	}

	public long at(int back) {
		return verdictAt[(verdictNext - 1 - back + 2 * KEEP) % KEEP];
	}

	/** This session's verdicts of {@code kind}. */
	public int count(byte kind) {
		return counts[kind];
	}

	/** Who a verdict blames, in a word or two. */
	public static String who(byte kind) {
		return switch (kind) {
			case PC, MEMORY -> "Your PC";
			case CONNECTION, PING -> "Connection";
			case SERVER, SERVER_SLOW -> "Server";
			case WORLD, WORLD_SLOW -> "This world";
			default -> "";
		};
	}

	/** What happened, with its number: "frame took 240 ms", "nothing arrived for 0.8 s"... */
	public static String what(byte kind, int value) {
		return switch (kind) {
			case PC -> "a frame took " + value + " ms";
			case MEMORY -> "Java memory clean-up, " + value + " ms";
			case CONNECTION -> "nothing arrived for " + seconds(value);
			case PING -> "ping jumped to " + value + " ms";
			case SERVER -> "the server froze for " + seconds(value);
			case SERVER_SLOW -> "running slow, " + (value / 10) + "." + (value % 10) + " TPS";
			case WORLD -> "its built-in server stalled for " + seconds(value);
			case WORLD_SLOW -> "its built-in server is slow, " + (value / 10) + "." + (value % 10) + " TPS";
			default -> "";
		};
	}

	private static String seconds(int ms) {
		if (ms < 1000) {
			return ms + " ms";
		}
		int tenths = Math.round(ms / 100.0F);
		return tenths / 10 + "." + tenths % 10 + " s";
	}

	/** QA and tests: a verdict as the detectors would give it. */
	public void qaVerdict(byte kind, int value, long now) {
		verdict(now, kind, value);
	}
}
