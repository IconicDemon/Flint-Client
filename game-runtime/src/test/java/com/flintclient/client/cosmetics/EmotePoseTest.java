package com.flintclient.client.cosmetics;

import static com.flintclient.client.cosmetics.Placeholders.bytes;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.cosmetics.CosmeticAnimation.Clip;
import com.flintclient.client.cosmetics.CosmeticLimits.Refused;
import org.junit.jupiter.api.Test;

/** How an emote's pose lands on the player: the short way round when it blends, and the head and arms as the body's children. */
class EmotePoseTest {
	private static final int S = EmotePose.STRIDE;

	private static Clip clip(String bones) throws Refused {
		String json = "{\"format_version\": \"1.8.0\", \"animations\": {\"animation.flint_test\": {\"loop\": true, \"animation_length\": 3,"
			+ " \"bones\": {" + bones + "}}}}";
		return CosmeticAnimation.parse(bytes(json), CosmeticLimits.MAX_EMOTE_SECONDS).clips().values().iterator().next();
	}

	/** Minecraft's standing pose (pixels): head and body at 0, arms at the shoulders, legs at the hips. */
	private static float[] standing() {
		float[] parts = new float[EmotePose.PARTS * S];
		set(parts, EmotePose.RIGHT_ARM, -5, 2, 0);
		set(parts, EmotePose.LEFT_ARM, 5, 2, 0);
		set(parts, EmotePose.RIGHT_LEG, -1.9F, 12, 0);
		set(parts, EmotePose.LEFT_LEG, 1.9F, 12, 0);
		return parts;
	}

	private static void set(float[] parts, int p, float x, float y, float z) {
		parts[p * S] = x;
		parts[p * S + 1] = y;
		parts[p * S + 2] = z;
	}

	@Test
	void wrapTakesTheShortWayRound() {
		assertEquals(Math.toRadians(150), EmotePose.wrap((float) Math.toRadians(510)), 1e-5);
		assertEquals(Math.toRadians(-150), EmotePose.wrap((float) Math.toRadians(-510)), 1e-5);
		assertEquals(Math.toRadians(-90), EmotePose.wrap((float) Math.toRadians(270)), 1e-5);
		assertEquals(Math.toRadians(30), EmotePose.wrap((float) Math.toRadians(30)), 1e-6);
		assertEquals(0, EmotePose.wrap((float) (Math.PI * 6)), 1e-5);
	}

	@Test
	void aSpinStoppedMidTurnFadesTheShortWayNotBackThroughItsTurns() throws Refused {
		// 1080° in 3 s: stopped at 1.417 s it has turned 510° (150° past one and a third turns).
		Clip spin = clip("\"body\": {\"rotation\": {\"0.0\": [0, 0, 0], \"3.0\": [0, 1080, 0]}}");
		EmotePose pose = new EmotePose();
		double stopped = 510.0 / 360;
		pose.sample(spin, stopped, stopped);
		float last = Float.NaN;
		for (int i = 10; i >= 0; i--) {
			float w = i / 10F;
			float[] parts = standing();
			pose.apply(parts, w);
			float yaw = parts[EmotePose.BODY * S + 4];
			// Same turn as 510° at full weight, then straight back to 0: never more than 150° away, never past it.
			assertEquals(Math.toRadians(150) * w, yaw, 1e-4, "weight " + w);
			if (!Float.isNaN(last)) {
				assertTrue(Math.abs(yaw - last) <= Math.toRadians(15.01), "a tenth of the fade turns at most 15°");
			}
			last = yaw;
		}
	}

	@Test
	void theHeadAndArmsTakeTheBodysOffsetAndTurn() throws Refused {
		// Body moved (0, -2, -6) model pixels (Bedrock's [0, 2, -6]) and leaned 35° forward; the head and arms have no track.
		Clip lean = clip("\"body\": {\"rotation\": {\"0.0\": [35, 0, 0]}, \"position\": {\"0.0\": [0, 2, -6]}}");
		EmotePose pose = new EmotePose();
		pose.sample(lean, 0, 0);
		float[] parts = standing();
		pose.apply(parts, 1);
		double a = Math.toRadians(35);
		// The body: its pivot (0, 0, 0) plus its offset.
		assertEquals(0, parts[EmotePose.BODY * S], 1e-5);
		assertEquals(-2, parts[EmotePose.BODY * S + 1], 1e-5);
		assertEquals(-6, parts[EmotePose.BODY * S + 2], 1e-5);
		// The head sits at the body's pivot, so it stays on the neck: exactly where the body went, leaning with it.
		assertEquals(0, parts[EmotePose.HEAD * S], 1e-5);
		assertEquals(-2, parts[EmotePose.HEAD * S + 1], 1e-5);
		assertEquals(-6, parts[EmotePose.HEAD * S + 2], 1e-5);
		assertEquals(a, parts[EmotePose.HEAD * S + 3], 1e-5);
		// The right shoulder, (-5, 2, 0) from the pivot: turned 35° about x, then moved with the body.
		assertEquals(-5, parts[EmotePose.RIGHT_ARM * S], 1e-5);
		assertEquals(-2 + 2 * Math.cos(a), parts[EmotePose.RIGHT_ARM * S + 1], 1e-5);
		assertEquals(-6 + 2 * Math.sin(a), parts[EmotePose.RIGHT_ARM * S + 2], 1e-5);
		assertEquals(a, parts[EmotePose.RIGHT_ARM * S + 3], 1e-5);
		// The legs aren't the body's children: they stay.
		assertEquals(12, parts[EmotePose.RIGHT_LEG * S + 1], 1e-6);
		assertEquals(0, parts[EmotePose.RIGHT_LEG * S + 3], 1e-6);
	}

	@Test
	void halfBlendedTheHeadStillSitsOnTheBody() throws Refused {
		Clip lean = clip("\"body\": {\"rotation\": {\"0.0\": [35, 0, 0]}, \"position\": {\"0.0\": [0, 2, -6]}}");
		EmotePose pose = new EmotePose();
		pose.sample(lean, 0, 0);
		float[] parts = standing();
		pose.apply(parts, 0.5F);
		for (int i = 0; i < 3; i++) {
			assertEquals(parts[EmotePose.BODY * S + i], parts[EmotePose.HEAD * S + i], 1e-5, "axis " + i);
		}
	}

	@Test
	void aPoseLaidTwiceOverFreshPartsIsTheSame() throws Refused {
		// What a model reset each frame relies on: the pose depends only on what Minecraft gave it, nothing carries over.
		Clip lean = clip("\"body\": {\"rotation\": {\"0.0\": [35, 0, 0]}, \"position\": {\"0.0\": [0, 2, -6]}},"
			+ " \"right_arm\": {\"rotation\": {\"0.0\": [-90, 0, 20]}, \"position\": {\"0.0\": [1, 1, 0]}}");
		EmotePose pose = new EmotePose();
		pose.sample(lean, 0, 0);
		float[] first = standing();
		pose.apply(first, 1);
		float[] second = standing();
		pose.apply(second, 1);
		for (int i = 0; i < first.length; i++) {
			assertEquals(first[i], second[i], 0, "float " + i);
		}
	}
}
