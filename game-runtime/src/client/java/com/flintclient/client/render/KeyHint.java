package com.flintclient.client.render;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * A key's name as Flint's toasts write it: in full and in words, never a code or a squeezed keycap ("Right Shift", never
 * "RShift" or "RIGHT_SHIFT"; owner, 12-20). The menu hint and a friend request's line ({@link NoticeCard}) say "Press Right Shift
 * to …" with the key the player actually bound. Platform-free.
 */
public final class KeyHint {
	/** The longest key name written out (a longer one is cut short). */
	static final int MAX_KEY = 24;

	private KeyHint() {
	}

	/**
	 * {@code name} as words: underscores to spaces, each word capitalised ("RIGHT_SHIFT" and "right shift" → "Right Shift", "m"
	 * → "M"), Minecraft's own names left as they are ("Left Control", "Keypad 5"); "" for no key (null, blank, "Not bound").
	 */
	public static String fullName(@Nullable String name) {
		String n = name == null ? "" : name.replace('_', ' ').strip();
		if (n.isEmpty() || n.equalsIgnoreCase("not bound") || n.equalsIgnoreCase("none")) {
			return "";
		}
		StringBuilder out = new StringBuilder(n.length());
		for (String word : n.split("\\s+")) {
			if (out.length() > 0) {
				out.append(' ');
			}
			boolean shouting = word.equals(word.toUpperCase(Locale.ROOT)) && word.length() > 3;
			String w = shouting ? word.toLowerCase(Locale.ROOT) : word;
			out.append(Character.toUpperCase(w.charAt(0))).append(w, 1, w.length());
		}
		String full = out.toString();
		return full.length() > MAX_KEY ? full.substring(0, MAX_KEY - 1) + "…" : full;
	}
}
