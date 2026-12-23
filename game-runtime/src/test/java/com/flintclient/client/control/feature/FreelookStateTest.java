package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Freelook's smooth camera (FreelookState): the glide after the mouse is the same at 30, 60, 144 and 240 frames a second,
 * converges, and never passes where the mouse put the camera; the return turns back to the player's live view in a quarter of a
 * second, eased, the short way round; the pull out of and back into the head; the pitch's soft edge.
 */
class FreelookStateTest {
	private static final int[] RATES = {30, 60, 144, 240};
	private static final int OFF = 0;
	private static final int LIGHT = 1;
	private static final int SMOOTH = 2;
	private static final int CINEMATIC = 3;
	/** Mouse units (0.15 degrees each) for a turn of so many degrees. */
	private static final double UNITS_PER_DEGREE = 1 / 0.15;

	/** A hand on the mouse: degrees turned by time t (seconds): a sweep right, a pause, a sweep back left past the start. */
	private static double path(double t) {
		if (t < 0.5) {
			return 180 * t;
		}
		if (t < 2.0 / 3) {
			return 90;
		}
		if (t < 1.0) {
			return 90 - 360 * (t - 2.0 / 3);
		}
		return -30;
	}

	/** The camera's yaw at each sixth of a second for 2 s, at {@code fps}, the mouse following {@link #path}. */
	private static float[] run(int fps, int smoothness) {
		FreelookState f = new FreelookState();
		f.start(0, 0, false);
		float[] at = new float[13];
		int perSixth = fps / 6;
		double turned = 0;
		for (int frame = 1; frame <= fps * 2; frame++) {
			double t = frame / (double) fps;
			double want = path(t);
			f.turn((want - turned) * UNITS_PER_DEGREE, 0, false, false);
			turned = want;
			f.frame(1F / fps, smoothness);
			if (frame % perSixth == 0) {
				at[frame / perSixth] = f.yaw(0);
			}
		}
		return at;
	}

	@Test
	void theGlideIsTheSameAtAnyFrameRate() {
		for (int smoothness : new int[] {LIGHT, SMOOTH, CINEMATIC}) {
			float[] reference = run(240, smoothness);
			for (int fps : RATES) {
				float[] got = run(fps, smoothness);
				for (int i = 1; i < got.length; i++) {
					assertEquals(reference[i], got[i], 0.02, "smoothness " + smoothness + " at " + fps + " fps, " + i + "/6 s");
				}
			}
		}
	}

	@Test
	void theGlideMatchesTheExactCurve() {
		// A quick flick of 30 degrees, then nothing: e^(-t/tau) of it is left after t, at every frame rate.
		float tau = FreelookState.SMOOTHNESS_SECONDS[SMOOTH];
		for (int fps : RATES) {
			FreelookState f = new FreelookState();
			f.start(0, 0, false);
			f.frame(1F / fps, SMOOTH);
			f.turn(30 * UNITS_PER_DEGREE, 0, false, false);
			for (int frame = 1; frame <= fps / 6; frame++) {
				f.frame(1F / fps, SMOOTH);
			}
			// The flick is spread over its frame: after it, it follows e^(-t/tau) from the end of that frame.
			double dt = 1.0 / fps;
			double afterFlick = 30 - 30 * tau * -Math.expm1(-dt / tau) / dt;
			double expected = 30 - (30 - afterFlick) * Math.exp(-(1.0 / 6 - dt) / tau);
			assertEquals(expected, f.yaw(0), 0.01, fps + " fps");
		}
	}

	@Test
	void theGlideConvergesAndSettlesExactlyOnTheTarget() {
		for (int smoothness : new int[] {LIGHT, SMOOTH, CINEMATIC}) {
			for (int fps : RATES) {
				FreelookState f = new FreelookState();
				f.start(10, 0, false);
				f.turn(90 * UNITS_PER_DEGREE, -30 * UNITS_PER_DEGREE, false, false);
				float tau = FreelookState.SMOOTHNESS_SECONDS[smoothness];
				int frames = (int) Math.ceil(12 * tau * fps) + 2;
				for (int i = 0; i < frames; i++) {
					f.frame(1F / fps, smoothness);
				}
				assertEquals(100F, f.yaw(0), 0F, "settled on the target, smoothness " + smoothness + " at " + fps + " fps");
				assertEquals(-30F, f.pitch(0), 0F);
			}
		}
	}

	@Test
	void theGlideNeverOvershoots() {
		for (int smoothness : new int[] {LIGHT, SMOOTH, CINEMATIC}) {
			for (int fps : RATES) {
				FreelookState f = new FreelookState();
				f.start(0, 0, false);
				float target = 0;
				float last = 0;
				// The mouse sweeps right with uneven reports (a 125 Hz mouse at this frame rate), then stops.
				for (int frame = 1; frame <= fps * 2; frame++) {
					double t = frame / (double) fps;
					if (t < 0.6) {
						double units = Math.floor(t * 125) - Math.floor((frame - 1) / (double) fps * 125);
						f.turn(units * 8, 0, false, false);
						target += (float) (units * 8 * 0.15);
					}
					f.frame(1F / fps, smoothness);
					float yaw = f.yaw(0);
					assertTrue(yaw <= target + 1e-3F, "never past the target: " + yaw + " > " + target + " at " + fps + " fps");
					assertTrue(yaw >= last - 1e-3F, "never turns back: " + yaw + " < " + last + " at " + fps + " fps");
					last = yaw;
				}
				assertEquals(target, last, 1e-3F, "arrived at " + fps + " fps");
			}
		}
	}

	@Test
	void theGlideSmoothsAnUnevenMouse() {
		// A 125 Hz mouse at 144 fps: some frames get a report, some don't. Off steps with it; Smooth turns every frame, evenly.
		int fps = 144;
		for (int smoothness : new int[] {OFF, SMOOTH}) {
			FreelookState f = new FreelookState();
			f.start(0, 0, false);
			float last = 0;
			int still = 0;
			double worst = 0;
			double previousStep = -1;
			for (int frame = 1; frame <= fps; frame++) {
				double t = frame / (double) fps;
				double units = Math.floor(t * 125) - Math.floor((frame - 1) / (double) fps * 125);
				f.turn(units * 5, 0, false, false);
				f.frame(1F / fps, smoothness);
				float yaw = f.yaw(0);
				double step = yaw - last;
				last = yaw;
				if (frame > fps / 2) {
					still += step < 1e-4 ? 1 : 0;
					if (previousStep >= 0) {
						worst = Math.max(worst, Math.abs(step - previousStep));
					}
					previousStep = step;
				}
			}
			if (smoothness == OFF) {
				assertTrue(still > 0, "Off: frames without a report stand still");
			} else {
				assertEquals(0, still, "Smooth: every frame turns");
				assertTrue(worst < 0.1, "Smooth: frame-to-frame steps even, worst change " + worst + " degrees");
			}
		}
	}

	@Test
	void offFollowsTheMouseExactly() {
		FreelookState f = new FreelookState();
		f.start(45, 5, false);
		f.turn(30, -20, false, false);
		f.frame(1F / 60, OFF);
		assertEquals(49.5F, f.yaw(0), 1e-4F);
		assertEquals(2F, f.pitch(0), 1e-4F);
		f.turn(30, 20, true, true);
		f.frame(1F / 60, OFF);
		assertEquals(45F, f.yaw(0), 1e-4F, "inverted yaw");
		assertEquals(-1F, f.pitch(0), 1e-4F, "inverted pitch");
	}

	@Test
	void theReturnEasesBackToTheLiveViewInAQuarterSecond() {
		for (int fps : RATES) {
			FreelookState f = new FreelookState();
			f.start(0, 0, false);
			f.turn(120 * UNITS_PER_DEGREE, 40 * UNITS_PER_DEGREE, false, false);
			for (int i = 0; i < fps; i++) {
				f.frame(1F / fps, SMOOTH);
			}
			assertEquals(120F, f.yaw(0), 0F);
			f.release(false);
			assertFalse(f.held(), "the mouse is the player's again at once");
			f.turn(500, 0, false, false);
			float lastYaw = f.yaw(0);
			float lastPitch = f.pitch(0);
			int frames = 0;
			float atSixth = Float.NaN;
			while (!f.finished()) {
				f.frame(1F / fps, SMOOTH);
				frames++;
				float yaw = f.yaw(0);
				float pitch = f.pitch(0);
				assertTrue(yaw <= lastYaw && yaw >= 0, "turns back toward the view, never past it: " + yaw);
				assertTrue(pitch <= lastPitch && pitch >= 0, "pitch too: " + pitch);
				lastYaw = yaw;
				lastPitch = pitch;
				if (frames == fps / 6) {
					atSixth = yaw;
				}
				assertTrue(frames <= fps, "ends");
			}
			assertEquals(FreelookState.RETURN_SECONDS * fps, frames, 1.01, "a quarter of a second at " + fps + " fps");
			assertEquals(0F, f.yaw(0), 1e-3F, "on the player's view as it ends");
			// Ease-out: most of the way back in the first two thirds; the same at every frame rate.
			double t = (1.0 / 6) / FreelookState.RETURN_SECONDS;
			assertEquals(120 * Math.pow(1 - t, 3), atSixth, 0.01, fps + " fps");
			f.stop();
			assertFalse(f.active());
		}
	}

	@Test
	void theReturnFollowsAPlayerWhoTurnsMeanwhileAndGoesTheShortWayRound() {
		FreelookState f = new FreelookState();
		f.start(10, 0, false);
		f.turn(-40 * UNITS_PER_DEGREE, 0, false, false);
		f.frame(1F, OFF);
		assertEquals(-30F, f.yaw(0), 1e-4F);
		f.release(false);
		// The player's view is at 350 (the same as -10): the camera goes 20 degrees, not 340.
		float last = f.yaw(350);
		int i = 0;
		while (!f.finished()) {
			f.frame(1F / 60, SMOOTH);
			i++;
			assertTrue(i <= 16, "ends in a quarter of a second");
			float live = 350 + i * 0.5F;
			float yaw = f.yaw(live);
			assertTrue(yaw >= last - 1e-4F && yaw <= -10 + i * 0.5F + 1e-3F, "the short way: " + yaw);
			last = yaw;
		}
		assertEquals(-10 + i * 0.5F, f.yaw(350 + i * 0.5F), 1e-3F, "on the live view (mod 360)");
	}

	@Test
	void pressingAgainDuringTheReturnCarriesOnFromTheCamera() {
		FreelookState f = new FreelookState();
		f.start(0, 0, true);
		f.turn(90 * UNITS_PER_DEGREE, 0, false, false);
		for (int i = 0; i < 60; i++) {
			f.frame(1F / 60, SMOOTH);
		}
		f.release(true);
		for (int i = 0; i < 6; i++) {
			f.frame(1F / 60, SMOOTH);
		}
		float yaw = f.yaw(0);
		float distance = f.distance(4);
		assertTrue(yaw > 0 && yaw < 90);
		f.start(0, 0, true);
		assertTrue(f.held());
		assertEquals(yaw, f.yaw(0), 1e-4F, "no jump");
		assertEquals(distance, f.distance(4), 1e-4F, "no jump in distance");
		for (int i = 0; i < 30; i++) {
			f.frame(1F / 60, SMOOTH);
		}
		assertEquals(4F, f.distance(4), 1e-4F, "back out");
	}

	@Test
	void pressPullsOutOfTheHeadAndReleasePullsBackIn() {
		FreelookState f = new FreelookState();
		f.start(0, 0, true);
		assertEquals(FreelookState.NEAR, f.distance(4), 1e-4F, "starts just behind the head");
		float last = f.distance(4);
		for (int i = 0; i < 60; i++) {
			f.frame(1F / 60, SMOOTH);
			float d = f.distance(4);
			assertTrue(d >= last && d <= 4, "pulls out steadily: " + d);
			last = d;
		}
		assertEquals(4F, last, 1e-4F);
		f.release(true);
		while (!f.finished()) {
			f.frame(1F / 60, SMOOTH);
			float d = f.distance(4);
			assertTrue(d <= last && d >= FreelookState.NEAR - 1e-4F, "pulls in steadily: " + d);
			last = d;
		}
		assertEquals(FreelookState.NEAR, last, 1e-4F, "at the head as first person comes back");

		FreelookState third = new FreelookState();
		third.start(0, 0, false);
		assertEquals(4F, third.distance(4), 0F, "already in third person: no pull");
		third.release(false);
		third.frame(0.1F, SMOOTH);
		assertEquals(4F, third.distance(4), 0F, "back to third person: no pull");
		assertEquals(1.5F, new FreelookState().distance(1.5F), 0F, "off: Minecraft's own");
		FreelookState close = new FreelookState();
		close.start(0, 0, true);
		assertEquals(0.3F, close.distance(0.3F), 1e-6F, "never further than the set distance");
	}

	@Test
	void thePitchHasASoftEdge() {
		assertEquals(30F, FreelookState.softPitch(20, 10), 1e-5F, "far from the edge: as the mouse moves");
		assertEquals(-60F, FreelookState.softPitch(-50, -10), 1e-5F);
		float edge = 90 - FreelookState.SOFT_ZONE;
		assertEquals(edge, FreelookState.softPitch(edge - 5, 5), 1e-4F, "up to the zone: linear");
		float in = FreelookState.softPitch(edge, 6);
		assertTrue(in > edge && in < edge + 6, "inside the zone: slower than the mouse: " + in);
		float p = 0;
		float lastStep = Float.MAX_VALUE;
		for (int i = 0; i < 400; i++) {
			float next = FreelookState.softPitch(p, 1);
			assertTrue(next <= 90F, "never past straight down");
			assertTrue(next >= p, "keeps going");
			if (p > edge + 0.5F) {
				assertTrue(next - p <= lastStep + 1e-5F, "slowing down");
			}
			lastStep = next - p;
			p = next;
		}
		assertTrue(p > 89.9F, "reaches straight down: " + p);
		assertEquals(p - 10, FreelookState.softPitch(p, -10), 1e-4F, "turning away is immediate");
		// Continuous: a turn split in two lands where the turn in one does.
		assertEquals(FreelookState.softPitch(70, 15), FreelookState.softPitch(FreelookState.softPitch(70, 7), 8), 1e-3F);
		assertEquals(-FreelookState.softPitch(70, 15), FreelookState.softPitch(-70, -15), 1e-5F, "the same upward");
	}

	@Test
	void theEasesAreMonotonic() {
		float lastOut = 0;
		float lastInOut = 0;
		for (int i = 0; i <= 100; i++) {
			float t = i / 100F;
			float out = FreelookState.easeOut(t);
			float inOut = FreelookState.easeInOut(t);
			assertTrue(out >= lastOut && out <= 1);
			assertTrue(inOut >= lastInOut && inOut <= 1);
			lastOut = out;
			lastInOut = inOut;
		}
		assertEquals(1F, lastOut, 0F);
		assertEquals(1F, lastInOut, 0F);
		assertEquals(-10F, FreelookState.wrapDegrees(350), 0F);
		assertEquals(170F, FreelookState.wrapDegrees(-190), 0F);
		assertEquals(-180F, FreelookState.wrapDegrees(180), 0F);
	}

	@Test
	void aHitchDoesNotLeapTheCamera() {
		FreelookState f = new FreelookState();
		f.start(0, 0, false);
		f.turn(90 * UNITS_PER_DEGREE, 0, false, false);
		f.frame(2F, CINEMATIC);
		assertTrue(f.yaw(0) < 90F, "a 2 s frame counts as " + FreelookState.MAX_STEP + " s");
	}
}
