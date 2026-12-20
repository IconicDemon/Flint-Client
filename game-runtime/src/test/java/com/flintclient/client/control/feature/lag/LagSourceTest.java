package com.flintclient.client.control.feature.lag;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.function.LongPredicate;
import java.util.function.LongUnaryOperator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Lag Source's verdicts from a simulated session, a millisecond at a time: frames every 16 ms, packets as a server sends them,
 * the server's time update every second; then one thing goes wrong.
 */
class LagSourceTest {
	private static final long MS = 1_000_000L;
	private final long[] gc = {0};
	private LagSource lag;

	@BeforeEach
	void fresh() {
		NetPulse.reset();
		lag = new LagSource(() -> gc[0]);
	}

	/**
	 * Plays {@code fromMs..toMs}: a packet arrives on each millisecond {@code packet} says, the time update with game time
	 * {@code time} (or -1 for none) is handled, and a 16 ms frame ends every 16 ms.
	 */
	private void play(long fromMs, long toMs, LongPredicate packet, LongUnaryOperator time, boolean multiplayer) {
		for (long ms = fromMs; ms < toMs; ms++) {
			if (packet.test(ms)) {
				NetPulse.arrived(ms * MS);
			}
			long gameTime = time.applyAsLong(ms);
			if (gameTime >= 0) {
				lag.serverTime(gameTime, ms * MS);
			}
			if (ms % 16 == 0) {
				lag.frame(ms * MS, 16 * MS, true, multiplayer, 40, 20, 150);
			}
		}
	}

	/** A busy server (40 packets a second) that ticks on time: its time update every second, game time 20 ticks a second. */
	private static boolean busy(long ms) {
		return ms % 25 == 0;
	}

	private static long onTime(long ms) {
		return ms % 1000 == 0 ? ms / 50 : -1;
	}

	@Test
	void aShortStallThatEndsInARushIsTheConnection() {
		play(0, 3000, LagSourceTest::busy, LagSourceTest::onTime, true);
		// Nothing for 600 ms, then the held-up packets all at once (the time update among them), then back to normal.
		play(3000, 5000, ms -> ms >= 3600 && (ms < 3624 || busy(ms)), ms -> ms == 3610 ? 60 : ms > 3610 ? onTime(ms) : -1, true);
		assertEquals(1, lag.size());
		assertEquals(LagSource.CONNECTION, lag.kind(0));
		assertEquals(600, lag.value(0), 30);
	}

	@Test
	void aQuietSpellIsNoStall() {
		play(0, 3000, LagSourceTest::busy, LagSourceTest::onTime, true);
		// Everything around stops moving: one packet now and then, the time updates on time.
		play(3000, 8000, ms -> ms == 3600 || ms % 1000 == 0, LagSourceTest::onTime, true);
		assertEquals(0, lag.size());
	}

	@Test
	void aServerThatStoodStillIsTheServer() {
		play(0, 3000, LagSourceTest::busy, LagSourceTest::onTime, true);
		// The server froze for 3 s (too long to catch up its ticks): nothing arrives, then it goes on at its usual pace, its game
		// time 3 s behind.
		play(3000, 9500, ms -> ms >= 6000 && busy(ms), ms -> ms >= 7000 && ms % 1000 == 0 ? (ms - 3000) / 50 : -1, true);
		assertEquals(1, lag.size());
		assertEquals(LagSource.SERVER, lag.kind(0));
		assertEquals(3000, lag.value(0), 30);
	}

	@Test
	void aLongStallWhoseTimeCatchesUpIsTheConnection() {
		play(0, 3000, LagSourceTest::busy, LagSourceTest::onTime, true);
		// Nothing for 2 s, then the backlog with the two time updates held up in it, then normal.
		play(3000, 7000, ms -> ms >= 5000 && (ms < 5080 || busy(ms)), ms -> ms == 5005 ? 80 : ms == 5006 ? 100 : ms > 5006 ? onTime(ms) : -1,
			true);
		assertEquals(1, lag.size());
		assertEquals(LagSource.CONNECTION, lag.kind(0));
		assertEquals(2000, lag.value(0), 30);
	}

	@Test
	void yourOwnWorldStallingIsTheWorld() {
		play(0, 3000, LagSourceTest::busy, LagSourceTest::onTime, false);
		play(3000, 5000, ms -> ms >= 3500 && (ms < 3520 || busy(ms)), ms -> ms > 3500 ? onTime(ms) : -1, false);
		assertEquals(1, lag.size());
		assertEquals(LagSource.WORLD, lag.kind(0));
	}

	@Test
	void aLongFrameIsYourPcAndAGcPauseSaysSo() {
		play(0, 2000, LagSourceTest::busy, LagSourceTest::onTime, true);
		lag.frame(2400 * MS, 400 * MS, true, true, 40, 20, 150);
		assertEquals(LagSource.PC, lag.kind(0));
		assertEquals(400, lag.value(0));
		play(2400, 4000, LagSourceTest::busy, LagSourceTest::onTime, true);
		gc[0] += 300;
		lag.frame(4320 * MS, 320 * MS, true, true, 40, 20, 150);
		assertEquals(LagSource.MEMORY, lag.kind(0));
		assertEquals(300, lag.value(0));
		assertEquals(2, lag.size());
	}

	@Test
	void aPauseReadBeforeItsFrameEndedStillNamesThatFrame() {
		play(0, 2000, LagSourceTest::busy, LagSourceTest::onTime, true);
		// The game reads the counters mid-frame, after the pause; the frame's length comes in only with the next reading.
		gc[0] += 200;
		lag.frame(2016 * MS, 16 * MS, true, true, 40, 20, 150);
		lag.frame(2240 * MS, 224 * MS, true, true, 40, 20, 150);
		assertEquals(1, lag.size());
		assertEquals(LagSource.MEMORY, lag.kind(0));
		assertEquals(200, lag.value(0));
		// That pause is spent: the next long frame, with no pause of its own, is the PC's.
		play(2240, 4000, LagSourceTest::busy, LagSourceTest::onTime, true);
		lag.frame(4400 * MS, 400 * MS, true, true, 40, 20, 150);
		assertEquals(2, lag.size());
		assertEquals(LagSource.PC, lag.kind(0));
	}

	@Test
	void aPacketGapInsideAFrozenFrameIsNotTheConnection() {
		play(0, 3000, LagSourceTest::busy, LagSourceTest::onTime, true);
		// A stop-the-world pause holds every thread: the frame and the packets stop together.
		gc[0] += 500;
		lag.frame(3500 * MS, 500 * MS, true, true, 40, 20, 150);
		play(3500, 6000, ms -> ms < 3520 || busy(ms), ms -> ms == 3510 ? 60 : ms > 3510 ? onTime(ms) : -1, true);
		assertEquals(1, lag.size());
		assertEquals(LagSource.MEMORY, lag.kind(0));
	}

	@Test
	void nothingIsJudgedWhileAWorldLoads() {
		lag.worldChanged(0);
		lag.frame(1000 * MS, 900 * MS, true, true, 40, 20, 150);
		play(1000, 3000, LagSourceTest::busy, LagSourceTest::onTime, true);
		lag.frame(3400 * MS, 400 * MS, true, true, 40, 20, 150);
		assertEquals(0, lag.size());
	}

	@Test
	void pingJumpsAndSlowTicksAreNamed() {
		play(0, 2000, LagSourceTest::busy, LagSourceTest::onTime, true);
		lag.frame(2016 * MS, 16 * MS, true, true, 45, 20, 150);
		lag.frame(2032 * MS, 16 * MS, true, true, 210, 20, 150);
		assertEquals(LagSource.PING, lag.kind(0));
		assertEquals(210, lag.value(0));
		for (long s = 3; s <= 7; s++) {
			lag.frame(s * 1000 * MS, 16 * MS, true, true, 45, 14.2, 150);
		}
		assertEquals(LagSource.SERVER_SLOW, lag.kind(0));
		assertEquals(142, lag.value(0));
		assertEquals("running slow, 14.2 TPS", LagSource.what(lag.kind(0), lag.value(0)));
	}
}
