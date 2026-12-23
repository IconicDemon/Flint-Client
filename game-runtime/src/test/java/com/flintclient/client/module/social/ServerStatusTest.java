package com.flintclient.client.module.social;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.flintclient.client.module.social.ServerStatus.Address;
import com.flintclient.client.module.social.ServerStatus.Srv;
import com.flintclient.client.module.social.ServerStatus.Status;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.BindException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The server-list ping, against fake servers on 127.0.0.1 (as the Flint app's {@code servers/status.rs} tests): a modern
 * server, one that closes after its status, an old 1.6 server, something that isn't a Minecraft server and a closed port; the
 * checks on what servers send; and the background answers and their cache.
 */
class ServerStatusTest {
	/** A 64x64 PNG (one colour): the only size of server icon Minecraft takes. */
	private static final String PNG = "iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAIAAAAlC+aJAAAACXBIWXMAAAABAAAAAQBPJcTWAAAAkklEQVR4nO3PQY0DUBSF0D8JpkZUpdZTRbAgL7lHAfz9f77vMt5xvON4x9EnOBuo8Y7jHUdeIG2gRh1gbaBGHWBtoEYdYG2gRh1gbaBGHWBtoEYdYG2gRh1gbaBGHWBtoEYdYG2gRh1gbaBGHWBtoEYdYG2gRh1gbaBGHWBtoEYdYG2gRh1gbaBGHWBtoEYdYP0ADsgCcRPVmMcAAAAASUVORK5CYII=";
	/** A 1x1 PNG: a picture, but not an icon's size. */
	private static final String PNG_1X1 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";

	private enum Kind {
		MODERN, CLOSE_AFTER_STATUS, LEGACY, GARBAGE
	}

	@BeforeEach
	void forget() {
		ServerStatus.forgetAll();
	}

	private static InetAddress loopback() throws UnknownHostException {
		return InetAddress.getByName("127.0.0.1");
	}

	/** A fake server on 127.0.0.1 that answers each connection in turn, until closed. */
	private static final class Fake implements AutoCloseable {
		final ServerSocket socket;
		final int port;
		final Kind kind;
		final AtomicInteger connections = new AtomicInteger();
		final AtomicReference<String> handshakeHost = new AtomicReference<>();
		final AtomicInteger handshakePort = new AtomicInteger(-1);

		Fake(Kind kind) throws IOException {
			this.kind = kind;
			socket = new ServerSocket(0, 50, loopback());
			port = socket.getLocalPort();
			Thread thread = new Thread(this::serve, "fake Minecraft server");
			thread.setDaemon(true);
			thread.start();
		}

		private void serve() {
			while (!socket.isClosed()) {
				try (Socket s = socket.accept()) {
					connections.incrementAndGet();
					s.setSoTimeout(5000);
					answer(s);
				} catch (IOException e) {
					// Closed, or the client went away.
				}
			}
		}

		private void answer(Socket s) throws IOException {
			InputStream in = new BufferedInputStream(s.getInputStream());
			OutputStream out = s.getOutputStream();
			switch (kind) {
				case MODERN, CLOSE_AFTER_STATUS -> {
					DataInputStream hello = packet(in, 0x00);
					readVarInt(hello);
					byte[] host = new byte[readVarInt(hello)];
					hello.readFully(host);
					// The handshake names the address as written.
					handshakeHost.set(new String(host, StandardCharsets.UTF_8));
					handshakePort.set(hello.readUnsignedShort());
					if (readVarInt(hello) != 1) {
						throw new IOException("not a status handshake");
					}
					packet(in, 0x00);
					byte[] json = """
						{"version":{"name":"§cPaper 1.21.11","protocol":774},"players":{"online":1234,"max":5000},
						 "description":{"text":"Hello ","extra":[{"text":"world","bold":true}]},"favicon":"data:image/png;base64,%s\\n"}
						""".formatted(PNG).getBytes(StandardCharsets.UTF_8);
					ByteArrayOutputStream body = new ByteArrayOutputStream();
					writeVarInt(body, json.length);
					body.writeBytes(json);
					out.write(frame(0x00, body.toByteArray()));
					out.flush();
					if (kind == Kind.CLOSE_AFTER_STATUS) {
						return;
					}
					DataInputStream ping = packet(in, 0x01);
					byte[] payload = new byte[8];
					ping.readFully(payload);
					out.write(frame(0x01, payload));
					out.flush();
				}
				case LEGACY -> {
					byte[] first = in.readNBytes(2);
					if (first.length < 2 || (first[0] & 0xFF) != 0xFE || first[1] != 0x01) {
						// The modern handshake: an old server just drops it.
						return;
					}
					// A 1.6 server reads the whole request (with its MC|PingHost part) before it answers. (Closing a socket with
					// unread bytes resets it on Windows, and the reset discards the answer on the way.)
					byte[] rest = in.readNBytes(ServerStatus.legacyRequest("127.0.0.1", port).length - 2);
					if (rest.length != ServerStatus.legacyRequest("127.0.0.1", port).length - 2) {
						throw new EOFException();
					}
					byte[] text = String.join("\0", "§1", "78", "1.6.4", "§aOld §lserver", "42", "100").getBytes(StandardCharsets.UTF_16BE);
					out.write(0xFF);
					out.write(text.length / 2 >> 8);
					out.write(text.length / 2 & 0xFF);
					out.write(text);
					out.flush();
				}
				case GARBAGE -> {
					in.read(new byte[64]);
					out.write("HTTP/1.1 400 Bad Request\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
					out.flush();
				}
			}
		}

		@Override
		public void close() throws IOException {
			socket.close();
		}
	}

	// ---------- the fake servers' side of the protocol (written here, not borrowed from ServerStatus) ----------

	private static int readVarInt(InputStream in) throws IOException {
		int value = 0;
		for (int i = 0; i < 5; i++) {
			int b = in.read();
			if (b < 0) {
				throw new EOFException();
			}
			value |= (b & 0x7F) << 7 * i;
			if ((b & 0x80) == 0) {
				return value;
			}
		}
		throw new IOException("VarInt too long");
	}

	private static void writeVarInt(ByteArrayOutputStream out, int value) {
		int v = value;
		while ((v & ~0x7F) != 0) {
			out.write(v & 0x7F | 0x80);
			v >>>= 7;
		}
		out.write(v);
	}

	/** Reads a packet that must have {@code id}; the rest of it. */
	private static DataInputStream packet(InputStream in, int id) throws IOException {
		byte[] data = in.readNBytes(readVarInt(in));
		DataInputStream packet = new DataInputStream(new ByteArrayInputStream(data));
		int got = readVarInt(packet);
		if (got != id) {
			throw new IOException("packet " + got + ", not " + id);
		}
		return packet;
	}

	private static byte[] frame(int id, byte[] body) {
		ByteArrayOutputStream inner = new ByteArrayOutputStream();
		writeVarInt(inner, id);
		inner.writeBytes(body);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeVarInt(out, inner.size());
		out.writeBytes(inner.toByteArray());
		return out.toByteArray();
	}

	/** Asks {@code get} until it gives an answer other than {@code previous} and its ping has finished (at most 15 s). */
	private static Status awaitAnswer(String address, @Nullable Status previous) throws InterruptedException {
		long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
		while (System.nanoTime() < until) {
			Status status = ServerStatus.get(address);
			if (status != null && status != previous && !ServerStatus.pinging(address)) {
				return status;
			}
			Thread.sleep(10);
		}
		return fail("no answer for " + address);
	}

	private static int closedPort() throws IOException {
		try (ServerSocket probe = new ServerSocket(0, 1, loopback())) {
			return probe.getLocalPort();
		}
	}

	private static JsonObject json(String text) {
		return JsonParser.parseString(text).getAsJsonObject();
	}

	// ---------- pings ----------

	@Test
	void aModernServerAnswersWithEverythingThePageShows() throws Exception {
		try (Fake fake = new Fake(Kind.MODERN)) {
			Status s = ServerStatus.ping("127.0.0.1", fake.port, true);
			assertTrue(s.online() && !s.legacy(), s::toString);
			assertEquals(1234, s.playersOnline());
			assertEquals(5000, s.playersMax());
			assertEquals("Paper 1.21.11", s.version(), "formatting codes removed");
			assertTrue(s.pingMs() >= 0);
			assertArrayEquals(Base64.getDecoder().decode(PNG), s.favicon(), "the line break removed, the PNG kept");
			assertNull(s.error());
			assertTrue(s.checkedAt() > 0);
			assertEquals("127.0.0.1", fake.handshakeHost.get(), "the handshake names the address as written");
			assertEquals(fake.port, fake.handshakePort.get());
			assertEquals(1, fake.connections.get(), "no 1.6 ping after a good answer");
		}
	}

	@Test
	void aServerThatClosesAfterItsStatusIsStillOnline() throws Exception {
		try (Fake fake = new Fake(Kind.CLOSE_AFTER_STATUS)) {
			Status s = ServerStatus.ping("127.0.0.1", fake.port, true);
			assertTrue(s.online() && s.pingMs() >= 0, s::toString);
			assertEquals(1234, s.playersOnline());
		}
	}

	@Test
	void anOldServerIsReadWithTheLegacyPing() throws Exception {
		try (Fake fake = new Fake(Kind.LEGACY)) {
			Status s = ServerStatus.ping("127.0.0.1", fake.port, true);
			assertTrue(s.online() && s.legacy(), s::toString);
			assertEquals(42, s.playersOnline());
			assertEquals(100, s.playersMax());
			assertEquals("1.6.4", s.version());
			assertTrue(s.pingMs() >= 0);
			assertNull(s.favicon());
			assertEquals(2, fake.connections.get(), "the modern ping first, then the 1.6 one");
		}
	}

	@Test
	void somethingThatIsNotAMinecraftServerIsOfflineWithAReason() throws Exception {
		try (Fake fake = new Fake(Kind.GARBAGE)) {
			Status s = ServerStatus.ping("127.0.0.1", fake.port, true);
			assertFalse(s.online(), s::toString);
			assertEquals(ServerStatus.NOT_UNDERSTOOD, s.error());
			assertEquals(-1, s.playersOnline());
			assertEquals(-1, s.pingMs());
		}
	}

	@Test
	void aClosedPortIsRefused() throws Exception {
		Status s = ServerStatus.ping("127.0.0.1", closedPort(), true);
		assertFalse(s.online());
		assertEquals(ServerStatus.REFUSED, s.error());
	}

	// ---------- answers in the background ----------

	@Test
	void getAnswersInTheBackgroundAndKeepsTheAnswer() throws Exception {
		try (Fake fake = new Fake(Kind.MODERN)) {
			String address = "127.0.0.1:" + fake.port;
			assertNull(ServerStatus.get(address), "nothing yet: the first ping runs in the background");
			Status first = awaitAnswer(address, null);
			assertTrue(first.online(), first::toString);
			assertEquals(1234, first.playersOnline());
			assertSame(first, ServerStatus.get(address), "kept");

			ServerStatus.refresh(address);
			Thread.sleep(200);
			assertSame(first, ServerStatus.get(address), "a refresh keeps an answer under 10 s old");
			assertEquals(1, fake.connections.get());

			ServerStatus.backdate(address, 11_000);
			ServerStatus.refresh(address);
			Status second = awaitAnswer(address, first);
			assertTrue(second.online());
			assertEquals(2, fake.connections.get(), "a refresh asks again once the answer is 10 s old");

			ServerStatus.backdate(address, 61_000);
			assertSame(second, ServerStatus.get(address), "a minute-old answer is shown while the server is asked again");
			Status third = awaitAnswer(address, second);
			assertTrue(third.online());
			assertEquals(3, fake.connections.get());
		}
	}

	@Test
	void aClosedPortIsOfflineAndTheAnswerIsKept() throws Exception {
		int port = closedPort();
		String address = "127.0.0.1:" + port;
		assertNull(ServerStatus.get(address));
		Status s = awaitAnswer(address, null);
		assertFalse(s.online());
		assertEquals(ServerStatus.REFUSED, s.error());
		// Now something listens there, but the answer stands for a minute: no new connection.
		try (ServerSocket listener = new ServerSocket()) {
			listener.bind(new InetSocketAddress(loopback(), port));
			listener.setSoTimeout(300);
			assertSame(s, ServerStatus.get(address));
			assertThrows(SocketTimeoutException.class, listener::accept, "no new ping");
		} catch (BindException e) {
			// The port was taken meanwhile: the first half stands.
		}
	}

	@Test
	void aBadAddressIsOfflineAtOnce() {
		Status bad = ServerStatus.get("not an address");
		assertNotNull(bad);
		assertFalse(bad.online());
		assertEquals("This address doesn't lead to a server.", bad.error());
		assertSame(bad, ServerStatus.get("not an address"), "read once");
		ServerStatus.refresh("not an address");
		assertSame(bad, ServerStatus.get("not an address"));
	}

	// ---------- the checks ----------

	@Test
	void addressesAreReadAsTheFlintAppReadsThem() {
		assertEquals(new Address("play.example.net", 25565, false), ServerStatus.parseAddress("play.example.net"));
		assertEquals(new Address("127.0.0.1", 25570, true), ServerStatus.parseAddress("127.0.0.1:25570"));
		assertEquals(new Address("::1", 25570, true), ServerStatus.parseAddress("[::1]:25570"));
		assertEquals(new Address("::1", 25565, false), ServerStatus.parseAddress("[::1]"));
		assertEquals(new Address("2001:db8::1", 25565, false), ServerStatus.parseAddress("2001:db8::1"));
		assertEquals(new Address("Play.Example.net", 25565, true), ServerStatus.parseAddress("  Play.Example.net:25565 "));
		Address named = ServerStatus.parseAddress("Play.Example.net");
		assertNotNull(named);
		assertEquals("play.example.net:25565", named.key());
		for (String bad : List.of("", "  ", "host:0", "host:99999", "host:", "host:abc", "host:+5", "a b", "http://x", "host/path", "[::1",
			"[::1]x", "§c.example", "x".repeat(254))) {
			assertNull(ServerStatus.parseAddress(bad), bad);
		}
	}

	@Test
	void theHandshakeAsksForTheStatusWithAnyVersion() {
		ByteArrayOutputStream want = new ByteArrayOutputStream();
		want.writeBytes(new byte[] {19, 0x00, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x0F, 9});
		want.writeBytes("127.0.0.1".getBytes(StandardCharsets.US_ASCII));
		want.writeBytes(new byte[] {0x63, (byte) 0xDD, 0x01});
		assertArrayEquals(want.toByteArray(), ServerStatus.handshake("127.0.0.1", 25565));
		assertArrayEquals(new byte[] {1, 0x00}, ServerStatus.packet(0x00, new byte[0]), "the status request");
	}

	@Test
	void theLegacyRequestIsThe16Ping() {
		byte[] r = ServerStatus.legacyRequest("a.b", 25565);
		assertArrayEquals(new byte[] {(byte) 0xFE, 0x01, (byte) 0xFA}, Arrays.copyOf(r, 3));
		assertArrayEquals(ByteBuffer.allocate(4).putInt(25565).array(), Arrays.copyOfRange(r, r.length - 4, r.length));
		ByteArrayOutputStream want = new ByteArrayOutputStream();
		want.writeBytes(new byte[] {(byte) 0xFE, 0x01, (byte) 0xFA, 0, 11});
		want.writeBytes("MC|PingHost".getBytes(StandardCharsets.UTF_16BE));
		want.writeBytes(new byte[] {0, 13, 78, 0, 3, 0, 'a', 0, '.', 0, 'b', 0, 0, 0x63, (byte) 0xDD});
		assertArrayEquals(want.toByteArray(), r);

		// Pre-1.4 answer form.
		Status old = ServerStatus.parseLegacy("A server§3§20".getBytes(StandardCharsets.UTF_16BE), 5);
		assertNotNull(old);
		assertTrue(old.online() && old.legacy());
		assertEquals(3, old.playersOnline());
		assertEquals(20, old.playersMax());
		assertNull(old.version());
		assertEquals(5, old.pingMs());
		// The 1.6 form, with a count that isn't one.
		Status six = ServerStatus.parseLegacy(String.join("\0", "§1", "78", "§61.6.4 ", "motd", "7", "lots").getBytes(StandardCharsets.UTF_16BE), 1);
		assertNotNull(six);
		assertEquals("1.6.4", six.version());
		assertEquals(7, six.playersOnline());
		assertEquals(-1, six.playersMax());
		assertNull(ServerStatus.parseLegacy("no sections".getBytes(StandardCharsets.UTF_16BE), 1));
		assertNull(ServerStatus.parseLegacy("one§section".getBytes(StandardCharsets.UTF_16BE), 1));
		assertNull(ServerStatus.parseLegacy(String.join("\0", "§1", "78", "short").getBytes(StandardCharsets.UTF_16BE), 1));
	}

	@Test
	void faviconsMustBePngs() {
		String prefix = "data:image/png;base64,";
		assertArrayEquals(Base64.getDecoder().decode(PNG), ServerStatus.favicon(prefix + PNG));
		assertArrayEquals(Base64.getDecoder().decode(PNG), ServerStatus.favicon(prefix + PNG.substring(0, 20) + "\r\n" + PNG.substring(20) + "\n"),
			"line breaks in the base64 are removed");
		assertNull(ServerStatus.favicon("data:image/svg+xml;base64,PHN2Zz4="));
		assertNull(ServerStatus.favicon(prefix + "R0lGODlhAQABAAAAACw="), "a GIF named PNG");
		assertNull(ServerStatus.favicon(prefix + "!!!"));
		assertNull(ServerStatus.favicon(prefix + "A".repeat(200_000)));
		assertNull(ServerStatus.favicon(null));
		byte[] big = new byte[ServerStatus.MAX_FAVICON + 1];
		System.arraycopy(Base64.getDecoder().decode(PNG), 0, big, 0, 8);
		assertNull(ServerStatus.favicon(prefix + Base64.getEncoder().encodeToString(big)), "a PNG larger than an icon");
		assertNull(ServerStatus.favicon(prefix + PNG_1X1), "a PNG that isn't 64x64");
		// A PNG whose header says 4096x4096 (a few KB can decode to 64 MB): refused from the header alone.
		byte[] huge = Base64.getDecoder().decode(PNG).clone();
		huge[16] = 0;
		huge[17] = 0;
		huge[18] = 0x10;
		huge[19] = 0;
		huge[20] = 0;
		huge[21] = 0;
		huge[22] = 0x10;
		huge[23] = 0;
		assertNull(ServerStatus.favicon(prefix + Base64.getEncoder().encodeToString(huge)), "a 4096x4096 PNG");
	}

	@Test
	void hostileCountsAndVersionsAreDropped() {
		Status s = ServerStatus.fromJson(json("{\"players\":{\"online\":-5,\"max\":1e12},\"version\":{\"name\":\"\\u0007§k\"}}"), 1);
		assertEquals(-1, s.playersOnline());
		assertEquals(-1, s.playersMax());
		assertNull(s.version());
		Status t = ServerStatus.fromJson(json("{\"players\":{\"online\":\"12\",\"max\":10000001},\"version\":{\"name\":7},\"favicon\":5}"), 1);
		assertEquals(-1, t.playersOnline(), "a count written as text");
		assertEquals(-1, t.playersMax(), "over ten million");
		assertNull(t.version());
		assertNull(t.favicon());
		Status u = ServerStatus.fromJson(json("{\"players\":{\"online\":10000000,\"max\":0},\"version\":{\"name\":\"  Velocity\\t 3.3  "
			+ "x".repeat(60) + "\"}}"), 1);
		assertEquals(10_000_000, u.playersOnline());
		assertEquals(0, u.playersMax());
		assertEquals(("Velocity 3.3 " + "x".repeat(60)).substring(0, 48), u.version(), "whitespace made one space, 48 characters at most");
		Status v = ServerStatus.fromJson(json("{\"players\":[],\"version\":\"1.21\"}"), 1);
		assertTrue(v.online());
		assertEquals(-1, v.playersOnline());
		assertNull(v.version());
		assertEquals(-1, ServerStatus.fromJson(json("{\"players\":{\"online\":5.0}}"), 1).playersOnline(), "not a whole number as written");
	}

	@Test
	void cleanTextLosesCodesAndControlsAndExtraSpace() {
		assertEquals("Paper 1.21.11", ServerStatus.clean("§cPaper\0  \u00a0 1.21.11 §", 48));
		assertEquals("ab ", ServerStatus.clean("ab cd", 3), "cut after the joining space, as the Flint app does");
		assertEquals("", ServerStatus.clean(" \t§k ", 48));
	}

	@Test
	void srvRecordsPickTheLowestPriorityThenTheHighestWeight() {
		Srv a = ServerStatus.srvRecord("10 5 25570 mc.example.net.");
		assertEquals(new Srv("mc.example.net.", 25570, 10, 5), a);
		Srv b = new Srv("Play.Example.net", 25580, 5, 1);
		assertEquals(new Srv("play.example.net", 25580, 5, 1), ServerStatus.best(List.of(a, b)), "priority 5 beats 10");
		Srv heavy = ServerStatus.best(List.of(new Srv("light.example.net", 1, 5, 1), new Srv("heavy.example.net", 2, 5, 9)));
		assertNotNull(heavy);
		assertEquals("heavy.example.net", heavy.target(), "then the highest weight");
		assertEquals(new Srv("ok.example.net", 1, 0, 0), ServerStatus.best(List.of(new Srv("evil host", 1, 0, 0), new Srv("ok.example.net.", 1, 0, 0))));
		assertNull(ServerStatus.best(List.of(new Srv("a.example", 0, 0, 0))));
		assertNull(ServerStatus.best(List.of()));
		assertNull(ServerStatus.srvRecord("1 2 three host"));
		assertNull(ServerStatus.srvRecord("1 2 3"));
		assertNull(ServerStatus.srvRecord("1 2 70000 host"));
	}

	@Test
	void addressesAndSingleNamesAreNeverLookedUp() {
		assertNull(ServerStatus.srv("127.0.0.1"));
		assertNull(ServerStatus.srv("localhost"));
		assertNull(ServerStatus.srv("server"));
		assertNull(ServerStatus.srv("::1"));
		assertTrue(ServerStatus.isIpAddress("10.0.0.255"));
		assertTrue(ServerStatus.isIpAddress("2001:db8::1"));
		assertFalse(ServerStatus.isIpAddress("10.0.0.256"));
		assertFalse(ServerStatus.isIpAddress("1.2.3"));
		assertFalse(ServerStatus.isIpAddress("play.example.net"));
	}

	@Test
	void unreachableServersAreExplained() {
		assertEquals(ServerStatus.REFUSED, ServerStatus.unreachableText(new ConnectException("Connection refused")));
		assertEquals(ServerStatus.REFUSED, ServerStatus.unreachableText(new ConnectException("Connection refused: connect")));
		assertEquals(ServerStatus.TOO_SLOW, ServerStatus.unreachableText(new SocketTimeoutException("Connect timed out")));
		assertEquals(ServerStatus.TOO_SLOW, ServerStatus.unreachableText(new ConnectException("Connection timed out")));
		assertEquals(ServerStatus.NO_SERVER, ServerStatus.unreachableText(new UnknownHostException("nowhere.example")));
		assertEquals(ServerStatus.UNREACHABLE, ServerStatus.unreachableText(new NoRouteToHostException("No route to host")));
		assertEquals(ServerStatus.UNREACHABLE, ServerStatus.unreachableText(null));
	}

	@Test
	void qaStandInsAreReadAndMalformedPartsSkipped() {
		assertTrue(ServerStatus.qaHosts("").isEmpty());
		var hosts = ServerStatus.qaHosts("Play.Emberfall.gg=127.0.0.1:25601, mc.glasswing.net=127.0.0.1:25602,bad,=1.2.3.4:5,x=host:port");
		assertEquals(2, hosts.size());
		assertEquals("127.0.0.1:25601", hosts.get("play.emberfall.gg"));
		assertEquals("127.0.0.1:25602", hosts.get("mc.glasswing.net"));
	}
}
