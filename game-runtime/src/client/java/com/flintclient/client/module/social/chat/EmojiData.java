package com.flintclient.client.module.social.chat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The chat's emoji: the Flint app's list (app/src/data/emoji.json: the same 1870 emoji, names, keywords, groups and order)
 * with each one's cell in the Noto Emoji atlas ({@code render/EmojiAtlas}) and its five skin-toned forms where it takes tones.
 * Made by tools/emoji_atlas/make_emoji_data.mjs into {@code assets/flintclient/emoji/emoji.tsv}; read once, the first time
 * anything asks. Platform-free (pure JDK).
 */
public final class EmojiData {
	public static final String RESOURCE = "/assets/flintclient/emoji/emoji.tsv";
	/** The picker's groups, in the app's order (lib/emoji.ts GROUPS). */
	public static final List<String> GROUPS = List.of("smileys_emotion", "people_body", "animals_nature", "food_drink", "travel_places", "activities",
		"objects", "symbols", "flags");
	/** The variation selector that asks for the colour picture: ignored when matching (Noto names its files without it). */
	static final char VS16 = '\uFE0F';
	/** The longest emoji sequence in code points (a family or a subdivision flag), with room. */
	static final int MAX_POINTS = 16;

	/**
	 * One emoji: as typed, its name ("grinning face"), more words to find it by, its group, its atlas cell (-1: none) and, when it
	 * takes skin tones, its five toned forms and their cells (light to dark).
	 */
	public record Emoji(String emoji, String name, String keywords, String group, int cell, List<String> toned, int[] tonedCells) {
		public boolean tones() {
			return !toned.isEmpty();
		}

		/** The shortcode it can be typed as: its name in lowercase with underscores (":thumbs_up:"). */
		public String shortcode() {
			return EmojiData.shortcode(name);
		}
	}

	private static volatile @Nullable EmojiData shared;

	private final List<Emoji> all;
	private final Map<String, List<Emoji>> groups;
	/** Every form (toned ones too) without VS16, to its cell. */
	private final Map<String, Integer> cells;
	/** The first code point of every key: a quick no for plain text. */
	private final Set<Integer> starts;
	private final Map<String, Emoji> byShortcode;
	private final Map<String, Emoji> byForm;

	private EmojiData(List<Emoji> all) {
		this.all = List.copyOf(all);
		Map<String, List<Emoji>> grouped = new LinkedHashMap<>();
		for (String g : GROUPS) {
			grouped.put(g, new ArrayList<>());
		}
		cells = new HashMap<>(all.size() * 4);
		starts = new HashSet<>();
		byShortcode = new HashMap<>(all.size() * 2);
		byForm = new HashMap<>(all.size() * 4);
		for (Emoji e : all) {
			grouped.computeIfAbsent(e.group(), k -> new ArrayList<>()).add(e);
			put(e.emoji(), e.cell(), e);
			for (int t = 0; t < e.toned().size(); t++) {
				put(e.toned().get(t), e.tonedCells()[t], e);
			}
			byShortcode.putIfAbsent(e.shortcode(), e);
		}
		Map<String, List<Emoji>> frozen = new LinkedHashMap<>();
		grouped.forEach((k, v) -> frozen.put(k, List.copyOf(v)));
		groups = Collections.unmodifiableMap(frozen);
	}

	private void put(String form, int cell, Emoji e) {
		String key = key(form);
		if (key.isEmpty()) {
			return;
		}
		byForm.putIfAbsent(key, e);
		if (cell >= 0) {
			cells.putIfAbsent(key, cell);
			starts.add(key.codePointAt(0));
		}
	}

	/** The game's list, read the first time it is asked for (empty if the file is missing: text then shows as typed). */
	public static EmojiData get() {
		EmojiData data = shared;
		if (data == null) {
			synchronized (EmojiData.class) {
				data = shared;
				if (data == null) {
					data = load();
					shared = data;
				}
			}
		}
		return data;
	}

	private static EmojiData load() {
		try (InputStream in = EmojiData.class.getResourceAsStream(RESOURCE)) {
			if (in == null) {
				return new EmojiData(List.of());
			}
			return parse(new InputStreamReader(in, StandardCharsets.UTF_8));
		} catch (IOException | RuntimeException e) {
			return new EmojiData(List.of());
		}
	}

	/** Reads emoji.tsv (tests give their own text). Malformed lines are skipped. */
	public static EmojiData parse(String tsv) {
		try {
			return parse(new StringReader(tsv));
		} catch (IOException e) {
			return new EmojiData(List.of());
		}
	}

	static EmojiData parse(Reader reader) throws IOException {
		List<Emoji> out = new ArrayList<>(2048);
		BufferedReader in = new BufferedReader(reader);
		String line;
		while ((line = in.readLine()) != null) {
			if (line.isEmpty() || line.startsWith("#")) {
				continue;
			}
			String[] f = line.split("\t", -1);
			if (f.length < 5 || f[1].isEmpty() || f[1].length() > 64) {
				continue;
			}
			int cell = number(f[4]);
			List<String> toned = new ArrayList<>(5);
			int[] tonedCells = new int[f.length >= 10 ? 5 : 0];
			if (f.length >= 10) {
				for (int t = 0; t < 5; t++) {
					String part = f[5 + t];
					int colon = part.lastIndexOf(':');
					if (colon <= 0) {
						toned.clear();
						tonedCells = new int[0];
						break;
					}
					toned.add(part.substring(0, colon));
					tonedCells[t] = number(part.substring(colon + 1));
				}
			}
			out.add(new Emoji(f[1], f[2], f[3], f[0], cell, List.copyOf(toned), tonedCells));
		}
		return new EmojiData(out);
	}

	private static int number(String text) {
		try {
			return Integer.parseInt(text.trim());
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	// ---------- asking ----------

	public List<Emoji> all() {
		return all;
	}

	/** The groups with emoji in them, in the app's order. */
	public List<String> groups() {
		List<String> out = new ArrayList<>(groups.size());
		groups.forEach((k, v) -> {
			if (!v.isEmpty()) {
				out.add(k);
			}
		});
		return out;
	}

	public List<Emoji> group(String slug) {
		List<Emoji> list = groups.get(slug);
		return list == null ? List.of() : list;
	}

	/** The atlas cell of an emoji as typed (with or without VS16, toned or not), or -1. */
	public int cell(String emoji) {
		Integer cell = cells.get(key(emoji));
		return cell == null ? -1 : cell;
	}

	/** The emoji a form belongs to (a toned form gives its untoned emoji), or null. */
	public @Nullable Emoji of(String form) {
		return byForm.get(key(form));
	}

	/** An emoji by its shortcode, with or without the colons (":thumbs_up:", "thumbs_up"), or null. */
	public @Nullable Emoji byName(String name) {
		String n = name.strip().toLowerCase(Locale.ROOT);
		while (n.startsWith(":")) {
			n = n.substring(1);
		}
		while (n.endsWith(":")) {
			n = n.substring(0, n.length() - 1);
		}
		return n.isEmpty() ? null : byShortcode.get(n);
	}

	/** How an emoji goes into a message with the player's tone (0 none, 1-5 light to dark): toned only when it takes tones. */
	public static String shown(Emoji e, int tone) {
		return tone >= 1 && tone <= 5 && e.tones() ? e.toned().get(tone - 1) : e.emoji();
	}

	/** Its cell as {@link #shown} shows it. */
	public static int shownCell(Emoji e, int tone) {
		return tone >= 1 && tone <= 5 && e.tones() ? e.tonedCells()[tone - 1] : e.cell();
	}

	/**
	 * The emoji whose name or keywords have every word of {@code query} (each a word's start: "thu u" finds thumbs up), best
	 * first: the name itself, a name starting with the query, then a word of the name, then a keyword; in the list's order
	 * within each. A leading ":" is ignored. As the app's searchEmoji.
	 */
	public List<Emoji> search(String query, int limit) {
		String q = query.strip().toLowerCase(Locale.ROOT).replaceAll("^:+|:+$", "");
		List<String> tokens = words(q);
		if (tokens.isEmpty() || limit <= 0) {
			return List.of();
		}
		List<List<Emoji>> tiers = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
		for (Emoji e : all) {
			String name = e.name().toLowerCase(Locale.ROOT);
			List<String> nameWords = words(name);
			List<String> keywordWords = null;
			boolean inName = true;
			boolean found = true;
			for (String token : tokens) {
				if (anyStarts(nameWords, token)) {
					continue;
				}
				if (keywordWords == null) {
					keywordWords = words(e.keywords().toLowerCase(Locale.ROOT));
				}
				if (!anyStarts(keywordWords, token)) {
					found = false;
					break;
				}
				inName = false;
			}
			if (found) {
				tiers.get(name.equals(q) ? 0 : name.startsWith(q) ? 1 : inName ? 2 : 3).add(e);
			}
		}
		List<Emoji> out = new ArrayList<>(limit);
		for (List<Emoji> tier : tiers) {
			for (Emoji e : tier) {
				if (out.size() >= limit) {
					return out;
				}
				out.add(e);
			}
		}
		return out;
	}

	private static boolean anyStarts(List<String> words, String token) {
		for (String w : words) {
			if (w.startsWith(token)) {
				return true;
			}
		}
		return false;
	}

	/** Letters and digits split on everything else (as the app's {@code /[^\p{L}\p{N}]+/u}). */
	static List<String> words(String text) {
		List<String> out = new ArrayList<>();
		int start = -1;
		for (int i = 0; i <= text.length(); ) {
			int cp = i < text.length() ? text.codePointAt(i) : -1;
			boolean word = cp >= 0 && Character.isLetterOrDigit(cp);
			if (word && start < 0) {
				start = i;
			} else if (!word && start >= 0) {
				out.add(text.substring(start, i));
				start = -1;
			}
			i += cp >= 0 ? Character.charCount(cp) : 1;
		}
		return out;
	}

	static String shortcode(String name) {
		StringBuilder out = new StringBuilder(name.length());
		for (String w : words(name.toLowerCase(Locale.ROOT))) {
			if (out.length() > 0) {
				out.append('_');
			}
			out.append(w);
		}
		return out.toString();
	}

	/** An emoji form without VS16 (how the atlas knows it). */
	static String key(String form) {
		if (form.indexOf(VS16) < 0) {
			return form;
		}
		StringBuilder out = new StringBuilder(form.length());
		for (int i = 0; i < form.length(); i++) {
			char c = form.charAt(i);
			if (c != VS16) {
				out.append(c);
			}
		}
		return out.toString();
	}

	/** Whether a key may start at code point {@code cp} (a quick no for plain letters). */
	boolean mayStart(int cp) {
		return starts.contains(cp);
	}

	/** The cell of a key (already without VS16), or null. */
	@Nullable Integer cellOfKey(String key) {
		return cells.get(key);
	}

	public int size() {
		return all.size();
	}
}
