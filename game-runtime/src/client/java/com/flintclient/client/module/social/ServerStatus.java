package com.flintclient.client.module.social;

import com.flintclient.client.FlintLog;
import com.flintclient.client.perf.ThreadPriority;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Hashtable;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.naming.NamingEnumeration;
import javax.naming.directory.Attribute;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;
import org.jspecify.annotations.Nullable;

/**
 * A Minecraft server's live status for the Partnered servers page: players online, ping and the server's icon. It asks the
 * way the game's own Multiplayer screen does (handshake, status request, ping/pong), and falls back to the old 1.6 ping
 * ({@code 0xFE 0x01}) for servers that don't speak the current protocol. A name without a port is looked up by SRV record
 * first, as the game does. The same checks, limits and texts as the Flint app's Servers page ({@code servers/status.rs} and
 * {@code servers/srv.rs}).
 *
 * <p>Answers are kept for a minute, and at most {@link #PARALLEL} servers are asked at once on Flint's own background threads,
 * so a page that asks every frame never floods anyone. Platform-free (sockets, Gson and JNDI): every Minecraft line compiles
 * it, 1.8.9 included.
 */
public final class ServerStatus {
	/** How long the modern ping may take, and then the 1.6 one. */
	static final int TIMEOUT_MILLIS = 3000;
	/** How long the pong is waited for after the status answer. */
	static final int PONG_MILLIS = 1500;
	/** How long one name server may take to answer an SRV lookup. */
	static final int SRV_MILLIS = 2000;
	static final long CACHE_FOR_MILLIS = 60_000;
	/** A refresh the player asks for still keeps an answer younger than this. */
	static final long FRESH_ENOUGH_MILLIS = 10_000;
	/** How many servers are asked at once. */
	static final int PARALLEL = 8;
	/** How many addresses and answers are kept before old ones are dropped. */
	static final int MAX_ENTRIES = 512;
	/** Status answers carry the favicon and (on modded servers) long mod lists; the protocol allows up to 2 MiB. */
	static final int MAX_PACKET = 2 * 1024 * 1024;
	/** A 64x64 PNG; anything larger isn't a server icon. */
	static final int MAX_FAVICON = 96 * 1024;
	/** A server icon's side: Minecraft takes 64x64 only. */
	public static final int FAVICON_SIDE = 64;
	static final long MAX_COUNT = 10_000_000;
	static final int MAX_VERSION = 48;
	static final int DEFAULT_PORT = 25565;
	private static final int MAX_LEGACY_CHARS = 4096;
	private static final int MAX_SRV_RECORDS = 32;
	/** Addresses a name resolves to that are tried, in order. */
	private static final int MAX_ADDRESSES = 4;
	private static final long CACHE_FOR_NANOS = TimeUnit.MILLISECONDS.toNanos(CACHE_FOR_MILLIS);
	private static final long FRESH_ENOUGH_NANOS = TimeUnit.MILLISECONDS.toNanos(FRESH_ENOUGH_MILLIS);
	private static final String PNG_PREFIX = "data:image/png;base64,";
	private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

	static final String NO_SERVER = "This address doesn't lead to a server.";
	static final String REFUSED = "The server isn't accepting connections.";
	static final String TOO_SLOW = "The server didn't answer in time.";
	static final String UNREACHABLE = "Flint couldn't reach the server.";
	static final String NOT_UNDERSTOOD = "The server answered in a way Flint doesn't understand.";

	/**
	 * One answer. {@code playersOnline}, {@code playersMax} and {@code pingMs}: -1 when unknown. {@code version}: the version
	 * the server names (often a range), without formatting codes. {@code favicon}: the server's icon as PNG bytes (checked to
	 * be a PNG), or null; don't change the array. {@code legacy}: it answered only the old 1.6 ping. {@code error}: why it is
	 * offline (a sentence for the page), null when online. {@code checkedAt}: when it answered, in Unix milliseconds.
	 */
	public record Status(boolean online, long playersOnline, long playersMax, @Nullable String version, long pingMs,
		byte @Nullable [] favicon, boolean legacy, @Nullable String error, long checkedAt) {
	}

	/** An address as written, read: the host (sent in the handshake), the port, and whether the port was written. */
	record Address(String host, int port, boolean portGiven) {
		/** The answer's cache key: the host lower-cased, and the port. */
		String key() {
			return host.toLowerCase(Locale.ROOT) + ":" + port;
		}
	}

	/** An SRV record: where a name's Minecraft server really is. */
	record Srv(String target, int port, int priority, int weight) {
	}

	/** A read address and its cache key. */
	private record Target(Address address, String key) {
	}

	/**
	 * An answer, when it came ({@link System#nanoTime}), and when to ask again: a minute after an online answer; after a failed one
	 * sooner (5 s, then 15 s, then a minute), so a Wi-Fi hiccup doesn't grey out Play for long. {@code failures}: failed answers
	 * in a row.
	 */
	private record Answer(Status status, long at, int failures) {
		long staleAfter() {
			return status.online() ? CACHE_FOR_NANOS : retryNanos(failures);
		}
	}

	/** How long a failed answer stands before the next ping: 5 s after the first failure, 15 s after the second, then a minute. */
	static long retryNanos(int failures) {
		return TimeUnit.SECONDS.toNanos(failures <= 1 ? 5 : failures == 2 ? 15 : 60);
	}

	/** One server's answers: the latest, and whether a ping is running. */
	private static final class Slot {
		volatile @Nullable Answer answer;
		final AtomicBoolean busy = new AtomicBoolean();
	}

	/** Addresses as written: a {@link Target}, or a bad address's answer (a {@link Status}). */
	private static final ConcurrentHashMap<String, Object> TARGETS = new ConcurrentHashMap<>();
	/** Answers by {@link Address#key}. */
	private static final ConcurrentHashMap<String, Slot> SLOTS = new ConcurrentHashMap<>();

	/** The ping threads, made on first use; idle ones end after 30 s. */
	private static final class Pool {
		static final ThreadPoolExecutor POOL = make();

		private static ThreadPoolExecutor make() {
			ThreadPoolExecutor pool = new ThreadPoolExecutor(PARALLEL, PARALLEL, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
				Thread thread = new Thread(task, "Flint server ping");
				thread.setDaemon(true);
				thread.setPriority(ThreadPriority.BACKGROUND);
				return thread;
			});
			pool.allowCoreThreadTimeOut(true);
			return pool;
		}
	}

	/** Reads JSON strictly (no comments, no unquoted names), as the Flint app does. */
	private static final class Json {
		static final TypeAdapter<JsonElement> ELEMENT = new Gson().getAdapter(JsonElement.class);
	}

	private ServerStatus() {
	}

	// ---------- the page's calls ----------

	/**
	 * The latest answer for {@code address} ("host", "host:port" or "[ipv6]:port"), or null while its first ping is still
	 * running. Never blocks: when there is no answer yet, or it is older than a minute, a ping starts in the background (at
	 * most one per address at a time) and the old answer is returned meanwhile. A bad address is answered at once (offline).
	 * Callable every frame from the render thread: a cached, fresh answer allocates nothing.
	 */
	public static @Nullable Status get(String address) {
		Object known = target(address);
		if (known instanceof Status bad) {
			return bad;
		}
		Target target = (Target) known;
		Slot slot = slot(target.key());
		@Nullable Answer answer = slot.answer;
		if (answer == null || System.nanoTime() - answer.at() >= answer.staleAfter()) {
			start(target, slot);
		}
		return answer == null ? null : answer.status();
	}

	/** Asks {@code address} again now (the player's refresh), unless the last answer is under 10 s old. Never blocks. */
	public static void refresh(String address) {
		if (target(address) instanceof Target target) {
			Slot slot = slot(target.key());
			@Nullable Answer answer = slot.answer;
			if (answer == null || System.nanoTime() - answer.at() >= FRESH_ENOUGH_NANOS) {
				start(target, slot);
			}
		}
	}

	private static Object target(String written) {
		Object known = TARGETS.get(written);
		if (known != null) {
			return known;
		}
		if (TARGETS.size() >= MAX_ENTRIES) {
			// Re-read on the next ask: cheap, and a long session can't grow it.
			TARGETS.clear();
		}
		@Nullable Address address = parseAddress(written);
		Object made = address == null ? offline(NO_SERVER) : new Target(address, address.key());
		Object raced = TARGETS.putIfAbsent(written, made);
		return raced != null ? raced : made;
	}

	private static Slot slot(String key) {
		@Nullable Slot slot = SLOTS.get(key);
		if (slot != null) {
			return slot;
		}
		if (SLOTS.size() >= MAX_ENTRIES) {
			// A long session pinging hundreds of servers keeps only the recent answers.
			long now = System.nanoTime();
			SLOTS.values().removeIf(s -> {
				@Nullable Answer a = s.answer;
				return !s.busy.get() && (a == null || now - a.at() >= CACHE_FOR_NANOS);
			});
		}
		return SLOTS.computeIfAbsent(key, k -> new Slot());
	}

	private static void start(Target target, Slot slot) {
		if (!slot.busy.compareAndSet(false, true)) {
			return;
		}
		try {
			Pool.POOL.execute(() -> run(target, slot));
		} catch (RejectedExecutionException e) {
			slot.busy.set(false);
		}
	}

	private static void run(Target target, Slot slot) {
		try {
			Status status;
			try {
				Address a = target.address();
				status = ping(a.host(), a.port(), a.portGiven());
			} catch (RuntimeException e) {
				FlintLog.LOGGER.debug("Server ping of {} failed", target.key(), e);
				status = offline(UNREACHABLE);
			}
			@Nullable Answer before = slot.answer;
			int failures = status.online() ? 0 : (before == null ? 0 : before.failures()) + 1;
			slot.answer = new Answer(status, System.nanoTime(), failures);
		} finally {
			slot.busy.set(false);
		}
	}

	/** For tests: forgets every address and answer. */
	static void forgetAll() {
		TARGETS.clear();
		SLOTS.clear();
	}

	/** For tests: whether a ping of {@code address} is running. */
	static boolean pinging(String address) {
		if (target(address) instanceof Target target) {
			@Nullable Slot slot = SLOTS.get(target.key());
			return slot != null && slot.busy.get();
		}
		return false;
	}

	/** For tests: makes the answer for {@code address} {@code millis} older. */
	static void backdate(String address, long millis) {
		if (target(address) instanceof Target target) {
			@Nullable Slot slot = SLOTS.get(target.key());
			@Nullable Answer answer = slot == null ? null : slot.answer;
			if (slot != null && answer != null) {
				slot.answer = new Answer(answer.status(), answer.at() - TimeUnit.MILLISECONDS.toNanos(millis), answer.failures());
			}
		}
	}

	// ---------- addresses ----------

	/**
	 * Splits "host", "host:port" or "[ipv6]:port" (the port is 25565 when none is written); null for anything that isn't a
	 * plain address. As the Flint app's {@code netprobe::parse_address}.
	 */
	static @Nullable Address parseAddress(String written) {
		String address = written.strip();
		String host;
		@Nullable String port = null;
		if (address.startsWith("[")) {
			int close = address.indexOf(']');
			if (close < 0) {
				return null;
			}
			host = address.substring(1, close);
			String tail = address.substring(close + 1);
			if (tail.startsWith(":")) {
				port = tail.substring(1);
			} else if (!tail.isEmpty()) {
				return null;
			}
		} else {
			int colon = address.lastIndexOf(':');
			if (colon >= 0 && address.lastIndexOf(':', colon - 1) < 0) {
				host = address.substring(0, colon);
				port = address.substring(colon + 1);
			} else {
				host = address;
			}
		}
		if (host.isEmpty() || host.length() > 253) {
			return null;
		}
		for (int i = 0; i < host.length(); i++) {
			char c = host.charAt(i);
			if (!(c < 128 && Character.isLetterOrDigit(c)) && ".-:_".indexOf(c) < 0) {
				return null;
			}
		}
		if (port == null) {
			return new Address(host, DEFAULT_PORT, false);
		}
		int number = digits(port, 5);
		return number >= 1 && number <= 65535 ? new Address(host, number, true) : null;
	}

	/** {@code text} as a number of at most {@code max} digits (0-9 only), or -1. */
	private static int digits(String text, int max) {
		if (text.isEmpty() || text.length() > max) {
			return -1;
		}
		int value = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c < '0' || c > '9') {
				return -1;
			}
			value = value * 10 + (c - '0');
		}
		return value;
	}

	// ---------- the ping ----------

	/**
	 * QA tours: {@code -Dflint.qa.statusHosts=name=127.0.0.1:port,...} sends a listed name's ping to a local stand-in server (the
	 * handshake still names the address as written). Empty in a player's game.
	 */
	private static final java.util.Map<String, String> QA_HOSTS = qaHosts(System.getProperty("flint.qa.statusHosts", ""));

	/** Reads the QA stand-in list ({@code name=host:port,...}); a malformed part is skipped. */
	static java.util.Map<String, String> qaHosts(String spec) {
		java.util.Map<String, String> out = new java.util.HashMap<>();
		for (String part : spec.split(",")) {
			int eq = part.indexOf('=');
			int colon = part.lastIndexOf(':');
			if (eq > 0 && colon > eq + 1 && part.substring(colon + 1).trim().matches("[0-9]{1,5}")) {
				out.put(part.substring(0, eq).trim().toLowerCase(java.util.Locale.ROOT), part.substring(eq + 1).trim());
			}
		}
		return java.util.Map.copyOf(out);
	}

	/**
	 * Asks a server for its status, blocking (up to about 8 s: the SRV lookup, the modern ping, then the 1.6 one). {@code host}
	 * is the address as written (named in the handshake, so a network that routes by name answers for the right server);
	 * {@code portGiven}: the address named a port, so there is no SRV lookup. Never throws.
	 */
	static Status ping(String host, int port, boolean portGiven) {
		if (port < 1 || port > 65535 || host.isEmpty()) {
			return offline(NO_SERVER);
		}
		String connectHost = host;
		int connectPort = port;
		@Nullable String stand = QA_HOSTS.get(host.toLowerCase(java.util.Locale.ROOT));
		if (stand != null) {
			// QA tours only: a listed name is answered by a local stand-in server (never set in a player's game).
			int colon = stand.lastIndexOf(':');
			connectHost = stand.substring(0, colon);
			connectPort = Integer.parseInt(stand.substring(colon + 1));
			portGiven = true;
		}
		if (!portGiven) {
			@Nullable Srv srv = srv(host);
			if (srv != null) {
				connectHost = srv.target();
				connectPort = srv.port();
			}
		}
		try {
			return modern(host, port, connectHost, connectPort);
		} catch (Problem p) {
			if (!p.protocol) {
				return offline(p.text);
			}
		}
		try {
			return legacy(connectHost, connectPort);
		} catch (Problem p) {
			return offline(NOT_UNDERSTOOD);
		}
	}

	static Status offline(String why) {
		return new Status(false, -1, -1, null, -1, null, false, why, System.currentTimeMillis());
	}

	/** Why a ping failed: no connection or too slow ({@code text} says which), or an answer that isn't a status answer. */
	private static final class Problem extends Exception {
		private static final long serialVersionUID = 1L;
		final String text;
		final boolean protocol;

		Problem(String text, boolean protocol) {
			super(text, null, false, false);
			this.text = text;
			this.protocol = protocol;
		}
	}

	private static Problem protocol() {
		return new Problem(NOT_UNDERSTOOD, true);
	}

	private static Problem tooSlow() {
		return new Problem(TOO_SLOW, false);
	}

	/** The current protocol: handshake, status request, the status answer, then ping/pong. All of it within 3 s. */
	private static Status modern(String host, int port, String connectHost, int connectPort) throws Problem {
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MILLIS);
		Socket socket = connect(connectHost, connectPort, deadline);
		try {
			try {
				socket.setTcpNoDelay(true);
			} catch (IOException ignored) {
				// Only a little slower.
			}
			InputStream in = new BufferedInputStream(socket.getInputStream());
			OutputStream out = socket.getOutputStream();
			long asked = System.nanoTime();
			ByteArrayOutputStream hello = new ByteArrayOutputStream();
			hello.writeBytes(handshake(host, port));
			hello.writeBytes(packet(0x00, new byte[0]));
			out.write(hello.toByteArray());
			out.flush();
			Packet answer = readPacket(in, socket, deadline);
			long statusMs = millisSince(asked);
			if (answer.id() != 0x00) {
				throw protocol();
			}
			JsonObject json = statusJson(answer.body());
			return fromJson(json, pong(in, out, socket, deadline, statusMs));
		} catch (IOException e) {
			throw protocol();
		} finally {
			closeQuietly(socket);
		}
	}

	/** The ping/pong latency; a server that closes after its status (some proxies do) is timed by its status answer. */
	private static long pong(InputStream in, OutputStream out, Socket socket, long deadline, long statusMs) {
		long payload = ThreadLocalRandom.current().nextLong();
		long sent = System.nanoTime();
		try {
			out.write(packet(0x01, ByteBuffer.allocate(8).putLong(payload).array()));
			out.flush();
			Packet pong = readPacket(in, socket, Math.min(deadline, sent + TimeUnit.MILLISECONDS.toNanos(PONG_MILLIS)));
			if (pong.id() == 0x01 && pong.body().length >= 8 && ByteBuffer.wrap(pong.body()).getLong() == payload) {
				return millisSince(sent);
			}
		} catch (IOException | Problem e) {
			// Closed, too slow or wrong: the status answer's time.
		}
		return statusMs;
	}

	/** The status answer's JSON object: a string (VarInt length, UTF-8) holding strict JSON. */
	private static JsonObject statusJson(byte[] body) throws Problem {
		@Nullable VarInt length = readVarInt(body, 0);
		if (length == null || length.value() < 0 || (long) length.size() + length.value() > body.length) {
			throw protocol();
		}
		try {
			String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(body, length.size(), length.value())).toString();
			JsonReader reader = new JsonReader(new StringReader(text));
			JsonElement json = Json.ELEMENT.read(reader);
			if (json == null || !json.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT) {
				throw protocol();
			}
			return json.getAsJsonObject();
		} catch (IOException | RuntimeException | StackOverflowError e) {
			// Not UTF-8, not JSON, or nested too deep.
			throw protocol();
		}
	}

	/** A status answer's fields, checked. */
	static Status fromJson(JsonObject json, long pingMs) {
		JsonElement players = json.get("players");
		@Nullable String version = string(member(json.get("version"), "name"));
		@Nullable String cleanVersion = version == null ? null : clean(version, MAX_VERSION);
		return new Status(true, count(member(players, "online")), count(member(players, "max")),
			cleanVersion == null || cleanVersion.isEmpty() ? null : cleanVersion, pingMs, favicon(string(json.get("favicon"))), false, null,
			System.currentTimeMillis());
	}

	private static @Nullable JsonElement member(@Nullable JsonElement element, String name) {
		return element != null && element.isJsonObject() ? element.getAsJsonObject().get(name) : null;
	}

	private static @Nullable String string(@Nullable JsonElement element) {
		return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString() ? element.getAsString() : null;
	}

	/** A whole JSON number from 0 to 10,000,000 (as written: 1e3 or 5.0 don't count), else -1. */
	private static long count(@Nullable JsonElement element) {
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
			return -1;
		}
		return number(element.getAsString());
	}

	/** {@code text} as a whole number from 0 to 10,000,000, else -1. */
	private static long number(String text) {
		try {
			long n = Long.parseLong(text.strip());
			return n >= 0 && n <= MAX_COUNT ? n : -1;
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	/**
	 * {@code text} without formatting codes ({@code §} and the character after it) and control characters, its whitespace
	 * runs made one space (none at the ends), cut to {@code max} characters.
	 */
	static String clean(String text, int max) {
		StringBuilder noCodes = new StringBuilder(Math.min(text.length(), 1024));
		for (int i = 0; i < text.length();) {
			int c = text.codePointAt(i);
			i += Character.charCount(c);
			if (c == '§') {
				if (i < text.length()) {
					i += Character.charCount(text.codePointAt(i));
				}
			} else if (!Character.isISOControl(c)) {
				noCodes.appendCodePoint(c);
			}
		}
		StringBuilder out = new StringBuilder(Math.min(noCodes.length(), max * 2));
		int taken = 0;
		boolean gap = false;
		for (int i = 0; i < noCodes.length() && taken < max;) {
			int c = noCodes.codePointAt(i);
			i += Character.charCount(c);
			if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
				gap = out.length() > 0;
				continue;
			}
			if (gap) {
				gap = false;
				out.append(' ');
				if (++taken >= max) {
					break;
				}
			}
			out.appendCodePoint(c);
			taken++;
		}
		return out.toString();
	}

	/**
	 * A {@code data:image/png;base64,} favicon that really is a 64x64 PNG (as Minecraft takes them), as its bytes (line breaks
	 * some servers put in the base64 removed). Its size is read from its header, before anything is decoded. Anything else: null.
	 */
	static byte @Nullable [] favicon(@Nullable String raw) {
		if (raw == null || !raw.startsWith(PNG_PREFIX)) {
			return null;
		}
		StringBuilder data = new StringBuilder(Math.min(raw.length(), MAX_FAVICON * 2));
		for (int i = PNG_PREFIX.length(); i < raw.length();) {
			int c = raw.codePointAt(i);
			i += Character.charCount(c);
			if (!(Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0x85)) {
				data.appendCodePoint(c);
			}
		}
		if (data.length() > MAX_FAVICON * 4 / 3 + 4) {
			return null;
		}
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(data.toString());
		} catch (IllegalArgumentException e) {
			return null;
		}
		if (bytes.length > MAX_FAVICON || bytes.length < PNG_SIGNATURE.length) {
			return null;
		}
		for (int i = 0; i < PNG_SIGNATURE.length; i++) {
			if (bytes[i] != PNG_SIGNATURE[i]) {
				return null;
			}
		}
		int[] size = com.flintclient.client.render.PictureHeader.pngSize(bytes);
		return size != null && size[0] == FAVICON_SIDE && size[1] == FAVICON_SIDE ? bytes : null;
	}

	// ---------- the 1.6 ping ----------

	/**
	 * The 1.6 ping: {@code 0xFE 0x01} (and the {@code MC|PingHost} plugin message 1.6 sends); the answer is a kick packet whose
	 * UTF-16 text is {@code §1\0protocol\0version\0motd\0online\0max}. Servers from before 1.4 answer {@code motd§online§max}.
	 * Within 3 s.
	 */
	private static Status legacy(String host, int port) throws Problem {
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MILLIS);
		Socket socket = connect(host, port, deadline);
		try {
			InputStream in = socket.getInputStream();
			OutputStream out = socket.getOutputStream();
			long asked = System.nanoTime();
			out.write(legacyRequest(host, port));
			out.flush();
			byte[] head = new byte[3];
			readFully(in, socket, deadline, head);
			if ((head[0] & 0xFF) != 0xFF) {
				throw protocol();
			}
			int chars = (head[1] & 0xFF) << 8 | head[2] & 0xFF;
			if (chars == 0 || chars > MAX_LEGACY_CHARS) {
				throw protocol();
			}
			byte[] body = new byte[chars * 2];
			readFully(in, socket, deadline, body);
			@Nullable Status status = parseLegacy(body, millisSince(asked));
			if (status == null) {
				throw protocol();
			}
			return status;
		} catch (IOException e) {
			throw protocol();
		} finally {
			closeQuietly(socket);
		}
	}

	/** The 1.6 client's ping, byte for byte. */
	static byte[] legacyRequest(String host, int port) {
		byte[] channel = "MC|PingHost".getBytes(StandardCharsets.UTF_16BE);
		byte[] name = host.getBytes(StandardCharsets.UTF_16BE);
		ByteArrayOutputStream out = new ByteArrayOutputStream(64);
		out.write(0xFE);
		out.write(0x01);
		out.write(0xFA);
		writeShort(out, channel.length / 2);
		out.writeBytes(channel);
		writeShort(out, 7 + name.length);
		// The 1.6.4 protocol.
		out.write(78);
		writeShort(out, name.length / 2);
		out.writeBytes(name);
		out.writeBytes(ByteBuffer.allocate(4).putInt(port).array());
		return out.toByteArray();
	}

	/** The text of a legacy kick answer (UTF-16 big-endian), or null when it isn't one. */
	static @Nullable Status parseLegacy(byte[] body, long pingMs) {
		String text = new String(body, StandardCharsets.UTF_16BE);
		@Nullable String version;
		long online;
		long max;
		if (text.startsWith("§1\0")) {
			String[] parts = text.substring(3).split("\0", -1);
			if (parts.length < 5) {
				return null;
			}
			version = clean(parts[1], MAX_VERSION);
			online = number(parts[3]);
			max = number(parts[4]);
		} else {
			int last = text.lastIndexOf('§');
			int middle = last <= 0 ? -1 : text.lastIndexOf('§', last - 1);
			if (middle < 0) {
				return null;
			}
			version = null;
			online = number(text.substring(middle + 1, last));
			max = number(text.substring(last + 1));
		}
		return new Status(true, online, max, version == null || version.isEmpty() ? null : version, pingMs, null, true, null,
			System.currentTimeMillis());
	}

	// ---------- SRV records ----------

	/**
	 * Where {@code host}'s Minecraft SRV record ({@code _minecraft._tcp.host}) points, or null: no record, an IP address, a
	 * single name or localhost, or any failure. Asked through JNDI's DNS, with the system's name servers, as the game does.
	 */
	static @Nullable Srv srv(String host) {
		if (isIpAddress(host) || host.indexOf('.') < 0 || host.equalsIgnoreCase("localhost")) {
			return null;
		}
		String name = "_minecraft._tcp." + trimDots(host);
		List<Srv> records = new ArrayList<>();
		@Nullable DirContext context = null;
		try {
			Hashtable<String, String> env = new Hashtable<>();
			env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
			env.put("java.naming.provider.url", "dns:");
			env.put("com.sun.jndi.dns.timeout.initial", String.valueOf(SRV_MILLIS));
			env.put("com.sun.jndi.dns.timeout.retries", "1");
			context = new InitialDirContext(env);
			Attribute attribute = context.getAttributes(name, new String[] {"SRV"}).get("SRV");
			if (attribute == null) {
				return null;
			}
			NamingEnumeration<?> values = attribute.getAll();
			while (values.hasMore() && records.size() < MAX_SRV_RECORDS) {
				@Nullable Srv record = srvRecord(String.valueOf(values.next()));
				if (record != null) {
					records.add(record);
				}
			}
		} catch (Exception | LinkageError e) {
			// No record, no DNS, or a Java without JNDI's DNS: the address is used as written.
			return null;
		} finally {
			if (context != null) {
				try {
					context.close();
				} catch (Exception ignored) {
					// Nothing left to do.
				}
			}
		}
		return best(records);
	}

	/** An SRV record's text, "priority weight port target", or null. */
	static @Nullable Srv srvRecord(String text) {
		String[] parts = text.strip().split("\\s+");
		if (parts.length != 4) {
			return null;
		}
		int priority = digits(parts[0], 5);
		int weight = digits(parts[1], 5);
		int port = digits(parts[2], 5);
		if (priority < 0 || priority > 65535 || weight < 0 || weight > 65535 || port < 0 || port > 65535) {
			return null;
		}
		return new Srv(parts[3], port, priority, weight);
	}

	/** The record to use: the lowest priority, then the highest weight. A target that isn't a plain host name is skipped. */
	static @Nullable Srv best(List<Srv> records) {
		@Nullable Srv best = null;
		for (Srv record : records) {
			String target = trimDots(record.target());
			if (record.port() <= 0 || record.port() > 65535 || target.isEmpty() || target.length() > 253 || !hostName(target)) {
				continue;
			}
			if (best == null || record.priority() < best.priority() || record.priority() == best.priority() && record.weight() > best.weight()) {
				best = new Srv(target.toLowerCase(Locale.ROOT), record.port(), record.priority(), record.weight());
			}
		}
		return best;
	}

	private static boolean hostName(String text) {
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (!(c < 128 && Character.isLetterOrDigit(c)) && c != '-' && c != '.') {
				return false;
			}
		}
		return true;
	}

	/** An IPv4 address (four numbers up to 255) or an IPv6 one (a host name never has a colon). */
	static boolean isIpAddress(String host) {
		if (host.indexOf(':') >= 0) {
			return true;
		}
		String[] parts = host.split("\\.", -1);
		if (parts.length != 4) {
			return false;
		}
		for (String part : parts) {
			int n = digits(part, 3);
			if (n < 0 || n > 255) {
				return false;
			}
		}
		return true;
	}

	private static String trimDots(String name) {
		int end = name.length();
		while (end > 0 && name.charAt(end - 1) == '.') {
			end--;
		}
		return name.substring(0, end);
	}

	// ---------- the wire ----------

	/** A connection to {@code host:port} (each address it resolves to in turn, the first few), by {@code deadline}. */
	private static Socket connect(String host, int port, long deadline) throws Problem {
		InetAddress[] all;
		try {
			all = InetAddress.getAllByName(host);
		} catch (UnknownHostException e) {
			throw new Problem(NO_SERVER, false);
		} catch (RuntimeException e) {
			throw new Problem(UNREACHABLE, false);
		}
		@Nullable IOException last = null;
		for (int i = 0; i < all.length && i < MAX_ADDRESSES; i++) {
			long left = deadline - System.nanoTime();
			if (left <= 0) {
				throw tooSlow();
			}
			Socket socket = new Socket();
			try {
				socket.connect(new InetSocketAddress(all[i], port), (int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(left)));
				return socket;
			} catch (IOException e) {
				closeQuietly(socket);
				last = e;
			}
		}
		throw new Problem(unreachableText(last), false);
	}

	/** Why a connection failed, for the page (the Flint app's {@code unreachable_text}). */
	static String unreachableText(@Nullable IOException e) {
		if (e instanceof SocketTimeoutException) {
			return TOO_SLOW;
		}
		if (e instanceof UnknownHostException) {
			return NO_SERVER;
		}
		String message = e == null || e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
		if (e instanceof ConnectException && message.contains("refused")) {
			return REFUSED;
		}
		if (message.contains("timed out")) {
			return TOO_SLOW;
		}
		if (message.contains("lookup") || message.contains("resolve")) {
			return NO_SERVER;
		}
		return UNREACHABLE;
	}

	/** A packet as read: its id and the rest. */
	record Packet(int id, byte[] body) {
	}

	/** A VarInt read from bytes: its value and how many bytes it used. */
	private record VarInt(int value, int size) {
	}

	/** Reads one length-prefixed packet (at most {@link #MAX_PACKET}) by {@code deadline}. */
	private static Packet readPacket(InputStream in, Socket socket, long deadline) throws Problem {
		try {
			int length = 0;
			byte[] one = new byte[1];
			for (int i = 0;; i++) {
				if (i >= 5) {
					throw protocol();
				}
				readFully(in, socket, deadline, one);
				length |= (one[0] & 0x7F) << 7 * i;
				if ((one[0] & 0x80) == 0) {
					break;
				}
			}
			if (length <= 0 || length > MAX_PACKET) {
				throw protocol();
			}
			byte[] data = new byte[length];
			readFully(in, socket, deadline, data);
			@Nullable VarInt id = readVarInt(data, 0);
			if (id == null) {
				throw protocol();
			}
			byte[] body = new byte[data.length - id.size()];
			System.arraycopy(data, id.size(), body, 0, body.length);
			return new Packet(id.value(), body);
		} catch (SocketTimeoutException e) {
			throw tooSlow();
		} catch (IOException e) {
			throw protocol();
		}
	}

	/** Fills {@code buffer}, each read bounded by what is left until {@code deadline}. */
	private static void readFully(InputStream in, Socket socket, long deadline, byte[] buffer) throws IOException {
		int at = 0;
		while (at < buffer.length) {
			long left = deadline - System.nanoTime();
			if (left <= 0) {
				throw new SocketTimeoutException();
			}
			socket.setSoTimeout((int) Math.max(1, Math.min(Integer.MAX_VALUE, TimeUnit.NANOSECONDS.toMillis(left))));
			int n = in.read(buffer, at, buffer.length - at);
			if (n < 0) {
				throw new EOFException();
			}
			at += n;
		}
	}

	private static @Nullable VarInt readVarInt(byte[] bytes, int from) {
		int value = 0;
		for (int i = 0; i < 5 && from + i < bytes.length; i++) {
			int b = bytes[from + i];
			value |= (b & 0x7F) << 7 * i;
			if ((b & 0x80) == 0) {
				return new VarInt(value, i + 1);
			}
		}
		return null;
	}

	private static void writeVarInt(ByteArrayOutputStream out, int value) {
		int v = value;
		while ((v & ~0x7F) != 0) {
			out.write(v & 0x7F | 0x80);
			v >>>= 7;
		}
		out.write(v);
	}

	private static void writeShort(ByteArrayOutputStream out, int value) {
		out.write(value >>> 8 & 0xFF);
		out.write(value & 0xFF);
	}

	/** A packet: its length, its id and {@code body}. */
	static byte[] packet(int id, byte[] body) {
		ByteArrayOutputStream inner = new ByteArrayOutputStream(body.length + 5);
		writeVarInt(inner, id);
		inner.writeBytes(body);
		ByteArrayOutputStream out = new ByteArrayOutputStream(inner.size() + 5);
		writeVarInt(out, inner.size());
		out.writeBytes(inner.toByteArray());
		return out.toByteArray();
	}

	/** The handshake for a status request: any protocol version (-1), the address as written, next state "status". */
	static byte[] handshake(String host, int port) {
		byte[] name = host.getBytes(StandardCharsets.UTF_8);
		ByteArrayOutputStream body = new ByteArrayOutputStream(name.length + 16);
		writeVarInt(body, -1);
		writeVarInt(body, name.length);
		body.writeBytes(name);
		writeShort(body, port);
		writeVarInt(body, 1);
		return packet(0x00, body.toByteArray());
	}

	private static long millisSince(long start) {
		return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
	}

	private static void closeQuietly(Socket socket) {
		try {
			socket.close();
		} catch (IOException ignored) {
			// Closing anyway.
		}
	}
}
