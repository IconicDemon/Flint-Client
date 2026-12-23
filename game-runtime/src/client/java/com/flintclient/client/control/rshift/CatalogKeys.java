package com.flintclient.client.control.rshift;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Saved keys that named a mod card before 1.0.9's group cards, carried onto the cards that hold them now. A favourite was a
 * module's id (FPS: {@code fps}); FPS is a member of the Stats card now, so it becomes Stats' {@code group:stats}, once
 * ({@code ControlSettings} keeps a marker), and no player loses a favourite. A single card (Zoom, Totem...) keeps its module's
 * id, so it isn't moved; neither is an id the catalog doesn't know (a mod from a newer Flint) nor one of the mods that moved
 * onto a settings page (they have no card to favourite).
 *
 * <p>Reads only the grid entries of the catalog file (no module registry, no Minecraft), so the settings store can ask while
 * it loads. Pure but for that read.
 */
public final class CatalogKeys {
	private static volatile @Nullable Map<String, String> moves;

	private CatalogKeys() {
	}

	/** Old favourite key → the group card's favourite key ({@code group:<card key>}), from the shipped catalog. */
	public static Map<String, String> favoriteMoves() {
		Map<String, String> m = moves;
		if (m == null) {
			try (InputStream in = CatalogKeys.class.getResourceAsStream(Catalog.RESOURCE)) {
				m = in == null ? Map.of() : favoriteMoves(new InputStreamReader(in, StandardCharsets.UTF_8));
			} catch (java.io.IOException | RuntimeException e) {
				// Never stop the settings from loading: the favourites then stay as they are, and are carried next time.
				return Map.of();
			}
			moves = m;
		}
		return m;
	}

	/** {@link #favoriteMoves()} of the catalog {@code reader} reads. */
	static Map<String, String> favoriteMoves(Reader reader) {
		JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
		Map<String, String> out = new LinkedHashMap<>();
		for (JsonElement e : root.getAsJsonArray("mods")) {
			JsonObject o = e.getAsJsonObject();
			if (!o.has("members")) {
				continue;
			}
			int count = o.getAsJsonArray("members").size();
			boolean group = o.has("group") ? o.get("group").getAsBoolean() : count > 1;
			if (!group) {
				continue;
			}
			for (JsonElement id : o.getAsJsonArray("members")) {
				out.put(id.getAsString(), Catalog.GROUP_FAVORITE + o.get("key").getAsString());
			}
		}
		return Collections.unmodifiableMap(out);
	}

	/**
	 * {@code saved} with each key {@code moves} names replaced by its card's, in the place of its first one (two members of one
	 * group make one favourite), the rest kept as they are, in order.
	 */
	public static List<String> carried(List<String> saved, Map<String, String> moves) {
		List<String> out = new ArrayList<>(saved.size());
		for (String key : saved) {
			String now = moves.getOrDefault(key, key);
			if (!out.contains(now)) {
				out.add(now);
			}
		}
		return List.copyOf(out);
	}
}
