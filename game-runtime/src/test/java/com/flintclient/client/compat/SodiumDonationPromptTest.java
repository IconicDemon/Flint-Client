package com.flintclient.client.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class SodiumDonationPromptTest {
	@SuppressWarnings("deprecation")
	private static JsonObject parse(String json) {
		return new JsonParser().parse(json).getAsJsonObject();
	}

	@Test
	void setsOnlyTheFlagAndKeepsEveryOtherSetting() {
		String before = "{\"quality\":{\"weather_quality\":\"FAST\"},\"performance\":{\"chunk_builder_threads\":3},"
			+ "\"notifications\":{\"has_cleared_donation_button\":false,\"has_seen_donation_prompt\":false}}";
		JsonObject after = parse(SodiumDonationPrompt.withFlag(before));
		assertTrue(after.getAsJsonObject("notifications").get("has_seen_donation_prompt").getAsBoolean());
		assertFalse(after.getAsJsonObject("notifications").get("has_cleared_donation_button").getAsBoolean());
		assertEquals("FAST", after.getAsJsonObject("quality").get("weather_quality").getAsString());
		assertEquals(3, after.getAsJsonObject("performance").get("chunk_builder_threads").getAsInt());
	}

	@Test
	void writesNothingWhenAlreadySeenOrUnreadable() {
		assertNull(SodiumDonationPrompt.withFlag("{\"notifications\":{\"has_seen_donation_prompt\":true}}"));
		assertNull(SodiumDonationPrompt.withFlag("{broken"));
		assertNull(SodiumDonationPrompt.withFlag("[1,2]"));
	}

	@Test
	void aMissingFileGetsJustTheFlag() {
		JsonObject after = parse(SodiumDonationPrompt.withFlag(null));
		assertEquals(1, after.size());
		assertTrue(after.getAsJsonObject("notifications").get("has_seen_donation_prompt").getAsBoolean());
	}

	@Test
	void onlySodiumWithThePromptIsTouched() {
		assertTrue(SodiumDonationPrompt.hasPrompt("0.9.3+mc26.3"));
		assertTrue(SodiumDonationPrompt.hasPrompt("0.8.14+mc1.21.11"));
		assertTrue(SodiumDonationPrompt.hasPrompt("mc26.1.2-0.9.2"));
		assertTrue(SodiumDonationPrompt.hasPrompt("0.5.13+mc1.20.4"));
		assertFalse(SodiumDonationPrompt.hasPrompt("0.4.4+build.18"));
		assertFalse(SodiumDonationPrompt.hasPrompt("mc1.19.2-0.4.4"));
	}
}
