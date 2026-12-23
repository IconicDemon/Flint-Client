package com.flintclient.client.control.rshift;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * How well a mod answers the Mods page's search, so the best answer comes first and a slip of the keyboard still finds it.
 * Every typed word has to be found; the card ranks by its weakest word:
 * <ol start="0">
 * <li>the whole name ("fps" for FPS),
 * <li>the start of the name ("key" for Keystrokes),
 * <li>the start of a word of the name ("status" for Armor Status),
 * <li>inside the name,
 * <li>in the description or a setting's label,
 * <li>one letter off (two for long words) from a word of the name or of its settings ("keystokes", "corsshair"); words of
 * three letters or fewer are never guessed.
 * </ol>
 * Pure and allocation-light: a card's words are made once, a search only compares. Render thread.
 */
final class SearchMatch {
	/** No match at all. */
	static final int NONE = Integer.MAX_VALUE;
	static final int WHOLE_NAME = 0;
	static final int NAME_START = 1;
	static final int NAME_WORD = 2;
	static final int IN_NAME = 3;
	static final int ELSEWHERE = 4;
	static final int TYPO = 5;

	private final String name;
	private final String[] nameWords;
	private final String rest;
	private final String[] restWords;

	/** {@code name}: the mod's name; {@code rest}: its description and its settings' words. */
	SearchMatch(String name, String rest) {
		this.name = name.toLowerCase(Locale.ROOT).trim();
		this.nameWords = words(this.name);
		this.rest = bothSpellings(rest.toLowerCase(Locale.ROOT));
		this.restWords = words(this.rest);
	}

	/** The shown text is in US spelling ("color"); "colour" still finds it. */
	private static String bothSpellings(String text) {
		if (!text.contains("color")) {
			return text;
		}
		return text + " colour colours coloured";
	}

	/** The typed text as lower-case words (none for blank). */
	static String[] query(String text) {
		return text.isBlank() ? new String[0] : text.toLowerCase(Locale.ROOT).trim().split("\\s+");
	}

	/** The rank for these words (from {@link #query}); {@link #NONE} when a word isn't found. Rank 0 for no words. */
	int rank(String[] words) {
		int worst = WHOLE_NAME;
		for (String word : words) {
			int r = rankWord(word, words.length == 1);
			if (r == NONE) {
				return NONE;
			}
			worst = Math.max(worst, r);
		}
		return worst;
	}

	private int rankWord(String word, boolean only) {
		if (only && name.equals(word)) {
			return WHOLE_NAME;
		}
		if (name.startsWith(word)) {
			return NAME_START;
		}
		for (String w : nameWords) {
			if (w.startsWith(word)) {
				return NAME_WORD;
			}
		}
		if (name.contains(word)) {
			return IN_NAME;
		}
		if (rest.contains(word)) {
			return ELSEWHERE;
		}
		int allowed = allowedSlips(word.length());
		if (allowed == 0) {
			return NONE;
		}
		for (String w : nameWords) {
			if (near(word, w, allowed)) {
				return TYPO;
			}
		}
		for (String w : restWords) {
			if (near(word, w, allowed)) {
				return TYPO;
			}
		}
		return NONE;
	}

	/** Letters a word of this length may be off by: none up to 3, one up to 7, two after. */
	static int allowedSlips(int length) {
		return length <= 3 ? 0 : length <= 7 ? 1 : 2;
	}

	/**
	 * Whether {@code typed} is within {@code max} edits (a letter added, dropped, changed, or two side by side swapped) of
	 * {@code word} or of its start as long as {@code typed} (a slip in a word still being typed).
	 */
	static boolean near(String typed, String word, int max) {
		if (Math.abs(word.length() - typed.length()) <= max && distance(typed, word, max) <= max) {
			return true;
		}
		return word.length() > typed.length() + max && distance(typed, word.substring(0, typed.length()), max) <= max;
	}

	/** Edit distance with swaps (optimal string alignment), giving up past {@code max}: returns max + 1 then. */
	static int distance(String a, String b, int max) {
		int n = a.length();
		int m = b.length();
		if (Math.abs(n - m) > max) {
			return max + 1;
		}
		int[] before = new int[m + 1];
		int[] prev = new int[m + 1];
		int[] cur = new int[m + 1];
		for (int j = 0; j <= m; j++) {
			prev[j] = j;
		}
		for (int i = 1; i <= n; i++) {
			cur[0] = i;
			int rowBest = cur[0];
			for (int j = 1; j <= m; j++) {
				int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
				int v = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost);
				if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
					v = Math.min(v, before[j - 2] + 1);
				}
				cur[j] = v;
				rowBest = Math.min(rowBest, v);
			}
			if (rowBest > max) {
				return max + 1;
			}
			int[] t = before;
			before = prev;
			prev = cur;
			cur = t;
		}
		return Math.min(prev[m], max + 1);
	}

	/** The distinct words of a text (letters and digits), at least 3 long for the guessing to use. */
	private static String[] words(String text) {
		Set<String> out = new LinkedHashSet<>();
		for (String w : text.split("[^\\p{L}\\p{N}]+")) {
			if (w.length() >= 3) {
				out.add(w);
			}
		}
		List<String> list = new ArrayList<>(out);
		return list.toArray(new String[0]);
	}
}
