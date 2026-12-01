package com.flintclient.client.control.model.mods;

import com.flintclient.client.control.hud.Anchor;
import com.flintclient.client.control.hud.HudPlacement;
import com.flintclient.client.control.model.BoolSetting;
import com.flintclient.client.control.model.BoxStyle;
import com.flintclient.client.control.model.Category;
import com.flintclient.client.control.model.IconId;
import com.flintclient.client.control.model.IntSetting;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleDescriptor.Requirement;
import com.flintclient.client.control.model.OptionSetting;
import com.flintclient.client.control.model.RgbSetting;
import com.flintclient.client.control.model.TextSetting;
import java.util.List;

/**
 * Small HUD elements added in 1.0.5: your laptop's battery, a text of your own, the chunks and entities the game holds, the
 * weather, the room over your head, a decorative shape and a clock face. Each is off until switched on, and draws through the
 * shared HUD views like every other module.
 */
public final class ExtraHudMods {
	private ExtraHudMods() {
	}

	/** Your computer's battery charge (hidden on a computer without one). */
	public static final class Battery {
		public static final String ID = "battery";
		public static final BoxStyle STYLE = new BoxStyle(70, 13);
		public static final BoolSetting LABEL = new BoolSetting("showLabel", "Show label", "\"Battery 80%\" instead of \"80%\"", true);
		public static final BoolSetting CHARGING = new BoolSetting("showCharging", "Show charging", "Adds \"charging\" while plugged in", true);
		public static final IntSetting LOW_AT = new IntSetting("lowAt", "Low below", "The charge turns the low color under this", 20, 0, 100, 5,
			"%");
		public static final RgbSetting LOW_COLOR = new RgbSetting("lowColor", "Low color", null, 0xFF5555);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Battery", "Show your laptop's battery charge")
			.keywords("battery", "laptop", "charge", "power").icon(IconId.GAUGE).category(Category.UTILITY)
			.section("General", LABEL, CHARGING, LOW_AT, LOW_COLOR).section(STYLE.section("Style")).section(STYLE.detailSection()).style(STYLE)
			.hud(HudPlacement.of(Anchor.TOP_LEFT, 4, 160))
			.note("Read from your computer every few seconds (Windows and Linux). A computer without a battery shows nothing.").build();
	}

	/** A line (or a few) of your own text. */
	public static final class CustomText {
		public static final String ID = "custom_text";
		public static final BoxStyle STYLE = new BoxStyle(80, 13);
		public static final TextSetting TEXT = new TextSetting("text", "Text", "Write \\n for a new line", "Your text here", 200);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Custom Text", "Put your own text on the HUD")
			.keywords("text", "label", "custom", "note").icon(IconId.GAUGE).category(Category.UTILITY)
			.section("General", TEXT).section(STYLE.section("Style")).section(STYLE.detailSection()).style(STYLE)
			.hud(HudPlacement.of(Anchor.TOP_LEFT, 4, 175)).build();
	}

	/** How many chunks the game holds, as F3's "C:" line counts them. */
	public static final class ChunkCounter {
		public static final String ID = "chunk_counter";
		public static final BoxStyle STYLE = new BoxStyle(70, 13);
		public static final BoolSetting LABEL = new BoolSetting("showLabel", "Show label", "\"Chunks 441\" instead of \"441\"", true);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Chunk Counter", "Show how many chunks are loaded")
			.keywords("chunks", "loaded", "render distance", "f3").icon(IconId.GAUGE).category(Category.PERFORMANCE)
			.section(STYLE.section("Style", LABEL)).section(STYLE.detailSection()).style(STYLE)
			.hud(HudPlacement.of(Anchor.TOP_LEFT, 4, 190)).needs(Requirement.WORLD).build();
	}

	/** How many entities the game holds, as F3 counts them. */
	public static final class EntityCounter {
		public static final String ID = "entity_counter";
		public static final BoxStyle STYLE = new BoxStyle(70, 13);
		public static final BoolSetting LABEL = new BoolSetting("showLabel", "Show label", "\"Entities 57\" instead of \"57\"", true);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Entity Counter", "Show how many entities are loaded")
			.keywords("entities", "mobs", "count", "f3", "lag").icon(IconId.GAUGE).category(Category.PERFORMANCE)
			.section(STYLE.section("Style", LABEL)).section(STYLE.detailSection()).style(STYLE)
			.hud(HudPlacement.of(Anchor.TOP_LEFT, 4, 205)).needs(Requirement.WORLD).build();
	}

	/** The world's weather: clear, rain or a thunderstorm. */
	public static final class Weather {
		public static final String ID = "weather_display";
		public static final BoxStyle STYLE = new BoxStyle(70, 13);
		public static final BoolSetting LABEL = new BoolSetting("showLabel", "Show label", "\"Weather Rain\" instead of \"Rain\"", false);
		public static final BoolSetting COLORS = new BoolSetting("weatherColors", "Weather colors", "Blue for rain, purple for thunder", true);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Weather", "Show the weather in your world")
			.keywords("weather", "rain", "thunder", "storm").icon(IconId.GAUGE).category(Category.WORLD)
			.section(STYLE.section("Style", LABEL, COLORS)).section(STYLE.detailSection()).style(STYLE)
			.hud(HudPlacement.of(Anchor.TOP_LEFT, 4, 220)).needs(Requirement.WORLD)
			.note("The weather the server says it is, whatever Weather Changer shows you.").build();
	}

	/** How many free blocks are over your head (a jump in a one-block tunnel, a ceiling in parkour). */
	public static final class BlockAbove {
		public static final String ID = "block_above";
		public static final BoxStyle STYLE = new BoxStyle(70, 13);
		public static final IntSetting RANGE = new IntSetting("range", "Range", "How far up it looks", 10, 1, 32, 1, " blocks");
		public static final BoolSetting LABEL = new BoolSetting("showLabel", "Show label", "\"Above 3\" instead of \"3\"", true);
		public static final BoolSetting HIDE_CLEAR = new BoolSetting("hideWhenClear", "Hide when clear", "Nothing within range: shows nothing",
			false);
		public static final IntSetting WARN_AT = new IntSetting("warnAt", "Warn at", "Turns the warn color at this many blocks or fewer", 1, 0,
			10, 1, " blocks");
		public static final RgbSetting WARN_COLOR = new RgbSetting("warnColor", "Warn color", null, 0xFF5555);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Block Above", "Show the room over your head")
			.keywords("block above", "ceiling", "head", "parkour").icon(IconId.GAUGE).category(Category.WORLD)
			.section("General", RANGE, HIDE_CLEAR, WARN_AT, WARN_COLOR).section(STYLE.section("Style", LABEL)).section(STYLE.detailSection())
			.style(STYLE).hud(HudPlacement.of(Anchor.TOP_LEFT, 4, 235)).needs(Requirement.WORLD)
			.note("Free blocks between your head and the first block you'd bump into; a dash when nothing is in range.").build();
	}

	/** A plain shape to frame or underline other HUD elements. */
	public static final class Shape {
		public static final String ID = "hud_shape";
		public static final OptionSetting KIND = new OptionSetting("shape", "Shape", null, 0, "rectangle", "Rectangle", "circle", "Circle");
		public static final IntSetting WIDTH = new IntSetting("width", "Width", null, 60, 2, 400, 1, "");
		public static final IntSetting HEIGHT = new IntSetting("height", "Height", "A circle uses the width", 20, 2, 400, 1, "");
		public static final IntSetting RADIUS = new IntSetting("cornerRadius", "Corner radius", null, 0, 0, 40, 1, "");
		public static final RgbSetting COLOR = new RgbSetting("color", "Color", null, 0x000000);
		public static final IntSetting OPACITY = new IntSetting("opacity", "Opacity", null, 50, 0, 100, 1, "%");
		public static final BoolSetting BORDER = new BoolSetting("border", "Border", false);
		public static final RgbSetting BORDER_COLOR = new RgbSetting("borderColor", "Border color", null, 0xFFFFFF);
		public static final IntSetting BORDER_WIDTH = new IntSetting("borderThickness", "Border thickness", null, 1, 1, 8, 1, "");
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Shape", "A rectangle or circle on the HUD")
			.keywords("shape", "rectangle", "circle", "decor", "background").icon(IconId.GAUGE).category(Category.VISUAL)
			.section("Shape", KIND, WIDTH, HEIGHT, RADIUS).section("Colors", COLOR, OPACITY, BORDER, BORDER_COLOR, BORDER_WIDTH)
			.hud(HudPlacement.of(Anchor.CENTER, 0, -60)).build();
	}

	/** The time as a clock face with hands. */
	public static final class AnalogClock {
		public static final String ID = "analog_clock";
		public static final IntSetting SIZE = new IntSetting("size", "Size", null, 40, 20, 120, 2, "");
		public static final BoolSetting WORLD_TIME = new BoolSetting("worldTime", "World time", "The world's time of day instead of your clock's",
			false);
		public static final BoolSetting SECONDS = new BoolSetting("secondHand", "Second hand", true);
		public static final BoolSetting MARKS = new BoolSetting("hourMarks", "Hour marks", true);
		public static final RgbSetting FACE = new RgbSetting("faceColor", "Face color", null, 0x000000);
		public static final IntSetting FACE_OPACITY = new IntSetting("faceOpacity", "Face opacity", null, 50, 0, 100, 1, "%");
		public static final RgbSetting HANDS = new RgbSetting("handColor", "Hand color", null, 0xFFFFFF);
		public static final RgbSetting SECOND_COLOR = new RgbSetting("secondColor", "Second hand color", null, 0xFF5555);
		public static final BoolSetting BORDER = new BoolSetting("border", "Border", true);
		public static final RgbSetting BORDER_COLOR = new RgbSetting("borderColor", "Border color", null, 0xFFFFFF);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Analog Clock", "Show the time as a clock face")
			.keywords("clock", "analog", "time", "watch").icon(IconId.GAUGE).category(Category.UTILITY)
			.section("Clock", SIZE, WORLD_TIME, SECONDS, MARKS).section("Colors", FACE, FACE_OPACITY, HANDS, SECOND_COLOR, BORDER, BORDER_COLOR)
			.hud(HudPlacement.of(Anchor.TOP_RIGHT, 4, 160)).build();
	}

	/** What your ender chest held when you last opened it on this server. */
	public static final class EnderChest {
		public static final String ID = "ender_chest";
		public static final BoolSetting BACKGROUND = new BoolSetting("showBackground", "Show background", "A panel behind the slots", true);
		public static final BoolSetting SHOW_EMPTY = new BoolSetting("showEmpty", "Show when empty", "Also while the ender chest is empty", false);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Ender Chest", "Show what's in your ender chest")
			.keywords("ender chest", "storage", "items", "tracker").icon(IconId.GAUGE).category(Category.UTILITY)
			.section("General", BACKGROUND, SHOW_EMPTY).hud(HudPlacement.of(Anchor.LEFT, 4, 0)).needs(Requirement.WORLD)
			.note("Open your ender chest once on a server and it shows here until you leave; it updates each time you open it.").build();
	}

	/** Your skin's face (with its hat layer). */
	public static final class PlayerHead {
		public static final String ID = "player_head";
		public static final IntSetting SIZE = new IntSetting("size", "Size", null, 24, 8, 96, 2, "");
		public static final BoolSetting NAME = new BoolSetting("showName", "Show name", "Your name beside the face", false);
		public static final RgbSetting NAME_COLOR = new RgbSetting("nameColor", "Name color", null, 0xFFFFFF);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Player Head", "Show your skin's face on the HUD")
			.keywords("head", "face", "skin", "avatar").icon(IconId.GAUGE).category(Category.VISUAL)
			.section("General", SIZE, NAME, NAME_COLOR).hud(HudPlacement.of(Anchor.TOP_LEFT, 4, 250)).build();
	}

	/** The line being sung in the song Music Player shows, from LRCLIB's synced lyrics. */
	public static final class Lyrics {
		public static final String ID = "lyrics";
		public static final BoxStyle STYLE = new BoxStyle(160, 13);
		public static final BoolSetting NEXT = new BoolSetting("showNext", "Show next line", "The line that comes next, dimmed", true);
		public static final RgbSetting NEXT_COLOR = new RgbSetting("nextColor", "Next line color", null, 0x9A9A9A);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Lyrics", "Show the lyrics of the song playing")
			.keywords("lyrics", "song", "music", "karaoke").icon(IconId.GAUGE).category(Category.UTILITY)
			.section("General", NEXT, NEXT_COLOR).section(STYLE.section("Style")).section(STYLE.detailSection()).style(STYLE)
			.hud(HudPlacement.of(Anchor.BOTTOM, 0, 80))
			.note("For the song Music Player shows (from the Flint app). The song's title, artist, album and length are sent to LRCLIB "
				+ "(lrclib.net, free, no account) to find its timed lyrics; songs it doesn't have show nothing.").build();
	}

	/** This batch, for the registry. */
	public static List<ModuleDescriptor> all() {
		return List.of(Battery.DESCRIPTOR, CustomText.DESCRIPTOR, ChunkCounter.DESCRIPTOR, EntityCounter.DESCRIPTOR, Weather.DESCRIPTOR,
			BlockAbove.DESCRIPTOR, Shape.DESCRIPTOR, AnalogClock.DESCRIPTOR, EnderChest.DESCRIPTOR, PlayerHead.DESCRIPTOR, Lyrics.DESCRIPTOR);
	}
}
