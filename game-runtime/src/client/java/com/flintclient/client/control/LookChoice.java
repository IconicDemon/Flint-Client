package com.flintclient.client.control;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;

/**
 * New UI or Old UI, per part of Flint (1.9.1 "New vs Old"). The app writes the player's picks for this launch as
 * {@code ui.look} in the runtime config ({@code {"rshift":"old","title":"new",...}}); they change only at a restart, so
 * they are read once in {@link #init} and never again. Anything missing or unreadable is the New UI.
 */
public final class LookChoice {
	/** The parts that can go back to the Old UI (the pre-1.0.9 look). Keys match the app's settings. */
	public enum Part {
		/** The Right Shift menu. */
		RSHIFT("rshift"),
		/** The title screen's layout and buttons. */
		TITLE("title"),
		/** The title screen's background: Flint Live (new) or the earlier wallpapers (old). */
		BACKGROUND("background"),
		/** The pause menu. */
		PAUSE("pause"),
		/** The menus' font: Space Grotesk (new) or Sora (old). */
		FONT("font"),
		/** The Flint logo: the refreshed 1.0.9 mark (new) or the earlier one (old), in the app and in game. */
		LOGO("logo"),
		/** In-game toasts and notifications (friend requests, invites, the Right Shift hint, copied address). */
		TOASTS("toasts"),
		/** The in-game Cosmetics and Store screens. */
		COSMETICS("cosmetics");

		public final String key;

		Part(String key) {
			this.key = key;
		}
	}

	private static volatile Set<Part> old = EnumSet.noneOf(Part.class);
	/** The background part also has "winter": the winter title background while the event runs (else Flint Live). */
	private static volatile boolean winterBackground;

	/** True when the player picked the winter title background. Callers still check that the winter event is running. */
	public static boolean winterBackground() {
		return winterBackground;
	}

	private LookChoice() {
	}

	/** True when the player picked the Old UI for this part. */
	public static boolean isOld(Part part) {
		return old.contains(part);
	}

	/** Reads {@code ui.look} from the launch config in {@code configDir} (called once by {@code ThemeSync.init}). */
	static void init(Path file) {
		try {
			if (Files.isRegularFile(file)) {
				String json = Files.readString(file, StandardCharsets.UTF_8);
				old = parse(json);
				winterBackground = "winter".equals(pick(json, Part.BACKGROUND));
			}
		} catch (java.io.IOException | RuntimeException e) {
			old = EnumSet.noneOf(Part.class);
		}
	}

	/** The parts set to "old" in a config's text. Pure; tests use it. */
	static Set<Part> parse(String json) {
		Set<Part> out = EnumSet.noneOf(Part.class);
		JsonElement root = JsonParser.parseString(json);
		if (!root.isJsonObject()) {
			return out;
		}
		JsonElement ui = root.getAsJsonObject().get("ui");
		if (ui == null || !ui.isJsonObject()) {
			return out;
		}
		JsonElement look = ui.getAsJsonObject().get("look");
		if (look == null || !look.isJsonObject()) {
			return out;
		}
		JsonObject picks = look.getAsJsonObject();
		for (Part p : Part.values()) {
			JsonElement v = picks.get(p.key);
			if (v != null && v.isJsonPrimitive() && "old".equals(v.getAsString())) {
				out.add(p);
			}
		}
		return out;
	}

	/** The raw pick for one part ("new", "old", "winter"), or null. Pure. */
	static String pick(String json, Part part) {
		try {
			JsonElement look = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("ui").get("look");
			JsonElement v = look.getAsJsonObject().get(part.key);
			return v != null && v.isJsonPrimitive() ? v.getAsString() : null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** For tests and the dev loader only. */
	static void setForTest(Set<Part> parts) {
		old = parts.isEmpty() ? EnumSet.noneOf(Part.class) : EnumSet.copyOf(parts);
	}
}
