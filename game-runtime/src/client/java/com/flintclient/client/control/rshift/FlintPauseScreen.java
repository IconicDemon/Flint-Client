package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.rshift.MenuStyle.Label;
import com.flintclient.client.control.rshift.MenuStyle.Type;
import com.flintclient.client.platform.Faces;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.PauseHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.Motion;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Flint's pause screen, shown in place of Minecraft's pause menu (Esc in a world) while the player keeps it (the default; the
 * switch at the top right goes to Minecraft's own, whose Flint switch comes back: {@code PauseHost}). The live world behind it,
 * blurred as the menu blurs it and dimmed, with a faint rise of the theme's accent from the bottom; in the middle Flint's mark and FLINT
 * CLIENT over Back to Game, Flint Settings (the Right Shift menu), STORE (the accent), Options and Save and Quit to Title
 * (Disconnect on a server); at the top right the player and Mod Menu, Library, Social, Server List, Partnered Servers and the switch;
 * at the bottom right Advancements, Statistics, Open to LAN (single player, as Minecraft offers it) and Minecraft Folder.
 *
 * <p>Minecraft's own buttons are pressed on Minecraft's own pause menu, laid out out of sight ({@code PauseHost}): Back to
 * Game, Options, Advancements, Statistics, Open to LAN and Save and Quit behave exactly as Minecraft's (their confirmations, other
 * mods' hooks), and the screens they open come back here. Other mods' pause buttons (Flashback, Replay Mod, ...) are read from
 * it too and shown here as themselves, beside this column where they sat by Minecraft's. Same screen on every Minecraft line.
 * Render thread.
 */
public final class FlintPauseScreen extends KitScreen {
	private final Object vanilla;
	private final MenuMotion motion = new MenuMotion();
	private boolean framed;
	private boolean failed;
	/** Back to the game asked: the menu and its blur fade out together, then the game shows (0: not closing). */
	private long closingSince;
	/** The close fade: long enough that the blur eases away instead of snapping clear (owner 12-21). */
	private static final float CLOSE_SECONDS = 0.16F;
	/** A close can't outlast this (a frame that never came), then the game shows at once. */
	private static final long CLOSE_LIMIT_MILLIS = 400;

	/** Over Minecraft's pause menu {@code vanilla} (laid out out of sight: {@code PauseHost.prepare}), whose buttons it presses. */
	public FlintPauseScreen(Object vanilla) {
		super("Game Menu", 320, 200);
		this.vanilla = vanilla;
	}

	/** Readied out of sight (MenuRehearsal): drawn as it looks once open. */
	void rehearsed() {
		motion.settle();
		framed = true;
	}

	// ---------- the actions ----------

	private void vanillaPress(String key) {
		try {
			if (!PauseHost.press(vanilla, key) && key.equals(PauseHost.BACK)) {
				hostShow(null);
			}
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	/**
	 * Back to the game: the menu fades out and its blur eases away on the same curve, then the game shows (at once with
	 * Flint's Animations off or reduced motion).
	 */
	private void backToGame() {
		if (closingSince != 0) {
			return;
		}
		motion.closeOver(CLOSE_SECONDS);
		if (motion.advance(0) || !framed) {
			com.flintclient.client.platform.Frame.blurShare(1.0F);
			vanillaPress(PauseHost.BACK);
			return;
		}
		closingSince = Math.max(1, System.currentTimeMillis());
	}

	/** The close fade ended (or ran too long): the game shows. */
	private void closeNow() {
		closingSince = 0;
		com.flintclient.client.platform.Frame.blurShare(1.0F);
		if (hostIsShown()) {
			vanillaPress(PauseHost.BACK);
		}
	}

	@Override
	protected boolean acceptsInput() {
		return closingSince == 0 && super.acceptsInput();
	}

	private void open(Object screen) {
		hostShow(screen);
	}

	private void toVanilla() {
		PauseHost.remember(true);
		hostShow(PauseHost.vanillaScreen());
	}

	private void broken(Throwable error) {
		if (!failed) {
			failed = true;
			PauseHost.fail(error);
			try {
				hostShow(PauseHost.vanillaScreen());
			} catch (RuntimeException | LinkageError e) {
				FlintLog.LOGGER.warn("Flint: couldn't show Minecraft's pause menu", e);
			}
		}
	}

	private String vanillaWords(String key, String fallback) {
		try {
			String words = PauseHost.label(vanilla, key);
			if (words == null || words.isBlank()) {
				return fallback;
			}
			// "Options..." reads as a button here without its dots.
			return words.replace("…", "").replaceAll("\\.+$", "").trim();
		} catch (RuntimeException | LinkageError e) {
			return fallback;
		}
	}

	private boolean usable(String key) {
		try {
			return PauseHost.usable(vanilla, key);
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	// ---------- the screen ----------

	@Override
	protected void build(Node root) {
		try {
			root.add(new Page());
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	@Override
	protected void layoutContent(float width, float height) {
		Node root = root();
		for (int i = 0; i < root.childCount(); i++) {
			root.child(i).setBounds(0, 0, width, height);
		}
	}

	/**
	 * The top of a row {@code rowH} tall from {@code rowLeft} to {@code rowRight}, wanted at {@code top}: there when it is clear of
	 * the boss bars ({@code barLeft} to {@code barRight}, down to {@code barBottom}), else {@code gap} under them. Pure.
	 */
	static float clearOf(float top, float rowH, float rowLeft, float rowRight, float barLeft, float barRight, float barBottom,
		float gap) {
		boolean across = rowLeft < barRight && rowRight > barLeft;
		boolean down = top < barBottom;
		return across && down ? barBottom + gap : top;
	}

	@Override
	protected int computeUiScale(int windowW, int windowH) {
		return MenuStyle.apply(windowW, windowH);
	}

	@Override
	protected float tooltipScale() {
		return MenuStyle.tooltipScale();
	}

	@Override
	protected TooltipLook tooltipLook() {
		return MenuStyle.tooltipLook();
	}

	@Override
	protected int minecraftFontScale() {
		return MenuStyle.pixelScale();
	}

	/** As Minecraft's pause menu: single player stops while it is open. */
	@Override
	protected boolean pausesGame() {
		return true;
	}

	@Override
	protected void shown() {
		super.shown();
		if (!framed) {
			motion.open();
		}
		// Essential's own pause menu (Host, Social, Wardrobe, Pictures, Settings), as on Minecraft's pause menu.
		com.flintclient.client.thirdparty.EssentialMenus.attach(this);
	}

	@Override
	protected void resized() {
		super.resized();
		com.flintclient.client.thirdparty.EssentialMenus.relayout(this);
	}

	@Override
	protected void hidden() {
		com.flintclient.client.thirdparty.EssentialMenus.detach(this);
		// Gone (closed, or another screen took its place mid-fade): the blur's strength is the menus' own again.
		closingSince = 0;
		com.flintclient.client.platform.Frame.blurShare(1.0F);
		super.hidden();
	}

	@Override
	protected void initialFocus(boolean keyboard) {
	}

	/** Escape goes back to the game, as on Minecraft's pause menu (after the close fade). */
	@Override
	protected void onEscape() {
		backToGame();
	}

	@Override
	protected void closeRequested() {
		backToGame();
	}

	/** The live world, blurred where the menu blurs, dimmed, the accent rising faintly from the bottom. */
	@Override
	protected void paintBackdrop(Canvas c) {
		try {
			boolean first = !framed;
			framed = true;
			MenuStyle.applyTheme(ControlState.settings().menuTheme());
			boolean gone = motion.advance(first ? 0 : Motion.frameSeconds());
			if (closingSince != 0 && (gone || System.currentTimeMillis() - closingSince > CLOSE_LIMIT_MILLIS)) {
				closeNow();
				return;
			}
			float shown = motion.shown();
			setOpacity(shown);
			// The blur eases in and out with the menu (never full one frame and gone the next).
			com.flintclient.client.platform.Frame.blurShare(shown);
			setContentShift(motion.offset(MenuStyle.r(10), MenuStyle.r(6)));
			if (!hostInWorld()) {
				hostPaintMenuBackdrop(c);
				c.frame().nextLayer();
			}
			if (MenuHost.menuBlurOn()) {
				c.frame().blurBehind();
			}
			float previous = c.opacity();
			c.setOpacity(previous * shown);
			int pw = c.px(hostGuiWidth());
			int ph = c.px(hostGuiHeight());
			c.fill(0, 0, pw, ph, MenuStyle.SCRIM);
			// Every theme shows the world the same (owner round 5: no cream veil in a light theme); FLINT CLIENT reads in light ink.
			// A soft neutral fall from the top; flat otherwise (owner 12-20: no accent wash).
			c.gradient(0, 0, pw, ph / 3, Palette.withAlpha(0xFF000000, 0.25F), 0x00000000);
			// A season: a light snowfall over the world, in a layer of its own under the menu (never over a button or a word).
			com.flintclient.client.season.SeasonScene.paintPauseSeason(c, pw, ph, FlintPauseScreen.this);
			c.setOpacity(previous);
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	@Override
	protected void paint(com.flintclient.client.platform.Frame frame) {
		if (failed) {
			com.flintclient.client.ui.FlintFrame.end();
			return;
		}
		try {
			super.paint(frame);
		} catch (RuntimeException | LinkageError e) {
			com.flintclient.client.ui.FlintFrame.end();
			broken(e);
		}
	}

	/** Everything on the screen, laid out over the whole of it. */
	private final class Page extends Node {
		private static final float BUTTON_W = 330;
		private static final float BUTTON_H = 52;
		private static final float GAP = 12;
		private static final float MARK = 58;
		private static final float EDGE = 36;
		private static final float SQUARE = 48;

		private final Label wordmark = new Label(Type.WORDMARK, "FLINT CLIENT");
		private final Label wordmarkLarge = new Label(Type.ESC_WORDMARK, "FLINT CLIENT");
		/** The column a little larger (owner round 5: about 13 %) where the window has room for it; today's size where it hasn't. */
		static final float GROW = 1.13F;
		private float grow = GROW;

		/** {@code v} design units at this column's size. */
		private float g(float v) {
			return d(v * grow);
		}
		private final List<Big> buttons = new ArrayList<>();
		private final PlayerChip player;
		private final List<IconTile> icons = new ArrayList<>();
		private final List<SmallChip> chips = new ArrayList<>();
		private float chipsWidth = -1;
		/** The chips' height: the design's 34, or twice their words' capitals where Minecraft's whole-pixel font stands taller (a small window). */
		private float chipH = -1;

		Page() {
			boolean server = PauseHost.onServer();
			buttons.add(add(new Big(vanillaWords(PauseHost.BACK, "Back to Game"), Glyph.CHEVRON_LEFT, false, FlintPauseScreen.this::backToGame)));
			buttons.add(add(new Big("Flint Settings", Glyph.SLIDERS, false, () -> MenuHost.openWindow(FlintPauseScreen.this))));
			buttons.add(add(new Big("STORE", Glyph.STORE, true, () -> com.flintclient.client.ui.FlintScreens.openStore(FlintPauseScreen.this))));
			buttons.add(add(new Big(vanillaWords(PauseHost.OPTIONS, "Options"), Glyph.GEAR, false, () -> vanillaPress(PauseHost.OPTIONS))));
			buttons.add(add(new Big(vanillaWords(PauseHost.QUIT, server ? "Disconnect" : "Save and Quit to Title"), server ? Glyph.LEAVE : Glyph.FLOPPY,
				false, () -> vanillaPress(PauseHost.QUIT))));

			player = add(new PlayerChip());
			// Owner round 5: Store and Cosmetics left this row (STORE is the big button); Flint's mod menu and the Library came in.
			// The grid opens Mod Menu's own list of mods when Mod Menu is installed (owner round 6), else Flint's mods page.
			icons.add(add(new IconTile(Glyph.GRID, "Mod Menu", () -> {
				Object mods = null;
				try {
					mods = PauseHost.modMenuScreen(FlintPauseScreen.this);
				} catch (RuntimeException | LinkageError e) {
					FlintLog.LOGGER.warn("Flint: couldn't open Mod Menu's list of mods", e);
				}
				if (mods != null) {
					open(mods);
					return;
				}
				ModMenuScreen.showMods();
				MenuHost.openWindow(FlintPauseScreen.this);
			})));
			if (MenuHost.libraryOffered()) {
				// The Old UI pause opens the Old UI Library (the 1.0.8 look, ClassicLibraryScreen); Esc returns here.
				icons.add(add(new IconTile(Glyph.BOOK_OPEN, "Library", () -> open(new ClassicLibraryScreen(FlintPauseScreen.this)))));
			}
			icons.add(add(new IconTile(Glyph.COMMENTS, "Social", () -> open(FlintFriendsScreen.friends(FlintPauseScreen.this)))));
			icons.add(add(new IconTile(Glyph.SERVER, "Server List", () -> open(PauseHost.serverList(FlintPauseScreen.this)))));
			icons.add(add(new IconTile(Glyph.SERVER, "nav_partners", "Partnered Servers", () -> open(new FlintDiscoverScreen(FlintPauseScreen.this)))));
			icons.add(add(new IconTile(Glyph.TOGGLE_ON, "Original Pause Screen", FlintPauseScreen.this::toVanilla)));

			if (usable(PauseHost.ADVANCEMENTS)) {
				chips.add(add(new SmallChip(vanillaWords(PauseHost.ADVANCEMENTS, "Advancements"), () -> vanillaPress(PauseHost.ADVANCEMENTS))));
			}
			if (usable(PauseHost.STATS)) {
				chips.add(add(new SmallChip(vanillaWords(PauseHost.STATS, "Statistics"), () -> vanillaPress(PauseHost.STATS))));
			}
			// Host with friends: the player's own world opened to friends over the internet (single player only).
			if (!server && hostable()) {
				chips.add(add(new SmallChip("Host with friends", () -> open(new FlintHostScreen(FlintPauseScreen.this))).live(FlintPauseScreen::hostWords)));
			}
			// Switch world / Switch server (1.0.9's picker, kept on the Old UI's pause screen): where there is another to go to.
			String switchWords = worldSwitchWords();
			if (switchWords != null) {
				chips.add(add(new SmallChip(switchWords, () -> com.flintclient.client.platform.WorldSwitch.open(FlintPauseScreen.this))));
			}
			// Newer Minecraft keeps Open to LAN (and the world's rules) behind World Options.
			if (usable(PauseHost.WORLD) && !usable(PauseHost.LAN)) {
				chips.add(add(new SmallChip(vanillaWords(PauseHost.WORLD, "World Options"), () -> vanillaPress(PauseHost.WORLD))));
			}
			if (usable(PauseHost.LAN)) {
				chips.add(add(new SmallChip(vanillaWords(PauseHost.LAN, "Open to LAN"), () -> vanillaPress(PauseHost.LAN))));
			}
			chips.add(add(new SmallChip("Screenshots", () -> MenuHost.openFolder("screenshots"))));
			chips.add(add(new SmallChip("Game Folder", MenuHost::openGameFolder)));

			// Other mods' pause buttons (Flashback, Replay Mod, ...): their real widgets from Minecraft's pause menu laid out out of
			// sight, shown on this screen as themselves (their own look, icon, tooltip and state), where they sat by Minecraft's
			// column; a click presses the real one.
			try {
				for (Object button : PauseHost.modButtons(vanilla)) {
					guests.add(button);
					guestHome.add(com.flintclient.client.compat.McCompat.widgetBox(button));
				}
				vanillaColumn = PauseHost.columnBox(vanilla);
				layer = PauseHost.layer(vanilla);
				if (layer != null) {
					FlintLog.LOGGER.info("Flint: pause screen shows Replay Mod's controls as themselves");
				}
			} catch (RuntimeException | LinkageError e) {
				FlintLog.LOGGER.warn("Flint: couldn't read other mods' pause buttons", e);
				guests.clear();
				guestHome.clear();
			}
			if (!guests.isEmpty()) {
				FlintLog.LOGGER.info("Flint: pause screen shows {} other mods' button(s) as themselves", guests.size());
			}
			FlintPauseScreen.this.hostSetGuests(guests, button -> PauseHost.pressButton(vanilla, button));
		}

		private float columnHeight() {
			return g(MARK) + g(40) + buttons.size() * g(BUTTON_H) + (buttons.size() - 1) * g(GAP);
		}

		/**
		 * The top bar's top: {@code top}, or just under the boss bars Minecraft draws behind the menu when the bar (from
		 * {@code rowLeft} to {@code rowRight}) would cover them.
		 */
		private float belowBossBars(float top, float rowLeft, float rowRight) {
			int bars;
			try {
				bars = com.flintclient.client.platform.HudData.bossBars();
			} catch (RuntimeException | LinkageError e) {
				return top;
			}
			if (bars <= 0) {
				return top;
			}
			com.flintclient.client.control.hud.HudRect area =
				com.flintclient.client.control.hud.VanillaAreas.bossBars(hostScaledWidth(), bars);
			return clearOf(top, d(SQUARE), rowLeft, rowRight, toUiX(area.x()), toUiX(area.right()), toUiY(area.bottom()), d(6));
		}

		/** The buttons' width: the design's, or more when a label needs it (Minecraft's font keeps whole pixels on a small window). */
		private float buttonW = -1;

		@Override
		protected void layout() {
			float cx = x + w / 2;
			// The top bar: the icons from the right edge, then the player (left out when the window is too narrow for it).
			float right = x + w - d(EDGE);
			float iy = belowBossBars(y + d(EDGE), right - icons.size() * (d(SQUARE) + d(10)) - d(PlayerChip.W), right);
			for (int i = icons.size() - 1; i >= 0; i--) {
				icons.get(i).setBounds(right - d(SQUARE), iy, d(SQUARE), d(SQUARE));
				right -= d(SQUARE) + d(10);
			}
			player.setBounds(right - d(PlayerChip.W), iy, d(PlayerChip.W), d(SQUARE));
			player.setVisible(right - d(PlayerChip.W) >= x + d(EDGE));
			float chipsTop = layoutChips();
			// The column: centred on the screen, kept between the top bar and the chips (never over either).
			float bandTop = iy + d(SQUARE) + d(16);
			float bandBottom = chipsTop - d(16);
			// Larger where it fits between the top bar and the chips and across the window (with room for other mods' icons), with
			// a row under it for Replay Mod's controls when they are there; if even today's size has no room for that row, the
			// controls go beside the column instead.
			// With Replay Mod's row under it, the column shrinks a little further on a small window rather than run into the chips.
			float wasGrow = grow;
			float reserve = 0;
			layerBeside = false;
			float[] sizes = layer != null ? new float[] {GROW, 1.0F, 0.92F, 0.85F, 0.78F} : new float[] {GROW, 1.0F};
			for (float size : sizes) {
				grow = size;
				reserve = layer != null ? g(BUTTON_H) + g(GAP) : 0;
				boolean wide = size <= 1.0F || g(BUTTON_W) + 4 * g(BUTTON_H + GAP) <= w;
				if (wide && columnHeight() + reserve <= bandBottom - bandTop) {
					break;
				}
			}
			bandBottom -= reserve;
			if (grow != wasGrow) {
				buttonW = -1;
			}
			for (Big button : buttons) {
				button.large = grow > 1.0F;
			}
			float colH = columnHeight();
			float top = Math.max(bandTop, Math.min(y + (h - colH) / 2, bandBottom - colH));
			float bw = Math.max(g(BUTTON_W), buttonW);
			float by = top + g(MARK) + g(40);
			for (Big button : buttons) {
				button.setBounds(cx - bw / 2, by, bw, g(BUTTON_H));
				by += g(BUTTON_H) + g(GAP);
			}
			placeGuests(cx - bw / 2, cx + bw / 2);
			placeEssentialAnchors();
		}

		/**
		 * Essential lays its pause menu out against Minecraft's Back to Game and Save and Quit buttons (thirdparty/EssentialMenus):
		 * with Essential in the game, invisible stand-ins of those go over this column's first and last button (GUI units), and
		 * Essential's menu is laid out again whenever they move. Without Essential nothing.
		 */
		private void placeEssentialAnchors() {
			if (buttons.isEmpty()) {
				return;
			}
			float k = uiScale() * (float) hostScaledWidth() / Math.max(1, hostWindowWidth());
			Big first = buttons.get(0);
			Big last = buttons.get(buttons.size() - 1);
			float[] boxes = {first.x() * k, first.y() * k, first.width() * k, first.height() * k,
				last.x() * k, last.y() * k, last.width() * k, last.height() * k};
			String[] keys = {com.flintclient.client.thirdparty.EssentialMenus.BACK_TO_GAME, com.flintclient.client.thirdparty.EssentialMenus.LEAVE};
			if (FlintPauseScreen.this.hostSetEssentialAnchors(keys, boxes)) {
				com.flintclient.client.thirdparty.EssentialMenus.relayout(FlintPauseScreen.this);
			}
		}

		private final List<Object> guests = new ArrayList<>();
		/** Each guest's box on Minecraft's pause menu (GUI units: x, y, width, height), and that menu's button column. */
		private final List<int[]> guestHome = new ArrayList<>();
		private int @org.jspecify.annotations.Nullable [] vanillaColumn;
		/** Another mod's own layer over Minecraft's pause menu (Replay Mod's controls), or null. */
		private @org.jspecify.annotations.Nullable Object layer;
		/** No room under the column at this size: the layer goes right of it, level with its last row. */
		private boolean layerBeside;

		/**
		 * Puts the other mods' widgets by this column as they sat by Minecraft's, made to belong: each is scaled so a 20-unit
		 * widget is exactly this column's row height (as it is beside Minecraft's 20-unit buttons), its Minecraft row
		 * (24 units apart) maps to this column's row and it is centred on it, the column's own gap from the column, several in one
		 * row side by side. One right of Minecraft's column goes right of this one, one left goes left; one that sat over it goes
		 * right, in its row. None leaves the screen.
		 */
		private void placeGuests(float left, float right) {
			int[] v = vanillaColumn;
			if (v == null) {
				return;
			}
			float k = uiScale() * (float) hostScaledWidth() / Math.max(1, hostWindowWidth());
			int rows = buttons.size();
			float rowH = g(BUTTON_H) * k;
			float gap = g(GAP) * k;
			float scale = rowH / 20.0F;
			if (layer != null) {
				// Replay Mod's controls, at our row height: the layer is drawn as if the GUI scale made its 20-unit buttons our row's
				// pixels (its layout, drawing and clipping agree that way). It lays them out 4 units under Minecraft's Save and Quit,
				// centred, so that (hidden) button is moved, in those units, to put them a column gap under this column, centred (or,
				// with no room there, right of the column, level with its last row).
				Big last = buttons.get(rows - 1);
				float px = uiScale();
				// Replay Mod's clipping reads the GUI scale as a whole number, so the scale is the whole number nearest our row.
				double layerScale = Math.max(1, Math.round(g(BUTTON_H) * px / 20.0));
				float gapPx = g(GAP) * px;
				float centerPx;
				float topPx;
				if (layerBeside) {
					centerPx = right * px + gapPx + (float) (100 * layerScale);
					topPx = last.y() * px;
				} else {
					centerPx = (left + right) / 2 * px;
					topPx = (last.y() + g(BUTTON_H)) * px + gapPx;
				}
				PauseHost.anchorLayer(vanilla, (int) Math.round(centerPx / layerScale), (int) Math.round(topPx / layerScale - 4),
					(int) Math.ceil(hostWindowWidth() / layerScale), (int) Math.ceil(hostWindowHeight() / layerScale));
				// Window pixels to GUI units at the GUI size the window really has (a fraction at a half-step scale).
				float toGui = (float) hostScaledWidth() / Math.max(1, hostWindowWidth());
				FlintPauseScreen.this.hostLayerAnchor(Math.round(centerPx * toGui), Math.round(topPx * toGui));
				FlintPauseScreen.this.hostSetLayer(layer, layerScale);
			}
			if (guests.isEmpty()) {
				return;
			}
			// Owner round 6 (159-163): exactly one widget per row of this column, in Minecraft's order (top to bottom, then left to
			// right, as they sat on its pause menu), each side on its own: right of Minecraft's column goes right of this one, left
			// goes left. They start at the row the first one sat by (moved up when they wouldn't fit below it); more widgets than
			// rows continue in a second column beside the first, from the top row. A column's widgets line up on their inner edge,
			// and a widget is never taller than a row.
			int guiW = hostGuiWidth();
			StringBuilder where = new StringBuilder();
			List<Integer> rightSide = new ArrayList<>();
			List<Integer> leftSide = new ArrayList<>();
			for (int i = 0; i < guests.size(); i++) {
				int[] home = guestHome.get(i);
				(home[0] + home[2] <= v[0] ? leftSide : rightSide).add(i);
			}
			for (List<Integer> side : List.of(rightSide, leftSide)) {
				if (side.isEmpty()) {
					continue;
				}
				boolean onLeft = side == leftSide;
				side.sort((a, b) -> {
					int[] ha = guestHome.get(a);
					int[] hb = guestHome.get(b);
					int byRow = Integer.compare(ha[1] + ha[3] / 2, hb[1] + hb[3] / 2);
					return byRow != 0 ? byRow : onLeft ? Integer.compare(hb[0], ha[0]) : Integer.compare(ha[0], hb[0]);
				});
				int[] first = guestHome.get(side.get(0));
				int firstRow = Math.clamp(Math.round((first[1] + first[3] / 2.0F - v[1] - 10) / 24.0F), 0, rows - 1);
				int start = side.size() >= rows ? 0 : Math.min(firstRow, rows - side.size());
				float edge = onLeft ? left * k - gap : right * k + gap;
				float columnWidth = 0;
				for (int n = 0; n < side.size(); n++) {
					int i = side.get(n);
					int[] home = guestHome.get(i);
					float s = Math.min(scale, rowH / Math.max(1, home[3]));
					float gw = home[2] * s;
					float gh = home[3] * s;
					int row = n < rows ? start + n : (n - rows) % rows;
					if (n > 0 && n % rows == 0) {
						// The next column, beside the last one.
						edge += onLeft ? -(columnWidth + gap) : columnWidth + gap;
						columnWidth = 0;
					}
					columnWidth = Math.max(columnWidth, gw);
					float tx = onLeft ? edge - gw : edge;
					tx = Math.clamp(tx, 2, Math.max(2, guiW - gw - 2));
					Big b = buttons.get(row);
					float ty = (b.y() + g(BUTTON_H) / 2) * k - gh / 2;
					FlintPauseScreen.this.hostPlaceGuest(i, tx, ty, s);
					where.append(' ').append(Math.round(tx)).append(',').append(Math.round(ty)).append(" row ").append(row).append(" x").append(s);
				}
			}
			if (!where.toString().equals(lastPlaced)) {
				lastPlaced = where.toString();
				FlintLog.LOGGER.info("Flint: other mods' pause buttons at{} (row {} GUI units)", lastPlaced, rowH);
			}
		}

		private String lastPlaced = "";

		/** The chips from the bottom right, right to left, a row higher when one is full; returns the top of the highest row. */
		private float layoutChips() {
			float left = x + d(EDGE);
			float right = x + w - d(EDGE);
			float ch = chipH > 0 ? chipH : d(SmallChip.H);
			float rowY = y + h - d(EDGE) - ch;
			float at = right;
			boolean rowEmpty = true;
			for (int i = chips.size() - 1; i >= 0; i--) {
				SmallChip chip = chips.get(i);
				float cw = Math.min(chip.measured > 0 ? chip.measured : d(130), right - left);
				if (!rowEmpty && at - cw < left) {
					rowY -= ch + d(8);
					at = right;
				}
				chip.setBounds(at - cw, rowY, cw, ch);
				at -= cw + d(10);
				rowEmpty = false;
			}
			return rowY;
		}

		@Override
		protected void paint(Canvas c) {
			// The chips are as wide as their words, the buttons as their longest label needs (measured here, laid out again when
			// the font or the size changes them).
			float total = 0;
			for (SmallChip chip : chips) {
				chip.refresh();
				chip.measured = chip.label.width(c) + d(18) * 2;
				total += chip.measured;
			}
			// Minecraft's font only comes in whole pixels: on a small window its words stood almost as tall as the 34 chip, so
			// the chip grows to keep half a capital of room above and below them (the design's size wherever that is enough).
			float cap = chips.isEmpty() ? 0 : chips.get(0).label.line().capHeightPx(c.unitScale()) / Math.max(0.01F, c.unitScale());
			float wantH = Math.max(d(SmallChip.H), cap * 2.0F);
			float widest = 0;
			for (Big button : buttons) {
				widest = Math.max(widest, button.needed(c));
			}
			if (Math.abs(total - chipsWidth) > 0.01F || Math.abs(widest - buttonW) > 0.01F || Math.abs(wantH - chipH) > 0.01F) {
				chipsWidth = total;
				chipH = wantH;
				buttonW = widest;
				layout();
			}
			// Flint's mark and FLINT CLIENT, centred over the buttons.
			float cy = buttons.get(0).y() - g(40) - g(MARK) / 2;
			int markH = Math.max(1, c.px(g(MARK)));
			Label wordmark = grow > 1.0F ? wordmarkLarge : this.wordmark;
			float markW = com.flintclient.client.render.MaskAtlas.markWidth(markH) / (float) c.scale();
			float wordW = wordmark.width(c);
			float rowW = markW + g(18) + wordW;
			float left = x + (w - rowW) / 2;
			c.mark(c.px(left), c.px(cy) - markH / 2, markH, 1.0F);
			MenuStyle.text(c, wordmark, left + markW + g(18), cy, MenuStyle.theme().look().light() ? 0xFFF7F4EF : MenuStyle.TEXT);
		}
	}

	/** A wide button with an icon before its label: Back to Game, Flint Settings, STORE (primary: the accent), Options, Quit. */
	private static final class Big extends Pressable {
		private final Label normal;
		private final Label larger;
		private final Glyph icon;
		private final boolean primary;
		/** Drawn at the larger column size ({@link Page#GROW}). */
		boolean large;

		Big(String text, Glyph icon, boolean primary, Runnable action) {
			super(action);
			this.normal = new Label(Type.HUB_BUTTON, text);
			this.larger = new Label(Type.ESC_BUTTON, text);
			this.icon = icon;
			this.primary = primary;
			name(primary ? text.charAt(0) + text.substring(1).toLowerCase(Locale.ROOT) : text);
		}

		/** The width its icon and label need with room either side. */
		float needed(Canvas c) {
			float k = large ? Page.GROW : 1.0F;
			return d(18 * k) + d(12 * k) + label().width(c) + d(28 * k) * 2;
		}

		private Label label() {
			return large ? larger : normal;
		}

		@Override
		protected void paint(Canvas c) {
			float rad = MenuStyle.radius();
			// No lift or shadow: under the pointer the button lightens toward white (the hover eases with the kit's motion).
			float top = y;
			if (primary) {
				MenuStyle.button(c, x, top, w, h, true, hover, press);
			} else {
				MenuStyle.block(c, x, top, w, h, rad, hover, 0);
				MenuStyle.pressed(c, x, top, w, h, rad, press);
			}
			int ink = primary ? MenuStyle.ON_ACCENT : MenuStyle.ROW_TEXT;
			float k = large ? Page.GROW : 1.0F;
			Label label = label();
			float iconSize = d(18 * k);
			float total = iconSize + d(12 * k) + label.width(c);
			float left = x + (w - total) / 2;
			icon.draw(c, left + iconSize / 2, top + h / 2, iconSize, primary ? ink : Palette.lerp(ink, MenuStyle.TEXT, hover));
			MenuStyle.text(c, label, left + iconSize + d(12 * k), top + h / 2, ink);
			MenuStyle.focusRing(c, x, top, w, h, rad, focus);
		}
	}

	/** Whether this world can be hosted for friends (the player's own single-player world). */
	private static boolean hostable() {
		try {
			return com.flintclient.client.platform.WorldHost.canHost();
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	/** "Switch world" / "Switch server" (the picker's own words), or null where there is nowhere else to go. */
	private static @Nullable String worldSwitchWords() {
		try {
			return com.flintclient.client.platform.WorldSwitch.label();
		} catch (RuntimeException | LinkageError e) {
			return null;
		}
	}

	/** The Host with friends chip's words: "Hosting" with the number of friends in while the world is hosted. */
	private static String hostWords() {
		com.flintclient.client.host.HostSession s = com.flintclient.client.host.HostSession.get();
		boolean on = (s.phase() == com.flintclient.client.host.HostSession.Phase.LIVE || s.phase() == com.flintclient.client.host.HostSession.Phase.OPENING)
			&& s.forThisWorld();
		if (!on) {
			return "Host with friends";
		}
		int n = s.guests().size();
		return n == 0 ? "Hosting" : "Hosting · " + n + (n == 1 ? " friend" : " friends");
	}

	/** One of the small chips at the bottom right (Advancements, Statistics, Open to LAN, Minecraft Folder). */
	private static final class SmallChip extends Pressable {
		static final float H = 34;
		final Label label;
		float measured;
		private java.util.function.@Nullable Supplier<String> live;

		SmallChip(String text, Runnable action) {
			super(action);
			this.label = new Label(Type.CHIP, text);
			name(text);
		}

		/** Words that follow a state (Host with friends: "Hosting · 2 friends"), read each frame. */
		SmallChip live(java.util.function.Supplier<String> words) {
			this.live = words;
			return this;
		}

		/** Before measuring: the live words, if any. */
		void refresh() {
			if (live != null) {
				try {
					label.set(live.get());
				} catch (RuntimeException | LinkageError e) {
					live = null;
				}
			}
		}

		@Override
		protected void paint(Canvas c) {
			float rad = MenuStyle.radius();
			MenuStyle.block(c, x, y, w, h, rad, hover, 0);
			MenuStyle.pressed(c, x, y, w, h, rad, press);
			int ink = Palette.lerp(MenuStyle.NEUTRAL, MenuStyle.TEXT, Math.max(hover, focus) * 0.8F + 0.25F);
			MenuStyle.centered(c, label, x + w / 2, y + h / 2 + d(0.75F), ink, w - d(12));
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	/** The player the game plays as: their face and name, on a block as tall as the icons beside it. */
	private static final class PlayerChip extends Node {
		static final float W = 220;
		private final Label name = new Label(Type.PILL, "");

		PlayerChip() {
			name("Playing as " + Faces.ownName());
		}

		@Override
		protected void paint(Canvas c) {
			name.set(Faces.ownName().toUpperCase(Locale.ROOT));
			float rad = MenuStyle.radius();
			MenuStyle.block(c, x, y, w, h, rad, 0, 0);
			// Skin pixels stay sharp only at whole multiples of the 8-pixel face.
			int avatar = Math.max(8, Math.round(c.px(d(30)) / 8.0F) * 8);
			int ax = c.px(x + d(10));
			int ay = c.px(y + h / 2) - avatar / 2;
			Faces.own(c.frame(), ax, ay, avatar);
			float textX = (ax + avatar) / (float) c.scale() + d(12);
			TextLine line = name.line();
			c.text(line, c.px(textX), c.baselineFor(line, c.px(y + h / 2)), MenuStyle.TEXT, c.px(x + w - d(12) - textX));
		}
	}

	/** For other code that wants to know whether a screen object is Flint's pause screen. */
	public static boolean is(@Nullable Object screen) {
		return screen instanceof FlintPauseScreen;
	}
}
