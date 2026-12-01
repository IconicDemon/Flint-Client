package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class ModelPicksTest {
	private static final UUID ME = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");

	@Test
	void aPickStaysUntilReleasedThenUntilTheNextAnswer() {
		ModelPicks.clear();
		int v = ModelPicks.version();
		ModelPicks.pick(ME, "back", null);
		assertNotEquals(v, ModelPicks.version(), "a change moves the version");
		ModelPicks.pick(ME, "back", null);
		assertEquals(1, ModelPicks.picks().size(), "one pick a slot: the latest");
		ModelPicks.answered(ME);
		assertEquals(1, ModelPicks.picks().size(), "an answer doesn't end a pick still on its way");
		ModelPicks.release(ME, "back");
		assertTrue(ModelPicks.picks().get(0).released());
		ModelPicks.answered(UUID.randomUUID());
		assertEquals(1, ModelPicks.picks().size(), "another player's answer changes nothing");
		ModelPicks.answered(ME);
		assertTrue(ModelPicks.picks().isEmpty(), "released, then answered: the Store's answer stands");
	}

	@Test
	void anAnswerToALookupSentBeforeTheReleaseDoesNotEndThePick() {
		ModelPicks.clear();
		ModelPicks.pick(ME, "back", null);
		ModelPicks.release(ME, "back", 7);
		ModelPicks.answered(ME, 7);
		assertEquals(1, ModelPicks.picks().size(), "lookup 7 was on its way before the equip: it may say the old item");
		ModelPicks.answered(ME, 8);
		assertTrue(ModelPicks.picks().isEmpty(), "a lookup sent after the release stands");
	}
}
