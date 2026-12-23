package com.flintclient.client.ui.widget;

import com.flintclient.client.FlintLog;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.PauseHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.PixelFace;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.MenuScale;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * What Flint adds to Minecraft's own pause menu (1.0.9 v2b, owner 12-20): the pause menu itself stays Minecraft's, with its
 * buttons, order, layout and sounds. Around it, clear of every button on it (Minecraft's and other mods'):
 * <ul>
 * <li>the Flint/Vanilla switch in the top-left corner, where the title screen has its own (Vanilla keeps the pause menu bare:
 * only the switch stays, to come back);
 * <li>a dock at the bottom centre, above the game's own HUD (the hotbar, and in survival the hearts, armor and experience
 * rows: {@link PauseDock}): Switch world or Switch server (where there is another to go to), Screenshots with the latest one as
 * a small picture, and Flint menu with its key;
 * <li>the Friends card at the right, its top level with the menu's first button: who is online and what they are doing, then
 * "Invite friends" (single player) or "Open Friends".
 * </ul>
 * Words only, flat surfaces, hairline borders, colour only from real state (online dots, the chosen side): no glow, no wash.
 * Drawn in menu units ({@link MenuScale}) with the kit's tokens; each part is its own Minecraft widget ({@link MenuScaled}), so
 * Tab, Enter and the narrator work as on any vanilla button. Silent: the screens the actions open play their own sound. The
 * same code on every line; each line's pause-menu hook adds the parts and hands over the menu's other buttons' boxes
 * ({@link #place}), and again whenever their number changes.
 */
public final class PauseStrip {
	/** Inside the dock around the items, and between items ({@link PauseDock} places the dock). */
	private static final float PAD = PauseDock.PAD;
	private static final float GAP = PauseDock.GAP;
	/** A dock item: the latest screenshot's picture sets its height. */
	private static final float THUMB_W = 34;
	private static final float THUMB_H = PauseDock.THUMB_H;
	private static final float ITEM_H = PauseDock.ITEM_H;
	private static final float SIDE = 8;
	private static final float INNER_GAP = 6;
	/** From the window's sides, and kept clear of any other button. */
	private static final float EDGE = PauseDock.EDGE;
	private static final float CLEAR = PauseDock.CLEAR;
	/** The switch, the same as the title screen's (lead 12-20): 22 units (44 px at 1080p), 6 units each side of its words. */
	private static final float SWITCH_H = 22;
	private static final float SWITCH_INSET = 2;
	private static final float SWITCH_SIDE = 6;
	/** The Friends card, in menu units (a kit unit: 2 px at 1080p): 246 px wide there, rows about 37 px, faces 24 px. */
	private static final float CARD_W = 123;
	private static final float CARD_PAD = 8;
	private static final float CARD_HEAD = 14;
	private static final float ROW_H = 56 / 3.0F;
	private static final float FACE = 40 / 3.0F;
	private static final float FOOT_H = 40 / 3.0F;
	private static final int MAX_ROWS = 4;
	/** Flint Friends is asked at most this often (the title screen asks once a tick). */
	private static final long FRIENDS_POLL_MILLIS = 250;

	/** Flint's parts, in the order they are added. */
	public enum Action {
		/** The pause menu choice: Flint's parts or Minecraft's bare pause menu ({@code GameOptions.VANILLA_PAUSE}). */
		PAUSE_SWITCH("Pause menu"),
		SWITCH_WORLD("Switch world"),
		SCREENSHOTS("Screenshots"),
		FLINT_MENU("Flint menu"),
		FRIENDS("Friends");

		final String label;

		Action(String label) {
			this.label = label;
		}
	}

	private final Object parent;
	private final DsMotion.Tween appear = new DsMotion.Tween(0);
	private final Bar bar;
	private final MenuScaled barPart;
	private final List<FlintButton> items = new ArrayList<>();
	private final List<Action> itemActions = new ArrayList<>();
	private final List<MenuScaled> itemParts = new ArrayList<>();
	private final List<MenuScaled> parts = new ArrayList<>();
	/** The other buttons' boxes in GUI units ({x, y, w, h} each), as last handed over. */
	private int[][] obstacles = new int[0][];
	/** The game's HUD under the menu ({@link PauseHost#hud}) when the strip was last placed. */
	private PauseDock.HudBand hud = PauseDock.HudBand.NONE;
	/** The host's check before each frame (other buttons added late), or none. */
	private @Nullable Runnable watcher;
	private long friendsAskedAt;
	private SocialView social = SocialView.LOADING;
	private final List<com.flintclient.client.module.social.SocialLink.Friend> online = new ArrayList<>();
	private boolean vanillaShown;

	private PauseStrip(Object parent) {
		this.parent = parent;
		MENUS.put(parent, Boolean.TRUE);
		bar = new Bar(this);
		barPart = new MenuScaled(bar, () -> true, true, PauseStrip::pixels);
		barPart.active = false;
		parts.add(barPart);
		add(Action.PAUSE_SWITCH, new Switch(this));
		String worlds = worldSwitchLabel();
		if (worlds != null) {
			add(Action.SWITCH_WORLD, new Item(this, Action.SWITCH_WORLD, worlds));
		}
		add(Action.SCREENSHOTS, new Item(this, Action.SCREENSHOTS, Action.SCREENSHOTS.label));
		add(Action.FLINT_MENU, new Item(this, Action.FLINT_MENU, Action.FLINT_MENU.label));
		add(Action.FRIENDS, new FriendsCard(this));
		vanillaShown = PauseHost.vanillaChosen();
		appear.to(1, DsMotion.BASE);
	}

	private void add(Action action, FlintButton item) {
		MenuScaled part = new MenuScaled(item, () -> true, true, PauseStrip::pixels);
		items.add(item);
		itemActions.add(action);
		itemParts.add(part);
		parts.add(part);
	}

	/**
	 * The pause menus that carry Flint's parts (weakly held: each goes with its screen). While one of them is the screen shown,
	 * Flint's HUD mods step aside ({@link #hidesHud}).
	 */
	private static final java.util.Map<Object, Boolean> MENUS = new java.util.WeakHashMap<>();

	/**
	 * Whether Flint's HUD mods stay off the screen now: Minecraft's pause menu with Flint's parts on it is shown (the Flint or the
	 * Vanilla view). Under the menu's blur the mods read as soft ghost boxes, and the top-left one (FPS) sat under the switch at
	 * some GUI scales (fit review 12-22, 1.8.9 at 3644 x 1895 GUI 1: "765 FPS" round the switch); with them aside the switch
	 * keeps the title screen's corner at every size and never moves. They are back on the frame the game resumes. Render thread,
	 * allocation-free.
	 */
	public static boolean hidesHud() {
		try {
			Object screen = com.flintclient.client.platform.HostScreen.current();
			return screen != null && !MENUS.isEmpty() && MENUS.containsKey(screen);
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	/** The strip for the pause menu {@code parent} (the engine's pause screen, which the actions' screens come back to). */
	public static PauseStrip build(Object parent) {
		PauseStrip strip = new PauseStrip(parent);
		latest = new java.lang.ref.WeakReference<>(strip);
		return strip;
	}

	/** The strip built last, for {@link #qaPress} (weak: a closed pause menu is never kept). */
	private static java.lang.ref.WeakReference<PauseStrip> latest = new java.lang.ref.WeakReference<>(null);

	/** QA: runs the dock item {@code action} ("FLINT_MENU") of the pause menu showing, exactly as a click on it does. */
	public static String qaPress(String action) {
		PauseStrip strip = latest.get();
		if (strip == null) {
			return "no strip";
		}
		for (Action a : strip.itemActions) {
			if (a.name().equalsIgnoreCase(action)) {
				strip.run(a);
				return "ran " + a.label;
			}
		}
		return "no item " + action + " on the strip";
	}

	/** Every widget of the strip, the dock first (drawn under its items): add them to the pause menu in this order. */
	public List<MenuScaled> parts() {
		return parts;
	}

	/**
	 * Runs {@code check} at the start of each frame the strip is drawn, before it lays itself out: the host looks there for
	 * buttons other mods added after the menu's set-up and calls {@link #place} again when they changed.
	 */
	public void watch(@Nullable Runnable check) {
		watcher = check;
	}

	/** The dock's box in GUI units ({x, y, w, h}), or null while it is hidden: for what else draws on the menu to keep clear. */
	public int @Nullable [] guiBox() {
		if (!WidgetVisibility.get(barPart)) {
			return null;
		}
		return new int[] {barPart.getX(), barPart.getY(), barPart.getWidth(), barPart.getHeight()};
	}

	/** Whether {@code widget} is one of the strip's own (left out of the boxes handed to {@link #place}). */
	public boolean owns(Object widget) {
		for (MenuScaled part : parts) {
			if (part == widget) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Places the parts clear of the other buttons, whose boxes ({x, y, w, h} in GUI units) are {@code others}, and of the
	 * game's HUD under the menu (the hotbar, and in survival the hearts, armor, food and experience rows over it): the switch in
	 * the top-left corner, the dock at the bottom centre above the HUD ({@link PauseDock}: else a bottom corner; without room its
	 * items leave, Switch world first, then Screenshots), the Friends card at the right with its top level with the menu's first
	 * button (hidden without room). With Minecraft's pause menu chosen, only the switch shows, and the dock with only "Flint
	 * menu" while no key opens Flint's menu (another mod has Right Shift): the pause menu is then its way in, so it is always
	 * there.
	 */
	public void place(int[][] others) {
		obstacles = others;
		hud = hud();
		float px = pixels();
		float width = Frame.drawWidth() / px;
		float height = Frame.drawHeight() / px;
		float toMenu = Frame.windowGuiRatio() / px;
		Canvas m = Canvas.measuring(px);
		int font = PixelFace.begin(PixelFace.OFF);
		try {
			placeSwitch(m, width, height, toMenu);
			boolean vanilla = PauseHost.vanillaChosen();
			vanillaShown = vanilla;
			if (vanilla) {
				hideDock();
				show(Action.FRIENDS, false);
				if (!keyOpensMenu()) {
					placeDock(m, width, height, toMenu, true);
				}
				return;
			}
			placeDock(m, width, height, toMenu, false);
			placeCard(width, height, toMenu);
		} finally {
			PixelFace.end(font);
		}
	}

	/**
	 * Pixels per unit of the pause menu's parts: half of Minecraft's GUI scale (2 at 1080p's automatic 4, the size they were
	 * designed at), never under 1. They follow the GUI scale as Minecraft's own buttons do, so the two keep one size together at
	 * every scale (fit review 12-22: at 3840 x 2160 GUI 1 they were drawn at the menus' 4, far bigger than the tiny buttons
	 * beside them).
	 */
	public static float pixels() {
		return Math.max(1.0F, Frame.windowGuiRatio() * 0.5F);
	}

	/** The game's HUD under the menu now ({@link PauseDock.HudBand}); a survival HUD's when the game can't say. */
	private static PauseDock.HudBand hud() {
		try {
			return PauseHost.hud();
		} catch (RuntimeException | LinkageError e) {
			return PauseDock.HudBand.SURVIVAL;
		}
	}

	private void placeSwitch(Canvas m, float width, float height, float toMenu) {
		int i = itemActions.indexOf(Action.PAUSE_SWITCH);
		Switch sw = (Switch) items.get(i);
		float w = sw.preferredWidth(m);
		float x = Math.clamp(Math.round(width * 0.018F), 6, 12);
		float y = Math.clamp(Math.round(height * 0.028F), 6, 11);
		boolean room = clear(x, y, w, SWITCH_H, toMenu);
		MenuScaled part = itemParts.get(i);
		WidgetVisibility.set(part, room);
		part.active = room;
		if (room) {
			part.place(Math.round(x), Math.round(y), Math.round(w), Math.round(SWITCH_H));
		}
		switchLeft = x;
		switchBottom = room ? y + SWITCH_H : y;
	}

	/** Where the switch was placed last (menu units): its left edge and its bottom, for the Friends card under it. */
	private float switchLeft;
	private float switchBottom;
	/**
	 * The least room between the Friends card and Minecraft's buttons beside it, window pixels (fit review 12-22: at 1024 x 768 it
	 * sat 16 px from the button column, reading as part of it).
	 */
	static final float CARD_SIDE_PX = 24;

	/** Whether the card's box (menu units) has room: in the window, clear of the buttons with {@code side} beside them, the dock and the HUD. */
	private boolean cardFits(float x, float top, float h, float width, float height, float toMenu, float side, float @Nullable [] dock) {
		float extra = Math.max(0, side - CLEAR);
		return x >= 0 && x + CARD_W <= width && top + h <= height - CLEAR && clear(x - extra, top, CARD_W + 2 * extra, h, toMenu)
			&& !PauseDock.meets(x, top, CARD_W, h, dock, CLEAR)
			&& !PauseDock.meetsHud(x, top, CARD_W, h, PauseDock.hudBoxes(width, height, toMenu, hud), PauseDock.HUD_GAP_MIN);
	}

	/** Whether a key opens Flint's menu (none while another mod has Right Shift). */
	private static boolean keyOpensMenu() {
		try {
			return MenuHost.openKeyBound();
		} catch (RuntimeException | LinkageError e) {
			return true;
		}
	}

	/**
	 * The dock above the game's HUD ({@link PauseDock#spot}: the centre, else a corner, with fewer items, else hidden);
	 * {@code menuOnly}: only its "Flint menu" item (Minecraft's pause menu chosen, no key opens the menu). While no key opens
	 * Flint's menu, "Flint menu" never leaves: without room above the HUD it goes to the top ({@link #placeMenuAtTop}).
	 */
	private void placeDock(Canvas m, float width, float height, float toMenu, boolean menuOnly) {
		// PauseDock's item order: SWITCH_WORLD, SCREENSHOTS, FLINT_MENU (menuOnly: only FLINT_MENU is offered).
		Action[] order = {Action.SWITCH_WORLD, Action.SCREENSHOTS, Action.FLINT_MENU};
		boolean[] present = new boolean[order.length];
		float[] widths = new float[order.length];
		for (int k = 0; k < order.length; k++) {
			int i = itemActions.indexOf(order[k]);
			present[k] = i >= 0 && (!menuOnly || order[k] == Action.FLINT_MENU);
			widths[k] = i >= 0 ? ((Item) items.get(i)).preferredWidth(m) : 0;
		}
		PauseDock.Spot spot = PauseDock.spot(width, height, toMenu, hud, widths, present, obstacles);
		if (spot == null) {
			if (!keyOpensMenu() && placeMenuAtTop(m, width, height, toMenu)) {
				return;
			}
			hideDock();
			return;
		}
		float x = spot.x();
		float y = spot.y();
		barPart.place(Math.round(x), Math.round(y), Math.round(spot.w()), Math.round(spot.h()));
		WidgetVisibility.set(barPart, true);
		float at = x + PAD;
		for (int k = 0; k < order.length; k++) {
			int i = itemActions.indexOf(order[k]);
			if (i < 0) {
				continue;
			}
			boolean shown = spot.shown()[k];
			show(order[k], shown);
			if (shown) {
				int left = Math.round(at);
				int right = Math.round(at + widths[k]);
				itemParts.get(i).place(left, Math.round(y + PAD), right - left, Math.round(ITEM_H));
				at += widths[k] + GAP;
			}
		}
	}

	/**
	 * No key opens Flint's menu (another mod has Right Shift) and the bottom has no room for even its one item (a small window, a
	 * large GUI scale, other mods' buttons, the HUD): the pause menu is then the way in, so "Flint menu" is never left out. It
	 * goes to the top right corner, else beside the Pause menu switch, else the top left; with no clear spot at all, the top right
	 * anyway. The Friends card keeps clear of it as of the dock anywhere ({@link #cardFits}).
	 */
	private boolean placeMenuAtTop(Canvas m, float width, float height, float toMenu) {
		int i = itemActions.indexOf(Action.FLINT_MENU);
		if (i < 0) {
			return false;
		}
		float w = ((Item) items.get(i)).preferredWidth(m);
		float barW = 2 * PAD + w;
		float y = Math.clamp(Math.round(height * 0.028F), 6, 11);
		int s = itemActions.indexOf(Action.PAUSE_SWITCH);
		MenuScaled sw = s >= 0 ? itemParts.get(s) : null;
		boolean switchShown = sw != null && WidgetVisibility.get(sw);
		float besideSwitch = switchShown ? sw.inner().getX() + sw.inner().getWidth() + 2 * GAP + CLEAR : EDGE;
		float[] xs = {width - EDGE - barW, besideSwitch, EDGE};
		float at = xs[0];
		for (float x : xs) {
			if (x >= 0 && x + barW <= width && clear(x, y, barW, PauseDock.DOCK_H, toMenu)) {
				at = x;
				break;
			}
		}
		barPart.place(Math.round(at), Math.round(y), Math.round(barW), Math.round(PauseDock.DOCK_H));
		WidgetVisibility.set(barPart, true);
		show(Action.SWITCH_WORLD, false);
		show(Action.SCREENSHOTS, false);
		show(Action.FLINT_MENU, true);
		int left = Math.round(at + PAD);
		int right = Math.round(at + PAD + w);
		itemParts.get(i).place(left, Math.round(y + PAD), right - left, Math.round(ITEM_H));
		return true;
	}

	/**
	 * The Friends card at the right, its top level with the menu's first button (the topmost wide one), when it has room: inside
	 * the window, clear of the other buttons, of the dock (at the bottom, or "Flint menu" alone at the top) and of the game's HUD.
	 */
	private void placeCard(float width, float height, float toMenu) {
		float top = Float.MAX_VALUE;
		for (int[] box : obstacles) {
			// A box nearly the window's width is the menu's title line (1.20 to 1.21.1 add "Game Menu" as a widget across the
			// whole screen), not its first button (fit review 12-22: on 1.21.1 the card was put level with the title, met it and
			// was never shown). Measured in GUI units, so the test is the same at every GUI scale: a button is a button's height
			// (Minecraft's are 20), which the title line never is, whatever its width (fit review 12-22: at 5120 x 1440 the card
			// went level with 26.x's "Game Menu" title, 40 units up, not with Back to Game).
			if (firstButton(box, width / toMenu)) {
				top = Math.min(top, box[1] * toMenu);
			}
		}
		if (top == Float.MAX_VALUE) {
			top = height / 4.0F;
		}
		float h = cardHeight();
		float x = width - EDGE - CARD_W;
		float @Nullable [] dock = null;
		if (WidgetVisibility.get(barPart)) {
			FlintButton bar = barPart.inner();
			dock = new float[] {bar.getX(), bar.getY(), bar.getWidth(), bar.getHeight()};
		}
		// At the right, level with the first button, 24 px clear of the buttons; else under the switch at the top left; else hidden.
		float side = CARD_SIDE_PX / pixels();
		boolean room = cardFits(x, top, h, width, height, toMenu, side, dock);
		if (!room) {
			float underX = switchLeft;
			float underTop = switchBottom + 2 * EDGE;
			if (cardFits(underX, underTop, h, width, height, toMenu, side, dock)) {
				x = underX;
				top = underTop;
				room = true;
			}
		}
		show(Action.FRIENDS, room);
		if (room) {
			itemParts.get(itemActions.indexOf(Action.FRIENDS)).place(Math.round(x), Math.round(top), Math.round(CARD_W), Math.round(h));
		}
	}

	/**
	 * Whether {@code box} ({x, y, w, h}, GUI units) on a screen {@code guiWidth} GUI units wide can be the menu's first button for
	 * the Friends card to line up with: a wide button (Back to Game, Minecraft's 98 or 204 units; not the 20-unit icon buttons),
	 * button-tall (not the title line, a text widget 9 to 12 units tall on 1.20 and later, sometimes the screen's whole width) and
	 * narrower than most of the screen. Pure.
	 */
	static boolean firstButton(int @Nullable [] box, float guiWidth) {
		return box != null && box.length >= 4 && box[2] >= 40 && box[3] >= 16 && box[2] < guiWidth * 0.8F;
	}

	/** The card's height for what it shows now: a row per online friend (up to {@link #MAX_ROWS}), or one line of words. */
	private float cardHeight() {
		int rows = social == SocialView.READY && !online.isEmpty() ? Math.min(MAX_ROWS, online.size()) : 0;
		float body = rows > 0 ? rows * ROW_H : 26;
		return CARD_PAD + CARD_HEAD + 4 + body + 6 + FOOT_H + CARD_PAD;
	}

	private void show(Action action, boolean visible) {
		int i = itemActions.indexOf(action);
		if (i < 0) {
			return;
		}
		MenuScaled part = itemParts.get(i);
		WidgetVisibility.set(part, visible);
		part.active = visible;
	}

	private void hideDock() {
		WidgetVisibility.set(barPart, false);
		for (Action action : new Action[] {Action.SWITCH_WORLD, Action.SCREENSHOTS, Action.FLINT_MENU}) {
			show(action, false);
		}
	}

	/** True when the box (menu units) and its {@link #CLEAR} margin meet none of the other buttons. */
	private boolean clear(float x, float y, float w, float h, float toMenu) {
		return PauseDock.clear(x, y, w, h, toMenu, obstacles);
	}

	/** Its entrance (a short fade, none with reduced motion), 0..1. */
	float shown() {
		return appear.value();
	}

	// ---------- Flint Friends ----------

	/** What the Friends card can say. */
	enum SocialView {
		LOADING,
		SIGNED_OUT,
		UNAVAILABLE,
		READY
	}

	/** Asks Flint Friends (at most every {@link #FRIENDS_POLL_MILLIS}) who is online; lays the card out again when its rows change. */
	private void pollFriends() {
		long now = System.currentTimeMillis();
		if (now - friendsAskedAt < FRIENDS_POLL_MILLIS) {
			return;
		}
		friendsAskedAt = now;
		SocialView view;
		List<com.flintclient.client.module.social.SocialLink.Friend> found = new ArrayList<>();
		try {
			com.flintclient.client.module.social.FriendsClient client = com.flintclient.client.module.social.FriendsClient.get(
				com.flintclient.client.control.rshift.FlintFriendsScreen::playing);
			client.want();
			client.tick();
			com.flintclient.client.module.social.SocialLink.Friends data = client.friends();
			if (data == null) {
				view = SocialView.LOADING;
			} else if ("signed_out".equals(data.phase())) {
				view = SocialView.SIGNED_OUT;
			} else if (data.ready() || data.stale()) {
				view = SocialView.READY;
				for (com.flintclient.client.module.social.SocialLink.Friend friend : data.friends()) {
					if (friend.online()) {
						found.add(friend);
					}
				}
				// Those in a game first, then by name.
				found.sort((a, b) -> a.inGame() != b.inGame() ? (a.inGame() ? -1 : 1) : a.name().compareToIgnoreCase(b.name()));
			} else if ("unavailable".equals(data.phase()) || "error".equals(data.phase())) {
				view = SocialView.UNAVAILABLE;
			} else {
				view = SocialView.LOADING;
			}
		} catch (RuntimeException | LinkageError e) {
			view = SocialView.UNAVAILABLE;
		}
		int before = social == SocialView.READY && !online.isEmpty() ? Math.min(MAX_ROWS, online.size()) : 0;
		int after = view == SocialView.READY && !found.isEmpty() ? Math.min(MAX_ROWS, found.size()) : 0;
		social = view;
		online.clear();
		online.addAll(found);
		if (before != after) {
			place(obstacles);
		}
	}

	// ---------- the actions ----------

	private void run(Action action) {
		try {
			switch (action) {
				case PAUSE_SWITCH -> {
					boolean vanilla = !PauseHost.vanillaChosen();
					PauseHost.remember(vanilla);
					com.flintclient.client.ui.kit.ds.DsSound.confirm();
					place(obstacles);
				}
				case SWITCH_WORLD -> com.flintclient.client.platform.WorldSwitch.open(parent);
				case FLINT_MENU -> MenuHost.openWindow(parent);
				case SCREENSHOTS -> {
					Object gallery = MenuHost.screenshotsScreen(parent);
					if (gallery != null) {
						MenuHost.show(gallery);
					} else {
						// A line without Flint's gallery (1.8.9): the folder opens.
						MenuHost.openFolder("screenshots");
					}
				}
				case FRIENDS -> MenuHost.show(com.flintclient.client.control.rshift.FlintFriendsScreen.friends(parent));
			}
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint: the pause menu's \"" + action.label + "\" didn't open", e);
		}
	}

	/**
	 * Invite friends: the single place the pause menu opens Flint's hosting and invites from (the Host screen: hosting with
	 * friends, e4mc or LAN, and its invite picker).
	 */
	public static void invite(Object parent) {
		MenuHost.show(new com.flintclient.client.control.rshift.FlintHostScreen(parent));
	}

	/** Switch world / Switch server (WorldSwitch's own words), or null where there is nowhere else to go. */
	private static @Nullable String worldSwitchLabel() {
		try {
			return com.flintclient.client.platform.WorldSwitch.label();
		} catch (RuntimeException | LinkageError e) {
			return null;
		}
	}

	/** Whether the world in play can be opened to friends (single player, the integrated server). */
	private static boolean hostable() {
		try {
			return !PauseHost.onServer() && com.flintclient.client.platform.WorldHost.canHost();
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	// ---------- the widgets ----------

	/** The dock under its items: a flat card with a hairline edge. Takes no clicks or focus. */
	private static final class Bar extends FlintButton {
		private final PauseStrip strip;

		Bar(PauseStrip strip) {
			super(Component.literal(""), () -> { });
			this.strip = strip;
		}

		@Override
		protected void paint(Canvas c) {
			Runnable watcher = strip.watcher;
			if (watcher != null) {
				watcher.run();
			}
			strip.pollFriends();
			// The HUD under the menu changed (game mode, armor, air, a mount; on a server the game runs on): placed again.
			if (strip.vanillaShown != PauseHost.vanillaChosen() || !strip.hud.equals(hud())) {
				strip.place(strip.obstacles);
			}
			float before = c.opacity();
			c.setOpacity(before * strip.shown());
			try {
				// The glass panel (lead 12-20): a little see-through, so it sits in the game; the same on all four pause pieces.
				DsPaint.surface(c, getX(), getY(), getWidth(), getHeight(), Ds.R_GLASS, DsTheme.glass(), DsTheme.glassLine());
			} finally {
				c.setOpacity(before);
			}
		}
	}

	/** A dock item, words first: Switch world, Screenshots (after its latest picture), Flint menu (before its key). */
	private static final class Item extends FlintButton {
		private final PauseStrip strip;
		private final Action action;
		private final TextLine label;
		/**
		 * The menu key's name on its keycap, a line a word ("Right", "Shift"): drawn a caption's space apart, never closer (fit
		 * review 12-22: at GUI 1 the small caption's space closed up, "RightShift").
		 */
		private final java.util.List<TextLine> keyWords = new java.util.ArrayList<>();
		/** Flint menu: whether a key opens it (none after Flint gave Right Shift to another mod: then no key chip). */
		private boolean keyed;
		/** Whether this layout made room for the latest screenshot's picture (Screenshots, once one exists). */
		private boolean thumb;

		Item(PauseStrip strip, Action action, String words) {
			super(Component.literal(words), () -> strip.run(action));
			this.strip = strip;
			this.action = action;
			this.label = DsType.line(DsType.LABEL, words);
			if (action == Action.FLINT_MENU) {
				String name = keyName();
				keyed = !name.isEmpty();
				for (String word : name.split(" ")) {
					if (!word.isEmpty()) {
						keyWords.add(DsType.line(DsType.CAPTION, word));
					}
				}
			}
		}

		/** The gap between the key name's words, pixels: a caption's space (3 units), never under 2 pixels. */
		private static int wordGap(Canvas c) {
			return Math.max(2, c.px(3));
		}

		/** The key name's width in pixels, its words and the gaps between them. */
		private int keyTextPx(Canvas c) {
			int w = 0;
			for (TextLine word : keyWords) {
				w += c.width(word);
			}
			return w + Math.max(0, keyWords.size() - 1) * wordGap(c);
		}

		private static String keyName() {
			try {
				return MenuHost.openKeyBound() ? MenuHost.openKeyName() : "";
			} catch (RuntimeException | LinkageError e) {
				return "";
			}
		}

		float preferredWidth(Canvas m) {
			float unit = m.unitScale();
			float w = SIDE + m.width(label) / unit + SIDE;
			// The latest screenshot's picture, when there is one (none yet: the words alone, no empty box).
			thumb = action == Action.SCREENSHOTS && LastScreenshot.texture() != null;
			if (thumb) {
				w += THUMB_W + INNER_GAP;
			}
			if (action == Action.FLINT_MENU && keyed) {
				w += INNER_GAP + keyWidth(m);
			}
			return (float) Math.ceil(w);
		}

		private float keyWidth(Canvas c) {
			return keyTextPx(c) / c.unitScale() + 2 * 5;
		}

		@Override
		protected void paint(Canvas c) {
			int font = PixelFace.begin(PixelFace.OFF);
			float before = c.opacity();
			c.setOpacity(before * strip.shown());
			try {
				float x = getX();
				float y = getY();
				float w = getWidth();
				float h = getHeight();
				float lit = Math.max(hover, focus);
				if (hover > 0.01F || press > 0.01F) {
					DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.mix(DsTheme.alpha(DsTheme.HOVER, hover), DsTheme.PRESS, press), 0);
				}
				int ink = active ? DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, lit) : DsTheme.TEXT_4;
				float cy = y + h / 2.0F;
				float left = x + SIDE;
				com.flintclient.client.platform.Texture picture = thumb ? LastScreenshot.texture() : null;
				if (picture != null) {
					float ty = cy - THUMB_H / 2.0F;
					int tx = c.px(left);
					int typ = c.px(ty);
					int tw = c.px(left + THUMB_W) - tx;
					int th = c.px(ty + THUMB_H) - typ;
					c.texture(picture, tx, typ, tw, th, LastScreenshot.W, LastScreenshot.H, 0xFFFFFFFF);
					int line = Math.max(1, Math.round(c.scale() / 3.0F));
					c.ring(tx, typ, tw, th, 0, line, DsTheme.LINE);
					left += THUMB_W + INNER_GAP;
				}
				DsPaint.text(c, label, left, cy, 0, ink);
				if (action == Action.FLINT_MENU && keyed) {
					float kw = keyWidth(c);
					float kh = 12;
					float kx = x + w - SIDE - kw;
					DsPaint.surface(c, kx, cy - kh / 2.0F, kw, kh, 2, DsTheme.SURFACE_3, DsTheme.LINE_STRONG);
					if (!keyWords.isEmpty()) {
						int tx = c.px(kx + kw / 2.0F) - keyTextPx(c) / 2;
						int base = c.baselineFor(keyWords.get(0), c.px(cy));
						for (TextLine word : keyWords) {
							c.text(word, tx, base, DsTheme.TEXT_2);
							tx += c.width(word) + wordGap(c);
						}
					}
				}
				DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
			} finally {
				c.setOpacity(before);
				PixelFace.end(font);
			}
		}
	}

	/** The Flint/Vanilla switch for the pause menu: a well with a knob under the chosen side, words only (as the title's). */
	private static final class Switch extends FlintButton {
		private final PauseStrip strip;
		private final TextLine flint = DsType.line(DsType.LABEL, "Flint");
		private final TextLine vanilla = DsType.line(DsType.LABEL, "Vanilla");
		/** Where the knob is, 0 on Flint, 1 on Vanilla (eased, from the setting each frame). */
		private final DsMotion.Tween knob = new DsMotion.Tween(PauseHost.vanillaChosen() ? 1 : 0);

		Switch(PauseStrip strip) {
			super(Component.literal("Pause menu: Flint or Vanilla"), () -> strip.run(Action.PAUSE_SWITCH));
			this.strip = strip;
		}

		private float segment(Canvas c, TextLine words) {
			return SWITCH_SIDE + c.width(words) / c.unitScale() + SWITCH_SIDE;
		}

		float preferredWidth(Canvas m) {
			return (float) Math.ceil(2 * SWITCH_INSET + segment(m, flint) + segment(m, vanilla));
		}

		@Override
		protected void paint(Canvas c) {
			int font = PixelFace.begin(PixelFace.OFF);
			float before = c.opacity();
			c.setOpacity(before * strip.shown());
			try {
				float x = getX();
				float y = getY();
				float w = getWidth();
				float h = getHeight();
				float lit = Math.max(hover, focus);
				boolean chosen = PauseHost.vanillaChosen();
				knob.to(chosen ? 1 : 0, DsMotion.BASE);
				float t = knob.value();
				DsPaint.surface(c, x, y, w, h, Ds.R_GLASS, DsTheme.mix(DsTheme.glass(), DsTheme.alpha(DsTheme.SURFACE_2, 0.85F), lit * 0.5F),
					DsTheme.glassLine());
				float fw = segment(c, flint);
				float vw = segment(c, vanilla);
				float kx = x + SWITCH_INSET + t * fw;
				float kw = fw + (vw - fw) * t;
				DsPaint.surface(c, kx, y + SWITCH_INSET, kw, h - 2 * SWITCH_INSET, Ds.R_GLASS - SWITCH_INSET, DsTheme.SURFACE_3, DsTheme.LINE_STRONG);
				float cy = y + h / 2.0F;
				float left = x + SWITCH_INSET;
				DsPaint.text(c, flint, left + SWITCH_SIDE, cy, 0, DsTheme.mix(DsTheme.TEXT, DsTheme.TEXT_2, t));
				left += fw;
				DsPaint.text(c, vanilla, left + SWITCH_SIDE, cy, 0, DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, t));
				DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
			} finally {
				c.setOpacity(before);
				PixelFace.end(font);
			}
		}
	}

	/**
	 * The Friends card: "Friends" and how many are online, a row per online friend (their face with its status dot, their name,
	 * what they are doing), and at its foot "Invite friends" (single player: the Host screen's picker) or "Open
	 * Friends". Signed out, loading or without Flint Friends it says so in one line. A press on the foot does what it says; anywhere
	 * else opens Flint Friends.
	 */
	private static final class FriendsCard extends FlintButton {
		private final PauseStrip strip;
		private final TextLine title = DsType.line(DsType.STRONG, "Friends");
		private final TextLine count = DsType.line(DsType.CAPTION, "");
		private final TextLine note = DsType.line(DsType.BODY, "");
		private final TextLine foot;
		private final boolean invite;
		private final List<TextLine> names = new ArrayList<>();
		private final List<TextLine> doing = new ArrayList<>();
		private int countShown = -1;
		private @Nullable SocialView noteFor;

		FriendsCard(PauseStrip strip) {
			super(Component.literal("Friends"), () -> { });
			this.strip = strip;
			this.invite = hostable();
			this.foot = DsType.line(DsType.LABEL, invite ? "Invite friends" : "Open Friends");
			for (int i = 0; i < MAX_ROWS; i++) {
				names.add(DsType.line(DsType.LABEL, ""));
				doing.add(DsType.line(DsType.CAPTION, ""));
			}
		}

		private float footY() {
			return getY() + getHeight() - CARD_PAD - FOOT_H;
		}

		@Override
		public void activate() {
			boolean onFoot = pointerY != Integer.MIN_VALUE && pointerY >= footY() && pointerX >= getX() && pointerX < getX() + getWidth();
			if (onFoot && invite) {
				invite(strip.parent);
				return;
			}
			strip.run(Action.FRIENDS);
		}

		@Override
		protected void paint(Canvas c) {
			int font = PixelFace.begin(PixelFace.OFF);
			float before = c.opacity();
			c.setOpacity(before * strip.shown());
			try {
				float x = getX();
				float y = getY();
				float w = getWidth();
				float h = getHeight();
				DsPaint.surface(c, x, y, w, h, Ds.R_GLASS, DsTheme.glass(), DsTheme.glassLine());
				float left = x + CARD_PAD;
				float right = x + w - CARD_PAD;
				float hy = y + CARD_PAD + CARD_HEAD / 2.0F;
				boolean overFoot = pointerY >= footY() && pointerY < footY() + FOOT_H && pointerX >= x && pointerX < x + w;
				DsPaint.text(c, title, left, hy, 0, DsTheme.TEXT);
				int n = strip.social == SocialView.READY ? strip.online.size() : -1;
				if (n >= 0) {
					if (n != countShown) {
						countShown = n;
						count.set(n + " online");
					}
					float cw = DsPaint.width(c, count);
					DsPaint.text(c, count, right - cw, hy, 0, DsTheme.TEXT_2);
					float dot = 4;
					DsPaint.surface(c, right - cw - 3 - dot, hy - dot / 2.0F, dot, dot, Ds.PILL, n > 0 ? DsTheme.SUCCESS : DsTheme.TEXT_4, 0);
				}
				float top = y + CARD_PAD + CARD_HEAD + 4;
				int rows = n > 0 ? Math.min(MAX_ROWS, n) : 0;
				for (int i = 0; i < rows; i++) {
					paintRow(c, strip.online.get(i), i, left, top + i * ROW_H, right - left);
				}
				if (rows == 0) {
					SocialView view = strip.social;
					if (view != noteFor) {
						noteFor = view;
						note.set(switch (view) {
							// Short enough to fit the card whole at every GUI scale (fit review 12-22: cut to "friend…" at GUI 1).
							case SIGNED_OUT -> "Sign in for friends";
							case UNAVAILABLE -> "Can't reach friends";
							case LOADING -> "Loading friends…";
							case READY -> "No friends online";
						});
					}
					DsPaint.text(c, note, left, top + 13, right - left, DsTheme.TEXT_2);
				}
				// The foot: a quiet button the card's width, its words in the accent when it invites (the one action here).
				float fy = footY();
				int fill = DsTheme.mix(DsTheme.SURFACE_2, DsTheme.SURFACE_3, overFoot ? hover : 0);
				DsPaint.surface(c, left, fy, right - left, FOOT_H, Ds.rControl(), fill, DsTheme.LINE);
				DsPaint.textCentered(c, foot, x + w / 2.0F, fy + FOOT_H / 2.0F, right - left - 8, invite ? DsTheme.ACCENT_TEXT : DsTheme.TEXT);
				DsPaint.focusRing(c, x, y, w, h, Ds.rCard(), focus);
			} finally {
				c.setOpacity(before);
				PixelFace.end(font);
			}
		}

		private void paintRow(Canvas c, com.flintclient.client.module.social.SocialLink.Friend friend, int i, float left, float top, float width) {
			float cy = top + ROW_H / 2.0F;
			// The face: the skin's 8 × 8 face and hat, at a whole multiple of 8 pixels.
			int face = Math.max(8, Math.round(c.px(FACE) / 8.0F) * 8);
			int fx = c.px(left);
			int fy = c.px(cy) - face / 2;
			if (c.opacity() >= 0.5F) {
				com.flintclient.client.platform.Faces.of(c.frame(), friend.uuid(), fx, fy, face);
			}
			// The status dot on the face's corner, ringed in the card's colour.
			int dot = Math.max(4, c.px(10 / 3.0F));
			int ring = Math.max(1, c.px(2 / 3.0F));
			int dx = fx + face - dot + ring;
			int dy = fy + face - dot + ring;
			c.roundRect(dx - ring, dy - ring, dot + 2 * ring, dot + 2 * ring, (dot + 2 * ring) / 2, DsTheme.SURFACE_1);
			c.roundRect(dx, dy, dot, dot, dot / 2, statusInk(friend));
			float textX = left + face / c.unitScale() + 6;
			TextLine name = names.get(i);
			name.set(friend.name());
			TextLine what = doing.get(i);
			what.set(friend.inGame() ? "Playing Minecraft" : statusWords(friend.status()));
			float room = left + width - textX;
			DsPaint.text(c, name, textX, cy - 4, room, DsTheme.TEXT);
			DsPaint.text(c, what, textX, cy + 4.5F, room, DsTheme.TEXT_2);
		}

		private static int statusInk(com.flintclient.client.module.social.SocialLink.Friend friend) {
			return switch (friend.status()) {
				case "away", "idle" -> DsTheme.STATUS_AWAY;
				case "busy", "dnd" -> DsTheme.STATUS_BUSY;
				default -> DsTheme.STATUS_ONLINE;
			};
		}

		private static String statusWords(String status) {
			return switch (status) {
				case "away", "idle" -> "Away";
				case "busy", "dnd" -> "Busy";
				default -> "Online";
			};
		}
	}

	/** For the narrator and tests: the parts the strip offers now, in order. */
	public List<Action> actions() {
		return new ArrayList<>(itemActions);
	}

	/** The widget for {@code action}, or null when the strip doesn't offer it (Switch world with nowhere to go). */
	public @Nullable MenuScaled part(Action action) {
		int i = itemActions.indexOf(action);
		return i < 0 ? null : itemParts.get(i);
	}
}
