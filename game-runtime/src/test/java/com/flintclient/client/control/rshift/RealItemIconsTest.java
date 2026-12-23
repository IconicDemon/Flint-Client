package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Owner 12-21 ("Why there is two icons missing? … Use the real totem icon and the real armor icon"): Armor and Totem are the
 * game's own items, named by an item alias the grid, mod page and settings rows all draw; Totem has a 1.8.9 stand-in.
 */
class RealItemIconsTest {
	private static List<String> alias(String id) throws IOException {
		try (InputStream in = RealItemIconsTest.class.getResourceAsStream("/assets/flintclient/textures/gui/modicons/" + id + ".item")) {
			assertNotNull(in, id + ".item");
			List<String> names = new ArrayList<>();
			for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
				int hash = line.indexOf('#');
				for (String part : (hash >= 0 ? line.substring(0, hash) : line).split("[\\s,]+")) {
					if (!part.isBlank()) {
						names.add(part);
					}
				}
			}
			return names;
		}
	}

	@Test
	void armorAndTotemAreTheGamesOwnItems() throws IOException {
		assertEquals(List.of("minecraft:diamond_chestplate"), alias("armor"));
		assertEquals(List.of("minecraft:totem_of_undying", "minecraft:golden_apple"), alias("totem"), "1.8.9 has no totem");
		assertTrue(RealItemIconsTest.class.getResource("/assets/flintclient/textures/gui/modicons/armor.png") == null,
			"no drawn picture: the item itself");
		ItemArt.Pic totem = ItemArt.of("totem");
		assertEquals("totem_of_undying", totem.modern());
		assertEquals("golden_apple", totem.legacy());
		assertEquals("diamond_chestplate", ItemArt.of("armor").modern());
		// Before the game can make stacks (26.x title screen): the items' own textures, only for these two.
		assertEquals("textures/item/totem_of_undying.png", ItemArt.flatTexture(totem.modern()));
		assertEquals("textures/item/diamond_chestplate.png", ItemArt.flatTexture(ItemArt.of("armor").modern()));
		assertEquals(null, ItemArt.flatTexture("glowstone"));
		assertEquals(null, ItemArt.flatTexture(null));
	}
}
