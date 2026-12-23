package com.flintclient.client.module.news;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Sorts a release's points into New, Improved and Fixed for the What's new page, for releases whose notes don't say it
 * themselves (the notes the launcher bundles are a flat list): a point that says something was fixed, no longer happens or now
 * works is Fixed; one that opens with something new or that you can now do is New; everything else is Improved. Pure, no
 * Minecraft: the same on every line.
 */
public final class NoteGroups {
	public enum Kind {
		NEW, IMPROVED, FIXED
	}

	/** The three groups, in the order the points came. */
	public record Grouped(List<String> added, List<String> improved, List<String> fixed) {
		public int size() {
			return added.size() + improved.size() + fixed.size();
		}
	}

	private static final String[] FIXED = {
		"fixed", "no longer", "now starts", "works again", "work again", "is back", "are back", "now works", "now work ", "bug"
	};
	private static final String[] NEW = {
		"you can now", "now you can", "open your", "lets you", "introducing"
	};

	private NoteGroups() {
	}

	/** Which group {@code point} belongs to. */
	public static Kind kind(String point) {
		String text = point.toLowerCase(Locale.ROOT);
		for (String word : FIXED) {
			if (text.contains(word)) {
				return Kind.FIXED;
			}
		}
		for (String word : NEW) {
			if (text.contains(word)) {
				return Kind.NEW;
			}
		}
		// "New ..." or "A new ..." at the very start (a new font further in is an improvement to an old thing).
		String[] words = text.split("\\s+", 4);
		for (int i = 0; i < Math.min(2, words.length); i++) {
			if (words[i].equals("new") || words[i].startsWith("new:")) {
				return Kind.NEW;
			}
		}
		return Kind.IMPROVED;
	}

	/** {@code points} in their three groups. */
	public static Grouped group(List<String> points) {
		List<String> added = new ArrayList<>();
		List<String> improved = new ArrayList<>();
		List<String> fixed = new ArrayList<>();
		for (String point : points) {
			switch (kind(point)) {
				case NEW -> added.add(point);
				case FIXED -> fixed.add(point);
				default -> improved.add(point);
			}
		}
		return new Grouped(List.copyOf(added), List.copyOf(improved), List.copyOf(fixed));
	}
}
