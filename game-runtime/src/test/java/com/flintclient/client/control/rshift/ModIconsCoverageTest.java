package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Owner rule (12-20): every mod tile and Home chip draws Flint's own pixel icon (icons v4: {@code <key>.png} + {@code <key>_accent.png}
 * in textures/gui/modicons); only Armor and Totem keep a real Minecraft item. This fails as soon as a card would fall back to a
 * vanilla sprite.
 */
final class ModIconsCoverageTest {
	/** The two cards allowed to show their real item. */
	private static final Set<String> REAL_ITEMS = Set.of("armor", "totem");
	private static final String FOLDER = "/assets/flintclient/textures/gui/modicons/";

	@Test
	void everyCardButArmorAndTotemHasItsOwnPixelIconAndAccentMask() throws IOException {
		List<String> missing = new ArrayList<>();
		int cards = 0;
		for (Catalog.Mod m : Catalog.get().cards()) {
			cards++;
			if (REAL_ITEMS.contains(m.key())) {
				continue;
			}
			for (String name : new String[] { m.key(), ModIcons.maskName(m.key()) }) {
				try (InputStream in = ModIconsCoverageTest.class.getResourceAsStream(FOLDER + name + ".png")) {
					if (in == null) {
						missing.add(name + ".png");
					}
				}
			}
		}
		assertTrue(cards >= 30, "the 1.0.9 grid has about 40 cards, found " + cards);
		assertEquals(List.of(), missing, "cards that would fall back to a vanilla sprite");
	}
}
