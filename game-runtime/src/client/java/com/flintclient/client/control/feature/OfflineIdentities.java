package com.flintclient.client.control.feature;

import com.flintclient.client.control.store.PresenceClient;
import com.flintclient.client.control.store.ProfileShareClient;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * Who a player on an offline-mode ("cracked") server is, for Flint cosmetics. Such a server gives every player, you too, a
 * name-based UUID ({@code UUID.nameUUIDFromBytes("OfflinePlayer:" + name)}, version 3) instead of their Mojang account's, so
 * the Store (which knows Mojang accounts) can't be asked about them as they are.
 *
 * <ul>
 * <li><b>You</b>: your player in the world is the account this game plays as (proven when the game started): your cosmetics
 * are looked up under the account and drawn on your player, whatever UUID the server gave it.</li>
 * <li><b>Other players</b>: names aren't authenticated on such a server, so a name alone never gets anyone's cosmetics. A
 * player is taken to be the Mojang account of that name only when all of these hold: the server is offline-mode (it gave
 * <em>you</em> a name-based UUID, so an online-mode server's NPCs never count); their UUID is exactly the one an offline-mode
 * server makes from their name; Mojang knows an account of that name; and that account is on Flint right now, proven with
 * Mojang (Flint presence, {@link PresenceClient#lookup}: only a Flint game signed in as that account can be). Anyone else
 * keeps the skin the server gave them.</li>
 * </ul>
 *
 * <p>Requests: names to Mojang's bulk lookup ({@link #BYNAME}, {@link #MAX_NAMES} a request, one at a time, at most one a
 * {@link #MIN_INTERVAL_NANOS}), each answer kept {@link #NAME_NANOS} (an unknown name {@link #UNKNOWN_NANOS}); the accounts
 * found, to Flint presence every {@link #PRESENCE_NANOS} (sooner, at most every {@link #PRESENCE_MIN_NANOS}, when a new one
 * is found). Only the {@link #MAX_PLAYERS} nearest offline players are looked up. Game thread; requests run elsewhere and are
 * picked up on the next {@link #tick}. Pure Java.
 */
public final class OfflineIdentities {
	static final URI BYNAME = URI.create("https://api.minecraftservices.com/minecraft/profile/lookup/bulk/byname");
	static final int MAX_NAMES = 10;
	static final int MAX_PLAYERS = 60;
	static final long MIN_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(1);
	static final long NAME_NANOS = TimeUnit.HOURS.toNanos(1);
	static final long UNKNOWN_NANOS = TimeUnit.MINUTES.toNanos(30);
	static final long RETRY_NANOS = TimeUnit.SECONDS.toNanos(30);
	static final long PRESENCE_NANOS = TimeUnit.SECONDS.toNanos(30);
	static final long PRESENCE_MIN_NANOS = TimeUnit.SECONDS.toNanos(3);
	/** A presence answer older than this proves nothing any more. */
	static final long PRESENCE_STALE_NANOS = TimeUnit.MINUTES.toNanos(3);
	private static final long NEVER = Long.MIN_VALUE / 4;

	/** The UUID an offline-mode server gives {@code name}. */
	public static UUID offlineId(String name) {
		return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
	}

	/** Whether {@code id} is exactly what an offline-mode server makes of {@code name}. */
	public static boolean isOfflineId(@Nullable UUID id, @Nullable String name) {
		return id != null && name != null && id.version() == 3 && id.equals(offlineId(name));
	}

	/** A name's Mojang account (null: Mojang knows none), and until when that holds. */
	private record Named(@Nullable UUID account, long until) {
	}

	private final Function<List<String>, CompletableFuture<ProfileShareClient.Reply>> byName;
	private final Function<List<UUID>, CompletableFuture<PresenceClient.Found>> presence;
	// ---------- game thread ----------
	/** By lowercased name. */
	private final Map<String, Named> names = new HashMap<>();
	private final Set<String> wanted = new LinkedHashSet<>();
	private final Set<UUID> accounts = new LinkedHashSet<>();
	private Set<UUID> onFlint = Set.of();
	private long onFlintAt = NEVER;
	private boolean nameInFlight;
	private boolean presenceInFlight;
	private long nextName = NEVER;
	private long nextPresence = NEVER;
	private long lastPresence = NEVER;
	private boolean newAccount;
	private boolean offlineServer;
	private @Nullable UUID account;
	private @Nullable UUID you;
	private int session;
	// ---------- answers, from the request threads ----------
	private volatile @Nullable NameAnswer nameAnswer;
	private volatile @Nullable PresenceAnswer presenceAnswer;

	private record NameAnswer(List<String> asked, ProfileShareClient.@Nullable Reply reply) {
	}

	private record PresenceAnswer(int session, PresenceClient.Found found) {
	}

	public OfflineIdentities(Function<List<String>, CompletableFuture<ProfileShareClient.Reply>> byName,
		Function<List<UUID>, CompletableFuture<PresenceClient.Found>> presence) {
		this.byName = byName;
		this.presence = presence;
	}

	/** Mojang's bulk name lookup over {@code transport}, and Flint presence through {@code client}. */
	public static OfflineIdentities of(ProfileShareClient.Transport transport, PresenceClient client) {
		return new OfflineIdentities(list -> {
			JsonArray body = new JsonArray();
			list.forEach(body::add);
			Map<String, String> headers = new LinkedHashMap<>();
			headers.put("Content-Type", "application/json");
			headers.put("Accept", "application/json");
			return transport.post(BYNAME, headers, body.toString());
		}, client::lookup);
	}

	private static volatile @Nullable OfflineIdentities shared;

	/** The game's own (made on first use). */
	public static OfflineIdentities get() {
		OfflineIdentities o = shared;
		if (o == null) {
			o = of(ProfileShareClient.http(), PresenceClient.get());
			shared = o;
		}
		return o;
	}

	/**
	 * Starts a gathering of the players around (and picks up the answers that came in): {@code account} the account this game plays as (null: none), {@code you} your
	 * player in the world (null: none) and {@code yourName}. The server counts as offline-mode when it gave you the
	 * name-based UUID of your name rather than your account's.
	 */
	public void begin(long now, @Nullable UUID account, @Nullable UUID you, @Nullable String yourName) {
		take(now);
		boolean offline = you != null && account != null && !you.equals(account) && isOfflineId(you, yourName);
		if (offline != offlineServer || !java.util.Objects.equals(you, this.you)) {
			// Another server (or none): who was on Flint there proves nothing here.
			session++;
			onFlint = Set.of();
			onFlintAt = NEVER;
			accounts.clear();
		}
		offlineServer = offline;
		this.account = account;
		this.you = you;
		wanted.clear();
	}

	/** Whether this server is offline-mode (it gave you a name-based UUID). */
	public boolean offlineServer() {
		return offlineServer;
	}

	/**
	 * The account to show {@code worldId}'s cosmetics for: yours for your own player (when the server gave it another UUID);
	 * for another player, the Mojang account of their name once proven on Flint (see the class); else null (keep
	 * {@code worldId}). Players are given nearest first; only the first {@link #MAX_PLAYERS} offline players are looked up.
	 */
	public @Nullable UUID account(@Nullable UUID worldId, @Nullable String name, long now) {
		if (worldId == null) {
			return null;
		}
		if (worldId.equals(you)) {
			return account != null && !account.equals(worldId) ? account : null;
		}
		if (!offlineServer || !isOfflineId(worldId, name)) {
			return null;
		}
		String key = name.toLowerCase(Locale.ROOT);
		Named named = names.get(key);
		if (named == null || now - named.until() >= 0) {
			if (wanted.size() < MAX_PLAYERS) {
				wanted.add(key);
			}
			if (named == null) {
				return null;
			}
		}
		UUID mojang = named.account();
		if (mojang == null || mojang.equals(account)) {
			// Mojang knows nobody of that name, or it is your own account's name on someone else: never yours.
			return null;
		}
		if (accounts.add(mojang)) {
			newAccount = true;
		}
		boolean fresh = now - onFlintAt < PRESENCE_STALE_NANOS;
		return fresh && onFlint.contains(mojang) ? mojang : null;
	}

	/** After a gathering: sends what is due (a name lookup, a presence lookup) and picks up answers. */
	public void tick(long now) {
		take(now);
		if (!offlineServer) {
			return;
		}
		if (!nameInFlight && now - nextName >= 0 && !wanted.isEmpty()) {
			List<String> ask = new ArrayList<>(MAX_NAMES);
			for (String n : wanted) {
				Named named = names.get(n);
				if (named == null || now - named.until() >= 0) {
					ask.add(n);
					if (ask.size() == MAX_NAMES) {
						break;
					}
				}
			}
			if (!ask.isEmpty()) {
				nameInFlight = true;
				nextName = now + MIN_INTERVAL_NANOS;
				byName.apply(ask).handle((reply, error) -> {
					nameAnswer = new NameAnswer(ask, error == null ? reply : null);
					return null;
				});
			}
		}
		boolean due = now - nextPresence >= 0 || newAccount && now - lastPresence >= PRESENCE_MIN_NANOS;
		if (!presenceInFlight && due && !accounts.isEmpty()) {
			presenceInFlight = true;
			newAccount = false;
			lastPresence = now;
			nextPresence = now + PRESENCE_NANOS;
			int asking = session;
			List<UUID> ask = new ArrayList<>(accounts);
			if (ask.size() > PresenceClient.MAX_LOOKUP) {
				ask = ask.subList(0, PresenceClient.MAX_LOOKUP);
			}
			presence.apply(ask).handle((found, error) -> {
				presenceAnswer = new PresenceAnswer(asking, error == null && found != null ? found : new PresenceClient.Found(PresenceClient.Status.FAILED, Map.of()));
				return null;
			});
		}
	}

	private void take(long now) {
		NameAnswer n = nameAnswer;
		if (n != null) {
			nameAnswer = null;
			nameInFlight = false;
			Map<String, UUID> found = readByName(n.reply());
			if (found == null) {
				// Mojang busy or unreachable: asked again later, what was known stays.
				nextName = now + RETRY_NANOS;
			} else {
				for (String asked : n.asked()) {
					UUID id = found.get(asked);
					names.put(asked, new Named(id, now + (id == null ? UNKNOWN_NANOS : NAME_NANOS)));
				}
				if (names.size() > 4096) {
					names.values().removeIf(v -> now - v.until() >= 0);
				}
			}
		}
		PresenceAnswer p = presenceAnswer;
		if (p != null) {
			presenceAnswer = null;
			presenceInFlight = false;
			if (p.session() == session && p.found().status() == PresenceClient.Status.OK) {
				onFlint = new HashSet<>(p.found().players().keySet());
				onFlintAt = now;
			}
			// A failed lookup keeps the last answer until it is stale.
		}
	}

	/** Mojang's {@code [{"id": "<32 hex>", "name": …}, …]} by lowercased name; null for anything but a 200 array. */
	static @Nullable Map<String, UUID> readByName(ProfileShareClient.@Nullable Reply reply) {
		if (reply == null || reply.status() != 200 || reply.body().length() > ProfileShareClient.MAX_ANSWER_BYTES) {
			return null;
		}
		try {
			JsonElement parsed = JsonParser.parseString(reply.body());
			if (!parsed.isJsonArray()) {
				return null;
			}
			Map<String, UUID> out = new HashMap<>();
			for (JsonElement e : parsed.getAsJsonArray()) {
				if (!e.isJsonObject()) {
					continue;
				}
				JsonObject o = e.getAsJsonObject();
				JsonElement id = o.get("id");
				JsonElement name = o.get("name");
				if (id == null || name == null || !id.isJsonPrimitive() || !name.isJsonPrimitive()) {
					continue;
				}
				String hex = id.getAsString();
				String n = name.getAsString();
				if (!hex.matches("[0-9a-fA-F]{32}") || !n.matches("[A-Za-z0-9_]{1,16}")) {
					continue;
				}
				UUID uuid = new UUID(Long.parseUnsignedLong(hex.substring(0, 16), 16), Long.parseUnsignedLong(hex.substring(16), 16));
				if (uuid.version() == 4) {
					out.put(n.toLowerCase(Locale.ROOT), uuid);
				}
			}
			return out;
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** One line for the dev tour. */
	public String describe() {
		return "Offline ids: " + (offlineServer ? "offline-mode server" : "online-mode or none") + ", " + names.size() + " names, "
			+ accounts.size() + " accounts, " + onFlint.size() + " on Flint";
	}
}
