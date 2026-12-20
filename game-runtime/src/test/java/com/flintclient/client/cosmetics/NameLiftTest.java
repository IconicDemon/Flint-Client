package com.flintclient.client.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * A tall hat lifts the name over the head ({@link CosmeticModel#nameLift}): nothing until the hat reaches past
 * {@link CosmeticModel#NAME_CLEARANCE} model pixels over the head's top (Bedrock y 32), then exactly the rest, at the player
 * model's 15/16.
 */
class NameLiftTest {
	private static CosmeticModel hat(float bottom, float height) throws Exception {
		String json = "{\"format_version\":\"1.12.0\",\"minecraft:geometry\":[{\"description\":{\"identifier\":\"geometry.hat\","
			+ "\"texture_width\":64,\"texture_height\":64},\"bones\":[{\"name\":\"head\",\"pivot\":[0,24,0],\"cubes\":[{\"origin\":[-4,"
			+ bottom + ",-4],\"size\":[8," + height + ",8],\"uv\":[0,0]}]}]}]}";
		return CosmeticModel.bake(CosmeticGeometry.parse(json.getBytes(StandardCharsets.UTF_8)), CosmeticModel.HEAD, false);
	}

	@Test
	void lowHatsLeaveTheNameAlone() throws Exception {
		assertEquals(0, hat(31, 2).nameLift(), 1e-6); // 1 px over the head
		assertEquals(0, hat(31, 3.5F).nameLift(), 1e-6); // exactly the clearance (2.5 px)
	}

	@Test
	void tallHatsLiftItByWhatTheyReachPastTheClearance() throws Exception {
		// The reference store hat reaches 5.28 px over the head: 2.78 px past the clearance.
		assertEquals((5.28F - 2.5F) * 0.9375F / 16, hat(31, 6.28F).nameLift(), 1e-4);
		// A 12 px top hat.
		assertEquals((12 - 2.5F) * 0.9375F / 16, hat(32, 12).nameLift(), 1e-4);
	}

	@Test
	void aHatAboveTheHeadCountsItsTop() throws Exception {
		// Floating 3 px over the head, 2 px tall: its top is 5 px up.
		assertEquals((5 - 2.5F) * 0.9375F / 16, hat(35, 2).nameLift(), 1e-4);
	}
}
