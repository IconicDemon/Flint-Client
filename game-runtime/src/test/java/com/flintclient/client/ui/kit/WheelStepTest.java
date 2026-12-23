package com.flintclient.client.ui.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The one wheel feel (owner 12-21: "very slow scroll" in places): a notch moves a ninth of the window everywhere, eased to in
 * about 100 ms by the clock, fast notches add up, fine deltas pass straight through, and every engine (1.8.9's LWJGL 2 at 120 a
 * notch, the newer lines at 1.0) hands over the same notches.
 */
class WheelStepTest {
	/** The screens a wheel can turn in: Flint's kit screens at 1080p Small / Medium / Large, 720p, 1440p and 4K, and an old menu. */
	private static final float[][] SCREENS = {
		{1080, 1.5F}, {1080, 2}, {1080, 2.5F}, {720, 1}, {720, 1.5F}, {1440, 2.5F}, {2160, 4}, {1080, 3.7F},
	};

	@Test
	void aNotchIsANinthOfTheWindowOnEveryScreen() {
		for (float[] s : SCREENS) {
			float windowPx = s[0];
			float unitScale = s[1];
			float uiHeight = windowPx / unitScale;
			float notchPx = WheelStep.notchFor(uiHeight) * unitScale;
			assertEquals(windowPx / 9, notchPx, 0.01F, "window " + windowPx + " px at " + unitScale + " px a unit");
		}
		assertEquals(60, WheelStep.notchFor(540), 1e-4F, "60 kit units at 1080p (Medium)");
		assertEquals(WheelStep.NOTCH, WheelStep.notchFor(0), 1e-6F, "no screen: the kit's 60");
	}

	@Test
	void theOldDsScrollStepWasAFifthOfThat() {
		// The Mods grid, a mod page and Settings used 12 units a notch (24 px at 1080p): the "slow" places.
		assertTrue(WheelStep.notchFor(540) >= 12 * 4.9F);
	}

	@Test
	void everyEngineHandsOverTheSameNotches() {
		// 1.8.9: LWJGL 2 counts 120 a notch on Windows, macOS and Linux; the newer engines give 1.0 a notch.
		assertEquals(1.0, WheelStep.fromLwjgl2(120), 1e-9);
		assertEquals(-1.0, WheelStep.fromLwjgl2(-120), 1e-9);
		assertEquals(-2.0, WheelStep.fromLwjgl2(-240), 1e-9, "two notches in one event stay two");
		assertEquals(0.25, WheelStep.fromLwjgl2(30), 1e-9, "a high-resolution wheel's quarter step stays a quarter");
		float modern = WheelStep.distance(-1.0, 60, 400);
		float legacy = WheelStep.distance(WheelStep.fromLwjgl2(-120), 60, 400);
		assertEquals(modern, legacy, 1e-6F, "one notch moves the same on 1.8.9 as on 26.4.1 and 1.21.11");
		assertEquals(60, modern, 1e-6F, "down the content");
	}

	@Test
	void fineDeltasAreTold() {
		assertFalse(WheelStep.fine(1.0));
		assertFalse(WheelStep.fine(-1.0));
		assertFalse(WheelStep.fine(3.0));
		assertTrue(WheelStep.fine(0.1));
		assertTrue(WheelStep.fine(-0.25));
		assertTrue(WheelStep.fine(1.5));
		assertFalse(WheelStep.fine(0));
	}

	@Test
	void aShortViewNeverJumpsPastItself() {
		assertEquals(60, WheelStep.distance(-1, 60, 300), 1e-6F);
		assertEquals(40, WheelStep.distance(-1, 60, 50), 1e-6F, "at most 80 % of a 50-unit list");
	}

	@Test
	void oneNotchArrivesInAboutAHundredMillisecondsAtAnyFrameRate() {
		for (int fps : new int[] {30, 60, 144, 240, 360}) {
			ScrollModel model = new ScrollModel();
			model.setSizes(2000, 400);
			WheelStep.apply(model, -1, 60, 400, false);
			assertEquals(60, model.target(), 1e-4F, "the target moves on the notch's frame");
			float frame = 1.0F / fps;
			float at90 = run(model, frame, 0.090F);
			float at120 = run(model, frame, 0.030F);
			assertTrue(at90 >= 60 * 0.93F, fps + " FPS: " + at90 + " after 90 ms");
			assertTrue(at120 >= 60 * 0.97F, fps + " FPS: " + at120 + " after 120 ms");
			assertTrue(model.offset() <= 60 + 1e-4F, "never past the target (no bounce)");
		}
	}

	@Test
	void aNotchMovesTheViewOnItsOwnFrame() {
		ScrollModel model = new ScrollModel();
		model.setSizes(2000, 400);
		WheelStep.apply(model, -1, 60, 400, false);
		assertEquals(60 * WheelStep.EVENT_LEAD, model.offset(), 1e-4F, "a quarter of the notch on the wheel's frame (review 12-22)");
		assertTrue(model.offset() < model.target(), "the rest eases in by the clock");
	}

	@Test
	void aFastFlickAddsUpAndNeverLagsBehind() {
		ScrollModel model = new ScrollModel();
		model.setSizes(4000, 400);
		float frame = 1.0F / 144;
		// Five notches 16 ms apart.
		for (int i = 0; i < 5; i++) {
			WheelStep.apply(model, -1, 60, 400, false);
			run(model, frame, 0.016F);
		}
		assertEquals(300, model.target(), 1e-4F, "five notches are five notches");
		float lag = model.target() - model.offset();
		assertTrue(lag < 60 * 1.5F, "at most a notch and a half behind the wheel: " + lag);
		run(model, frame, 0.120F);
		assertEquals(300, model.offset(), 3F, "within 1 % of the flick 120 ms after the last notch");
	}

	@Test
	void aFineDeltaMovesAtOnceAndEndsClampWithoutBounce() {
		ScrollModel model = new ScrollModel();
		model.setSizes(1000, 400);
		WheelStep.apply(model, -0.2, 60, 400, true);
		assertEquals(12, model.offset(), 1e-4F, "a trackpad's 0.2 notch moves 12 units on that frame");
		WheelStep.apply(model, -100, 60, 400, false);
		assertEquals(600, model.target(), 1e-4F, "clamped at the end");
		run(model, 1.0F / 60, 1.0F);
		assertEquals(600, model.offset(), 1e-4F);
		WheelStep.apply(model, -1, 60, 400, false);
		assertEquals(600, model.target(), 1e-4F, "no push past the end");
	}

	@Test
	void theFrameStepIsCapped() {
		assertEquals(WheelStep.follow(0.1F), WheelStep.follow(2.0F), 1e-6F, "a stall never jumps further than 0.1 s");
		assertEquals(0, WheelStep.follow(0), 1e-6F);
	}

	@Test
	void rowListsMoveTheSameDistance() {
		WheelStep.Rows rows = new WheelStep.Rows();
		assertEquals(3, rows.rows(-1, 20, 60), "20-unit rows: three a notch");
		assertEquals(-3, rows.rows(1, 20, 60));
		assertEquals(1, rows.rows(-1, 90, 60), "a row taller than a notch: still one");
		int total = 0;
		for (int i = 0; i < 10; i++) {
			total += rows.rows(-0.1, 20, 60);
		}
		assertEquals(3, total, "ten trackpad tenths make one notch's three rows");
	}

	/** Steps {@code model} at {@code frame} seconds a frame for at least {@code seconds} (whole frames); the offset after. */
	private static float run(ScrollModel model, float frame, float seconds) {
		int frames = Math.max(1, (int) Math.ceil(seconds / frame - 1.0E-4F));
		for (int i = 0; i < frames; i++) {
			model.step(WheelStep.follow(frame));
		}
		return model.offset();
	}
}
