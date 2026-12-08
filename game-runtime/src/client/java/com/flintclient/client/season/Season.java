package com.flintclient.client.season;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Flint's seasonal theme: which season it is on the player's local clock (the shared contract the Flint app follows too).
 *
 * <p>The windows are {@code MM-DDTHH:mm} local times that wrap over the year end; christmas and newyear beat winter, winter beats
 * off. The Flint app passes the effective config as {@code -Dflint.season.config=<base64url JSON>} (a missing or broken one means
 * the built-in default, {@code enabled:false} is the kill switch), {@code -Dflint.season.preview=<id>[@MM-DDTHH:mm]} shows a
 * season (and a clock that starts at that time and runs on) for QA, and {@code -Dflint.season.effects=off} (the app's
 * "Seasonal effects" setting) switches the whole season off, Flint's normal look. The season is looked at again every minute (on the minute), so
 * a session that crosses midnight follows. Platform-free (every line, 1.8.9 included).
 */
public final class Season {
	/** The seasons, in the contract's ids. */
	public enum Id {
		OFF("off"), WINTER("winter"), CHRISTMAS("christmas"), NEWYEAR("newyear");

		public final String key;

		Id(String key) {
			this.key = key;
		}

		static @Nullable Id of(String key) {
			for (Id id : values()) {
				if (id.key.equals(key)) {
					return id;
				}
			}
			return null;
		}
	}

	/** One window, its ends as {@link #stamp}s; {@code until} is exclusive. */
	public record Window(Id id, int from, int until) {
		boolean contains(int at) {
			return from <= until ? at >= from && at < until : at >= from || at < until;
		}
	}

	/** A config: the kill switch and the windows. */
	public record Config(boolean enabled, List<Window> windows) {
	}

	/** The built-in default, exactly the contract's JSON. */
	public static final String DEFAULT_JSON = "{\"v\":1,\"enabled\":true,\"windows\":["
		+ "{\"id\":\"winter\",\"from\":\"12-01T00:00\",\"until\":\"01-15T10:00\"},"
		+ "{\"id\":\"christmas\",\"from\":\"12-24T00:00\",\"until\":\"12-27T00:00\"},"
		+ "{\"id\":\"newyear\",\"from\":\"12-31T00:00\",\"until\":\"01-02T00:00\"}]}";
	public static final Config DEFAULT = parse(DEFAULT_JSON);

	private Season() {
	}

	/** A local time in the year as one ordered number (month, day, hour, minute). */
	static int stamp(int month, int day, int hour, int minute) {
		return ((month * 32 + day) * 24 + hour) * 60 + minute;
	}

	static int stamp(LocalDateTime t) {
		return stamp(t.getMonthValue(), t.getDayOfMonth(), t.getHour(), t.getMinute());
	}

	/** {@code MM-DDTHH:mm} as a {@link #stamp}, or -1 when it isn't one. */
	static int parseStamp(@Nullable String text) {
		if (text == null || text.length() != 11 || text.charAt(2) != '-' || text.charAt(5) != 'T' || text.charAt(8) != ':') {
			return -1;
		}
		try {
			int month = Integer.parseInt(text.substring(0, 2));
			int day = Integer.parseInt(text.substring(3, 5));
			int hour = Integer.parseInt(text.substring(6, 8));
			int minute = Integer.parseInt(text.substring(9, 11));
			if (month < 1 || month > 12 || day < 1 || day > 31 || hour < 0 || hour > 23 || minute < 0 || minute > 59) {
				return -1;
			}
			return stamp(month, day, hour, minute);
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	/** The config in {@code json}, or null when it isn't one (no windows read, or not the contract's shape). */
	public static @Nullable Config parse(@Nullable String json) {
		if (json == null) {
			return null;
		}
		try {
			JsonElement root = JsonParser.parseString(json);
			if (!root.isJsonObject()) {
				return null;
			}
			JsonObject o = root.getAsJsonObject();
			boolean enabled = !o.has("enabled") || o.get("enabled").getAsBoolean();
			List<Window> windows = new ArrayList<>();
			JsonElement list = o.get("windows");
			if (list != null && list.isJsonArray()) {
				for (JsonElement e : (JsonArray) list) {
					if (!e.isJsonObject()) {
						continue;
					}
					JsonObject w = e.getAsJsonObject();
					Id id = w.has("id") ? Id.of(w.get("id").getAsString()) : null;
					int from = w.has("from") ? parseStamp(w.get("from").getAsString()) : -1;
					int until = w.has("until") ? parseStamp(w.get("until").getAsString()) : -1;
					if (id != null && id != Id.OFF && from >= 0 && until >= 0 && from != until) {
						windows.add(new Window(id, from, until));
					}
				}
			}
			if (enabled && windows.isEmpty()) {
				return null;
			}
			return new Config(enabled, List.copyOf(windows));
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** The config passed as base64url JSON ({@code flint.season.config}); the built-in default when missing or invalid. */
	public static Config fromArg(@Nullable String base64url) {
		if (base64url == null || base64url.isBlank()) {
			return DEFAULT;
		}
		try {
			String json = new String(Base64.getUrlDecoder().decode(base64url.trim().replace("=", "")), StandardCharsets.UTF_8);
			Config config = parse(json);
			return config == null ? DEFAULT : config;
		} catch (IllegalArgumentException e) {
			return DEFAULT;
		}
	}

	/** The season at local time {@code now}: christmas or newyear over winter, winter over off; off when the config is disabled. */
	public static Id evaluate(Config config, LocalDateTime now) {
		if (!config.enabled()) {
			return Id.OFF;
		}
		int at = stamp(now);
		Id best = Id.OFF;
		for (Window w : config.windows()) {
			if (w.contains(at) && rank(w.id()) > rank(best)) {
				best = w.id();
			}
		}
		return best;
	}

	private static int rank(Id id) {
		return switch (id) {
			case OFF -> 0;
			case WINTER -> 1;
			case CHRISTMAS, NEWYEAR -> 2;
		};
	}

	/** A QA preview, {@code <id>[@MM-DDTHH:mm]}: the season shown and the local time its clock starts at (null: the real clock). */
	public record Preview(Id id, @Nullable LocalDateTime start) {
	}

	/** The preview in {@code text} (the year is {@code year}), or null when there is none or it isn't one. */
	public static @Nullable Preview parsePreview(@Nullable String text, int year) {
		if (text == null || text.isBlank()) {
			return null;
		}
		String t = text.trim();
		int at = t.indexOf('@');
		Id id = Id.of(at < 0 ? t : t.substring(0, at));
		if (id == null) {
			return null;
		}
		if (at < 0) {
			return new Preview(id, null);
		}
		String when = t.substring(at + 1);
		if (parseStamp(when) < 0) {
			return null;
		}
		try {
			LocalDateTime start = LocalDateTime.of(year, Integer.parseInt(when.substring(0, 2)), Integer.parseInt(when.substring(3, 5)),
				Integer.parseInt(when.substring(6, 8)), Integer.parseInt(when.substring(9, 11)));
			return new Preview(id, start);
		} catch (java.time.DateTimeException e) {
			return null;
		}
	}

	/**
	 * The title screen's line for {@code id} at {@code now} (empty: none): Christmas Eve, Merry Christmas, the countdown to
	 * local midnight on Dec 31 ("2027 in 3:04:05", the last minute in seconds), Happy New Year on Jan 1.
	 */
	public static String greeting(Id id, LocalDateTime now) {
		int month = now.getMonthValue();
		int day = now.getDayOfMonth();
		if (id == Id.OFF) {
			return "";
		}
		if (id == Id.CHRISTMAS && month == 12 && (day == 24 || day == 25)) {
			return day == 24 ? "Christmas Eve" : "Merry Christmas";
		}
		if (id != Id.NEWYEAR) {
			return WINTER_LINE;
		}
		if (month == 12 && day == 31) {
			int left = 86400 - now.toLocalTime().toSecondOfDay();
			int hours = left / 3600;
			int minutes = left / 60 % 60;
			int seconds = left % 60;
			String year = String.valueOf(now.getYear() + 1);
			if (hours == 0 && minutes == 0) {
				return year + " in " + seconds;
			}
			return year + " in " + (hours > 0 ? hours + ":" + two(minutes) : String.valueOf(minutes)) + ":" + two(seconds);
		}
		if (month == 1 && day == 1) {
			return "Happy New Year " + now.getYear();
		}
		return "Winter Event";
	}

	/** The line the rest of the season shows. */
	static final String WINTER_LINE = "Winter Event";

	private static String two(int n) {
		return n < 10 ? "0" + n : String.valueOf(n);
	}

	// ---------- the running season ----------

	/** The season for this session's clock, looked at again at each new minute. */
	public static final class State {
		private final Config config;
		private final @Nullable Preview preview;
		private final boolean effects;
		private final Supplier<LocalDateTime> wall;
		private final LongSupplier nanos;
		private final long startNanos;
		private final @Nullable LocalDateTime previewStart;
		private Id current = Id.OFF;
		/** The minute {@link #current} was worked out for (a {@link #stamp} with the year), -1 before the first. */
		private long evaluatedMinute = -1;
		private int evaluations;
		/** The monotonic time the next minute starts at, when the season is looked at again. */
		private long recheckAt;

		public State(Config config, @Nullable Preview preview, boolean effects, Supplier<LocalDateTime> wall, LongSupplier nanos) {
			this.config = config;
			this.preview = preview;
			this.effects = effects;
			this.wall = wall;
			this.nanos = nanos;
			this.startNanos = nanos.getAsLong();
			this.previewStart = preview == null ? null : preview.start();
		}

		/** The local time now: the real clock, or the preview's, which started at its time and runs on. */
		public LocalDateTime now() {
			if (previewStart != null) {
				return previewStart.plusNanos(nanos.getAsLong() - startNanos);
			}
			return wall.get();
		}

		/** The season now (looked at again once the minute changes). */
		public Id current() {
			// Every frame asks: until the next minute starts nothing is read but the monotonic clock (no allocation).
			long n = nanos.getAsLong();
			if (evaluatedMinute >= 0 && n - recheckAt < 0) {
				return current;
			}
			LocalDateTime now = now();
			recheckAt = n + (60L - now.getSecond()) * 1_000_000_000L - now.getNano();
			long minute = (long) now.getYear() * 1_000_000_000L + stamp(now);
			if (minute != evaluatedMinute) {
				evaluatedMinute = minute;
				evaluations++;
				current = evaluateAt(now);
			}
			return current;
		}

		private Id evaluateAt(LocalDateTime now) {
			// The app's "Seasonal effects" switch off means Flint's normal look everywhere: no Village, no menus, no music.
			if (!effects) {
				return Id.OFF;
			}
			if (preview != null) {
				// A preview with a time is the season its clock is in, the named one at least (a QA preview always shows).
				Id byClock = evaluate(config.enabled() ? config : DEFAULT, now);
				if (preview.start() != null && byClock != Id.OFF && (preview.id() == Id.WINTER || byClock == preview.id())) {
					return byClock;
				}
				return preview.id();
			}
			return evaluate(config, now);
		}

		/** Whether snow, lights and fireworks are drawn (the app's "Seasonal effects" setting). */
		public boolean effects() {
			return effects;
		}

		int evaluations() {
			return evaluations;
		}
	}

	private static volatile @Nullable State state;

	/** This session's season (from the JVM arguments the Flint app passed, read once). */
	public static State state() {
		State s = state;
		if (s == null) {
			synchronized (Season.class) {
				s = state;
				if (s == null) {
					Config config = fromArg(System.getProperty("flint.season.config"));
					Preview preview = parsePreview(System.getProperty("flint.season.preview"), LocalDateTime.now().getYear());
					boolean effects = !"off".equalsIgnoreCase(String.valueOf(System.getProperty("flint.season.effects")).trim());
					s = new State(config, preview, effects, LocalDateTime::now, System::nanoTime);
					state = s;
					com.flintclient.client.FlintLog.LOGGER.info("Flint season: {} now ({}{}{})", s.current().key,
						config == DEFAULT ? "built-in windows" : config.enabled() ? "the app's windows" : "switched off by the app",
						preview == null ? "" : ", preview " + preview.id().key + (preview.start() == null ? "" : " from " + preview.start()),
						effects ? "" : ", seasonal effects off");
				}
			}
		}
		return s;
	}

	/** The season now. Off means Flint's normal look, exactly as before. */
	public static Id current() {
		return state().current();
	}

	/** Whether any season is on now. */
	public static boolean on() {
		return state().current() != Id.OFF;
	}
}
