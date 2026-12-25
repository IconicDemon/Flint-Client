package com.flintclient.client.render;

/**
 * The Flint watermark on Minecraft's own screens (owner round 11: at the bottom right of the inventory, the pause menu
 * and the connecting and joining screens, over the dimmed game): the Flint mark
 * and FLINT CLIENT, bold FLINT and regular CLIENT, in white at a high alpha, at the bottom right with a comfortable margin.
 * The same on every line (26.x, 1.21.x, 1.19.x and 1.8.9); each line's hook says which screens get it, what is on them
 * ({@link #avoid}) and where the pointer is ({@link #pointer}), and this class keeps it off all of that: full size, then smaller,
 * then the mark alone, else not at all.
 *
 * <p>Sized to the window (measured on the owner's reference screenshots at about 1780 × 1000): the words' capitals
 * 1.8 % of the window's height, the mark 5 %, the gap between them 0.6 of the capitals, 2.2 % from the right and bottom edges.
 *
 * <p>It fades out while the pointer is in a generous box around it (the watermark's own box, {@link #POINTER_LEFT} units further
 * left and {@link #POINTER_UP} up), so a tooltip there is never under it, on the lines that draw tooltips before it too
 * (1.8.9, 1.21.1, 1.19.x).
 *
 * <p>In the font setting's font ({@link UiFont}): Flint's typeface (Nunito Sans Black and Bold), or
 * Minecraft's at the whole pixel scale nearest those capitals, its FLINT bold the way Minecraft draws bold (each letter twice,
 * one font pixel apart). No shadow. Drawn in window pixels ({@link Canvas}), so it is crisp at every GUI scale, 1.5, 2.5 and
 * 3.5 included. Render thread; nothing is allocated per frame (the words are remade only when the window's height changes).
 */
public final class Watermark {
	/**
	 * Shares of the window's height: the words' capitals (13 px at 1080p), the mark (the launcher's wordmark: 1.25 of the words'
	 * size, 23 px), the margin from the right and bottom edges. The launcher's own wordmark, straight on the screen: no pill or
	 * panel under it (owner 12-21: "remove the background … make the Flint client transparent").
	 */
	static final float CAP = 0.012F;
	static final float MARK = 0.0215F;
	static final float MARGIN = 0.022F;
	/**
	 * The tallest screen it sizes from, in GUI units: a window taller than this many units (a low GUI scale, 1 on a 4K screen) sizes
	 * it as one this tall, so it keeps its size beside Minecraft's buttons (fit review 12-22: at 3840 x 2160 GUI 1 it was many
	 * times the pause menu's buttons). Every Auto GUI scale and 1080p at GUI 2 are under it: unchanged there.
	 */
	static final int MOST_UNITS = 540;

	/** The height it sizes from, pixels: the window's, never more than {@link #MOST_UNITS} GUI units of it. Pure. */
	static int basisPx(int windowH, float guiScale) {
		return Math.max(1, Math.min(windowH, Math.round(Math.max(1.0F, guiScale) * MOST_UNITS)));
	}

	/** The gap between the mark and the words (0.5 em) and between Flint and Client (a space), in capital heights. */
	static final float GAP = 0.72F;
	static final float SPACE = 0.37F;
	/**
	 * The Old logo's lockup (1.0.8, {@link FlintLogo#old}): "FLINT" black capitals and "CLIENT", capitals 1.8 % of the height it
	 * sizes from, the mark 5 %, 0.6 capitals between them and 0.32 between the words. It keeps every 1.0.9 fix: sized from
	 * {@link #basisPx} (never huge at a low GUI scale), clear of the buttons, transparent, faded under the pointer.
	 */
	static final float OLD_CAP = 0.018F;
	static final float OLD_MARK = 0.05F;
	static final float OLD_GAP = 0.6F;
	static final float OLD_SPACE = 0.32F;
	static final int OLD_INK_SOFT = 0xC8FFFFFF;
	/** How far something on the screen must stay from it, GUI units. */
	static final float CLEARANCE = 3;
	/** The pointer box: this many GUI units left of the watermark and above it. */
	static final int POINTER_LEFT = 160;
	static final int POINTER_UP = 80;
	/** The fade in or out, ms. */
	static final float FADE_MS = 140;
	/** The sizes tried in turn: full, smaller, the mark alone (full size). */
	static final float[] SIZES = {1.0F, 0.75F, 1.0F};
	static final boolean[] WORDS = {true, true, false};
	/** White at a high alpha: the brand reads, the game behind it still shows a little. */
	static final int INK = 0xEBFFFFFF;
	static final int INK_SOFT = 0xA8FFFFFF;
	/** Flint's typefaces' capital height, a share of their size. */
	private static final float FACE_CAP = 0.697F;
	/** The launcher's wordmark tracking, -0.01 em. */
	private static final float TRACKING = -0.01F;

	private static final String BOLD = "Flint";
	/** Per size (full, smaller): FLINT whole, its letters (Minecraft's font bolds letter by letter), CLIENT, and the size they were made at. */
	private static final TextLine[] FLINT = new TextLine[2];
	private static final TextLine[][] LETTERS = new TextLine[2][BOLD.length()];
	private static final TextLine[] CLIENT = new TextLine[2];
	private static final float[] MADE_AT = {-1, -1};
	/** Which logo the words were made in ({@link FlintLogo#old}). */
	private static final boolean[] MADE_OLD = {false, false};

	/** What is on the screen now (GUI units: x0, y0, x1, y1 each), set by the line's hook before {@link #paint}. */
	private static int[] boxes = new int[64];
	private static int count;
	/** The pointer in GUI units, or {@code Integer.MIN_VALUE} when the hook can't tell. */
	private static int pointerX = Integer.MIN_VALUE;
	private static int pointerY = Integer.MIN_VALUE;
	/** How visible it is now (0..1), and when it was last drawn (System.nanoTime). */
	private static float shown = 1;
	private static long lastNanos;

	private Watermark() {
	}

	// ---------- what is on the screen ----------

	/** Starts a new screen's list of things to keep clear of (the pointer unknown until {@link #pointer}). */
	public static void clear() {
		count = 0;
		pointerX = Integer.MIN_VALUE;
		pointerY = Integer.MIN_VALUE;
	}

	/** Something drawn at {@code x, y, w × h} (GUI units) the watermark must not cover. Empty boxes are left out. */
	public static void avoid(int x, int y, int w, int h) {
		if (w <= 0 || h <= 0) {
			return;
		}
		if (count * 4 + 4 > boxes.length) {
			boxes = java.util.Arrays.copyOf(boxes, boxes.length * 2);
		}
		int i = count++ * 4;
		boxes[i] = x;
		boxes[i + 1] = y;
		boxes[i + 2] = x + w;
		boxes[i + 3] = y + h;
	}

	/** Where the pointer is, GUI units (it fades out while the pointer is near: a tooltip may be there). */
	public static void pointer(int x, int y) {
		pointerX = x;
		pointerY = y;
	}

	// ---------- placement (pure) ----------

	/**
	 * Which of the candidate sizes fits: each is {@code widths[i] × heights[i]} with its right and bottom {@code margins[i]} from
	 * the screen's, and fits when it stays inside the screen (the margin kept on the left and top too) and at least
	 * {@code clearance} away from each of the first {@code n} boxes ({@code x0, y0, x1, y1}). The first that fits, else -1. Pure:
	 * every unit is the caller's (pixels here).
	 */
	static int choose(int screenW, int screenH, int[] margins, int clearance, int[] widths, int[] heights, int[] obstacles, int n) {
		for (int i = 0; i < widths.length; i++) {
			int w = widths[i];
			int h = heights[i];
			int margin = margins[i];
			int x1 = screenW - margin;
			int y1 = screenH - margin;
			int x0 = x1 - w;
			int y0 = y1 - h;
			if (w <= 0 || h <= 0 || x0 < margin || y0 < margin) {
				continue;
			}
			if (!hits(x0 - clearance, y0 - clearance, x1 + clearance, y1 + clearance, obstacles, n)) {
				return i;
			}
		}
		return -1;
	}

	/** {@link #choose(int, int, int[], int, int[], int[], int[], int)} with one margin for every size. Pure. */
	static int choose(int screenW, int screenH, int margin, int clearance, int[] widths, int[] heights, int[] obstacles, int n) {
		int[] margins = new int[widths.length];
		java.util.Arrays.fill(margins, margin);
		return choose(screenW, screenH, margins, clearance, widths, heights, obstacles, n);
	}

	/** Whether the box {@code x0, y0, x1, y1} overlaps any of the first {@code n} boxes. Pure. */
	static boolean hits(int x0, int y0, int x1, int y1, int[] obstacles, int n) {
		for (int k = 0; k < n; k++) {
			int j = k * 4;
			if (x0 < obstacles[j + 2] && obstacles[j] < x1 && y0 < obstacles[j + 3] && obstacles[j + 1] < y1) {
				return true;
			}
		}
		return false;
	}

	/** The words' capital height in pixels for a window {@code windowH} pixels tall at size {@code k}. Pure. */
	static int capPx(int windowH, float k) {
		return Math.max(1, Math.round(windowH * (FlintLogo.old() ? OLD_CAP : CAP) * k));
	}

	/** The mark's height in pixels. Pure. */
	static int markPx(int windowH, float k) {
		return Math.max(1, Math.round(windowH * (FlintLogo.old() ? OLD_MARK : MARK) * k));
	}

	/** The gap between the mark and the words, in capital heights, for the logo picked. */
	private static float gap() {
		return FlintLogo.old() ? OLD_GAP : GAP;
	}

	/** The space between the two words, in capital heights, for the logo picked. */
	private static float space() {
		return FlintLogo.old() ? OLD_SPACE : SPACE;
	}

	/** The margin from the right and bottom edges in pixels. Pure. */
	static int marginPx(int windowH, float k) {
		return Math.max(1, Math.round(windowH * MARGIN * k));
	}

	/**
	 * Whether the pointer at {@code px, py} is in the box around the watermark {@code x0, y0, x1, y1}, widened by {@code left}
	 * to the left and {@code up} upward (and to the screen's edges right and below). Pure.
	 */
	static boolean near(int px, int py, int x0, int y0, int x1, int y1, int left, int up) {
		return px >= x0 - left && py >= y0 - up;
	}

	/** The next visibility: toward 0 while {@code hide}, else toward 1, by {@code ms} of fade. Pure. */
	static float fade(float now, boolean hide, float ms) {
		float step = Math.max(0, ms) / FADE_MS;
		return hide ? Math.max(0, now - step) : Math.min(1, now + step);
	}

	// ---------- drawing ----------

	private static final int[] WIDTHS = new int[SIZES.length];
	private static final int[] HEIGHTS = new int[SIZES.length];
	private static final int[] MARGINS = new int[SIZES.length];
	private static int[] scaled = new int[64];

	/**
	 * Draws the watermark at the bottom right of a {@code guiW × guiH} screen (GUI units) clear of what {@link #avoid} listed, or
	 * nothing when nothing fits. Opens and closes its own canvas frame on {@code frame}.
	 */
	public static void paint(com.flintclient.client.platform.Frame frame, int guiW, int guiH) {
		Canvas c = Canvas.begin(frame);
		try {
			paint(c, guiW, guiH);
		} finally {
			c.end();
		}
	}

	static void paint(Canvas c, int guiW, int guiH) {
		boolean pixelFont = UiFont.minecraft();
		int screenW = c.px(guiW);
		int screenH = c.px(guiH);
		// What it sizes from: the window's height, as many GUI units as Minecraft's own screens at most.
		int basis = basisPx(screenH, c.guiScaleExact());
		for (int i = 0; i < SIZES.length; i++) {
			float k = SIZES[i];
			int level = k < 1 ? 1 : 0;
			int markH = markPx(basis, k);
			int w = MaskAtlas.markWidth(markH);
			int h = markH;
			if (WORDS[i]) {
				int cap = capPx(basis, k);
				int was = UiFont.begin(pixelFont ? pixelScale(cap) : PixelFace.BY_SIZE);
				try {
					prepare(c, level, cap);
					w += Math.round(cap * gap()) + wordsWidth(c, level, pixelFont ? pixelScale(cap) : 0, cap);
					h = Math.max(h, Math.round(flint(level).capHeightPx(c.unitScale())));
				} finally {
					UiFont.end(was);
				}
			}
			WIDTHS[i] = w;
			HEIGHTS[i] = h;
			MARGINS[i] = marginPx(basis, 1);
		}
		if (scaled.length < boxes.length) {
			scaled = new int[boxes.length];
		}
		for (int j = 0; j < count * 4; j++) {
			scaled[j] = c.px(boxes[j]);
		}
		int pick = choose(screenW, screenH, MARGINS, c.px(CLEARANCE), WIDTHS, HEIGHTS, scaled, count);
		long now = System.nanoTime();
		float ms = lastNanos == 0 ? 1000 : (now - lastNanos) / 1_000_000.0F;
		lastNanos = now;
		if (pick < 0) {
			return;
		}
		int right = screenW - MARGINS[pick];
		int bottom = screenH - MARGINS[pick];
		int x = right - WIDTHS[pick];
		int top = bottom - HEIGHTS[pick];
		// Static (owner, 11-20): the mark stays put and never fades with the pointer, on every screen.
		boolean hide = false;
		// Not drawn for a while (another screen just opened): start where it should be, without a fade in.
		shown = ms > 250 ? (hide ? 0 : 1) : fade(shown, hide, ms);
		if (shown <= 0.001F) {
			return;
		}
		float previous = c.opacity();
		c.setOpacity(previous * shown);
		try {
			draw(c, pick, x, bottom - HEIGHTS[pick] / 2, basis, pixelFont);
		} finally {
			c.setOpacity(previous);
		}
	}

	private static void draw(Canvas c, int pick, int x, int cy, int screenH, boolean pixelFont) {
		float k = SIZES[pick];
		int level = k < 1 ? 1 : 0;
		int markH = markPx(screenH, k);
		// Transparent (owner 12-21): no pill or panel, the mark and the words straight on Minecraft's dimmed screen, white on
		// every theme (the screen behind is the game's dark dim, never the theme's cream), no shadow.
		int ink = INK;
		int soft = FlintLogo.old() ? OLD_INK_SOFT : INK_SOFT;
		c.mark(x, cy - markH / 2, markH, (INK >>> 24) / 255.0F);
		if (!WORDS[pick]) {
			return;
		}
		int cap = capPx(screenH, k);
		x += MaskAtlas.markWidth(markH) + Math.round(cap * gap());
		int ps = pixelFont ? pixelScale(cap) : 0;
		int was = UiFont.begin(pixelFont ? ps : PixelFace.BY_SIZE);
		try {
			TextLine flint = flint(level);
			int baseline = c.baselineFor(flint, cy);
			if (ps > 0) {
				// Minecraft's bold: each letter drawn twice, one font pixel apart, and one font pixel wider.
				for (TextLine letter : LETTERS[level]) {
					c.text(letter, x, baseline, ink);
					c.text(letter, x + ps, baseline, ink);
					x += c.width(letter) + ps;
				}
			} else {
				c.text(flint, x, baseline, ink);
				x += c.width(flint);
			}
			x += Math.round(cap * space());
			c.text(CLIENT[level], x, baseline, soft);
		} finally {
			UiFont.end(was);
		}
	}

	/** FLINT and CLIENT's width in pixels ({@code ps}: Minecraft's font's pixel scale, 0 in Flint's typeface). */
	private static int wordsWidth(Canvas c, int level, int ps, int cap) {
		int w = 0;
		if (ps > 0) {
			for (TextLine letter : LETTERS[level]) {
				w += c.width(letter) + ps;
			}
		} else {
			w += c.width(FLINT[level]);
		}
		return w + Math.round(cap * space()) + c.width(CLIENT[level]);
	}

	/** Minecraft's font at the whole pixel scale whose capitals (7 font pixels) come nearest {@code capPx}, never under 1. Pure. */
	static int pixelScale(int capPx) {
		return Math.max(1, Math.round(capPx / 7.0F));
	}

	/** Makes the words at {@code level} for capitals {@code cap} pixels tall (only when that size changed). */
	private static void prepare(Canvas c, int level, int cap) {
		float size = cap / (FACE_CAP * c.unitScale());
		boolean old = FlintLogo.old();
		if (FLINT[level] != null && Math.abs(MADE_AT[level] - size) < 1e-3F && MADE_OLD[level] == old) {
			return;
		}
		MADE_AT[level] = size;
		MADE_OLD[level] = old;
		// The logo the player picked ({@link FlintLogo}): the 1.0.9 "Flint Client" or the 1.0.8 "FLINT CLIENT".
		String bold = FlintLogo.word();
		float tracking = FlintLogo.tracking();
		FontFace heavy = ScaledFont.exact(FlintLogo.heavyFace(), size);
		FLINT[level] = new TextLine(heavy, bold, tracking);
		for (int i = 0; i < bold.length(); i++) {
			LETTERS[level][i] = new TextLine(heavy, String.valueOf(bold.charAt(i)));
		}
		CLIENT[level] = new TextLine(ScaledFont.exact(FlintFonts.UI, size), FlintLogo.second(), tracking);
	}

	private static TextLine flint(int level) {
		return FLINT[level];
	}
}
