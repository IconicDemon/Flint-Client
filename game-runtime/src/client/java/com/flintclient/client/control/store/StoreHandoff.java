package com.flintclient.client.control.store;

import com.flintclient.client.FlintLog;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The launcher's Store handoff (launcher docs/STORE-INTEGRATION.md, "Game handoff (v1)"): {@value #FILE} in the game directory,
 * written by the launcher at every launch and rewritten while the game runs when the player equips or removes something:
 *
 * <pre>{@code
 * {"schema": 1, "contractVersion": 1, "storeBaseUrl": "https://store.flintclient.com",
 *  "publicCosmeticsUrl": "https://store.flintclient.com/api/v1/players/cosmetics/", "equipRevision": 0,
 *  "assetCacheDir": "C:/Users/me/AppData/Roaming/Flint Client/cache/assets"}
 * }</pre>
 *
 * <p>{@code assetCacheDir} (optional): the launcher's cache of verified cosmetic files ({@link AssetCache}), shared by every
 * game it starts; an absolute folder, else it is left out (the game then keeps its own in the profile).
 *
 * <p>{@code wearing} (optional, Flint 1.0.5): what the player just equipped in the launcher while its {@code PUT /me/equipped/} is
 * on its way: {@code {"uuid": "<32 lowercase hex>", "slot": "cape"|"back"|"head"|"aura"|"pet"|"shield"|"hands",
 * "cosmeticId": "<id>"|null}} (null: the slot taken off). The game shows it on that player at once and keeps it over the
 * public lookup for that slot while it is there; the launcher clears it (moving {@code equipRevision}) once the Store answered,
 * and the lookup asked then is the truth. Read leniently: anything else there is no {@code wearing}, never a bad file.
 *
 * <p>A hint, never proof of anything: it only says which Store to ask and when to ask about your own player again. A file
 * that is missing, unreadable, larger than {@link #MAX_BYTES}, of another {@code schema} or {@code contractVersion}, with a
 * {@code storeBaseUrl} that isn't {@code https} (or {@code http} on localhost/127.0.0.1), or a {@code publicCosmeticsUrl} that
 * isn't that Store's lookup, is ignored: the built-in Store is used. {@code equipRevision} is compared for inequality only (it
 * goes back to 0 when the launcher restarts).
 *
 * <p>{@link #poll} looks at the file's modification time and size (one {@code stat}) and reads it only when either changed. Game
 * thread. Pure Java. In the game ({@link #statInBackground}) the stat and the read happen on a daemon thread every 50 ms and the
 * game thread only takes the latest result: a stat of a file Windows Defender or a sync client holds blocked the render thread
 * for 255 ms in one QA flight (r8perf, JFR: {@code getLastModifiedTime0} under {@code poll}); the equip still shows within a tick.
 */
public final class StoreHandoff {
	public static final String FILE = ".flint-store.json";
	/** The file layout this runtime reads. */
	static final int SCHEMA = 1;
	static final int MAX_BYTES = 16 * 1024;

	/** What a usable file says. */
	public record Contents(StoreEndpoint endpoint, long equipRevision, @Nullable Path assetCacheDir, @Nullable Wearing wearing) {
		public Contents(StoreEndpoint endpoint, long equipRevision) {
			this(endpoint, equipRevision, null, null);
		}

		public Contents(StoreEndpoint endpoint, long equipRevision, @Nullable Path assetCacheDir) {
			this(endpoint, equipRevision, assetCacheDir, null);
		}
	}

	/** {@code wearing}: {@code player} just equipped {@code cosmeticId} (null: nothing) in {@code slot} in the launcher. */
	public record Wearing(java.util.UUID player, String slot, @Nullable String cosmeticId) {
	}

	/** The slots {@code wearing} may name (the Store's, as {@code CosmeticKinds.SLOTS}). */
	private static final java.util.Set<String> SLOTS = java.util.Set.of("cape", "back", "head", "aura", "pet", "shield", "hands");

	private final Path file;
	/** The same file for the two cheap checks a poll makes (no allocation: it runs every tick). */
	private final java.io.File stat;
	private long modified = Long.MIN_VALUE;
	private long size = -2;
	private @Nullable Contents contents;
	private boolean checked;
	/** Whether new handoffs stat and read their file on a daemon thread ({@link #statInBackground}); off in unit tests. */
	private static volatile boolean background;
	/** The watcher's latest look at the file (null until its first one), and the one {@link #poll} last applied. */
	private volatile @Nullable Seen seen;
	private @Nullable Seen applied;
	private boolean watching;

	/** What the watcher saw: the stamp, and the text when it could read it (null: missing, too large or unreadable). */
	private record Seen(long modified, long size, @Nullable String text, boolean readFailed) {
	}

	/** From the game's start: handoffs made from now on stat and read their file off the game thread. */
	public static void statInBackground() {
		background = true;
	}

	/** Tests: the switch back (it is process-wide). */
	static void statInBackground(boolean on) {
		background = on;
	}

	/** The handoff in {@code gameDir} (the profile's folder: Minecraft's {@code --gameDir}). */
	public StoreHandoff(Path gameDir) {
		this.file = gameDir.resolve(FILE);
		this.stat = file.toFile();
	}

	/**
	 * Reads the file again if it changed since the last call (the first call always reads it). True when it changed: then
	 * {@link #endpoint} and {@link #equipRevision} may say something new.
	 */
	public boolean poll() {
		if (background && !watching) {
			// The first look is made here, as before (the Store to ask is known at once); later ones come from the watcher.
			watching = true;
			boolean changed = pollNow();
			Thread watcher = new Thread(this::watch, "Flint Store handoff");
			watcher.setDaemon(true);
			watcher.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
			watcher.start();
			return changed;
		}
		if (background) {
			Seen now = seen;
			if (now == null || now == applied) {
				return false;
			}
			applied = now;
			return apply(now.modified(), now.size(), now.text(), now.readFailed());
		}
		return pollNow();
	}

	/** {@link #poll} on this thread: one stat, and a read when the file changed. */
	private boolean pollNow() {
		long m;
		long s;
		try {
			// Two stats and no allocation (the launcher rewrites it by a rename: a new time, usually a new size).
			m = stat.lastModified();
			s = m == 0 && !stat.isFile() ? -1 : stat.length();
			if (s < 0) {
				m = -1;
			}
		} catch (RuntimeException e) {
			m = -1;
			s = -1;
		}
		if (checked && m == modified && s == size) {
			return false;
		}
		String text = null;
		boolean readFailed = false;
		if (s >= 0 && s <= MAX_BYTES) {
			try {
				text = Files.readString(file, StandardCharsets.UTF_8);
			} catch (IOException | RuntimeException e) {
				readFailed = true;
			}
		}
		return apply(m, s, text, readFailed);
	}

	/** The watcher: the file's stamp every 50 ms, read whenever it changes (or the last read failed). Never on the game thread. */
	private void watch() {
		long m0 = Long.MIN_VALUE;
		long s0 = -2;
		boolean retry = false;
		for (;;) {
			try {
				long m = stat.lastModified();
				long s = m == 0 && !stat.isFile() ? -1 : stat.length();
				if (s < 0) {
					m = -1;
				}
				if (m != m0 || s != s0 || retry) {
					String text = null;
					boolean failed = false;
					if (s >= 0 && s <= MAX_BYTES) {
						try {
							text = Files.readString(file, StandardCharsets.UTF_8);
						} catch (IOException | RuntimeException e) {
							failed = true;
						}
					}
					retry = failed;
					m0 = m;
					s0 = s;
					seen = new Seen(m, s, text, failed);
				}
				Thread.sleep(50);
			} catch (InterruptedException e) {
				return;
			} catch (RuntimeException e) {
				// A stat that threw: looked at again next time.
			}
		}
	}

	/** The file as found ({@code s} -1: missing; {@code text} null when not read), applied: true when what it says changed. */
	private boolean apply(long m, long s, @Nullable String text, boolean readFailed) {
		Contents now;
		if (s < 0) {
			now = null;
		} else if (s > MAX_BYTES) {
			FlintLog.LOGGER.warn("Flint Store: {} is too large to be the launcher's handoff; using {}", FILE, StoreEndpoint.DEFAULT_BASE);
			now = null;
		} else {
			if (readFailed || text == null) {
				// Being replaced (or briefly locked): what was read before stands, and the file is read again next time.
				checked = false;
				return false;
			}
			now = parse(text);
			if (now == null) {
				FlintLog.LOGGER.warn("Flint Store: {} isn't a handoff this runtime reads (schema {}, contract v{}); using {}", FILE, SCHEMA,
					StoreEndpoint.CONTRACT_VERSION, StoreEndpoint.DEFAULT_BASE);
			}
		}
		checked = true;
		modified = m;
		size = s;
		Contents before = contents;
		contents = now;
		return !java.util.Objects.equals(before, now);
	}

	/** What {@code json} says, or null when this runtime can't use it (see the class comment). */
	static @Nullable Contents parse(String json) {
		JsonElement parsed;
		try {
			parsed = JsonParser.parseString(json);
		} catch (RuntimeException e) {
			return null;
		}
		if (!parsed.isJsonObject()) {
			return null;
		}
		JsonObject root = parsed.getAsJsonObject();
		Long schema = JsonFields.integer(root, "schema");
		Long contract = JsonFields.integer(root, "contractVersion");
		if (schema == null || schema != SCHEMA || contract == null || contract != StoreEndpoint.CONTRACT_VERSION) {
			return null;
		}
		StoreEndpoint endpoint = StoreEndpoint.parse(JsonFields.string(root, "storeBaseUrl"), "launcher " + FILE);
		if (endpoint == null) {
			return null;
		}
		if (root.has("publicCosmeticsUrl")) {
			String lookup = JsonFields.string(root, "publicCosmeticsUrl");
			if (lookup == null || !lookup.trim().toLowerCase(Locale.ROOT).equals(endpoint.publicCosmeticsUrl().toLowerCase(Locale.ROOT))) {
				return null;
			}
		}
		long revision = 0;
		if (root.has("equipRevision")) {
			Long r = JsonFields.integer(root, "equipRevision");
			if (r == null || r < 0) {
				return null;
			}
			revision = r;
		}
		return new Contents(endpoint, revision, folder(JsonFields.string(root, "assetCacheDir")), wearing(root.get("wearing")));
	}

	/** {@code wearing} as the launcher writes it, or null (absent, or anything that isn't exactly that: ignored). */
	static @Nullable Wearing wearing(@Nullable JsonElement json) {
		if (json == null || !json.isJsonObject()) {
			return null;
		}
		JsonObject w = json.getAsJsonObject();
		String uuid = JsonFields.string(w, "uuid");
		String slot = JsonFields.string(w, "slot");
		JsonElement id = w.get("cosmeticId");
		if (uuid == null || !uuid.matches("[0-9a-f]{32}") || slot == null || !SLOTS.contains(slot) || id == null
			|| !id.isJsonNull() && !(id.isJsonPrimitive() && id.getAsJsonPrimitive().isString())) {
			return null;
		}
		String cosmetic = id.isJsonNull() ? null : id.getAsString();
		if (cosmetic != null && !cosmetic.matches("[0-9A-Za-z-]{1,64}")) {
			return null;
		}
		java.util.UUID player = new java.util.UUID(Long.parseUnsignedLong(uuid.substring(0, 16), 16), Long.parseUnsignedLong(uuid.substring(16), 16));
		return new Wearing(player, slot, cosmetic);
	}

	/** What the player just equipped in the launcher (its handoff's {@code wearing}), or null. */
	public @Nullable Wearing wearing() {
		Contents c = contents;
		return c == null ? null : c.wearing();
	}

	/** {@code text} as an absolute folder, or null (absent, relative, too long or not a path here: the profile's own cache). */
	static @Nullable Path folder(@Nullable String text) {
		if (text == null || text.isBlank() || text.length() > 1024 || text.indexOf(0) >= 0) {
			return null;
		}
		try {
			Path path = Path.of(text);
			return path.isAbsolute() ? path.normalize() : null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** The launcher's shared cache of cosmetic files, or null when its handoff names none (or there is no usable handoff). */
	public @Nullable Path assetCacheDir() {
		Contents c = contents;
		return c == null ? null : c.assetCacheDir();
	}

	/** The Store to use: {@value StoreEndpoint#PROPERTY} when set, else the file's when usable, else the built-in one. */
	public StoreEndpoint endpoint() {
		StoreEndpoint property = StoreEndpoint.fromProperty();
		if (property != null) {
			return property;
		}
		Contents c = contents;
		return c != null ? c.endpoint() : StoreEndpoint.defaults();
	}

	/** The launcher's last equip revision (0 without a usable file). */
	public long equipRevision() {
		Contents c = contents;
		return c == null ? 0 : c.equipRevision();
	}

	public Path file() {
		return file;
	}
}
