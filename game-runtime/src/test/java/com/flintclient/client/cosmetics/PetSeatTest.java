package com.flintclient.client.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * The pet seat (owner round 8, the shared PET SEAT spec): the production Store's red panda ("The Red Menace") and a pet made for
 * the left shoulder, seated as Minecraft's shoulder parrot: feet on the shoulder's top face, never within the head's hat layer.
 */
class PetSeatTest {
	private static final float PX = 1 / 16F;

	private static CosmeticModel model(byte[] geometry, boolean mirror) throws Exception {
		return CosmeticModel.bake(CosmeticGeometry.parse(geometry), CosmeticModel.BODY, mirror);
	}

	private static byte[] redPanda() throws Exception {
		try (InputStream in = PetSeatTest.class.getResourceAsStream("/r8/red-panda.geo.json")) {
			return in.readAllBytes();
		}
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

	@Test
	void theRedPandaSitsOnTheRightShoulderClearOfTheHead() throws Exception {
		CosmeticModel m = model(redPanda(), false);
		ModelPose pose = ModelPose.worn(m, null, CosmeticKind.PET);
		assertTrue(pose.seated());
		float[] b = bounds(pose);
		// Feet on the sleeve layer's top (0.25 px above the arm's top face, y = 0), nothing below it.
		assertEquals(-0.25F * PX, b[4], 1e-4);
		// On the right (−x), its inner side outside the head's hat layer (4.5 px), over the arm (−8 … −4 px).
		assertTrue(b[3] <= -4.5F * PX + 1e-4, "clear of the head: " + b[3] * 16);
		assertTrue(b[3] > -6 * PX && b[0] > -10 * PX, "over the shoulder: " + b[0] * 16 + " … " + b[3] * 16);
		// Not shrunk: it is 4.5 px wide and 8 tall.
		assertEquals(4.5F, (b[3] - b[0]) * 16, 0.01);
		// Its top below the head's top (8 px above the shoulders) with room: it never reaches head height.
		assertTrue(b[1] > -8.5F * PX, "below the head's top: " + b[1] * 16);
	}

	@Test
	void aPetForTheLeftShoulderSitsThereTheSameWay() throws Exception {
		CosmeticModel m = model(redPanda(), true);
		float[] b = bounds(ModelPose.worn(m, null, CosmeticKind.PET));
		assertEquals(-0.25F * PX, b[4], 1e-4);
		assertTrue(b[0] >= 4.5F * PX - 1e-4, "clear of the head: " + b[0] * 16);
	}

	@Test
	void aBigPetIsShrunkToTheShoulder() throws Exception {
		String big = """
			{"format_version": "1.12.0", "minecraft:geometry": [{"description": {"identifier": "geometry.big", "texture_width": 32,
			  "texture_height": 32}, "bones": [{"name": "root", "pivot": [0, 0, 0], "cubes": [{"origin": [-6, 0, -6], "size": [12, 12, 12],
			  "uv": [0, 0]}]}]}]}""";
		float[] b = bounds(ModelPose.worn(model(big.getBytes(StandardCharsets.UTF_8), false), null, CosmeticKind.PET));
		assertEquals(4.5F, (b[3] - b[0]) * 16, 0.01);
		assertEquals(-0.25F * PX, b[4], 1e-4);
		assertTrue(b[3] <= -4.5F * PX + 1e-4);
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
