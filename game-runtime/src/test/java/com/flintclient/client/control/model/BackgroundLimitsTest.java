package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Performance › In the background: the idle steps and the FPS sliders' "Same as game" step, both ways. */
class BackgroundLimitsTest {
	@Test
	void idleStepsAreNeverThirtySecondsThenMinutes() {
		assertEquals("Never", VideoOptions.IDLE_AFTER.format(0));
		assertEquals("30 s", VideoOptions.IDLE_AFTER.format(1));
		assertEquals("1 min", VideoOptions.IDLE_AFTER.format(2));
		assertEquals("5 min", VideoOptions.IDLE_AFTER.format(BackgroundLimits.IDLE_DEFAULT_STEP));
		assertEquals("60 min", VideoOptions.IDLE_AFTER.format(BackgroundLimits.idleSteps()));
		assertEquals(300, BackgroundLimits.idleSeconds(VideoOptions.IDLE_AFTER.defaultValue()), "5 minutes, as Dynamic FPS and Flint");
	}

	@Test
	void anyIdleTimeFindsItsNearestStep() {
		assertEquals(0, BackgroundLimits.idleStep(0));
		assertEquals(0, BackgroundLimits.idleStep(-5));
		assertEquals(1, BackgroundLimits.idleStep(1), "a second is the shortest step, not Never");
		assertEquals(5, BackgroundLimits.idleStep(300));
		assertEquals(5, BackgroundLimits.idleStep(5 * 60 + 55), "Flint's old minutes + seconds");
		assertEquals(9, BackgroundLimits.idleStep(24 * 3600));
		for (int step = 0; step <= BackgroundLimits.idleSteps(); step++) {
			assertEquals(step, BackgroundLimits.idleStep(BackgroundLimits.idleSeconds(step)));
		}
		assertEquals(0, BackgroundLimits.idleSeconds(-3));
		assertEquals(3600, BackgroundLimits.idleSeconds(99));
	}

	@Test
	void noLimitIsTheSliderTopStep() {
		assertEquals(BackgroundLimits.SAME_AS_GAME, BackgroundLimits.fpsStep(-1, 0));
		assertEquals(BackgroundLimits.SAME_AS_GAME, BackgroundLimits.fpsStep(240, 1));
		assertEquals(-1, BackgroundLimits.fpsTarget(BackgroundLimits.SAME_AS_GAME));
		assertEquals(1, BackgroundLimits.fpsStep(1, 0), "Dynamic FPS's unfocused default");
		assertEquals(1, BackgroundLimits.fpsStep(0, 1), "below the slider's least");
		assertEquals(0, BackgroundLimits.fpsTarget(0));
		assertEquals(30, BackgroundLimits.fpsTarget(BackgroundLimits.fpsStep(30, 0)));
		assertEquals("Same as game", VideoOptions.UNFOCUSED_FPS.format(BackgroundLimits.SAME_AS_GAME));
		assertEquals("Muted", VideoOptions.UNFOCUSED_VOLUME.format(0));
		assertEquals(25, VideoOptions.UNFOCUSED_VOLUME.defaultValue());
	}
}
