package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.platform.HudData;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsInk;
import com.flintclient.client.ui.kit.ds.DsLabel;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;

/**
 * The Right Shift menu's Home (r2 ruling, 12-20): no greeting, no date line. From the top, in the page's one container (the same
 * left edge as Mods and Settings):
 * <ol>
 * <li>"Now playing", one 48 px row: the server (or, in single-player, the world) by name, then muted ping · version; "All mods"
 * at its end.</li>
 * <li>Your pinned mods as the Mods grid's own tiles, one row of up to six (favorites first, then the ones you have on).</li>
 * <li>Three cards, a third of the row each, as tall as the room allows (360 to 520 px at 1080p): Cosmetics, then two of the
 * cards that have something real to show (the Store's featured item, Daily reward, your friends, your packs), and where fewer
 * do, Your HUD (the live layout in miniature) and Performance (FPS and the frame limits), which always do. The row is never
 * short of a card.</li>
 * </ol>
 * Cards rise in one after another (160 ms, 30 ms apart, as one layer with their content); none move under reduced motion. Render
 * thread.
 */
final class HomeView extends MenuView {
	private static final int PINNED = 6;
	/** The cards after Cosmetics. */
	private static final int MORE = 2;
	/** The cards row's height range: 360 to 520 px at 1080p. */
	private static final float CARD_MIN = 180;
	private static final float CARD_MAX = 260;
	/** The Now playing row: 48 px at 1080p. */
	private static final float NOW_H = 24;
	/** How far (ms) the cards' rise is along on Home's first frame, as the screen's own opening (DsScreen.OPEN_LEAD). */
	private static final int CARD_LEAD = 10;

	private final DsLabel nowName = new DsLabel(DsType.TITLE, "", DsInk.TEXT);
	private final DsLabel nowMeta = new DsLabel(DsType.LABEL, "", DsInk.TEXT_3);
	private final DsButton allMods;
	private final List<ModTileView> pinned = new ArrayList<>();
	private final HomeTiles.Tile cosmetics;
	/** The other cards in order of preference; {@link #chosen} holds the ones shown after Cosmetics. */
	private final List<HomeTiles.Tile> cards = new ArrayList<>();
	/** The cards that always have something to show, filling the row where fewer of {@link #cards} are ready. */
	private final List<HomeTiles.Tile> always = new ArrayList<>();
	private final List<HomeTiles.Tile> chosen = new ArrayList<>(MORE);
	/** When the view was last shown, for its entrance. */
	private long shownAt;

	HomeView(FlintMenu menu) {
		super(menu);
		add(nowName);
		add(nowMeta);
		// Text only, at the end of the Now playing row.
		allMods = add(new DsButton("All mods", DsButton.Kind.GHOST, menu::showMods).size(DsButton.Size.SM));
		cosmetics = add(new HomeTiles.CosmeticsTile(menu::openCosmetics));
		cards.add(add(new HomeTiles.StoreTile(menu::openStore)));
		cards.add(add(new HomeTiles.RewardTile(() -> menu.openOver(new DailyRewardsScreen(menu)))));
		cards.add(add(new HomeTiles.SocialTile(menu::openSocial)));
		cards.add(add(new HomeTiles.LibraryTile(() -> menu.openOver(new FlintLibraryScreen(menu)))));
		always.add(add(new HomeTiles.HudTile(menu::openHudEditor, menu::catalog)));
		always.add(add(new HomeTiles.PerfTile(() -> menu.showSettings(SettingsView.PERFORMANCE))));
		for (HomeTiles.Tile t : cards) {
			t.setVisible(false);
		}
		for (HomeTiles.Tile t : always) {
			t.setVisible(false);
		}
	}

	@Override
	void shown() {
		shownAt = com.flintclient.client.platform.Clock.millis();
		refreshNow();
		rebuildPinned();
		cosmetics.shown();
		for (HomeTiles.Tile t : cards) {
			t.shown();
		}
		for (HomeTiles.Tile t : always) {
			t.shown();
		}
		choose();
		invalidate();
	}

	@Override
	FlintMenu.Tab tab() {
		return FlintMenu.Tab.HOME;
	}

	/** Where you play: the server's name (or address) with its ping, or the single-player world; the version once. */
	private void refreshNow() {
		String version = "Minecraft " + com.flintclient.client.platform.MenuHost.minecraftVersion();
		String name;
		String meta;
		if (!HudData.inWorld()) {
			name = "Not in a world";
			meta = version;
		} else if (HudData.multiplayer()) {
			String server = com.flintclient.client.control.feature.ServerRules.serverName();
			if (server == null) {
				server = HudData.serverAddress();
			}
			name = server == null || server.isBlank() ? "Multiplayer" : server;
			meta = (HudData.latencyKnown() ? HudData.latencyMillis() + " ms · " : "") + version;
		} else {
			String world;
			try {
				world = com.flintclient.client.platform.WorldHost.worldName();
			} catch (RuntimeException | LinkageError e) {
				world = null;
			}
			name = world == null || world.isBlank() ? "Singleplayer" : world;
			meta = "Singleplayer · " + version;
		}
		nowName.setText(name);
		nowMeta.setText(meta);
	}

	/** The cards after Cosmetics: the first two with real content; true when that changed. */
	private boolean choose() {
		List<HomeTiles.Tile> want = new ArrayList<>(MORE);
		for (HomeTiles.Tile t : cards) {
			if (want.size() < MORE && t.ready()) {
				want.add(t);
			}
		}
		// Fewer ready: Your HUD, then Performance, which always have something real to show.
		for (HomeTiles.Tile t : always) {
			if (want.size() < MORE) {
				want.add(t);
			}
		}
		if (want.equals(chosen)) {
			return false;
		}
		chosen.clear();
		chosen.addAll(want);
		for (HomeTiles.Tile t : cards) {
			t.setVisible(chosen.contains(t));
		}
		for (HomeTiles.Tile t : always) {
			t.setVisible(chosen.contains(t));
		}
		return true;
	}

	/** Your favourite mods first (their saved order), then the ones you have on, then the grid's first: six that work here. */
	private void rebuildPinned() {
		for (ModTileView t : pinned) {
			remove(t);
		}
		pinned.clear();
		ModGridView grid = menu.grid();
		Catalog catalog = menu.catalog();
		List<Catalog.Mod> picked = new ArrayList<>();
		for (String key : ControlState.settings().favorites()) {
			Catalog.Mod m = catalog.favorite(key);
			if (m != null && !picked.contains(m) && ModGridView.works(m)) {
				picked.add(m);
			}
		}
		for (int pass = 0; pass < 2 && picked.size() < PINNED; pass++) {
			for (Catalog.Mod m : catalog.cards()) {
				if (picked.size() >= PINNED) {
					break;
				}
				if (!picked.contains(m) && ModGridView.works(m) && (pass == 1 || on(m))) {
					picked.add(m);
				}
			}
		}
		for (int i = 0; i < picked.size() && i < PINNED; i++) {
			pinned.add(add(new ModTileView(grid, picked.get(i)).onHome()));
		}
	}

	static boolean on(Catalog.Mod mod) {
		if (mod.group()) {
			return mod.membersOn() > 0;
		}
		ModuleDescriptor m = mod.module();
		return m != null && ControlState.layout().module(m).enabled();
	}

	@Override
	protected void layout() {
		float width = containerWidth();
		float left = containerLeft();
		float at = y + (h < 300 ? Ds.S16 : Ds.S32);
		// Now playing: the name and its muted line on one row, "All mods" at its end.
		float linkW = allMods.prefWidth();
		// Its label's ink (not the ghost button's padding) ends on the frame's right edge, as the tiles under it do.
		allMods.setBounds(left + width - linkW + Ds.S12, at + (NOW_H - Ds.H_SM) / 2, linkW, Ds.H_SM);
		float nameH = DsType.lineHeight(DsType.TITLE);
		float nw = Math.min(nowName.prefWidth(), Math.max(0, allMods.x() - Ds.S16 - left));
		nowName.setBounds(left, at + (NOW_H - nameH) / 2, nw, nameH);
		float mx = left + nw + Ds.S12;
		float metaH = DsType.lineHeight(DsType.LABEL);
		float mw = Math.min(nowMeta.prefWidth(), Math.max(0, allMods.x() - Ds.S16 - mx));
		nowMeta.setVisible(mw >= nowMeta.prefWidth());
		nowMeta.setBounds(mx, at + (NOW_H - metaH) / 2 + 1, mw, metaH);
		at += NOW_H + Ds.S16;
		// The pinned tiles: the grid's own columns (as many as fit at its least width, six at most), one row.
		int cols = Math.max(1, Math.min(PINNED, (int) Math.floor((width + ModGridView.GAP) / (ModGridView.MIN_TILE + ModGridView.GAP))));
		float tw = (width - (cols - 1) * ModGridView.GAP) / cols;
		float th = 0;
		for (int i = 0; i < pinned.size() && i < cols; i++) {
			th = Math.max(th, pinned.get(i).contentHeight(tw));
		}
		for (int i = 0; i < pinned.size(); i++) {
			ModTileView t = pinned.get(i);
			t.setVisible(i < cols);
			if (i < cols) {
				t.setBounds(left + i * (tw + ModGridView.GAP), at, tw, th);
			}
		}
		if (!pinned.isEmpty()) {
			at += th + Ds.S16;
		}
		// The cards: three, a third of the row each, as tall as the room allows between 360 and 520 px (at 1080p); a short window
		// takes what there is.
		float room = y + h - Ds.S24 - at;
		float ch = room >= CARD_MIN ? Math.min(CARD_MAX, room) : Math.max(Math.min(100, room), room);
		int n = 1 + chosen.size();
		float each = (width - (n - 1) * ModGridView.GAP) / n;
		cosmetics.setBounds(left, at, each, ch);
		for (int i = 0; i < chosen.size(); i++) {
			chosen.get(i).setVisible(true);
			chosen.get(i).setBounds(left + (i + 1) * (each + ModGridView.GAP), at, each, ch);
		}
	}

	@Override
	protected void paint(Canvas c) {
		// A card's content arriving (the Store's art, today's rewards, friends signing in) brings it in, up to two.
		if (choose()) {
			invalidate();
		}
	}

	@Override
	protected void paintChildren(Canvas c) {
		// The kit's card opening: the head (Now playing, the pinned tiles), then each card, 7 ms apart, rising 4 units; a card under
		// the pointer lifts 2 px. Nothing moves under reduced motion. The cards fade only with the screen or page they are on
		// (its opening or page change, its game pictures with it): a staggered fade of their own multiplied the opening's
		// first-frame third down to nothing, so the press frame showed an empty menu (review 12-22, round 3).
		long since = com.flintclient.client.platform.Clock.millis() - shownAt + CARD_LEAD;
		for (int i = 0; i < childCount(); i++) {
			Node child = child(i);
			if (!child.visible()) {
				continue;
			}
			int step = child == cosmetics ? 1 : child instanceof HomeTiles.Tile t ? 2 + Math.max(0, chosen.indexOf(t)) : 0;
			float p = DsMotion.cardProgress(since, step);
			float rise = DsMotion.rise(DsMotion.easeOut(p));
			float lift = child instanceof HomeTiles.Tile lifted && !DsMotion.reduced() ? lifted.lift() : 0;
			c.pushOffset(0, Math.round((rise - lift) * c.unitScale()));
			try {
				paintChild(c, child);
			} finally {
				c.popOffset();
			}
		}
	}
}
