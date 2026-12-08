package com.flintclient.client.compat;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.jspecify.annotations.Nullable;

/**
 * Marks Sodium's one-time "Buy us a coffee" prompt as already seen, so it doesn't pop up the first time Video Settings opens.
 * Sodium (0.5 to 0.9 at least) keeps the flag in {@code config/sodium-options.json} as {@code notifications.has_seen_donation_prompt}
 * (its options are read with Gson's lower-case-with-underscores naming, missing fields keep their defaults). Only that one field
 * is ever written: every other setting in the file, and the file's other notification flags, stay as the player left them. A
 * missing file is created holding just the flag; a file that doesn't parse is left alone (Sodium reports it itself).
 */
public final class SodiumDonationPrompt {
	static final String FILE = "sodium-options.json";

	private SodiumDonationPrompt() {
	}

	/**
	 * Sets the flag in {@code configDir}'s Sodium options before Sodium reads them, for a Sodium of version {@code sodiumVersion}
	 * (only 0.5 and later have the prompt; an older one's file is never touched). Never throws.
	 */
	public static void markSeen(Path configDir, String sodiumVersion) {
		if (!hasPrompt(sodiumVersion)) {
			return;
		}
		try {
			Path file = configDir.resolve(FILE);
			String before = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
			String after = withFlag(before);
			if (after == null) {
				return;
			}
			Files.createDirectories(configDir);
			Path tmp = configDir.resolve(FILE + ".flint-tmp");
			Files.writeString(tmp, after, StandardCharsets.UTF_8);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException | RuntimeException e) {
			com.flintclient.client.FlintLog.LOGGER.debug("Flint: couldn't mark Sodium's donation prompt as seen ({})", e.toString());
		}
	}

	/**
	 * Whether a Sodium version string ("0.9.2+mc26.3", "mc1.19.2-0.4.4") is 0.5 or later, where the prompt exists: its 0.x part
	 * (the Minecraft version in it is 1.x or 26.x); with none, a later Sodium. Pure.
	 */
	static boolean hasPrompt(String version) {
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:^|[^.\\d])0\\.(\\d+)\\.\\d+").matcher(version);
		return !m.find() || Integer.parseInt(m.group(1)) >= 5;
	}

	/**
	 * The options text {@code json} with the flag set, or null when nothing should be written: already set, or not a JSON
	 * object. {@code json} null (no file yet) gives a file holding only the flag. Pure.
	 */
	@SuppressWarnings("deprecation")
	static @Nullable String withFlag(@Nullable String json) {
		JsonObject root;
		if (json == null || json.isBlank()) {
			root = new JsonObject();
		} else {
			JsonElement parsed;
			try {
				parsed = new JsonParser().parse(json);
			} catch (RuntimeException e) {
				return null;
			}
			if (parsed == null || !parsed.isJsonObject()) {
				return null;
			}
			root = parsed.getAsJsonObject();
		}
		JsonElement n = root.get("notifications");
		JsonObject notifications;
		if (n == null || n.isJsonNull()) {
			notifications = new JsonObject();
			root.add("notifications", notifications);
		} else if (n.isJsonObject()) {
			notifications = n.getAsJsonObject();
		} else {
			return null;
		}
		JsonElement seen = notifications.get("has_seen_donation_prompt");
		if (seen != null && seen.isJsonPrimitive() && seen.getAsJsonPrimitive().isBoolean() && seen.getAsBoolean()) {
			return null;
		}
		notifications.addProperty("has_seen_donation_prompt", true);
		return new GsonBuilder().setPrettyPrinting().create().toJson(root);
	}
}
