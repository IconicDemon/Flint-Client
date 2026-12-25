package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.MenuTheme;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.Palette;
import com.flintclient.client.render.PixelFace;
import com.flintclient.client.render.ScaledFont;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.render.UiFont;
import java.util.ArrayList;
import java.util.List;

/**
 * The Right Shift menu's look, Dawn's: near-black slate blocks with a lit ring, white text, grey for what is off, green for
 * what is on and the theme's accent (Flint's orange) for what is chosen; every word in the font setting's font, without a shadow.
 * Sizes are kept in the reference's own pixels ("R", from its 3200 × 2000 canvas); {@link #d} takes Dawn's design pixels. The menu is the reference
 * scaled to the window: {@link #apply} picks the factor (window pixels per R) and the interface scale, and {@link #r}
 * turns R into layout units. So the window keeps the reference's proportions at any size, with a floor that keeps
 * small windows readable. Render thread.
 */
final class MenuStyle {
	// ---------- colours (ARGB, sampled from the reference) ----------

	static int SCRIM = 0x8C000000;
	/** The scrim over the menu background (no world loaded): light, so the background reads behind the window. */
	static int SCRIM_OVER_WALLPAPER = 0x1A000000;

	/**
	 * The scrim a window draws over what is behind it: over the menu background (no world loaded) only a touch, its own veil
	 * already dims it; else {@link #SCRIM}.
	 */
	static int scrim(boolean inWorld) {
		return !inWorld ? SCRIM_OVER_WALLPAPER : SCRIM;
	}
	static int WINDOW = 0xFF080808;
	static int HEADER = 0xFF050505;
	static int CONTENT_TOP = 0xFF0C0C0C;
	static int CONTENT_LOW = 0xFF0F0F0F;
	static int WINDOW_EDGE = 0xFF1F1F1F;
	static int HEADER_RULE = 0xFF1A1A1A;

	static int WORDMARK = 0xFFF5F5F5;
	/** A window tab that isn't open: a square with its icon. */
	static int TAB = 0xFF1A1A1A;
	static int TAB_SELECTED = 0xFF141414;
	static int TAB_SELECTED_EDGE = 0xFF2A2A2A;
	static int TAB_HOVER = 0xFF121212;
	static int TAB_TEXT = 0xFF8A8A8A;
	static int TAB_TEXT_HOVER = 0xFFD9D9D9;
	static int TAB_TEXT_SELECTED = 0xFFFFFFFF;
	static int CLOSE = 0xFF121212;
	static int CLOSE_HOVER = 0xFF1C1C1C;
	static int CLOSE_EDGE = 0xFF262626;
	static int CLOSE_MARK = 0xFFD9D9D9;

	static int LABEL = 0xFF7A7A7A;
	static int PILL = 0xFF382517;
	static int PILL_HOVER = 0xFF43301E;
	static int PILL_EDGE = 0xFF79411F;
	static int ACCENT = 0xFFFF8139;
	static int ACCENT_HOVER = 0xFFFF9150;
	static int ACCENT_PRESS = 0xFFEC722E;
	static int ON_ACCENT = 0xFF230F04;

	/**
	 * The menu's only two chip styles (owner-eye #5), drawn by {@link #chip}: the neutral chip (CHIP fill, CHIP_EDGE, CHIP_TEXT)
	 * and the accent-outline chip (PILL fill, PILL_EDGE, CHIP_ACCENT_TEXT) for "New", a selected filter and a state tag. Flat, 8
	 * design px corners, a 1 px edge. CHIP_SELECTED and BADGE are the accent chip's fill, so screens that paint those tokens
	 * themselves land on the same two looks.
	 */
	static int CHIP = 0xFF121212;
	static int CHIP_HOVER = 0xFF1A1A1A;
	static int CHIP_EDGE = 0xFF2E2E2E;
	static int CHIP_EDGE_HOVER = 0xFF3A3A3A;
	static int CHIP_ACCENT_TEXT = 0xFFF97316;
	static int CHIP_TEXT = 0xFF9A9A9A;
	static int CHIP_COUNT = 0xFF666666;
	static int CHIP_SELECTED = 0xFFF5F5F5;
	static int CHIP_SELECTED_TEXT = 0xFF0A0A0A;
	static int CHIP_SELECTED_COUNT = 0xFF4A4A4A;
	static int VIEW = 0xFF121212;
	static int VIEW_HOVER = 0xFF1A1A1A;
	static int VIEW_ICON = 0xFF9A9A9A;
	static int SEARCH = 0xFF0E0E0E;
	static int SEARCH_EDGE = 0xFF242424;
	static int SEARCH_EDGE_HOVER = 0xFF303030;
	static int SEARCH_FOCUS = 0xB3FF8139;
	static int SEARCH_TEXT = 0xFFF0F0F0;
	static int SEARCH_HINT = 0xFF6E6E6E;

	static int CARD = 0xFF0F0F0F;
	static int CARD_HOVER = 0xFF161616;
	static int CARD_EDGE = 0xFF1D1D1D;
	static int CARD_EDGE_HOVER = 0xFF2E2E2E;
	static int STAR = 0xFF5E5E5E;
	static int STAR_HOVER = 0xFFBDBDBD;
	static int STAR_ON = 0xFFFFFFFF;
	static int BADGE = 0xFF4C3428;
	static int BADGE_TEXT = 0xFFFF9D67;
	static int ICON_ON = 0xFFF0F0F0;
	static int ICON_OFF = 0xFF6A6A6A;
	static int NAME_ON = 0xFFF0F0F0;
	static int NAME_OFF = 0xFF8A8A8A;
	static int OPTIONS = 0xFF1A1A1A;
	static int OPTIONS_HOVER = 0xFF222222;
	static int OPTIONS_PRESS = 0xFF151515;
	static int OPTIONS_RULE = 0xFF161616;
	static int OPTIONS_TEXT = 0xFFE0E0E0;
	static int ENABLED = 0xFF563B2B;
	static int ENABLED_HOVER = 0xFF624330;
	static int ENABLED_EDGE = 0xFF98552E;
	static int ENABLED_TEXT = 0xFFFFAC79;
	static int DISABLED = 0xFF181818;
	static int DISABLED_HOVER = 0xFF212121;
	static int DISABLED_TEXT = 0xFFE6E6E6;
	/** A mod card's status while the mod is off: a deep red with soft red text. */
	static int STATUS_OFF = 0xFF2A1416;
	static int STATUS_OFF_HOVER = 0xFF351A1C;
	static int STATUS_OFF_TEXT = 0xFFFF8A84;
	/** A settings row's own tile on a page. */
	static int TILE = 0xFF0C0C0C;
	static int TILE_HOVER = 0xFF121212;
	static int TILE_EDGE = 0xFF181818;
	static int SCROLL_THUMB = 0xFF2A2A2A;
	static int FOCUS = 0x99FF8139;

	// ---------- a module's settings page ----------
	static int SENTENCE_TEXT = 0xFFBDBDBD;
	static int INFO = 0xFF7A7A7A;
	static int ROW_TEXT = 0xFFE8E8E8;
	/** A setting's name: a step under the text's white, well over the grey. */
	static int ROW_LABEL_TEXT = 0xFFE6E6E6;
	/** The solid slate of the blocks outside the window (the header's date, tabs, profile and Close). */
	static int HEADER_BLOCK = 0xFF343D4C;
	static int ROW_RULE = 0xFF151515;
	static int SECTION_CARD = 0xFF0D0D0D;
	static int SECTION_EDGE = 0xFF1C1C1C;
	static int TRACK_OFF = 0xFF262626;
	static int KNOB_OFF = 0xFF7A7A7A;
	/**
	 * Switches ({@link PageControls.Switch}), as Dawn's toggle, in the accent: a tinted track with a solid knob. Off is the text's
	 * tint with a grey knob, on the accent's tint with an accent knob. The edge keeps 3:1 against the blocks a switch sits on and
	 * the knob 3:1 against its track, in every theme ({@link #computeColors}); opaque.
	 */
	static int SWITCH_OFF_TRACK = 0xFF1C1F23;
	static int SWITCH_OFF_EDGE = 0xFF6B6F75;
	static int SWITCH_OFF_KNOB = 0xFF9A9A9A;
	static int SWITCH_ON_TRACK = 0xFF3A2312;
	static int SWITCH_ON_EDGE = 0xFFF97316;
	static int SWITCH_ON_KNOB = 0xFFF97316;
	static int SEGMENTS = 0xFF0B0B0B;
	static int SEGMENT_HOVER = 0xFF1A1A1A;
	static int FIELD = 0xFF0B0B0B;
	static int FIELD_EDGE = 0xFF262626;
	static int DANGER = 0xFFE5534B;
	static int DANGER_TEXT = 0xFFFFB4A0;
	/** A warning note under a setting (a key another control also uses): amber. */
	static int WARN_TEXT = 0xFFE3B46A;
	static int PREVIEW_FRAME = 0xFF0B0B0B;

	// ---------- Dawn's design tokens ----------
	/** primary-bg and secondary-bg: a block's fill runs from the second (top) to the first (bottom). */
	static int BG = 0xFF0D0F12;
	static int BG2 = 0xFF0F1215;
	/** A block's 3 px ring: light at its top-left and bottom-right ends, dark between. */
	static int RING_LIGHT = 0xFF171B20;
	static int RING_DARK = 0xFF0E1013;
	/** The light a block takes under the pointer, from its top-left corner. */
	static int HOVER_LIGHT = 0xFF3F4956;
	/** Text, and the accent for what is on (the status button's fill is it at 40%): one "on" colour, no second green. */
	static int TEXT = 0xFFEDEDED;
	static int SUCCESS = 0xFFF97316;
	static int SUCCESS_TEXT = 0xFFF97316;
	static int WARN = 0xFFE3B46A;

	// ---------- blocks and controls (the reference's design tokens, on black) ----------
	/** A block's 3 px ring: lighter at the top than at the bottom. */
	static int BLOCK_RING_TOP = 0xFF1A1A1A;
	static int BLOCK_RING_BOTTOM = 0xFF0D0D0D;
	/** A block's fill, darkening downward, and the light that comes in from the top under the pointer. */
	static int BLOCK_FILL_TOP = 0xFF131313;
	static int BLOCK_FILL_BOTTOM = 0xFF090909;
	static int BLOCK_HOVER_TOP = 0xFF383838;
	/** Secondary text and idle controls: the reference's neutral grey. */
	static int NEUTRAL = 0xFFB8B8B8;
	/** Hints, placeholders and why a setting is unavailable: calmer than {@link #NEUTRAL}, still readable on the blocks. */
	static int MUTED = 0xFF999999;
	/** A control's soft fill (5% of the text colour), on a block (10%), and an input's edge (15%). */
	static int SOFT = 0x0DFFFFFF;
	static int SOFT_ON_BLOCK = 0x1AFFFFFF;
	static int SOFT_EDGE = 0x26FFFFFF;
	/** Red for what is off. */
	static int RED = 0xFFDD3538;

	static int HINT_KEY = 0xFF2A2A2A;
	static int HINT_KEY_TEXT = 0xFFFFFFFF;
	static int HINT_TEXT = 0xFFAEAEAE;
	static int EMPTY_TEXT = 0xFFD9D9D9;
	static int EMPTY_NOTE = 0xFF7A7A7A;

	// ---------- theme ----------

	private static MenuTheme theme = MenuTheme.FLINT;
	private static boolean applied;
	/** Every colour above, for the blend from one theme to the next (the static, non-final int fields in capitals). */
	private static final java.lang.reflect.Field[] COLORS = colorFields();
	private static int[] blendFrom = new int[0];
	private static int[] blendTo = new int[0];
	/** When the current blend began (milliseconds), or -1 when none is running. */
	private static long blendStart = -1;
	private static final long BLEND_MILLIS = 240;

	/** Bumped whenever the colours are remade (a change of theme), for controls that keep a look made from them. */
	private static int version;

	static int version() {
		return version;
	}

	/** The theme the colours are made from. */
	static MenuTheme theme() {
		return theme;
	}

	/**
	 * Makes every colour from {@code t}'s look. A change of theme blends from the old colours to the new over a quarter of a
	 * second (eased), and a change of font remakes the type. Called each frame by the screens: cheap unless a blend is running.
	 */
	static void applyTheme(MenuTheme t) {
		// Glass stays while the Right Shift menu asked for it in the last quarter second (a screen drawn over it keeps its look).
		apply(t, glassWanted && Clock.millis() - glassAskedAt < 250, false);
	}

	/**
	 * {@link #applyTheme(MenuTheme)} for the Right Shift menu, which says each frame whether its colours are glass
	 * (Theme › Appearance › Glass): switched while the menu shows, it blends in as a change of theme does; as the menu opens
	 * the colours are already the right ones.
	 */
	static void applyTheme(MenuTheme t, boolean glass) {
		long now = Clock.millis();
		boolean showing = now - menuFrameAt < 250;
		menuFrameAt = now;
		if (glass) {
			glassAskedAt = now;
		}
		glassWanted = glass;
		apply(t, glass, showing);
	}

	/** When the Right Shift menu last made its colours ({@link #applyTheme(MenuTheme, boolean)}). */
	private static long menuFrameAt = Long.MIN_VALUE / 2;

	private static void apply(MenuTheme t, boolean glass, boolean blendGlass) {
		// The Flint app's theme, if it changed (and the palette's accent with it).
		com.flintclient.client.control.ThemeSync.tick();
		syncFont();
		if (!applied) {
			applied = true;
			theme = t;
			glassColors = glass;
			computeColors(t.look());
		} else if (t.look() == theme.look() && glass != glassColors && !blendGlass) {
			// Glass on as the menu opens, or off once it closed: at once (no blend under an opening or another screen).
			glassColors = glass;
			blendStart = -1;
			computeColors(t.look());
		} else if (t.look() != theme.look() || glass != glassColors) {
			int[] start = snapshot();
			theme = t;
			glassColors = glass;
			computeColors(t.look());
			blendTo = snapshot();
			blendFrom = start;
			blendStart = Clock.millis();
			restore(blendFrom);
		}
		if (blendStart >= 0) {
			float k = (Clock.millis() - blendStart) / (float) BLEND_MILLIS;
			if (k >= 1) {
				restore(blendTo);
				blendStart = -1;
				version++;
			} else {
				float e = k * k * (3 - 2 * k);
				try {
					for (int i = 0; i < COLORS.length; i++) {
						COLORS[i].setInt(null, Palette.lerp(blendFrom[i], blendTo[i], e));
					}
				} catch (IllegalAccessException impossible) {
					restore(blendTo);
					blendStart = -1;
				}
			}
		}
	}

	private static java.lang.reflect.Field[] colorFields() {
		List<java.lang.reflect.Field> out = new ArrayList<>();
		for (java.lang.reflect.Field f : MenuStyle.class.getDeclaredFields()) {
			int m = f.getModifiers();
			if (f.getType() == int.class && java.lang.reflect.Modifier.isStatic(m) && !java.lang.reflect.Modifier.isFinal(m)
				&& f.getName().equals(f.getName().toUpperCase(java.util.Locale.ROOT))) {
				out.add(f);
			}
		}
		return out.toArray(new java.lang.reflect.Field[0]);
	}

	private static int[] snapshot() {
		int[] out = new int[COLORS.length];
		try {
			for (int i = 0; i < COLORS.length; i++) {
				out[i] = COLORS[i].getInt(null);
			}
		} catch (IllegalAccessException impossible) {
			throw new IllegalStateException(impossible);
		}
		return out;
	}

	private static void restore(int[] values) {
		try {
			for (int i = 0; i < COLORS.length && i < values.length; i++) {
				COLORS[i].setInt(null, values[i]);
			}
		} catch (IllegalAccessException impossible) {
			throw new IllegalStateException(impossible);
		}
	}

	/** {@code rgb} opaque. */
	private static int solid(int rgb) {
		return 0xFF000000 | rgb;
	}

	/** Dawn's own tokens for Flint's look; another look's, made the same way from its colours. */
	private static int[] tokens(MenuTheme.Look l) {
		if (l == MenuTheme.Look.FLINT) {
			return new int[] {0xFF0D0F12, 0xFF0F1215, 0xFF171B20, 0xFF0E1013, 0xFF3F4956, 0xFFEDEDED, 0xFFF97316};
		}
		int bg = Palette.lerp(solid(l.background), solid(l.surface1), 0.6F);
		if (l.light()) {
			// A light look: the window is the cream page itself and the blocks its lighter cards, a clear step apart, ringed in its
			// border colour a touch deeper so it holds 1.4:1 on the page (balance 12-21: never near-white blocks on a near-white window); the pointer darkens a block a little.
			// Its accent a touch deeper on the menu, so it reads as a mark on cream (3:1) with its light words on it (4.5:1).
			return new int[] {solid(l.background), solid(l.surface1), Palette.lerp(solid(l.surface4), solid(l.ink), 0.08F), Palette.lerp(solid(l.surface3), solid(l.surface4), 0.5F),
				Palette.lerp(solid(l.surface3), solid(l.ink), 0.10F), solid(l.ink), Palette.lerp(solid(l.accent), solid(l.accentPress), 0.4F)};
		}
		return new int[] {bg, solid(l.surface1), solid(l.surface3), Palette.lerp(bg, solid(l.surface1), 0.5F),
			Palette.lerp(solid(l.surface4), solid(l.ink), 0.18F), solid(l.ink), solid(l.accent)};
	}

	/**
	 * Sets every colour from a look, as Dawn's stylesheet does: blocks in the two backgrounds with a lit ring, text and its
	 * grey, controls as the text at 5%, 10% and 15% over the background, green for what is on, the accent for what is chosen.
	 */
	static void computeColors(MenuTheme.Look l) {
		version++;
		int[] t = tokens(l);
		BG = t[0];
		BG2 = t[1];
		RING_LIGHT = t[2];
		RING_DARK = t[3];
		HOVER_LIGHT = t[4];
		TEXT = t[5];
		int a = t[6];
		int bg = BG;
		int text = TEXT;
		java.util.function.DoubleFunction<Integer> ink = k -> Palette.lerp(bg, text, (float) k);
		NEUTRAL = l == MenuTheme.Look.FLINT ? 0xFFB8B8B8 : ink.apply(l.light() ? 0.73 : 0.72);
		// Over a see-through fill the grey text keeps its bar (lightened as needed).
		NEUTRAL = readableGrey(NEUTRAL, TEXT, BG, seeThrough, !glassColors ? BACKDROP : l.light() ? GLASS_BACKDROP_DARK : GLASS_BACKDROP,
			glassColors && !l.light() ? GLASS_CARD_DARK : 0);
		MUTED = l == MenuTheme.Look.FLINT ? 0xFF999999 : ink.apply(l.light() ? 0.66 : 0.60);
		MUTED = readableGrey(MUTED, TEXT, BG, seeThrough, !glassColors ? BACKDROP : l.light() ? GLASS_BACKDROP_DARK : GLASS_BACKDROP,
			glassColors && !l.light() ? GLASS_CARD_DARK : 0);
		boolean light = l.light();
		// What is on (enabled, owned, claimed, online) is the theme's accent: one "on" colour, never a second green (owner-eye
		// #4). Its words are the accent deepened (lightened on a dark look) just enough to read on the window and a block.
		SUCCESS = a;
		SUCCESS_TEXT = keep(a, TEXT, 4.5, BG | 0xFF000000, BG2 | 0xFF000000);
		// On a light look the meanings are deepened so their words read on cream (WCAG AA).
		WARN = light ? 0xFF7A5A00 : 0xFFE3B46A;
		RED = light ? 0xFFB8282B : 0xFFDD3538;
		ACCENT = a;
		ACCENT_HOVER = Palette.lerp(a, 0xFFFFFFFF, 0.12F);
		ACCENT_PRESS = Palette.lerp(a, 0xFF000000, 0.12F);
		// Text on an accent fill: white on Flint's orange (Dawn's), each other theme's own ink, as the Flint app draws it (dark on
		// Ice Cream's strawberry, Mint, Passion Fruit and Blueberry; light on Cherry's crimson).
		ON_ACCENT = l == MenuTheme.Look.FLINT ? TEXT : solid(l.accentInk);
		SOFT = Palette.withAlpha(TEXT, 0.05F);
		SOFT_ON_BLOCK = Palette.withAlpha(TEXT, 0.10F);
		SOFT_EDGE = Palette.withAlpha(TEXT, 0.15F);
		int soft = ink.apply(0.05);
		int soft2 = ink.apply(0.08);

		// What is behind a window (the world, the wallpaper) looks the same in every theme: a light look lightens the panels, never
		// the background (owner round 5: no cream veil).
		SCRIM = 0x8C000000;
		SCRIM_OVER_WALLPAPER = 0x1A000000;
		WINDOW = bg;
		HEADER = bg;
		CONTENT_TOP = BG2;
		CONTENT_LOW = bg;
		WINDOW_EDGE = RING_LIGHT;
		HEADER_RULE = RING_LIGHT;
		WORDMARK = TEXT;
		TAB = bg;
		TAB_SELECTED = a;
		TAB_SELECTED_EDGE = a;
		TAB_HOVER = HOVER_LIGHT;
		TAB_TEXT = NEUTRAL;
		TAB_TEXT_HOVER = TEXT;
		TAB_TEXT_SELECTED = TEXT;
		CLOSE = Palette.over(Palette.withAlpha(a, 0.10F), bg);
		CLOSE_HOVER = Palette.over(Palette.withAlpha(a, 0.18F), bg);
		CLOSE_EDGE = a;
		CLOSE_MARK = a;
		LABEL = NEUTRAL;
		// On cream the accent tint is a step stronger, so a tag reads as the accent and not as beige (balance 12-21).
		PILL = Palette.over(Palette.withAlpha(a, light ? 0.16F : 0.10F), bg);
		PILL_HOVER = Palette.over(Palette.withAlpha(a, light ? 0.22F : 0.16F), bg);
		PILL_EDGE = a;
		CHIP = soft;
		CHIP_HOVER = soft2;
		CHIP_TEXT = NEUTRAL;
		CHIP_COUNT = ink.apply(0.6);
		CHIP_EDGE = ink.apply(0.16);
		CHIP_EDGE_HOVER = ink.apply(0.26);
		CHIP_ACCENT_TEXT = keep(SUCCESS_TEXT, TEXT, 4.5, PILL, PILL_HOVER);
		// A selected chip is the accent-outline chip (its tint and words), never a solid accent block.
		CHIP_SELECTED = PILL;
		CHIP_SELECTED_TEXT = CHIP_ACCENT_TEXT;
		CHIP_SELECTED_COUNT = CHIP_ACCENT_TEXT;
		VIEW = soft;
		VIEW_HOVER = soft2;
		VIEW_ICON = NEUTRAL;
		// Inputs: the text at 5% with no edge; the pointer lights the edge, typing rings it in the accent.
		SEARCH = soft;
		SEARCH_EDGE = soft;
		SEARCH_EDGE_HOVER = ink.apply(0.15);
		SEARCH_FOCUS = Palette.withAlpha(a, 0.70F);
		SEARCH_TEXT = TEXT;
		SEARCH_HINT = MUTED;
		CARD = bg;
		CARD_HOVER = HOVER_LIGHT;
		CARD_EDGE = RING_LIGHT;
		CARD_EDGE_HOVER = HOVER_LIGHT;
		STAR = NEUTRAL;
		STAR_HOVER = TEXT;
		STAR_ON = a;
		// A tag that marks a real state ("Equipped", "Shown"): the accent chip's tint and its words, never a green block.
		BADGE = PILL;
		BADGE_TEXT = CHIP_ACCENT_TEXT;
		ICON_ON = TEXT;
		ICON_OFF = NEUTRAL;
		NAME_ON = TEXT;
		NAME_OFF = NEUTRAL;
		OPTIONS = soft;
		OPTIONS_HOVER = soft2;
		OPTIONS_PRESS = ink.apply(0.03);
		OPTIONS_RULE = RING_LIGHT;
		OPTIONS_TEXT = TEXT;
		// Status: on is the accent at 40% with accent text (kept 4.5:1 on it); off is the text at 5% with grey text.
		ENABLED = Palette.over(Palette.withAlpha(SUCCESS, 0.40F), bg);
		ENABLED_HOVER = Palette.over(Palette.withAlpha(SUCCESS, 0.50F), bg);
		ENABLED_EDGE = SUCCESS;
		ENABLED_TEXT = keep(SUCCESS_TEXT, TEXT, 4.5, ENABLED, ENABLED_HOVER);
		DISABLED = soft;
		DISABLED_HOVER = soft2;
		DISABLED_TEXT = NEUTRAL;
		STATUS_OFF = soft;
		STATUS_OFF_HOVER = soft2;
		STATUS_OFF_TEXT = NEUTRAL;
		TILE = BG2;
		TILE_HOVER = Palette.lerp(BG2, HOVER_LIGHT, 0.35F);
		TILE_EDGE = RING_LIGHT;
		SCROLL_THUMB = light ? ink.apply(0.28) : 0xFF33363B;
		FOCUS = Palette.withAlpha(a, 0.60F);
		SENTENCE_TEXT = NEUTRAL;
		INFO = NEUTRAL;
		ROW_TEXT = TEXT;
		ROW_LABEL_TEXT = l == MenuTheme.Look.FLINT ? 0xFFE6E6E6 : ink.apply(0.94);
		HEADER_BLOCK = l == MenuTheme.Look.FLINT ? 0xFF343D4C : Palette.lerp(BG2, HOVER_LIGHT, 0.75F);
		ROW_RULE = RING_LIGHT;
		SECTION_CARD = bg;
		SECTION_EDGE = RING_LIGHT;
		TRACK_OFF = ink.apply(0.15);
		KNOB_OFF = NEUTRAL;
		SEGMENTS = soft;
		SEGMENT_HOVER = soft2;
		FIELD = soft;
		FIELD_EDGE = ink.apply(0.15);
		DANGER = RED;
		DANGER_TEXT = Palette.lerp(RED, TEXT, 0.35F);
		WARN_TEXT = WARN;
		PREVIEW_FRAME = bg;
		HINT_KEY = soft2;
		HINT_KEY_TEXT = TEXT;
		HINT_TEXT = MUTED;
		EMPTY_TEXT = TEXT;
		EMPTY_NOTE = NEUTRAL;
		BLOCK_RING_TOP = RING_LIGHT;
		BLOCK_RING_BOTTOM = RING_DARK;
		BLOCK_FILL_TOP = BG2;
		BLOCK_FILL_BOTTOM = bg;
		BLOCK_HOVER_TOP = HOVER_LIGHT;
		// Old UI Right Shift menu (1.9.1 "New vs Old"): 1.0.8's colours: green for what is on, a solid accent chip when selected,
		// green tags. Every fix since (text fit, sizes, contrast of the rest) stays.
		oldColors = com.flintclient.client.control.LookChoice.isOld(com.flintclient.client.control.LookChoice.Part.RSHIFT);
		if (oldColors) {
			SUCCESS = 0xFF2A9328;
			SUCCESS_TEXT = light ? 0xFF145214 : 0xFF4CC94A;
			CHIP_SELECTED = a;
			CHIP_SELECTED_TEXT = ON_ACCENT;
			CHIP_SELECTED_COUNT = Palette.lerp(a, ON_ACCENT, 0.5F);
			BADGE = SUCCESS;
			BADGE_TEXT = TEXT;
			ENABLED = Palette.over(Palette.withAlpha(SUCCESS, 0.40F), bg);
			ENABLED_HOVER = Palette.over(Palette.withAlpha(SUCCESS, 0.50F), bg);
			ENABLED_EDGE = SUCCESS;
			ENABLED_TEXT = SUCCESS_TEXT;
		}
		makeSwitches(a, light);
		if (glassColors) {
			glassColors(light, a);
		}
	}

	/**
	 * The switch colours for accent {@code a}: tinted tracks over the window, an edge that keeps 3:1 against the window, a block
	 * and a tile under the pointer, a knob that keeps 3:1 against its own track. Made from the solid colours (glass included:
	 * a switch is opaque on the sheet).
	 */
	private static void makeSwitches(int a, boolean light) {
		int window = BG | 0xFF000000;
		int[] under = {window, BG2 | 0xFF000000, Palette.lerp(BG2, HOVER_LIGHT, 0.35F) | 0xFF000000};
		int text = TEXT | 0xFF000000;
		SWITCH_OFF_TRACK = Palette.over(Palette.withAlpha(text, light ? 0.08F : 0.10F), window);
		SWITCH_OFF_EDGE = keep(Palette.lerp(window, text, 0.30F), text, 3.0, under);
		SWITCH_OFF_KNOB = keep(NEUTRAL | 0xFF000000, text, 3.0, SWITCH_OFF_TRACK);
		SWITCH_ON_TRACK = Palette.over(Palette.withAlpha(a, light ? 0.16F : 0.22F), window);
		SWITCH_ON_EDGE = keep(a | 0xFF000000, text, 3.0, under);
		SWITCH_ON_KNOB = keep(a | 0xFF000000, text, 3.0, SWITCH_ON_TRACK);
	}

	/**
	 * {@code argb} (opaque) moved toward {@code toward} just far enough to keep {@code min} against each of {@code against}; past
	 * {@code toward}, on to black or white (whichever the first surface leaves room for). Pure.
	 */
	static int keep(int argb, int toward, double min, int... against) {
		int from = argb | 0xFF000000;
		int to = toward | 0xFF000000;
		for (int i = 0; i <= 40; i++) {
			int c = Palette.lerp(from, to, i / 40.0F) | 0xFF000000;
			if (worst(c, against) >= min) {
				return c;
			}
		}
		int extreme = contrast(against.length > 0 ? against[0] : to, 0xFF000000) >= contrast(against.length > 0 ? against[0] : to, 0xFFFFFFFF)
			? 0xFF000000 : 0xFFFFFFFF;
		for (int i = 1; i <= 40; i++) {
			int c = Palette.lerp(to, extreme, i / 40.0F) | 0xFF000000;
			if (worst(c, against) >= min) {
				return c;
			}
		}
		return extreme;
	}

	/** The lowest contrast of {@code argb} against any of {@code against}. Pure. */
	static double worst(int argb, int... against) {
		double worst = Double.MAX_VALUE;
		for (int s : against) {
			worst = Math.min(worst, contrast(argb, s));
		}
		return worst;
	}

	// ---------- glass (Theme › Appearance › Glass) ----------

	/** A layer on the glass (a card, a section, a tile): white over the sheet, lighter than it, never a second dark tint. */
	static int GLASS_LAYER_TOP = 0x0DFFFFFF;
	static int GLASS_LAYER_LOW = 0x08FFFFFF;
	static int GLASS_LAYER_HOVER = 0x14FFFFFF;
	/** The one hairline edge, and the 1 px light along a surface's top edge. */
	static int GLASS_EDGE = 0x14FFFFFF;
	static int GLASS_EDGE_HOVER = 0x29FFFFFF;
	static int GLASS_HIGHLIGHT = 0x24FFFFFF;
	/** No sheen any more (owner: no glows, flat surfaces): kept, fully clear, for the block cache. */
	static int GLASS_SHEEN = 0x00FFFFFF;
	/** The window's tint over the blurred game: dark looks, light looks (Menu transparency at its default). */
	static final float GLASS_DARK = 0.48F;
	static final float GLASS_LIGHT = 0.62F;
	/** The blur Glass asks for at least (General › Menu blur strength above it wins; 0 there keeps the game sharp). */
	static final int GLASS_MIN_BLUR = 7;
	/** Grey text on glass is kept readable over a bright scene (snow, sky) behind the tint, not only a mid grey. */
	static final int GLASS_BACKDROP = 0xFFC8C8C8;
	/** A card's white layer on a dark look's glass ({@link #GLASS_LAYER_TOP} there): grey text is made readable on it, the harder case. */
	static final int GLASS_CARD_DARK = 0x12FFFFFF;
	/** The same for a light look, whose hard case is a dark scene (a cave, night). */
	static final int GLASS_BACKDROP_DARK = 0xFF202020;

	/** Whether the colours are made as glass ({@link #applyTheme(MenuTheme, boolean)}). */
	private static boolean glassColors;
	private static boolean glassWanted;
	private static long glassAskedAt = Long.MIN_VALUE / 2;

	/** Whether the colours are glass now. */
	static boolean glassy() {
		return glassColors;
	}

	/** Makes the colours as glass or not at once, without a blend (the theme's colours remade). For tests. */
	static void glassColorsNow(boolean glass) {
		glassColors = glass;
		blendStart = -1;
		computeColors(theme.look());
	}

	/** Whether this frame's surfaces are drawn as glass: glass colours over a see-through frame. */
	static boolean glassNow() {
		return glassColors && seeThroughOn && seeThrough < 0.999F;
	}

	/**
	 * The window's tint on glass for Menu transparency {@code percent} (0 .. 50, 30 the default): {@link #GLASS_DARK} or
	 * {@link #GLASS_LIGHT} at the default and above, 0.05 more a 10 % step below it, 0.13 more over a sharp game (as the see-through menu),
	 * never thinner than the base nor denser than 0.92 (see {@link #glassAlpha} for the theme's readable floor). Pure.
	 */
	static float glassAlphaFor(int percent, boolean blurred, boolean light) {
		float base = light ? GLASS_LIGHT : GLASS_DARK;
		// The default (30): the theme's glass, 0.13 denser over a sharp game.
		float rest = Math.min(0.92F, base + (blurred ? 0 : 0.13F));
		int p = Math.clamp(percent, 0, 50);
		if (p <= 30) {
			// Owner 12-21 ("menu transparency … weren't working"): 0 is solid with Glass on too, as the row says, and every step
			// between shows (the old curve stayed near the glass tint from 0 to 30 and didn't move at all above it).
			return rest + (1 - rest) * (30 - p) / 30.0F;
		}
		return Math.max(SEE_THROUGH_MIN, rest - (p - 30) / 20.0F * 0.12F);
	}


	/** Text on glass keeps this much contrast over the hard scene ({@link #GLASS_BACKDROP}), a touch over WCAG AA. */
	static final double GLASS_TEXT_CONTRAST = 4.6;

	/**
	 * The window's tint on glass in {@code look}'s colours (made already): {@link #glassAlphaFor}, made just dense enough that the
	 * text keeps {@link #GLASS_TEXT_CONTRAST} on the sheet and on a card over a hard scene (a bright one behind a dark look, a
	 * dark one behind a light look), so each theme is as clear as it can be and still reads.
	 */
	static float glassAlpha(int percent, boolean blurred, MenuTheme.Look look) {
		boolean light = look.light();
		return readableGlassAlpha(glassAlphaFor(percent, blurred, light), BG, TEXT, light ? 0 : GLASS_CARD_DARK,
			light ? GLASS_BACKDROP_DARK : GLASS_BACKDROP);
	}

	/** The least tint from {@code target} up (steps of 0.01, at most 0.92) whose sheet and card keep the text readable. Pure. */
	static float readableGlassAlpha(float target, int bg, int text, int layer, int backdrop) {
		if (target >= 0.92F) {
			// Denser than the cap already (0 % transparency is solid): as asked.
			return Math.min(1, target);
		}
		for (float a = target; a < 0.92F; a += 0.01F) {
			int sheet = Palette.over(Palette.withAlpha(bg, a), backdrop);
			if (contrast(text, sheet) >= GLASS_TEXT_CONTRAST && contrast(text, Palette.over(layer, sheet)) >= GLASS_TEXT_CONTRAST) {
				return a;
			}
		}
		return 0.92F;
	}
	/** The blur Glass asks for at General › Menu blur strength {@code strength}: at least {@link #GLASS_MIN_BLUR}, 0 kept. Pure. */
	static int glassBlurFor(int strength) {
		return strength <= 0 ? 0 : Math.max(strength, GLASS_MIN_BLUR);
	}

	/**
	 * The glass colours, after the solid ones: the controls' soft fills as the text at 6 % (10 % under the pointer) instead of
	 * the same shade made opaque, layers white over the sheet, one faint hairline and the top light; the accent, green and red
	 * marks as they are.
	 */
	private static void glassColors(boolean light, int a) {
		// A light look's layers are its card cream (not pure white) and its edges a cocoa hairline (white on cream vanishes), so
		// the cards stand a clear step off the sheet over any scene, snow included (balance 12-21).
		int white = light ? BG2 | 0xFF000000 : 0xFFFFFFFF;
		GLASS_LAYER_TOP = Palette.withAlpha(white, light ? 0.62F : 0.03F);
		GLASS_LAYER_LOW = Palette.withAlpha(white, light ? 0.48F : 0.02F);
		GLASS_LAYER_HOVER = Palette.withAlpha(white, light ? 0.78F : 0.06F);
		GLASS_EDGE = light ? Palette.withAlpha(TEXT, 0.16F) : Palette.withAlpha(white, 0.07F);
		GLASS_EDGE_HOVER = light ? Palette.withAlpha(TEXT, 0.28F) : Palette.withAlpha(white, 0.14F);
		GLASS_HIGHLIGHT = Palette.withAlpha(white, light ? 0.60F : 0.14F);
		// No sheen (owner: no glows, flat surfaces).
		GLASS_SHEEN = 0x00FFFFFF;
		int soft = Palette.withAlpha(TEXT, 0.06F);
		int soft2 = Palette.withAlpha(TEXT, 0.10F);
		int rule = Palette.withAlpha(TEXT, light ? 0.10F : 0.07F);
		WINDOW_EDGE = GLASS_EDGE;
		HEADER_RULE = rule;
		TAB = soft;
		TAB_HOVER = soft2;
		CLOSE = Palette.withAlpha(a, 0.12F);
		CLOSE_HOVER = Palette.withAlpha(a, 0.20F);
		PILL = Palette.withAlpha(a, 0.12F);
		PILL_HOVER = Palette.withAlpha(a, 0.18F);
		CHIP = soft;
		CHIP_HOVER = soft2;
		CHIP_EDGE = Palette.withAlpha(TEXT, 0.18F);
		CHIP_EDGE_HOVER = Palette.withAlpha(TEXT, 0.28F);
		if (!oldColors) {
			CHIP_SELECTED = PILL;
			BADGE = PILL;
		}
		VIEW = soft;
		VIEW_HOVER = soft2;
		SEARCH = soft;
		SEARCH_EDGE = soft;
		SEARCH_EDGE_HOVER = Palette.withAlpha(TEXT, 0.18F);
		CARD = GLASS_LAYER_TOP;
		CARD_HOVER = GLASS_LAYER_HOVER;
		CARD_EDGE = GLASS_EDGE;
		CARD_EDGE_HOVER = GLASS_EDGE_HOVER;
		OPTIONS = soft;
		OPTIONS_HOVER = soft2;
		OPTIONS_PRESS = Palette.withAlpha(TEXT, 0.03F);
		OPTIONS_RULE = rule;
		ENABLED = Palette.withAlpha(SUCCESS, 0.40F);
		ENABLED_HOVER = Palette.withAlpha(SUCCESS, 0.50F);
		DISABLED = soft;
		DISABLED_HOVER = soft2;
		STATUS_OFF = soft;
		STATUS_OFF_HOVER = soft2;
		TILE = GLASS_LAYER_TOP;
		TILE_HOVER = GLASS_LAYER_HOVER;
		TILE_EDGE = GLASS_EDGE;
		SCROLL_THUMB = Palette.withAlpha(TEXT, 0.26F);
		ROW_RULE = rule;
		SECTION_CARD = GLASS_LAYER_TOP;
		SECTION_EDGE = GLASS_EDGE;
		TRACK_OFF = Palette.withAlpha(TEXT, 0.18F);
		SEGMENTS = soft;
		SEGMENT_HOVER = soft2;
		FIELD = soft;
		FIELD_EDGE = Palette.withAlpha(TEXT, 0.18F);
		HINT_KEY = soft2;
	}

	// ---------- type: the font setting's font, at Dawn's sizes (design pixels) ----------

	/**
	 * The menu's type, in the font setting's font ({@link UiFont}). Minecraft's own font is never drawn with a shadow and every size
	 * is at one pixel scale for the window ({@link #pixelScale}) so no label drops a step below the others; only Dawn's 10 px
	 * marks (the NEW badge, counts) are a step smaller. Its hierarchy comes from colour and placement, as Dawn's. Flint's own
	 * typeface (Nunito Sans) is drawn at Dawn's sizes, in the weight each part had in Flint's menu, and scales with the layout.
	 */
	enum Type {
		WORDMARK(FlintFonts.UI_HEAVY, 20),
		/** The pause screen's FLINT CLIENT and its buttons at the larger column size (FlintPauseScreen GROW). */
		ESC_WORDMARK(FlintFonts.UI_HEAVY, 23),
		ESC_BUTTON(FlintFonts.UI_HEAVY, 18),
		/** The open tab's name in the header, over the game. */
		HEADER_TITLE(FlintFonts.UI_HEAVY, 24),
		/** The date, time, player and profile blocks. */
		PILL(FlintFonts.UI_BOLD, 16),
		PILL_NOTE(FlintFonts.UI_SEMI, 14),
		/** The open tab's name: 14, bold, upper case. */
		TAB(FlintFonts.UI_BOLD, 14),
		/** The opener's big buttons (EDIT FLINT MODS, HUDS). */
		HUB_BUTTON(FlintFonts.UI_HEAVY, 16),
		/** A default button's label. */
		BUTTON(FlintFonts.UI_BOLD, 14, 13F),
		CHIP(FlintFonts.UI_BOLD, 14, 13F),
		COUNT(FlintFonts.UI_SEMI, 10, 11F),
		SEARCH(FlintFonts.UI_SEMI, 16, 13F),
		/** A card's name. */
		NAME(FlintFonts.UI_SEMI, 20, 14.5F),
		/** The card's status button. */
		CARD_BUTTON(FlintFonts.UI_SEMI, 14, 13F),
		/** The NEW badge. */
		BADGE(FlintFonts.UI_BOLD, 10, 11F),
		HINT_KEY(FlintFonts.UI_BOLD, 12, 11F),
		HINT(FlintFonts.UI, 14, 12F),
		EMPTY(FlintFonts.UI_SEMI, 18, 16F),
		EMPTY_NOTE(FlintFonts.UI, 14, 12F),
		// ---------- a module's settings page ----------
		/** The description beside the page's icon. */
		SENTENCE(FlintFonts.UI_SEMI, 16, 13F),
		PAGE_BUTTON(FlintFonts.UI_BOLD, 14, 13F),
		/** A section's title. */
		SECTION_TITLE(FlintFonts.UI_BOLD, 16, 16F),
		/** A settings page's name, in its title block. */
		PAGE_TITLE(FlintFonts.UI_HEAVY, 20, 24F),
		/** A row's name. */
		ROW_LABEL(FlintFonts.UI_SEMI, 14, 14.5F),
		ROW_NOTE(FlintFonts.UI_SEMI, 12, 12F),
		/** A radio button's label (medium buttons). */
		SEGMENT(FlintFonts.UI_BOLD, 14, 13F),
		/** A select's value and a key bind's key. */
		VALUE(FlintFonts.UI_SEMI, 13, 14F),
		/** A slider's value box. */
		RANGE(FlintFonts.UI_HEAVY, 12, 12F),
		CAPTION(FlintFonts.UI, 12, 11F);

		/** The weight in Flint's own typeface. */
		private final FlintFonts role;
		/** The size in R (1.8 per design pixel). */
		private final float size;
		/** Dawn's size in design pixels. */
		private final float designPx;
		final float tracking = 0;
		private FontFace face;

		Type(FlintFonts role, float designPx) {
			this.role = role;
			this.size = designPx * 1.8F;
			this.designPx = designPx;
		}

		/**
		 * {@code caps}: the capital height in pixels at 1080p this type is drawn at (r2 ruling, 12-20, the kit's DsType ramp: page
		 * titles 24, section titles 16, row labels and names 14.5, descriptions 12, captions 11; Flint's typeface's capitals are
		 * 0.778 of a design pixel's size here). The old opener and pause-screen types keep their sizes.
		 */
		Type(FlintFonts role, float designPx, float caps) {
			this.role = role;
			this.size = designPx * 1.8F * (caps / (0.778F * designPx));
			this.designPx = designPx;
		}

		FontFace face() {
			FontFace current = face;
			if (current == null) {
				if (UiFont.minecraft()) {
					int s = pixelScale();
					current = PixelFace.fixed(designPx <= 10 ? Math.max(2, s - 1) : s);
				} else {
					current = faceAt(units, scale);
				}
				face = current;
			}
			return current;
		}

		/**
		 * This type in Flint's typeface at {@code u} layout units per R, drawn at {@code s} pixels per unit: its own size, with the
		 * em the whole pixels it is rasterised at ({@link ScaledFont#atPixels}), so window and Menu sizes whose text rounds alike
		 * share the face (12-22, H2: each window size used to make a set of its own, and past 64 faces the nearest old size was
		 * handed out, so text at a new size was drawn at another window's). Pure but for the face table.
		 */
		ScaledFont faceAt(float u, int s) {
			return ScaledFont.atPixels(role, sizeAt(u), s);
		}

		/** Its size in layout units at {@code u} units per R, before the em is rounded to pixels. Pure. */
		float sizeAt(float u) {
			return size * u;
		}

		/** The weight in Flint's own typeface. */
		FlintFonts role() {
			return role;
		}
	}

	/** A piece of text in one {@link Type}: its line is remade only when the text or the type's face changes. */
	static final class Label {
		private final Type type;
		private String text;
		private TextLine line;
		private FontFace madeWith;

		Label(Type type, String text) {
			this.type = type;
			this.text = text;
		}

		TextLine line() {
			FontFace face = type.face();
			if (line == null || madeWith != face) {
				line = new TextLine(face, text, type.tracking);
				madeWith = face;
			}
			return line;
		}

		String text() {
			return text;
		}

		void set(String value) {
			if (!value.equals(text)) {
				text = value;
				line = null;
			}
		}

		/** Width in layout units (letter spacing after the last letter left out). */
		float width(Canvas c) {
			TextLine shown = line();
			float trailing = type.tracking * type.size * units;
			// Measured at the frame's own scale (2.5 at 1440p), the scale the letters are drawn at: never the rounded one.
			return Math.max(0, c.width(shown) / c.unitScale() - trailing);
		}
	}

	// ---------- see-through over a live game ----------

	/** The thinnest fill a see-through frame takes (glass at 100 %; the flat look stops at 0.5, {@link #seeThroughFor}). */
	static final float SEE_THROUGH_MIN = 0.36F;
	/** The fills' opacity over a live game (General › Menu transparency, and more opaque without the blur); 1 is solid. */
	private static float seeThrough = 1;
	/** Whether this frame's blocks are drawn see-through (the Right Shift menu over a live game, while it paints). */
	private static boolean seeThroughOn;
	/** The grey text's contrast bar (WCAG AA), kept over a see-through fill: grey text lightens toward the text as needed. */
	static final double GREY_TEXT_CONTRAST = 4.5;
	/** The backdrop the bar is checked over: the game's average, blurred or not (a mid grey). */
	static final int BACKDROP = 0xFF808080;

	/**
	 * The fill opacity for transparency {@code percent} (0 solid .. 50): over a blurred game {@code 1 - percent}, over a sharp one
	 * 13 points more (as the menu always was: the sharp game behind text needs more cover). Pure.
	 */
	static float seeThroughFor(int percent, boolean blurred) {
		float a = 1 - Math.clamp(percent, 0, 50) / 100.0F + (blurred ? 0 : 0.13F);
		return Math.clamp(a, 0.5F, 1);
	}

	/** This frame's fill opacity (the Right Shift menu sets it while it paints over a live game); a change remakes the colours. */
	static void useSeeThrough(float alpha, boolean on) {
		seeThroughOn = on;
		float a = Math.clamp(alpha, SEE_THROUGH_MIN, 1);
		if (Math.abs(a - seeThrough) > 1e-4F) {
			seeThrough = a;
			if (applied) {
				blendStart = -1;
				computeColors(theme.look());
			}
		}
	}

	/** The see-through fill's opacity now. */
	static float seeThrough() {
		return seeThrough;
	}

	/** Blocks drawn after this are solid again (the menu finished its frame). */
	static void endSeeThrough() {
		seeThroughOn = false;
	}

	/**
	 * {@code grey} made readable over a fill of {@code bg} at {@code alpha} over the mid-grey {@link #BACKDROP}: unchanged when it
	 * already keeps {@link #GREY_TEXT_CONTRAST}, else lightened (darkened on a light look) toward {@code text} just enough. Pure.
	 */
	static int readableGrey(int grey, int text, int bg, float alpha) {
		return readableGrey(grey, text, bg, alpha, BACKDROP, 0);
	}

	/**
	 * {@link #readableGrey(int, int, int, float)} over {@code backdrop} (glass checks it over a hard scene), with {@code layer} on
	 * the fill (a glass card's white; 0 none). Pure.
	 */
	static int readableGrey(int grey, int text, int bg, float alpha, int backdrop, int layer) {
		if (alpha >= 0.999F) {
			return grey;
		}
		int behind = Palette.over(layer, Palette.over(Palette.withAlpha(bg, alpha), backdrop));
		for (int i = 0; i <= 20; i++) {
			int c = Palette.lerp(grey, text, i / 20.0F);
			if (contrast(c, behind) >= GREY_TEXT_CONTRAST) {
				return c;
			}
		}
		return text;
	}

	/** WCAG contrast of two opaque colours. Pure. */
	static double contrast(int a, int b) {
		double la = Palette.luminance(a);
		double lb = Palette.luminance(b);
		return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
	}

	// ---------- scale ----------

	/**
	 * The smallest factor (window pixels per R): the text is Minecraft's font at 2× at least ({@link #pixelScale}), and a smaller
	 * layout couldn't hold it; a smaller window gives the menu's window less room instead (it never leaves the screen).
	 */
	static final float MIN_FACTOR = 0.43F;
	/**
	 * The largest: twice the reference's own size, so the menu keeps growing with the window past 3200 × 2000 (a 4K window with
	 * UI Scaling above 1, a 5K or 8K screen) instead of shrinking into its middle.
	 */
	static final float MAX_FACTOR = 2.0F;

	/** Window pixels per R. */
	private static float factor = 0.6F;
	/** The interface scale (window pixels per layout unit). */
	private static int scale = 2;
	/** Layout units per R. */
	private static float units = 0.3F;

	/**
	 * Screen pixels per pixel of Minecraft's font for the menu's text: 2 up to about a 1440p window, then growing with it
	 * (4 at 4K, 5 at 5K), so text keeps close to Dawn's sizes and never falls to 1, where it is too small to read.
	 */
	static int pixelScale() {
		return pixelScaleFor(factor);
	}

	private MenuStyle() {
	}

	/**
	 * Fits the reference to a {@code pxW × pxH} window: the factor that makes the reference fill it as it fills its own
	 * 3200 × 2000 canvas (in steps of 0.01, between 0.43 and 2), and a whole interface scale near a third of it. Fonts are
	 * remade only when the result changes. Returns the interface scale.
	 */
	static int apply(int pxW, int pxH) {
		int s = scaleFor(fit(pxW, pxH));
		applyAt(pxW, pxH, s);
		return scale;
	}

	/** The whole interface scale {@link #apply} picks at factor {@code f}: near a third of it, at least 1. Pure. */
	static int scaleFor(float f) {
		return Math.max(1, Math.round(f * 3.2F));
	}

	/**
	 * The reference's proportions at an interface scale the screen chose itself ({@code s} window pixels per layout unit):
	 * the HUD page keeps the kit's own scale for the editor's marks and tooltips, and its controls still size from R.
	 */
	static void applyAt(int pxW, int pxH, int s) {
		float f = fit(pxW, pxH);
		syncFont();
		if (f != factor || s != scale || Type.WORDMARK.face == null) {
			factor = f;
			scale = s;
			units = f / s;
			for (Type type : Type.values()) {
				type.face = null;
			}
		}
	}

	/**
	 * {@link #applyAt} for a screen drawn at an exact, possibly half-step scale ({@code unitScale} window pixels per unit: the
	 * Right Shift menu's own, as the Cosmetics and Store tabs now take): the reference's proportions in those units, so a design
	 * pixel is the same size on the window whichever scale the screen is at.
	 */
	static void applyExact(int pxW, int pxH, float unitScale) {
		float f = fit(pxW, pxH);
		int s = Math.max(1, Math.round(unitScale));
		float u = f / Math.max(0.5F, unitScale);
		syncFont();
		if (f != factor || s != scale || u != units || Type.WORDMARK.face == null) {
			factor = f;
			scale = s;
			units = u;
			for (Type type : Type.values()) {
				type.face = null;
			}
		}
	}

	/** The reference's factor for a {@code pxW × pxH} window, times General › Menu size (the window still bounds the menu). */
	private static float fit(int pxW, int pxH) {
		return factorFor(pxW, pxH, menuZoom());
	}

	/**
	 * The faces the Right Shift window draws its text in for a {@code pxW × pxH} window, as {@link #apply} would choose them,
	 * without changing the current ones: each type's own size in Flint's typeface (none with Minecraft's font, a bitmap that
	 * needs nothing made). For the font warm-up ({@link ModMenuScreen#menuFonts}). Pure but for the settings it reads.
	 */
	static List<FontFace> facesFor(int pxW, int pxH) {
		return facesAt(fit(pxW, pxH));
	}

	/**
	 * {@link #facesFor} at factor {@code f}: the faces {@link #apply} gives the types at a window of that factor ({@link
	 * Type#faceAt}). Pure but for the font setting and the face table.
	 */
	static List<FontFace> facesAt(float f) {
		if (UiFont.minecraft()) {
			return List.of();
		}
		int s = scaleFor(f);
		float u = f / s;
		List<FontFace> faces = new ArrayList<>();
		for (Type type : Type.values()) {
			faces.add(type.faceAt(u, s));
		}
		return faces;
	}

	/**
	 * The types' faces now, for QA's log: the factor and scale, then each type's em in pixels at that scale ("-" for one not made
	 * yet; "minecraft" with Minecraft's font). Makes no face. Render thread.
	 */
	static String typeSizes() {
		StringBuilder out = new StringBuilder("f=").append(factor).append(" s=").append(scale);
		if (UiFont.minecraft()) {
			return out.append(" minecraft").toString();
		}
		for (Type type : Type.values()) {
			FontFace made = type.face;
			out.append(' ').append(type.name()).append('=').append(made == null ? "-" : String.valueOf(Math.round(made.size() * scale)));
		}
		return out.toString();
	}

	/**
	 * The fonts every type is drawn in now (the style as the screen shown last applied it), at {@code scale} pixels per unit: what
	 * that screen's text needs made. None with Minecraft's font. For MenuRehearsal.
	 */
	static List<com.flintclient.client.platform.FontRef> fontsAt(int scale) {
		List<com.flintclient.client.platform.FontRef> fonts = new ArrayList<>();
		if (UiFont.minecraft()) {
			return fonts;
		}
		for (Type type : Type.values()) {
			fonts.add(type.face().forScale(scale));
		}
		return fonts;
	}

	/**
	 * The window's scale {@code base} at Menu size {@code zoom}, on the half steps Flint's pages are drawn at (Small a half step
	 * or more down, Large a half step or more up, so each choice shows), never under 1 nor past what keeps a 640 x 360 page
	 * inside the window. Pure.
	 */
	static float sizedScale(float base, float zoom, int windowW, int windowH) {
		float scaled = base * zoom / com.flintclient.client.control.model.MenuSize.MEDIUM.zoom();
		// Under 2 (windows under about 1080 px tall) a half step is a third of the size: Small went from 1.5 to 1, where text is
		// 6 to 7 px (fit review 12-22). There the steps are quarters, and Small never goes under SMALLEST (body text 12 px).
		float step = base < 2 ? 0.25F : 0.5F;
		if (scaled < base - 1e-3F) {
			float down = Math.min(base - step, (float) Math.floor(scaled / step) * step);
			return Math.max(Math.min(SMALLEST, base), Math.max(1F, down));
		}
		if (scaled > base + 1e-3F) {
			// The most a 640 x 360 page still fits the window at, to a twentieth (1024 x 768: 1.6, so Large shows there too).
			float cap = Math.max(base, (float) Math.floor(Math.min(windowW / 640F, windowH / 360F) * 20) / 20F);
			return Math.min(cap, Math.max(base + step, (float) Math.ceil(scaled / step) * step));
		}
		return base;
	}

	/** The least scale Small takes a page to (it never shrinks a page already under it): body text 12.5 px, captions 10 px. */
	static final float SMALLEST = 1.25F;

	/** General › Menu size as a share of the window-fitted size (Medium's before the settings are loaded). */
	static float menuZoom() {
		try {
			return ControlState.settings().game(GameOptions.MENU_SIZE).zoom();
		} catch (RuntimeException | LinkageError ignored) {
			return GameOptions.MENU_SIZE.defaultValue().zoom();
		}
	}

	/**
	 * The factor for a {@code pxW × pxH} window at UI Scaling {@code zoom}: the reference filling it as it fills its own 3200 ×
	 * 2000 canvas, in steps of 0.01, from {@link #MIN_FACTOR} to {@link #MAX_FACTOR}. Pure.
	 */
	static float factorFor(int pxW, int pxH, float zoom) {
		return Math.clamp(Math.round(Math.min(pxW / 3200.0F, pxH / 2000.0F) * zoom * 100) / 100.0F, MIN_FACTOR, MAX_FACTOR);
	}

	/**
	 * Minecraft's font scale for the menu's text at factor {@code f} ({@link #pixelScale}): the largest whole scale whose text is
	 * at most a tenth larger than Dawn's at that factor (2× is Dawn's own size at 1080p, factor 0.54), so text grows in step
	 * with the window (4× at 4K, as 2× at 1080p) without outgrowing the layout; never under 2. Pure.
	 */
	static int pixelScaleFor(float f) {
		return Math.max(2, (int) Math.floor(f * 3.6F * 1.1F));
	}

	/**
	 * How much more room the text takes than the layout gives it, at least 1: Minecraft's font is drawn at whole pixel scales
	 * (2× at 1080p, where it matches Dawn's sizes), so on a smaller window it stays 2× while the layout shrinks (1.29 at 1280 ×
	 * 720). Parts that hold text (the mods grid's cards) give it that much more room there.
	 */
	static float textRoom() {
		// Flint's own typeface scales with the layout, as the reference's text: it needs no more room than it gives.
		return UiFont.minecraft() ? textRoomFor(factor) : 1;
	}

	/** The font setting ({@link UiFont#version}) the type was made in. */
	private static int typeFont = UiFont.version();

	/** A change of the font setting remakes the type (each label then remakes its line) and the looks made from it. */
	private static void syncFont() {
		int now = UiFont.version();
		if (now != typeFont) {
			typeFont = now;
			for (Type type : Type.values()) {
				type.face = null;
			}
			version++;
		}
	}

	/** {@link #textRoom} at factor {@code f}. Pure. */
	static float textRoomFor(float f) {
		return Math.max(1, pixelScaleFor(f) / 2.0F / (f * 1.8F));
	}

	/**
	 * A page's title block across its {@code bar}-tall header from {@code left} to {@code right} (64 design px, centred), as
	 * every settings page has; returns where its text starts.
	 */
	static float titleBlock(Canvas c, float left, float y, float right, float bar) {
		float bh = d(64);
		block(c, left, y + (bar - bh) / 2, right - left, bh, radius(), 0, 0);
		return left + d(20);
	}

	/** Dawn's tooltip: the panel colour (#2C3033), 8 design pixels round (in the kit's units before {@link #tooltipScale}), white title, grey text. */
	static com.flintclient.client.ui.kit.KitScreen.TooltipLook tooltipLook() {
		int panel = theme.look() == MenuTheme.Look.FLINT ? 0xFF2C3033 : Palette.lerp(BG, TEXT, 0.13F);
		return new com.flintclient.client.ui.kit.KitScreen.TooltipLook(panel, 0, d(8) / tooltipScale(), TEXT, NEUTRAL);
	}

	/** How much larger than the kit's own the menu's tooltips are: their type as large as a row's note. */
	static float tooltipScale() {
		return Math.max(1, r(26) / 5.2F);
	}

	/** {@code ref} reference pixels in layout units. */
	static float r(float ref) {
		return ref * units;
	}

	/** {@code px} of the design the controls are drawn to (pixels of a 1920 × 1080 window) in layout units. */
	static float d(float px) {
		return r(px * 1.8F);
	}

	/** The design's 8 px corner. */
	static float radius() {
		return d(8);
	}

	/**
	 * A block, the menu's one surface: flat, one fill and a 1 px edge (no sheen, no glow). {@code hover} lightens both a little;
	 * {@code active} turns it all the accent.
	 */
	static void block(Canvas c, float x, float y, float w, float h, float radius, float hover, float active) {
		int x0 = c.px(x);
		int y0 = c.px(y);
		int pw = c.px(x + w) - x0;
		int ph = c.px(y + h) - y0;
		int rp = c.px(radius);
		if (active >= 0.999F) {
			c.roundRect(x0, y0, pw, ph, rp, ACCENT);
			return;
		}
		if (glassNow()) {
			glassBlock(c, x0, y0, pw, ph, rp, hover, active);
			return;
		}
		// Flat, as the Library and Discover tiles: one fill and a 1 px edge. The pointer lightens both a little toward white
		// (never the accent); the accent is kept for what is chosen.
		int b = Math.max(1, com.flintclient.client.ui.kit.Kit.hairline(c));
		int edge = Palette.lerp(RING_LIGHT, HOVER_LIGHT, hover);
		int fill = Palette.lerp(BG2, HOVER_LIGHT, 0.22F * hover);
		if (seeThroughOn && seeThrough < 0.999F) {
			// Over a live game: the fill see-through (General › Menu transparency), the edge an outline so it doesn't show through.
			c.ring(x0, y0, pw, ph, rp, b, edge);
			c.roundRect(x0 + b, y0 + b, pw - 2 * b, ph - 2 * b, Math.max(0, rp - b), Palette.withAlpha(fill, seeThrough));
		} else {
			c.roundRect(x0, y0, pw, ph, rp, edge);
			c.roundRect(x0 + b, y0 + b, pw - 2 * b, ph - 2 * b, Math.max(0, rp - b), fill);
		}
		if (active > 0.001F) {
			c.roundRect(x0, y0, pw, ph, rp, Palette.withAlpha(ACCENT, active));
		}
	}

	/**
	 * A block outside the window, in the header (the date and time, the tabs, the profile, Recap, Close): always solid, in one
	 * slate fill whatever the game behind it, with a 1 px edge; the pointer lightens it a little toward white. {@code active}
	 * turns it the accent (the open tab). With Glass on it is a glass block like the rest.
	 */
	static void headerBlock(Canvas c, float x, float y, float w, float h, float radius, float hover, float active) {
		if (glassNow()) {
			block(c, x, y, w, h, radius, hover, active);
			return;
		}
		int x0 = c.px(x);
		int y0 = c.px(y);
		int pw = c.px(x + w) - x0;
		int ph = c.px(y + h) - y0;
		int rp = c.px(radius);
		if (active >= 0.999F) {
			c.roundRect(x0, y0, pw, ph, rp, ACCENT);
			return;
		}
		int b = Math.max(1, com.flintclient.client.ui.kit.Kit.hairline(c));
		c.roundRect(x0, y0, pw, ph, rp, Palette.lerp(RING_LIGHT, HOVER_LIGHT, hover));
		c.roundRect(x0 + b, y0 + b, pw - 2 * b, ph - 2 * b, Math.max(0, rp - b), Palette.lerp(HEADER_BLOCK, TEXT, 0.08F * hover));
		if (active > 0.001F) {
			c.roundRect(x0, y0, pw, ph, rp, Palette.withAlpha(ACCENT, active));
		}
	}

	/**
	 * The window as frosted glass over a live game ({@link #block} made see-through): the same fill and top light at
	 * {@code alpha}, over the blurred game when the menu blur is on, and the fine edge drawn as an outline so it doesn't show
	 * through the fill.
	 */
	static void glass(Canvas c, float x, float y, float w, float h, float radius, float alpha) {
		int x0 = c.px(x);
		int y0 = c.px(y);
		int pw = c.px(x + w) - x0;
		int ph = c.px(y + h) - y0;
		int rp = c.px(radius);
		if (glassColors) {
			glassSheet(c, x0, y0, pw, ph, rp, alpha);
			return;
		}
		int b = Math.max(1, c.px(d(1.25F)));
		c.roundGradient(x0 + b, y0 + b, pw - 2 * b, ph - 2 * b, Math.max(0, rp - b), Palette.withAlpha(BG2, alpha), Palette.withAlpha(BG, alpha));
		c.ring(x0, y0, pw, ph, rp, b, Palette.lerp(RING_LIGHT, HOVER_LIGHT, 0.5F));
	}

	/** A block held down: it dims a touch, as if pressed into the window. */
	static void pressed(Canvas c, float x, float y, float w, float h, float radius, float press) {
		if (press > 0.01F) {
			int x0 = c.px(x);
			int y0 = c.px(y);
			// On glass a press lights the pane a touch (the text's colour at 10 %) and settles, crisp, without a dark flash.
			int tint = glassNow() ? Palette.withAlpha(TEXT, 0.10F * press) : Palette.withAlpha(0xFF000000, 0.22F * press);
			c.roundRect(x0, y0, c.px(x + w) - x0, c.px(y + h) - y0, c.px(radius), tint);
		}
	}

	// ---------- glass surfaces ----------

	/**
	 * A block on glass: a layer lighter than the sheet (white over it, a little more under the pointer), one faint hairline that
	 * warms under the pointer, and a 1 px light along its top edge between the corners. At rest from the cached picture.
	 */
	private static void glassBlock(Canvas c, int x0, int y0, int pw, int ph, int rp, float hover, float active) {
		if (pw <= 0 || ph <= 0) {
			return;
		}
		int b = Math.max(1, com.flintclient.client.ui.kit.Kit.hairline(c));
		int edge = Palette.lerp(GLASS_EDGE, GLASS_EDGE_HOVER, hover);
		int top = Palette.lerp(GLASS_LAYER_TOP, GLASS_LAYER_HOVER, hover);
		int low = Palette.lerp(GLASS_LAYER_LOW, GLASS_LAYER_TOP, hover);
		if (!onSheet(c, x0, y0, pw, ph)) {
			// Off the window's sheet (the tabs, the date and profile blocks over the game): its own tint under the layer, so it
			// reads over a bright sky as on the window.
			top = layered(top, Palette.withAlpha(BG2, seeThrough));
			low = layered(low, Palette.withAlpha(BG, seeThrough));
		}
		int band = Math.max(1, Math.min((ph - 2 * b) / 3, c.px(d(40))));
		boolean cached = active <= 0.001F && (hover <= 0.001F || hover >= 0.999F)
			&& c.cachedBlock(x0, y0, pw, ph, rp, b, band, edge, edge, edge, top, low, GLASS_SHEEN);
		if (!cached) {
			c.ring(x0, y0, pw, ph, rp, b, edge);
			c.roundGradient(x0 + b, y0 + b, pw - 2 * b, ph - 2 * b, Math.max(0, rp - b), top, low);
		}
		// The top light: inside the top edge, between the corners' curves.
		if (pw > 2 * rp) {
			c.fill(x0 + rp, y0 + b, x0 + pw - rp, y0 + 2 * b, Palette.lerp(GLASS_HIGHLIGHT, GLASS_EDGE_HOVER, 0.5F * hover));
		}
		if (active > 0.001F) {
			c.roundRect(x0, y0, pw, ph, rp, Palette.withAlpha(ACCENT, active));
		}
	}

	/** The window's sheet as last drawn (canvas pixels: x0, y0, x1, y1); empty until it is. */
	private static final int[] SHEET = new int[4];

	/** Where {@link #onSheet} cuts a block to the part that shows. */
	private static final int[] SHOWN = new int[4];

	/**
	 * Whether the pixel box, as much of it as shows inside the open clip, lies on the window's sheet. A card half scrolled under
	 * the tab row or past the window's bottom is still on the sheet: its hidden part is cut away, so it stays clear glass like
	 * the cards around it instead of taking the off-sheet tint (a dark fill).
	 */
	private static boolean onSheet(Canvas c, int x0, int y0, int w, int h) {
		SHOWN[0] = x0;
		SHOWN[1] = y0;
		SHOWN[2] = x0 + w;
		SHOWN[3] = y0 + h;
		return !c.visiblePart(SHOWN) || insideSheet(SHOWN[0], SHOWN[1], SHOWN[2], SHOWN[3]);
	}

	/** Whether the pixel box ({@code x0, y0, x1, y1}) lies on the window's sheet as last drawn. */
	static boolean insideSheet(int x0, int y0, int x1, int y1) {
		return x0 >= SHEET[0] && y0 >= SHEET[1] && x1 <= SHEET[2] && y1 <= SHEET[3];
	}

	/** {@code top} over {@code bottom}, both see-through: one colour that looks the same as the two drawn in turn. Pure. */
	static int layered(int top, int bottom) {
		float at = (top >>> 24) / 255.0F;
		float ab = (bottom >>> 24) / 255.0F;
		float a = at + ab * (1 - at);
		if (a <= 0) {
			return 0;
		}
		int out = Math.round(a * 255) << 24;
		for (int shift = 0; shift <= 16; shift += 8) {
			float ct = (top >> shift) & 255;
			float cb = (bottom >> shift) & 255;
			out |= Math.clamp(Math.round((ct * at + cb * ab * (1 - at)) / a), 0, 255) << shift;
		}
		return out;
	}

	/**
	 * The window's sheet on glass: the theme's background at {@code alpha} over the blurred game (clear, no grain), one faint
	 * hairline and the top light, fading toward the corners.
	 */
	private static void glassSheet(Canvas c, int x0, int y0, int pw, int ph, int rp, float alpha) {
		if (pw <= 0 || ph <= 0) {
			return;
		}
		SHEET[0] = x0;
		SHEET[1] = y0;
		SHEET[2] = x0 + pw;
		SHEET[3] = y0 + ph;
		int b = Math.max(1, com.flintclient.client.ui.kit.Kit.hairline(c));
		c.roundGradient(x0 + b, y0 + b, pw - 2 * b, ph - 2 * b, Math.max(0, rp - b), Palette.withAlpha(BG2, alpha), Palette.withAlpha(BG, alpha));
		c.ring(x0, y0, pw, ph, rp, b, GLASS_EDGE);
		int span = pw - 2 * rp;
		if (span > 8) {
			int clear = GLASS_HIGHLIGHT & 0x00FFFFFF;
			c.roundLinear(x0 + rp, y0 + b, span, b, 0, 90, new int[] {clear, GLASS_HIGHLIGHT, GLASS_HIGHLIGHT, GLASS_HIGHLIGHT, clear},
				Math.max(2, span / 32));
		}
	}

	/** A chosen block's 2 px accent ring, just inside its edge ({@code t}: how chosen it looks). */
	static void chosen(Canvas c, float x, float y, float w, float h, float radius, float t) {
		if (t > 0.01F) {
			ring(c, x, y, w, h, radius, Math.max(1, c.px(d(2))), Palette.withAlpha(ACCENT, t));
		}
	}

	/**
	 * Was a 3 px halo outside a control's edge under the pointer; the menu's controls now answer the pointer with their own fill
	 * only (no glow), so this draws nothing. Kept so every caller stays one line.
	 */
	static void halo(Canvas c, float x, float y, float w, float h, float radius, float t, int argb) {
	}

	/**
	 * A chip in one of the menu's two styles: the neutral chip ({@code accent} 0) or the accent-outline chip ({@code accent} 1),
	 * eased between them for a filter being chosen; the pointer deepens the fill and edge a little. 8 design px corners, a 1 px
	 * edge, flat. Words go on in {@link #chipInk}.
	 */
	/** The Old UI Right Shift menu's 1.0.8 colours are on (computeColors): a selected chip is a solid accent block. */
	static boolean oldColors;

	static void chip(Canvas c, float x, float y, float w, float h, float accent, float hover) {
		int on = oldColors ? CHIP_SELECTED : Palette.lerp(PILL, PILL_HOVER, hover);
		int fill = Palette.lerp(Palette.lerp(CHIP, CHIP_HOVER, hover), on, accent);
		int edge = Palette.lerp(Palette.lerp(CHIP_EDGE, CHIP_EDGE_HOVER, hover), oldColors ? CHIP_SELECTED : PILL_EDGE, accent);
		float rad = Math.min(radius(), h / 2);
		box(c, x, y, w, h, rad, fill);
		ring(c, x, y, w, h, rad, Math.max(1, c.px(d(1))), edge);
	}

	/** A chip's words: grey on the neutral chip (white under the pointer), the accent's text on the accent chip. */
	static int chipInk(float accent, float hover) {
		return Palette.lerp(Palette.lerp(CHIP_TEXT, TEXT, hover * 0.6F), oldColors ? CHIP_SELECTED_TEXT : CHIP_ACCENT_TEXT, accent);
	}

	/**
	 * Dawn's buttons: primary (the accent, white text) or secondary (the text at 5%, grey text); the pointer lightens the fill
	 * (the accent toward its hover shade, the soft fill to the 10% one), with no ring around it.
	 */
	static void button(Canvas c, float x, float y, float w, float h, boolean primary, float hover, float press) {
		float rad = Math.min(radius(), h / 2);
		int fill = primary ? Palette.lerp(ACCENT, ACCENT_HOVER, hover) : Palette.lerp(SOFT, SOFT_ON_BLOCK, hover);
		fill = Palette.lerp(fill, 0xFF000000, press * 0.15F);
		box(c, x, y, w, h, rad, fill);
	}

	/**
	 * Something is loading: three small skeleton blocks centred on ({@code cx}, {@code cy}) that breathe together, from full to
	 * 55% and back over 1.6 s (still with reduced motion). {@code since}: when the wait began (milliseconds).
	 */
	static void skeleton(Canvas c, float cx, float cy, long since) {
		float k = 1;
		if (!com.flintclient.client.ui.kit.Kit.reduced()) {
			double phase = ((com.flintclient.client.platform.Clock.millis() - since) % 1600L) / 1600.0;
			k = 0.775F + 0.225F * (float) Math.cos(phase * 2 * Math.PI);
		}
		float bw = d(10);
		float bh = d(6);
		int ink = Palette.withAlpha(TEXT, 0.22F * k);
		for (int i = 0; i < 3; i++) {
			box(c, cx - d(14) + i * d(14) - bw / 2, cy - bh / 2, bw, bh, bh / 2, ink);
		}
	}

	/** An empty state's mark: a faint disc (the text at 6%) with {@code glyph} in the grey. */
	static void emptyMark(Canvas c, Glyph glyph, float cx, float cy, float disc, float glyphSize) {
		box(c, cx - disc / 2, cy - disc / 2, disc, disc, disc / 2, Palette.withAlpha(TEXT, 0.06F));
		glyph.draw(c, cx, cy, glyphSize, NEUTRAL);
	}

	/** A hairline of the reference (2 R) in whole window pixels, never under one. */
	static int edge() {
		return Math.max(1, Math.round(2 * factor));
	}

	// ---------- drawing helpers (pixel-snapped through the canvas) ----------

	/** A corner radius as drawn. */
	static float round(float radius) {
		return radius;
	}

	static void box(Canvas c, float x, float y, float w, float h, float radius, int argb) {
		radius = round(radius);
		int x0 = c.px(x);
		int y0 = c.px(y);
		c.roundRect(x0, y0, c.px(x + w) - x0, c.px(y + h) - y0, c.px(radius), argb);
	}

	/** The thin edge of the empty "Transparent" box, and the red line across it. */
	private static final int CLEAR_EDGE = 0xFFB4B4B4;
	private static final int SLASH = 0xFFE5484D;

	/**
	 * "Transparent": an empty box (a thin light edge, nothing inside, so whatever is behind shows through) with a thin red
	 * line from its bottom-left corner to its top-right one. The line's ends stop where the rounded corners begin, so it
	 * meets the edge cleanly at any size.
	 */
	static void transparent(Canvas c, float x, float y, float w, float h, float radius) {
		int x0 = c.px(x);
		int y0 = c.px(y);
		int pw = c.px(x + w) - x0;
		int ph = c.px(y + h) - y0;
		if (pw <= 0 || ph <= 0) {
			return;
		}
		int small = Math.min(pw, ph);
		int edge = Math.max(1, Math.round(small / 28.0F));
		int r = c.px(round(radius));
		c.ring(x0, y0, pw, ph, r, edge, CLEAR_EDGE);
		// The line: square steps of its thickness, from just inside one corner's curve to just inside the opposite one's.
		int t = Math.max(1, Math.round(small / 16.0F));
		int inset = edge + Math.round(r * 0.3F);
		int sx0 = x0 + inset;
		int sy0 = y0 + ph - inset - t;
		int sx1 = x0 + pw - inset - t;
		int sy1 = y0 + inset;
		int steps = Math.max(Math.abs(sx1 - sx0), Math.abs(sy1 - sy0));
		for (int i = 0; i <= steps; i++) {
			int px = sx0 + Math.round((sx1 - sx0) * i / (float) Math.max(1, steps));
			int py = sy0 + Math.round((sy1 - sy0) * i / (float) Math.max(1, steps));
			c.fill(px, py, px + t, py + t, SLASH);
		}
	}

	static void framed(Canvas c, float x, float y, float w, float h, float radius, int fill, int border) {
		radius = round(radius);
		int x0 = c.px(x);
		int y0 = c.px(y);
		c.panel(x0, y0, c.px(x + w) - x0, c.px(y + h) - y0, c.px(radius), edge(), border, fill);
	}

	static void ring(Canvas c, float x, float y, float w, float h, float radius, int thickness, int argb) {
		radius = round(radius);
		int x0 = c.px(x);
		int y0 = c.px(y);
		c.ring(x0, y0, c.px(x + w) - x0, c.px(y + h) - y0, c.px(radius), thickness, argb);
	}

	/** A keyboard-focus ring just outside the box. */
	static void focusRing(Canvas c, float x, float y, float w, float h, float radius, float focus) {
		if (focus > 0.01F) {
			float out = r(5);
			ring(c, x - out, y - out, w + 2 * out, h + 2 * out, radius + out, Math.max(1, Math.round(3 * factor)),
				Palette.withAlpha(FOCUS, focus));
		}
	}

	/** Draws {@code label} starting at {@code x}, its capitals centred on {@code centerY}. */
	static void text(Canvas c, Label label, float x, float centerY, int argb) {
		TextLine line = label.line();
		c.text(line, c.px(x), c.baselineFor(line, c.px(centerY)), argb);
	}

	/** Draws {@code label} centred on ({@code centerX}, {@code centerY}), cut short with an ellipsis past {@code maxW}. */
	static void centered(Canvas c, Label label, float centerX, float centerY, int argb, float maxW) {
		TextLine line = label.line();
		int max = c.px(maxW);
		int shown = Math.min(c.width(line, max), c.px(label.width(c)));
		c.text(line, c.px(centerX) - shown / 2, c.baselineFor(line, c.px(centerY)), argb, max);
	}

	/** Draws {@code label} from {@code x}, its capitals centred on {@code centerY}, cut short with an ellipsis past {@code maxW}. */
	static void fitted(Canvas c, Label label, float x, float centerY, int argb, float maxW) {
		TextLine line = label.line();
		c.text(line, c.px(x), c.baselineFor(line, c.px(centerY)), argb, Math.max(1, c.px(maxW)));
	}

	/** How far an appearance that began at {@code since} (milliseconds) has come, eased out: 0 to 1 over {@code millis}. */
	static float appear(long since, long millis) {
		float t = Math.clamp((Clock.millis() - since) / (float) millis, 0, 1);
		float u = 1 - t;
		return 1 - u * u * u;
	}

	/** Paints {@code child} as it appears ({@code k} from 0 to 1): faded in and risen from {@code rise} below. */
	static void appearing(Canvas c, com.flintclient.client.ui.kit.Node child, float k, float rise, java.util.function.BiConsumer<Canvas, com.flintclient.client.ui.kit.Node> paint) {
		if (k >= 1) {
			paint.accept(c, child);
			return;
		}
		float opacity = c.opacity();
		c.setOpacity(opacity * k);
		c.pushOffset(0, Math.round((1 - k) * rise * c.scale()));
		try {
			paint.accept(c, child);
		} finally {
			c.popOffset();
			c.setOpacity(opacity);
		}
	}

	/** Eases {@code current} towards {@code on} (the first frame snaps). */
	static float ease(float current, boolean on) {
		return current < 0 ? (on ? 1 : 0) : com.flintclient.client.ui.kit.Kit.approach(current, on ? 1 : 0, 0.05F);
	}

	static void filledIcon(Canvas c, com.flintclient.client.render.FilledIcon icon, float centerX, float centerY, float size, int argb) {
		int px = Math.max(1, c.px(size));
		c.filledIcon(icon, c.px(centerX) - px / 2, c.px(centerY) - px / 2, px, argb);
	}

	static void icon(Canvas c, Icon icon, float centerX, float centerY, float size, int argb) {
		int px = Math.max(1, c.px(size));
		c.icon(icon, c.px(centerX) - px / 2, c.px(centerY) - px / 2, px, argb);
	}
}
