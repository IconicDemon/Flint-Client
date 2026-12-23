package com.flintclient.client.module.news;

import com.flintclient.client.FlintClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * Whether the player has opened this version's What's new yet (1.0.9: What's new lives in the main menu's Utilities, About, with a
 * small accent dot on Utilities and on its row until it is opened once). The last version opened is kept in
 * {@code config/flintclient/whats-new-seen.txt}, one line. Read once a session, written when What's new is opened. A version
 * without notes is never unseen. Platform-free; render thread.
 */
public final class WhatsNewSeen {
	private static final String FILE = "whats-new-seen.txt";
	private static boolean read;
	private static @Nullable String seen;

	private WhatsNewSeen() {
	}

	/** True while this version has notes the player hasn't opened. */
	public static boolean unseen() {
		WhatsNew.Note note = WhatsNew.current();
		if (note == null) {
			return false;
		}
		load();
		return !note.version().equals(seen);
	}

	/** This version's notes were opened: the dots go. */
	public static void markSeen() {
		WhatsNew.Note note = WhatsNew.current();
		if (note == null) {
			return;
		}
		load();
		if (note.version().equals(seen)) {
			return;
		}
		seen = note.version();
		Path file = file();
		if (file == null) {
			return;
		}
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, note.version() + "\n", StandardCharsets.UTF_8);
		} catch (Exception e) {
			FlintClient.LOGGER.warn("Flint: couldn't remember that What's new was opened", e);
		}
	}

	private static void load() {
		if (read) {
			return;
		}
		read = true;
		Path file = file();
		if (file == null || !Files.isRegularFile(file)) {
			return;
		}
		try {
			String text = Files.readString(file, StandardCharsets.UTF_8).trim();
			seen = text.isEmpty() ? null : text;
		} catch (Exception e) {
			FlintClient.LOGGER.warn("Flint: couldn't read which What's new was opened", e);
		}
	}

	private static @Nullable Path file() {
		try {
			return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("flintclient").resolve(FILE);
		} catch (RuntimeException | LinkageError e) {
			return null;
		}
	}
}
