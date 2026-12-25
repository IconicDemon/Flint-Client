package com.flintclient.client.control.rshift;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.ToggleKeyLogic;
import com.flintclient.client.control.store.ControlSettings;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.FlintFrame;
import com.flintclient.client.ui.Motion;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;


/**
 * Flint's Right Shift window ({@link ModMenuWindow}), over the game (dimmed, and blurred by Minecraft's menu blur when
 * "Blur Flint menus" is on) or over Flint's artwork on the title screen. It opens from the HUD page's EDIT FLINT MODS (or
 * straight away where there is no world), fades in over 180 ms and out over 120 ms, and closes with Right Shift (a fresh
 * press, never while typing), Escape once no picker or question inside wants it, or the close button. Right Shift and
 * Escape leave Flint's menu altogether (back to the game, or to the title or pause screen it was opened over); Close goes
 * back to where the window was opened from (the HUD page). Each opening starts afresh: the Mod Menu grid, no search, at the
 * top.
 *
 * <p>Changes apply at once and are written a second after the first unsaved one and again on close. An exception while
 * building, drawing or handling input is logged once, the window steps aside and the open path stays off for the
 * session, so a fault costs the menu, not the game. It doesn't pause the game. Render thread.
 */
public final class ModMenuScreen extends KitScreen {
	private static final long SAVE_AFTER_MILLIS = 1000;
	private static final float RISE = 12;
	private static final float DROP = 6;

	/** The engine's screen it was opened from (the HUD page, the title screen...), shown again when it closes. */
	private final @Nullable Object parent;
	private final MenuMotion motion = new MenuMotion();
	private final ToggleKeyLogic toggleKey = new ToggleKeyLogic();
	private @Nullable ModMenuWindow window;
	/** Where the next window opens (null: the Mod Menu grid). */
	private static ModMenuWindow.@Nullable Place nextPlace;
	private static @Nullable String nextModule;
	private boolean closeToGame;
	private boolean started;
	private boolean framed;
	/** The closing fade: a key pressed during it goes on to the game, and it can't outlast {@link MenuClose#TIMEOUT_MILLIS}. */
	private final MenuClose fade = new MenuClose();
	private boolean closed;
	private boolean failed;
	private long dirtySince = -1;

	public ModMenuScreen(@Nullable Object parent) {
		super("Flint", 320, 200);
		this.parent = parent;
		// The player found the menu: the "RShift · Flint menu" hint isn't shown again (not when it is only readied out of sight).
		if (!MenuRehearsal.constructing()) {
			com.flintclient.client.control.store.MenuHint.opened();
		}
	}

	/** Readied out of sight (MenuRehearsal): drawn as it looks once open, nothing played. */
	void rehearsed() {
		motion.settle();
		framed = true;
		started = true;
	}

	/** Makes the next window open on the Mod Menu tab with {@code moduleId}'s mod page open (if a mod holds it). */
	public static void showModule(String moduleId) {
		nextPlace = ModMenuWindow.Place.MODS;
		nextModule = moduleId;
		FlintMenu.nextModule(moduleId);
	}

	/** Makes the next window open on the waypoint list. */
	public static void showWaypoints() {
		nextPlace = ModMenuWindow.Place.WAYPOINTS;
		nextModule = null;
		FlintMenu.nextSettings("waypoints");
	}

	/** Makes the next window open on the Mod Menu tab's grid. */
	public static void showMods() {
		nextPlace = ModMenuWindow.Place.MODS;
		nextModule = null;
		FlintMenu.nextMods();
	}

	// ---------- the open key's name ----------

	private static @Nullable Object keyNameFor;
	private static String keyName = "Right Shift";
	private static String keyNameUpper = "RIGHT SHIFT";

	/** The open key's name ("Right Shift"); made again only when the key changes, so per-frame hints allocate nothing. */
	public static String openKeyName() {
		refreshKeyName();
		return keyName;
	}

	public static String openKeyNameUpper() {
		refreshKeyName();
		return keyNameUpper;
	}

	private static void refreshKeyName() {
		Object bound = MenuHost.openKeyBinding();
		if (bound == keyNameFor) {
			return;
		}
		keyNameFor = bound;
		keyName = bound == null ? "Right Shift" : MenuHost.openKeyName();
		keyNameUpper = keyName.toUpperCase(java.util.Locale.ROOT);
	}

	private static ControlSettings settings() {
		return ControlState.settings();
	}

	// ---------- lifecycle ----------

	@Override
	protected void shown() {
		super.shown();
		try {
			com.flintclient.client.platform.MinecraftOptions.menuOpened();
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
		if (started) {
			return;
		}
		started = true;
		try {
			toggleKey.opened(MenuHost.openKeyHeld());
			motion.open();
			com.flintclient.client.control.sound.MenuSounds.play(com.flintclient.client.control.sound.MenuSounds.openCue(MenuParent.menu(parent)));
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	/**
	 * Gets the first opening ready while the player is elsewhere, all on a worker: the catalog read, every card's picture
	 * read and trimmed, and the menu's own classes loaded. Called once, after the game has loaded; nothing here waits on it
	 * (an opening before it finishes does what it hasn't yet, as without it).
	 */
	public static void warmUp() {
		MenuRehearsal.pauseClassesQueued();
		// The 1.0.9 kit's icon atlas: decoded ahead and uploaded here at the title screen, never in a kit screen's first frame.
		try {
			com.flintclient.client.ui.kit.ds.DsIcons.warmUp();
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.debug("Flint: couldn't ready the kit's icons ahead", e);
		}
		com.flintclient.client.platform.Services.warmUp(() -> {
			try {
				java.util.List<String> keys = new java.util.ArrayList<>();
				for (Catalog.Mod mod : Catalog.get().mods()) {
					keys.add(mod.key());
				}
				com.flintclient.client.render.ModIcons.preload(keys);
				long began = System.nanoTime();
				// The packages, then the few classes elsewhere the first opening still loaded on the render thread (about 6 ms each
				// there: the HUD page's key logic and game state, the open sound and its gate, the key names, the icon font).
				int classes = com.flintclient.client.ClassWarmer.load(ModMenuScreen.class, java.util.List.of("com/flintclient/client/control/rshift/",
					"com/flintclient/client/ui/kit/", "com/flintclient/client/render/", "com/flintclient/client/control/hud/",
					"com/flintclient/client/control/editor/", "com/flintclient/client/control/sound/",
					"com/flintclient/client/control/GameState", "com/flintclient/client/control/model/ToggleKeyLogic",
					"com/flintclient/client/control/platform/UiSound", "com/flintclient/client/platform/KeyInput",
					"com/flintclient/client/platform/GlyphRaster"));
				FlintLog.LOGGER.info("Flint: Right Shift menu readied ahead ({} classes loaded in {} ms on the warm-up thread)", classes,
					(System.nanoTime() - began) / 1_000_000);
				// The pause screen's too (MenuRehearsal readies it in a world): here, never beside a world's first seconds.
				MenuRehearsal.loadPauseClasses();
			} catch (RuntimeException | LinkageError e) {
				FlintLog.LOGGER.warn("Flint: couldn't ready the Right Shift menu ahead; it loads when first opened", e);
			}
		});
	}

	/**
	 * The faces the window will draw its text in for a {@code pxW × pxH} window, for the font warm-up to make ahead on workers
	 * (FontPreload): each is a font set of its own, built at the first opening otherwise (26.3: that frame took 147 ms to draw
	 * on the title screen, R13).
	 */
	public static java.util.List<com.flintclient.client.render.FontFace> menuFonts(int pxW, int pxH) {
		return MenuStyle.facesFor(pxW, pxH);
	}

	@Override
	protected void build(Node root) {
		try {
			// Out of sight it opens where the menu opens by default, and leaves where the next real opening goes alone.
			ModMenuWindow.Place place = rehearsing() ? null : nextPlace;
			String module = rehearsing() ? null : nextModule;
			if (!rehearsing()) {
				nextPlace = null;
				nextModule = null;
			}
			ModMenuWindow shown = root.add(new ModMenuWindow(this));
			window = shown;
			if (module != null) {
				shown.openModule(module);
			} else if (place != null) {
				shown.show(place, 0);
			}
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	/** The UI Scaling the menu is laid out at ({@link #rescaleIfChanged}). */
	private float zoom = Float.NaN;

	@Override
	protected int computeUiScale(int windowW, int windowH) {
		return MenuStyle.apply(windowW, windowH);
	}

	@Override
	protected float tooltipScale() {
		return MenuStyle.tooltipScale();
	}

	/** Dawn's tooltip: a #2C3033 panel with 8 corners, no edge, the title in white over grey lines. */
	@Override
	protected TooltipLook tooltipLook() {
		return MenuStyle.tooltipLook();
	}

	/** One scale for every word on the screen, from the window (see {@link MenuStyle#pixelScale}). */
	@Override
	protected int minecraftFontScale() {
		return MenuStyle.pixelScale();
	}

	@Override
	protected void layoutContent(float width, float height) {
		if (window != null) {
			window.setBounds(0, 0, width, height);
		}
	}

	/** Nothing is focused at first, so Right Shift closes again straight away. */
	@Override
	protected void initialFocus(boolean keyboard) {
	}

	/** Typing a letter or digit on the Mods grid with nothing focused starts the search there (Right Shift still closes). */
	@Override
	protected boolean typedUnfocused(int codepoint) {
		return !failed && window != null && !fade.closing() && window.typeToSearch(codepoint);
	}

	@Override
	protected void hidden() {
		super.hidden();
		// A clip asked for in the frame that closed it never reaches the next screen's blur.
		Frame.clipBlurOff();
		save();
		try {
			// Minecraft's video options changed on the Graphics tab: textures reloaded if needed, options.txt written.
			com.flintclient.client.platform.MinecraftOptions.menuClosed();
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint couldn't apply Minecraft's video options", e);
		}
	}

	@Override
	protected void update() {
		if (failed || fade.overdue(Clock.millis())) {
			finishClose();
		}
		rescaleIfChanged();
		saveSoon();
	}

	/** General › Menu size resizes the open menu at once (once no control is held, so nothing moves under a press). */
	private void rescaleIfChanged() {
		float now = MenuStyle.menuZoom();
		if (Float.isNaN(zoom)) {
			zoom = now;
		} else if (now != zoom && captured() == null) {
			zoom = now;
			refreshScale();
		}
	}

	/** Writes changes a second after the first unsaved one, so a dragged slider is written about once a second, never per frame. */
	private void saveSoon() {
		boolean dirty;
		try {
			dirty = ControlState.layouts().dirty() || ControlState.settings().dirty();
		} catch (RuntimeException | LinkageError e) {
			broken(e);
			return;
		}
		if (!dirty) {
			dirtySince = -1;
			return;
		}
		long now = Clock.millis();
		if (dirtySince < 0) {
			dirtySince = now;
		} else if (now - dirtySince >= SAVE_AFTER_MILLIS) {
			dirtySince = -1;
			save();
		}
	}

	/** Opens another of Flint's windows over this one (Recap's library), saving first; Back there comes back here. */
	void openOver(Object window) {
		save();
		hostShow(window);
	}

	private static void save() {
		try {
			ControlState.saveAll();
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint couldn't save the module settings", e);
		}
	}

	// ---------- opening and closing ----------

	@Override
	protected void closeRequested() {
		if (fade.closing()) {
			return;
		}
		fade.begin(Clock.millis());
		motion.close();
		try {
			// Back to the HUD page (the window's Close) is moving within the menu: a click, not the close sound.
			closeCue = com.flintclient.client.control.sound.MenuSounds.closeCue(MenuParent.menu(leavesTo()));
			com.flintclient.client.control.sound.MenuSounds.play(closeCue);
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	/** The sound the closing fade began with: a fresh press of the menu key that turns it round answers it. */
	private com.flintclient.client.control.sound.MenuSound closeCue = com.flintclient.client.control.sound.MenuSound.CLOSE;

	private void reopen() {
		fade.end();
		closeToGame = false;
		closed = false;
		motion.open();
		// The close sound already played: the menu coming back says so too, or it would stand open after a close sound.
		com.flintclient.client.control.sound.MenuSounds.play(com.flintclient.client.control.sound.MenuSounds.reopenCue(closeCue));
	}

	/** Where closing goes: Right Shift leaves Flint altogether; Escape and Close go back to where the window was opened from. */
	private @Nullable Object leavesTo() {
		return closeToGame && parent instanceof MenuParent page ? page.returnTo() : parent;
	}

	private void finishClose() {
		fade.end();
		closed = false;
		if (hostIsShown()) {
			hostShow(leavesTo());
		}
	}

	private void broken(Throwable error) {
		if (!failed) {
			failed = true;
			MenuHost.screenFailed(error);
		}
	}

	/** Actions that threw so far (one click or key; the menu goes on). */
	private int actionFailures;

	/**
	 * A click, key, wheel or drag threw: that action didn't happen, and the menu goes on (only building or drawing it turns it
	 * off, since a screen that can't draw fails every frame). Reported in full once, then counted.
	 */
	private void actionFailed(Throwable error) {
		actionFailures++;
		if (actionFailures == 1) {
			FlintLog.LOGGER.warn("Flint: a Right Shift menu action failed; the menu stays open", error);
		} else {
			FlintLog.LOGGER.warn("Flint: a Right Shift menu action failed ({} so far): {}", actionFailures, String.valueOf(error));
		}
	}

	@Override
	protected boolean acceptsInput() {
		return !failed && motion.opening();
	}

	// ---------- drawing ----------

	@Override
	protected void paintBackground(Frame frame) {
		try {
			super.paintBackground(frame);
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	/**
	 * This frame: the window is over a live game ({@link MenuHost#livePreview}: the game and the HUD stay sharp and visible around
	 * it, the HUD mods live with sample values where they have nothing to show), and the menu blur is kept to the window.
	 */
	private boolean live;
	private boolean frosted;

	boolean live() {
		return live;
	}

	boolean frosted() {
		return frosted;
	}

	/** This frame the window is glass (Theme › Appearance › Glass, over a live game or the blurred title artwork). */
	private boolean glassy;

	boolean glassy() {
		return glassy;
	}

	/**
	 * The game (or Flint's artwork on the title screen) behind the window: blurred when that's on, and dimmed with the fade. Over
	 * a live game ({@link #live}) neither: only the window is frosted, so the HUD mods being switched on show where they really are.
	 */
	@Override
	protected void paintBackdrop(Canvas c) {
		try {
			boolean first = !framed;
			framed = true;
			// Theme › Appearance › Glass: the menu's colours made as glass (they blend in and out as a change of theme does).
			boolean glassOn = settings().gameBool(com.flintclient.client.control.model.GameOptions.MENU_GLASS);
			MenuStyle.applyTheme(settings().menuTheme(), glassOn);
			if (motion.advance(first ? 0 : Motion.frameSeconds())) {
				closed = true;
			}
			float shown = motion.shown();
			setOpacity(shown);
			setContentShift(motion.offset(MenuStyle.r(RISE), MenuStyle.r(DROP)));
			setContentZoom(motion.zoom(1F, 0.985F));
			live = hostInWorld() && MenuHost.livePreview();
			frosted = false;
			glassy = false;
			if ((live || glassOn) && !com.flintclient.client.platform.Frame.silent()) {
				// General › Menu blur strength: Minecraft's menu blur reads it while the menu shows (0: no blur); glass asks for
				// a stronger one, so nothing behind it keeps its detail.
				int blur = settings().game(com.flintclient.client.control.model.GameOptions.MENU_BLUR);
				ControlState.menuBlurFor(glassOn ? MenuStyle.glassBlurFor(blur) : blur);
			}
			if (!hostInWorld()) {
				hostPaintMenuBackdrop(c);
				c.frame().nextLayer();
			}
			boolean blurred = false;
			if (settings().transitionBlur() && MenuHost.menuBlurOn()) {
				// False when something else blurred this frame already, or another screen draws this one under its own blur.
				// Owner round 6 (171): the blur covers the whole screen evenly behind the menu, never a frosted window over a sharp
				// game (half blurred, half sharp); with the blur off nothing is blurred.
				blurred = c.frame().blurBehind();
				frosted = blurred && live;
			}
			// Glass: over a live game (blurred or not), or over the title screen's artwork when that was blurred.
			glassy = glassOn && (live || blurred);
			// The 0-100 % track is the share of the most Flint allows (D70): what shows through is half of it at most.
			int transparency = settings().game(com.flintclient.client.control.model.GameOptions.MENU_TRANSPARENCY)
				* com.flintclient.client.control.model.GameOptions.MENU_SEE_THROUGH_MAX / 100;
			if (glassy) {
				MenuStyle.useSeeThrough(MenuStyle.glassAlpha(transparency, blurred, settings().menuTheme().look()), true);
			} else {
				// General › Menu transparency: the panels, cards and top row see-through over a live game (solid elsewhere).
				MenuStyle.useSeeThrough(live ? MenuStyle.seeThroughFor(transparency, frosted) : 1, live);
			}
			if (glassy && !live) {
				// Over the blurred title artwork the glass itself gives the cover: only the wallpaper's own touch of shade.
				float previous = c.opacity();
				c.setOpacity(previous * shown);
				c.fill(0, 0, c.px(hostGuiWidth()), c.px(hostGuiHeight()), MenuStyle.SCRIM_OVER_WALLPAPER);
				c.setOpacity(previous);
			} else if (!live) {
				float previous = c.opacity();
				c.setOpacity(previous * shown);
				c.fill(0, 0, c.px(hostGuiWidth()), c.px(hostGuiHeight()), MenuStyle.scrim(hostInWorld()));
				c.setOpacity(previous);
			}
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	@Override
	protected void paint(Frame frame) {
		if (closed || failed) {
			FlintFrame.end();
			finishClose();
			return;
		}
		try {
			super.paint(frame);
		} catch (RuntimeException | LinkageError e) {
			FlintFrame.end();
			broken(e);
		} finally {
			MenuStyle.endSeeThrough();
		}
	}

	// ---------- input ----------

	@Override
	protected boolean keyDown(KeyInput event) {
		if (failed || window == null) {
			return true;
		}
		try {
			if (fade.closing()) {
				// Fading out: a fresh press of the menu key turns it round; any other key closes it now and is the game's (Esc
				// opens the pause menu, E the inventory), as if the menu had already gone. The menu key is matched held or not.
				switch (MenuClose.press(MenuHost.isOpenKeyRelease(event), toggleKey.keyPressed(MenuHost.isOpenKey(event), false, false))) {
					case REOPEN -> reopen();
					case LEAVE_NOW -> {
						finishClose();
						return hostIsShown();
					}
					case IGNORE -> {
					}
				}
				return true;
			}
			if (!acceptsInput()) {
				return true;
			}
			// While typing (search, a name, a value), Right Shift is just a shift key.
			if (toggleKey.keyPressed(MenuHost.isOpenKey(event), typing() || hasModal(), capturingKeys())) {
				closeToGame = true;
				closeRequested();
				return true;
			}
			return super.keyDown(event);
		} catch (RuntimeException | LinkageError e) {
			actionFailed(e);
			return true;
		}
	}

	@Override
	protected boolean keyUp(KeyInput event) {
		if (MenuHost.isOpenKeyRelease(event)) {
			toggleKey.keyReleased(true);
		}
		return super.keyUp(event);
	}

	@Override
	protected boolean pointerDown(double x, double y, int button) {
		try {
			// The open key bound to a mouse button (not the left one, which works the window) closes it too.
			if (button != Kit.LEFT_BUTTON && toggleKey.keyPressed(MenuHost.isOpenButton(x, y, button), typing() || hasModal(), capturingKeys())) {
				if (fade.closing()) {
					reopen();
				} else if (acceptsInput()) {
					closeToGame = true;
					closeRequested();
				}
				return true;
			}
			return super.pointerDown(x, y, button);
		} catch (RuntimeException | LinkageError e) {
			actionFailed(e);
			return true;
		}
	}

	@Override
	protected boolean pointerUp(double x, double y, int button) {
		if (MenuHost.isOpenButtonRelease(x, y, button)) {
			toggleKey.keyReleased(true);
		}
		try {
			return super.pointerUp(x, y, button);
		} catch (RuntimeException | LinkageError e) {
			actionFailed(e);
			return true;
		}
	}

	@Override
	protected boolean wheel(double x, double y, double amount) {
		try {
			return super.wheel(x, y, amount);
		} catch (RuntimeException | LinkageError e) {
			actionFailed(e);
			return true;
		}
	}

	@Override
	protected boolean pointerDragged(double x, double y, int button) {
		try {
			return super.pointerDragged(x, y, button);
		} catch (RuntimeException | LinkageError e) {
			actionFailed(e);
			return true;
		}
	}

	/**
	 * Escape: an open picker or a question inside the window first (one press each); then Flint's menu closes, as Right Shift
	 * closes it. A mod's page, a settings tab or search text don't hold it back: the next opening starts afresh anyway.
	 */
	@Override
	protected void onEscape() {
		if (window != null && window.escape()) {
			return;
		}
		if (hostClosesOnEscape()) {
			// Opened from the Old Right Shift menu's HUD page, Escape goes back to it (as Close does, and as Escape does in every
			// screen its buttons open); elsewhere it leaves Flint's menu altogether.
			closeToGame = !(parent instanceof ClassicHudScreen);
			closeRequested();
		}
	}
}
