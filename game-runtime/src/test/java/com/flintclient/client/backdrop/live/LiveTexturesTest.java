package com.flintclient.client.backdrop.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * Whether the full textures are fetched is decided from the game's own art, not its version: a game whose own textures
 * cover the scene never fetches; one texture missing (or only in the old set, or a stand-in the scene builds) fetches.
 */
class LiveTexturesTest {
	/** The scene's lookups in this test: the modern name first, then the old one, as the scene asks. */
	private static final String[][] LOOKUPS = {
		{"block/stone", "blocks/stone"},
		{"block/spruce_planks", "blocks/planks_spruce"},
		{"block/water_still", "blocks/water_still"},
		{"block/short_grass", "block/grass", "blocks/tallgrass"},
	};

	private static byte[] png() throws IOException {
		BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		image.setRGB(3, 4, 0xFF336699);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(image, "png", out);
		return out.toByteArray();
	}

	/** A game jar holding exactly {@code names} (paths under textures/, without .png). */
	private static LiveTextures game(String... names) throws IOException {
		Map<String, byte[]> files = new HashMap<>();
		byte[] png = png();
		for (String name : names) {
			files.put("assets/minecraft/textures/" + name + ".png", png);
		}
		return new LiveTextures(path -> files.containsKey(path) ? new ByteArrayInputStream(files.get(path)) : null);
	}

	private static LiveTextures scene(LiveTextures t) {
		for (String[] names : LOOKUPS) {
			t.id(names);
		}
		return t;
	}

	@Test
	void aFullTextureSetNeverFetches() throws IOException {
		LiveTextures t = scene(game("block/stone", "block/spruce_planks", "block/water_still", "block/short_grass"));
		assertTrue(t.coversScene());
		assertEquals(List.of(), t.standIns);
	}

	@Test
	void aRenamedTextureStillCovers() throws IOException {
		// 1.19's "block/grass" is the same picture as the newer "block/short_grass": no download for a rename.
		LiveTextures t = scene(game("block/stone", "block/spruce_planks", "block/water_still", "block/grass"));
		assertTrue(t.coversScene());
	}

	@Test
	void oneMissingTextureFetches() throws IOException {
		LiveTextures t = scene(game("block/stone", "block/water_still", "block/short_grass"));
		assertFalse(t.coversScene());
		assertEquals(List.of("block/spruce_planks|blocks/planks_spruce"), t.standIns);
		assertEquals(t.standIns, t.missing);
	}

	@Test
	void theOldTextureSetFetches() throws IOException {
		LiveTextures t = scene(game("blocks/stone", "blocks/planks_spruce", "blocks/water_still", "blocks/tallgrass"));
		assertFalse(t.coversScene());
		assertEquals(4, t.standIns.size());
		assertTrue(t.missing.isEmpty());
	}

	@Test
	void aStandInTheSceneBuildsFetches() throws IOException {
		LiveTextures t = scene(game("block/stone", "block/spruce_planks", "block/water_still", "block/short_grass"));
		t.standIn("model campfire[facing=south,lit=true]");
		t.standIn("model campfire[facing=south,lit=true]");
		assertFalse(t.coversScene());
		assertEquals(List.of("model campfire[facing=south,lit=true]"), t.standIns);
	}
}
