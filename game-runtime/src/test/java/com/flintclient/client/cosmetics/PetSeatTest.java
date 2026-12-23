package com.flintclient.client.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * The pet seat (the shared PET SEAT spec; lead ruling 12-20 after the Store's turn showed the pet over the face): the production
 * Store's red panda ("The Red Menace"), a big pet and a pet made for the left shoulder sit on the shoulder's top face, at least
 * 2 px clear of the head and its hat layer, their eyes below the player's eye line, never in front of the face, so no view of
 * the player (the Store's turn, every 45 degrees) shows the pet over the face.
 */
class PetSeatTest {
	private static final float PX = 1 / 16F;
	/** The head with its hat layer, model space (blocks, y down): x and z within 4.5 px, from the shoulders (0) up 8.5 px. */
	private static final float[] HEAD = {-4.5F * PX, -8.5F * PX, -4.5F * PX, 4.5F * PX, 0, 4.5F * PX};

	private static CosmeticModel model(byte[] geometry, boolean mirror) throws Exception {
		return CosmeticModel.bake(CosmeticGeometry.parse(geometry), CosmeticModel.BODY, mirror);
	}

	private static byte[] redPanda() throws Exception {
		try (InputStream in = PetSeatTest.class.getResourceAsStream("/r8/red-panda.geo.json")) {
			return in.readAllBytes();
		}
	}

	private static byte[] big() {
		return """
			{"format_version": "1.12.0", "minecraft:geometry": [{"description": {"identifier": "geometry.big", "texture_width": 32,
			  "texture_height": 32}, "bones": [{"name": "root", "pivot": [0, 0, 0], "cubes": [{"origin": [-6, 0, -6], "size": [12, 12, 12],
			  "uv": [0, 0]}]}]}]}""".getBytes(StandardCharsets.UTF_8);
	}

	/** Every vertex of the seated pet at rest: {minX, minY, minZ, maxX, maxY, maxZ} in blocks (model space: y down). */
	private static float[] bounds(ModelPose pose) {
		CosmeticModel m = pose.model;
		float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		for (int bone = 0; bone < m.bones; bone++) {
			for (int q = m.quadStart[bone]; q < m.quadStart[bone + 1]; q++) {
				for (int c = 0; c < 4; c++) {
					int v = q * CosmeticModel.QUAD + c * 5;
					float[] p = pose.transform(bone, m.quads[v], m.quads[v + 1], m.quads[v + 2]);
					for (int k = 0; k < 3; k++) {
						b[k] = Math.min(b[k], p[k]);
						b[k + 3] = Math.max(b[k + 3], p[k]);
					}
				}
			}
		}
		return b;
	}

	/** The gap between two boxes ({min.., max..}): 0 when they touch or overlap. */
	private static float gap(float[] a, float[] b) {
		float sum = 0;
		for (int k = 0; k < 3; k++) {
			float d = Math.max(0, Math.max(a[k] - b[k + 3], b[k] - a[k + 3]));
			sum += d * d;
		}
		return (float) Math.sqrt(sum);
	}

	/**
	 * Whether the pet's box hides any of the face (the head's front, z = -4 px) for a camera {@code yaw} degrees round the player
	 * (0: in front; 90: the player's right, -x): a point of the pet the face is behind, along the view, lies over the face.
	 */
	private static boolean coversFace(float[] pet, int yaw) {
		double r = Math.toRadians(yaw);
		// The way to the camera.
		double cx = -Math.sin(r);
		double cz = -Math.cos(r);
		if (cz >= -1e-6) {
			return false; // the face is turned away (or edge on): nothing can be over it
		}
		int steps = 8;
		for (int i = 0; i <= steps; i++) {
			for (int j = 0; j <= steps; j++) {
				for (int k = 0; k <= steps; k++) {
					double x = pet[0] + (pet[3] - pet[0]) * i / steps;
					double y = pet[1] + (pet[4] - pet[1]) * j / steps;
					double z = pet[2] + (pet[5] - pet[2]) * k / steps;
					// Away from the camera to the face's plane.
					double s = (z - -4 * PX) / cz;
					if (s <= 0) {
						continue; // the face's plane is nearer the camera than this point
					}
					double fx = x - s * cx;
					if (fx > -4 * PX && fx < 4 * PX && y > -8 * PX && y < 0) {
						return true;
					}
				}
			}
		}
		return false;
	}

	@Test
	void theRedPandaSitsOnTheRightShoulderClearOfTheHead() throws Exception {
		CosmeticModel m = model(redPanda(), false);
		ModelPose pose = ModelPose.worn(m, null, CosmeticKind.PET);
		assertTrue(pose.seated());
		float[] b = bounds(pose);
		// Feet on the sleeve layer's top (0.25 px above the arm's top face, y = 0), nothing below it.
		assertEquals(-0.25F * PX, b[4], 1e-4);
		// On the right (-x), at least 2 px outside the head's hat layer (4.5 px), its inner side over the arm (4 to 8.25 px out).
		assertTrue(b[3] <= -6.5F * PX + 1e-4, "2 px clear of the head: " + b[3] * 16);
		assertTrue(b[3] >= -8.25F * PX + 1e-4, "standing on the arm: " + b[3] * 16);
		// Nothing in front of the face.
		assertTrue(b[2] >= -4 * PX - 1e-4, "behind the face: " + b[2] * 16);
		// Its top no higher than the head's with its hat layer (8.5 px above the shoulders).
		assertTrue(b[1] >= -8.5F * PX - 1e-4, "not above the head: " + -b[1] * 16);
		// Its size as sold (lead ruling 12-20): the red panda is 4.5 px wide and 8 tall as made, and stays so.
		assertEquals(4.5F, (b[3] - b[0]) * 16, 0.01, "width");
		assertEquals(8F, (b[4] - b[1]) * 16, 0.01, "height");
	}

	@Test
	void noPetComesWithinTwoPixelsOfTheHeadOrOverTheFaceFromAnySide() throws Exception {
		for (boolean mirror : new boolean[] {false, true}) {
			for (byte[] g : new byte[][] {redPanda(), big()}) {
				float[] b = bounds(ModelPose.worn(model(g, mirror), null, CosmeticKind.PET));
				assertTrue(gap(b, HEAD) >= 2 * PX - 1e-4, "2 px from the head (mirror " + mirror + "): " + gap(b, HEAD) * 16);
				for (int yaw = 0; yaw < 360; yaw += 45) {
					assertFalse(coversFace(b, yaw), "over the face at " + yaw + " degrees (mirror " + mirror + ")");
				}
			}
		}
	}

	@Test
	void aPetForTheLeftShoulderSitsThereTheSameWay() throws Exception {
		CosmeticModel m = model(redPanda(), true);
		float[] b = bounds(ModelPose.worn(m, null, CosmeticKind.PET));
		assertEquals(-0.25F * PX, b[4], 1e-4);
		assertTrue(b[0] >= 6.5F * PX - 1e-4, "2 px clear of the head: " + b[0] * 16);
	}

	@Test
	void aBigPetIsShrunkToTheShoulder() throws Exception {
		float[] b = bounds(ModelPose.worn(model(big(), false), null, CosmeticKind.PET));
		assertEquals(-0.25F * PX, b[4], 1e-4);
		assertTrue(b[3] <= -6.5F * PX + 1e-4);
		assertTrue(b[3] - b[0] <= 4.5F * PX + 1e-4, "no wider than the arm: " + (b[3] - b[0]) * 16);
		// A cube stays a cube.
		assertEquals(b[3] - b[0], b[4] - b[1], 1e-4);
	}

	@Test
	void otherKindsAndThumbnailsAreDrawnAsMade() throws Exception {
		CosmeticModel m = model(redPanda(), false);
		assertTrue(!ModelPose.worn(m, null, CosmeticKind.WINGS).seated());
		assertTrue(!new ModelPose(m, null).seated());
		assertNotNull(ModelPose.seat(m));
		CosmeticModel head = CosmeticModel.bake(CosmeticGeometry.parse(Placeholders.HEADWEAR.getBytes(StandardCharsets.UTF_8)), CosmeticModel.HEAD, false);
		assertNull(ModelPose.seat(head), "a model hanging from the head isn't moved");
	}
}
