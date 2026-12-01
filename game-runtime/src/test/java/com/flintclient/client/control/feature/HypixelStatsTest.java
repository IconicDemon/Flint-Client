package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class HypixelStatsTest {
	@Test
	void networkLevelFollowsHypixelsCurve() {
		assertEquals(1, HypixelStats.networkLevel(0), 1e-9);
		assertEquals(2, HypixelStats.networkLevel(10_000), 1e-9);
		assertEquals(3, HypixelStats.networkLevel(22_500), 1e-9);
	}

	@Test
	void anAnswerGivesTheStatsShown() {
		String body = "{\"success\":true,\"player\":{\"networkExp\":22500,\"achievements\":{\"bedwars_level\":31},"
			+ "\"stats\":{\"SkyWars\":{\"levelFormatted\":\"§b12⋆\"},\"Duels\":{\"all_modes_iron_title_prestige\":5,"
			+ "\"all_modes_gold_title_prestige\":3}}}}";
		HypixelStats.Stats stats = HypixelStats.parse(body);
		assertEquals(3, stats.networkLevel());
		assertEquals(31, stats.bedwarsStars());
		assertEquals(12, stats.skywarsLevel());
		assertEquals("Gold III", stats.duelsDivision());
		assertEquals("Lv 3 · 31✫ · SW 12 · Gold III", HypixelStats.line(stats, true, true, true, true));
		assertEquals("31✫", HypixelStats.line(stats, false, true, false, false));
	}

	@Test
	void noPlayerNoStats() {
		assertNull(HypixelStats.parse("{\"success\":true,\"player\":null}"));
		assertNull(HypixelStats.parse("not json"));
	}

	@Test
	void onlyAKeyShapedLikeOneIsEverSent() {
		assertTrue(HypixelStats.validKey(UUID.randomUUID().toString()));
		assertFalse(HypixelStats.validKey(""));
		assertFalse(HypixelStats.validKey("my key"));
		assertNull(HypixelStats.get(UUID.randomUUID(), ""), "no key: nothing looked up");
	}
}
