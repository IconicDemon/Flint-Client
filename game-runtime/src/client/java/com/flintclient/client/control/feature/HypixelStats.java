package com.flintclient.client.control.feature;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/**
 * The Hypixel module's Player stats: each player's network level, BedWars stars, SkyWars level and Duels division, read from
 * Hypixel's public API with the player's own key (api.hypixel.net only, the key in the request header, never logged). Looked up
 * only while on Hypixel with the stats on and a key given: one request at a time, at most one every 1.2 s (Hypixel allows a
 * personal key 300 per 5 minutes), each player kept 10 minutes (one with no stats too); a rejected key stops lookups until it
 * changes, and a rate limit pauses them for a minute. Callers ask from the render thread and get what is known now. Pure Java.
 */
public final class HypixelStats {
	/** One player's stats; a missing one is -1 (or null). */
	public record Stats(int networkLevel, int bedwarsStars, int skywarsLevel, @Nullable String duelsDivision) {
	}

	private static final String API = "https://api.hypixel.net/v2/player?uuid=";
	private static final long KEEP_MS = 10 * 60_000L;
	private static final long GAP_MS = 1_200L;
	private static final long LIMITED_MS = 60_000L;
	private static final int MAX_CACHED = 600;
	private static final int MAX_QUEUED = 200;
	private static final Stats NONE = new Stats(-1, -1, -1, null);
	private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
		.followRedirects(HttpClient.Redirect.NEVER).build();
	/** The Duels titles, best first, as the API names them ({@code all_modes_<name>_title_prestige}). */
	private static final String[] DIVISIONS = {"ascended", "divine", "celestial", "godlike", "grandmaster", "legend", "master", "diamond",
		"gold", "iron", "rookie"};
	private static final String[] ROMAN = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};

	private record Entry(Stats stats, long at) {
	}

	private static final Map<UUID, Entry> CACHE = new ConcurrentHashMap<>();
	private static final ArrayDeque<UUID> QUEUE = new ArrayDeque<>();
	private static @Nullable String key;
	private static @Nullable String rejectedKey;
	private static boolean busy;
	private static long nextAt;

	private HypixelStats() {
	}

	/**
	 * {@code player}'s stats as known now, asking Hypixel when they aren't (with {@code apiKey}); null while unknown. Cheap: a map
	 * read, and a queue add the first time a player is asked for.
	 */
	public static @Nullable Stats get(UUID player, String apiKey) {
		String trimmed = apiKey.trim();
		if (!validKey(trimmed)) {
			return null;
		}
		long now = System.currentTimeMillis();
		Entry entry = CACHE.get(player);
		if (entry != null && now - entry.at() < KEEP_MS) {
			return entry.stats() == NONE ? null : entry.stats();
		}
		synchronized (QUEUE) {
			key = trimmed;
			if (!trimmed.equals(rejectedKey) && QUEUE.size() < MAX_QUEUED && !QUEUE.contains(player)) {
				QUEUE.add(player);
			}
			pump(now);
		}
		return entry == null || entry.stats() == NONE ? null : entry.stats();
	}

	/** A personal key's shape (a UUID); anything else is never sent. */
	static boolean validKey(String key) {
		return key.length() == 36 && key.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
	}

	/** Starts the next lookup when none is running and the gap has passed. Holds QUEUE's lock. */
	private static void pump(long now) {
		if (busy || QUEUE.isEmpty() || now < nextAt || key == null) {
			return;
		}
		UUID player = QUEUE.poll();
		String asked = key;
		busy = true;
		nextAt = now + GAP_MS;
		HttpRequest request;
		try {
			request = HttpRequest.newBuilder(URI.create(API + player)).timeout(Duration.ofSeconds(10)).header("API-Key", asked)
				.header("User-Agent", "Flint").GET().build();
		} catch (RuntimeException e) {
			busy = false;
			return;
		}
		CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, error) -> {
			synchronized (QUEUE) {
				busy = false;
				if (error != null || response == null) {
					return;
				}
				int status = response.statusCode();
				if (status == 403) {
					rejectedKey = asked;
					QUEUE.clear();
					return;
				}
				if (status == 429) {
					nextAt = System.currentTimeMillis() + LIMITED_MS;
					QUEUE.addFirst(player);
					return;
				}
				if (status == 200) {
					Stats stats = parse(response.body());
					if (CACHE.size() >= MAX_CACHED) {
						CACHE.clear();
					}
					CACHE.put(player, new Entry(stats == null ? NONE : stats, System.currentTimeMillis()));
				}
			}
		});
	}

	/** The stats in an answer of {@code /v2/player}, or null when it has no player. */
	static @Nullable Stats parse(String body) {
		JsonElement root;
		try {
			root = JsonParser.parseString(body);
		} catch (RuntimeException e) {
			return null;
		}
		if (!root.isJsonObject()) {
			return null;
		}
		JsonElement playerElement = root.getAsJsonObject().get("player");
		if (playerElement == null || !playerElement.isJsonObject()) {
			return null;
		}
		JsonObject player = playerElement.getAsJsonObject();
		int level = (int) Math.floor(networkLevel(number(player, "networkExp")));
		JsonObject achievements = object(player, "achievements");
		int bedwars = achievements == null ? -1 : (int) number(achievements, "bedwars_level");
		JsonObject stats = object(player, "stats");
		JsonObject skywars = stats == null ? null : object(stats, "SkyWars");
		int skywarsLevel = skywars == null ? -1 : digits(text(skywars, "levelFormatted"));
		JsonObject duels = stats == null ? null : object(stats, "Duels");
		return new Stats(level, bedwars, skywarsLevel, duels == null ? null : division(duels));
	}

	/** Hypixel's network level for {@code exp} experience (level 1 at 0, each level 2,500 more than the one before). */
	static double networkLevel(double exp) {
		if (exp <= 0) {
			return 1;
		}
		return 1 + -3.5 + Math.sqrt(12.25 + 0.0008 * exp);
	}

	/** The best Duels title across all modes ("Gold III"), or null with none. */
	static @Nullable String division(JsonObject duels) {
		for (String name : DIVISIONS) {
			int prestige = (int) number(duels, "all_modes_" + name + "_title_prestige");
			if (prestige > 0) {
				String title = Character.toUpperCase(name.charAt(0)) + name.substring(1);
				return prestige < ROMAN.length ? title + " " + ROMAN[prestige] : title + " " + prestige;
			}
		}
		return null;
	}

	/** {@code stats} as the short line before a name, with the parts asked for ("Lv 152 · 31✫"), or "" for nothing to show. */
	public static String line(Stats stats, boolean level, boolean bedwars, boolean skywars, boolean duels) {
		StringBuilder out = new StringBuilder();
		if (level && stats.networkLevel() > 0) {
			out.append("Lv ").append(stats.networkLevel());
		}
		if (bedwars && stats.bedwarsStars() >= 0) {
			append(out, stats.bedwarsStars() + "✫");
		}
		if (skywars && stats.skywarsLevel() >= 0) {
			append(out, "SW " + stats.skywarsLevel());
		}
		if (duels && stats.duelsDivision() != null) {
			append(out, stats.duelsDivision());
		}
		return out.toString();
	}

	private static void append(StringBuilder out, String part) {
		if (out.length() > 0) {
			out.append(" · ");
		}
		out.append(part);
	}

	private static double number(JsonObject o, String name) {
		JsonElement e = o.get(name);
		try {
			return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : -1;
		} catch (RuntimeException ex) {
			return -1;
		}
	}

	private static @Nullable JsonObject object(JsonObject o, String name) {
		JsonElement e = o.get(name);
		return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
	}

	private static @Nullable String text(JsonObject o, String name) {
		JsonElement e = o.get(name);
		return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
	}

	/** The number in a formatted level ("§b12⋆" → 12), skipping formatting codes; -1 for none. */
	static int digits(@Nullable String formatted) {
		if (formatted == null) {
			return -1;
		}
		int n = 0;
		boolean any = false;
		for (int i = 0; i < formatted.length() && n < 100_000; i++) {
			char c = formatted.charAt(i);
			if (c == '§') {
				i++;
			} else if (c >= '0' && c <= '9') {
				n = n * 10 + (c - '0');
				any = true;
			} else if (any) {
				break;
			}
		}
		return any ? n : -1;
	}
}
