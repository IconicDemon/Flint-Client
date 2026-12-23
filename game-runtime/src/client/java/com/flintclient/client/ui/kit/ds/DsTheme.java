package com.flintclient.client.ui.kit.ds;

import java.util.Locale;

/**
 * The 1.0.9 kit's colour roles for the player's theme: the app's theme tokens ({@code themes/tokens.json}, the same names as
 * {@code app/src/lib/themePalette.ts}), so the game and the app show one palette. Screens read the fields every frame and never
 * keep a colour (the theme can change while a screen is open); {@link #version()} changes with every switch. ARGB.
 *
 * <p>{@code control.ThemeSync} calls {@link #use} with the menu's look; an unknown look keeps the current palette.
 * Platform-free. Render thread.
 */
public final class DsTheme {
	/** The surface ladder: the sidebar rail (one step below the page), the page, cards, raised cards, controls, the strongest. */
	public static int RAIL;
	public static int BG;
	public static int SURFACE_1;
	public static int SURFACE_2;
	public static int SURFACE_3;
	public static int SURFACE_4;
	/** Recessed slots: inputs, value wells, item and art wells (between the rail and the page). */
	public static int WELL;
	/** The ink every text level is made from, opaque. */
	public static int FG;
	/** Body text. */
	public static int TEXT;
	/** Secondary text (4.5:1). */
	public static int TEXT_2;
	/** Hints, meta and descriptions (3:1, large text and UI only). */
	public static int TEXT_3;
	/** Disabled text, and icons and dividers only. */
	public static int TEXT_4;
	public static int LINE;
	public static int LINE_STRONG;
	public static int LINE_FOCUS;
	public static int HOVER;
	public static int PRESS;
	public static int SELECTED;
	/** The one primary action's fill (solid, never a gradient). */
	public static int ACCENT;
	public static int ACCENT_HOVER;
	public static int ACCENT_PRESS;
	/** Words and icons on an accent fill. */
	public static int ACCENT_INK;
	/** The accent as words on any surface (4.5:1). */
	public static int ACCENT_TEXT;
	/** The accent as a thin mark: selected rings, dots, active indicators, focus rings (3:1). */
	public static int ACCENT_MARK;
	public static int ACCENT_SOFT;
	public static int ACCENT_LINE;
	public static int DANGER;
	public static int DANGER_SOFT;
	public static int WARNING;
	public static int WARNING_SOFT;
	/** Success, online, live, equipped: the accent (as words, and its soft fill). Flint has one "on" colour, never a second green. */
	public static int SUCCESS;
	public static int SUCCESS_SOFT;
	/**
	 * Presence dots, the launcher's fixed status colours on every theme: Online green, Away yellow, Busy red (Offline is TEXT_4).
	 * Never the accent (an orange accent reads as Away, a strawberry one as Busy); only their lightness follows the scheme, so
	 * each dot holds 3:1 on the page and the cards and the three stay apart in lightness for colour-blind players.
	 */
	public static int STATUS_ONLINE;
	public static int STATUS_AWAY;
	public static int STATUS_BUSY;
	/** Merit gold: the Merit star and meter only (not themed). */
	public static final int MERIT = 0xFFF2B33D;
	public static final int MERIT_SOFT = 0x21F2B33D;
	/** The scrim behind dialogs and sheets. */
	public static int SCRIM;
	/** The flat dim over the (blurred) game behind a Flint screen. */
	public static int DIM;
	/** Tooltips: the strongest raised surface. */
	public static int TOOLTIP;

	/**
	 * Switches. Off is a track with an edge and a knob from the text ramp; on is the accent track with the accent's ink
	 * knob. Each piece keeps {@link #NON_TEXT_CONTRAST} (WCAG 1.4.11): the edge and the on track against every surface a
	 * switch sits on ({@link #switchSurfaces()}), and each knob against its own track. So an off switch never fades into
	 * its card, on dark or light themes. Opaque; made at every theme switch.
	 */
	public static int SWITCH_OFF_TRACK;
	public static int SWITCH_OFF_EDGE;
	public static int SWITCH_OFF_KNOB;
	public static int SWITCH_ON_TRACK;
	public static int SWITCH_ON_KNOB;
	/**
	 * The words on the kit's two chip faces ({@link DsChipFace}): secondary text on the neutral chip, the accent's text on the
	 * accent-outline chip, each kept 4.5:1 on its face's fill over the page and every card. Opaque; made at every theme switch.
	 */
	public static int CHIP_INK;
	public static int CHIP_ACCENT_INK;
	/** Controls, their edges and marks: 3:1. */
	public static final double NON_TEXT_CONTRAST = 3.0;
	/** Body and secondary text: 4.5:1. */
	public static final double TEXT_CONTRAST = 4.5;

	private static String id = "";
	private static String name = "";
	private static boolean light;
	private static int version;
	/** Glass is drawing now ({@link DsGlass}): the surface roles are see-through; {@link #SOLID} keeps them as the theme has them. */
	private static boolean glass;
	/** RAIL, BG, SURFACE_1..4, WELL and DIM as the theme has them, while glass is on. */
	private static final int[] SOLID = new int[8];
	/**
	 * How opaque each surface role is on glass (RAIL, BG, SURFACE_1..4, WELL), dark themes then light ones: as clear as the scene
	 * allows while text keeps its contrast over a bright blurred scene (#FFFFFF behind a dark theme, black behind a light one):
	 * body text 4.5:1 and more, hints 3:1. Over a game that isn't blurred, 0.13 denser. Clear enough that Glass on reads at a glance
	 * over a dark scene (r5): the dim under it is a little denser ({@link #GLASS_DIM_DARK}, {@link #GLASS_DIM_LIGHT}) so the
	 * panels can be clearer.
	 */
	private static final float[] GLASS_DARK = {0.68F, 0.64F, 0.66F, 0.70F, 0.74F, 0.82F, 0.58F};
	private static final float[] GLASS_LIGHT = {0.83F, 0.79F, 0.78F, 0.81F, 0.86F, 0.92F, 0.70F};
	/** The dim over the blurred game while glass is on (solid: 0.72), dark themes then light ones. */
	static final float GLASS_DIM_DARK = 0.55F;
	static final float GLASS_DIM_LIGHT = 0.40F;
	/**
	 * Frosted glass on dark themes: the see-through surfaces take this much of the text colour (a flat lift, no glow), so glass
	 * reads as glass even where the game behind is dark. Light themes are already pale: none.
	 */
	static final float FROST_DARK = 0.10F;

	static {
		apply(DsPalettes.ALL[0]);
	}

	private DsTheme() {
	}

	/** The theme's id, as the app names it (ember, icecream, moss, bloodstone, raspberry, dusk, aurora). */
	public static String id() {
		return id;
	}

	/** The theme's name, as shown (Orange, Ice Cream, ...). */
	public static String name() {
		return name;
	}

	/** A light theme (Ice Cream): shadows soften and wells darken instead of lighten. */
	public static boolean light() {
		return light;
	}

	/** Changes at every switch of theme. */
	public static int version() {
		return version;
	}

	/**
	 * Makes the look with {@code lookId} the palette: the menu look's own id ({@code MenuTheme.Look.id()}: flint, icecream, moss,
	 * bloodstone, raspberry, dusk, aurora) or the app's theme id. Flint's own look is the app's "ember". Unknown ids are ignored.
	 */
	public static void use(String lookId) {
		if (lookId == null) {
			return;
		}
		String key = lookId.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
		if (key.equals("flint") || key.equals("orange")) {
			key = "ember";
		}
		for (DsPalettes.Palette p : DsPalettes.ALL) {
			if (p.id().equals(key) || p.name().toLowerCase(Locale.ROOT).replace(" ", "").equals(key)) {
				if (!p.id().equals(id)) {
					apply(p);
				}
				return;
			}
		}
	}

	/** Every theme id the kit has, in the app's order (the gallery steps through them). */
	public static String[] ids() {
		String[] out = new String[DsPalettes.ALL.length];
		for (int i = 0; i < out.length; i++) {
			out[i] = DsPalettes.ALL[i].id();
		}
		return out;
	}

	private static void apply(DsPalettes.Palette p) {
		// A new palette is solid; the screen drawing on glass makes it glass again next frame.
		glass = false;
		int[] c = p.argb();
		RAIL = c[0];
		BG = c[1];
		SURFACE_1 = c[2];
		SURFACE_2 = c[3];
		SURFACE_3 = c[4];
		SURFACE_4 = c[5];
		FG = c[6];
		TEXT = c[7];
		TEXT_2 = c[8];
		TEXT_3 = c[9];
		TEXT_4 = c[10];
		LINE = c[11];
		LINE_STRONG = c[12];
		LINE_FOCUS = c[13];
		HOVER = c[14];
		PRESS = c[15];
		SELECTED = c[16];
		ACCENT = c[17];
		ACCENT_HOVER = c[18];
		ACCENT_PRESS = c[19];
		ACCENT_INK = c[20];
		ACCENT_TEXT = c[21];
		ACCENT_MARK = c[22];
		ACCENT_SOFT = c[23];
		ACCENT_LINE = c[24];
		DANGER = c[25];
		DANGER_SOFT = c[26];
		WARNING = c[27];
		WARNING_SOFT = c[28];
		// One "on" colour per theme (owner-eye #4): success, online, live and equipped are the accent, as words (4.5:1) and as
		// its soft fill; the themes' own green (c[29], c[30]) is never shown in game.
		SUCCESS = ACCENT_TEXT;
		SUCCESS_SOFT = ACCENT_SOFT;
		light = p.light();
		STATUS_ONLINE = light ? 0xFF1B7A41 : 0xFF4FC27A;
		STATUS_AWAY = light ? 0xFF9C7000 : 0xFFEDC250;
		STATUS_BUSY = light ? 0xFF961C16 : 0xFFE5544C;
		WELL = light ? mix(SURFACE_3, SURFACE_4, 0.35F) : mix(RAIL, BG, 0.5F);
		SCRIM = light ? 0x5C2A211C : alpha(RAIL, 0.62F);
		DIM = light ? alpha(BG, 0.72F) : alpha(RAIL, 0.72F);
		TOOLTIP = light ? 0xFF2A211C : SURFACE_4;
		makeSwitches();
		makeChipInks();
		id = p.id();
		name = p.name();
		version++;
	}

	/**
	 * Whether glass is drawing now ({@link DsGlass}): the surface roles are see-through. (Not {@link #glass()}, the pause strip's
	 * glass colour.)
	 */
	public static boolean glassDrawing() {
		return glass;
	}

	/**
	 * {@code argb} (a surface role) solid: popovers, dialogs, sheets and toasts cover what is under them on glass too. The same
	 * colour when glass is off.
	 */
	public static int solid(int argb) {
		return glass || plain ? argb | 0xFF000000 : argb;
	}

	/**
	 * Glass on for what draws next ({@link DsScreen} around its frame): the surface roles see-through, the dim over the game
	 * lighter when the game is {@code blurred} (the panels give the cover), as it is when it isn't.
	 */
	static void glassOn(boolean blurred) {
		if (glass) {
			return;
		}
		SOLID[0] = RAIL;
		SOLID[1] = BG;
		SOLID[2] = SURFACE_1;
		SOLID[3] = SURFACE_2;
		SOLID[4] = SURFACE_3;
		SOLID[5] = SURFACE_4;
		SOLID[6] = WELL;
		SOLID[7] = DIM;
		float[] k = light ? GLASS_LIGHT : GLASS_DARK;
		float denser = blurred ? 0 : 0.13F;
		float frost = light ? 0 : FROST_DARK;
		RAIL = alpha(mix(RAIL, TEXT, frost * 0.6F), track(Math.min(0.97F, k[0] + denser)));
		BG = alpha(mix(BG, TEXT, frost), track(Math.min(0.97F, k[1] + denser)));
		SURFACE_1 = alpha(mix(SURFACE_1, TEXT, frost), track(Math.min(0.97F, k[2] + denser)));
		SURFACE_2 = alpha(mix(SURFACE_2, TEXT, frost), track(Math.min(0.97F, k[3] + denser)));
		SURFACE_3 = alpha(mix(SURFACE_3, TEXT, frost), track(Math.min(0.97F, k[4] + denser)));
		SURFACE_4 = alpha(mix(SURFACE_4, TEXT, frost), track(Math.min(0.97F, k[5] + denser)));
		WELL = alpha(WELL, track(Math.min(0.97F, k[6] + denser)));
		if (blurred) {
			DIM = light ? alpha(SOLID[1], GLASS_DIM_LIGHT) : alpha(SOLID[0], GLASS_DIM_DARK);
		}
		glass = true;
	}

	/** General › Menu transparency's track (0 solid .. 100; 60, the default, is the theme's glass as designed). */
	private static int seeThrough = 60;

	/** Sets General › Menu transparency for the glass made next (the Right Shift menu, every frame). */
	public static void seeThrough(int track) {
		seeThrough = Math.clamp(track, 0, 100);
	}

	/**
	 * A glass role's opacity {@code a} (as designed, at the default 60) at the Menu transparency track: 0 solid, 60 as designed,
	 * 100 a fifth thinner. Pure but for the setting (owner 12-21: "menu transparency … weren't working at all").
	 */
	static float track(float a) {
		return trackAt(a, seeThrough);
	}

	static float trackAt(float a, int track) {
		int t = Math.clamp(track, 0, 100);
		if (t <= 60) {
			return a + (1 - a) * (60 - t) / 60F;
		}
		return Math.max(0.3F, a - a * 0.2F * (t - 60) / 40F);
	}

	/** Whether the surface roles are see-through without glass now ({@link #plainSeeThroughOn}). */
	private static boolean plain;

	/**
	 * The surface roles' opacity with Glass off at Menu transparency {@code track}: 0 solid, 100 half (the readable floor the
	 * flat menu has always kept), linear between. Pure.
	 */
	static float plainAlpha(int track) {
		return 1 - Math.clamp(track, 0, 100) / 200F;
	}

	/**
	 * Glass off over a live game (owner 12-21: he moves Menu transparency and expects to see it): the panels and cards
	 * see-through by plain alpha, no blur, for what draws next; {@link #plainSeeThroughOff} after the frame. Nothing at 0.
	 */
	public static void plainSeeThroughOn(int track) {
		float a = plainAlpha(track);
		if (glass || plain || a >= 0.999F) {
			return;
		}
		SOLID[0] = RAIL;
		SOLID[1] = BG;
		SOLID[2] = SURFACE_1;
		SOLID[3] = SURFACE_2;
		SOLID[4] = SURFACE_3;
		SOLID[5] = SURFACE_4;
		SOLID[6] = WELL;
		SOLID[7] = DIM;
		RAIL = alpha(RAIL, a);
		BG = alpha(BG, a);
		SURFACE_1 = alpha(SURFACE_1, a);
		SURFACE_2 = alpha(SURFACE_2, a);
		SURFACE_3 = alpha(SURFACE_3, a);
		SURFACE_4 = alpha(SURFACE_4, a);
		WELL = alpha(WELL, a);
		plain = true;
	}

	/** The surface roles solid again after {@link #plainSeeThroughOn}. */
	public static void plainSeeThroughOff() {
		if (!plain) {
			return;
		}
		RAIL = SOLID[0];
		BG = SOLID[1];
		SURFACE_1 = SOLID[2];
		SURFACE_2 = SOLID[3];
		SURFACE_3 = SOLID[4];
		SURFACE_4 = SOLID[5];
		WELL = SOLID[6];
		DIM = SOLID[7];
		plain = false;
	}

	/** Glass off again: the surface roles as the theme has them. */
	static void glassOff() {
		if (!glass) {
			return;
		}
		RAIL = SOLID[0];
		BG = SOLID[1];
		SURFACE_1 = SOLID[2];
		SURFACE_2 = SOLID[3];
		SURFACE_3 = SOLID[4];
		SURFACE_4 = SOLID[5];
		WELL = SOLID[6];
		DIM = SOLID[7];
		glass = false;
	}

	/** The surfaces a switch sits on: the rail, the page, cards and raised cards (opaque). */
	public static int[] switchSurfaces() {
		return new int[] {RAIL | 0xFF000000, BG | 0xFF000000, SURFACE_1 | 0xFF000000, SURFACE_2 | 0xFF000000, SURFACE_3 | 0xFF000000};
	}

	private static void makeSwitches() {
		int[] surfaces = switchSurfaces();
		int ink = FG | 0xFF000000;
		// Off: a quiet track a step off the card (a step darker on a light theme), an edge just strong enough to find it on any
		// surface, and a knob from the text ramp that stands clear of its track.
		SWITCH_OFF_TRACK = (light ? SURFACE_4 : mix(SURFACE_3, SURFACE_4, 0.5F)) | 0xFF000000;
		SWITCH_OFF_EDGE = keep(over(SURFACE_2 | 0xFF000000, LINE_FOCUS), ink, NON_TEXT_CONTRAST, surfaces);
		SWITCH_OFF_KNOB = keep(over(SWITCH_OFF_TRACK, TEXT_3), ink, NON_TEXT_CONTRAST, SWITCH_OFF_TRACK);
		// On: the accent, deepened toward the accent's text colour where it is too pale to mark against the page (Ice Cream),
		// with the accent's own ink as the knob.
		SWITCH_ON_TRACK = keep(ACCENT | 0xFF000000, ACCENT_TEXT | 0xFF000000, NON_TEXT_CONTRAST, surfaces);
		SWITCH_ON_KNOB = keep(ACCENT_INK | 0xFF000000, farthest(SWITCH_ON_TRACK), NON_TEXT_CONTRAST, SWITCH_ON_TRACK);
	}

	/** The surfaces a chip may sit on (opaque): the page and every card, the rail. */
	public static int[] chipSurfaces() {
		return switchSurfaces();
	}

	private static void makeChipInks() {
		int[] neutral = under(DsChipFace.NEUTRAL.fill(1), chipSurfaces());
		int[] accent = under(DsChipFace.ACCENT.fill(1), chipSurfaces());
		int ink = FG | 0xFF000000;
		CHIP_INK = keep(over(SURFACE_1 | 0xFF000000, TEXT_2), ink, TEXT_CONTRAST, neutral);
		CHIP_ACCENT_INK = keep(ACCENT_TEXT | 0xFF000000, ink, TEXT_CONTRAST, accent);
	}

	/** {@code fill} laid over each of {@code surfaces}. Pure. */
	static int[] under(int fill, int[] surfaces) {
		int[] out = new int[surfaces.length];
		for (int i = 0; i < out.length; i++) {
			out[i] = over(surfaces[i] | 0xFF000000, fill);
		}
		return out;
	}

	/** The relative luminance of {@code argb}'s colour (WCAG 2), alpha ignored. Pure. */
	public static double luminance(int argb) {
		return 0.2126 * linear((argb >> 16) & 0xFF) + 0.7152 * linear((argb >> 8) & 0xFF) + 0.0722 * linear(argb & 0xFF);
	}

	private static double linear(int channel) {
		double v = channel / 255.0;
		return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
	}

	/** The WCAG contrast ratio of two colours (1 to 21), alpha ignored: lay a see-through colour over its surface first. Pure. */
	public static double contrast(int a, int b) {
		double la = luminance(a);
		double lb = luminance(b);
		return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
	}

	/** The lowest contrast of {@code argb} against any of {@code against}. Pure. */
	public static double worstContrast(int argb, int... against) {
		double worst = Double.MAX_VALUE;
		for (int s : against) {
			worst = Math.min(worst, contrast(argb, s));
		}
		return worst;
	}

	/** Opaque black or white, whichever stands further from {@code argb}. Pure. */
	public static int farthest(int argb) {
		return contrast(argb, 0xFF000000) >= contrast(argb, 0xFFFFFFFF) ? 0xFF000000 : 0xFFFFFFFF;
	}

	/**
	 * {@code argb} (opaque) moved toward {@code toward} just far enough to keep {@code min} against every one of {@code against};
	 * if {@code toward} can't get there, on toward black or white (whichever the first surface leaves room for). Pure.
	 */
	public static int keep(int argb, int toward, double min, int... against) {
		int from = argb | 0xFF000000;
		int to = toward | 0xFF000000;
		for (int i = 0; i <= 40; i++) {
			int c = mix(from, to, i / 40.0F);
			if (worstContrast(c, against) >= min) {
				return c;
			}
		}
		int extreme = farthest(against.length > 0 ? against[0] : to);
		for (int i = 1; i <= 40; i++) {
			int c = mix(to, extreme, i / 40.0F);
			if (worstContrast(c, against) >= min) {
				return c;
			}
		}
		return extreme;
	}

	/** The keyboard focus ring: the focus line (direction A's --line-3; neutral in every theme, never the accent). */
	public static int focusRing() {
		return LINE_FOCUS;
	}

	/** Text on a tooltip (tooltips are dark in every theme, so they read over any page). */
	public static int tooltipText() {
		return light ? 0xF0FBF6EE : TEXT;
	}

	/**
	 * The glass panel's fill (lead 12-20, the pause screen's Flint panels; Right Shift's Glass option can take it too): the theme's
	 * first surface a little see-through, 80 % on a dark theme and 85 % on a light one, so the blurred world shows faintly. No
	 * tint, no glow.
	 */
	public static int glass() {
		return alpha(SURFACE_1, light ? 0.85F : 0.80F);
	}

	/** The glass panel's 1 px hairline: white at 8 % on a dark theme, ink at 8 % on a light one. */
	public static int glassLine() {
		return light ? 0x142A2622 : 0x14FFFFFF;
	}

	/** {@code argb} with its alpha multiplied by {@code alpha} (0..1). */
	public static int alpha(int argb, float alpha) {
		float a = Math.max(0, Math.min(1, alpha));
		int out = Math.round((argb >>> 24) * a);
		return (out << 24) | (argb & 0xFFFFFF);
	}

	/** {@code a} to {@code b} by {@code t} (0..1), every channel alpha included. */
	public static int mix(int a, int b, float t) {
		float u = Math.max(0, Math.min(1, t));
		int aa = a >>> 24;
		int ar = (a >> 16) & 0xFF;
		int ag = (a >> 8) & 0xFF;
		int ab = a & 0xFF;
		int ba = b >>> 24;
		int br = (b >> 16) & 0xFF;
		int bg = (b >> 8) & 0xFF;
		int bb = b & 0xFF;
		return (Math.round(aa + (ba - aa) * u) << 24) | (Math.round(ar + (br - ar) * u) << 16) | (Math.round(ag + (bg - ag) * u) << 8)
			| Math.round(ab + (bb - ab) * u);
	}

	/**
	 * {@code over} drawn on {@code under} (source-over): a state fill baked into a surface. Opaque under gives an opaque
	 * result; a see-through under (a hover tint) stays see-through instead of turning solid.
	 */
	public static int over(int under, int over) {
		float oa = (over >>> 24) / 255.0F;
		float ua = (under >>> 24) / 255.0F;
		float outA = oa + ua * (1 - oa);
		if (outA <= 0.0001F) {
			return 0;
		}
		float wo = oa / outA;
		float wu = ua * (1 - oa) / outA;
		int r = Math.round(((over >> 16) & 0xFF) * wo + ((under >> 16) & 0xFF) * wu);
		int g = Math.round(((over >> 8) & 0xFF) * wo + ((under >> 8) & 0xFF) * wu);
		int bl = Math.round((over & 0xFF) * wo + (under & 0xFF) * wu);
		return (Math.round(outA * 255) << 24) | (Math.min(255, r) << 16) | (Math.min(255, g) << 8) | Math.min(255, bl);
	}
}
