package com.flintclient.client.thirdparty;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Xaero's start-up files fetched ahead (XaeroOnline): only with XaeroLib's own "allow internet" on, only Xaero's own host, and
 * Xaero gets exactly what its own connection would have given it: the stated length, the bytes, the same failure.
 */
class XaeroOnlineTest {
	@TempDir
	Path dir;

	@Test
	void goesOnlineOnlyWhenXaerosOwnSettingSaysSo() throws IOException {
		Path cfg = dir.resolve("common.cfg");
		assertFalse(XaeroOnline.allowsInternet(cfg), "no file: nothing fetched");
		Files.writeString(cfg, "default_enforced_profile = default\nallow_internet_access = true\neveryone_tracks_everyone = false\n");
		assertTrue(XaeroOnline.allowsInternet(cfg));
		Files.writeString(cfg, "allow_internet_access = false\r\n");
		assertFalse(XaeroOnline.allowsInternet(cfg));
		Files.writeString(cfg, "allow_internet_access_extra = true\n");
		assertFalse(XaeroOnline.allowsInternet(cfg));
	}

	@Test
	void onlyXaerosOwnServer() {
		assertTrue(XaeroOnline.xaeroHost("http://data.chocolateminecraft.com/Versions_4/Patreon2.dat"));
		assertTrue(XaeroOnline.xaeroHost("https://chocolateminecraft.com/x"));
		assertFalse(XaeroOnline.xaeroHost("http://chocolateminecraft.com.example.org/x"));
		assertFalse(XaeroOnline.xaeroHost("http://example.org/Patreon2.dat"));
		assertFalse(XaeroOnline.xaeroHost("file:///C:/Windows/win.ini"));
		assertFalse(XaeroOnline.xaeroHost("not a url"));
	}

	@Test
	void theAddressListKeepsXaerosOwnAndGoesWhenEmpty() throws IOException {
		Path list = dir.resolve("flintclient").resolve("xaero-online.txt");
		assertEquals(List.of(), XaeroOnline.readList(list));
		List<String> asked = List.of("http://data.chocolateminecraft.com/Versions_4/Patreon2.dat",
			"http://data.chocolateminecraft.com/Versions_4/Minimap.dat");
		XaeroOnline.writeList(list, asked);
		assertEquals(asked, XaeroOnline.readList(list));
		Files.writeString(list, "http://example.org/x\n" + asked.get(0) + "\n" + asked.get(0) + "\n\n");
		assertEquals(List.of(asked.get(0)), XaeroOnline.readList(list), "other hosts and repeats are dropped");
		XaeroOnline.writeList(list, List.of());
		assertFalse(Files.exists(list));
	}

	@Test
	void xaeroGetsWhatItsOwnConnectionWouldHave() throws IOException {
		byte[] file = "line one\nline two\n".repeat(200).getBytes(StandardCharsets.UTF_8);
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/file", exchange -> {
			exchange.sendResponseHeaders(200, file.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(file);
			}
		});
		server.createContext("/missing", exchange -> {
			exchange.sendResponseHeaders(404, -1);
			exchange.close();
		});
		server.createContext("/huge", exchange -> {
			exchange.sendResponseHeaders(200, XaeroOnline.XAERO_LIMIT + 1);
			OutputStream out = exchange.getResponseBody();
			out.write(new byte[16]);
			out.flush();
			exchange.close();
		});
		server.start();
		try {
			String base = "http://127.0.0.1:" + server.getAddress().getPort();
			URL fileUrl = URI.create(base + "/file").toURL();
			XaeroOnline.Answer answer = XaeroOnline.fetch(fileUrl.toString());
			assertNotNull(answer);
			URLConnection ahead = new XaeroOnline.Answered(fileUrl, answer);
			URLConnection live = fileUrl.openConnection();
			assertEquals(live.getContentLengthLong(), ahead.getContentLengthLong());
			try (InputStream a = ahead.getInputStream(); InputStream b = live.getInputStream()) {
				assertArrayEquals(b.readAllBytes(), a.readAllBytes());
			}

			URL missingUrl = URI.create(base + "/missing").toURL();
			XaeroOnline.Answer missing = XaeroOnline.fetch(missingUrl.toString());
			assertNotNull(missing);
			URLConnection missingAhead = new XaeroOnline.Answered(missingUrl, missing);
			assertThrows(FileNotFoundException.class, () -> missingUrl.openConnection().getInputStream(), "the live connection");
			assertThrows(FileNotFoundException.class, missingAhead::getInputStream, "the same failure from the answer");

			assertNull(XaeroOnline.fetch(base + "/huge"), "a file Xaero refuses unread is left to Xaero");		} finally {
			server.stop(0);
		}
	}

	@Test
	void aFailureMidFileComesAfterTheBytesRead() throws IOException {
		IOException cut = new IOException("Read timed out");
		XaeroOnline.Answer answer = new XaeroOnline.Answer(-1, "partial\n".getBytes(StandardCharsets.UTF_8), cut);
		URLConnection ahead = new XaeroOnline.Answered(URI.create("http://data.chocolateminecraft.com/x").toURL(), answer);
		try (InputStream in = ahead.getInputStream()) {
			byte[] buffer = new byte[8];
			assertEquals(8, in.read(buffer, 0, 8));
			IOException thrown = assertThrows(IOException.class, () -> in.read(buffer, 0, 8));
			assertEquals("Read timed out", thrown.getMessage());
		}
	}

	@Test
	void nothingFetchedAheadMeansXaeroConnectsItself() throws IOException {
		assertNull(XaeroOnline.answer(URI.create("http://data.chocolateminecraft.com/never-fetched.dat").toURL()));
	}
}
