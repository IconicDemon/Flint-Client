package com.flintclient.client.control.feature;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Chat's shortcuts: your own short words that grow into what they stand for as you send a message ("brb=be right back;
 * /l=/lobby"). A shortcut is a whole word. In a command only its name can be one ("/l" sends "/lobby"; the command's arguments
 * stay as typed); in a message every word can. Case is ignored. An empty list (the default) sends everything as typed. The
 * result never exceeds Minecraft's 256-character chat limit. No Minecraft classes.
 */
public final class ChatShortcuts {
	/** Minecraft's longest chat message. */
	public static final int MAX_MESSAGE = 256;

	private static String cachedSpec = "";
	private static Map<String, String> cached = Collections.emptyMap();

	private ChatShortcuts() {
	}

	/** {@code spec} ("key=value;key=value", also one per line or comma-free) to its shortcuts, lower-case keys; bad entries skipped. */
	public static Map<String, String> parse(String spec) {
		Map<String, String> out = new LinkedHashMap<>();
		if (spec == null) {
			return out;
		}
		for (String entry : spec.split("[;\\n]")) {
			int eq = entry.indexOf('=');
			if (eq <= 0) {
				continue;
			}
			String key = entry.substring(0, eq).trim().toLowerCase(Locale.ROOT);
			String value = entry.substring(eq + 1).trim();
			if (key.isEmpty() || value.isEmpty() || key.indexOf(' ') >= 0) {
				continue;
			}
			out.putIfAbsent(key, value);
		}
		return out;
	}

	/** {@code message} with its shortcuts from {@code spec} grown into their text; the message itself when none apply. */
	public static String expand(String message, String spec) {
		if (message == null || spec == null || spec.isBlank() || message.isBlank()) {
			return message;
		}
		Map<String, String> map;
		synchronized (ChatShortcuts.class) {
			if (!spec.equals(cachedSpec)) {
				cached = parse(spec);
				cachedSpec = spec;
			}
			map = cached;
		}
		if (map.isEmpty()) {
			return message;
		}
		String[] words = message.split(" ", -1);
		boolean changed = false;
		for (int i = 0; i < words.length; i++) {
			String word = words[i];
			if (word.isEmpty()) {
				continue;
			}
			String value = map.get(word.toLowerCase(Locale.ROOT));
			// Past the first word, only plain words: "/l" in the middle of a sentence is just text.
			if (value != null && (i == 0 || !word.startsWith("/"))) {
				words[i] = value;
				changed = true;
			}
			if (i == 0 && word.startsWith("/")) {
				// A command's arguments are the command's: only its name can be a shortcut.
				break;
			}
		}
		if (!changed) {
			return message;
		}
		String out = String.join(" ", words);
		return out.length() > MAX_MESSAGE ? out.substring(0, MAX_MESSAGE) : out;
	}
}
