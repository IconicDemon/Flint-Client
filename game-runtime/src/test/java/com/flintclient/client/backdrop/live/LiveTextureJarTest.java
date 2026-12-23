package com.flintclient.client.backdrop.live;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The pinned texture jar: found through the official manifest, resumed, SHA1-checked, and never fetched when installed. */
class LiveTextureJarTest {
	private static final String VERSION_URL = "https://piston-meta.example/v1/packages/x/26.4.1.json";
	private static final String CLIENT_URL = "https://piston-data.example/v1/objects/y/client.jar";

	/** A fake web: each URL's bytes, every request logged as "url@from"; {@code offline} throws on every request. */
	private static final class Web implements LiveTextureJar.Http {
		final Map<String, byte[]> files = new HashMap<>();
		final List<String> asked = new ArrayList<>();
		boolean offline;

		@Override
		public java.io.InputStream open(String url, long from) throws IOException {
			asked.add(url + "@" + from);
			if (offline) {
				throw new IOException("offline");
			}
			byte[] b = files.get(url);
			if (b == null) {
				throw new IOException("404 " + url);
			}
			return new ByteArrayInputStream(Arrays.copyOfRange(b, (int) from, b.length));
		}
	}

	private static byte[] jarBytes() {
		byte[] b = new byte[200_000];
		for (int i = 0; i < b.length; i++) {
			b[i] = (byte) (i * 31 + (i >> 7));
		}
		return b;
	}

	private static String sha1(byte[] b) throws Exception {
		StringBuilder sb = new StringBuilder();
		for (byte x : MessageDigest.getInstance("SHA-1").digest(b)) {
			sb.append(String.format("%02x", x));
		}
		return sb.toString();
	}

	private static Web web(String manifestIds, String latest, byte[] jar, String sha1) {
		Web w = new Web();
		StringBuilder versions = new StringBuilder();
		for (String id : manifestIds.split(",")) {
			if (versions.length() > 0) {
				versions.append(',');
			}
			versions.append("{\"id\":\"").append(id).append("\",\"type\":\"release\",\"url\":\"").append(VERSION_URL.replace("26.4.1", id))
				.append("\"}");
		}
		String manifest = "{\"latest\":{\"release\":\"" + latest + "\",\"snapshot\":\"x\"},\"versions\":[" + versions + "]}";
		w.files.put(LiveTextureJar.MANIFEST, manifest.getBytes(StandardCharsets.UTF_8));
		for (String id : manifestIds.split(",")) {
			String version = "{\"id\":\"" + id + "\",\"downloads\":{\"client\":{\"sha1\":\"" + sha1 + "\",\"size\":" + jar.length
				+ ",\"url\":\"" + CLIENT_URL + "\"}}}";
			w.files.put(VERSION_URL.replace("26.4.1", id), version.getBytes(StandardCharsets.UTF_8));
		}
		w.files.put(CLIENT_URL, jar);
		return w;
	}

	@Test
	void fetchesThePinnedVersionAndChecksIt(@TempDir Path dir) throws Exception {
		byte[] jar = jarBytes();
		Web w = web("26.5,26.4.1,26.4", "26.5", jar, sha1(jar));
		File got = LiveTextureJar.fetch(dir.toFile(), w, id -> null);
		assertNotNull(got);
		assertEquals("client-26.4.1.jar", got.getName());
		assertArrayEquals(jar, Files.readAllBytes(got.toPath()));
		assertEquals(got, LiveTextureJar.cached(dir.toFile(), "26.4.1"));
		// The next start finds it whole without the web.
		Web again = web("26.4.1", "26.4.1", jar, sha1(jar));
		assertEquals(got, LiveTextureJar.fetch(dir.toFile(), again, id -> null));
		assertFalse(again.asked.contains(CLIENT_URL + "@0"));
	}

	@Test
	void aSha1MismatchIsNeverUsed(@TempDir Path dir) throws Exception {
		byte[] jar = jarBytes();
		Web w = web("26.4.1", "26.4.1", jar, "0000000000000000000000000000000000000000");
		assertNull(LiveTextureJar.fetch(dir.toFile(), w, id -> null));
		assertFalse(new File(dir.toFile(), "client-26.4.1.jar").exists());
		assertFalse(new File(dir.toFile(), "client-26.4.1.jar.part").exists());
		assertNull(LiveTextureJar.cached(dir.toFile(), "26.4.1"));
	}

	@Test
	void offlineGivesUpQuietlyInOneTry(@TempDir Path dir) throws Exception {
		byte[] jar = jarBytes();
		Web w = web("26.4.1", "26.4.1", jar, sha1(jar));
		w.offline = true;
		assertNull(LiveTextureJar.fetch(dir.toFile(), w, id -> null));
		assertEquals(List.of(LiveTextureJar.MANIFEST + "@0"), w.asked);
		String[] left = dir.toFile().list();
		assertTrue(left == null || left.length == 0);
	}

	@Test
	void aPartialDownloadResumes(@TempDir Path dir) throws Exception {
		byte[] jar = jarBytes();
		File part = new File(dir.toFile(), "client-26.4.1.jar.part");
		Files.write(part.toPath(), Arrays.copyOf(jar, 75_000));
		Web w = web("26.4.1", "26.4.1", jar, sha1(jar));
		File got = LiveTextureJar.fetch(dir.toFile(), w, id -> null);
		assertNotNull(got);
		assertTrue(w.asked.contains(CLIENT_URL + "@75000"), w.asked.toString());
		assertArrayEquals(jar, Files.readAllBytes(got.toPath()));
		assertFalse(part.exists());
	}

	@Test
	void anInstalledJarIsUsedWithoutDownloading(@TempDir Path dir) throws Exception {
		byte[] jar = jarBytes();
		File installed = dir.resolve("versions").resolve("26.4.1").resolve("26.4.1.jar").toFile();
		Files.createDirectories(installed.getParentFile().toPath());
		Files.write(installed.toPath(), jar);
		Web w = web("26.4.1", "26.4.1", jar, sha1(jar));
		File cache = dir.resolve("cache").toFile();
		assertEquals(installed, LiveTextureJar.fetch(cache, w, id -> "26.4.1".equals(id) ? installed : null));
		assertFalse(w.asked.stream().anyMatch(a -> a.startsWith(CLIENT_URL)));
		assertFalse(cache.exists());
	}

	@Test
	void thePinnedVersionGoneUsesTheNewestRelease(@TempDir Path dir) throws Exception {
		byte[] jar = jarBytes();
		Web w = web("27.1,26.5", "27.1", jar, sha1(jar));
		File got = LiveTextureJar.fetch(dir.toFile(), w, id -> null);
		assertNotNull(got);
		assertEquals("client-27.1.jar", got.getName());
		assertEquals("27.1", LiveTextureJar.resolve(w).id());
	}

	@Test
	void aCachedJarOfTheWrongSizeIsNotWhole(@TempDir Path dir) throws Exception {
		File jar = new File(dir.toFile(), "client-26.4.1.jar");
		Files.write(jar.toPath(), new byte[10]);
		Files.write(new File(dir.toFile(), "client-26.4.1.jar.ok").toPath(), "abc 11".getBytes(StandardCharsets.UTF_8));
		assertNull(LiveTextureJar.cached(dir.toFile(), "26.4.1"));
	}
}
