package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.render.Icon;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Every card's picture ({@code textures/mods/<key>.png}) ships and is its own (no two mods share one), and the line icons the
 * HUD list draws say what each mod does: no stand-in gauge, no sparkles, and mods that do different things don't share one.
 */
class CardPicturesTest {
	private final Catalog catalog = Catalog.get();

	@Test
	void everyCardHasItsOwnPicture() throws Exception {
		Map<String, String> byHash = new HashMap<>();
		for (Catalog.Mod mod : catalog.mods()) {
			byte[] png = picture(mod.key());
			assertNotNull(png, mod.key() + ".png ships");
			String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png));
			String other = byHash.put(hash, mod.key());
			assertNull(other, mod.key() + " and " + other + " show the same picture");
		}
	}

	@Test
	void onlyFpsShowsAGauge() {
		for (Catalog.Mod mod : catalog.mods()) {
			if (!mod.key().equals("fps")) {
				assertNotEquals(Icon.GAUGE, mod.icon(), mod.key() + " has a line icon of its own, not the stand-in gauge");
			}
		}
	}

	@Test
	void noSparkles() {
		for (Catalog.Mod mod : catalog.mods()) {
			assertNotEquals(Icon.SPARKLES, mod.icon(), mod.key() + " says what it does, not generic sparkles");
		}
	}

	@Test
	void differentModsDifferentLineIcons() {
		// Time and Stopwatch; the heart family; weather is weather, not the sun.
		distinct("time", "stopwatch", "cooldowns");
		distinct("hearts", "hitindicator", "uhcoverlay", "damageindicator");
		assertNotEquals(Icon.SUN, icon("weatherchanger"));
		assertEquals(Icon.CLOCK, icon("time"));
		assertEquals(Icon.STOPWATCH, icon("stopwatch"));
		assertEquals(Icon.CLOUD_RAIN, icon("weatherchanger"));
	}

	private void distinct(String... keys) {
		Set<Icon> seen = new java.util.HashSet<>();
		for (String key : keys) {
			assertTrue(seen.add(icon(key)), key + " shares its line icon with another of " + List.of(keys));
		}
	}

	private Icon icon(String key) {
		for (Catalog.Mod mod : catalog.mods()) {
			if (mod.key().equals(key)) {
				return mod.icon();
			}
		}
		throw new AssertionError("no card " + key);
	}

	private static byte[] picture(String key) throws IOException {
		try (InputStream in = CardPicturesTest.class.getResourceAsStream("/assets/flintclient/textures/mods/" + key + ".png")) {
			return in == null ? null : in.readAllBytes();
		}
	}
}
