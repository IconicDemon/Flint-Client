package com.flintclient.client.control.model.mods;

import com.flintclient.client.control.hud.Anchor;
import com.flintclient.client.control.hud.HudPlacement;
import com.flintclient.client.control.model.BoolSetting;
import com.flintclient.client.control.model.Category;
import com.flintclient.client.control.model.IconId;
import com.flintclient.client.control.model.IntSetting;
import com.flintclient.client.control.model.KeySetting;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.OptionSetting;
import com.flintclient.client.control.model.RgbSetting;
import com.flintclient.client.control.model.SettingDescriptor;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

/**
 * Music Player: what Spotify, Apple Music or any other app is playing on this computer, on the HUD (album art, the song,
 * the artist, the time and a progress bar) with its previous, play/pause and next buttons, and keys for them. The music is
 * read from Windows' own media controls by the Flint app ({@code control.feature.NowPlaying}); Flint connects to no music
 * service. Drawn in the profile's HUD look (its style, panel, border and text) unless its own colours say otherwise, on every
 * Minecraft line.
 *
 * <p>Its page (Flint 1.0.5 round 11): when it shows, what the card holds, its size, its colours (accent, background, text),
 * its animation and its keys, with the HUD style's finer look folded at the end. Older files keep their look: the two hide
 * switches become {@link #SHOW}, the one {@code colors} choice becomes {@link #ACCENT} and {@link #TEXT} ({@link #migrate}).
 */
public final class MusicMods {
	private MusicMods() {
	}

	public static final class MusicPlayer {
		public static final String ID = "music_player";

		/** When the card is on the HUD: always (it says so when nothing plays), while a song is loaded, or only while it plays. */
		public static final OptionSetting SHOW = new OptionSetting("show", "Show the player",
			"Always says so when nothing plays; With a song hides it until something plays; While playing also hides it when paused", 1,
			"always", "Always", "song", "With a song", "playing", "While playing");
		public static final int SHOW_ALWAYS = 0;
		public static final int SHOW_WITH_SONG = 1;
		public static final int SHOW_WHILE_PLAYING = 2;
		public static final BoolSetting MUSIC_ONLY = new BoolSetting("musicAppsOnly", "Music apps only",
			"Only Spotify, Apple Music and other music players; browsers and video apps are left out", false);

		public static final BoolSetting ALBUM_ART = new BoolSetting("albumArt", "Album art", true);
		public static final BoolSetting ARTIST = new BoolSetting("artist", "Artist", true);
		public static final BoolSetting APP = new BoolSetting("appName", "App name", "Which app is playing (Spotify), after the artist", false);
		public static final BoolSetting PROGRESS = new BoolSetting("progressBar", "Progress bar", "With chat open, click it to move in the song",
			true);
		public static final BoolSetting TIMES = new BoolSetting("times", "Song time", "Time played and the song's length", true);
		public static final BoolSetting BUTTONS = new BoolSetting("buttons", "Buttons",
			"Previous, play/pause and next; with chat open, click them", true);
		public static final BoolSetting SCROLL = new BoolSetting("scrollTitle", "Scroll long titles", "Off, a long title ends in …", true);
		public static final IntSetting WIDTH = new IntSetting("width", "Card width", "At the HUD's 1× size", 150, 110, 260, 2, "");
		/** The album art's side as a share of the text beside it (100%: as tall as the text, as before). */
		public static final IntSetting ART_SIZE = new IntSetting("albumArtSize", "Album art size", "100% is as tall as the text beside it", 100, 60,
			160, 5, "%");
		public static final IntSetting BAR_THICKNESS = new IntSetting("progressBarThickness", "Bar thickness", null, 2, 1, 4, 1, "");
		/** The card's corners in HUD units; Style (-1) keeps the HUD style's own (Flint's soft corners, Classic's square ones). */
		public static final IntSetting CORNER_RADIUS = new IntSetting("cornerRadius", "Corner radius", "Style keeps the HUD style's own corners",
			-1, -1, 12, 1, "").named(-1, "Style");
		public static final BoolSetting DIM_PAUSED = new BoolSetting("dimWhenPaused", "Dim while paused",
			"The card softens while the song is paused", true);

		/** How the card moves: Smooth glides gently (fades, the title, the bar, colours), Quick is snappier, Off shows changes at once. */
		public static final OptionSetting MOTION = new OptionSetting("motion", "Animation",
			"Smooth glides gently; Quick is snappier; Off shows every change at once", 0, "calm", "Smooth", "snappy", "Quick", "off", "Off");
		public static final int MOTION_CALM = 0;
		public static final int MOTION_SNAPPY = 1;
		public static final int MOTION_OFF = 2;

		/** The bar's and the lit buttons' colour: the HUD style's accent, one taken from the album art, or {@link #PROGRESS_COLOR}. */
		public static final OptionSetting ACCENT = new OptionSetting("accent", "Accent",
			"The progress bar and the buttons under the pointer", 0, "style", "HUD style", "art", "Album art", "custom", "Custom");
		public static final int ACCENT_STYLE = 0;
		public static final int ACCENT_ART = 1;
		public static final int ACCENT_CUSTOM = 2;
		public static final RgbSetting PROGRESS_COLOR = new RgbSetting("progressBarColor", "Accent color", null, 0xE7962F);
		/** The text's colours: the HUD style's (its text and softer text), or the three below. */
		public static final OptionSetting TEXT = new OptionSetting("textColors", "Text", "HUD style uses the HUD's text colours", 0, "style",
			"HUD style", "custom", "Custom");
		public static final int TEXT_STYLE = 0;
		public static final int TEXT_CUSTOM = 1;
		public static final RgbSetting TITLE_COLOR = new RgbSetting("songNameColor", "Song name color", "And the buttons", 0xFFFFFF);
		public static final RgbSetting ARTIST_COLOR = new RgbSetting("artistNameColor", "Artist color", null, 0x8B969B);
		public static final RgbSetting TIME_COLOR = new RgbSetting("durationColor", "Time color", null, 0x8B969B);

		/** The accent swatches the page offers (after HUD style and Album art): Flint orange, white and six clear hues. */
		public static final int[] ACCENT_SWATCHES = {0xFF8139, 0xFFFFFF, 0x1ED760, 0x4FC3F7, 0x5B8CFF, 0xA88BFF, 0xFF5FA2, 0xFFD54A};
		public static final String[] ACCENT_SWATCH_NAMES = {"Flint orange", "White", "Green", "Sky", "Blue", "Violet", "Pink", "Gold"};

		/**
		 * The player's look: the Flint card (the HUD look, as before: the default, so older files keep it) or one of the island
		 * themes from the owner's Spotify Island mod (Dynamic Island, Liquid Glass, Tinted Glass, Graphite): a pill that is tiny
		 * (cover and equalizer) and opens into the full player (cover, song, artist, times, bar, previous/play/next).
		 */
		public static final OptionSetting THEME = new OptionSetting("theme", "Theme",
			"Flint card follows the HUD look; the island themes are a pill that opens for a new song", 0, "card", "Flint card", "island",
			"Dynamic Island", "liquid", "Liquid Glass", "tinted", "Tinted Glass", "graphite", "Graphite");
		public static final int THEME_CARD = 0;
		public static final int THEME_DYNAMIC_ISLAND = 1;
		public static final int THEME_LIQUID_GLASS = 2;
		public static final int THEME_TINTED_GLASS = 3;
		public static final int THEME_GRAPHITE = 4;
		/**
		 * An island's size: Open (the full player: cover, song, artist, times, bar, buttons; the default, round 13: the owner found the
		 * tiny pill missing most of it), Auto (open on a new song, a press, a theme change or with chat open, tiny otherwise), or
		 * always tiny. A new id: files that saved the round-11 Auto default ("islandSize") start on Open.
		 */
		public static final OptionSetting ISLAND = new OptionSetting("islandView", "Island",
			"Open is the full player; Auto opens on a new song, a key press or with chat open, then goes tiny; Tiny keeps the cover and bars",
			0, "open", "Open", "auto", "Auto", "tiny", "Tiny");
		public static final int ISLAND_OPEN = 0;
		public static final int ISLAND_AUTO = 1;
		public static final int ISLAND_TINY = 2;
		public static final IntSetting OPEN_FOR = new IntSetting("islandOpenSeconds", "Open for", "How long Auto stays open on a new song", 4,
			1, 10, 1, " s");
		public static final BoolSetting EQUALIZER = new BoolSetting("equalizer", "Equalizer bars",
			"Bars that move with the song, in the cover's colour", true);

		/** Whether {@code module} draws an island theme (not the Flint card). */
		public static boolean island(ModuleState module) {
			return module.option(THEME) != THEME_CARD;
		}

		public static final KeySetting PLAY_PAUSE_KEY =new KeySetting("playPauseKey", "Play/pause", null, KeySetting.NONE);
		public static final KeySetting NEXT_KEY = new KeySetting("skipKey", "Next song", null, KeySetting.NONE);
		public static final KeySetting PREVIOUS_KEY = new KeySetting("previousKey", "Previous song", null, KeySetting.NONE);
		public static final KeySetting FORWARD_KEY = new KeySetting("forwardKey", "Skip ahead", "Jumps ahead in the song", KeySetting.NONE);
		public static final KeySetting BACK_KEY = new KeySetting("backKey", "Skip back", "Jumps back in the song", KeySetting.NONE);
		public static final IntSetting SEEK_STEP = new IntSetting("seekStep", "Skip by", "How far Skip ahead and Skip back go", 10, 5, 30, 5, " s");

		/** The keys, in the order the game reads them: play/pause, skip, previous, forward, rewind. */
		public static final KeySetting[] KEYS = {PLAY_PAUSE_KEY, NEXT_KEY, PREVIOUS_KEY, FORWARD_KEY, BACK_KEY};

		/** Settings of older files that these replaced: never written again, removed on the next save. */
		public static final java.util.List<String> RETIRED = java.util.List.of("hideWhenIdle", "hideWhenPaused", "colors", "islandSize");

		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Music Player", "Your music on the HUD, with its controls")
			.keywords("music", "spotify", "apple music", "media", "song", "now playing").icon(IconId.GAUGE).category(Category.UTILITY)
			// 1.0.8: what most players change is open (the player, what the card shows, its look, the three keys); the island
			// themes' options and the fine detail fold (the Right Shift page, rshift/catalog.json, groups them the same way).
			.section("Player", THEME, SHOW, MUSIC_ONLY)
			.section("On the card", ALBUM_ART, ARTIST, PROGRESS, TIMES, BUTTONS)
			.section("Look", WIDTH, ACCENT, PROGRESS_COLOR, DIM_PAUSED)
			.section("Keys", PLAY_PAUSE_KEY, NEXT_KEY, PREVIOUS_KEY)
			.advanced("Island themes", ISLAND, OPEN_FOR, EQUALIZER)
			.advanced("Advanced", APP, SCROLL, ART_SIZE, BAR_THICKNESS, CORNER_RADIUS, MOTION, TEXT, TITLE_COLOR, ARTIST_COLOR, TIME_COLOR,
				FORWARD_KEY, BACK_KEY, SEEK_STEP)
			.hud(HudPlacement.of(Anchor.TOP_LEFT, 4, 104))
			.note("Shows what your computer's media controls are playing: Spotify, Apple Music, a browser or any other app. Flint doesn't "
				+ "connect to a music service. Needs Windows and Minecraft started from the Flint app. With chat open, click the buttons, "
				+ "or the bar to move in the song.")
			.build();

		private MusicPlayer() {
		}

		/** Whether the HUD shows the card now: by {@link #SHOW}, with a song loaded ({@code track}) that is {@code playing} or not. */
		public static boolean shown(ModuleState module, boolean track, boolean playing) {
			int show = module.option(SHOW);
			return track ? show != SHOW_WHILE_PLAYING || playing : show == SHOW_ALWAYS;
		}

		/**
		 * An older file's settings read into the new ones, when the file has none of the new ones yet: "Hide when paused" on is
		 * While playing, else "Hide when nothing plays" off is Always (the default, With a song, otherwise); {@code colors} Style,
		 * Album art or Custom becomes the same accent, with the text Custom only where it was. The custom colours themselves
		 * keep their ids, so they carry over as they were.
		 */
		public static void migrate(ModuleState module, @Nullable JsonObject settings) {
			if (settings == null) {
				return;
			}
			if (!settings.has(SHOW.id())) {
				Boolean idle = bool(settings, "hideWhenIdle");
				Boolean paused = bool(settings, "hideWhenPaused");
				if (paused != null && paused) {
					module.set(SHOW, SHOW_WHILE_PLAYING);
				} else if (idle != null && !idle) {
					module.set(SHOW, SHOW_ALWAYS);
				}
			}
			JsonElement colors = settings.get("colors");
			if (colors != null && colors.isJsonPrimitive() && colors.getAsJsonPrimitive().isString() && !settings.has(ACCENT.id())
				&& !settings.has(TEXT.id())) {
				switch (colors.getAsString()) {
					case "custom" -> {
						module.set(ACCENT, ACCENT_CUSTOM);
						module.set(TEXT, TEXT_CUSTOM);
					}
					case "art" -> module.set(ACCENT, ACCENT_ART);
					default -> {
					}
				}
			}
		}

		private static @Nullable Boolean bool(JsonObject settings, String key) {
			JsonElement e = settings.get(key);
			return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : null;
		}

		/** Why {@code setting} changes nothing as the module is set now, or null. Allocation-free. */
		public static @Nullable String inactiveReason(ModuleState module, SettingDescriptor<?> setting) {
			boolean island = island(module);
			if (setting == ISLAND || setting == EQUALIZER) {
				return island ? null : "Only with an island theme";
			}
			if (setting == OPEN_FOR) {
				return !island ? "Only with an island theme" : module.option(ISLAND) == ISLAND_AUTO ? null : "Only with Island Auto";
			}
			if (island && (setting == WIDTH || setting == ART_SIZE || setting == CORNER_RADIUS || setting == ALBUM_ART || setting == ARTIST || setting == BUTTONS
				|| setting == TIMES || setting == PROGRESS || setting == BAR_THICKNESS)) {
				// An island is always the whole player, as Spotify Island is: cover, song, artist, times, bar and buttons.
				return "The island theme sets this";
			}
			if (setting == PROGRESS_COLOR) {
				return module.option(ACCENT) == ACCENT_CUSTOM ? null : "Pick a swatch or Custom";
			}
			if (setting == TITLE_COLOR || setting == ARTIST_COLOR || setting == TIME_COLOR) {
				if (module.option(TEXT) != TEXT_CUSTOM) {
					return "Only with Custom text";
				}
				if (setting == ARTIST_COLOR && !module.bool(ARTIST) && !module.bool(APP)) {
					return "Turn on Artist first";
				}
				return setting == TIME_COLOR && !module.bool(TIMES) ? "Turn on Song time first" : null;
			}
			if (setting == SEEK_STEP) {
				return module.text(FORWARD_KEY).isEmpty() && module.text(BACK_KEY).isEmpty() ? "Set Skip ahead or Skip back first" : null;
			}
			if (setting == ART_SIZE) {
				return module.bool(ALBUM_ART) ? null : "Turn on Album art first";
			}
			if (setting == BAR_THICKNESS) {
				return module.bool(PROGRESS) ? null : "Turn on Progress bar first";
			}
			if (setting == SCROLL) {
				return module.option(MOTION) == MOTION_OFF ? "Animation is Off: long titles end in …" : null;
			}
			if (setting == DIM_PAUSED) {
				return module.option(SHOW) == SHOW_WHILE_PLAYING ? "Hidden while paused" : null;
			}
			return null;
		}
	}

	/**
	 * Winter Music: Flint's own calm music on the title screen and the other menus while the winter event is on, in place of
	 * Minecraft's menu music (season.music.WinterMusic plays it). Never in a world; off the event it does nothing and Minecraft's
	 * music is as it always is. Its volume is multiplied with Minecraft's Master and Music sliders.
	 */
	public static final class WinterMusic {
		public static final String ID = "winter_music";
		/**
		 * The tracks' names, in order (the Track slider shows them). 1.0.8: five real recordings, all public domain (Musopen);
		 * the four piano renders made from MIDI before are gone (sounds/winter/credits.md has the sources and licences).
		 */
		public static final String[] TRACK_NAMES = {"Haydn: Adagio", "Chopin: Nocturne", "Satie: Gymnopédie No. 1", "Borodin: Notturno",
			"Brahms: Allegretto"};
		/** Who plays each track, in the tracks' order: Musopen asks for the performers to be named beside their recordings. */
		public static final String[] CREDIT_LINES = {
			"Haydn, \"Lark\" Quartet, II: Musopen String Quartet (public domain)",
			"Chopin, Nocturne Op. 9 No. 2: Frank Lévy / Musopen (public domain)",
			"Satie, Gymnopédie No. 1: Robin Alciatore / Musopen (public domain)",
			"Borodin, Notturno: Musopen String Quartet (public domain)",
			"Brahms, Symphony No. 3, III: Musopen Symphony (public domain)"};
		/** The music's credits, shown under the settings (the Volume and Track rows' tooltips). */
		public static final String CREDITS = "Music credits:\n" + String.join("\n", CREDIT_LINES);
		public static final IntSetting VOLUME = new IntSetting("volume", "Volume", "Times Minecraft's Master and Music volume\n\n" + CREDITS, 33, 0,
			100, 1, "%");
		public static final IntSetting TRACK = named(new IntSetting("track", "Track", "Your favourite, or all five in turn\n\n" + CREDITS, 0, 0,
			TRACK_NAMES.length, 1, ""));
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Winter Music",
				"Calm winter music on the title screen")
			.keywords("winter", "music", "christmas", "title screen", "menu music", "snow", "season").icon(IconId.GAUGE)
			.category(Category.UTILITY).needs(ModuleDescriptor.Requirement.SEASON).onByDefault().section("General", VOLUME, TRACK)
			.note("Plays during Flint's winter event on the title screen and menus, in place of Minecraft's menu music, and fades out "
				+ "when you join a world. Minecraft's Music volume at 0 keeps it silent. Five recordings by Musopen's musicians, all in the "
				+ "public domain.").build();

		private static IntSetting named(IntSetting setting) {
			setting.named(0, "All (shuffle)");
			for (int i = 0; i < TRACK_NAMES.length; i++) {
				setting.named(i + 1, TRACK_NAMES[i]);
			}
			return setting;
		}
	}
}
