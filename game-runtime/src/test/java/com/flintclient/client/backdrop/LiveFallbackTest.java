package com.flintclient.client.backdrop;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** The game's own panorama behind Live's first picture: found from the game's launch arguments and its asset index. */
class LiveFallbackTest {
	@Test
	void theAssetStoreComesFromTheLaunchArguments() {
		String[] args = {"--username", "Steve", "--assetsDir", "C:\\Users\\x\\AppData\\Roaming\\Flint Client\\assets", "--assetIndex", "29"};
		assertEquals("C:\\Users\\x\\AppData\\Roaming\\Flint Client\\assets", LiveFallback.argAfter(args, "--assetsDir"));
		assertEquals("29", LiveFallback.argAfter(args, "--assetIndex"));
		assertNull(LiveFallback.argAfter(args, "--gameDir"));
		assertNull(LiveFallback.argAfter(new String[] {"--assetIndex"}, "--assetIndex"), "a name with no value");
	}

	@Test
	void theJvmCommandLineKeepsPathsWithSpacesWhole() {
		String line = "net.fabricmc.loader.impl.launch.knot.KnotClient --username Steve --gameDir C:\\Users\\x\\Flint Client\\profiles\\a b"
			+ " --assetsDir C:\\Users\\x\\Flint Client\\assets --assetIndex 29";
		String[] args = LiveFallback.commandLine(line);
		assertEquals("C:\\Users\\x\\Flint Client\\assets", LiveFallback.argAfter(args, "--assetsDir"));
		assertEquals("29", LiveFallback.argAfter(args, "--assetIndex"));
		assertEquals("C:\\Users\\x\\Flint Client\\profiles\\a b", LiveFallback.argAfter(args, "--gameDir"));
		assertArrayEquals(new String[0], LiveFallback.commandLine(""));
	}

	@Test
	void theFacesGoUpAllAtOnceOnlyBeforeAnythingShowed() {
		assertEquals(4, LiveFallback.uploadsNow(false, 4), "ready before the menu: its first frame is the panorama, never flat");
		assertEquals(1, LiveFallback.uploadsNow(true, 4), "made late, the flat backdrop showing: one a frame");
		assertEquals(1, LiveFallback.uploadsNow(true, 1));
		assertEquals(0, LiveFallback.uploadsNow(true, 0), "all up");
		assertEquals(0, LiveFallback.uploadsNow(false, 0), "all up");
	}

	@Test
	void aPicturesHashIsReadFromTheIndex() {
		String json = "{\"objects\": {\"minecraft/textures/gui/title/background/panorama_0.png\": {\"hash\": "
			+ "\"af098c9164299dc6889b46ce3d47fc7d2a4f0376\", \"size\": 689080}, \"minecraft/textures/gui/title/background/panorama_1.png\":"
			+ "{\"size\": 12, \"hash\":\"0123456789abcdef0123456789abcdef01234567\"}}}";
		assertEquals("af098c9164299dc6889b46ce3d47fc7d2a4f0376", LiveFallback.hash(json, "minecraft/textures/gui/title/background/panorama_0.png"));
		assertEquals("0123456789abcdef0123456789abcdef01234567", LiveFallback.hash(json, "minecraft/textures/gui/title/background/panorama_1.png"),
			"the hash after the size");
		assertNull(LiveFallback.hash(json, "minecraft/textures/gui/title/background/panorama_2.png"), "1.8.9's index has none: the jar's");
	}
}
