package com.flintclient.client.ui.widget;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;

/**
 * The 1.0.9 look (direction A) for the main menu's own controls, which stay Minecraft widgets (the title screen is Minecraft's
 * {@code TitleScreen}, so its focus, narration and other mods' hooks keep working): every colour, radius, size and icon comes
 * from the kit's tokens ({@link DsTheme}, {@link Ds}, {@link DsIcons}), the same as {@code DsButton} and the kit's cards draw them.
 * A menu unit is a kit unit (MenuScale). Hover changes colour only; nothing moves. Platform-free.
 */
public final class TitleSkin {
	/** The control kinds the menu uses: the kit's button kinds. */
	public enum Kind {
		PRIMARY,
		SECONDARY,
		GHOST
	}

	private TitleSkin() {
	}

	/** A button face in units at ({@code x}, {@code y}), as the kit's {@code DsButton} draws it; returns the ink for its content. */
	public static int button(Canvas c, float x, float y, float w, float h, Kind kind, float hover, float press, float focus, boolean enabled) {
		int fill;
		int border = 0;
		int ink;
		switch (kind) {
			case PRIMARY -> {
				fill = DsTheme.mix(DsTheme.mix(DsTheme.ACCENT, DsTheme.ACCENT_HOVER, hover), DsTheme.ACCENT_PRESS, press);
				ink = DsTheme.ACCENT_INK;
			}
			case SECONDARY -> {
				fill = DsTheme.mix(DsTheme.mix(DsTheme.SURFACE_2, DsTheme.SURFACE_3, hover), DsTheme.over(DsTheme.SURFACE_3, DsTheme.PRESS), press);
				border = DsTheme.mix(DsTheme.LINE, DsTheme.LINE_STRONG, hover);
				ink = DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, Math.max(hover, focus));
			}
			default -> {
				fill = DsTheme.mix(DsTheme.alpha(DsTheme.HOVER, 0), DsTheme.HOVER, hover);
				fill = press > 0 ? DsTheme.mix(fill, DsTheme.PRESS, press) : fill;
				ink = DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, Math.max(hover, focus));
			}
		}
		if (!enabled) {
			fill = kind == Kind.GHOST ? 0 : DsTheme.SURFACE_2;
			border = kind == Kind.GHOST ? 0 : DsTheme.LINE;
			ink = DsTheme.TEXT_4;
		}
		float r = Ds.rControl();
		if (kind != Kind.GHOST && enabled) {
			DsPaint.elevation(c, x, y, w, h, r, 1);
		}
		DsPaint.surface(c, x, y, w, h, r, fill, border);
		DsPaint.focusRing(c, x, y, w, h, r, focus);
		return ink;
	}

	/** The title screen's button words: SemiBold in the font setting's face (UiFont), capitals about 15 px at 1080p. */
	public static final com.flintclient.client.render.FontFace BUTTON_TEXT = com.flintclient.client.render.ScaledFont.exact(
		com.flintclient.client.render.FlintFonts.TITLE_SEMIBOLD, 10.75F);
	/** Its links (Options, Quit Game) and tooltips: Medium, capitals about 14 px at 1080p. */
	public static final com.flintclient.client.render.FontFace LINK_TEXT = com.flintclient.client.render.ScaledFont.exact(
		com.flintclient.client.render.FlintFonts.TITLE_MEDIUM, 10.0F);
	/** Its corner lines (the versions, the copyright): Medium, capitals about 13 px at 1080p. */
	public static final com.flintclient.client.render.FontFace CORNER_TEXT = com.flintclient.client.render.ScaledFont.exact(
		com.flintclient.client.render.FlintFonts.TITLE_MEDIUM, 9.3F);
	/** The event's NEW tab: SemiBold, capitals about 11 px at 1080p (a tab's caption, under the corner lines' 13). */
	public static final com.flintclient.client.render.FontFace CHIP_TEXT = com.flintclient.client.render.ScaledFont.exact(
		com.flintclient.client.render.FlintFonts.TITLE_SEMIBOLD, 8.0F);
	/** The launcher's wordmark (lead 12-20), its size in units: "Flint"'s capitals 64 px at 1080p. */
	public static final float WORDMARK_SIZE = 32.0F / 0.697F;
	/** "Flint": SemiBold, as the launcher's {@code .wordmark}. */
	public static final com.flintclient.client.render.FontFace WORDMARK = com.flintclient.client.render.ScaledFont.exact(
		com.flintclient.client.render.FlintFonts.TITLE_BOLD, WORDMARK_SIZE);
	/** "Client": Medium and dimmer, as the launcher's {@code .wordmark-dim}. */
	public static final com.flintclient.client.render.FontFace WORDMARK_DIM = com.flintclient.client.render.ScaledFont.exact(
		com.flintclient.client.render.FlintFonts.TITLE_MEDIUM, WORDMARK_SIZE);
	/** The launcher's wordmark tracking: -0.01 em. */
	public static final float WORDMARK_TRACKING = -0.01F;
	/** The space between "Flint" and "Client", in ems of the wordmark's size. */
	public static final float WORDMARK_SPACE = 0.26F;

	/**
	 * The quiet bar the Options and Quit Game links sit on (lead 12-20): the buttons' face and hairline, the same radius, so the
	 * links read on any background. In units.
	 */
	public static void linkBar(Canvas c, float x, float y, float w, float h) {
		boolean light = DsTheme.light();
		int px = c.px(x);
		int py = c.px(y);
		int pw = c.px(x + w) - px;
		int ph = c.px(y + h) - py;
		c.panel(px, py, pw, ph, Math.max(2, c.px(x + 3.0F) - px), 1, light ? 0x1F2A2622 : 0x1AFFFFFF, face(light));
	}

	/** The title buttons' resting face: opaque enough that a busy background never muddies the words. */
	static int face(boolean light) {
		// Ice Cream: the one cream every title surface shares (the top bar card, the switch), solid.
		return light ? DsTheme.SURFACE_1 : Palette.withAlpha(DsTheme.SURFACE_2, 0.97F);
	}

	/** The title button's face in the theme's surface ({@link #tile}). */
	public static int titleButton(Canvas c, float x, float y, float w, float h, float hover, float press, float focus, boolean enabled) {
		return tile(c, x, y, w, h, hover, press, focus, enabled, false);
	}

	/**
	 * The title screen's buttons, in Flint's own look (lead 12-20: no bevel, no foot, no vanilla grey): a flat face with a 3-unit
	 * (6 px at 1080p) radius and a one-pixel hairline. The face is the theme's surface at 88 % (cream on Ice Cream), or the
	 * theme's accent for the main action ({@code accent}). Its hairline is white at 10 % on dark themes, ink at 12 % on light ones.
	 * Hover lightens the face a step and turns the hairline the accent (the button eases, about 90 ms); keyboard focus turns the
	 * hairline the accent as well. A press puts the words a pixel lower ({@link #titleTextY(float, float, float)}). No glow. Returns
	 * the ink for its words.
	 */
	public static int tile(Canvas c, float x, float y, float w, float h, float hover, float press, float focus, boolean enabled,
		boolean accent) {
		boolean light = DsTheme.light();
		int fill;
		int ink;
		int edge = Math.max(hover, focus) > 0 ? Math.round(Math.max(hover, focus) * 255) : 0;
		int hair = light ? 0x1F2A2622 : 0x1AFFFFFF;
		int border = DsTheme.mix(hair, DsTheme.ACCENT, edge / 255.0F);
		if (accent) {
			// Pressed (lead 12-20): the theme's accent-press in full and the hover rim gone, so a press never reads as a hover.
			fill = DsTheme.mix(DsTheme.mix(DsTheme.ACCENT, DsTheme.ACCENT_HOVER, hover), DsTheme.ACCENT_PRESS, press);
			ink = DsTheme.ACCENT_INK;
			border = DsTheme.mix(DsTheme.mix(fill, DsTheme.ACCENT_HOVER, Math.max(hover, focus)), fill, press);
		} else {
			// A little see-through (owner 12-21, 11:05 PM): the live background shows faintly through the face.
			int base = Palette.withAlpha(face(light), light ? 0.9F : 0.84F);
			int lifted = Palette.withAlpha(light ? DsTheme.SURFACE_2 : DsTheme.SURFACE_3, 0.98F);
			// Pressed: the face sinks below rest (darker on dark themes, a step of ink on light ones) and the rim goes quiet.
			int pressed = light ? DsTheme.mix(base, 0xFF2A2622, 0.10F) : DsTheme.mix(base, 0xFF000000, 0.35F);
			fill = DsTheme.mix(DsTheme.mix(base, lifted, hover), pressed, press);
			ink = DsTheme.TEXT;
			border = DsTheme.mix(border, DsTheme.mix(hair, DsTheme.ACCENT, focus), press);
		}
		if (!enabled) {
			fill = Palette.withAlpha(light ? DsTheme.SURFACE_1 : DsTheme.SURFACE_2, 0.6F);
			ink = DsTheme.TEXT_4;
			border = hair;
		}
		int px = c.px(x);
		int py = c.px(y);
		int pw = c.px(x + w) - px;
		int ph = c.px(y + h) - py;
		int radius = Math.max(2, c.px(x + 3.0F) - px);
		c.panel(px, py, pw, ph, radius, 1, border, fill);
		topLight(c, px, py, pw, ph, radius, press);
		foot(c, px, py, pw, ph, radius, fill, press);
		return ink;
	}

	/**
	 * The title buttons' foot (owner 12-20, r6): one device pixel along the bottom inside the rim, a step darker than the face, so
	 * the flat face reads as a button; gone while pressed (the face has sunk). No glow, no bevel.
	 */
	static void foot(Canvas c, int px, int py, int pw, int ph, int radius, int fill, float press) {
		if (press >= 0.5F || ph < 6) {
			return;
		}
		int dark = DsTheme.mix(fill | 0xFF000000, 0xFF000000, DsTheme.light() ? 0.12F : 0.45F);
		c.fill(px + radius, py + ph - 2, px + pw - radius, py + ph - 1, Palette.withAlpha(dark, ((fill >>> 24) & 0xFF) / 255.0F));
	}

	/** How long the title's buttons take to answer the pointer (hover, focus), in ms. */
	public static final float HOVER_MILLIS = 90.0F;

	/**
	 * The title buttons' top light (owner 12-21, 11:05 PM: a little depth, no bevel, no glow): one device pixel along the top
	 * inside the rim, a touch lighter than the face, opposite the foot's shade; gone while pressed (the face has sunk).
	 */
	static void topLight(Canvas c, int px, int py, int pw, int ph, int radius, float press) {
		if (press >= 0.5F || ph < 6) {
			return;
		}
		c.fill(px + radius, py + 1, px + pw - radius, py + 2, DsTheme.light() ? 0x99FFFFFF : 0x14FFFFFF);
	}

	/** The seasonal event button's orange (r6): rest, hover, press. Fixed, whatever the theme (the season's own colour). */
	public static final int EVENT = 0xFFD8642C;
	public static final int EVENT_HOVER = 0xFFE47438;
	public static final int EVENT_PRESS = 0xFFC05522;

	/** The seasonal event button's face: the season's orange, the same shape and foot as the others, white words. Returns the ink. */
	public static int event(Canvas c, float x, float y, float w, float h, float hover, float press, float focus, boolean enabled) {
		int fill = DsTheme.mix(DsTheme.mix(EVENT, EVENT_HOVER, hover), EVENT_PRESS, press);
		int border = DsTheme.mix(DsTheme.mix(fill, 0xFFF2A070, hover), fill, press);
		// Keyboard focus: a 2 px rim in the words' white (a lighter orange rim alone hardly showed on the orange face).
		boolean focused = focus > 0.5F && press < 0.5F;
		if (focused) {
			border = DsTheme.mix(border, 0xFFFFFFFF, focus);
		}
		int px = c.px(x);
		int py = c.px(y);
		int pw = c.px(x + w) - px;
		int ph = c.px(y + h) - py;
		int radius = Math.max(2, c.px(x + 3.0F) - px);
		c.panel(px, py, pw, ph, radius, focused ? 2 : 1, border, enabled ? fill : Palette.withAlpha(fill, 0.6F));
		foot(c, px, py, pw, ph, radius, fill, press);
		return 0xFFFFFFFF;
	}

	/** The middle of a title button's face, in units. */
	public static float titleTextY(float y, float h) {
		return y + h / 2;
	}

	/** As {@link #titleTextY(float, float)}, a GUI pixel (2 px at 1080p) lower while the button is pressed. */
	public static float titleTextY(float y, float h, float press) {
		return titleTextY(y, h) + (press >= 0.5F ? 1.0F : 0.0F);
	}

	/** A card surface (the corner cards, popovers' rows' card): SURFACE_1 lifting to SURFACE_2 on hover, LINE border. */
	public static void card(Canvas c, float x, float y, float w, float h, float hover, float focus, int elevation) {
		float r = Ds.rCard();
		if (elevation > 0) {
			DsPaint.elevation(c, x, y, w, h, r, elevation);
		}
		int fill = DsTheme.mix(DsTheme.SURFACE_1, DsTheme.SURFACE_2, hover);
		DsPaint.surface(c, x, y, w, h, r, fill, DsTheme.mix(DsTheme.LINE, DsTheme.LINE_STRONG, hover));
		DsPaint.focusRing(c, x, y, w, h, r, focus);
	}

	/** {@code icon} at {@code size} units centred on ({@code cx}, {@code cy}) units, in whole atlas pixels (crisp at any scale). */
	public static void icon(Canvas c, DsIcon icon, float cx, float cy, float size, int argb) {
		int box = Math.max(1, Math.round(c.unitScale())) * Math.round(size);
		DsIcons.drawPx(c, icon, c.px(cx) - box / 2, c.px(cy) - box / 2, box, argb);
	}

	/** A small neutral count pill (Friends' waiting count) whose left edge is {@code x}; returns its width in units. */
	public static float count(Canvas c, TextLine text, float x, float cy, int ink) {
		float h = Ds.S16 + Ds.S4;
		float w = Math.max(h, DsPaint.width(c, text) + Ds.S12);
		DsPaint.surface(c, x, cy - h / 2, w, h, Ds.PILL, DsTheme.SURFACE_3, 0);
		DsPaint.textCentered(c, text, x + w / 2, cy, 0, ink);
		return w;
	}

	/** A small accent dot centred on ({@code cx}, {@code cy}) units, ringed in the surface colour: something new behind a control. */
	/** The dot's radius with its ring, in units. */
	public static final float DOT_RADIUS = (Ds.S4 + 2) / 2 + 1;

	public static void dot(Canvas c, float cx, float cy) {
		float d = Ds.S4 + 2;
		float ring = 1;
		DsPaint.surface(c, cx - d / 2 - ring, cy - d / 2 - ring, d + 2 * ring, d + 2 * ring, Ds.PILL, DsTheme.SURFACE_1, 0);
		DsPaint.surface(c, cx - d / 2, cy - d / 2, d, d, Ds.PILL, DsTheme.ACCENT, 0);
	}

	/**
	 * The Merit mark at {@code size} units centred on ({@code cx}, {@code cy}): the one place every title control draws a Merit
	 * amount's icon, so the design team's real Merit icon replaces it here alone (today the kit's filled sparkle in Merit gold).
	 */
	public static void merit(Canvas c, float cx, float cy, float size) {
		// The owner's Merit star (textures/gui/merit.png, 23 px art): always a whole multiple of its pixels, nearest, never tinted.
		com.flintclient.client.render.MeritIcon.draw(c, c.px(cx), c.px(cy), Math.max(1, Math.round(c.px(size) / 23.0F)) * 23, 0xFFFFFFFF);
	}

	/** The kit's Tabler icon for one of the menu's older glyph names (so every page built on these controls shows kit icons). */
	public static @org.jspecify.annotations.Nullable DsIcon kit(com.flintclient.client.render.@org.jspecify.annotations.Nullable Icon icon) {
		if (icon == null) {
			return null;
		}
		return switch (icon.name()) {
			case "ACCESSIBILITY" -> DsIcon.ACCESSIBLE;
			case "BAG" -> DsIcon.SHOPPING_BAG;
			case "CAMERA" -> DsIcon.CAMERA;
			case "CHECK" -> DsIcon.CHECK;
			case "CHEVRON_DOWN" -> DsIcon.CHEVRON_DOWN;
			case "CHEVRON_LEFT" -> DsIcon.CHEVRON_LEFT;
			case "CHEVRON_RIGHT" -> DsIcon.CHEVRON_RIGHT;
			case "CLOSE", "X" -> DsIcon.X;
			case "COPY" -> DsIcon.COPY;
			case "EXPAND" -> DsIcon.ARROWS_MAXIMIZE;
			case "FILE_TEXT" -> DsIcon.FILE_TEXT;
			case "FLINT" -> DsIcon.FLINT;
			case "FOLDER" -> DsIcon.FOLDER;
			case "GEAR" -> DsIcon.SETTINGS;
			case "GEM" -> DsIcon.SHIRT;
			case "GLOBE" -> DsIcon.WORLD;
			case "GRID" -> DsIcon.LAYOUT_GRID;
			case "HISTORY" -> DsIcon.HISTORY;
			case "LAYERS" -> DsIcon.STACK_2;
			case "LIBRARY" -> DsIcon.BOOKS;
			case "MINUS" -> DsIcon.MINUS;
			case "PLUS" -> DsIcon.PLUS;
			case "RESET" -> DsIcon.ARROW_BACK_UP;
			case "SPARK", "SPARKLES" -> DsIcon.SPARKLES;
			case "STAR" -> DsIcon.SERVER;
			case "TRASH" -> DsIcon.TRASH;
			case "USER" -> DsIcon.USER;
			case "USERS" -> DsIcon.USERS;
			case "USERS_PLUS" -> DsIcon.USER_PLUS;
			default -> DsIcons.PLACEHOLDER;
		};
	}

	/** The width of {@code text} at {@code c}'s scale, in units. */
	public static float width(Canvas c, TextLine text) {
		return DsPaint.width(c, text);
	}
}
