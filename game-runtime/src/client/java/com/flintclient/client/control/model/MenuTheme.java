package com.flintclient.client.control.model;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The Right Shift menu's theme: one of the Flint app's own looks (Orange, Flint's own, then the launcher's themes, with its colours)
 * and the menu's font. Saved in Flint's settings (the same in every profile); the menu derives every colour it draws from
 * the look (see {@code MenuStyle}). Version-neutral; immutable.
 *
 * @param look the colours: Flint (Dawn's slate black, white and orange, Flint's own), or one of the launcher's themes
 * @param font every Flint screen's typeface: Flint's own, or Minecraft's own font (the Flint app's font setting)
 */
public record MenuTheme(Look look, Font font) {
	/**
	 * The launcher's themes, colour for colour (app/src/styles/tokens.css, made from app/src/lib/themePalette.ts, whose test keeps these
	 * rows equal: {@code node app/scripts/theme-tokens.mjs java} prints them). Orange keeps Dawn's own look in game.
	 */
	public enum Look implements Labelled {
		/**
		 * Shown as "Orange" (it was "Ember"). Its id stays {@code flint} so saved choices keep it; the older, near-identical Ember
		 * look was folded into it ({@link #byId} reads {@code ember} as this one).
		 */
		FLINT("Orange", "Slate black, white and orange", 0x0D0F12, 0x0A0C0E, 0x0F1215, 0x171B20, 0x1E2329, 0x2C3033, 0xEDEDED, 0xF97316, 0xFA8A3C,
			0xDB6410, 0xFFFFFF, 0xFB923C),
		/**
		 * The light theme (it replaced Obsidian, whose saved id {@code obsidian} reads as it): vanilla cream, cocoa text, a strawberry
		 * accent. Balanced (12-21): a warm cream page a clear step under its cards, a deep strawberry with light words on it.
		 */
		ICE_CREAM("Ice Cream", "Strawberry and vanilla", 0xE3DBCF, 0xDDD3C5, 0xFBF6F0, 0xEFE8DD, 0xE9E1D5, 0xCCC2B2, 0x2A211C, 0xBF4562, 0xB23353,
			0xA41F44, 0xFFF4F5, 0xA22F46),
		/** Shown as "Mint" (saved as {@code moss}, its old name): a cool mint green on a charcoal page with a hint of green. */
		MOSS("Mint", "Cool mint on charcoal", 0x080E0C, 0x040706, 0x0E1412, 0x141B19, 0x1B2220, 0x222A27, 0xE6F1EC, 0x46BB91, 0x5CC9A0,
			0x34A47D, 0x031B12, 0x84D6B4),
		/** Shown as "Cherry" (saved as {@code bloodstone}, its old name). */
		BLOODSTONE("Cherry", "Deep crimson", 0x0E0A0A, 0x080505, 0x151010, 0x1C1717, 0x241E1D, 0x2B2525, 0xF3E8E7, 0xBC4148, 0xAE383F,
			0xA22D36, 0xFFF4F3, 0xEC8688),
		/** Shown as "Raspberry" (1.0.9): a raspberry-rose pink on a charcoal page with a hint of rose. */
		RASPBERRY("Raspberry", "Raspberry pink on charcoal", 0x100A0D, 0x090507, 0x171113, 0x1E171A, 0x261E21, 0x2E2528, 0xF5EBEF, 0xDC74A4, 0xE983B2,
			0xC1618F, 0x240D18, 0xF8A6CA),
		/** Shown as "Passion Fruit" (saved as {@code dusk}, its old name). */
		DUSK("Passion Fruit", "Plum violet", 0x0D0B12, 0x07050B, 0x141119, 0x1B1821, 0x221E28, 0x292530, 0xEDE9F4, 0x9B7CC5, 0xA98BD2,
			0x8569AB, 0x191222, 0xCDB5F1),
		/**
		 * Shown as "Blueberry" (saved as {@code aurora}, its old name): a soft blueberry accent on a deep indigo page, one solid colour
		 * (no gradient).
		 */
		AURORA("Blueberry", "Blueberry on deep indigo", 0x0A0C18, 0x050710, 0x11131F, 0x171928, 0x1E2030, 0x242839, 0xE8EAF8, 0x798AE6, 0x8698F3,
			0x6675CB, 0x101429, 0xB0BFFF);

		/** The id Obsidian was saved under; read as {@link #ICE_CREAM}, which replaced it. */
		private static final String REMOVED_OBSIDIAN = "obsidian";

		/** The id of the Ember look that was removed (it matched Flint's own); read as {@link #FLINT}. */
		private static final String REMOVED_EMBER = "ember";

		private final String label;
		private final String note;
		/** The page behind everything, and the darkest rail. */
		public final int background;
		public final int rail;
		/** Four raised surfaces, darkest first. */
		public final int surface1;
		public final int surface2;
		public final int surface3;
		public final int surface4;
		/** Text. */
		public final int ink;
		/** The accent, with its hover and pressed shades, the text drawn on it, and its legible tint for text. */
		public final int accent;
		public final int accentHover;
		public final int accentPress;
		public final int accentInk;
		public final int accentText;

		Look(String label, String note, int background, int rail, int surface1, int surface2, int surface3, int surface4, int ink, int accent,
			int accentHover, int accentPress, int accentInk, int accentText) {
			this.label = label;
			this.note = note;
			this.background = background;
			this.rail = rail;
			this.surface1 = surface1;
			this.surface2 = surface2;
			this.surface3 = surface3;
			this.surface4 = surface4;
			this.ink = ink;
			this.accent = accent;
			this.accentHover = accentHover;
			this.accentPress = accentPress;
			this.accentInk = accentInk;
			this.accentText = accentText;
		}

		@Override
		public String label() {
			return label;
		}

		/** A few words on it, under its name on the Theme page. */
		public String note() {
			return note;
		}

		public String id() {
			return name().toLowerCase(Locale.ROOT).replace("_", "");
		}

		/** Whether this is a light theme (dark text on a light page): the menus draw their light variants. */
		public boolean light() {
			return (((background >> 16) & 255) + ((background >> 8) & 255) + (background & 255)) > 3 * 128;
		}

		/** The name the Flint app gives this theme (its Settings › Appearance; {@code ember} for Flint's own). */
		public String launcherId() {
			return this == FLINT ? REMOVED_EMBER : id();
		}

		/**
		 * The look for a theme the Flint app names ({@code ember}, {@code icecream}, {@code moss}, {@code bloodstone}, {@code raspberry},
		 * {@code dusk}, {@code aurora}, and the older names it reads as Obsidian); null for one this game doesn't know (a newer app's),
		 * which leaves the look as it is.
		 */
		public static @Nullable Look forLauncher(@Nullable String launcherId) {
			if (launcherId == null) {
				return null;
			}
			String id = launcherId.trim().toLowerCase(Locale.ROOT);
			return switch (id) {
				case "mono", "slate", "frost" -> ICE_CREAM;
				default -> byId(id);
			};
		}

		static @Nullable Look byId(@Nullable String id) {
			if (REMOVED_EMBER.equals(id)) {
				return FLINT;
			}
			if (REMOVED_OBSIDIAN.equals(id)) {
				return ICE_CREAM;
			}
			for (Look l : values()) {
				if (l.id().equals(id)) {
					return l;
				}
			}
			return null;
		}
	}

	/**
	 * The typeface saved with the theme by earlier builds (the ids are the Flint app's). Read and written so a saved file keeps
	 * it, but the game no longer draws in it: inside the game every Flint screen is in Minecraft's own font (control.ThemeSync).
	 */
	public enum Font implements Labelled {
		/** The app's "Flint Default". */
		DEFAULT("Default"),
		MINECRAFT("Minecraft"),
		/**
		 * The app's "Space Grotesk" (1.0.9; it replaced Sora, as Sora replaced Gothic: a saved {@code sora} or {@code gothic}
		 * reads as the default).
		 */
		GROTESK("Space Grotesk");

		private final String label;

		Font(String label) {
			this.label = label;
		}

		@Override
		public String label() {
			return label;
		}

		public String id() {
			return name().toLowerCase(Locale.ROOT);
		}

		static @Nullable Font byId(@Nullable String id) {
			for (Font f : values()) {
				if (f.id().equals(id)) {
					return f;
				}
			}
			return null;
		}

		/** The font the Flint app names ({@code default}, {@code minecraft}, {@code grotesk}); null for one this game doesn't know (a newer app's). */
		public static @Nullable Font forLauncher(@Nullable String launcherId) {
			return launcherId == null ? null : byId(launcherId.trim().toLowerCase(Locale.ROOT));
		}
	}

	/** Flint's own look: Dawn's slate black, white and orange. */
	public static final MenuTheme FLINT = new MenuTheme(Look.FLINT, Font.DEFAULT);

	public MenuTheme {
		if (look == null) {
			look = Look.FLINT;
		}
		if (font == null) {
			font = Font.DEFAULT;
		}
	}

	public MenuTheme withLook(Look value) {
		return new MenuTheme(value, font);
	}

	public MenuTheme withFont(Font value) {
		return new MenuTheme(look, value);
	}

	/** The accent ({@code 0xRRGGBB}). */
	public int accentRgb() {
		return look.accent;
	}

	/** A theme read from its saved parts; anything missing or unknown falls back to Flint's own. */
	public static MenuTheme read(@Nullable String lookId, @Nullable String fontId) {
		Look look = Look.byId(lookId);
		Font font = Font.byId(fontId);
		return new MenuTheme(look == null ? FLINT.look : look, font == null ? FLINT.font : font);
	}
}
