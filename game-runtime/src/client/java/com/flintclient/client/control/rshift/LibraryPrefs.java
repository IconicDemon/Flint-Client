package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * What the in-game Library remembers for this profile's player: results per page (10, 20, 50 or 100), the sort ("" until one
 * is picked: Downloads with no words typed, Relevance with some) and the source (Modrinth or CurseForge). Kept in
 * {@code library.json} beside the Right Shift menu's settings file, read when the Library opens and written when one changes.
 * Platform-free (every line, 1.8.9 included). Render thread.
 */
final class LibraryPrefs {
	private static final String FILE = "library.json";
	private int perPage = 20;
	private String sort = "";
	private String source = "modrinth";
	private final @Nullable Path file;

	private LibraryPrefs(@Nullable Path file) {
		this.file = file;
	}

	/** Defaults that are never written (tests). */
	static LibraryPrefs unsaved() {
		return new LibraryPrefs(null);
	}

	static LibraryPrefs load() {
		Path path = null;
		try {
			path = ControlState.settings().file().resolveSibling(FILE);
		} catch (RuntimeException | LinkageError e) {
			path = null;
		}
		LibraryPrefs prefs = new LibraryPrefs(path);
		if (path != null && Files.isRegularFile(path)) {
			try {
				JsonElement root = JsonParser.parseString(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
				if (root.isJsonObject()) {
					prefs.read(root.getAsJsonObject());
				}
			} catch (Exception e) {
				// A broken file: the defaults, written over at the next change.
			}
		}
		return prefs;
	}

	void read(JsonObject o) {
		if (o.has("perPage") && o.get("perPage").isJsonPrimitive()) {
			int n = o.get("perPage").getAsInt();
			for (int allowed : LibraryPage.PER_PAGE) {
				if (n == allowed) {
					perPage = n;
				}
			}
		}
		if (o.has("sort") && o.get("sort").isJsonPrimitive()) {
			String s = o.get("sort").getAsString();
			sort = s.equals("relevance") || s.equals("downloads") || s.equals("updated") ? s : "";
		}
		if (o.has("source") && o.get("source").isJsonPrimitive()) {
			source = "curseforge".equals(o.get("source").getAsString()) ? "curseforge" : "modrinth";
		}
	}

	JsonObject toJson() {
		JsonObject o = new JsonObject();
		o.addProperty("perPage", perPage);
		o.addProperty("sort", sort);
		o.addProperty("source", source);
		return o;
	}

	int perPage() {
		return perPage;
	}

	String sort() {
		return sort;
	}

	String source() {
		return source;
	}

	void setPerPage(int value) {
		perPage = value;
		save();
	}

	void setSort(String value) {
		sort = value;
		save();
	}

	void setSource(String value) {
		source = value;
		save();
	}

	private void save() {
		Path path = file;
		if (path == null) {
			return;
		}
		try {
			Path parent = path.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Files.write(path, toJson().toString().getBytes(StandardCharsets.UTF_8));
		} catch (Exception e) {
			// Not remembered this time; the Library still works.
		}
	}
}
