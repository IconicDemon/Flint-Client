package com.flintclient.client.control.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Smooth's trail fades by time (the same at 60 and 240 FPS), Natural yields to shader packs, and the scene resets. */
class BlurRulesTest {
	@Test
	void fiftyIsAfkzsDefaultLookAt144FpsAndTheDefaultIsAHalfFrameBlendAt144Fps() {
		assertEquals(0.675F, BlurRules.smoothKept(50, 1 / 144F), 1e-4);
		assertEquals(35, BlurRules.DEFAULT_STRENGTH);
		assertEquals(0.478F, BlurRules.smoothKept(BlurRules.DEFAULT_STRENGTH, 1 / 144F), 1e-3, "about half of the last frame at 144 FPS");
		assertEquals(0.0064, BlurRules.tunedAge(BlurRules.DEFAULT_STRENGTH), 1e-4, "a mean age of about one 144 FPS frame");
		assertTrue(BlurRules.fillSpan(BlurRules.DEFAULT_STRENGTH, 1 / 60F) < 1, "at 60 FPS the default spreads less than a whole frame");
		assertEquals(0.0177, BlurRules.trailSeconds(50), 1e-4);
		assertEquals(0.06, BlurRules.trailSeconds(100), 1e-9);
		assertEquals(0, BlurRules.trailSeconds(0), 1e-9);
		assertTrue(BlurRules.trailSeconds(10) < BlurRules.trailSeconds(30));
		assertTrue(BlurRules.trailSeconds(30) < BlurRules.trailSeconds(50));
		assertTrue(BlurRules.smoothKept(50, 1 / 60F) < BlurRules.smoothKept(50, 1 / 240F), "a short frame keeps more of the trail");
	}

	@Test
	void theTrailIsAsLongAt60And240Fps() {
		for (int percent : new int[] {5, 25, 50, 75, 100}) {
			// What is left of a frame a tenth of a second later.
			double at60 = Math.pow(BlurRules.smoothKept(percent, 1 / 60F), 6);
			double at240 = Math.pow(BlurRules.smoothKept(percent, 1 / 240F), 24);
			assertEquals(at60, at240, 1e-4, percent + "%");
		}
		assertTrue(BlurRules.smoothKept(50, 1 / 240F) > BlurRules.smoothKept(50, 1 / 60F), "more frames, each keeping more");
	}

	@Test
	void aHitchShowsMostlyItselfAndNothingRunsAway() {
		assertTrue(BlurRules.smoothKept(50, 0.25F) < 0.01F);
		assertTrue(BlurRules.smoothKept(100, 0.25F) < 0.02F);
		assertEquals(BlurRules.smoothKept(100, 0.25F), BlurRules.smoothKept(100, 5F), 1e-9, "a stall counts as a quarter second");
		assertTrue(BlurRules.smoothKept(100, 1 / 2000F) <= (float) BlurRules.MAX_KEPT);
		assertEquals(0, BlurRules.smoothKept(0, 1 / 60F));
		assertEquals(BlurRules.smoothKept(50, 1 / 60F), BlurRules.smoothKept(50, 0), 1e-6, "an unknown frame time counts as a sixtieth");
		assertEquals(BlurRules.smoothKept(50, 1 / 60F), BlurRules.smoothKept(50, Float.NaN), 1e-6);
	}

	@Test
	void naturalIsNaturalMotionBlursStrengthAndYieldsToShaderPacks() {
		assertEquals(1F, BlurRules.naturalStrength(50));
		assertEquals(2F, BlurRules.naturalStrength(100));
		assertEquals(BlurRules.NATURAL, BlurRules.effectiveMode(BlurRules.NATURAL, false));
		assertEquals(BlurRules.SMOOTH, BlurRules.effectiveMode(BlurRules.NATURAL, true));
		assertEquals(BlurRules.SMOOTH, BlurRules.effectiveMode(BlurRules.SMOOTH, true));
		assertEquals(BlurRules.SMOOTH, BlurRules.effectiveMode(7, false), "an unknown mode is Smooth");
	}

	@Test
	void anyChangeOfSceneStartsOver() {
		BlurRules.Scene scene = new BlurRules.Scene();
		int flags = BlurRules.flags(false, false, true, false, false);
		assertFalse(scene.same(1, 2, 1280, 720, 0, 0, flags), "the first frame");
		assertTrue(scene.same(1, 2, 1280, 720, 0, 0, flags));
		assertFalse(scene.same(9, 2, 1280, 720, 0, 0, flags), "a new world or dimension");
		assertTrue(scene.same(9, 2, 1280, 720, 0, 0, flags));
		assertFalse(scene.same(9, 3, 1280, 720, 0, 0, flags), "a respawn");
		assertFalse(scene.same(9, 3, 1920, 1080, 0, 0, flags), "a resize");
		assertFalse(scene.same(9, 3, 1920, 1080, 1, 0, flags), "F5");
		assertFalse(scene.same(9, 3, 1920, 1080, 1, 1, flags), "another mode");
		for (int flag : new int[] {BlurRules.flags(true, false, true, false, false), BlurRules.flags(false, true, true, false, false),
			BlurRules.flags(false, false, false, false, false), BlurRules.flags(false, false, true, true, false),
			BlurRules.flags(false, false, true, false, true)}) {
			scene.same(9, 3, 1920, 1080, 1, 1, flags);
			assertFalse(scene.same(9, 3, 1920, 1080, 1, 1, flag), "a screen, a pause, focus, F1 or a shader pack: " + flag);
			assertFalse(scene.same(9, 3, 1920, 1080, 1, 1, flags), "and back");
		}
		scene.reset();
		assertFalse(scene.same(9, 3, 1920, 1080, 1, 1, flags), "after a reset");
	}
	@Test
	void theInBetweenFillCoversOneFrameAndOnlyWhileTheTrailLasts() {
		assertEquals(1, BlurRules.fillSpan(50, 1 / 60F), 1e-6, "the default trail outlasts a 60 FPS frame: the whole frame");
		assertEquals(1, BlurRules.fillSpan(50, 1 / 240F), 1e-6);
		assertEquals(2 * BlurRules.tunedAge(10) * 60, BlurRules.fillSpan(10, 1 / 60F), 1e-4, "a short blur: a short spread");
		assertTrue(BlurRules.fillSpan(10, 1 / 60F) < 0.1F);
		assertEquals(0, BlurRules.fillSpan(0, 1 / 60F));
		assertEquals(0, BlurRules.fillSpan(50, 0), "an unknown frame time");
		assertEquals(0, BlurRules.fillSpan(50, 0.3F), "a stall");
		assertEquals(0, BlurRules.fillSpan(50, Float.NaN));
	}

	@Test
	void withTheFillTheBlurIsAsLongAtEveryFrameRateAsTheTrailAloneAt144Fps() {
		for (int percent : new int[] {25, 50, 75, 100}) {
			// The trail alone at 144 FPS: each frame's mean age.
			double tuned = meanAge(BlurRules.smoothKept(percent, 1 / 144F), 1 / 144F, 0);
			for (double fps : new double[] {60, 144, 240, 360}) {
				float seconds = (float) (1 / fps);
				double filled = meanAge(BlurRules.smoothKeptFilled(percent, seconds), seconds, BlurRules.fillSpan(percent, seconds));
				assertEquals(tuned, filled, tuned * 0.01, percent + "% at " + fps + " FPS");
			}
		}
		assertEquals(0, BlurRules.smoothKeptFilled(0, 1 / 60F));
		assertTrue(BlurRules.smoothKeptFilled(50, 1 / 144F) < BlurRules.smoothKept(50, 1 / 144F), "the fill's half frame is taken off the trail");
		assertTrue(BlurRules.smoothKeptFilled(50, 1 / 60F) < BlurRules.smoothKeptFilled(50, 1 / 240F), "a short frame keeps more of the trail");
		assertTrue(BlurRules.smoothKeptFilled(50, 0.2F) < 0.05F, "a hitch shows mostly itself");
		assertTrue(BlurRules.smoothKeptFilled(100, 1 / 2000F) <= (float) BlurRules.MAX_KEPT);
	}

	/** The mean age of what a trail keeping {@code kept} a frame shows, frames {@code dt} apart, each spread over {@code span} of its frame. */
	private static double meanAge(double kept, double dt, double span) {
		return dt * kept / (1 - kept) + span * dt / 2;
	}

	@Test
	void theReprojectionIsTheIdentityForAStillCamera() {
		float[] projection = perspective(70, 16 / 9F, 0.05F, 512);
		float[] view = yaw(25);
		float[] out = new float[16];
		assertTrue(BlurRules.reprojection(out, projection, view, 0, 0, 0, view, projection));
		for (int i = 0; i < 16; i++) {
			assertEquals(i % 5 == 0 ? 1 : 0, out[i], 1e-5, "element " + i);
		}
	}

	@Test
	void theReprojectionFindsWhereAPointWasLastFrame() {
		float[] projection = perspective(70, 16 / 9F, 0.05F, 512);
		float[] prevView = yaw(10);
		float[] view = yaw(13);
		double dx = 0.2;
		double dy = -0.05;
		double dz = 0.3;
		float[] out = new float[16];
		assertTrue(BlurRules.reprojection(out, projection, prevView, dx, dy, dz, view, projection));
		for (double[] point : new double[][] {{2, 1, -10}, {-1, 0.5, -3}, {30, -4, -200}}) {
			// The point relative to the camera now, and to the camera last frame (which stood d behind).
			double[] now = transform(projection, transform(view, new double[] {point[0], point[1], point[2], 1}));
			double[] then = transform(projection, transform(prevView, new double[] {point[0] + dx, point[1] + dy, point[2] + dz, 1}));
			double[] found = transform(out, new double[] {now[0] / now[3], now[1] / now[3], now[2] / now[3], 1});
			assertEquals(then[0] / then[3], found[0] / found[3], 1e-4);
			assertEquals(then[1] / then[3], found[1] / found[3], 1e-4);
		}
		assertFalse(BlurRules.reprojection(out, projection, prevView, 0, 0, 0, new float[16], projection), "a singular view");
	}

	/** An OpenGL perspective projection (clip depth -1 to 1), column-major. */
	private static float[] perspective(float fovDegrees, float aspect, float near, float far) {
		float f = (float) (1 / Math.tan(Math.toRadians(fovDegrees) / 2));
		float[] m = new float[16];
		m[0] = f / aspect;
		m[5] = f;
		m[10] = (far + near) / (near - far);
		m[11] = -1;
		m[14] = 2 * far * near / (near - far);
		return m;
	}

	/** A turn about the vertical axis, column-major. */
	private static float[] yaw(float degrees) {
		float c = (float) Math.cos(Math.toRadians(degrees));
		float s = (float) Math.sin(Math.toRadians(degrees));
		float[] m = new float[16];
		m[0] = c;
		m[2] = -s;
		m[5] = 1;
		m[8] = s;
		m[10] = c;
		m[15] = 1;
		return m;
	}

	private static double[] transform(float[] m, double[] v) {
		double[] out = new double[4];
		for (int r = 0; r < 4; r++) {
			out[r] = m[r] * v[0] + m[4 + r] * v[1] + m[8 + r] * v[2] + m[12 + r] * v[3];
		}
		return out;
	}

	@Test
	void aFrameThatKeepsNoTrailStillDrawsTheFillSoEveryFrameRateIsBlurred() {
		// At the default strength the trail keeps nothing under about 78 FPS: there the fill alone is the blur.
		float sixty = 1 / 60F;
		assertEquals(0, BlurRules.smoothKeptFilled(BlurRules.DEFAULT_STRENGTH, sixty), 1e-4);
		assertTrue(BlurRules.fillSpan(BlurRules.DEFAULT_STRENGTH, sixty) > 0.7F);
		for (int fps = 30; fps <= 400; fps += 5) {
			float s = 1F / fps;
			float kept = BlurRules.smoothKeptFilled(BlurRules.DEFAULT_STRENGTH, s);
			boolean fill = BlurRules.fillSpan(BlurRules.DEFAULT_STRENGTH, s) > 0;
			assertFalse(BlurRules.startsOver(true, kept, fill), "the blur is drawn at " + fps + " FPS");
		}
		// Starting over: no trail yet, or neither a trail kept nor a fill (a still camera, Natural's accumulation).
		assertTrue(BlurRules.startsOver(false, 0.5F, true));
		assertTrue(BlurRules.startsOver(true, 0, false));
		assertFalse(BlurRules.startsOver(true, 0.5F, false));
	}
}
