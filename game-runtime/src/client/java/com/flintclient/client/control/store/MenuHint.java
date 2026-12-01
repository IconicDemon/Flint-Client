package com.flintclient.client.control.store;

import com.flintclient.client.FlintLog;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.jspecify.annotations.Nullable;

/**
 * When the in-game "RShift · Flint menu" hint shows, the same on every line (26.x to 1.8.9): only until the player has opened
 * the Right Shift menu once, and on at most {@link #MAX_SHOWS} launches, whichever comes first; never again after that. At most
 * once a session, on the first tick with the player in a world and nothing on screen, and only while the menu key is bound.
 *
 * <p>What it remembers is kept twice: in the profile's own settings ({@code control-center.json}, {@code onboarding}) and, for a
 * game the Flint app started from one of its profiles ({@code <Flint data>/profiles/<profile>}), once for every profile in
 * {@code <Flint data>/game-onboarding.json}, so a new profile or another Minecraft version doesn't show it again. The two are
 * merged (the larger count; opened in either is opened). A QA game keeps it to its own folder unless
 * {@code -Dflint.onboardingFile} names a file. Platform-free; render thread.
 */
public final class MenuHint {
	/** The most launches the hint is shown on. */
	public static final int MAX_SHOWS = 3;
	/** The file every profile shares, beside the {@code profiles} folder. */
	static final String SHARED_FILE = "game-onboarding.json";

	private static @Nullable ControlSettings settings;
	private static @Nullable Path shared;
	private static int shows;
	private static boolean opened;
	/** Nothing more to do this session: shown, or found not due. */
	private static boolean settled;

	private MenuHint() {
	}

	/** Reads what was remembered (called by {@code ControlState.init} once the settings are read). */
	public static void init(Path configDir, ControlSettings profile) {
		settings = profile;
		shared = sharedFile(configDir);
		shows = profile.hintShows();
		opened = profile.menuOpened();
		settled = false;
		Path file = shared;
		if (file != null) {
			try {
				JsonObject saved = read(file);
				if (saved != null) {
					shows = Math.max(shows, count(saved));
					opened |= Boolean.TRUE.equals(JsonFields.bool(saved, "menuOpened"));
				}
			} catch (RuntimeException e) {
				FlintLog.LOGGER.debug("Flint: couldn't read {}", file, e);
			}
		}
	}

	/** Whether the hint is still to be shown on some launch (not opened yet, fewer than {@link #MAX_SHOWS} shows). */
	public static boolean due() {
		return due(shows, opened);
	}

	/** The rule itself, for tests. */
	static boolean due(int shows, boolean opened) {
		return !opened && shows < MAX_SHOWS;
	}

	/** Nothing more to check this session (the tick then costs a field read). */
	public static boolean settled() {
		return settled;
	}

	/**
	 * Called every client tick until {@link #settled()}: true exactly once in a session, when the hint should be shown now
	 * (and it is then counted and saved).
	 *
	 * @param playing a world is loaded and neither a screen nor an overlay is open
	 * @param keyBound the menu key is bound (an unbound key couldn't be named)
	 */
	public static boolean poll(boolean playing, boolean keyBound) {
		if (settled) {
			return false;
		}
		if (!due()) {
			settled = true;
			return false;
		}
		if (!playing || !keyBound) {
			return false;
		}
		settled = true;
		shows++;
		save();
		return true;
	}

	/** The Right Shift menu (or its HUD page) opened: the hint is never shown again. */
	public static void opened() {
		if (opened) {
			return;
		}
		opened = true;
		settled = true;
		save();
	}

	/** Shows this session and saved, for QA and tests. */
	public static int shows() {
		return shows;
	}

	public static boolean menuOpened() {
		return opened;
	}

	private static void save() {
		ControlSettings profile = settings;
		if (profile != null) {
			try {
				profile.setOnboarding(shows, opened);
				// Saved now, outside the usual moments (closing a screen, a layout action): the hint shows to players who may never
				// open the menu, so waiting for a close could show it again every launch.
				profile.save();
			} catch (RuntimeException e) {
				FlintLog.LOGGER.debug("Flint: couldn't save the menu hint's state", e);
			}
		}
		Path file = shared;
		if (file != null) {
			write(file, shows, opened);
		}
	}

	/**
	 * The file every profile shares for a game in {@code configDir}: {@code -Dflint.onboardingFile} when set; none for a QA game;
	 * else {@code <Flint data>/game-onboarding.json} when the game's folder is one of the Flint app's profiles; else none.
	 */
	static @Nullable Path sharedFile(Path configDir) {
		String named = System.getProperty("flint.onboardingFile");
		if (named != null && !named.isBlank()) {
			return Path.of(named);
		}
		if (System.getProperty("flintqa.script") != null) {
			return null;
		}
		return sharedFileFor(configDir);
	}

	/** {@code <Flint data>/game-onboarding.json} for {@code <Flint data>/profiles/<profile>/config}; null otherwise. */
	static @Nullable Path sharedFileFor(Path configDir) {
		Path game = configDir.toAbsolutePath().normalize().getParent();
		Path profiles = game == null ? null : game.getParent();
		Path root = profiles == null ? null : profiles.getParent();
		if (root == null || profiles.getFileName() == null || !"profiles".equals(profiles.getFileName().toString())) {
			return null;
		}
		return root.resolve(SHARED_FILE);
	}

	/** The saved count, from zero to {@link #MAX_SHOWS}. */
	private static int count(JsonObject root) {
		Long n = JsonFields.integer(root, "hintShows");
		return n == null ? 0 : (int) Math.max(0, Math.min(MAX_SHOWS, n));
	}

	private static @Nullable JsonObject read(Path file) {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try {
			JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
			return root.isJsonObject() ? root.getAsJsonObject() : null;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** Writes the shared file (to a temporary file moved over it, so it is never half written); keeps keys it doesn't know. */
	static void write(Path file, int shows, boolean opened) {
		try {
			JsonObject root = read(file);
			if (root == null) {
				root = new JsonObject();
			}
			int had = count(root);
			root.addProperty("hintShows", Math.max(had, shows));
			root.addProperty("menuOpened", opened || Boolean.TRUE.equals(JsonFields.bool(root, "menuOpened")));
			Path dir = file.getParent();
			if (dir != null) {
				Files.createDirectories(dir);
			}
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(tmp, root.toString() + "\n", StandardCharsets.UTF_8);
			try {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException | RuntimeException e) {
			FlintLog.LOGGER.debug("Flint: couldn't write {}", file, e);
		}
	}
}
