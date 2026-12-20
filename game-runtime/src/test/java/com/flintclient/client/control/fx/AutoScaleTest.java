package com.flintclient.client.control.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AutoScaleTest {
	private static final long FRAME = 1_000_000_000L / 400; // 400 fps

	/** A GPU-bound game: the frame time grows with the pixels drawn. */
	private static long frameAt(float scale, long nativeNanos) {
		return (long) (nativeNanos * scale * scale);
	}

	@Test
	void climbsWhileThereIsRoomAndNeverSettlesBelowTheTarget() {
		AutoScale a = new AutoScale();
		long now = 0;
		float scale = 1F;
		for (int i = 0; i < 400 * 60; i++) {
			long frame = frameAt(scale, FRAME);
			now += frame;
			scale = a.update(now, frame, 144);
		}
		// 400 fps native, 144 target: 1.5x (2.25x the pixels: ~178 fps) clears it with room, 2x (~100 fps) would not.
		assertEquals(1.5F, scale);
	}

	@Test
	void stepsDownWhenTheGameGetsHeavier() {
		AutoScale a = new AutoScale();
		long now = 0;
		float scale = 1F;
		for (int i = 0; i < 400 * 30; i++) {
			long frame = frameAt(scale, FRAME);
			now += frame;
			scale = a.update(now, frame, 144);
		}
		assertTrue(scale > 1F);
		// The world gets three times heavier: within a few seconds it is back at a scale that holds 144.
		for (int i = 0; i < 2000; i++) {
			long frame = frameAt(scale, FRAME * 3);
			now += frame;
			scale = a.update(now, frame, 144);
		}
		assertTrue(1e9 / frameAt(scale, FRAME * 3) >= 144 * 0.97 || scale == 1F, "scale " + scale);
	}

	@Test
	void withAFrameCapTheCardsTimeDecides() {
		AutoScale a = new AutoScale();
		long now = 0;
		float scale = 1F;
		long capped = 1_000_000_000L / 144;
		for (int i = 0; i < 144 * 60; i++) {
			now += capped;
			scale = a.update(now, capped, 144, frameAt(scale, 2_000_000L));
		}
		// 2 ms of world at native, 6.9 ms a frame at 144: 1.5x (4.5 ms) fits in 80% of it, 2x (8 ms) doesn't.
		assertEquals(1.5F, scale);
	}

	@Test
	void neverChangesWhileTheCameraTurns() {
		AutoScale a = new AutoScale();
		long now = 0;
		float scale = 1F;
		long capped = 1_000_000_000L / 144;
		float yaw = 0;
		for (int i = 0; i < 144 * 30; i++) {
			now += capped;
			yaw += 1F; // 144 degrees a second: a steady turn the whole time
			scale = a.update(now, capped, 144, frameAt(scale, 2_000_000L), yaw, 0F);
		}
		assertEquals(1F, scale, "no step up while turning");
		for (int i = 0; i < 144 * 2; i++) {
			now += capped;
			scale = a.update(now, capped, 144, frameAt(scale, 2_000_000L), yaw, 0F);
		}
		// Still for a moment: one change, straight to the largest scale that fits (1.5x), not 1.25x first.
		assertEquals(1.5F, scale);
	}

	@Test
	void changesAreFewAndFarBetween() {
		AutoScale a = new AutoScale();
		long now = 0;
		float scale = 1F;
		int changes = 0;
		long lastChange = -1;
		long shortest = Long.MAX_VALUE;
		for (int i = 0; i < 400 * 120; i++) {
			long frame = frameAt(scale, FRAME);
			now += frame;
			float next = a.update(now, frame, 144);
			if (next != scale) {
				if (lastChange >= 0) {
					shortest = Math.min(shortest, now - lastChange);
				}
				lastChange = now;
				changes++;
			}
			scale = next;
		}
		assertTrue(changes <= 2, "changes " + changes);
		assertTrue(shortest >= AutoScale.MIN_DWELL, "shortest gap " + shortest);
	}

	@Test
	void stepsDownInOneChange() {
		AutoScale a = new AutoScale();
		long now = 0;
		float scale = 1F;
		long capped = 1_000_000_000L / 144;
		for (int i = 0; i < 144 * 30; i++) {
			now += capped;
			scale = a.update(now, capped, 144, frameAt(scale, 1_000_000L));
		}
		assertEquals(2F, scale);
		// A fight: the world gets five times heavier, GPU-bound. Back to native in one change, not three.
		int changes = 0;
		for (int i = 0; i < 2000; i++) {
			long frame = Math.max(capped, frameAt(scale, 5_000_000L));
			now += frame;
			float next = a.update(now, frame, 144, frameAt(scale, 5_000_000L));
			if (next != scale) {
				changes++;
			}
			scale = next;
		}
		assertEquals(1F, scale);
		assertEquals(1, changes);
	}

	@Test
	void theComingScaleIsKnownAheadOnlyWhileCalm() {
		AutoScale a = new AutoScale();
		long now = 0;
		long capped = 1_000_000_000L / 144;
		float yaw = 0;
		for (int i = 0; i < 144; i++) {
			now += capped;
			yaw += 1F;
			a.update(now, capped, 144, 2_000_000L, yaw, 0F);
		}
		assertEquals(1F, a.upcoming(), "turning: nothing made ahead");
		for (int i = 0; i < 144 * 3; i++) {
			now += capped;
			a.update(now, capped, 144, 2_000_000L, yaw, 0F);
		}
		// Still, with room for 1.5x held 3 s: its target can be made now, before Auto changes to it (at 5 s).
		assertEquals(1F, a.scale());
		assertEquals(1.5F, a.upcoming());
	}

	@Test
	void aCardTimeAtABoundaryNeverFlipsThePlan() {
		AutoScale a = new AutoScale();
		long now = 0;
		long capped = 1_000_000_000L / 144;
		int flips = 0;
		float last = 1F;
		for (int i = 0; i < 144 * 4; i++) {
			now += capped;
			// 2x needs 4x the card time: around 1.39 ms native it sits right at 80% of a 144 fps frame.
			long gpu = (i / 36) % 2 == 0 ? 1_300_000L : 1_480_000L;
			a.update(now, capped, 144, gpu, 0F, 0F);
			float next = a.upcoming();
			if (next != last && last > 1F) {
				flips++;
			}
			last = next;
		}
		assertEquals(0, flips, "the scale headed for stays put");
	}

	@Test
	void aFrameRateHoveringAtTheTargetMakesNothingAhead() {
		AutoScale a = new AutoScale();
		long now = 0;
		for (int i = 0; i < 250 * 20; i++) {
			// A second at 260 fps, a second at 200 (target 250): the room never holds.
			long frame = (i / 250) % 2 == 0 ? 1_000_000_000L / 260 : 1_000_000_000L / 200;
			now += frame;
			a.update(now, frame, 250, 600_000L, 0F, 0F);
			assertEquals(1F, a.upcoming(), "at " + i);
		}
	}

	@Test
	void neverDrawsAtTheSoftQuarterStep() {
		// Card loads from light to heavy, capped at 144 and uncapped: Auto settles on 1x, 1.5x or 2x, never 1.25x (shrunk, its
		// uneven footprint left block textures softer than Minecraft's own picture).
		long capped = 1_000_000_000L / 144;
		for (long gpu = 500_000L; gpu <= 7_000_000L; gpu += 250_000L) {
			AutoScale a = new AutoScale();
			long now = 0;
			float scale = 1F;
			for (int i = 0; i < 144 * 40; i++) {
				now += capped;
				scale = a.update(now, Math.max(capped, frameAt(scale, gpu)), 144, frameAt(scale, gpu));
				assertTrue(scale != 1.25F && a.upcoming() != 1.25F, "card " + gpu + " ns: " + scale);
			}
			AutoScale free = new AutoScale();
			now = 0;
			scale = 1F;
			for (int i = 0; i < 400 * 40; i++) {
				long frame = frameAt(scale, gpu / 4);
				now += frame;
				scale = free.update(now, frame, 144);
				assertTrue(scale != 1.25F && free.upcoming() != 1.25F, "uncapped " + gpu + " ns: " + scale);
			}
		}
		// 3 ms of world at native, 6.9 ms a frame at 144: 1.25x (4.7 ms) would fit in 80% of it, 1.5x (6.75 ms) doesn't: native.
		AutoScale a = new AutoScale();
		long now = 0;
		float scale = 1F;
		for (int i = 0; i < 144 * 30; i++) {
			now += capped;
			scale = a.update(now, capped, 144, frameAt(scale, 3_000_000L));
		}
		assertEquals(1F, scale);
	}

	@Test
	void targetIsTheCapOrTheRefresh() {
		assertEquals(144, AutoScale.target(260, false, 144));
		assertEquals(144, AutoScale.target(260, false, 200));
		assertEquals(120, AutoScale.target(120, false, 200));
		assertEquals(60, AutoScale.target(260, true, 60));
		assertEquals(60, AutoScale.target(120, true, 60));
		assertEquals(60, AutoScale.target(260, false, 0));
	}
}
