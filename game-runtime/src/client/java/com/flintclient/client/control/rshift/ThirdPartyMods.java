package com.flintclient.client.control.rshift;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.jspecify.annotations.Nullable;

import com.flintclient.client.platform.Images;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Pixels;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;

/**
 * The other Fabric mods in this game's profile (the Right Shift menu's Third-party mods): each one's name, version and icon from
 * its own metadata, and a note when it is known not to work with Flint. Fabric's loader runs every line, 1.8.9 (Ornithe)
 * included, so this is the same everywhere. Minecraft, Java, the loader, Flint's own mods and mods inside another mod's jar
 * (Fabric API's modules, bundled libraries) are left out.
 */
final class ThirdPartyMods {
	/** Mod ids never listed: the game, the loader, and Flint's own jars. */
	private static final Set<String> SKIP = Set.of("minecraft", "java", "fabricloader", "flintclient", "flintqa", "mixinextras");

	/**
	 * Mods known not to work with Flint: their Fabric id and the one line the tag's tooltip gives. Add a line here to warn about
	 * another.
	 */
	static final Map<String, String> NOT_COMPATIBLE = Map.of(
		"replaymod", "Known to break Flint. For replays, Flashback works with Flint",
		"vulkanmod", "Draws with Vulkan: Flint's blur, Motion Blur and Recap need OpenGL and turn off");

	/**
	 * One installed mod: its own one-line description from its metadata ("" when it has none), its version without build
	 * metadata ("0.169.4", not "0.169.4+26.4"), and {@code reason}: why it isn't compatible with Flint (null when it is, as far as
	 * Flint knows).
	 */
	record Entry(String id, String name, String description, String version, @Nullable Path iconPath, @Nullable String reason) {
	}

	/** A version as people read it: the build metadata after "+" (the loader's and Minecraft's tags) left out. */
	static String plainVersion(@Nullable String version) {
		if (version == null) {
			return "";
		}
		int plus = version.indexOf('+');
		String v = (plus > 0 ? version.substring(0, plus) : version).trim();
		return v.startsWith("v") && v.length() > 1 && Character.isDigit(v.charAt(1)) ? v.substring(1) : v;
	}

	/** A mod's description as one line: its first line, spaces tidied. */
	static String oneLine(@Nullable String description) {
		if (description == null) {
			return "";
		}
		String line = description.strip();
		int nl = line.indexOf('\n');
		if (nl >= 0) {
			line = line.substring(0, nl).strip();
		}
		return line.replaceAll("\\s+", " ");
	}

	private static @Nullable List<Entry> listed;
	private static final Map<String, CompletableFuture<@Nullable Pixels>> DECODING = new HashMap<>();
	private static final Map<String, Texture> ICONS = new HashMap<>();
	private static final Map<String, int[]> SIZES = new HashMap<>();

	private ThirdPartyMods() {
	}

	/** The installed mods, A to Z by name (read once a session: mods don't change while the game runs). */
	static List<Entry> list() {
		List<Entry> known = listed;
		if (known != null) {
			return known;
		}
		List<Entry> out = new ArrayList<>();
		try {
			for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
				Entry e = entry(mod);
				if (e != null) {
					out.add(e);
				}
			}
		} catch (RuntimeException | LinkageError e) {
			com.flintclient.client.FlintLog.LOGGER.warn("Flint: couldn't list the installed mods for Third-party mods", e);
		}
		out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
		List<Entry> done = Collections.unmodifiableList(out);
		listed = done;
		return done;
	}

	private static @Nullable Entry entry(ModContainer mod) {
		ModMetadata meta = mod.getMetadata();
		String id = meta.getId();
		if (SKIP.contains(id) || "builtin".equals(meta.getType())) {
			return null;
		}
		try {
			if (mod.getContainingMod().isPresent()) {
				return null;
			}
		} catch (RuntimeException | LinkageError e) {
			// An older loader without nested-mod info: list it.
		}
		String name = meta.getName() == null || meta.getName().isBlank() ? id : meta.getName();
		String version = meta.getVersion() == null ? "" : plainVersion(meta.getVersion().getFriendlyString());
		String description = "";
		try {
			description = oneLine(meta.getDescription());
		} catch (RuntimeException | LinkageError e) {
			description = "";
		}
		Path icon = null;
		try {
			icon = meta.getIconPath(64).flatMap(mod::findPath).orElse(null);
		} catch (RuntimeException | LinkageError e) {
			icon = null;
		}
		return new Entry(id, name, description, version, icon, NOT_COMPATIBLE.get(id.toLowerCase(Locale.ROOT)));
	}

	/**
	 * QA tours only (MenuQa): adds a row for a mod Flint knows breaks it, so a capture shows the tag on a line where that mod
	 * can't load (with the mod's own one-line description, and no version: it isn't installed).
	 */
	static void addSample(String id, String name) {
		List<Entry> now = new ArrayList<>(list());
		now.removeIf(e -> e.id().equals(id));
		now.add(new Entry(id, name, "Record, relive and share your Minecraft experience", "", null, NOT_COMPATIBLE.get(id)));
		now.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
		listed = Collections.unmodifiableList(now);
	}

	/** How many there are with a known problem. */
	static int notCompatible() {
		int n = 0;
		for (Entry e : list()) {
			if (e.reason() != null) {
				n++;
			}
		}
		return n;
	}

	/**
	 * {@code e}'s icon, or null while it is still being read (on a worker) or when it has none. Uploaded once, on the render
	 * thread, the first frame after it was read; big icons are sampled smoothly, pixel-art sizes (32 or less) crisp.
	 */
	static @Nullable Texture icon(Entry e) {
		Texture known = ICONS.get(e.id());
		if (known != null) {
			return known;
		}
		Path path = e.iconPath();
		if (path == null) {
			return null;
		}
		CompletableFuture<@Nullable Pixels> job = DECODING.computeIfAbsent(e.id(), k -> CompletableFuture.supplyAsync(() -> read(path)));
		if (!job.isDone()) {
			return null;
		}
		Pixels pixels = job.getNow(null);
		if (pixels == null) {
			return null;
		}
		Texture texture = Texture.upload("thirdparty/" + e.id().replaceAll("[^a-z0-9_.-]", "_"), pixels.width(), pixels.height(),
			pixels.argb(), pixels.width() > 32);
		ICONS.put(e.id(), texture);
		SIZES.put(e.id(), new int[] {pixels.width(), pixels.height()});
		return texture;
	}

	/** The size of {@code e}'s uploaded icon ({width, height}), or null before it is. */
	static int @Nullable [] iconSize(Entry e) {
		return SIZES.get(e.id());
	}

	private static @Nullable Pixels read(Path path) {
		try {
			byte[] bytes = Files.readAllBytes(path);
			Pixels p = Images.decode(bytes);
			return p != null && p.width() > 0 && p.height() > 0 && p.width() <= 1024 && p.height() <= 1024 ? p : null;
		} catch (java.io.IOException | RuntimeException | LinkageError e) {
			return null;
		}
	}
}
