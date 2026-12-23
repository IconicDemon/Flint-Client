package com.flintclient.client.module.social.chat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The emoji picker's own choices, as the app keeps them (lib/emoji.ts): the skin tone (0 none, 1-5 light to dark) and the 24
 * most recently used emoji (newest first, as their untoned selves). Kept in Flint's config folder as {@code flint-emoji.txt}
 * (the tone on the first line, then one emoji a line). Render thread; the file is tiny and written when a choice changes.
 */
public final class EmojiPrefs {
	public static final int RECENT_MAX = 24;
	private static final String FILE = "flint-emoji.txt";

	private static boolean loaded;
	private static int tone;
	private static List<String> recents = List.of();
	private static @Nullable Path folder;

	private EmojiPrefs() {
	}

	/** Where the file lives (tests give a temporary folder); else Fabric's config folder. */
	public static synchronized void useFolder(@Nullable Path dir) {
		folder = dir;
		loaded = false;
	}

	public static synchronized int tone() {
		load();
		return tone;
	}

	public static synchronized void setTone(int value) {
		load();
		int t = value >= 0 && value <= 5 ? value : 0;
		if (t != tone) {
			tone = t;
			save();
		}
	}

	public static synchronized List<String> recents() {
		load();
		return recents;
	}

	/** Puts an emoji (any form: it is kept untoned) first among the recent ones. */
	public static synchronized void use(String emoji) {
		load();
		EmojiData.Emoji e = EmojiData.get().of(emoji);
		String plain = e != null ? e.emoji() : emoji;
		if (plain.isEmpty() || plain.length() > 32) {
			return;
		}
		recents = push(recents, plain, RECENT_MAX);
		save();
	}

	static List<String> push(List<String> list, String emoji, int max) {
		List<String> out = new ArrayList<>(Math.min(max, list.size() + 1));
		out.add(emoji);
		for (String e : list) {
			if (out.size() >= max) {
				break;
			}
			if (!e.equals(emoji)) {
				out.add(e);
			}
		}
		return List.copyOf(out);
	}

	private static @Nullable Path file() {
		Path dir = folder;
		if (dir == null) {
			try {
				dir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir();
			} catch (RuntimeException | LinkageError e) {
				return null;
			}
		}
		return dir.resolve(FILE);
	}

	private static void load() {
		if (loaded) {
			return;
		}
		loaded = true;
		tone = 0;
		recents = List.of();
		Path file = file();
		if (file == null || !Files.isRegularFile(file)) {
			return;
		}
		try {
			if (Files.size(file) > 8192) {
				return;
			}
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			if (!lines.isEmpty()) {
				String t = lines.get(0).strip();
				tone = t.length() == 1 && t.charAt(0) >= '0' && t.charAt(0) <= '5' ? t.charAt(0) - '0' : 0;
			}
			List<String> kept = new ArrayList<>();
			for (int i = 1; i < lines.size() && kept.size() < RECENT_MAX; i++) {
				String e = lines.get(i).strip();
				if (!e.isEmpty() && e.length() <= 32 && !kept.contains(e)) {
					kept.add(e);
				}
			}
			recents = List.copyOf(kept);
		} catch (IOException | RuntimeException e) {
			recents = List.of();
		}
	}

	private static void save() {
		Path file = file();
		if (file == null) {
			return;
		}
		StringBuilder out = new StringBuilder().append(tone).append('\n');
		for (String e : recents) {
			out.append(e).append('\n');
		}
		try {
			Files.createDirectories(file.getParent());
			Path temp = file.resolveSibling(FILE + ".tmp");
			Files.write(temp, out.toString().getBytes(StandardCharsets.UTF_8));
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException | RuntimeException e) {
			// Not kept this time; the choice still holds for this game.
		}
	}
}
