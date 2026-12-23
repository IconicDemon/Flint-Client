package com.flintclient.client.ui.screen;

/**
 * The main menu's geometry for a window and the sizes the player picked for its parts (Utilities › Menu sizes), in menu units:
 * plain arithmetic, no Minecraft, so the tests can run it for every window ({@link MenuLayout} measures the widgets and applies
 * the result to them).
 *
 * <p>Owner 12-21, 11:05 PM: the title sits "not too big and not too small" on every device, in the reference picture's
 * proportions. The title has its own size for the window ({@link #adaptive}: the window over a 960 × 540 design, height-limited
 * on wide screens, width-limited on 4:3 and 5:4, at least {@link #LEGIBLE_PX} pixels per design unit while the window has room,
 * at most {@link #MAX_PX}; continuous, not Minecraft's GUI scale), applied to every part on top of the player's Menu sizes. So the
 * stack takes the same share of any screen: Minecraft's logo near the top ({@link #LOGO_TOP_SHARE} of the height, about 30 % of
 * the width; whole pixels per texel when close, filtered between), clear space, then from a quarter down plus
 * {@link #FIRST_BELOW_QUARTER}: Singleplayer and Multiplayer full width (about 23 % of a 16:9 window), Partnered Servers |
 * Screenshots in halves, a row of small squares (Friends, Cosmetics, Store, Mods and other mods' title buttons), then Options… |
 * Quit Game in halves, rows {@link #ROW} apart, one even gutter ({@link #reference}). The version lines in the bottom-left
 * corner, Minecraft's copyright line in the bottom-right one, the menu switch top-left, Utilities and the account top-right,
 * Quick Play along the left.
 *
 * <p>The menu re-flows rather than overlaps or leaves the screen. Where those proportions don't fit (a short window, large Menu
 * sizes), the re-flow ladder lays the logo and the stack out as one group ({@link #GROUP_MIDDLE}) and takes, in turn: a smaller
 * logo (down to one pixel per texel), tighter rows, the squares folded beside Options | Quit, the corner lines on one line, then
 * no corner lines; where even that is too tall, the logo and buttons asked larger than 100 % give way, and last the logo hides.
 * A window narrower than the logo at one pixel per texel shows the stack alone.
 * A narrow one: halves under {@link #HALF_MIN} units stack full width, squares wrap onto more rows, and the top bar's right group
 * takes its compact form (the account's face), then a row of its own under the switch. Every control stays on screen and reachable.
 */
final class MenuGeometry {
	/** The stack (owner 12-21, 11:05 PM, the reference proportions): 224 design units wide (about 23 % of a 16:9 window), 20 tall. */
	static final int BUTTON_W = 224;
	/** Buttons and squares are the same height (review 12-20): 40 px at 1080p. */
	static final int BUTTON_H = 20;
	/** One even gutter between half buttons, between rows and between squares (16 px at 1080p). */
	static final int HALF_GAP = 8;
	static final int HALF_W = (BUTTON_W - HALF_GAP) / 2;
	/** Halves narrower than this stack full width instead. */
	static final int HALF_MIN = 90;
	/** From one row of buttons to the next: the halves' gutter, tighter only when the window is short. */
	static final int ROW = BUTTON_H + HALF_GAP;
	static final int[] PITCHES = {ROW, BUTTON_H + 3, BUTTON_H + 2};
	/** From the logo's foot to the first row at the least (a short window), for each pitch. */
	static final int[] LOGO_GAPS = {16, 10, 6};
	/**
	 * The re-flow ladder's group (a window too short for the reference proportions): its middle halfway down the window (at r6's 36 % it
	 * "feels a little bit not in the middle"), as much room above it as below it, and the air between the logo's foot and the first
	 * row this share of the window's height (r6's air under the badge: the badge's room closed, not left as a gap).
	 */
	static final float GROUP_MIDDLE = 0.5F;
	static final float LOGO_AIR = 0.16F;
	/** The logo never closer to the window's top than this share of its height. */
	static final float LOGO_TOP = 0.075F;
	/** The small square buttons, the buttons' height: a 2x pixel glyph fits (32 px in 40 at 1080p). */
	static final int SQUARE = 20;
	static final int SQUARE_GAP = HALF_GAP;
	/** Minecraft's logo picture (texels) and how wide it is drawn next to the buttons. */
	static final int LOGO_W = 256;
	static final int LOGO_H = 44;
	static final float LOGO_SHARE = 1.3F;
	/** A menu unit: the window's height over this, in half pixels (1080p: 2 px). */
	static final float UNIT_HEIGHT = 540.0F;
	/** A window narrower than this many units at that gets a smaller unit (never under 1 px). */
	static final float UNIT_MIN_WIDTH = 300.0F;
	/** The least height the title lays out in (Minecraft's least window at one pixel per unit). */
	static final int UNIT_MIN_HEIGHT = 240;
	/** The top bar's items (22 units, 44 px at 1080p: a 2x pixel icon fits) and Quick Play's slots. */
	static final int ICON_BUTTON = 22;
	static final int BAR_H = 22;
	static final int SLOT = 20;
	static final int TOP_GAP = 4;
	static final int RAIL_PAD = 4;
	static final int RAIL_GAP = 4;
	/** Kept between the switch and the account, between the stack and the window's sides, and around the corner lines. */
	static final int CLEAR = 12;
	/** The parts the window's factor ({@link #adaptive}) sizes: everything on the title. */
	private static final Part[] ADAPTIVE = {Part.LOGO, Part.BUTTONS, Part.VERSION, Part.SWITCH, Part.TOP_RIGHT};
	/** Sizes a part is given way to come in twentieths. */
	private static final float STEPS = 20.0F;
	private static final float EPSILON = 0.0005F;

	/** The parts the player sizes, in {@code GameOptions.MENU_SIZES}' order (the last four are no longer on the menu). */
	enum Part {
		LOGO, BUTTONS, VERSION, REWARDS, NEWS, SWITCH, TOP_RIGHT, DISCORD, SHOWCASE
	}

	/** A width that depends on the size a part is drawn at (text measured at that size), in menu units. */
	interface Measure {
		int at(float scale);
	}

	/** What the geometry needs to know: the window, the sizes asked for, and the widths of the parts that hold text. */
	static final class Input {
		int width;
		int height;
		/** Pixels per menu unit. */
		float unit = 1.0F;
		/** The sizes asked for, by {@link Part} (1: the design size). */
		final float[] asked = filled(Part.values().length);
		/** Minecraft's logo's width in texels (256; 274 for the older picture). */
		int logoTexels = LOGO_W;
		/** The version lines' widths at a size: the longer one, the first, the second, and both on one line. */
		Measure footer = s -> Math.round(130 * s);
		Measure footerFirst = s -> Math.round(50 * s);
		Measure footerSecond = s -> Math.round(130 * s);
		Measure footerOne = s -> Math.round(180 * s);
		/** Minecraft's copyright line's width at a size (bottom right). */
		Measure copyrightW = s -> Math.round(175 * s);
		/** The title's own size for the window ({@link #adaptive}) on top of the sizes asked; false: the menu units alone (tests). */
		boolean adaptive;
		/** The window in pixels, for {@link #adaptive}; 0: none. */
		int pxWidth;
		int pxHeight;
		Measure pill = s -> Math.round(80 * s);
		/** The account's compact form (its face): a narrow window's. */
		Measure pillCompact = s -> Math.round(40 * s);
		Measure toggle = s -> Math.round(80 * s);
		/** The version lines' height (both lines) at 100 %, in units. */
		float footerH = 20.0F;
		/** The full-width and half-width buttons above the squares (Singleplayer, Multiplayer, Partnered Servers | Screenshots). */
		int buttons = 4;
		/** How many of {@link #buttons}, the last ones, share a row in halves (Partnered Servers | Screenshots). */
		int halves = 2;
		/** The small squares (Friends, Cosmetics, Store, Mods, then other mods' title buttons). */
		int squares = 4;
		/** The top bar's items right of the switch, before the account (Utilities). */
		int icons = 1;
		/** Each top-bar item's width at a size, full and compact; null: the square. */
		java.util.function.@org.jspecify.annotations.Nullable IntFunction<Measure> iconWidth;
		java.util.function.@org.jspecify.annotations.Nullable IntFunction<Measure> iconCompact;
		int slots;

		Input size(Part part, float scale) {
			asked[part.ordinal()] = scale;
			return this;
		}
	}

	/** A part's place: x, y, width, height in menu units, the size it is drawn at, and whether it shows. */
	record Box(int x, int y, int w, int h, float scale, boolean shown) {
		int right() {
			return x + w;
		}

		int bottom() {
			return y + h;
		}

		boolean overlaps(Box o) {
			return x < o.right() && o.x < right() && y < o.bottom() && o.y < bottom();
		}
	}

	/** Where everything goes. */
	static final class Result {
		/** The size each part is drawn at, by {@link Part}: what was asked, or less where there was no room. */
		final float[] scale = new float[Part.values().length];
		int topBarBottom;
		/** The top bar's right group in its compact form (a narrow window), and on a row of its own under the switch (narrower). */
		boolean compactBar;
		boolean wrappedBar;
		/** Minecraft's logo, and its whole pixels per texel (0: no room for it). */
		Box logo;
		int logoPixels = 1;
		/** The logo's pixels per texel, as drawn (whole when close to it, else filtered: {@link #logoPx}). */
		float logoPx = 1.0F;
		/** The logo picture's own height in units. */
		int logoHeight;
		Box[] column;
		/** The small squares, left to right (wrapped onto more rows, or folded beside Options | Quit). */
		Box[] squares = new Box[0];
		boolean folded;
		/** Halves too narrow to sit side by side, one under the other. */
		boolean stacked;
		int pitch = ROW;
		Box options;
		Box quit;
		/** The version lines' box (bottom-left corner), the last line's foot, and how many lines show (2, 1, or 0). */
		int footerY;
		Box footer;
		int footerLines = 2;
		/** Whether the corner lines show; whether the copyright line does, and beside which version line (true: the first). */
		boolean corners = true;
		boolean copyrightShown = true;
		boolean copyrightOnFirst;
		Box[] icons;
		Box pill;
		Box toggle;
		boolean railVisible;
		int railX;
		int railY;
		int railW;
		int railH;

		/** The window's factor on the sizes asked ({@link #adaptive} over the menu unit; 1 without it). */
		float base = 1.0F;

		float scale(Part part) {
			return scale[part.ordinal()];
		}

		/** Every button of the stack (the column, the squares, Options and Quit). */
		java.util.List<Box> stackBoxes() {
			java.util.List<Box> all = new java.util.ArrayList<>(java.util.Arrays.asList(column));
			java.util.Collections.addAll(all, squares);
			all.add(options);
			all.add(quit);
			return all;
		}

		/** The area a part takes (to show which one a size changes), or null when it isn't shown. */
		Box bounds(Part part) {
			return switch (part) {
				case LOGO -> logo;
				case BUTTONS -> {
					int left = Integer.MAX_VALUE;
					int top = Integer.MAX_VALUE;
					int right = Integer.MIN_VALUE;
					int bottom = Integer.MIN_VALUE;
					for (Box b : stackBoxes()) {
						left = Math.min(left, b.x());
						top = Math.min(top, b.y());
						right = Math.max(right, b.right());
						bottom = Math.max(bottom, b.bottom());
					}
					yield new Box(left, top, right - left, bottom - top, scale(Part.BUTTONS), true);
				}
				case VERSION -> footer.shown() ? footer : null;
				case REWARDS, NEWS, DISCORD, SHOWCASE -> null;
				case SWITCH -> toggle;
				case TOP_RIGHT -> {
					int left = icons.length > 0 ? icons[0].x() : pill.x();
					int h = pill.h();
					for (Box icon : icons) {
						h = Math.max(h, icon.h());
					}
					yield new Box(left, pill.y(), pill.right() - left, h, scale(Part.TOP_RIGHT), true);
				}
			};
		}
	}

	private MenuGeometry() {
	}

	private static float[] filled(int n) {
		float[] out = new float[n];
		java.util.Arrays.fill(out, 1.0F);
		return out;
	}

	/**
	 * Pixels per menu unit for a {@code widthPx × heightPx} window at the Interface size {@code delta} (-1, 0, +1): every Flint
	 * screen's one rule ({@link com.flintclient.client.ui.kit.UiScale#flint}): its height over 540 times the size's factor, in half
	 * pixels (1080p 2, 1440p 2.5, 720p 1.5, 2160p 4), less where the title's least layout ({@link #UNIT_MIN_WIDTH} ×
	 * {@link #UNIT_MIN_HEIGHT} units) would not fit, never under 1.
	 */
	static float unitFor(int delta, int widthPx, int heightPx) {
		return unitFor(delta, widthPx, heightPx, 1.0F);
	}

	/** {@link #unitFor(int, int, int)} on a framebuffer of {@code backing} pixels per point: the legible least in points. */
	static float unitFor(int delta, int widthPx, int heightPx, float backing) {
		return com.flintclient.client.ui.kit.UiScale.flint(delta, widthPx, heightPx, (int) UNIT_MIN_WIDTH, UNIT_MIN_HEIGHT, backing);
	}

	/** {@link #unitFor(int, int, int)} at the Interface size's default. */
	static float unitFor(int widthPx, int heightPx) {
		return unitFor(0, widthPx, heightPx);
	}

	/** A window {@code px} pixels across in title units of {@code unit} pixels (whole units, at least one), as the title adopts it. Pure. */
	static int units(int px, float unit) {
		return Math.max(1, (int) (px / unit));
	}

	/**
	 * Whether a title laid out {@code width × height} units is out of date for a {@code drawW × drawH} window at {@code unit}
	 * pixels per title unit (the window resized, or the unit changed with no resize). On the title's own unit ({@link #unitFor}),
	 * not the pages' ({@code ui.MenuScale}, which has a wider least): on windows narrower than about 1:1 the two differ, and testing
	 * the title against the pages' unit called it stale every frame (fit audit 12-22: rebuilt each frame, no hover easing, no
	 * tooltips). Pure.
	 */
	static boolean stale(int width, int height, int drawW, int drawH, float unit) {
		return width != units(drawW, unit) || height != units(drawH, unit);
	}

	/** The top bar's distance from the top and from the sides: close to the corners. */
	static int barTop(int height) {
		return Math.clamp(Math.round(height * 0.028F), 6, 11);
	}

	static int barSide(int width) {
		return Math.clamp(Math.round(width * 0.018F), 6, 12);
	}

	/** {@code units} × {@code scale}, rounded: a design length at a part's size. */
	static int scaled(float units, float scale) {
		return Math.round(units * scale);
	}

	/** The least size a part is drawn at in a window of {@code unit} pixels per menu unit (never under a pixel per unit). */
	static float least(float unit) {
		return unit > 0.0F ? 1.0F / unit : 1.0F;
	}

	/**
	 * The menu switch (owner 12-21: back where it was before r6): the top-left corner, on the corner margins. One rule for Flint's
	 * menu and Minecraft's title screen (which has nothing else up there), so the switch stays put while the two blend ({@code sw}
	 * the switch's size).
	 */
	static Box toggleBox(int width, int height, int toggleW, float sw) {
		return new Box(barSide(width), barTop(height), toggleW, scaled(BAR_H, sw), sw, true);
	}

	/** Where Minecraft's title screen's switch goes: where Flint's menu puts it ({@link #toggleBox}). */
	static Box switchBox(Measure toggle, int width, int height, float sw) {
		return toggleBox(width, height, toggle.at(sw), sw);
	}

	static int cornerMargin(int height) {
		return Math.clamp(Math.round(height * 0.012F), 2, 6);
	}

	/** One arrangement of the stack the window is tried with, smallest change first (logoPixels 0: no logo). */
	private record Try(int logoPixels, int pitchIndex, boolean fold, int lines) {
	}

	/** The stack's widths at a buttons size: as wide as the window allows, halves stacked when too narrow, the squares' rows. */
	private record Widths(int buttonW, int halfGap, int halfW, boolean stacked, int buttonH, int sq, int sg, int perRow, int foldW,
		boolean foldable) {
		static Widths of(Input in, float sb) {
			int buttonW = Math.max(1, Math.min(scaled(BUTTON_W, sb), in.width - 2 * CLEAR));
			int halfGap = scaled(HALF_GAP, sb);
			int halfW = (buttonW - halfGap) / 2;
			boolean stacked = halfW < HALF_MIN;
			int sq = scaled(SQUARE, sb);
			int sg = scaled(SQUARE_GAP, sb);
			int perRow = Math.max(1, (buttonW + sg) / (sq + sg));
			int foldW = foldWidth(in.squares, buttonW, halfGap, sq, sg);
			boolean foldable = !stacked && in.squares > 0 && foldW <= in.width - 2 * CLEAR;
			return new Widths(buttonW, halfGap, halfW, stacked, scaled(BUTTON_H, sb), sq, sg, perRow, foldW, foldable);
		}
	}

	static Result compute(Input in) {
		Result out = new Result();
		int width = in.width;
		int height = in.height;
		float floor = least(in.unit);
		float[] asked = new float[in.asked.length];
		for (int i = 0; i < asked.length; i++) {
			asked[i] = Math.max(floor, in.asked[i] > 0.0F ? in.asked[i] : 1.0F);
			out.scale[i] = asked[i];
		}
		if (in.adaptive && in.pxWidth > 0 && in.pxHeight > 0) {
			// The title's own size for this window (owner 12-21, 11:05 PM): the same share of the screen on every device, the
			// player's Menu sizes on top of it; the switch, the account, the corner lines and the stack alike.
			float base = adaptive(in.pxWidth, in.pxHeight) / in.unit;
			out.base = base;
			for (Part part : ADAPTIVE) {
				asked[part.ordinal()] = Math.max(floor, asked[part.ordinal()] * base);
				out.scale[part.ordinal()] = asked[part.ordinal()];
			}
		}
		int side = barSide(width);

		// The top bar: the switch at the top-left corner; at the right the account at the corner, its items before it, CLEAR from
		// the switch; too narrow for that, the right group's compact form; narrower still, that on a row of its own under the switch.
		int marginTop = barTop(height);
		float[] bar = {asked[Part.SWITCH.ordinal()], asked[Part.TOP_RIGHT.ordinal()]};
		boolean compact = false;
		float[] fitBar = fit(bar, floor, s -> barFits(in, s, false));
		if (!barFits(in, fitBar, false)) {
			compact = true;
			fitBar = fit(bar, floor, s -> barFits(in, s, true));
		}
		boolean wrapped = compact && !barFits(in, fitBar, true);
		out.compactBar = compact;
		out.wrappedBar = wrapped;
		float sw = fitBar[0];
		float st = fitBar[1];
		out.scale[Part.SWITCH.ordinal()] = sw;
		out.scale[Part.TOP_RIGHT.ordinal()] = st;
		int icon = scaled(ICON_BUTTON, st);
		int gap = scaled(TOP_GAP, st);
		int pillW = (compact ? in.pillCompact : in.pill).at(st);
		out.toggle = toggleBox(width, height, in.toggle.at(sw), sw);
		int rightY = wrapped ? out.toggle.bottom() + RAIL_GAP : marginTop;
		int x = width - side;
		out.pill = new Box(x - pillW, rightY, pillW, scaled(BAR_H, st), st, true);
		x = out.pill.x() - gap;
		out.icons = new Box[in.icons];
		for (int i = in.icons - 1; i >= 0; i--) {
			int iw = iconW(in, i, st, icon, compact);
			x -= iw;
			out.icons[i] = new Box(x, rightY, iw, icon, st, true);
			x -= gap;
		}
		int rightH = Math.max(icon, out.pill.h());
		int topBarBottom = wrapped ? rightY + rightH : marginTop + Math.max(rightH, out.toggle.h());
		out.topBarBottom = topBarBottom;
		int rightLeft = in.icons > 0 ? out.icons[0].x() : out.pill.x();
		Bar edge = new Bar(marginTop, wrapped ? width : out.toggle.right(), wrapped ? 0 : rightLeft, topBarBottom);

		// The stack: the first arrangement of the re-flow ladder that fits at the sizes asked; where none does, the largest sizes
		// at which one does (the larger of the logo and the buttons giving way first, never under 100 %); only then, the logo hidden.
		float sv = asked[Part.VERSION.ordinal()];
		float[] stackFit = fit(new float[] {asked[Part.LOGO.ordinal()], asked[Part.BUTTONS.ordinal()]}, floor,
			s -> arrange(in, Widths.of(in, s[1]), edge, s[0], s[1], sv, false) != null);
		float sl = stackFit[0];
		float sb = stackFit[1];
		out.scale[Part.LOGO.ordinal()] = sl;
		out.scale[Part.BUTTONS.ordinal()] = sb;
		float vl = asked[Part.LOGO.ordinal()];
		float vb = asked[Part.BUTTONS.ordinal()];
		if (in.adaptive && reference(in, out, edge, vl, vb, sv)) {
			// The reference proportions (owner 12-21, 11:05 PM): the logo near the top, clear space, the stack a third down.
			out.scale[Part.LOGO.ordinal()] = vl;
			out.scale[Part.BUTTONS.ordinal()] = vb;
			int left = Integer.MAX_VALUE;
			int right = Integer.MIN_VALUE;
			int bottom = Integer.MIN_VALUE;
			for (Box b : out.stackBoxes()) {
				left = Math.min(left, b.x());
				right = Math.max(right, b.right());
				bottom = Math.max(bottom, b.bottom());
			}
			// The corner lines clear the rows at the foot (the logo is at the top); Quick Play clears the logo too.
			finish(in, out, side, topBarBottom, sv, out.footerLines, out.quit.h(), bottom, left, right, Math.min(left, out.logo.x()));
			return out;
		}
		Widths wd = Widths.of(in, sb);
		Try chosen = arrange(in, wd, edge, sl, sb, sv, false);
		if (chosen == null) {
			chosen = arrange(in, wd, edge, sl, sb, sv, true);
		}
		if (chosen == null) {
			java.util.List<Try> all = ladder(in, wd, sl, true);
			chosen = all.get(all.size() - 1);
		}
		int buttonW = wd.buttonW();
		int halfW = wd.halfW();
		int halfGap = wd.halfGap();
		int buttonH = wd.buttonH();
		int sq = wd.sq();
		int sg = wd.sg();
		boolean stacked = wd.stacked();
		out.stacked = stacked;
		out.logoPixels = chosen.logoPixels();
		out.logoPx = chosen.logoPixels();
		out.folded = chosen.fold();
		out.pitch = scaled(PITCHES[chosen.pitchIndex()], sb);
		int logoGap = scaled(LOGO_GAPS[chosen.pitchIndex()], (sl + sb) / 2.0F);
		int logoW = logoUnits(in.logoTexels, chosen.logoPixels(), in.unit);
		int logoH = logoHeight(chosen.logoPixels(), in.unit);
		int block = logoH;
		int buttons = (rowCount(in, stacked, chosen.fold(), wd.perRow()) - 1) * out.pitch + buttonH;
		int rowsW = chosen.fold() ? wd.foldW() : buttonW;
		int stackW = Math.max(logoW, rowsW);
		// The corner lines are level with the rows, never with the logo (at the top): they clear the rows' width (fit audit 12-22).
		int bottomRoom = cornerRoom(in, chosen.lines(), sv, rowsW);
		int stackTop = edge.top(width, Math.max(stackW, splashReach(logoW, chosen.logoPixels(), in.unit)));
		// The logo and the stack as one group, its middle GROUP_MIDDLE down, LOGO_AIR between them; never higher than r6's logo.
		int air = block > 0 ? Math.max(logoGap, Math.round(height * LOGO_AIR)) : 0;
		int logoTop = Math.max(Math.max(stackTop + 4, Math.round(height * LOGO_TOP)), Math.round(height * GROUP_MIDDLE - (block + air + buttons) / 2.0F));
		int buttonsTop = logoTop + block + air;
		int floorY = height - bottomRoom - 2;
		if (buttonsTop + buttons > floorY) {
			// Short: the air under the logo gives way first (to the pitch's least), then the group rises, never into the top bar.
			int least = block > 0 ? logoGap : 0;
			buttonsTop = Math.max(stackTop + 4 + block + least, floorY - buttons);
			logoTop = Math.max(stackTop + 4, Math.min(logoTop, buttonsTop - least - block));
		}
		out.logo = new Box((width - logoW) / 2, logoTop, logoW, block, sl, block > 0);
		out.logoHeight = logoH;

		// The rows.
		int columnX = (width - buttonW) / 2;
		int halves = Math.clamp(in.halves, 0, in.buttons);
		int full = in.buttons - halves;
		int y = buttonsTop;
		out.column = new Box[in.buttons];
		for (int i = 0; i < full; i++) {
			out.column[i] = new Box(columnX, y, buttonW, buttonH, sb, true);
			y += out.pitch;
		}
		if (halves > 0) {
			if (stacked || halves == 1) {
				for (int i = 0; i < halves; i++) {
					out.column[full + i] = new Box(columnX, y, buttonW, buttonH, sb, true);
					y += out.pitch;
				}
			} else {
				int step = (buttonW - halfW) / (halves - 1);
				for (int i = 0; i < halves; i++) {
					int bx = i == halves - 1 ? columnX + buttonW - halfW : columnX + i * step;
					out.column[full + i] = new Box(bx, y, halfW, buttonH, sb, true);
				}
				y += out.pitch;
			}
		}
		out.squares = new Box[in.squares];
		if (in.squares > 0 && !chosen.fold()) {
			for (int start = 0; start < in.squares; start += wd.perRow()) {
				int n = Math.min(wd.perRow(), in.squares - start);
				int sx = (width - (n * sq + (n - 1) * sg)) / 2;
				for (int i = 0; i < n; i++) {
					out.squares[start + i] = new Box(sx + i * (sq + sg), y, sq, sq, sb, true);
				}
				y += out.pitch;
			}
		}
		if (stacked) {
			out.options = new Box(columnX, y, buttonW, buttonH, sb, true);
			y += out.pitch;
			out.quit = new Box(columnX, y, buttonW, buttonH, sb, true);
		} else {
			out.options = new Box(columnX, y, halfW, buttonH, sb, true);
			out.quit = new Box(columnX + buttonW - halfW, y, halfW, buttonH, sb, true);
			if (chosen.fold()) {
				// Folded: the squares beside Options | Quit, half before it and half after.
				int left = (in.squares + 1) / 2;
				int sx = columnX - halfGap - (left * sq + (left - 1) * sg);
				for (int i = 0; i < left; i++) {
					out.squares[i] = new Box(sx + i * (sq + sg), y, sq, sq, sb, true);
				}
				sx = columnX + buttonW + halfGap;
				for (int i = left; i < in.squares; i++) {
					out.squares[i] = new Box(sx + (i - left) * (sq + sg), y, sq, sq, sb, true);
				}
			}
		}
		int stackBottom = y + buttonH;
		int rowsLeft = (width - rowsW) / 2;
		finish(in, out, side, topBarBottom, sv, chosen.lines(), buttonH, stackBottom, rowsLeft, rowsLeft + rowsW, (width - stackW) / 2);
		return out;
	}

	/**
	 * The corner lines and Quick Play around a placed stack ({@code lines} version lines; the stack's foot; its rows' sides, which
	 * the corner lines clear; the whole group's left side with the logo, which Quick Play clears).
	 */
	private static void finish(Input in, Result out, int side, int topBarBottom, float sv, int lines, int buttonH, int stackBottom,
		int stackLeft, int stackRight, int groupLeft) {
		int width = in.width;
		int height = in.height;
		// The corner lines: the version lines at the left, Minecraft's copyright line at the right on a line that has room.
		out.scale[Part.VERSION.ordinal()] = sv;
		out.footerLines = lines;
		out.corners = lines > 0;
		float line = in.footerH / 2.0F;
		int footerH = (int) Math.ceil(lines * line * sv);
		int footerW = lines == 2 ? in.footer.at(sv) : lines == 1 ? in.footerOne.at(sv) : 0;
		out.footerY = height - cornerMargin(height);
		int copyW = in.copyrightW.at(sv);
		int lastW = lines == 2 ? in.footerSecond.at(sv) : footerW;
		out.copyrightOnFirst = false;
		out.copyrightShown = out.corners && side + lastW + CLEAR + copyW <= width - side;
		if (out.corners && !out.copyrightShown && lines == 2 && side + in.footerFirst.at(sv) + CLEAR + copyW <= width - side) {
			out.copyrightShown = true;
			out.copyrightOnFirst = true;
		}
		if (out.corners && stackBottom > out.footerY - footerH - 2) {
			// Level with the stack: the corner lines only where they clear it sideways.
			out.corners = stackLeft >= side + footerW + CLEAR;
			out.copyrightShown = out.corners && out.copyrightShown && stackRight <= width - side - copyW - CLEAR;
		}
		out.footer = new Box(side, out.footerY - footerH, footerW, footerH, sv, out.corners);

		// Quick Play, vertically centred at the left; hidden if it would come within CLEAR units of the stack or the corners.
		out.railW = SLOT + 2 * RAIL_PAD;
		out.railH = in.slots * SLOT + (in.slots - 1) * RAIL_GAP + 2 * RAIL_PAD;
		out.railX = Math.clamp(Math.round(width * 0.013F), 4, 8);
		out.railY = Math.round(height / 2.0F - out.railH / 2.0F);
		int leftmost = Math.min(groupLeft, out.folded && in.squares > 0 ? Math.min(stackLeft, out.squares[0].x()) : stackLeft);
		out.railVisible = in.slots > 0 && out.railX + out.railW + CLEAR <= leftmost && out.railY >= topBarBottom + 4
			&& out.railY + out.railH <= (out.corners ? out.footer.y() : height) - 4;
	}

	/** The design window the title is drawn for (the reference proportions, 16:9): its size in design units. */
	static final float DESIGN_W = 960.0F;
	static final float DESIGN_H = 540.0F;
	/** Pixels per design unit: the least while the window allows it (text about 11 px and up), and the most (5K stays sane). */
	static final float LEGIBLE_PX = 1.4F;
	static final float MAX_PX = 4.5F;
	/** The logo's width in design units (about 30 % of the window's width, as in the reference): 288 of 960. */
	static final float LOGO_DESIGN_W = 288.0F;
	/** A logo this close to whole pixels per texel is snapped to them (crisp); further away it is drawn filtered. */
	static final float LOGO_SNAP = 0.15F;
	/** The logo's top, a share of the window's height; the first button a quarter down plus this many design units. */
	static final float LOGO_TOP_SHARE = 0.062F;
	static final float FIRST_BELOW_QUARTER = 58.0F;
	/**
	 * At most this many design units from the logo's foot to the first row (16:9's 110 at 1080p, with room for rounding): a window
	 * taller than it is wide keeps 16:9's composition instead of the stack a quarter of the height down ({@link #TALL_EASE}).
	 */
	static final float LOGO_TO_FIRST = 112.0F;
	/** How far past square (height over width) that composition is eased in: fully from 4:5 (1.25). */
	static final float TALL_EASE = 0.25F;

	/**
	 * Pixels per design unit for a window (owner 12-21, 11:05 PM: "the title screen sits not too big and not too small" on every
	 * device): the window over the 960 × 540 design, height-limited on wide screens and width-limited on 4:3 / 5:4, so the stack
	 * takes the same share everywhere; at least {@link #LEGIBLE_PX} while the window has room for it (smaller windows scale down
	 * with them), at most {@link #MAX_PX}. Continuous: not Minecraft's GUI scale, not half steps. Pure.
	 */
	static float adaptive(int pxW, int pxH) {
		float target = Math.min(pxH / DESIGN_H, pxW / DESIGN_W);
		float least = Math.min(LEGIBLE_PX, Math.min(pxH / 400.0F, pxW / 320.0F));
		return Math.clamp(target, Math.max(0.5F, least), MAX_PX);
	}

	/** The logo's pixels per texel for {@code sl} (the logo's size over the menu unit {@code unit}), snapped when close. Pure. */
	static float logoPx(float sl, float unit) {
		float p = LOGO_DESIGN_W / LOGO_W * sl * unit;
		int whole = Math.round(p);
		return whole >= 1 && Math.abs(p - whole) <= LOGO_SNAP ? whole : Math.max(0.5F, p);
	}

	/**
	 * The title's own layout (owner 12-21, 11:05 PM, the reference picture's proportions): the logo near the top
	 * ({@link #LOGO_TOP_SHARE} of the height, about 30 % of the width), clear space, then the stack from a quarter down plus
	 * {@link #FIRST_BELOW_QUARTER}: Singleplayer, Multiplayer, Partnered Servers | Screenshots, the squares' row, Options… | Quit
	 * Game, each row {@link #ROW} apart. The sizes {@code sl} / {@code sb} already carry the window's factor ({@link #adaptive}) and
	 * the player's Menu sizes; each part grows about its own anchor (the logo's top centre, Singleplayer's top centre). False when
	 * it doesn't fit the window with the top bar and the corner lines: the re-flow ladder takes over then.
	 */
	private static boolean reference(Input in, Result out, Bar edge, float sl, float sb, float sv) {
		float u = in.unit;
		float cx = in.width / 2.0F;
		float bw = BUTTON_W * sb;
		float bh = BUTTON_H * sb;
		float row = ROW * sb;
		float halfW = (bw - HALF_GAP * sb) / 2.0F;
		float left = cx - bw / 2.0F;
		if (Math.round(bw) > in.width - 2 * CLEAR) {
			return false;
		}
		float p = logoPx(sl, u);
		int logoW = (int) Math.ceil(in.logoTexels * p / u);
		if (logoW > in.width - 2 * CLEAR) {
			return false;
		}
		int logoH = (int) Math.ceil(LOGO_H * p / u);
		int logoTop = Math.round(in.height * LOGO_TOP_SHARE);
		float first = in.height / 4.0F + FIRST_BELOW_QUARTER * sb;
		int rowsW = Math.round(bw);
		int stackW = Math.max(logoW, rowsW);
		int reach = logoW + 2 * (int) Math.ceil(SPLASH_REACH * p / u);
		int top = edge.top(in.width, Math.max(stackW, reach));
		logoTop = Math.max(logoTop, top + 4);
		// A window taller than it is wide (8:9, portrait): the stack under the logo as on 16:9, at the stack's size, rather than a
		// quarter of the height down (fit audit 12-22: a lone logo at the top, the stack far below it). Eased in from square to 4:5,
		// so a resize through square doesn't jump; square and wider (16:9, 4:3, 5:4) are unchanged.
		float tall = Math.clamp(((in.pxWidth > 0 ? in.pxHeight / (float) in.pxWidth : in.height / (float) in.width) - 1.0F) / TALL_EASE, 0.0F, 1.0F);
		first -= tall * Math.max(0.0F, first - (logoTop + logoH + LOGO_TO_FIRST * sb));
		if (logoTop + logoH + Math.round(LOGO_GAPS[0] * sb) > Math.round(first)) {
			return false;
		}
		java.util.List<Box> column = new java.util.ArrayList<>();
		int halves = Math.clamp(in.halves, 0, in.buttons);
		float y = first;
		for (int i = 0; i < in.buttons - halves; i++) {
			column.add(box(left, y, bw, bh, 1.0F, sb));
			y += row;
		}
		if (halves == 1) {
			column.add(box(left, y, bw, bh, 1.0F, sb));
			y += row;
		} else if (halves > 1) {
			float step = (bw - halfW) / (halves - 1);
			for (int i = 0; i < halves; i++) {
				column.add(box(left + i * step, y, halfW, bh, 1.0F, sb));
			}
			y += row;
		}
		Box[] squares = new Box[in.squares];
		float sq = SQUARE * sb;
		float sg = SQUARE_GAP * sb;
		int perRow = Math.max(1, (int) ((bw + sg) / (sq + sg)));
		for (int start = 0; start < in.squares; start += perRow) {
			int n = Math.min(perRow, in.squares - start);
			float sx = cx - (n * sq + (n - 1) * sg) / 2.0F;
			for (int i = 0; i < n; i++) {
				squares[start + i] = box(sx + i * (sq + sg), y, sq, sq, 1.0F, sb);
			}
			y += row;
		}
		Box options = box(left, y, halfW, bh, 1.0F, sb);
		Box quit = box(left + bw - halfW, y, halfW, bh, 1.0F, sb);
		// A short window: the version lines on one line first; still no room, the re-flow ladder.
		int lines = 2;
		while (lines > 0 && quit.bottom() > in.height - cornerRoom(in, lines, sv, rowsW) - 2) {
			lines--;
		}
		if (lines == 0) {
			return false;
		}
		out.footerLines = lines;
		out.logoPx = p;
		out.logoPixels = Math.max(1, Math.round(p));
		out.logoHeight = logoH;
		out.logo = new Box(Math.round(cx - logoW / 2.0F), logoTop, logoW, logoH, sl, true);
		out.column = column.toArray(new Box[0]);
		out.squares = squares;
		out.options = options;
		out.quit = quit;
		out.folded = false;
		out.stacked = false;
		out.pitch = Math.round(row);
		return true;
	}

	/** A GUI-unit length or place in menu units ({@code k} menu units per GUI unit), rounded: edges land on whole units. */
	private static int at(float gui, float k) {
		return Math.round(gui * k);
	}

	/** A box given in GUI units, in menu units: each edge rounded on its own, so neighbours keep their gutters. */
	private static Box box(float x, float y, float w, float h, float k, float scale) {
		int x0 = at(x, k);
		int y0 = at(y, k);
		return new Box(x0, y0, at(x + w, k) - x0, at(y + h, k) - y0, scale, true);
	}

	/** The logo's width in units at {@code k} pixels per texel. */
	private static int logoUnits(int texels, int k, float unit) {
		return (int) Math.ceil(texels * k / unit);
	}

	/** How far Minecraft's tilted yellow line reaches past the logo's right end, in logo texels (its widest, as the game sizes it). */
	static final int SPLASH_REACH = 80;

	/** The logo with its yellow line, as a width centred on the window (the line on both sides: the clearance is symmetric). */
	private static int splashReach(int logoW, int k, float unit) {
		return k > 0 ? logoW + 2 * logoUnits(SPLASH_REACH, k, unit) : 0;
	}

	/** The logo's height in units at {@code k} pixels per texel (0: no logo). */
	private static int logoHeight(int k, float unit) {
		return (int) Math.ceil(LOGO_H * k / unit);
	}

	/** The squares and Options | Quit side by side in one row: its width. */
	private static int foldWidth(int squares, int buttonW, int halfGap, int sq, int sg) {
		int left = (squares + 1) / 2;
		int right = squares - left;
		int w = buttonW;
		if (left > 0) {
			w += halfGap + left * sq + (left - 1) * sg;
		}
		if (right > 0) {
			w += halfGap + right * sq + (right - 1) * sg;
		}
		return w;
	}

	/** How many rows of buttons the stack has. */
	static int rowCount(Input in, boolean stacked, boolean folded, int perRow) {
		int halves = Math.clamp(in.halves, 0, in.buttons);
		int rows = in.buttons - halves + (halves == 0 ? 0 : stacked ? halves : 1);
		if (in.squares > 0 && !folded) {
			rows += (in.squares + perRow - 1) / perRow;
		}
		return rows + (stacked ? 2 : 1);
	}

	/** The room an arrangement of the stack needs: the logo, the least air under it and the rows. */
	private static int need(Input in, Try t, float sl, float sb, boolean stacked, int perRow) {
		int logoH = logoHeight(t.logoPixels(), in.unit);
		int pitch = scaled(PITCHES[t.pitchIndex()], sb);
		return (logoH > 0 ? logoH + scaled(LOGO_GAPS[t.pitchIndex()], (sl + sb) / 2.0F) : 0)
			+ (rowCount(in, stacked, t.fold(), perRow) - 1) * pitch + scaled(BUTTON_H, sb);
	}

	/**
	 * The top bar's edge for the stack: the switch at the top-left (its right edge {@code leftRight}), the right group at the
	 * top-right (its left edge {@code rightLeft}). A stack that clears both sideways may rise between them, to the top margin; one
	 * that doesn't starts under the bar.
	 */
	record Bar(int marginTop, int leftRight, int rightLeft, int bottom) {
		/** The line a stack {@code stackW} wide starts under, in a window {@code width} wide. */
		int top(int width, int stackW) {
			boolean clears = (width - stackW) / 2 >= leftRight + CLEAR && (width + stackW) / 2 + CLEAR <= rightLeft;
			return clears ? marginTop - 4 : bottom;
		}
	}

	/** The ladder's first arrangement whose stack fits between the top bar and the corner lines, or null when none does. */
	private static @org.jspecify.annotations.Nullable Try arrange(Input in, Widths wd, Bar edge, float sl, float sb, float sv,
		boolean dropLogo) {
		for (Try t : ladder(in, wd, sl, dropLogo)) {
			int rowsW = t.fold() ? wd.foldW() : wd.buttonW();
			int logoW = logoUnits(in.logoTexels, t.logoPixels(), in.unit);
			int stackW = Math.max(logoW, rowsW);
			int room = in.height - edge.top(in.width, Math.max(stackW, splashReach(logoW, t.logoPixels(), in.unit))) - 4
				- cornerRoom(in, t.lines(), sv, rowsW) - 2;
			if (need(in, t, sl, sb, wd.stacked(), wd.perRow()) <= room) {
				return t;
			}
		}
		return null;
	}

	/**
	 * The re-flow ladder, smallest change first: the logo smaller, down to one pixel per texel; tighter rows; the squares folded
	 * beside Options | Quit; the corner lines on one line, then none; with {@code dropLogo}, last, the logo hidden (the stack
	 * stays). A window narrower than the logo at one pixel per texel never shows it.
	 */
	private static java.util.List<Try> ladder(Input in, Widths wd, float sl, boolean dropLogo) {
		// The logo's whole pixels per texel: about LOGO_SHARE × the buttons' width, never wider than the window allows.
		int kMax = Math.max(1, Math.round(LOGO_SHARE * BUTTON_W * sl * in.unit / in.logoTexels));
		while (kMax > 0 && logoUnits(in.logoTexels, kMax, in.unit) > in.width - 2 * CLEAR) {
			kMax--;
		}
		int kLow = Math.min(1, kMax);
		int tight = PITCHES.length - 1;
		java.util.List<Try> tries = new java.util.ArrayList<>();
		for (int k = kMax; k >= kLow; k--) {
			tries.add(new Try(k, 0, false, 2));
		}
		for (int p = 1; p < PITCHES.length; p++) {
			tries.add(new Try(kLow, p, false, 2));
		}
		if (wd.foldable()) {
			tries.add(new Try(kLow, tight, true, 2));
		}
		tries.add(new Try(kLow, tight, wd.foldable(), 1));
		tries.add(new Try(kLow, tight, wd.foldable(), 0));
		if (dropLogo && kLow > 0) {
			tries.add(new Try(0, tight, wd.foldable(), 0));
		}
		return tries;
	}

	/**
	 * The room the corner lines take from the window's foot ({@code lines} of them, margin included), or none when they clear a
	 * stack {@code stackW} wide sideways.
	 */
	private static int cornerRoom(Input in, int lines, float sv, int stackW) {
		if (lines == 0) {
			return 0;
		}
		int side = barSide(in.width);
		int footerW = lines == 2 ? in.footer.at(sv) : in.footerOne.at(sv);
		int stackLeft = (in.width - stackW) / 2;
		if (stackLeft >= side + footerW + CLEAR && stackLeft >= side + in.copyrightW.at(sv) + CLEAR) {
			return 0;
		}
		return (int) Math.ceil(lines * in.footerH / 2.0F * sv) + cornerMargin(in.height);
	}

	/** Whether the top bar fits at sizes {@code s} (switch, right group), full or compact. */
	private static boolean barFits(Input in, float[] s, boolean compact) {
		// The switch at the left and the right group at the right on one row, CLEAR between them.
		int side = barSide(in.width);
		return side + estimate(in.toggle, s[0]) + CLEAR <= in.width - side - rightWidth(in, s[1], compact);
	}

	/**
	 * The largest sizes up to {@code asked} for which {@code fits} holds: the parts asked largest give way first (each is capped at
	 * a common size, in twentieths, never under what was asked of it and 100 %, nor under {@code floor}); {@code asked} itself
	 * when it fits, or when nothing does.
	 */
	static float[] fit(float[] asked, float floor, java.util.function.Predicate<float[]> fits) {
		if (fits.test(asked)) {
			return asked.clone();
		}
		float top = 0.0F;
		for (float a : asked) {
			top = Math.max(top, a);
		}
		float lowest = floor;
		for (float a : asked) {
			lowest = Math.max(lowest, Math.min(a, 1.0F));
		}
		float[] tried = asked.clone();
		int least = (int) Math.ceil(lowest * STEPS - EPSILON);
		for (int step = (int) Math.floor(top * STEPS - EPSILON); step >= least; step--) {
			float cap = step / STEPS;
			for (int i = 0; i < asked.length; i++) {
				tried[i] = Math.min(asked[i], Math.max(cap, Math.min(asked[i], 1.0F)));
			}
			if (fits.test(tried)) {
				return tried.clone();
			}
		}
		for (int i = 0; i < asked.length; i++) {
			tried[i] = Math.min(asked[i], Math.max(lowest, Math.min(asked[i], 1.0F)));
		}
		return tried;
	}

	/** A width at a size, from its width at 100 % (fitting tries many sizes; text is measured only at the one chosen), with room for rounding. */
	private static int estimate(Measure measure, float scale) {
		return scale == 1.0F ? measure.at(1.0F) : (int) Math.ceil(measure.at(1.0F) * scale) + 2;
	}

	/** The account and the items beside it, at {@code scale}. */
	private static int rightWidth(Input in, float scale, boolean compact) {
		int sum = estimate(compact ? in.pillCompact : in.pill, scale);
		for (int i = 0; i < in.icons; i++) {
			sum += iconW(in, i, scale, scaled(ICON_BUTTON, scale), compact) + scaled(TOP_GAP, scale);
		}
		return sum;
	}

	/** A top-bar item's width at {@code scale}: its own (labelled, full or compact) or the square. */
	private static int iconW(Input in, int i, float scale, int square, boolean compact) {
		java.util.function.IntFunction<Measure> widths = compact && in.iconCompact != null ? in.iconCompact : in.iconWidth;
		return widths == null ? square : Math.max(square, widths.apply(i).at(scale));
	}
}
