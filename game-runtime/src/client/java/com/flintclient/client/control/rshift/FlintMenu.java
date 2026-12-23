package com.flintclient.client.control.rshift;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.ToggleKeyLogic;
import com.flintclient.client.control.store.ControlSettings;
import com.flintclient.client.platform.Faces;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.FlintScreens;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsAvatar;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsInk;
import com.flintclient.client.ui.kit.ds.DsLabel;
import com.flintclient.client.ui.kit.ds.DsPages;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsSound;
import com.flintclient.client.ui.kit.ds.DsTopBar;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Flint's Right Shift menu, 1.0.9 (direction A): full-screen pages under the one shared top bar ({@link DsTopBar}: Home, Mods,
 * HUD Editor, Settings, Cosmetics, Store, Social), over the game (the one menu blur where it's on, and the theme's dim) or over
 * Flint's artwork on the title screen. Home and the mod grid are built once and kept; a mod's page is made when it opens; the
 * settings pages are kept by key. HUD Editor, Cosmetics, Store and Social are their own screens: their tab opens them over this
 * one, and they come back here.
 *
 * <p>Right Shift (a fresh press, never while typing) and Escape (once no inner layer wants it) close it, back to the game or the
 * screen it was opened over. The kit does the motion (open: fade + rise, top bar drop; close: 120 ms fade; page changes through
 * {@link DsPages}) and the controls are silent; the open/close and page cues come from {@link DsSound}. Changes are saved a
 * second after the first unsaved one and on close. A fault while building or drawing closes it and turns the open path off for
 * the session (as the window before it did). Render thread.
 */
public final class FlintMenu extends DsScreen {
	/** The top bar's tabs, the same as every full-screen Flint activity's. */
	enum Tab {
		HOME, MODS, HUD, SETTINGS, COSMETICS, STORE, SOCIAL
	}

	static final String[] TABS = {"Home", "Mods", "HUD editor", "Settings", "Cosmetics", "Store", "Social"};
	static final DsIcon[] TAB_ICONS = {DsIcon.HOME, DsIcon.LAYOUT_GRID, DsIcon.ARROWS_MOVE, DsIcon.SETTINGS, DsIcon.SHIRT,
		DsIcon.BUILDING_STORE, DsIcon.USERS};
	private static final long SAVE_AFTER_MILLIS = 1000;

	/** Where the next opening goes (set by {@link ModMenuScreen#showModule} and friends): a mod's page, Settings or the grid. */
	private static @Nullable Tab nextTab;
	private static @Nullable String nextModule;
	private static @Nullable String nextSettings;

	private final @Nullable Object parent;
	private final Catalog catalog = Catalog.get();
	private final ToggleKeyLogic toggleKey = new ToggleKeyLogic();
	private final DsPages pages = new DsPages();
	private final Map<String, SettingsView> settingsViews = new HashMap<>();
	private @Nullable DsTopBar bar;
	private @Nullable HomeView home;
	private @Nullable ModGridView grid;
	private @Nullable MenuView view;
	private boolean started;
	private boolean failed;
	private boolean closeToGame;
	private long dirtySince = -1;
	private int actionFailures;

	public FlintMenu(@Nullable Object parent) {
		super("Flint", 640, 360);
		this.parent = parent;
		if (!MenuRehearsal.constructing()) {
			com.flintclient.client.control.store.MenuHint.opened();
		}
	}

	/** Makes the next opening show {@code moduleId}'s page (the card holding it, scrolled to it). */
	static void nextModule(String moduleId) {
		nextTab = Tab.MODS;
		nextModule = moduleId;
		nextSettings = null;
	}

	/** Makes the next opening show the grid. */
	static void nextMods() {
		nextTab = Tab.MODS;
		nextModule = null;
		nextSettings = null;
	}

	/** Makes the next opening show Settings at {@code pageKey} (null: General). */
	static void nextSettings(@Nullable String pageKey) {
		nextTab = Tab.SETTINGS;
		nextModule = null;
		nextSettings = pageKey;
	}

	Catalog catalog() {
		return catalog;
	}

	// ---------- building ----------

	@Override
	protected void build(Node root) {
		try {
			Tab tab = rehearsing() ? null : nextTab;
			String module = rehearsing() ? null : nextModule;
			String settingsKey = rehearsing() ? null : nextSettings;
			if (!rehearsing()) {
				nextTab = null;
				nextModule = null;
				nextSettings = null;
			}
			root.add(pages);
			// Text-only tabs (no outline icons), the active one marked.
			// One close control at the far right: an X with a 32 px hit area, no Esc keycap (Esc still closes). The real Flint mark
			// stays at every width (the bar hides only the wordmark when narrow).
			DsTopBar top = new DsTopBar(TABS, null, 0, this::tabPicked);
			top.addRight(new MeritChip());
			top.addRight(new Account());
			top.addRight(new com.flintclient.client.ui.kit.ds.DsIconButton(com.flintclient.client.ui.kit.ds.DsIcon.X, "Close", this::closeFromButton)
				.kind(com.flintclient.client.ui.kit.ds.DsButton.Kind.GHOST).size(com.flintclient.client.ui.kit.ds.DsButton.Size.SM));
			bar = root.add(top);
			if (tab == Tab.MODS && module != null) {
				openModule(module);
			} else if (tab == Tab.MODS) {
				showMods();
			} else if (tab == Tab.SETTINGS) {
				showSettings(settingsKey);
			} else {
				showHome();
			}
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	@Override
	protected void layoutContent(float width, float height) {
		DsTopBar top = bar;
		float barH = top != null ? DsTopBar.HEIGHT : 0;
		if (top != null) {
			top.setBounds(0, 0, width, barH);
		}
		pages.setBounds(0, barH, width, Math.max(0, height - barH));
	}

	// ---------- navigation ----------

	private void show(MenuView next) {
		MenuView was = view;
		boolean first = was == null;
		view = next;
		pages.show(next, !first, first ? 0 : direction(was, next));
		next.shown();
		DsTopBar top = bar;
		if (top != null) {
			top.tabs().setSelected(next.tab().ordinal());
		}
	}

	/**
	 * Where {@code next} lies from {@code was}, for the page change's slide: +1 a tab to the right or deeper in (the grid to a
	 * mod's page), -1 a tab to the left or back out (a mod's page to the grid), 0 a page of the same tab (it rises).
	 */
	static int direction(MenuView was, MenuView next) {
		int byTab = Integer.compare(next.tab().ordinal(), was.tab().ordinal());
		if (byTab != 0) {
			return byTab;
		}
		boolean wasPage = was instanceof ModPageView;
		boolean nextPage = next instanceof ModPageView;
		return wasPage == nextPage ? 0 : nextPage ? 1 : -1;
	}

	/** The next screen (the tab {@code to}'s own) takes over as a tab switch from the page shown now (KitScreen.handoff). */
	private void handoffTo(Tab to) {
		MenuView now = view;
		handoff(now == null ? 0 : Integer.compare(to.ordinal(), now.tab().ordinal()));
	}

	/** The tab bar was pressed: a page here, or another of Flint's screens over this one. */
	private void tabPicked(int index) {
		Tab[] all = Tab.values();
		if (index < 0 || index >= all.length) {
			return;
		}
		Tab picked = all[index];
		MenuView now = view;
		if (now != null && now.tab() == picked && picked != Tab.MODS) {
			return;
		}
		switch (picked) {
			case HOME -> showHome();
			case MODS -> showMods();
			case SETTINGS -> showSettings(null);
			case HUD -> openHudEditor();
			case COSMETICS -> openCosmetics();
			case STORE -> openStore();
			case SOCIAL -> openSocial();
		}
		// Another screen opened over this one: the bar keeps showing where this menu is.
		MenuView shown = view;
		DsTopBar top = bar;
		if (top != null && shown != null) {
			top.tabs().setSelected(shown.tab().ordinal());
		}
	}

	void showHome() {
		HomeView h = home;
		if (h == null) {
			h = new HomeView(this);
			home = h;
		}
		show(h);
	}

	/** The mods page, once it was shown (QA tours: MenuQa.filter). */
	@Nullable ModGridView gridView() {
		return grid;
	}

	/** The view shown now (QA). */
	@Nullable MenuView currentView() {
		return view;
	}

	/** The mods page, made on first use (Home's pinned tiles share it: their switches recount its header). */
	ModGridView grid() {
		ModGridView g = grid;
		if (g == null) {
			g = new ModGridView(this);
			grid = g;
		}
		return g;
	}

	void showMods() {
		show(grid());
	}

	void openMod(Catalog.Mod mod) {
		show(new ModPageView(this, mod));
	}

	/** The card {@code modKey} ("viewmodel"), or the card holding module {@code modKey}; the grid when this line has neither. */
	void openMod(String modKey) {
		Catalog.Mod mod = catalog.card(modKey);
		if (mod == null) {
			mod = catalog.cardFor(modKey);
		}
		if (mod == null) {
			mod = catalog.modFor(modKey);
		}
		if (mod != null) {
			openMod(mod);
		} else {
			showMods();
		}
	}

	/** {@code moduleId}'s page: the card that holds it, scrolled to its section. */
	void openModule(String moduleId) {
		Catalog.Mod card = catalog.cardFor(moduleId);
		if (card == null) {
			showMods();
			return;
		}
		ModPageView.focusOnOpen(moduleId);
		openMod(card);
	}

	void showSettings(@Nullable String pageKey) {
		String key = pageKey == null ? "" : pageKey;
		SettingsView s = settingsViews.get(key);
		if (s == null) {
			s = new SettingsView(this, pageKey);
			settingsViews.put(key, s);
		}
		show(s);
	}

	void openHudEditor() {
		if (!com.flintclient.client.control.editor.HudEditor.available() || !hostInWorld()) {
			toasts().show(DsIcon.INFO_CIRCLE, "The HUD editor opens in a world");
			return;
		}
		save();
		handoffTo(Tab.HUD);
		hostShow(new HudPageScreen(this));
	}

	void openCosmetics() {
		save();
		handoffTo(Tab.COSMETICS);
		FlintScreens.openCosmetics(this);
	}

	void openStore() {
		save();
		handoffTo(Tab.STORE);
		FlintScreens.openStore(this);
	}

	void openSocial() {
		save();
		handoffTo(Tab.SOCIAL);
		MenuHost.show(FlintFriendsScreen.friends(this));
	}

	/** Another of Flint's windows over this one (Recap's library, a picker screen); Back there comes back here. */
	void openOver(Object window) {
		save();
		hostShow(window);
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
		if (!started) {
			started = true;
			toggleKey.opened(MenuHost.openKeyHeld());
			if (!rehearsing()) {
				DsSound.open();
			}
		}
		MenuView v = view;
		if (v != null) {
			v.shown();
		}
	}

	/** Readied out of sight (MenuRehearsal): nothing played. */
	void rehearsed() {
		started = true;
	}

	@Override
	protected void hidden() {
		super.hidden();
		Frame.clipBlurOff();
		Frame.blurShare(1.0F);
		save();
		try {
			com.flintclient.client.platform.MinecraftOptions.menuClosed();
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint couldn't apply Minecraft's video options", e);
		}
	}

	@Override
	protected void update() {
		if (failed) {
			finishClose();
			return;
		}
		menuSizeIfChanged();
		saveSoon();
	}

	/** General › Menu size the menu is laid out at (NaN before the first tick). */
	private float menuSize = Float.NaN;

	/**
	 * Owner 12-21 ("menu size … weren't working at all"): this menu sized by the window alone and never read General › Menu
	 * size. Its scale is now the window's times the size (Medium as before), and a change resizes the open menu at the next tick.
	 */
	@Override
	protected float computeUnitScale(int windowW, int windowH) {
		return MenuStyle.sizedScale(super.computeUnitScale(windowW, windowH), MenuStyle.menuZoom(), windowW, windowH);
	}

	/**
	 * The fonts the menu's text is measured in when it opens in a window {@code windowW}×{@code windowH} pixels (the kit's type
	 * ramp at the scale {@link #computeUnitScale} gives there: a half step at most window heights, the faces at their size in
	 * pixels), for preparing them ahead of its first opening. Render thread.
	 */
	public static java.util.List<com.flintclient.client.platform.FontRef> fontsAhead(int windowW, int windowH) {
		// As computeUnitScale, for this screen's minimum layout (640 by 360 units, its constructor's).
		float base = com.flintclient.client.ui.kit.UiScale.flint(Kit.prefs().uiScaleDelta(), windowW, windowH, 640, 360, Frame.backingScale());
		return MenuRehearsal.kitFonts(Math.max(1.0F, MenuStyle.sizedScale(base, MenuStyle.menuZoom(), windowW, windowH)));
	}

	private void menuSizeIfChanged() {
		float now = MenuStyle.menuZoom();
		if (Float.isNaN(menuSize)) {
			menuSize = now;
		} else if (now != menuSize && captured() == null) {
			menuSize = now;
			refreshScale();
		}
	}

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
		long now = com.flintclient.client.platform.Clock.millis();
		if (dirtySince < 0) {
			dirtySince = now;
		} else if (now - dirtySince >= SAVE_AFTER_MILLIS) {
			dirtySince = -1;
			save();
		}
	}

	private static void save() {
		try {
			ControlState.saveAll();
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint couldn't save the module settings", e);
		}
	}

	private void broken(Throwable error) {
		if (!failed) {
			failed = true;
			MenuHost.screenFailed(error);
		}
	}

	private void actionFailed(Throwable error) {
		actionFailures++;
		if (actionFailures == 1) {
			FlintLog.LOGGER.warn("Flint: a Right Shift menu action failed; the menu stays open", error);
		} else {
			FlintLog.LOGGER.warn("Flint: a Right Shift menu action failed ({} so far): {}", actionFailures, String.valueOf(error));
		}
	}

	// ---------- closing ----------

	private void closeFromButton() {
		closeToGame = false;
		closeRequested();
	}

	@Override
	protected void closeRequested() {
		DsSound.close();
		super.closeRequested();
	}

	/** Where closing goes: Right Shift and Esc leave Flint (the game, or the title/pause screen it was opened over). */
	@Override
	protected void finishClose() {
		Object to = closeToGame && parent instanceof MenuParent page ? page.returnTo() : parent;
		if (to != null && hostIsShown()) {
			hostShow(to);
			return;
		}
		super.finishClose();
	}

	@Override
	protected void onEscape() {
		MenuView v = view;
		try {
			if (v != null && v.back()) {
				return;
			}
		} catch (RuntimeException | LinkageError e) {
			actionFailed(e);
		}
		if (hostClosesOnEscape()) {
			closeToGame = true;
			closeRequested();
		}
	}

	// ---------- drawing ----------

	/**
	 * The game behind, then the theme's dim. With Glass on the game is blurred (Menu blur strength, at least
	 * {@link com.flintclient.client.ui.kit.ds.DsGlass#MIN_BLUR}) so the see-through panels show the blurred world; with it off,
	 * solid panels over the dimmed game and no blur of Flint's own (only what Minecraft's own blur setting gives): the two read
	 * apart at a glance (owner bar, r5).
	 */
	@Override
	protected void paintBackdrop(Canvas c) {
		try {
			ControlSettings settings = ControlState.settings();
			// General › Menu transparency: how see-through the glass panels are (0 solid).
			com.flintclient.client.ui.kit.ds.DsTheme.seeThrough(settings.gameInt(com.flintclient.client.control.model.GameOptions.MENU_TRANSPARENCY));
			boolean glass = glassBlur();
			if (glass) {
				int strength = settings.game(com.flintclient.client.control.model.GameOptions.MENU_BLUR);
				ControlState.menuBlurFor(com.flintclient.client.ui.kit.ds.DsGlass.blur(Math.max(strength, com.flintclient.client.ui.kit.ds.DsGlass.MIN_BLUR)));
				// The blur comes and goes with the panels and the dim (the opening's third on its first frame, the close's 60 % to
				// nothing in 90 ms), never full one frame and gone the next (review 12-22, round 3: a sharp world under 60 % panels
				// on the close's press frame). Put back to full when the menu goes (hidden).
				Frame.blurShare(opacity());
				c.frame().blurBehind();
			}
			super.paintBackdrop(c);
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	/** Glass on over a world this game can blur: the game behind is blurred whatever Blur behind menus says. */
	private boolean glassBlur() {
		// Not gated on Minecraft's own blur setting: the override (ControlState.menuBlurFor) gives the blur even at 0.
		return hostInWorld() && com.flintclient.client.ui.kit.ds.DsGlass.wanted() && !Frame.silent();
	}

	@Override
	protected boolean glassOverBlur() {
		return glassBlur() || super.glassOverBlur();
	}

	@Override
	protected void paint(Frame frame) {
		if (failed) {
			// paintBackground began this frame's Flint drawing: end it (see DsScreen.paint).
			com.flintclient.client.ui.FlintFrame.end();
			finishClose();
			return;
		}
		try {
			// The older panels a page still hosts (the View Model page's item list) draw in MenuStyle: its colours follow the
			// same look as the kit's, so they don't stand apart in another palette.
			MenuStyle.applyTheme(com.flintclient.client.control.ControlState.settings().menuTheme());
			// General › Menu transparency with Glass off: the panels see-through over the live game by plain alpha (glass has its
			// own, DsTheme.seeThrough).
			boolean plain = hostInWorld() && !com.flintclient.client.ui.kit.ds.DsGlass.wanted() && !Frame.silent();
			if (plain) {
				com.flintclient.client.ui.kit.ds.DsTheme.plainSeeThroughOn(com.flintclient.client.control.ControlState.settings()
					.gameInt(com.flintclient.client.control.model.GameOptions.MENU_TRANSPARENCY));
			}
			try {
				super.paint(frame);
			} finally {
				com.flintclient.client.ui.kit.ds.DsTheme.plainSeeThroughOff();
			}
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	// ---------- input ----------

	@Override
	protected void initialFocus(boolean keyboard) {
	}

	@Override
	protected boolean typedUnfocused(int codepoint) {
		MenuView v = view;
		return !failed && v != null && v.typeToSearch(codepoint);
	}

	@Override
	protected boolean keyDown(KeyInput event) {
		if (failed) {
			return true;
		}
		try {
			if (toggleKey.keyPressed(MenuHost.isOpenKey(event), typing() || hasModal(), capturingKeys())) {
				closeToGame = true;
				closeRequested();
				return true;
			}
			if (event.hasControlDownWithQuirk() && event.shortcutKey() == 'f') {
				MenuView v = view;
				if (v != null && v.focusSearch()) {
					return true;
				}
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
			if (button != Kit.LEFT_BUTTON && toggleKey.keyPressed(MenuHost.isOpenButton(x, y, button), typing() || hasModal(), capturingKeys())) {
				closeToGame = true;
				closeRequested();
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

	// ---------- the Merits and the account at the top right ----------

	/**
	 * Your Merit balance (04-home-v2's top bar): the official 23 px star and the number, on a quiet chip; there only once the
	 * rewards service has answered (signed in with the Flint app). Counts up with a claim (DailyRewards.shownBalance).
	 */
	private static final class MeritChip extends Node {
		private final com.flintclient.client.render.TextLine amount = DsType.line(DsType.STRONG, "");
		private final com.flintclient.client.control.feature.DailyRewards rewards = com.flintclient.client.control.feature.DailyRewards.get();
		private long shown = Long.MIN_VALUE;

		@Override
		public float prefWidth() {
			return shown == Long.MIN_VALUE ? 0 : Ds.S12 + 11.5F + Ds.S8 + measure().width(amount) / measure().unitScale() + Ds.S12;
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_MD;
		}

		@Override
		protected void paint(Canvas c) {
			long now = System.currentTimeMillis();
			long balance = rewards.rewards() == null ? Long.MIN_VALUE : rewards.shownBalance(now);
			if (balance != shown) {
				shown = balance;
				amount.set(balance == Long.MIN_VALUE ? "" : String.format(java.util.Locale.ROOT, "%,d", balance));
				com.flintclient.client.ui.kit.Node bar = parent() == null ? null : parent().parent();
				if (bar != null) {
					bar.invalidate();
				}
			}
			if (shown == Long.MIN_VALUE || w <= 0) {
				return;
			}
			com.flintclient.client.ui.kit.ds.DsPaint.surface(c, x, y, w, h, h / 2, com.flintclient.client.ui.kit.ds.DsTheme.alpha(
				com.flintclient.client.ui.kit.ds.DsTheme.TEXT, 0.06F), com.flintclient.client.ui.kit.ds.DsTheme.LINE);
			int star = Math.round(c.px(11.5F));
			com.flintclient.client.render.MeritIcon.draw(c, c.px(x + Ds.S12) + star / 2, c.px(y + h / 2), star, 0xFFFFFFFF);
			com.flintclient.client.ui.kit.ds.DsPaint.text(c, amount, x + Ds.S12 + 11.5F + Ds.S8, y + h / 2, 0,
				com.flintclient.client.ui.kit.ds.DsTheme.TEXT);
		}
	}


	/** Your head and name, as in the top bar of A's pictures (the Merit balance lives in the Store). */
	private static final class Account extends Node {
		private final DsAvatar face;
		private final DsLabel name;

		Account() {
			String id = null;
			String shown = "";
			try {
				id = Faces.ownId();
				shown = Faces.ownName();
			} catch (RuntimeException | LinkageError e) {
				// No account yet (the title screen before sign-in): the bar shows nothing here.
			}
			face = add(new DsAvatar(id, Ds.ICON_LG).own());
			name = add(new DsLabel(DsType.LABEL, shown == null ? "" : shown, DsInk.TEXT));
		}

		/** In a bar narrower than {@link #NARROW_BAR} units the name takes at most this much (it may end in "…"; a tab never). */
		static final float NAME_CAP = 64;
		static final float NARROW_BAR = 700;

		@Override
		public float prefWidth() {
			com.flintclient.client.ui.kit.Node bar = parent() == null ? null : parent().parent();
			float nameW = name.prefWidth();
			if (bar != null && bar.width() < NARROW_BAR) {
				nameW = Math.min(nameW, NAME_CAP);
			}
			return Ds.ICON_LG + Ds.S8 + nameW + Ds.S16;
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_MD;
		}

		@Override
		protected void layout() {
			float s = Ds.ICON_LG;
			face.setBounds(x + Ds.S8, y + (h - s) / 2, s, s);
			float nx = x + Ds.S8 + s + Ds.S8;
			name.setBounds(nx, y, Math.max(0, x + w - nx - Ds.S8), h);
		}
	}
}
