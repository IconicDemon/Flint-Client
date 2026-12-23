package com.flintclient.client.thirdparty;

import com.flintclient.client.FlintLog;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;

/**
 * Xaero's mods read small files from Xaero's server while the game starts, and wait for them on the render thread: XaeroLib's
 * supporter list ({@code Patreon.checkPatreon}, while the mods initialise) and the Minimap's and World Map's update checks
 * ({@code Internet.checkModVersion}, on the loading screen). On a slow route each costs about a second of start-up, and the
 * update check showed as a 1.2 s frozen loading screen in a player's 26.4 log.
 *
 * <p>Flint asks Xaero's server for the same files while the game is still starting (at pre-launch, on a worker), and hands
 * Xaero the answer when it asks ({@code XaeroOnlineMixin}). Xaero's own code still runs where and when it always did, with its
 * own settings, on the same bytes; it just doesn't wait for the network. The request is the one Xaero makes (same address,
 * same Java connection, same 900 ms timeouts), so a failure the worker met is the failure Xaero sees, logged by Xaero as
 * before. Anything Flint has no answer for (a file it didn't fetch, an answer too big, one not ready within a few seconds) and
 * Xaero simply connects itself, as without Flint.
 *
 * <p>Only when XaeroLib is installed and its own setting allows going online ({@code allow_internet_access = true} in
 * {@code config/xaero/lib/common.cfg}; nothing is fetched when it's off or unreadable), and only the addresses Xaero itself
 * asked for on the previous start ({@code config/flintclient/xaero-online.txt}, rewritten when they change), on Xaero's own
 * host. The first start after installing has nothing to fetch ahead: Xaero connects itself, and Flint notes the addresses.
 */
public final class XaeroOnline {
	/** Xaero's own connect and read timeouts. */
	private static final int TIMEOUT_MS = 900;
	/** Xaero refuses a file said to be longer than this without reading it. */
	static final long XAERO_LIMIT = 524_288L;
	/** A body Flint keeps at most; a longer one is left for Xaero to read itself. */
	private static final int KEEP_LIMIT = 1 << 20;
	/** How long Xaero may wait for a fetch still under way (less than fetching again would take) before connecting itself. */
	private static final long WAIT_MS = 3_000L;
	private static final int MAX_ADDRESSES = 8;
	private static final Pattern ALLOW = Pattern.compile("^\\s*allow_internet_access\\s*=\\s*(\\S+)\\s*$", Pattern.MULTILINE);

	private static final Map<String, CompletableFuture<@Nullable Answer>> AHEAD = new ConcurrentHashMap<>();
	private static final Set<String> ASKED = new LinkedHashSet<>();
	private static volatile @Nullable Path listFile;
	private static volatile List<String> listed = List.of();
	private static volatile boolean remembered;

	private XaeroOnline() {
	}

	/** What Xaero's server said to one request: its stated length, the bytes read, and the failure that ended it, if any. */
	record Answer(long length, byte[] body, @Nullable IOException failure) {
	}

	/** At pre-launch: fetches what Xaero asked for last time on a worker, when XaeroLib is installed and may go online. */
	public static void start(Path configDir) {
		if (!FabricLoader.getInstance().isModLoaded("xaerolib")) {
			return;
		}
		Path list = configDir.resolve("flintclient").resolve("xaero-online.txt");
		listFile = list;
		Thread worker = new Thread(() -> fetchAhead(configDir, list), "Flint Xaero ahead");
		worker.setDaemon(true);
		worker.start();
	}

	private static void fetchAhead(Path configDir, Path list) {
		try {
			List<String> addresses = readList(list);
			listed = addresses;
			if (addresses.isEmpty() || !allowsInternet(configDir.resolve("xaero").resolve("lib").resolve("common.cfg"))) {
				return;
			}
			for (String address : addresses) {
				AHEAD.put(address, new CompletableFuture<>());
			}
			long began = System.nanoTime();
			int ready = 0;
			for (String address : addresses) {
				Answer answer = fetch(address);
				if (answer != null) {
					ready++;
				}
				CompletableFuture<@Nullable Answer> slot = AHEAD.get(address);
				if (slot != null) {
					slot.complete(answer);
				}
			}
			FlintLog.LOGGER.info("Flint: read {} of Xaero's {} start-up files ahead in {} ms, so Xaero doesn't wait for its server", ready,
				addresses.size(), (System.nanoTime() - began) / 1_000_000);
		} catch (RuntimeException | LinkageError e) {
			AHEAD.values().forEach(slot -> slot.complete(null));
			FlintLog.LOGGER.debug("Flint: couldn't read Xaero's start-up files ahead; Xaero reads them itself", e);
		}
	}

	/**
	 * Xaero opens a connection to {@code url}: the answer fetched ahead, or null when there is none (Xaero connects itself).
	 * Each answer is handed out once. Called on whichever thread Xaero calls from.
	 */
	public static @Nullable URLConnection answer(URL url) {
		String address = url.toString();
		synchronized (ASKED) {
			ASKED.add(address);
		}
		CompletableFuture<@Nullable Answer> slot = AHEAD.remove(address);
		if (slot == null) {
			return null;
		}
		try {
			Answer answer = slot.get(WAIT_MS, TimeUnit.MILLISECONDS);
			return answer == null ? null : new Answered(url, answer);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} catch (ExecutionException | TimeoutException e) {
			return null;
		}
	}

	/**
	 * The title screen is up, so Xaero's start-up requests are over: the addresses it asked for this time are the ones to fetch
	 * ahead next time (none: the list goes). Once per run, written on a worker.
	 */
	public static void remember() {
		Path list = listFile;
		if (list == null || remembered) {
			return;
		}
		remembered = true;
		List<String> asked;
		synchronized (ASKED) {
			asked = ASKED.stream().filter(XaeroOnline::xaeroHost).limit(MAX_ADDRESSES).toList();
		}
		if (asked.equals(listed)) {
			return;
		}
		Thread writer = new Thread(() -> {
			try {
				writeList(list, asked);
			} catch (IOException | RuntimeException e) {
				FlintLog.LOGGER.debug("Flint: couldn't note Xaero's start-up files", e);
			}
		}, "Flint Xaero ahead");
		writer.setDaemon(true);
		writer.start();
	}

	/** One request as Xaero makes it; null when it is no use to Xaero (too big, or not a request Flint can make). */
	static @Nullable Answer fetch(String address) {
		URLConnection connection;
		long length;
		try {
			connection = URI.create(address).toURL().openConnection();
			connection.setReadTimeout(TIMEOUT_MS);
			connection.setConnectTimeout(TIMEOUT_MS);
			length = connection.getContentLengthLong();
		} catch (IOException | RuntimeException e) {
			return null;
		}
		if (length > XAERO_LIMIT) {
			return null;
		}
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		try (InputStream in = connection.getInputStream()) {
			byte[] buffer = new byte[8192];
			int read;
			while ((read = in.read(buffer)) != -1) {
				body.write(buffer, 0, read);
				if (body.size() > KEEP_LIMIT) {
					return null;
				}
			}
		} catch (IOException e) {
			return new Answer(length, body.toByteArray(), e);
		} catch (RuntimeException e) {
			return null;
		}
		return new Answer(length, body.toByteArray(), null);
	}

	/** XaeroLib's own setting: true only when the file says {@code allow_internet_access = true}. */
	static boolean allowsInternet(Path commonConfig) {
		try {
			Matcher matcher = ALLOW.matcher(Files.readString(commonConfig, StandardCharsets.UTF_8));
			return matcher.find() && "true".equals(matcher.group(1).toLowerCase(Locale.ROOT));
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	/** Only Xaero's own server, plain web addresses. */
	static boolean xaeroHost(String address) {
		try {
			URI uri = URI.create(address);
			String scheme = uri.getScheme();
			String host = uri.getHost();
			return ("http".equals(scheme) || "https".equals(scheme)) && host != null
				&& (host.equals("chocolateminecraft.com") || host.endsWith(".chocolateminecraft.com"));
		} catch (RuntimeException e) {
			return false;
		}
	}

	static List<String> readList(Path list) {
		try {
			if (!Files.isRegularFile(list)) {
				return List.of();
			}
			List<String> addresses = new ArrayList<>();
			for (String line : Files.readAllLines(list, StandardCharsets.UTF_8)) {
				String address = line.strip();
				if (!address.isEmpty() && xaeroHost(address) && !addresses.contains(address) && addresses.size() < MAX_ADDRESSES) {
					addresses.add(address);
				}
			}
			return List.copyOf(addresses);
		} catch (IOException | RuntimeException e) {
			return List.of();
		}
	}

	static void writeList(Path list, List<String> addresses) throws IOException {
		if (addresses.isEmpty()) {
			Files.deleteIfExists(list);
			return;
		}
		Files.createDirectories(list.getParent());
		Path temp = list.resolveSibling(list.getFileName() + ".tmp");
		Files.writeString(temp, String.join("\n", addresses) + "\n", StandardCharsets.UTF_8);
		Files.move(temp, list, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
	}

	/** Xaero's connection, answered from what was fetched: the stated length, then the bytes, then the failure if one ended them. */
	static final class Answered extends URLConnection {
		private final Answer answer;

		Answered(URL url, Answer answer) {
			super(url);
			this.answer = answer;
			connected = true;
		}

		@Override
		public void connect() {
		}

		@Override
		public long getContentLengthLong() {
			return answer.length();
		}

		@Override
		public int getContentLength() {
			long length = answer.length();
			return length > Integer.MAX_VALUE ? -1 : (int) length;
		}

		@Override
		public InputStream getInputStream() throws IOException {
			IOException failure = answer.failure();
			if (failure != null && answer.body().length == 0) {
				throw failure;
			}
			return new FilterInputStream(new ByteArrayInputStream(answer.body())) {
				@Override
				public int read() throws IOException {
					int value = super.read();
					if (value == -1 && failure != null) {
						throw failure;
					}
					return value;
				}

				@Override
				public int read(byte[] buffer, int offset, int length) throws IOException {
					int read = super.read(buffer, offset, length);
					if (read == -1 && length > 0 && failure != null) {
						throw failure;
					}
					return read;
				}
			};
		}
	}
}
