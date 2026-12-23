package com.flintclient.client.module.news;

import com.flintclient.client.FlintClient;
import com.flintclient.client.season.Season;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * Whether the player has opened this season's event yet: the title screen's event button wears NEW until then. One event a
 * season year (winter, then Christmas and New Year, are one event: December's, carried into January), kept in
 * {@code config/flintclient/event-seen.txt}, one line. Read once a session, written when the event is opened. Render thread.
 */
public final class EventSeen {
	private static final String FILE = "event-seen.txt";
	private static boolean read;
	private static @Nullable String seen;

	private EventSeen() {
	}

	/** This season's event, by its year: the season that runs into January belongs to the December before it. */
	static String key(LocalDate today) {
		int year = today.getMonthValue() <= 6 ? today.getYear() - 1 : today.getYear();
		return "season-" + year;
	}

	/** True while a season is on and its event hasn't been opened. */
	public static boolean unseen() {
		if (!Season.on()) {
			return false;
		}
		load();
		return !key(LocalDate.now()).equals(seen);
	}

	/** The event was opened: NEW goes. */
	public static void markSeen() {
		if (!Season.on()) {
			return;
		}
		load();
		String key = key(LocalDate.now());
		if (key.equals(seen)) {
			return;
		}
		seen = key;
		Path file = file();
		if (file == null) {
			return;
		}
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, key + "\n", StandardCharsets.UTF_8);
		} catch (Exception e) {
			FlintClient.LOGGER.warn("Flint: couldn't remember that the season's event was opened", e);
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
			FlintClient.LOGGER.warn("Flint: couldn't read whether the season's event was opened", e);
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
