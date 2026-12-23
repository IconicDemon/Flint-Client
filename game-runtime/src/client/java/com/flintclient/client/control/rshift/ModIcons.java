package com.flintclient.client.control.rshift;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.platform.Images;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Pixels;

/**
 * Flint's own pixel-art mod icons: {@code assets/flintclient/textures/gui/modicons/<id>.png} in Flint's jar, one per mod (16 x 16,
 * drawn in Minecraft's style). A card uses the icon of its own key, else the first of its members' module ids that has one;
 * with none, the caller draws the card's real Minecraft item ({@link ItemArt}). So icons drop in as files, with no layout change.
 *
 * <p>An icon may instead be an alias to a vanilla item: {@code modicons/<id>.item}, a text file naming the item
 * ({@code minecraft:spyglass}); several names (one per line, or separated by spaces or commas) are tried in order, so a line
 * without the first (1.8.9 has no spyglass) takes the next. The item is drawn through the game's item renderer at the same
 * whole scale; when none of the names exists on this version, the PNG is used if there is one, else the card's own item.
 *
 * <p>Drawn at a whole multiple of their size only (3x a 16 px icon at about 48 px) with nearest sampling: never blurred, never
 * a fractional scale. Each picture is read and uploaded once, the first time it is drawn; a missing one is remembered as
 * missing. Render thread.
 */
final class ModIcons {
	private static final String FOLDER = "textures/gui/modicons/";
	private static final Icon MISSING = new Icon(null, 0, 0, null, null);
	private static final Map<String, Icon> LOADED = new HashMap<>();
	private static final Map<String, @Nullable Texture> MASKS = new HashMap<>();

	/** The grey an icon's accent pixels have when its mod is Off (baked into every {@code <id>.png}). */
	static final int OFF = 0xFF7D736D;

	/**
	 * A picture ({@code texture}) and/or the item names of an alias ({@code items}, null: none); {@code accent}, the picture's
	 * accent mask ({@code <id>_accent.png}, white where the theme accent goes when the mod is On), or null.
	 */
	private record Icon(@Nullable Texture texture, int width, int height, String @Nullable [] items, @Nullable Texture accent) {
	}

	/**
	 * The accent tint for a mod that is {@code on} (0 Off, 1 On; between while a tile animates): the Off grey eased to the
	 * theme's accent, or 0 (nothing drawn over the base) when Off.
	 */
	static int tint(float on) {
		return on <= 0.01F ? 0 : com.flintclient.client.ui.kit.ds.DsTheme.mix(OFF, com.flintclient.client.ui.kit.ds.DsTheme.ACCENT,
				Math.min(1, on)) | 0xFF000000;
	}

	/** The accent mask's name for picture {@code id}: a light-theme picture shares its base icon's mask. */
	static String maskName(String id) {
		String base = id.endsWith("_light") ? id.substring(0, id.length() - "_light".length()) : id;
		return base + "_accent";
	}

	/** The item an alias resolved to on this version (looked up once per icon), or {@link #NONE}. */
	private static final Map<Icon, Object> STACKS = new HashMap<>();
	private static final Object NONE = new Object();

	private ModIcons() {
	}

	/**
	 * Draws {@code mod}'s pixel-art icon centred on ({@code cx}, {@code cy}) (units), as large as a whole multiple of its size
	 * fits in {@code size} units; false when the mod has none (the caller then draws its item).
	 */
	static boolean draw(Canvas c, Catalog.Mod mod, float cx, float cy, float size) {
		Icon icon = find(mod);
		if (icon == null) {
			return false;
		}
		Object stack = stack(icon);
		if (stack != null) {
			int px = Math.max(16, (int) (c.px(size) / 16F) * 16);
			com.flintclient.client.platform.ItemPainter.item(c.frame(), stack, c.px(cx) - px / 2, c.px(cy) - px / 2, px, null, false);
			return true;
		}
		Texture texture = icon.texture();
		if (texture == null) {
			return false;
		}
		int room = c.px(size);
		int scale = Math.max(1, room / Math.max(icon.width(), icon.height()));
		int w = icon.width() * scale;
		int h = icon.height() * scale;
		c.texture(texture, c.px(cx) - w / 2, c.px(cy) - h / 2, w, h, icon.width(), icon.height(), 0xFFFFFFFF);
		return true;
	}

	/**
	 * Draws {@code mod}'s pixel-art icon centred on ({@code cx}, {@code cy}) (units) at the whole scale closest to {@code targetPx}
	 * physical pixels ({@link ItemArt#TILE_PX}: 3x a 16 px icon), nearest-neighbour; false when it has none.
	 */
	static boolean drawPx(Canvas c, Catalog.Mod mod, float cx, float cy, int targetPx) {
		return drawPx(c, mod, cx, cy, targetPx, 0);
	}

	/**
	 * As {@link #drawPx(Canvas, Catalog.Mod, float, float, int)}, then the icon's accent mask over it tinted {@code accent}
	 * (ARGB, {@link #tint}): the mod's On colour. 0 draws only the base, whose accent pixels are the Off grey.
	 */
	static boolean drawPx(Canvas c, Catalog.Mod mod, float cx, float cy, int targetPx, int accent) {
		Icon icon = find(mod);
		if (icon == null) {
			return false;
		}
		Object stack = stack(icon);
		if (stack != null) {
			int px = 16 * ItemArt.nearestScale(16, targetPx);
			com.flintclient.client.platform.ItemPainter.item(c.frame(), stack, c.px(cx) - px / 2, c.px(cy) - px / 2, px, null, false);
			return true;
		}
		Texture texture = icon.texture();
		if (texture == null) {
			return false;
		}
		int scale = ItemArt.nearestScale(Math.max(icon.width(), icon.height()), targetPx);
		int w = icon.width() * scale;
		int h = icon.height() * scale;
		int px = c.px(cx) - w / 2;
		int py = c.px(cy) - h / 2;
		c.texture(texture, px, py, w, h, icon.width(), icon.height(), 0xFFFFFFFF);
		Texture mask = icon.accent();
		if (mask != null && (accent >>> 24) != 0) {
			c.texture(mask, px, py, w, h, icon.width(), icon.height(), accent);
		}
		return true;
	}

	/** Whether {@code mod} has a pixel-art icon (or an item alias that exists on this version) in this jar. */
	static boolean has(Catalog.Mod mod) {
		Icon icon = find(mod);
		return icon != null && (icon.texture() != null || stack(icon) != null);
	}

	/** The first of an alias's items this version has, or null (no alias, or none of its names here). */
	private static @Nullable Object stack(Icon icon) {
		String[] names = icon.items();
		if (names == null) {
			return null;
		}
		Object known = STACKS.get(icon);
		if (known == null) {
			Object s = first(names);
			if (s == null && !listed) {
				// The item list may not be built yet: build it once, then look again.
				listed = true;
				try {
					com.flintclient.client.platform.Ids.items();
				} catch (RuntimeException | LinkageError e) {
					return null;
				}
				s = first(names);
			}
			if (s == null && !ItemArt.stacksReady()) {
				// The game can't make items yet (26.x's title screen before a world's data is loaded): not a miss, ask again later.
				// Remembering it was why Armor and Totem kept the stand-in glyph for the whole session.
				return null;
			}
			known = s != null ? s : NONE;
			STACKS.put(icon, known);
		}
		return known == NONE ? null : known;
	}

	/**
	 * Draws {@code mod}'s item alias ({@code <id>.item}: Armor's chestplate, Totem's totem) at the whole multiple of 16 pixels
	 * closest to {@code targetPx}; false when it has no alias or the item can't be drawn yet. For the older icon paths (settings
	 * search rows, list rows) that otherwise draw the pack's line icon.
	 */
	static boolean drawItem(Canvas c, Catalog.Mod mod, float cx, float cy, int targetPx) {
		Icon icon = find(mod);
		if (icon == null || icon.items() == null) {
			return false;
		}
		Object stack = stack(icon);
		if (stack == null) {
			return false;
		}
		int px = 16 * ItemArt.nearestScale(16, targetPx);
		com.flintclient.client.platform.ItemPainter.item(c.frame(), stack, c.px(cx) - px / 2, c.px(cy) - px / 2, px, null, false);
		return true;
	}

	private static boolean listed;

	private static @Nullable Object first(String[] names) {
		for (String name : names) {
			try {
				Object s = com.flintclient.client.platform.Ids.stack(name.contains(":") ? name : "minecraft:" + name);
				if (s != null && !com.flintclient.client.platform.ItemPainter.empty(s)) {
					return s;
				}
			} catch (RuntimeException | LinkageError e) {
				// Not an item on this line: the next name.
			}
		}
		return null;
	}

	/**
	 * Each mod's icon as found (looked up once: the grid asks for every tile every frame), or {@link #NOT_FOUND}; one map per
	 * theme kind, since a light theme may pick a different picture ({@link #names}).
	 */
	private static final java.util.IdentityHashMap<Catalog.Mod, Object> FOUND = new java.util.IdentityHashMap<>();
	private static final java.util.IdentityHashMap<Catalog.Mod, Object> FOUND_LIGHT = new java.util.IdentityHashMap<>();
	private static final Object NOT_FOUND = new Object();

	private static @Nullable Icon find(Catalog.Mod mod) {
		boolean light = com.flintclient.client.render.Palette.light();
		java.util.IdentityHashMap<Catalog.Mod, Object> found = light ? FOUND_LIGHT : FOUND;
		Object known = found.get(mod);
		if (known == null) {
			Icon icon = look(mod, light);
			found.put(mod, icon != null ? icon : NOT_FOUND);
			return icon;
		}
		return known == NOT_FOUND ? null : (Icon) known;
	}

	/**
	 * The pictures to try for icon {@code id}, in order. Line icons (white strokes with an ink outline) ship a light-theme
	 * variant, {@code <id>_light.png} (ink strokes, no outline), which light themes take first; everything else, and every dark
	 * theme, uses {@code <id>.png}.
	 */
	static String[] names(String id, boolean light) {
		return light ? new String[] { id + "_light", id } : new String[] { id };
	}

	/** The first of {@link #names}'s pictures that exists, or {@link #MISSING}. */
	private static Icon themed(String id, boolean light) {
		for (String name : names(id, light)) {
			Icon icon = icon(name);
			if (icon != MISSING) {
				return icon;
			}
		}
		return MISSING;
	}

	/**
	 * The card key's icon, else a member's, else the module's own; a module shown on its own (a member's page) takes the icon of
	 * the card that holds it, so it shows the same item as its tile.
	 */
	private static @Nullable Icon look(Catalog.Mod mod, boolean light) {
		Icon own = themed(mod.key(), light);
		if (own != MISSING) {
			return own;
		}
		for (ModuleDescriptor member : mod.members()) {
			Icon icon = themed(member.id(), light);
			if (icon != MISSING) {
				return icon;
			}
		}
		ModuleDescriptor module = mod.module();
		if (module != null) {
			Icon icon = themed(module.id(), light);
			if (icon != MISSING) {
				return icon;
			}
			Catalog.Mod card = Catalog.get().cardFor(module.id());
			if (card != null && card != mod) {
				Icon held = themed(card.key(), light);
				if (held != MISSING) {
					return held;
				}
			}
		}
		return null;
	}

	private static Icon icon(String id) {
		Icon known = LOADED.get(id);
		if (known != null) {
			return known;
		}
		Icon icon = MISSING;
		if (id.matches("[a-z0-9_.-]+")) {
			try {
				icon = load(id);
			} catch (IOException | RuntimeException | LinkageError e) {
				icon = MISSING;
			}
		}
		LOADED.put(id, icon);
		return icon;
	}

	private static Icon load(String id) throws IOException {
		String[] items = alias(id);
		byte[] bytes;
		try (InputStream in = ModIcons.class.getResourceAsStream("/assets/flintclient/" + FOLDER + id + ".png")) {
			if (in == null) {
				return items != null ? new Icon(null, 0, 0, items, null) : MISSING;
			}
			bytes = in.readAllBytes();
		}
		Pixels pixels = Images.decode(bytes);
		if (pixels == null || pixels.width() <= 0 || pixels.height() <= 0 || pixels.width() > 64 || pixels.height() > 64) {
			return items != null ? new Icon(null, 0, 0, items, null) : MISSING;
		}
		// Nearest sampling (smooth off): pixel art stays crisp at 2x and 3x.
		Texture texture = Texture.upload("modicons/" + id, pixels.width(), pixels.height(), pixels.argb(), false);
		return new Icon(texture, pixels.width(), pixels.height(), items, mask(id, pixels.width(), pixels.height()));
	}

	/** Picture {@code id}'s accent mask ({@link #maskName}), read and uploaded once; null when missing or not the picture's size. */
	private static @Nullable Texture mask(String id, int width, int height) {
		String name = maskName(id);
		if (MASKS.containsKey(name)) {
			return MASKS.get(name);
		}
		Texture texture = null;
		try (InputStream in = ModIcons.class.getResourceAsStream("/assets/flintclient/" + FOLDER + name + ".png")) {
			if (in != null) {
				Pixels pixels = Images.decode(in.readAllBytes());
				if (pixels != null && pixels.width() == width && pixels.height() == height) {
					texture = Texture.upload("modicons/" + name, width, height, pixels.argb(), false);
				}
			}
		} catch (IOException | RuntimeException | LinkageError e) {
			texture = null;
		}
		MASKS.put(name, texture);
		return texture;
	}

	/** {@code <id>.item}'s item names (lines, spaces or commas; "#" starts a comment), or null when there is no such file. */
	private static String @Nullable [] alias(String id) throws IOException {
		try (InputStream in = ModIcons.class.getResourceAsStream("/assets/flintclient/" + FOLDER + id + ".item")) {
			if (in == null) {
				return null;
			}
			java.util.List<String> names = new java.util.ArrayList<>();
			for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\R")) {
				int hash = line.indexOf('#');
				String body = hash >= 0 ? line.substring(0, hash) : line;
				for (String part : body.split("[\\s,]+")) {
					String name = part.trim().toLowerCase(java.util.Locale.ROOT);
					if (name.matches("[a-z0-9_.:/-]+")) {
						names.add(name);
					}
				}
			}
			return names.isEmpty() ? null : names.toArray(new String[0]);
		}
	}
}
