package com.flintclient.client.control.feature;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Synced lyrics for the song Now Playing shows, from LRCLIB (lrclib.net, a free public lyrics library that needs no key): asked
 * once per song (its title, artist, album and length), off the game's thread, while the Lyrics module shows; the answer's timed
 * lines are kept for that song. A song LRCLIB doesn't know, or only knows as plain text, has no lines. Pure Java.
 */
public final class Lyrics {
	/** One timed line: from {@code atMs} into the song. */
	public record Line(long atMs, String text) {
	}

	private static final String API = "https://lrclib.net/api/get?";
	private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
		.followRedirects(HttpClient.Redirect.NORMAL).build();
	private static final int MAX_LINES = 2_000;
	private static final int MAX_LINE = 100;

	private static volatile String song = "";
	private static volatile List<Line> lines = List.of();
	private static volatile boolean asking;

	private Lyrics() {
	}

	/** The lines for this song (empty while unknown, being asked, or when there are none); asks LRCLIB once per song. */
	public static List<Line> lines(String title, String artist, String album, long durationMs) {
		if (title.isBlank()) {
			return List.of();
		}
		String key = title + "\n" + artist + "\n" + album + "\n" + durationMs / 1000;
		if (!key.equals(song)) {
			song = key;
			lines = List.of();
			ask(key, title, artist, album, durationMs);
		}
		return lines;
	}

	private static void ask(String key, String title, String artist, String album, long durationMs) {
		if (asking) {
			// The song changed while one was asked: the answer for the old one is dropped and this one asked after it.
			return;
		}
		StringBuilder query = new StringBuilder(API).append("track_name=").append(encode(title)).append("&artist_name=").append(encode(artist));
		if (!album.isBlank()) {
			query.append("&album_name=").append(encode(album));
		}
		if (durationMs > 0) {
			query.append("&duration=").append(durationMs / 1000);
		}
		HttpRequest request;
		try {
			request = HttpRequest.newBuilder(URI.create(query.toString())).timeout(Duration.ofSeconds(10)).header("User-Agent", "Flint Client")
				.GET().build();
		} catch (RuntimeException e) {
			return;
		}
		asking = true;
		CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, error) -> {
			asking = false;
			if (!key.equals(song)) {
				// Another song came on meanwhile: ask for it next time it is shown.
				song = "";
				return;
			}
			if (error == null && response != null && response.statusCode() == 200) {
				lines = parse(response.body());
			}
		});
	}

	private static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8);
	}

	/** The timed lines in LRCLIB's answer ({@code syncedLyrics}: "[mm:ss.xx] text" a line), in time order. */
	static List<Line> parse(String body) {
		JsonElement root;
		try {
			root = JsonParser.parseString(body);
		} catch (RuntimeException e) {
			return List.of();
		}
		if (!root.isJsonObject()) {
			return List.of();
		}
		JsonObject o = root.getAsJsonObject();
		JsonElement synced = o.get("syncedLyrics");
		if (synced == null || !synced.isJsonPrimitive()) {
			return List.of();
		}
		return lrc(synced.getAsString());
	}

	/** The lines of an LRC text; lines without a time tag are left out. */
	static List<Line> lrc(String text) {
		List<Line> out = new ArrayList<>();
		for (String raw : text.split("\n")) {
			String line = raw.strip();
			int at = 0;
			List<Long> times = new ArrayList<>();
			while (line.startsWith("[", at)) {
				int close = line.indexOf(']', at);
				if (close < 0) {
					break;
				}
				long ms = time(line.substring(at + 1, close));
				if (ms < 0) {
					break;
				}
				times.add(ms);
				at = close + 1;
			}
			if (times.isEmpty()) {
				continue;
			}
			String words = line.substring(at).strip();
			if (words.length() > MAX_LINE) {
				words = words.substring(0, MAX_LINE);
			}
			for (long ms : times) {
				out.add(new Line(ms, words));
			}
			if (out.size() >= MAX_LINES) {
				break;
			}
		}
		out.sort((a, b) -> Long.compare(a.atMs(), b.atMs()));
		return List.copyOf(out);
	}

	/** "mm:ss.xx" (or "mm:ss") in milliseconds; -1 when it isn't a time. */
	static long time(String tag) {
		int colon = tag.indexOf(':');
		if (colon <= 0) {
			return -1;
		}
		try {
			long minutes = Long.parseLong(tag.substring(0, colon));
			double seconds = Double.parseDouble(tag.substring(colon + 1));
			return minutes < 0 || seconds < 0 ? -1 : minutes * 60_000L + Math.round(seconds * 1000);
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	/** The index of the line sung at {@code positionMs} (the last one started), or -1 before the first. */
	public static int at(List<Line> lines, long positionMs) {
		int lo = 0;
		int hi = lines.size() - 1;
		int found = -1;
		while (lo <= hi) {
			int mid = (lo + hi) >>> 1;
			if (lines.get(mid).atMs() <= positionMs) {
				found = mid;
				lo = mid + 1;
			} else {
				hi = mid - 1;
			}
		}
		return found;
	}
}
