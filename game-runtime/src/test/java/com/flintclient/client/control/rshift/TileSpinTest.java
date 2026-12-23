package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Home's Cosmetics card player: the slow turn by the clock, the drag, its throw, the slow turn's return and click vs drag. */
final class TileSpinTest {
	private static final long MS = 1_000_000L;
	private static final long START = 5_000 * MS;

	/** Runs frames every {@code stepMs} from {@code from} to {@code to}; the last yaw. */
	private static float run(TileSpin spin, long from, long to, long stepMs, boolean reduced) {
		float yaw = 0;
		for (long t = from; t <= to; t += stepMs * MS) {
			yaw = spin.yaw(t, reduced);
		}
		return yaw;
	}

	private static float turned(float from, float to) {
		return TileSpin.wrapSigned(to - from);
	}

	@Test
	void turnsOnceInNineSecondsWhateverTheFrameRate() {
		for (long step : new long[] {4, 7, 16, 33, 50}) {
			TileSpin spin = new TileSpin(155);
			spin.yaw(START, false);
			float after = run(spin, START + step * MS, START + 1000 * MS, step, false);
			// One second: 40 degrees at any frame rate.
			assertEquals(TileSpin.SPIN_SPEED, turned(155, after), 1.2F, "frame step " + step + " ms");
		}
		assertEquals(40.0F, TileSpin.SPIN_SPEED, 0.001F);
	}

	@Test
	void aStallNeverJumpsIt() {
		TileSpin spin = new TileSpin(0);
		spin.yaw(START, false);
		float yaw = spin.yaw(START + 5_000 * MS, false);
		assertEquals(TileSpin.SPIN_SPEED * TileSpin.MAX_STEP, yaw, 0.01F);
	}

	@Test
	void reducedMotionStandsStillButDragStillTurns() {
		TileSpin spin = new TileSpin(155);
		float yaw = run(spin, START, START + 3_000 * MS, 16, true);
		assertEquals(155, yaw, 0.001F);
		spin.press(100, START + 3_100 * MS);
		spin.drag(130, 300, START + 3_120 * MS);
		spin.release(START + 3_130 * MS);
		float after = run(spin, START + 3_140 * MS, START + 8_000 * MS, 16, true);
		// 30 units of a 300-unit card: 36 degrees back, and it stays there (no throw, no turn).
		assertEquals(TileSpin.wrap(155 - 36), after, 0.01F);
	}

	@Test
	void aSmallPressIsAClick() {
		TileSpin spin = new TileSpin(155);
		spin.yaw(START, false);
		spin.press(100, START);
		spin.drag(102, 300, START + 50 * MS);
		spin.drag(98, 300, START + 80 * MS);
		assertFalse(spin.dragging());
		assertTrue(spin.release(START + 100 * MS));
		// The player didn't move under the pointer.
		assertEquals(155, spin.yaw(START + 100 * MS, false), 0.001F);
	}

	@Test
	void aDragIsNotAClickAndTurnsByTheCardsWidth() {
		TileSpin spin = new TileSpin(100);
		spin.yaw(START, false);
		spin.press(50, START);
		spin.drag(60, 200, START + 16 * MS);
		assertTrue(spin.dragging());
		// 10 of 200 units: 18 degrees, right drag turns it back as in the wardrobe.
		assertEquals(82, spin.yaw(START + 16 * MS, false), 0.01F);
		spin.drag(50, 200, START + 300 * MS);
		assertFalse(spin.release(START + 400 * MS), "came back to where it started but it was a drag");
	}

	@Test
	void holdsStillWhilePressed() {
		TileSpin spin = new TileSpin(10);
		spin.yaw(START, false);
		spin.press(0, START);
		float yaw = run(spin, START, START + 2_000 * MS, 16, false);
		assertEquals(10, yaw, 0.001F);
	}

	@Test
	void aFlickKeepsSomeSpeedThatEasesOut() {
		TileSpin spin = new TileSpin(180);
		spin.yaw(START, false);
		spin.press(0, START);
		long t = START;
		// 2 units a frame at 60 fps on a 360-unit card: 120 degrees a second, backwards.
		for (int i = 1; i <= 10; i++) {
			t += 16 * MS;
			spin.drag(i * 2, 360, t);
			spin.yaw(t, false);
		}
		float atRelease = spin.yaw(t, false);
		spin.release(t + 5 * MS);
		float a = spin.yaw(t + 21 * MS, false);
		assertTrue(turned(atRelease, a) < -1.0F, "keeps turning the way it was thrown: " + turned(atRelease, a));
		float b = run(spin, t + 37 * MS, t + 1_701 * MS, 16, false);
		float c = run(spin, t + 1_717 * MS, t + 1_950 * MS, 16, false);
		// Eased out, and the slow turn hasn't started yet: still.
		assertEquals(0, turned(b, c), 0.05F);
		assertTrue(turned(atRelease, b) > -90.0F, "a gentle throw, not a whirl");
	}

	@Test
	void aSlowReleaseThrowsNothing() {
		TileSpin spin = new TileSpin(180);
		spin.yaw(START, false);
		spin.press(0, START);
		spin.drag(40, 360, START + 16 * MS);
		long t = START + 16 * MS + TileSpin.STILL_NANOS + 10 * MS;
		float held = spin.yaw(t, false);
		spin.release(t);
		assertEquals(held, spin.yaw(t + 16 * MS, false), 0.001F);
	}

	@Test
	void theSlowTurnComesBackGentlyTwoSecondsAfterRelease() {
		TileSpin spin = new TileSpin(0);
		spin.yaw(START, false);
		spin.press(0, START);
		spin.release(START + 100 * MS);
		long r = START + 100 * MS;
		assertEquals(0, spin.spinWeight(r + 1_900 * MS), 0.0001F);
		float early = spin.spinWeight(r + 2_100 * MS);
		float mid = spin.spinWeight(r + 2_600 * MS);
		float late = spin.spinWeight(r + 3_100 * MS);
		assertTrue(early > 0 && early < 0.1F, "eases in from rest: " + early);
		assertTrue(mid > early && late > mid && late < 1, "rises smoothly");
		assertEquals(1, spin.spinWeight(r + 3_300 * MS), 0.0001F);
		// Frame to frame the yaw never jumps while it comes back (no snap).
		float prev = spin.yaw(r, false);
		for (long t = r + 16 * MS; t < r + 5_000 * MS; t += 16 * MS) {
			float now = spin.yaw(t, false);
			float step = turned(prev, now);
			assertTrue(step >= 0 && step <= TileSpin.SPIN_SPEED * 0.017F + 0.001F, "step " + step);
			prev = now;
		}
	}

	@Test
	void yawStaysInOneTurn() {
		TileSpin spin = new TileSpin(350);
		spin.yaw(START, false);
		float yaw = run(spin, START, START + 30_000 * MS, 16, false);
		assertTrue(yaw >= 0 && yaw < 360);
		spin.press(0, START + 31_000 * MS);
		spin.drag(-1000, 100, START + 31_016 * MS);
		float y2 = spin.yaw(START + 31_016 * MS, false);
		assertTrue(y2 >= 0 && y2 < 360);
	}
}
