package com.flintclient.client.module.news;

import com.flintclient.client.FlintClient;
import com.flintclient.client.util.FlintInfo;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The release notes bundled with this build (the same file the launcher's news uses), read once, plus the notes of a release
 * the file doesn't have yet (written here, see {@link #draft109}). Fully offline: there is no live feed, so the card is always
 * true for the installed version.
 *
 * <p>Each note carries its points sorted into New, Improved and Fixed ({@link NoteGroups}, or as written for a release that says
 * it), up to four highlights and the release's full sections, for the What's new page.
 */
public final class WhatsNew {
	/** A part of a release's full notes ("Linux", "Stability and performance"). */
	public record Section(String heading, List<String> points) {
	}

	/** One of a release's headline changes: a Tabler icon's name (as {@code ui.kit.ds.DsIcon} spells it), a title and one line. */
	public record Highlight(String icon, String title, String line) {
	}

	/**
	 * A release's notes. {@code points} is the short list (the card's summary falls back to its first); {@code added},
	 * {@code improved} and {@code fixed} are those points in their groups; {@code sections} the full notes, when there are any.
	 */
	public record Note(String version, String date, String title, String summary, List<String> points, List<String> added,
		List<String> improved, List<String> fixed, List<Highlight> highlights, List<Section> sections) {

		/** Points sorted into their groups by what they say ({@link NoteGroups}). */
		static Note of(String version, String date, String title, String summary, List<String> points, List<Section> sections) {
			NoteGroups.Grouped g = NoteGroups.group(points);
			return new Note(version, date, title, summary, points, g.added(), g.improved(), g.fixed(), List.of(), sections);
		}

		/** Whether this is the Flint version that's running. */
		public boolean installed() {
			return FlintInfo.flintVersion().equals(version);
		}
	}

	private static boolean loaded;
	private static List<Note> notes = List.of();
	private static @Nullable Note current;

	private WhatsNew() {
	}

	/**
	 * The note the main menu's card shows: a release written here that the bundled file doesn't have yet (the one being made),
	 * else the installed version's notes, else the newest bundled; null if none could be read.
	 */
	public static @Nullable Note current() {
		load();
		return current;
	}

	/** Every release's notes, newest first (the current one first). Empty when none could be read. */
	public static List<Note> all() {
		load();
		return notes;
	}

	/** Where a release's cover is bundled (the owner's art, 480 × 270, the launcher's copy), for {@code platform.Texture.bundled}. */
	public static String coverPath(String version) {
		return "textures/gui/whats_new/" + version + ".png";
	}

	private static void load() {
		if (loaded) {
			return;
		}
		loaded = true;
		List<Note> bundled = readBundled();
		List<Note> out = new ArrayList<>();
		Note draft = draft109();
		boolean draftBundled = false;
		for (Note note : bundled) {
			draftBundled |= note.version().equals(draft.version());
		}
		if (!draftBundled) {
			out.add(draft);
		}
		out.addAll(bundled);
		notes = List.copyOf(out);
		current = pick(notes, FlintInfo.flintVersion());
	}

	/**
	 * The note for the running build ({@code running}, its Flint version): that version's own notes when there are some (so a 1.0.9
	 * build never says 1.0.8), else the newest; null when there are none. Pure.
	 */
	static @Nullable Note pick(List<Note> notes, String running) {
		for (Note note : notes) {
			if (note.version().equals(running)) {
				return note;
			}
		}
		return notes.isEmpty() ? null : notes.get(0);
	}

	private static List<Note> readBundled() {
		List<Note> out = new ArrayList<>();
		try (InputStream in = WhatsNew.class.getResourceAsStream("/assets/flintclient/whats_new.json")) {
			if (in == null) {
				return out;
			}
			JsonArray all = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
			for (JsonElement element : all) {
				try {
					out.add(read(element.getAsJsonObject()));
				} catch (RuntimeException e) {
					// One broken entry never hides the others.
					FlintClient.LOGGER.warn("Skipped a release note that couldn't be read: " + e);
				}
			}
		} catch (Exception e) {
			FlintClient.LOGGER.warn("Couldn't read the bundled release notes", e);
		}
		return out;
	}

	private static Note read(JsonObject entry) {
		List<Section> sections = new ArrayList<>();
		if (entry.has("sections") && entry.get("sections").isJsonArray()) {
			for (JsonElement s : entry.getAsJsonArray("sections")) {
				JsonObject section = s.getAsJsonObject();
				List<String> points = strings(section, "points");
				if (!points.isEmpty()) {
					sections.add(new Section(text(section, "heading"), points));
				}
			}
		}
		return Note.of(text(entry, "version"), text(entry, "date"), text(entry, "title"), text(entry, "summary"), strings(entry, "points"),
			List.copyOf(sections));
	}

	private static List<String> strings(JsonObject object, String key) {
		List<String> out = new ArrayList<>();
		if (object.has(key) && object.get(key).isJsonArray()) {
			for (JsonElement p : object.getAsJsonArray(key)) {
				out.add(p.getAsString());
			}
		}
		return List.copyOf(out);
	}

	private static String text(JsonObject object, String key) {
		JsonElement value = object.get(key);
		return value == null || value.isJsonNull() ? "" : value.getAsString();
	}

	// DRAFT 1.0.9 notes: the owner reviews this text before release.
	// Written on 12-20 (night) from FlintQA\CHECKLIST-109.md, redesign-109\DECISIONS-109.md and the agents' progress files; every
	// point is work being built for 1.0.9 that night. Before release: check each point against what shipped (chat attachments need
	// the owner's OK for their storage first: drop that point if it isn't live), set the real date, then move the text into
	// app/src/data/releaseNotes.json (the launcher's copy, which then replaces this one) next to the 1.0.9 cover.
	static Note draft109() {
		List<String> added = List.of(
			"Every Flint menu in game has a new look: the main menu, Right Shift, the Store, Cosmetics, Friends and the Library, in the Flint app's clean font with one set of icons.",
			"Host with friends opens your single-player world through e4mc, and you can invite Flint friends from the game: they get a card with Join. On Minecraft 26.4 it offers LAN until e4mc supports it.",
			"Raspberry, a new pink theme.",
			"Friends chat has emoji, and you can send pictures and files up to 5 MB.",
			"View Model has new Shield, Fire, Totem and screen overlay settings: fire height and opacity, the spyglass border and more (Shield, Totem and the spyglass aren't on 1.8.9).",
			"The main menu's More menu keeps Language, Accessibility, Menu sizes, your folders and Credits together, and What's new shows every older version.");
		List<String> improved = List.of(
			"Minecraft's own screens stay Minecraft's: the pause menu, Options, Language, Accessibility and Credits. Flint adds a small labelled strip to the pause menu.",
			"New, quieter interface sounds, only where they mean something: opening and closing Flint menus, confirming and errors. Buttons, switches and sliders are silent.",
			"All seven themes are polished, and each theme brings its own accent colour (the separate accent choice is gone).",
			"Faster start-up with Xaero's Minimap and World Map: their online checks no longer hold up the game.",
			"Daily rewards say when the next reward day starts in your own time (\"Resets daily at 4:00 PM\"), and Merit history dates each reward by its reward day.",
			"The launcher's Home background keeps playing until the game window is up.");
		List<String> fixed = List.of(
			"The game window, taskbar and Alt+Tab show Minecraft's own icon again.",
			"Menu Blur now blurs the world behind inventories and chests on every version.",
			"Low fullscreen resolutions (1024x576 and below) no longer give a black screen.",
			"Capes are crisp again in the wardrobe, the preview and in game.",
			"Minecraft 26.4: switching creative inventory tabs no longer plays a click.",
			"Merit history no longer shows two daily rewards on one day.");
		List<String> points = new ArrayList<>(added);
		points.addAll(improved);
		points.addAll(fixed);
		List<Highlight> highlights = List.of(
			new Highlight("LAYOUT_DASHBOARD", "A new look everywhere", "Every Flint menu, one clean font and one icon set"),
			new Highlight("WORLD_SHARE", "Host with friends", "Your world over e4mc, with invites to Flint friends"),
			new Highlight("PALETTE", "Raspberry theme", "A new pink theme, and every palette polished"),
			new Highlight("VOLUME", "Calmer sounds", "Sound only where it means something"));
		return new Note("1.0.9", "2026-12-20", "A new look for every menu",
			"1.0.9 redraws every Flint menu in game, keeps Minecraft's own screens as they are, adds the Raspberry theme and calmer sounds, and lets you host your world for friends with e4mc.",
			List.copyOf(points), added, improved, fixed, highlights, List.of());
	}
}
