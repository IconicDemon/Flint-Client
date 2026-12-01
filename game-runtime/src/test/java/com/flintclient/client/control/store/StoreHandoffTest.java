package com.flintclient.client.control.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoreHandoffTest {
	/** Exactly what the launcher writes (store-launcher-sync: app/src-tauri/src/store/handoff.rs, serde_json pretty). */
	static String launcher(String base, long revision) {
		return "{\n  \"schema\": 1,\n  \"contractVersion\": 1,\n  \"storeBaseUrl\": \"" + base + "\",\n  \"publicCosmeticsUrl\": \"" + base
			+ "/api/v1/players/cosmetics/\",\n  \"equipRevision\": " + revision + "\n}";
	}

	/** Replaces the file the way the launcher does (a new file renamed over the old), with a modification time of its own. */
	private static void write(Path dir, String json, long millis) throws Exception {
		Path temp = dir.resolve(".flint-store.json.tmp");
		Files.writeString(temp, json, StandardCharsets.UTF_8);
		Files.setLastModifiedTime(temp, FileTime.fromMillis(millis));
		Files.move(temp, dir.resolve(StoreHandoff.FILE), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	@Test
	void theLaunchersFileNamesTheStoreAndTheEquipRevision() {
		StoreHandoff.Contents c = StoreHandoff.parse(launcher("https://store.flintclient.com", 1_761_771_234_567L));
		assertEquals("https://store.flintclient.com", c.endpoint().origin());
		assertEquals(1_761_771_234_567L, c.equipRevision());
		assertEquals(0, StoreHandoff.parse(launcher("https://store.flintclient.com", 0)).equipRevision());
		assertEquals("http://localhost:3214", StoreHandoff.parse(launcher("http://localhost:3214", 0)).endpoint().origin());
		assertEquals("http://127.0.0.1:8787", StoreHandoff.parse(launcher("http://127.0.0.1:8787", 0)).endpoint().origin());
		assertNotNull(StoreHandoff.parse("{\"schema\":1,\"contractVersion\":1,\"storeBaseUrl\":\"https://store.flintclient.com\"}"),
			"publicCosmeticsUrl and equipRevision may be left out");
	}

	@Test
	void aFileThisRuntimeDoesntKnowIsIgnored() {
		String good = launcher("https://store.flintclient.com", 5);
		assertNull(StoreHandoff.parse(good.replace("\"schema\": 1", "\"schema\": 2")), "an unknown schema");
		assertNull(StoreHandoff.parse(good.replace("\"contractVersion\": 1", "\"contractVersion\": 2")), "an unknown contract");
		assertNull(StoreHandoff.parse(good.replace("\"schema\": 1,\n", "")), "no schema");
		assertNull(StoreHandoff.parse(good.replace("\"contractVersion\": 1,\n", "")), "no contract");
		assertNull(StoreHandoff.parse(good.replace("\"schema\": 1", "\"schema\": \"1\"")));
		assertNull(StoreHandoff.parse(launcher("http://store.flintclient.com", 0)), "plain http off this computer");
		assertNull(StoreHandoff.parse(launcher("http://192.168.1.20:3214", 0)));
		assertNull(StoreHandoff.parse(launcher("https://store.flintclient.com/shop", 0)));
		assertNull(StoreHandoff.parse(good.replace("https://store.flintclient.com/api", "https://evil.example/api")),
			"a lookup address that isn't the Store's");
		assertNull(StoreHandoff.parse(good.replace("\"equipRevision\": 5", "\"equipRevision\": -1")));
		assertNull(StoreHandoff.parse(good.replace("\"equipRevision\": 5", "\"equipRevision\": 1.5")));
		assertNull(StoreHandoff.parse("{\"schema\":1,\"contractVersion\":1}"));
		assertNull(StoreHandoff.parse("not json"));
		assertNull(StoreHandoff.parse("[1]"));
	}

	/** Polls until the watcher's result arrives (at most 3 s): true when a poll said the handoff changed. */
	private static boolean changedSoon(StoreHandoff handoff) throws Exception {
		for (int i = 0; i < 300; i++) {
			if (handoff.poll()) {
				return true;
			}
			Thread.sleep(10);
		}
		return false;
	}

	@Test
	void inTheGameTheFileIsWatchedOffTheGameThread(@TempDir Path game) throws Exception {
		StoreHandoff.statInBackground(true);
		try {
			write(game, launcher("http://127.0.0.1:8787", 0), 1_000_000L);
			StoreHandoff handoff = new StoreHandoff(game);
			// The first look is made at once, on the caller's thread: the Store to ask is known straight away.
			assertTrue(handoff.poll());
			assertEquals("http://127.0.0.1:8787", handoff.endpoint().origin());
			Thread.sleep(200);
			assertFalse(handoff.poll(), "the watcher saw the same file: nothing new");

			write(game, launcher("http://127.0.0.1:8787", 7), 2_000_000L);
			assertTrue(changedSoon(handoff), "an equip in the launcher arrives through the watcher");
			assertEquals(7, handoff.equipRevision());
			assertFalse(handoff.poll());

			Files.delete(game.resolve(StoreHandoff.FILE));
			assertTrue(changedSoon(handoff), "the file gone: back to the built-in Store");
			assertEquals(StoreEndpoint.defaults(), handoff.endpoint());
		} finally {
			StoreHandoff.statInBackground(false);
		}
	}

	@Test
	void pollingReadsTheFileOnlyWhenItChanges(@TempDir Path game) throws Exception {
		StoreHandoff handoff = new StoreHandoff(game);
		assertFalse(handoff.poll(), "no file: nothing to tell");
		assertEquals(StoreEndpoint.defaults(), handoff.endpoint());
		assertEquals(0, handoff.equipRevision());

		write(game, launcher("http://127.0.0.1:8787", 0), 1_000_000L);
		assertTrue(handoff.poll());
		assertEquals("http://127.0.0.1:8787", handoff.endpoint().origin());
		assertFalse(handoff.poll(), "unchanged: not read again");

		write(game, launcher("http://127.0.0.1:8787", 1_761_771_234_567L), 2_000_000L);
		assertTrue(handoff.poll(), "the player equipped something in the launcher");
		assertEquals(1_761_771_234_567L, handoff.equipRevision());

		write(game, launcher("http://127.0.0.1:8787", 1_761_771_234_567L), 3_000_000L);
		assertFalse(handoff.poll(), "rewritten with the same contents: nothing new");

		write(game, launcher("http://127.0.0.1:8787", 0), 4_000_000L);
		assertTrue(handoff.poll(), "the launcher restarted: compared for inequality, not order");
		assertEquals(0, handoff.equipRevision());

		write(game, launcher("http://127.0.0.1:8787", 0).replace("\"schema\": 1", "\"schema\": 9"), 5_000_000L);
		assertTrue(handoff.poll());
		assertEquals(StoreEndpoint.defaults(), handoff.endpoint(), "an unknown file: the built-in Store");

		write(game, "x".repeat(StoreHandoff.MAX_BYTES + 1), 6_000_000L);
		assertFalse(handoff.poll(), "too large: still the built-in Store");
		assertEquals(StoreEndpoint.defaults(), handoff.endpoint());

		Files.delete(game.resolve(StoreHandoff.FILE));
		assertFalse(handoff.poll());
		assertEquals(StoreEndpoint.defaults(), handoff.endpoint());
	}

	@Test
	void theDevelopmentPropertyWinsButTheRevisionStillCounts(@TempDir Path game) throws Exception {
		write(game, launcher("https://store.flintclient.com", 7), 1_000_000L);
		StoreHandoff handoff = new StoreHandoff(game);
		handoff.poll();
		String before = System.getProperty(StoreEndpoint.PROPERTY);
		try {
			System.setProperty(StoreEndpoint.PROPERTY, "http://localhost:3214");
			assertEquals("http://localhost:3214", handoff.endpoint().origin());
			System.setProperty(StoreEndpoint.PROPERTY, "http://evil.example");
			assertEquals("https://store.flintclient.com", handoff.endpoint().origin(), "an unusable property is ignored");
		} finally {
			if (before == null) {
				System.clearProperty(StoreEndpoint.PROPERTY);
			} else {
				System.setProperty(StoreEndpoint.PROPERTY, before);
			}
		}
		assertEquals(7, handoff.equipRevision());
	}

	@Test
	void theLaunchersSharedAssetCacheIsAnAbsoluteFolderOrNothing(@org.junit.jupiter.api.io.TempDir Path dir) {
		String base = "{\"schema\":1,\"contractVersion\":1,\"storeBaseUrl\":\"https://store.flintclient.com\"";
		String folder = dir.resolve("cache").resolve("assets").toString().replace("\\", "\\\\");
		StoreHandoff.Contents c = StoreHandoff.parse(base + ",\"assetCacheDir\":\"" + folder + "\"}");
		assertEquals(dir.resolve("cache").resolve("assets"), c.assetCacheDir());
		assertNull(StoreHandoff.parse(base + "}").assetCacheDir(), "an older launcher: the profile's own cache");
		assertNull(StoreHandoff.parse(base + ",\"assetCacheDir\":\"relative/cache\"}").assetCacheDir());
		assertNull(StoreHandoff.parse(base + ",\"assetCacheDir\":5}").assetCacheDir());
		assertNotNull(StoreHandoff.parse(base + ",\"assetCacheDir\":\"relative\"}"), "never the whole handoff");
	}

	@Test
	void anEquipOnItsWayInTheLauncherIsReadLeniently(@TempDir Path dir) throws Exception {
		String base = launcher("https://store.flintclient.com", 7);
		String body = base.substring(0, base.lastIndexOf("}"));
		StoreHandoff.Contents c = StoreHandoff.parse(body + ",\"wearing\":{\"uuid\":\"069a79f444e94726a5befca90e38aaf5\",\"slot\":\"cape\",\"cosmeticId\":\"5ca1ab1e-0000-4000-8000-000000000002\"}}");
		assertEquals(new StoreHandoff.Wearing(java.util.UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"), "cape", "5ca1ab1e-0000-4000-8000-000000000002"),
			c.wearing());
		assertEquals(7, c.equipRevision());
		StoreHandoff.Contents off = StoreHandoff.parse(body + ",\"wearing\":{\"uuid\":\"069a79f444e94726a5befca90e38aaf5\",\"slot\":\"back\",\"cosmeticId\":null}}");
		assertEquals("back", off.wearing().slot());
		assertNull(off.wearing().cosmeticId(), "null: the slot taken off");
		assertNull(StoreHandoff.parse(base).wearing(), "absent: nothing on its way");
		for (String bad : new String[] {"{\"uuid\":\"069a79f4-44e9-4726-a5be-fca90e38aaf5\",\"slot\":\"cape\",\"cosmeticId\":null}",
			"{\"uuid\":\"069a79f444e94726a5befca90e38aaf5\",\"slot\":\"boots\",\"cosmeticId\":null}",
			"{\"uuid\":\"069a79f444e94726a5befca90e38aaf5\",\"slot\":\"cape\"}", "\"cape\"",
			"{\"uuid\":\"069a79f444e94726a5befca90e38aaf5\",\"slot\":\"cape\",\"cosmeticId\":42}"}) {
			StoreHandoff.Contents r = StoreHandoff.parse(body + ",\"wearing\":" + bad + "}");
			assertNotNull(r, "never the whole handoff: " + bad);
			assertNull(r.wearing(), bad);
		}
		StoreHandoff h = new StoreHandoff(dir);
		write(dir, base, 1_000_000L);
		assertTrue(h.poll());
		assertNull(h.wearing());
		write(dir, body + ",\"wearing\":{\"uuid\":\"069a79f444e94726a5befca90e38aaf5\",\"slot\":\"head\",\"cosmeticId\":\"x1\"}}", 1_001_000L);
		assertTrue(h.poll(), "the launcher set it: seen at the next poll");
		assertEquals("head", h.wearing().slot());
		assertFalse(h.poll(), "nothing new: one stat, nothing read");
	}
}
