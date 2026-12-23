package com.flintclient.client.control.rshift;

import com.flintclient.client.platform.Ids;
import com.flintclient.client.platform.ItemPainter;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsTheme;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * The pictures of the 1.0.9 mod grid and Home (owner, 12-20: "a real icon that matches the mod name"): a real Minecraft item or
 * block, drawn by the game itself at a whole multiple of its 16 pixels (crisp, full colour), from the designer's mapping
 * ({@code redesign-109/direction-A/06-mods-v2.md}). Each picture names the modern item id and the 1.8.9 one; the first this
 * line has is drawn. Mods with no sensible item get a duotone Tabler glyph in a fixed hue (darkened on Ice Cream), and the glyph
 * also stands in while the game can't make items yet (26.x's title screen before a world's data is loaded). Render thread; the
 * table is made once, nothing is allocated per frame.
 */
final class ItemArt {
	/** One picture: an item ({@code modern}, {@code legacy} ids) or a glyph ({@code glyph} in {@code hue}). */
	record Pic(@Nullable String modern, @Nullable String legacy, DsIcon glyph, int hue) {
	}

	private static final int GREEN = 0xFF6FCF8F;
	private static final int GOLD = 0xFFE8B64C;
	private static final int BLUE = 0xFF6FA8E8;
	private static final int CYAN = 0xFF5FC4D0;
	private static final int VIOLET = 0xFFB49AE8;
	private static final int ORANGE = 0xFFE8995C;
	private static final int STEEL = 0xFF8FA3C4;
	private static final int TAN = 0xFFC9A77C;
	private static final int PINK = 0xFFE88FB4;
	private static final int DISCORD = 0xFF7D8CF2;

	private static final Map<String, Pic> BY_KEY = new HashMap<>();
	private static final Pic FALLBACK = new Pic(null, null, DsIcon.CUBE, STEEL);
	/** Whether the game's item list was read for {@link Ids#stack} (1.8.9 and 26.x need it once). */
	private static boolean listed;

	static {
		// The 1.0.9 group cards (mod-consolidation.md), then every single card of the reference list (06-mods-v2.md).
		item("stats", null, null, DsIcon.GAUGE, GREEN);
		item("position", "compass", "compass");
		item("clocktimers", "clock", "clock");
		item("textinfo", "oak_sign", "sign");
		item("playermodelgroup", "armor_stand", "armor_stand");
		item("minecrafthud", "glistering_melon_slice", "speckled_melon");
		item("armor", "diamond_chestplate", "diamond_chestplate");
		item("itemseffects", "potion", "potion");
		item("inputdisplay", "lever", "lever");
		item("combatstats", "blaze_powder", "blaze_powder");
		item("musicplayergroup", "music_disc_cat", "record_cat");
		item("viewmodel", "diamond_sword", "diamond_sword");
		item("crosshairgroup", "bow", "bow");
		item("hitfeedback", "spectral_arrow", "arrow");
		item("nametagsgroup", "name_tag", "name_tag");
		item("cameragroup", "ender_eye", "ender_eye");
		item("lighting", "glowstone", "glowstone");
		item("fogcustomizer", "cobweb", "web");
		item("skyweather", "sunflower", "double_plant");
		item("picture", "amethyst_shard", "prismarine_crystals");
		item("particles", "firework_rocket", "fireworks");
		item("droppeditems", "apple", "apple");
		item("playerlook", "leather_chestplate", "leather_chestplate");
		item("worldoverlays", "grass_block", "grass");
		item("maps", "map", "map");
		item("chat", "writable_book", "writable_book");
		item("streamermodegroup", "carved_pumpkin", "pumpkin");
		item("inventorygroup", "crafting_table", "crafting_table");
		item("capture", "item_frame", "item_frame");
		item("screens", "knowledge_book", "book");
		item("sounds", "note_block", "noteblock");
		item("fightcoach", "target", "arrow");
		item("hypixelgroup", null, null, DsIcon.SERVER_2, GOLD);

		item("animations", "iron_sword", "iron_sword");
		item("armorbar", "iron_chestplate", "iron_chestplate");
		item("armorstatus", "diamond_chestplate", "diamond_chestplate");
		item("attackindicator", "golden_sword", "golden_sword");
		item("autohidehud", "fermented_spider_eye", "fermented_spider_eye");
		item("autoperspective", "saddle", "saddle");
		item("autotext", "paper", "paper");
		item("backups", "barrel", "chest");
		item("blockindicator", "oak_log", "log");
		item("blockoverlay", "grass_block", "grass");
		item("bossbar", "nether_star", "nether_star");
		item("brightness", "glowstone", "glowstone");
		item("camera", "observer", "dispenser");
		item("colorsaturation", "magenta_dye", "dye");
		item("combodisplay", "blaze_powder", "blaze_powder");
		item("coordinates", "map", "map");
		item("cps", "redstone", "redstone");
		item("crosshair", "bow", "bow");
		item("customadvancementsscreen", "knowledge_book", "book");
		item("customchat", "writable_book", "writable_book");
		item("customf3", null, null, DsIcon.ADJUSTMENTS_HORIZONTAL, STEEL);
		item("customfog", "cobweb", "web");
		item("damageindicator", "stone_sword", "stone_sword");
		item("deathinfo", "bone", "bone");
		item("direction", "compass", "compass");
		item("dropprevention", "barrier", "barrier");
		item("elytras", "elytra", "feather");
		item("emotes", "player_head", "skull");
		item("fovchanger", "sugar", "sugar");
		item("fps", null, null, DsIcon.GAUGE, GREEN);
		item("glint", "enchanted_book", "enchanted_book");
		item("hearts", "glistering_melon_slice", "speckled_melon");
		item("hitbox", "glass", "glass");
		item("hitindicator", "spectral_arrow", "arrow");
		item("horses", "golden_horse_armor", "golden_horse_armor");
		item("hypixel", null, null, DsIcon.SERVER_2, GOLD);
		item("inventory", "crafting_table", "crafting_table");
		item("itemcounter", "iron_ingot", "iron_ingot");
		item("itemdespawn", "rotten_flesh", "rotten_flesh");
		item("iteminfo", "emerald", "emerald");
		item("itemphysic", "apple", "apple");
		item("jumpreset", "slime_ball", "slime_ball");
		item("keystrokes", "lever", "lever");
		item("lightleveloverlay", "torch", "torch");
		item("lootbeams", "diamond", "diamond");
		item("moboverlay", "zombie_spawn_egg", "spawn_egg");
		item("motionblur", "phantom_membrane", "ghast_tear");
		item("mousestrokes", "tripwire_hook", "tripwire_hook");
		item("nametags", "name_tag", "name_tag");
		item("nickhider", "carved_pumpkin", "pumpkin");
		item("packdisplay", "painting", "painting");
		item("perspective", "ender_eye", "ender_eye");
		item("ping", null, null, DsIcon.ANTENNA_BARS_5, GREEN);
		item("playermodel", "armor_stand", "armor_stand");
		item("playtime", "cake", "cake");
		item("potioneffects", "potion", "potion");
		item("reachdisplay", "fishing_rod", "fishing_rod");
		item("saturation", "cooked_beef", "cooked_beef");
		item("scoreboard", "oak_sign", "sign");
		item("screenshot", "item_frame", "item_frame");
		item("serveraddress", null, null, DsIcon.WORLD, BLUE);
		item("shieldstatus", "shield", null);
		item("shulkertooltips", "shulker_shell", null);
		item("snaplook", "ender_pearl", "ender_pearl");
		item("soundfilters", "note_block", "noteblock");
		item("speedmeter", "rabbit_foot", "rabbit_foot");
		item("stopwatch", null, null, DsIcon.STOPWATCH, ORANGE);
		item("subtitles", "bell", "noteblock");
		item("systemresources", null, null, DsIcon.CPU, VIOLET);
		item("tablist", "written_book", "written_book");
		item("teamtracker", "lead", "lead");
		item("tiertagger", "netherite_sword", "diamond_sword");
		item("time", "clock", "clock");
		item("timechanger", "sunflower", "double_plant");
		item("titletweaker", "oak_hanging_sign", "sign");
		item("tnttimer", "tnt", "tnt");
		item("togglesprint", "feather", "feather");
		item("tooltips", "book", "book");
		// 1.8.9 has no Totem of Undying: its golden apple, the life-saving item of that version, stands in.
		item("totem", "totem_of_undying", "golden_apple");
		item("tps", null, null, DsIcon.ACTIVITY, CYAN);
		item("uhcoverlay", "golden_apple", "golden_apple");
		item("itemcustomizer", "diamond_sword", "diamond_sword");
		item("voice", null, null, DsIcon.MICROPHONE, PINK);
		item("waypoints", "recovery_compass", "compass");
		item("weatherchanger", "water_bucket", "water_bucket");
		item("zoom", "spyglass", "golden_carrot");
		item("streamermode", null, null, DsIcon.BROADCAST, VIOLET);
		item("visualpolish", "amethyst_shard", "prismarine_crystals");
		item("musicplayer", "music_disc_cat", "record_cat");
		item("discord", null, null, DsIcon.BRAND_DISCORD, DISCORD);
		item("reconnect", null, null, DsIcon.REFRESH, CYAN);
		item("keybindsearch", null, null, DsIcon.KEYBOARD, TAN);
		item("uiscaling", null, null, DsIcon.ARROWS_MAXIMIZE, BLUE);

		// Home's tiles (no outline glyphs on Home, owner 12-20): Store, Cosmetics, Social, Library, Daily rewards.
		item("home.store", "emerald", "emerald");
		item("home.cosmetics", "leather_chestplate", "leather_chestplate");
		item("home.social", "player_head", "skull");
		item("home.library", "bookshelf", "bookshelf");
		item("home.rewards", "chest", "chest");
		item("home.mods", "crafting_table", "crafting_table");
		item("home.hud", "item_frame", "item_frame");
		item("home.profile", "name_tag", "name_tag");
	}

	private ItemArt() {
	}

	private static void item(String key, @Nullable String modern, @Nullable String legacy) {
		BY_KEY.put(key, new Pic(modern, legacy, DsIcon.CUBE, STEEL));
	}

	private static void item(String key, @Nullable String modern, @Nullable String legacy, DsIcon glyph, int hue) {
		BY_KEY.put(key, new Pic(modern, legacy, glyph, hue));
	}

	/** The picture for a card (or a Home tile key); the cube glyph for one with no entry. */
	static Pic of(String key) {
		Pic p = BY_KEY.get(key);
		return p != null ? p : FALLBACK;
	}

	/** Whether {@code key} (a card or Home key) has its own picture here. */
	static boolean has(String key) {
		return BY_KEY.containsKey(key);
	}

	/** Whether it is a glyph by design (not an item). */
	static boolean glyph(Pic p) {
		return p.modern() == null && p.legacy() == null;
	}

	/** Each picture's stack, made once (a new stack every frame for every tile was most of the grid's garbage). */
	private static final java.util.IdentityHashMap<Pic, Object> STACKS = new java.util.IdentityHashMap<>();
	private static final Object NO_STACK = new Object();

	/** The stack to draw for {@code p} on this line, or null (a glyph, or the game can't make items yet). */
	private static @Nullable Object stack(Pic p) {
		if (glyph(p)) {
			return null;
		}
		Object known = STACKS.get(p);
		if (known != null) {
			return known == NO_STACK ? null : known;
		}
		Object s = made(p);
		// Only a found stack, or a miss once the item list is built and the game can make items, is remembered (early frames,
		// and 26.x's title screen before a world's data is loaded, come before items exist: a miss there isn't one).
		if (s != null || (listed && stacksReady())) {
			STACKS.put(p, s != null ? s : NO_STACK);
		}
		return s;
	}

	/**
	 * Whether the game can make item stacks now (stone, which every line has, can be made): until then a missing item isn't
	 * missing, the game just can't make any yet (26.x's title screen before a world's data is loaded).
	 */
	static boolean stacksReady() {
		try {
			return Ids.stack("minecraft:stone") != null;
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	private static @Nullable Object made(Pic p) {
		Object s = find(p);
		if (s == null && !listed) {
			listed = true;
			try {
				Ids.items();
			} catch (RuntimeException | LinkageError e) {
				return null;
			}
			s = find(p);
		}
		return s;
	}

	private static @Nullable Object find(Pic p) {
		Object s = null;
		String modern = p.modern();
		if (modern != null) {
			s = Ids.stack("minecraft:" + modern);
		}
		String legacy = p.legacy();
		if (s == null && legacy != null) {
			s = Ids.stack("minecraft:" + legacy);
		}
		return s;
	}

	/**
	 * Draws {@code p} centred on ({@code cx}, {@code cy}) (units), about {@code size} units square: the item at the largest whole
	 * multiple of 16 pixels that fits, else the glyph (filled at 30 % under its outline) in its hue.
	 */
	static void draw(Canvas c, Pic p, float cx, float cy, float size) {
		Object s = null;
		try {
			s = stack(p);
		} catch (RuntimeException | LinkageError e) {
			s = null;
		}
		if (s != null && !ItemPainter.empty(s)) {
			int px = Math.max(16, (int) (c.px(size) / 16F) * 16);
			ItemPainter.item(c.frame(), s, c.px(cx) - px / 2, c.px(cy) - px / 2, px, null, false);
			return;
		}
		int hue = DsTheme.light() ? DsTheme.mix(p.hue(), 0xFF000000, 0.28F) : p.hue();
		float g = size * 0.875F;
		DsIcons.drawCentered(c, p.glyph(), cx, cy, g, hue);
	}

	/**
	 * The items whose own flat texture ({@code minecraft:textures/item/<id>.png}) stands in while the game can't make item
	 * stacks (26.x's title screen before a world's data is loaded): Armor's chestplate and Totem's totem (owner 12-21: "use the
	 * real totem icon and the real armor icon"). Only these two, whose item picture is exactly that one texture.
	 */
	static final java.util.Set<String> FLAT_TEXTURES = java.util.Set.of("totem_of_undying", "diamond_chestplate");

	/** The flat item texture to draw for {@code p} while stacks can't be made, or null (none, or stacks work). Pure but for the game. */
	static @Nullable String flatTexture(@Nullable String modern) {
		return modern != null && FLAT_TEXTURES.contains(modern) ? "textures/item/" + modern + ".png" : null;
	}

	/**
	 * Draws {@code p}'s item texture from the running game (its own file, through the game's texture manager) centred on
	 * ({@code cx}, {@code cy}) at {@code px} physical pixels, as the stack would be; false when it has none or stacks work.
	 */
	static boolean drawTexture(Canvas c, Pic p, float cx, float cy, int px) {
		String path = flatTexture(p.modern());
		if (path == null || stacksReady()) {
			return false;
		}
		try {
			ItemPainter.texture(c.frame(), ItemPainter.sprite(path), c.px(cx) - px / 2, c.px(cy) - px / 2, px, px);
			return true;
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	/** A mod card's icon at 1080p, in physical pixels: 3x a 16 px picture (48 px, the owner's reference size). */
	static final int TILE_PX = 48;
	/** The mod page header's icon at 1080p: 4x (64 px). */
	static final int HEADER_PX = 64;

	/**
	 * A tile icon's largest size at {@code unitScale} pixels a unit: 1.5 whole 16 px steps a unit (48 at 1080p, 32 at 720p, 96
	 * at 4K), so it grows with the window and never draws at a fraction.
	 */
	static int tilePx(float unitScale) {
		return 16 * Math.max(1, Math.round(unitScale * 1.5F));
	}

	/** A mod page header icon's largest size: 2 whole 16 px steps a unit (64 at 1080p, 128 at 4K). */
	static int headerPx(float unitScale) {
		return 16 * Math.max(1, Math.round(unitScale * 2));
	}

	/**
	 * The icon size for a {@code boxPx} box: the largest whole multiple of 16 pixels inside it, at most {@code maxPx} (48 in a
	 * tile at 1080p, 32 at 720p and below), so a small window never draws an icon over the name under it.
	 */
	static int fitPx(int boxPx, int maxPx) {
		return Math.min(maxPx, 16 * Math.max(1, boxPx / 16));
	}

	/** The whole multiple of {@code artPx} closest to {@code targetPx} (at least 1x): an icon is never scaled by a fraction. */
	static int nearestScale(int artPx, int targetPx) {
		return Math.max(1, Math.round(targetPx / (float) Math.max(1, artPx)));
	}

	/**
	 * Draws {@code p} centred on ({@code cx}, {@code cy}) (units) at the whole multiple of 16 physical pixels closest to
	 * {@code targetPx} ({@link #TILE_PX}, {@link #HEADER_PX}), else the glyph at that size.
	 */
	static void drawPx(Canvas c, Pic p, float cx, float cy, int targetPx) {
		Object s = null;
		try {
			s = stack(p);
		} catch (RuntimeException | LinkageError e) {
			s = null;
		}
		int px = 16 * nearestScale(16, targetPx);
		if (s != null && !ItemPainter.empty(s)) {
			ItemPainter.item(c.frame(), s, c.px(cx) - px / 2, c.px(cy) - px / 2, px, null, false);
			return;
		}
		if (drawTexture(c, p, cx, cy, px)) {
			return;
		}
		int hue = DsTheme.light() ? DsTheme.mix(p.hue(), 0xFF000000, 0.28F) : p.hue();
		DsIcons.drawCentered(c, p.glyph(), cx, cy, px / c.unitScale() * 0.875F, hue);
	}
}
