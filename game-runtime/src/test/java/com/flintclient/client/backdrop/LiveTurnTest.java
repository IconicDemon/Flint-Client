package com.flintclient.client.backdrop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The title's turn: by the clock, eased in, capped steps, frozen by a click, back to 0 after a glide or a world. */
class LiveTurnTest {
	private static final long MS = 1_000_000L;

	/** Runs the turn at 60 fps from {@code from} for {@code seconds}; returns the end time. */
	private static long run(LiveTurn t, long from, double seconds, boolean enabled, double speed) {
		long now = from;
		long end = from + (long) (seconds * 1e9);
		while (now < end) {
			now += 16_666_667L;
			t.advance(now, enabled, speed);
		}
		return now;
	}

	@Test
	void fullSpeedIsTheGamesTwoDegreesASecond() {
		LiveTurn t = new LiveTurn();
		long now = run(t, 1, LiveTurn.EASE_S + 0.5, true, 1);
		double before = t.theta();
		run(t, now, 10, true, 1);
		assertEquals(20.0, LiveTurn.wrap(t.theta() - before), 0.2);
	}

	@Test
	void panoramaSpeedScalesItAndZeroStopsIt() {
		LiveTurn half = new LiveTurn();
		long now = run(half, 1, LiveTurn.EASE_S + 0.5, true, 0.5);
		double before = half.theta();
		run(half, now, 10, true, 0.5);
		assertEquals(10.0, LiveTurn.wrap(half.theta() - before), 0.2);
		LiveTurn none = new LiveTurn();
		run(none, 1, 10, true, 0);
		assertEquals(0.0, none.theta(), 1e-9);
	}

	@Test
	void reducedMotionHoldsIt() {
		LiveTurn t = new LiveTurn();
		run(t, 1, 10, false, 1);
		assertEquals(0.0, t.theta(), 1e-9);
	}

	@Test
	void theEaseInHasNoJump() {
		LiveTurn t = new LiveTurn();
		long now = 1;
		t.advance(now, true, 1);
		double last = 0;
		double lastStep = 0;
		for (int i = 0; i < 400; i++) {
			now += 16_666_667L;
			double theta = t.advance(now, true, 1);
			double step = theta - last;
			// Never more than a full-speed frame, and the steps grow (or hold) smoothly.
			assertTrue(step <= LiveTurn.DEG_PER_SEC * 0.0167 + 1e-9, "step " + step);
			assertTrue(step >= lastStep - 1e-9, "slowed down at frame " + i);
			assertTrue(step - lastStep < 0.002, "jumped at frame " + i);
			last = theta;
			lastStep = step;
		}
	}

	@Test
	void aStallMovesItAtMostATenthOfASecond() {
		LiveTurn t = new LiveTurn();
		long now = run(t, 1, LiveTurn.EASE_S + 1, true, 1);
		double before = t.theta();
		t.advance(now + 5_000 * MS, true, 1);
		assertTrue(LiveTurn.wrap(t.theta() - before) <= LiveTurn.DEG_PER_SEC * LiveTurn.MAX_STEP_S + 1e-9);
	}

	@Test
	void itWrapsAt360() {
		LiveTurn t = new LiveTurn();
		run(t, 1, 200, true, 1);
		assertTrue(t.theta() >= 0 && t.theta() < 360, "theta " + t.theta());
		// 200 s at 2 degrees a second, less the ease-in's lost second and a quarter: 397.5 degrees, so 37.5 after a turn.
		assertEquals(37.5, t.theta(), 0.3);
	}

	@Test
	void aClickFreezesItAndAGlideBackResetsIt() {
		LiveTurn t = new LiveTurn();
		long now = run(t, 1, 10, true, 1);
		double at = t.theta();
		t.freeze();
		now = run(t, now, 5, true, 1);
		assertEquals(at, t.theta(), 1e-9);
		t.reset();
		assertEquals(0.0, t.theta(), 1e-9);
		t.resume();
		now = run(t, now, 0.2, true, 1);
		// Eased in again from 0: far less than full speed in the first fifth of a second.
		assertTrue(t.theta() < 0.05, "theta " + t.theta());
	}

	@Test
	void aWindowOverTheTitleKeepsTheAngle() {
		LiveTurn t = new LiveTurn();
		long now = run(t, 1, 10, true, 1);
		double at = t.theta();
		// Not painted for 3 s (a Flint window over the title, the Vanilla switch): it carries on from where it was.
		t.advance(now + 3_000 * MS, true, 1);
		assertTrue(LiveTurn.wrap(t.theta() - at) <= LiveTurn.DEG_PER_SEC * LiveTurn.MAX_STEP_S + 1e-9);
		assertTrue(t.theta() >= at);
	}

	@Test
	void callsInTheSameFrameHoldTheAngle() {
		LiveTurn t = new LiveTurn();
		long now = run(t, 1, 5, true, 1);
		double at = t.theta();
		t.advance(now + 100_000L, true, 1);
		assertEquals(at, t.theta(), 1e-12);
	}
}
