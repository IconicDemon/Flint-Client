package com.flintclient.client.control.rshift;


import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.feature.CrosshairCode;
import com.flintclient.client.control.feature.CrosshairDrawing;
import com.flintclient.client.control.feature.CrosshairPicture;
import com.flintclient.client.control.feature.CrosshairPresets;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods.Crosshair;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.Services;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsSegmented;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Crosshair's live preview, kept in view at the top of its page while the settings scroll: the crosshair at the size the game
 * draws it (the game's GUI scale) over a plain dark backdrop (or a light one, or a Minecraft day, from the toggle in its corner),
 * redrawn the moment a setting changes. Beside it, the
 * presets ({@link CrosshairPresets}): a row of tiles, each showing its crosshair in your colours, one click to take its shape
 * (the chosen one ringed in the accent); and the way to the drawing pad.
 */
final class CrosshairPreview extends Node {
	private static final float HEIGHT = 128;
	/** A preset tile's side, and the room between tiles. */
	private static final float TILE = 52;
	private static final float TILE_GAP = 8;
	private final Box box = new Box("crosshair_preview_page");
	private final TextLine title = DsType.line(DsType.STRONG, "Presets");
	/**
	 * Whether it sits in Flint's menu ({@code FlintMenu}'s mod page, the kit's units) or the older window (its own layout units,
	 * {@link MenuStyle#d}).
	 */
	private final boolean kit;
	private final DsButton draw;
	private final List<PresetTile> tiles = new ArrayList<>();
	/** Behind the preview: Dark (the default), Light or a Minecraft day; remembered. */
	private final DsSegmented backdrop;
	/** The share code: your design to the clipboard, or a friend's from it ({@link CrosshairCode}). */
	private final DsButton copy;
	private final DsButton paste;
	private long saidAt;

	CrosshairPreview(CrosshairPad pad) {
		this(pad, false);
	}

	CrosshairPreview(CrosshairPad pad, boolean kit) {
		this.kit = kit;
		for (CrosshairPresets.Preset preset : CrosshairPresets.ALL) {
			tiles.add(add(new PresetTile(preset)));
		}
		// The kit's text-only secondary buttons and segmented control, as on every other page.
		draw = add(new DsButton("Draw your own", DsButton.Kind.SECONDARY, pad::show).size(DsButton.Size.SM));
		backdrop = add(new DsSegmented(new String[] {"Dark", "Light", "Scene"}, Box.mode(), Box::setMode));
		backdrop.name("Preview background");
		backdrop.tooltip("Preview background\nCheck your crosshair on a dark backdrop, a light one or a Minecraft day");
		copy = add(new DsButton("Copy code", DsButton.Kind.SECONDARY, this::copyCode).size(DsButton.Size.SM));
		copy.tooltip("Copy code\nYour whole crosshair design (not the drawing or the key) on the clipboard as one line, to share");
		paste = add(new DsButton("Paste code", DsButton.Kind.SECONDARY, this::pasteCode).size(DsButton.Size.SM));
		paste.tooltip("Paste code\nTakes the crosshair design from a share code on the clipboard");
	}

	private void copyCode() {
		ModuleState s = ControlState.layout().module(Crosshair.ID);
		if (s != null) {
			Services.setClipboard(CrosshairCode.encode(s));
			say(copy, "Copied");
		}
	}

	private void pasteCode() {
		ModuleState s = ControlState.layout().module(Crosshair.ID);
		if (s == null) {
			return;
		}
		if (CrosshairCode.apply(Services.clipboard(), s)) {
			ControlState.settings().recordChange(Crosshair.ID);
			say(paste, "Applied");
		} else {
			say(paste, "No code copied");
		}
	}

	/** {@code words} on {@code button} for two seconds (how the copy or paste went). */
	private void say(DsButton button, String words) {
		copy.setLabel("Copy code");
		paste.setLabel("Paste code");
		button.setLabel(words);
		// Its name keeps what it does, with how it went after (as a screen reader says it).
		button.name((button == copy ? "Copy code" : "Paste code") + ", " + words.toLowerCase(java.util.Locale.ROOT));
		saidAt = Clock.millis();
		invalidate();
	}

	/**
	 * {@code px} design pixels in layout units. In Flint's menu a fixed share of the kit's unit (fit review 12-22: the old window's
	 * units, {@link MenuStyle#d}, are set by whichever of its screens was laid out last, so on 1.8.9 at 1366 x 768 the tiles came
	 * out a third smaller than on 26.4.1 and the grid ended two thirds across the card); the same everywhere, every line.
	 */
	private float d(float px) {
		return kit ? px * KIT_UNIT : MenuStyle.d(px);
	}

	/** Kit units per design pixel in Flint's menu: 26.4.1's look (a 52 px tile is 39 units, 58 px at 1366 x 768). */
	private static final float KIT_UNIT = 0.75F;

	/** The title's line with room around it, in layout units. */
	private float line() {
		return Math.max(d(22), DsType.lineHeight(DsType.STRONG) + Ds.S8);
	}

	private float boxWidth(float width) {
		return Math.min(width * 0.42F, d(HEIGHT) * 2.0F);
	}

	/** The room across the column beside the picture (its base width), inside the card's padding. */
	private float columnRoom(float width) {
		return width - 2 * pad() - boxWidth(width) - d(GUTTER);
	}

	/** Between the picture and the column beside it. */
	private static final float GUTTER = 16;
	/** The most a side layout's tile grows past {@link #TILE} to fill the column (the picture takes the rest). */
	private static final float TILE_GROWTH = 1.3F;

	/** How many tiles fit across the column beside the picture. */
	private int columns(float width) {
		float room = columnRoom(width);
		return Math.max(1, Math.min(tiles.size(), (int) Math.floor((room + d(TILE_GAP)) / (d(TILE) + d(TILE_GAP)))));
	}

	/**
	 * The side layout's tile side: the column filled to the card's right padding (fit review 12-22: on 1.8.9 the twelve tiles
	 * ended two thirds across), at most {@link #TILE_GROWTH} times {@link #TILE}; past that the picture takes the rest.
	 */
	private float sideTile(float width) {
		return fillTile(columnRoom(width), rowColumns(width), d(TILE_GAP), d(TILE), d(TILE) * TILE_GROWTH);
	}

	/** The side of {@code cols} tiles {@code gap} apart filling {@code room} edge to edge, from {@code least} to {@code most}. Pure. */
	static float fillTile(float room, int cols, float gap, float least, float most) {
		int n = Math.max(1, cols);
		return Math.max(least, Math.min(most, (room - (n - 1) * gap) / n));
	}

	/** The most columns, at most {@code fit}, that make whole rows of {@code n} tiles (12: 12, 6, 4, 3, 2, else 1). Pure. */
	static int wholeRows(int n, int fit) {
		for (int cols = Math.min(fit, n); cols > 1; cols--) {
			if (n % cols == 0) {
				return cols;
			}
		}
		return 1;
	}

	/** The side layout's picture width: its base, and whatever the tiles leave of the column at their largest. */
	private float sideBox(float width) {
		int cols = rowColumns(width);
		float grid = cols * sideTile(width) + (cols - 1) * d(TILE_GAP);
		return Math.max(boxWidth(width), width - 2 * pad() - d(GUTTER) - grid);
	}

	/**
	 * Fit review 12-22: in the narrow side column (a mod page from 1440 px wide up) the picture beside the presets became a tall
	 * portrait strip and the grid changed shape at every size (4, 3, 6 columns). There the card stacks instead: a 16:9 picture
	 * across the top, then the presets in whole rows of 6 (4 or 3 where 6 would make the tiles too small), then the buttons.
	 */
	private boolean vertical(float width) {
		return columns(width) < 5;
	}

	/**
	 * The side layout's tile columns: as many as fit beside the picture, made a whole share of the presets (12, 6, 4, 3...), so no
	 * row is ragged (fit review 12-22: 8 + 4 at 1280 x 720 Large).
	 */
	private int rowColumns(float width) {
		return wholeRows(tiles.size(), columns(width));
	}

	/**
	 * The card's one inner padding: the picture, the presets' title, the tiles and the buttons all start and end the same
	 * distance in from the card's edges (fit review 12-22: the picture sat 12 px in, the rest 25-30 px; beside the picture 10 px
	 * against 41).
	 */
	private float pad() {
		return d(12);
	}

	/** The stacked card's tile columns: 6, else 4, else 3 (whole rows of the presets), tiles never under {@link #MIN_TILE}. */
	private int verticalColumns(float width) {
		float room = width - 2 * pad();
		for (int cols : new int[] {6, 4, 3}) {
			if ((room - (cols - 1) * d(TILE_GAP)) / cols >= d(MIN_TILE)) {
				return cols;
			}
		}
		return 3;
	}

	/**
	 * The stacked card's tile side: the row filled edge to edge, (the inner width less the gaps) over the columns, so the grid's
	 * right edge lines up with the picture's and the buttons' on every line (fit review 12-22: on 1.8.9 a 52-unit cap left an
	 * empty strip a third of the card wide).
	 */
	private float verticalTile(float width) {
		int cols = verticalColumns(width);
		return (width - 2 * pad() - (cols - 1) * d(TILE_GAP)) / cols;
	}

	/** The stacked card's picture height: 16:9 of its width inside the card's padding. */
	private float verticalBox(float width) {
		return (width - 2 * pad()) * 9.0F / 16.0F;
	}

	/** The least a stacked card's tile is (a crosshair still reads at its own size in it). */
	private static final float MIN_TILE = 34;

	private float blockHeight(float width) {
		float buttonH = Ds.H_SM;
		if (vertical(width)) {
			int cols = verticalColumns(width);
			int rows = (tiles.size() + cols - 1) / cols;
			float tile = verticalTile(width);
			boolean drawStacked = verticalStacked(width);
			return pad() + verticalBox(width) + d(12) + line() + d(4) + rows * tile + (rows - 1) * d(TILE_GAP) + d(12) + buttonH + d(8)
				+ buttonH + (drawStacked ? d(8) + buttonH : 0) + pad();
		}
		int rows = (tiles.size() + rowColumns(width) - 1) / rowColumns(width);
		float column = pad() + line() + d(4) + rows * sideTile(width) + (rows - 1) * d(TILE_GAP) + d(12) + buttonH + d(8) + buttonH + pad()
			+ (stacked(width) ? buttonH + d(8) : 0);
		return Math.max(d(HEIGHT), column);
	}

	/** Whether the backdrop choice goes on its own row under Draw your own (the two don't fit side by side in the column). */
	private boolean stacked(float width) {
		return draw.prefWidth() + d(12) + backdrop.prefWidth() > width - 2 * pad() - sideBox(width) - d(GUTTER);
	}

	/** {@link #stacked} for the stacked card: the whole card's width is the room. */
	private boolean verticalStacked(float width) {
		return draw.prefWidth() + d(12) + backdrop.prefWidth() > width - 2 * pad();
	}

	@Override
	public float prefHeight(float width) {
		return blockHeight(width) + d(16);
	}

	/** The left edge of the presets, the title and the buttons. */
	private float textLeft() {
		return vertical(w) ? x + pad() : x + pad() + sideBox(w) + d(GUTTER);
	}

	/** The presets' title line's top. */
	private float titleTop() {
		return vertical(w) ? y + pad() + verticalBox(w) + d(12) : y + pad();
	}

	@Override
	protected void layout() {
		float bh = Ds.H_SM;
		float left = textLeft();
		boolean vert = vertical(w);
		int cols = vert ? verticalColumns(w) : rowColumns(w);
		float tile = vert ? verticalTile(w) : sideTile(w);
		float top = titleTop() + line() + d(4);
		for (int i = 0; i < tiles.size(); i++) {
			tiles.get(i).setBounds(left + (i % cols) * (tile + d(TILE_GAP)), top + (i / cols) * (tile + d(TILE_GAP)), tile, tile);
		}
		// The grid's right edge: the card's right padding. The buttons' rows end there too.
		float right = x + w - pad();
		float bottomRow = y + blockHeight(w) - bh - pad();
		if (vert ? verticalStacked(w) : stacked(w)) {
			// Too narrow for both: the backdrop choice on the last row, Draw your own above it.
			backdrop.setBounds(left, bottomRow, backdrop.prefWidth(), bh);
			draw.setBounds(left, bottomRow - bh - d(8), draw.prefWidth(), bh);
		} else {
			draw.setBounds(left, bottomRow, draw.prefWidth(), bh);
			// The backdrop choice on the same row, its right edge on the grid's (fit review 12-22: the row stopped short of it).
			backdrop.setBounds(right - backdrop.prefWidth(), draw.y(), backdrop.prefWidth(), bh);
		}
		// The share code's buttons on the row above.
		float codeY = draw.y() - bh - d(8);
		copy.setBounds(left, codeY, copy.prefWidth(), bh);
		paste.setBounds(copy.x() + copy.width() + d(12), codeY, paste.prefWidth(), bh);
	}

	@Override
	protected void paint(Canvas c) {
		if (saidAt != 0 && Clock.millis() - saidAt > 2000) {
			saidAt = 0;
			copy.setLabel("Copy code");
			paste.setLabel("Paste code");
		}
		float bh = blockHeight(w);
		// The same card surface as the other mods' previews.
		DsPaint.surface(c, x, y, w, bh, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
		if (vertical(w)) {
			box.paint(c, x + pad(), y + pad(), w - 2 * pad(), verticalBox(w));
		} else {
			// The same padding all round as the column beside it.
			box.paint(c, x + pad(), y + pad(), sideBox(w), bh - 2 * pad());
		}
		float left = textLeft();
		float room = x + w - pad() - left;
		DsPaint.text(c, title, left, titleTop() + line() / 2, room, DsTheme.TEXT);
		// No scale caption (fit review 12-22: its words changed from one window size to the next); the preview is at the GUI scale
		// wherever it fits, as the game draws it.
	}

	/**
	 * A preset's tile: its crosshair in your colours (your own scale and offset left out, so it sits in the middle), as large as
	 * the game draws it when that fits the tile, else at the largest whole scale that does; ringed in the accent while your
	 * crosshair has its shape. Worked out again only when a setting changes.
	 */
	private static final class PresetTile extends Pressable {
		private final CrosshairPresets.Preset preset;
		private final ModuleState sample = new ModuleState(com.flintclient.client.control.model.mods.PlayerMods.Crosshair.DESCRIPTOR);
		private @Nullable CrosshairPicture picture;
		private int[] background = new int[0];
		private long drawnFor = Long.MIN_VALUE;
		private final Runs runs = new Runs();
		/** How far the picture is moved so what it draws sits in the tile's middle, in pixels. */
		private int shiftX;
		private int shiftY;

		/** A scratch picture the presets are measured in (big enough for any preset at scale 2). Render thread. */
		private static final int MEASURE_SIDE = 192;
		private static final CrosshairPicture MEASURE = new CrosshairPicture(MEASURE_SIDE, MEASURE_SIDE);
		private static final int[] MEASURE_BG = new int[MEASURE_SIDE * MEASURE_SIDE];

		/**
		 * The whole scale a preset is drawn at in a tile {@code side} pixels across (fit review 12-22: the glyphs jumped from tiny
		 * to large from tile to tile, and a hairline preset drawn at 1 came out blank on 1.8.9 at 1366 x 768 and at 3840 x 2160
		 * GUI 1): what it draws is measured at scale 2, then scaled to about half the tile (never past four fifths), with its
		 * strokes never heavier than a twelfth of the tile, so a dot stays a dot; never under 2, so a one-pixel line always shows.
		 * Whole steps, pixel for pixel: sharp at every size.
		 */
		private static int glyphScale(ModuleState sample, int side, int fill, CrosshairDrawing drawing) {
			java.util.Arrays.fill(MEASURE_BG, 0xFF000000 | fill);
			MEASURE.draw(sample, 2, MEASURE_BG, drawing, 0);
			int[] t = MEASURE.touched();
			if (t == null) {
				return 2;
			}
			// The pixels one scale step makes it across.
			float unit = Math.max(t[2] - t[0] + 1, t[3] - t[1] + 1) / 2.0F;
			int half = Math.round(side * 0.5F / unit);
			int most = (int) Math.floor(side * 0.8F / unit);
			int weight = (int) (side / 12.0F / Math.max(1, sample.integer(Crosshair.THICKNESS)));
			int scale = Math.max(2, Math.min(Math.min(half, weight), most));
			// Only where even 2 would not fit the tile (a tile a few pixels wide) is it drawn smaller.
			return unit * scale > side ? 1 : scale;
		}

		PresetTile(CrosshairPresets.Preset preset) {
			super(null);
			this.preset = preset;
			setAction(this::choose);
			name("Preset " + preset.name());
			tooltip(preset.name());
		}

		private void choose() {
			ModuleState s = ControlState.layout().module(Crosshair.ID);
			if (s != null && preset.apply(s)) {
				ControlState.settings().recordChange(Crosshair.ID);
			}
		}

		@Override
		protected void paint(Canvas c) {
			ModuleState s = ControlState.layout().module(Crosshair.ID);
			if (s == null) {
				return;
			}
			boolean chosen = preset.matches(s);
			float rad = Ds.rControl();
			// The kit's raised tile (opaque: the crosshair's picture is laid over this colour).
			int fill = DsTheme.mix(DsTheme.SURFACE_2, DsTheme.SURFACE_3, hover) | 0xFF000000;
			DsPaint.surface(c, x, y, w, h, rad, fill, 0);
			int x0 = c.px(x);
			int y0 = c.px(y);
			int pw = c.px(x + w) - x0;
			int ph = c.px(y + h) - y0;
			if (pw > 4 && ph > 4) {
				int gs = Frame.windowGuiScale();
				CrosshairDrawing drawing = CrosshairDrawing.shared();
				long key = (((long) System.identityHashCode(s) * 31 + s.revision()) * 31 + gs) * 31 + pw * 4099L + ph + fill;
				if (key != drawnFor || picture == null) {
					drawnFor = key;
					sample.copyFrom(s);
					sample.set(Crosshair.SCALE, 100);
					sample.set(Crosshair.OFFSET_X, 0);
					sample.set(Crosshair.OFFSET_Y, 0);
					preset.apply(sample);
					int scale = glyphScale(sample, Math.min(pw, ph), fill, drawing);
					if (picture == null || picture.width() != pw || picture.height() != ph) {
						picture = new CrosshairPicture(pw, ph);
						background = new int[pw * ph];
					}
					java.util.Arrays.fill(background, 0xFF000000 | fill);
					picture.draw(sample, scale, background, drawing, 0);
					runs.from(picture);
					// Centred by what it draws, not by its cell (the chevron sat low; a turned shape off by a pixel).
					int[] t = picture.touched();
					shiftX = t == null ? 0 : Math.round((pw - 1 - t[0] - t[2]) / 2.0F);
					shiftY = t == null ? 0 : Math.round((ph - 1 - t[1] - t[3]) / 2.0F);
				}
				runs.paint(c, x0 + shiftX, y0 + shiftY);
			}
			// The chosen one: the selected edge (the accent mark), the others a hairline.
			DsPaint.surface(c, x, y, w, h, rad, 0, chosen ? DsTheme.ACCENT_MARK | 0xFF000000 : DsTheme.LINE);
			DsPaint.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	/** A crosshair picture as runs of one colour along each row, drawn as fills (no texture to upload when it changes). */
	static final class Runs {
		/** x0, x1, y, colour for each run. */
		private int[] runs = new int[256];
		private int count;

		void from(CrosshairPicture p) {
			count = 0;
			int width = p.width();
			int[] px = p.pixels();
			for (int y = 0; y < p.height(); y++) {
				int row = y * width;
				int x = 0;
				while (x < width) {
					int color = px[row + x];
					if (color == 0) {
						x++;
						continue;
					}
					int end = x + 1;
					while (end < width && px[row + end] == color) {
						end++;
					}
					if ((count + 1) * 4 > runs.length) {
						runs = java.util.Arrays.copyOf(runs, runs.length * 2);
					}
					int at = count * 4;
					runs[at] = x;
					runs[at + 1] = end;
					runs[at + 2] = y;
					runs[at + 3] = color;
					count++;
					x = end;
				}
			}
		}

		void paint(Canvas c, int x0, int y0) {
			for (int i = 0; i < count; i++) {
				int at = i * 4;
				c.fill(x0 + runs[at], y0 + runs[at + 2], x0 + runs[at + 1], y0 + runs[at + 2] + 1, runs[at + 3]);
			}
		}
	}

	/**
	 * The preview itself, for the page and the pad: the scene as a texture (made again only when its size or the GUI scale
	 * changes) and the crosshair as runs of pixels (worked out again only when a setting or the drawing changes; each frame with
	 * the rainbow).
	 */
	static final class Box {
		private final String path;
		private @Nullable Texture scene;
		private int sceneW;
		private int sceneH;
		private int sceneScale;
		/** The scene is a texel a pixel (the real day), not a texel a GUI unit. */
		private boolean sceneFull;
		private int[] background = new int[0];
		private @Nullable CrosshairPicture picture;
		private long drawnFor = Long.MIN_VALUE;
		/** The crosshair's runs: x0, x1, y, colour for each. */
		private int[] runs = new int[256];
		private int runCount;

		private int sceneMode = -1;
		/** The whole scale the crosshair was last drawn at (0 before the first frame). */
		private int shownScale;

		Box(String path) {
			this.path = path;
		}

		/** The whole scale the crosshair is shown at: the GUI scale, or larger where that would be too small to see. */
		int shownScale() {
			return shownScale;
		}

		/** The backdrop chosen: 0 dark, 1 light, 2 a real Minecraft day (the default); kept with Flint's menu settings. */
		static int mode() {
			com.flintclient.client.control.store.ControlSettings s = ControlState.settings();
			return s.sectionCollapsed("crosshair-preview/light") ? 1 : s.sectionCollapsed("crosshair-preview/dark") ? 0 : 2;
		}

		static void setMode(int mode) {
			com.flintclient.client.control.store.ControlSettings s = ControlState.settings();
			s.setSectionCollapsed("crosshair-preview/light", mode == 1);
			s.setSectionCollapsed("crosshair-preview/dark", mode == 0);
			s.setSectionCollapsed("crosshair-preview/scene", mode == 2);
		}

		void paint(Canvas c, float x, float y, float w, float h) {
			int x0 = c.px(x);
			int y0 = c.px(y);
			int pw = c.px(x + w) - x0;
			int ph = c.px(y + h) - y0;
			if (pw <= 4 || ph <= 4) {
				return;
			}
			int gs = Frame.windowGuiScale();
			ensureScene(pw, ph, gs);
			ModuleState s = ControlState.layout().module(Crosshair.ID);
			if (s == null || scene == null) {
				return;
			}
			c.pushClip(x0, y0, x0 + pw, y0 + ph);
			c.texture(scene, x0, y0, sceneFull ? sceneW : sceneW * gs, sceneFull ? sceneH : sceneH * gs, sceneW, sceneH, 0xFFFFFFFF);
			CrosshairDrawing drawing = CrosshairDrawing.shared();
			boolean rainbow = s.bool(Crosshair.RAINBOW);
			int ticks = rainbow ? (int) (Clock.millis() / 16 % 125000) : 0;
			// The game's own size, never under 2 nor under a ninetieth of the picture's height a step (fit review 12-22: at
			// 3840 x 2160 GUI 1 a scale-1 crosshair is a one-pixel hairline, lost in the middle of the lake).
			int scale = Math.max(Math.max(2, gs), Math.round(ph / 90.0F));
			shownScale = scale;
			long key = (((long) System.identityHashCode(s) * 31 + s.revision()) * 31 + drawing.revision()) * 31 + scale;
			key = (key * 31 + pw) * 31 + ph;
			key = key * 31 + ticks;
			if (key != drawnFor || picture == null) {
				drawnFor = key;
				if (picture == null || picture.width() != pw || picture.height() != ph) {
					picture = new CrosshairPicture(pw, ph);
				}
				picture.draw(s, scale, background, drawing, ticks);
				runs(picture);
			}
			for (int i = 0; i < runCount; i++) {
				int at = i * 4;
				c.fill(x0 + runs[at], y0 + runs[at + 2], x0 + runs[at + 1], y0 + runs[at + 2] + 1, runs[at + 3]);
			}
			c.popClip();
			// Soft corners and a hairline: the kit's control corner on the card it sits on.
			int radius = c.px(Ds.rControl());
			c.roundCorners(x0, y0, pw, ph, radius, DsTheme.SURFACE_1);
			c.ring(x0, y0, pw, ph, radius, 1, DsTheme.LINE);
		}

		/** The scene for a {@code pw × ph} pixel box at GUI scale {@code gs}, and each pixel's colour behind the crosshair. */
		private void ensureScene(int pw, int ph, int gs) {
			int mode = mode();
			// Scene: the real Minecraft day (PreviewBackdrop) at the box's own pixel size; Dark and Light: a texel a GUI unit.
			boolean full = mode == 2;
			int tw = full ? pw : (pw + gs - 1) / gs;
			int th = full ? ph : (ph + gs - 1) / gs;
			if (scene != null && tw == sceneW && th == sceneH && gs == sceneScale && background.length == pw * ph && mode == sceneMode) {
				return;
			}
			sceneMode = mode;
			int[] texels = full ? PreviewBackdrop.pixels(pw, ph) : CrosshairPicture.backdrop(tw, th, mode == 1);
			if (texels == null) {
				// The day is still being read: the dark backdrop meanwhile, asked again next frame.
				full = false;
				tw = (pw + gs - 1) / gs;
				th = (ph + gs - 1) / gs;
				texels = CrosshairPicture.backdrop(tw, th, false);
				sceneMode = -1;
			}
			Texture old = scene;
			if (old != null) {
				old.release();
			}
			scene = Texture.upload(path, tw, th, texels, false);
			sceneW = tw;
			sceneH = th;
			sceneScale = gs;
			sceneFull = full;
			if (full) {
				background = texels;
			} else {
				background = new int[pw * ph];
				for (int y = 0; y < ph; y++) {
					for (int x = 0; x < pw; x++) {
						background[y * pw + x] = texels[(y / gs) * tw + x / gs];
					}
				}
			}
			drawnFor = Long.MIN_VALUE;
		}

		/** The picture's pixels as runs of one colour along each row. */
		private void runs(CrosshairPicture p) {
			runCount = 0;
			int width = p.width();
			int[] px = p.pixels();
			for (int y = 0; y < p.height(); y++) {
				int row = y * width;
				int x = 0;
				while (x < width) {
					int color = px[row + x];
					if (color == 0) {
						x++;
						continue;
					}
					int end = x + 1;
					while (end < width && px[row + end] == color) {
						end++;
					}
					if ((runCount + 1) * 4 > runs.length) {
						runs = java.util.Arrays.copyOf(runs, runs.length * 2);
					}
					int at = runCount * 4;
					runs[at] = x;
					runs[at + 1] = end;
					runs[at + 2] = y;
					runs[at + 3] = color;
					runCount++;
					x = end;
				}
			}
		}
	}
}
