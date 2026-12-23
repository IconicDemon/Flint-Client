package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.store.ControlSettings;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsEmptyState;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsInk;
import com.flintclient.client.ui.kit.ds.DsLabel;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsPopover;
import com.flintclient.client.ui.kit.ds.DsSearch;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The Mods tab of the 1.0.9 Right Shift menu (r2 ruling): one 40 px header row with "Mods" and "N of M on" at the left, the
 * search and one Filter menu ({@link ModFilterMenu}: Show All, On or Favorites; the Category, Coming soon when this line has mods
 * that don't work yet and Third-party for the profile's other Fabric mods; the Sort) at the right. Then the grid of {@link ModTileView}s across the page's whole
 * width: the same centred container as every tab (at most 1600 px, 32 px gutters), 16 px gaps, 24 px of room under the last row.
 *
 * <p>Favourites (saved, dragged to reorder), search (also typed with nothing focused), the unavailable and server-kept-off states
 * and Coming soon stay. A tile opens its mod's page ({@code menu.openMod}); its pill switches the mod. The order is worked out when
 * the menu opens and when the filter, the search or the sort changes; a switch or a heart changes it only once the pointer has
 * left the grid, so nothing moves under the pointer. Painting allocates nothing. Render thread.
 */
final class ModGridView extends MenuView {
	/** The tiles' least width (224 px) and the gap between them (16 px), in units. */
	static final float MIN_TILE = 112;
	static final float GAP = Ds.S16;
	/** Narrower than this the tiles go compact. */
	private static final float WIDE = 600;
	private static final String[] SORTS = {"Enabled first", "A–Z", "Recommended"};
	private static final int SORT_ON = 0;
	private static final int SORT_NAME = 1;
	/** The sort, kept for the game session (the filters and the search start afresh with each menu). */
	private static int sortChoice = SORT_ON;

	/** The segments: every working mod, the ones enabled, the favorites. */
	private static final int SEG_ALL = 0;
	private static final int SEG_ON = 1;
	private static final int SEG_FAV = 2;
	private static final String[] SEGMENTS = {"All", "On", "Favorites"};

	/** Category kinds. */
	private static final int ANY = 0;
	private static final int GROUP = 1;
	private static final int COMING_SOON = 2;
	/** The profile's other Fabric mods (Third-party: {@link ThirdPartyView}), not Flint's cards. */
	private static final int THIRD_PARTY = 3;

	/** One entry of the Category list: every category, a group of the catalog's categories, Coming soon or Third-party. */
	private record Cat(int kind, String label, Catalog.Category[] in) {
		boolean has(Catalog.Mod mod) {
			for (Catalog.Category c : in) {
				if (mod.in(c)) {
					return true;
				}
			}
			return false;
		}
	}

	private final Catalog catalog;
	private final List<Cat> cats = new ArrayList<>();
	private final List<ModTileView> tiles = new ArrayList<>();
	/** The tiles that pass, in the order shown (remade only when the filter, the search or the sort changes). */
	private final List<ModTileView> shownTiles = new ArrayList<>();
	private final TileGrid grid = new TileGrid();
	private final DsScroll scroll;
	private final ThirdPartyView third = new ThirdPartyView();
	private final DsScroll thirdScroll;
	private final DsButton browse;
	/** The page title, in the one page-title style every Right Shift page uses. */
	private final DsLabel title = new DsLabel(MenuView.PAGE_TITLE, "Mods", DsInk.TEXT);
	private final DsLabel onCount = new DsLabel(DsType.LABEL, "", DsInk.TEXT_3);
	private final String[] catLabels;
	private final DsSearch search;
	/** The one Filter menu: Show, Category and Sort (r2). */
	private final DsButton filter;
	private @Nullable DsPopover filterMenu;
	private @Nullable DsEmptyState empty;
	private final Comparator<ModTileView> byRank = Comparator.comparingInt(t -> t.rank);
	private final Comparator<ModTileView> byName = (a, b) -> a.mod.name().compareToIgnoreCase(b.mod.name());
	private final Comparator<ModTileView> byOrder = Comparator.comparingInt(t -> t.order);

	private int segment = SEG_ALL;
	private int cat = 0;
	private String query = "";
	private boolean searching;
	/** A switch or a heart changed since the order was worked out: it is worked out again once the pointer leaves the grid. */
	private boolean dirty;
	private int onNow = -1;
	private int working;
	/** The compact layout this view was laid out in (a change relayouts the grid). */
	private boolean compactNow;
	/** A tile being dragged to a favourite's place, and how far the pointer took it. */
	@Nullable ModTileView dragged;
	float dragDx;
	float dragDy;

	ModGridView(FlintMenu menu) {
		super(menu);
		this.catalog = menu.catalog();
		int index = 0;
		for (Catalog.Mod m : catalog.cards()) {
			ModTileView tile = new ModTileView(this, m);
			tile.order = index++;
			tiles.add(tile);
			grid.add(tile);
		}
		cats.add(new Cat(ANY, "All categories", new Catalog.Category[0]));
		addGroup("HUD", Catalog.Category.HUD);
		addGroup("Gameplay", Catalog.Category.PVP, Catalog.Category.HYPIXEL);
		addGroup("Visual", Catalog.Category.VISUAL, Catalog.Category.CAMERA, Catalog.Category.WORLD);
		addGroup("Utility", Catalog.Category.UTILITY);
		boolean later = false;
		for (ModTileView t : tiles) {
			later |= !t.works;
		}
		if (later) {
			cats.add(new Cat(COMING_SOON, "Coming soon", new Catalog.Category[0]));
		}
		cats.add(new Cat(THIRD_PARTY, "Third-party", new Catalog.Category[0]));
		catLabels = new String[cats.size()];
		for (int i = 0; i < cats.size(); i++) {
			catLabels[i] = cats.get(i).label();
		}
		scroll = add(new DsScroll(grid));
		thirdScroll = add(new DsScroll(third));
		thirdScroll.setVisible(false);
		// Text only (D40): no icon on the button.
		browse = add(new DsButton("Browse mods", DsButton.Kind.SECONDARY, this::browse));
		browse.setVisible(false);
		add(title);
		add(onCount);
		search = add(new DsSearch("Search mods"));
		search.name("Search mods and settings");
		search.onChange(this::searchFor);
		// Esc in the search: clears it, then (empty) leaves it, so the next Esc goes back or closes.
		search.onEscape(() -> {
			if (!search.text().isEmpty()) {
				search.setText("");
			} else if (screen() != null) {
				screen().focus(null);
			}
		});
		filter = add(new DsButton("Filter", DsButton.Kind.SECONDARY, this::openFilter));
		filter.name("Filter: show, category and sort");
		recount();
		refilter(false);
	}

	/** A Category entry for {@code in}, when this line has a working mod in any of them (an empty filter is a dead end). */
	private void addGroup(String label, Catalog.Category... in) {
		Cat c = new Cat(GROUP, label, in);
		for (ModTileView t : tiles) {
			if (t.works && c.has(t.mod)) {
				cats.add(c);
				return;
			}
		}
	}

	/** Whether a card works in Flint on this line: its module (a group: any member's) can be switched on. */
	static boolean works(Catalog.Mod mod) {
		if (!mod.group()) {
			return ModsPage.works(mod);
		}
		if (mod.unavailable() != null) {
			return false;
		}
		for (ModuleDescriptor m : mod.members()) {
			if (m.status().usable()) {
				return true;
			}
		}
		return false;
	}

	ControlSettings settings() {
		return ControlState.settings();
	}

	boolean compact() {
		return w < WIDE;
	}

	boolean sortingByOn() {
		return sortChoice == SORT_ON && !searching;
	}

	boolean searching() {
		return searching;
	}

	// ---- filters, search, sort

	private Cat currentCat() {
		return cats.get(Math.max(0, Math.min(cats.size() - 1, cat)));
	}

	private void pickSegment(int index) {
		if (index != segment) {
			segment = index;
			refilter(true);
		}
	}

	private void pickCategory(int index) {
		if (index != cat) {
			cat = index;
			refilter(true);
		}
	}

	/** The tiles measure again (their layout changed: the icon plate on or off). */
	void retile() {
		grid.invalidate();
		invalidate();
	}

	/**
	 * Picks the filter called {@code label}: "All" (every mod, every category), "Enabled", "Favorites", a category ("HUD",
	 * "Gameplay"), "Coming soon", or "Third-party" ("Installed" too); false when there is none. QA tours (MenuQa).
	 */
	boolean selectNamed(String label) {
		String l = label.trim();
		if (l.equalsIgnoreCase("All")) {
			segment = SEG_ALL;
			cat = 0;
			refilter(true);
			return true;
		}
		for (int i = 0; i < SEGMENTS.length; i++) {
			if (SEGMENTS[i].equalsIgnoreCase(l) || (i == SEG_FAV && l.equalsIgnoreCase("Favourites")) || (i == SEG_ON && l.equalsIgnoreCase("Enabled"))) {
				pickSegment(i);
				return true;
			}
		}
		boolean installed = l.equalsIgnoreCase("Installed") || l.equalsIgnoreCase("Third-party mods");
		for (int i = 0; i < cats.size(); i++) {
			Cat c = cats.get(i);
			if (c.label().equalsIgnoreCase(l) || (installed && c.kind() == THIRD_PARTY)) {
				pickCategory(i);
				return true;
			}
		}
		return false;
	}

	private void searchFor(String text) {
		String q = text == null ? "" : text;
		if (q.trim().equals(query.trim())) {
			query = q;
			return;
		}
		query = q;
		refilter(true);
	}

	/** Works out which tiles pass and their order; {@code toTop} scrolls the grid back to its start. */
	void refilter(boolean toTop) {
		dirty = false;
		String[] words = SearchMatch.query(query);
		searching = words.length > 0;
		Cat c = currentCat();
		ControlSettings settings = ControlState.settings();
		shownTiles.clear();
		boolean thirdParty = c.kind() == THIRD_PARTY;
		if (thirdParty != (thirdScroll.visible())) {
			showThirdParty(thirdParty);
		}
		for (ModTileView t : tiles) {
			boolean pass = !thirdParty && t.works != (c.kind() == COMING_SOON);
			if (pass && c.kind() == GROUP) {
				pass = c.has(t.mod);
			}
			if (pass && segment == SEG_ON) {
				pass = t.on();
			} else if (pass && segment == SEG_FAV) {
				pass = settings.isFavorite(t.mod.favoriteKey());
			}
			if (pass && searching) {
				t.rank = t.match.rank(words);
				pass = t.rank != SearchMatch.NONE;
			}
			t.setVisible(pass);
			if (pass) {
				t.onWhenSorted = t.on();
				shownTiles.add(t);
			}
		}
		// Recommended: the catalog's order with the favourites first in their own (saved) order, as today's grid.
		List<String> favourites = settings.favorites();
		for (ModTileView t : shownTiles) {
			int fav = favourites.indexOf(t.mod.favoriteKey());
			t.favouriteAt = fav < 0 ? Integer.MAX_VALUE : fav;
		}
		shownTiles.sort(byOrder);
		shownTiles.sort(Comparator.comparingInt(t -> t.favouriteAt));
		if (searching) {
			shownTiles.sort(byRank);
		} else if (sortChoice == SORT_NAME) {
			shownTiles.sort(byName);
		} else if (sortChoice == SORT_ON) {
			shownTiles.sort((a, b) -> Boolean.compare(b.onWhenSorted, a.onWhenSorted));
		}
		updateEmpty(c);
		grid.invalidate();
		invalidate();
		if (toTop) {
			scroll.scrollToTop();
		}
	}

	/** Every mod, every category, no search. */
	private void showAll() {
		segment = SEG_ALL;
		cat = 0;
		if (!search.text().isEmpty()) {
			search.setText("");
		}
		refilter(true);
	}

	/** Nothing passes: says why, with the way on (clear the search, show all mods). Text only: no decorative icon. */
	private void updateEmpty(Cat c) {
		if (empty != null) {
			remove(empty);
			empty = null;
		}
		boolean thirdParty = c.kind() == THIRD_PARTY;
		if (thirdParty ? third.count() > 0 : !shownTiles.isEmpty()) {
			return;
		}
		DsEmptyState e;
		if (thirdParty) {
			e = new DsEmptyState(null, "No other mods in this profile",
				com.flintclient.client.platform.MenuHost.libraryOffered() ? "Mods you add from the Flint app's Library show here."
					: "Open the Flint app to browse mods.").action("Browse mods", this::browse);
		} else if (searching) {
			e = new DsEmptyState(null, "No mod matches “" + query.trim() + "”",
				"Check the spelling or try a shorter word, such as “zoom”, “fps” or “chat”.").action("Clear search", () -> search.setText(""));
		} else if (segment == SEG_FAV) {
			e = new DsEmptyState(null, "No favorites yet", "Press the heart on a mod to keep it here and first in All.").action("Show all mods",
				this::showAll);
		} else if (segment == SEG_ON) {
			e = new DsEmptyState(null, "No mods are on", "Turn one on with the switch on its tile.").action("Show all mods", this::showAll);
		} else {
			e = new DsEmptyState(null, "Nothing here yet", null).action("Show all mods", this::showAll);
		}
		empty = add(e);
		invalidate();
	}

	/** "N of M enabled" (or the third-party count): made again only when a number changed (a switch, a profile). */
	void recount() {
		int all = 0;
		int on = 0;
		for (ModTileView t : tiles) {
			if (!t.works) {
				continue;
			}
			all++;
			if (t.on()) {
				on++;
			}
		}
		if (currentCat().kind() == THIRD_PARTY) {
			onNow = -1;
			int bad = ThirdPartyMods.notCompatible();
			onCount.setText(third.count() + " installed" + (bad > 0 ? " · " + bad + " not compatible" : ""));
			invalidate();
		} else if (on != onNow || all != working) {
			onNow = on;
			working = all;
			onCount.setText(on + " of " + all + " on");
			invalidate();
		}
	}

	/**
	 * A tile's state pill or heart changed: the count follows at once; the order (and which tiles Enabled or Favorites shows) is
	 * worked out again once the pointer has left the grid, so nothing moves under it.
	 */
	void changed(boolean favourite) {
		recount();
		// A switch never moves a tile while the grid is on screen (owner 12-22: the re-sort read as a jump): "on first" is applied
		// the next time the menu opens or the search, filter or sort changes. Only a heart, or the "On" filter (a mod switched off
		// leaves it), changes what is shown, once the pointer is off the grid.
		dirty |= favourite || segment == SEG_ON;
	}

	/** {@code dragged} was let go over {@code target}: it takes the target's place among the favourites. */
	void dropFavourite(ModTileView dragged, @Nullable ModTileView target) {
		ControlSettings settings = ControlState.settings();
		if (target == null || target == dragged || !settings.isFavorite(dragged.mod.favoriteKey()) || !settings.isFavorite(target.mod.favoriteKey())) {
			return;
		}
		settings.moveFavorite(dragged.mod.favoriteKey(), settings.favorites().indexOf(target.mod.favoriteKey()));
		refilter(false);
	}

	/** Whether ({@code mx}, {@code my}) is inside the grid's scroll area. */
	boolean inGrid(float mx, float my) {
		return scroll.containsPoint(mx, my);
	}

	/** The shown tile under the pointer other than {@code except}, or null. */
	@Nullable ModTileView tileAt(float mx, float my, ModTileView except) {
		for (ModTileView t : shownTiles) {
			if (t != except && t.containsPoint(mx, my)) {
				return t;
			}
		}
		return null;
	}

	// ---- third-party mods

	/** Shows the installed mods in place of the grid (or the grid again): Browse mods takes the search and Sort's place. */
	private void showThirdParty(boolean on) {
		thirdScroll.setVisible(on);
		scroll.setVisible(!on);
		browse.setVisible(on);
		onNow = -1;
		working = -1;
		recount();
		invalidate();
	}

	/** The Flint app's Library (Modrinth and CurseForge, for this profile) in a window over the menu; without the app, why not. */
	private void browse() {
		if (com.flintclient.client.platform.MenuHost.libraryOffered()) {
			menu.openOver(new FlintLibraryScreen(menu));
		} else {
			menu.toasts().show(DsIcon.INFO_CIRCLE, "Open the Flint app to browse mods");
		}
	}

	// ---- the Filter menu

	/** Opens the Filter menu under its button: Show, Category, Sort; a pick applies at once and the menu stays open. */
	private void openFilter() {
		com.flintclient.client.ui.kit.KitScreen s = screen();
		if (s == null) {
			return;
		}
		if (filterMenu != null) {
			filterMenu.close();
			filterMenu = null;
			return;
		}
		ModFilterMenu m = new ModFilterMenu()
			.section("Show", SEGMENTS, () -> segment, this::pickSegment)
			.section("Category", catLabels, () -> cat, this::pickCategory)
			.section("Sort", SORTS, () -> sortChoice, i -> {
				if (i != sortChoice) {
					sortChoice = i;
					refilter(true);
				}
			});
		// In a scroll, so on a short window it opens under the button inside the page and scrolls (never over the top bar).
		com.flintclient.client.ui.kit.ScrollView list = new com.flintclient.client.ui.kit.ScrollView(m) {
			@Override
			public float prefHeight(float width) {
				return m.prefHeight(width);
			}
		}.flatBar(com.flintclient.client.ui.kit.ds.DsTheme.LINE_FOCUS, com.flintclient.client.ui.kit.ScrollView.GUTTER, 12);
		DsPopover pop = new DsPopover(filter, list, ModFilterMenu.WIDTH).alignEnd();
		pop.onClose(() -> filterMenu = null);
		filterMenu = pop;
		pop.open(s);
	}

	// ---- MenuView

	@Override
	void shown() {
		recount();
		// Sorted afresh each time the menu opens (D24).
		refilter(false);
	}

	@Override
	boolean back() {
		if (dragged != null) {
			dragged = null;
			return true;
		}
		if (!query.isEmpty()) {
			search.setText("");
			return true;
		}
		return false;
	}

	@Override
	boolean focusSearch() {
		if (screen() != null && search.visible()) {
			screen().focus(search);
		}
		return true;
	}

	@Override
	boolean typeToSearch(int codepoint) {
		if (!Character.isLetterOrDigit(codepoint) || !search.visible()) {
			return false;
		}
		focusSearch();
		return search.charTyped(codepoint);
	}

	@Override
	FlintMenu.Tab tab() {
		return FlintMenu.Tab.MODS;
	}

	// ---- layout

	@Override
	protected void layout() {
		boolean compact = compact();
		if (compact != compactNow) {
			compactNow = compact;
			grid.invalidate();
		}
		float width = containerWidth();
		float left = containerLeft();
		float right = left + width;
		float top = y + (h < 300 ? Ds.S16 : Ds.S32);
		boolean thirdParty = currentCat().kind() == THIRD_PARTY;
		search.setVisible(!thirdParty);
		// One row (r2): "Mods" and "N of M on" at the left; the search (160 units, 320 px at 1080p) and Filter at the right
		// (Third-party: Browse mods in the search's place). On a narrow window the search shrinks, then the count gives way.
		float rh = Math.max(Ds.H_MD, title.prefHeight(width));
		float tw = title.prefWidth();
		title.setBounds(left, top, tw, rh);
		int n = (segment != SEG_ALL ? 1 : 0) + (cat != 0 ? 1 : 0);
		String label = n == 0 ? "Filter" : "Filter · " + n;
		if (!label.equals(filter.label())) {
			filter.setLabel(label);
		}
		float fw = filter.prefWidth();
		float ch = Ds.H_MD;
		float cy = top + (rh - ch) / 2;
		filter.setBounds(right - fw, cy, fw, ch);
		float countX = left + tw + Ds.S12;
		float cw = onCount.prefWidth();
		float searchW = Math.max(0, Math.min(160, filter.x() - Ds.S8 - (countX + cw + Ds.S16)));
		if (searchW < 100) {
			searchW = Math.max(0, Math.min(160, filter.x() - Ds.S8 - (countX + Ds.S16)));
		}
		search.setBounds(filter.x() - Ds.S8 - searchW, cy, searchW, ch);
		float bw = browse.prefWidth();
		browse.setBounds(filter.x() - Ds.S8 - bw, cy, bw, ch);
		float countRoom = (thirdParty ? browse.x() : search.x()) - Ds.S16 - countX;
		onCount.setVisible(countRoom >= cw);
		float lh = DsType.lineHeight(DsType.LABEL);
		// The count on the title's baseline side: centred with the title's lower half.
		onCount.setBounds(countX, top + rh / 2 - lh / 2 + Ds.S4 / 2, Math.max(0, Math.min(cw, countRoom)), lh);
		float gridTop = top + rh + Ds.S16;
		// The grid: tiles from the container's left edge to its right edge; the scroll view keeps a little room at the left and
		// top for a lifted tile's edge and the focus ring, and its bar's strip past the right edge, so a long list never reflows.
		float inset = Ds.S4;
		float viewW = width + inset + DsScroll.GUTTER;
		float viewH = Math.max(0, y + h - gridTop + inset);
		grid.padding = inset;
		grid.areaW = width;
		scroll.setBounds(left - inset, gridTop - inset, viewW, viewH);
		thirdScroll.setBounds(left - inset, gridTop - inset, viewW, viewH);
		if (empty != null) {
			float ew = Math.min(Ds.CONTENT_W / 2, width);
			float eh = empty.prefHeight(ew);
			empty.setBounds(left + (width - ew) / 2, gridTop + Math.min(Ds.S64, Math.max(0, (y + h - gridTop - eh) / 3)), ew, eh);
		}
	}

	@Override
	protected void paint(Canvas c) {
		if (currentCat().kind() == THIRD_PARTY) {
			return;
		}
		// The count follows switches made elsewhere while the menu is open (a key bind, the mod's page): cheap, no allocation
		// unless a number changed.
		int on = 0;
		for (ModTileView t : tiles) {
			if (t.works && t.on()) {
				on++;
			}
		}
		if (on != onNow) {
			recount();
			dirty |= segment == SEG_ON;
		}
		// A switch or a heart changed the order: worked out again once the pointer is off the grid (D24).
		if (dirty && dragged == null) {
			KitScreen s = screen();
			if (s == null || !inGrid(s.mouseX(), s.mouseY())) {
				refilter(false);
			}
		}
	}

	/** The tiles in rows across the container; the dragged tile is drawn last, over the others, where the pointer holds it. */
	private final class TileGrid extends Node {
		float padding;
		/** The tiles' row width (the container's), whatever room the scroll view gives: the grid never reflows when it scrolls. */
		float areaW;

		private float inner(float width) {
			return areaW > 0 ? areaW : width - 2 * padding;
		}

		private int columns(float width) {
			return Math.max(1, (int) Math.floor((inner(width) + GAP) / (MIN_TILE + GAP)));
		}

		private float tileW(float width, int cols) {
			return (inner(width) - (cols - 1) * GAP) / cols;
		}

		/** One height for every tile: what the tallest content needs, never past the design's. */
		private float tileH(float tw) {
			// What the tallest content needs: a two-line name grows the row, nothing clips.
			float need = 0;
			for (ModTileView t : shownTiles) {
				need = Math.max(need, t.contentHeight(tw));
			}
			return need <= 0 ? ModTileView.HEIGHT : need;
		}

		@Override
		public float prefHeight(float width) {
			int cols = columns(width);
			int rows = (shownTiles.size() + cols - 1) / cols;
			// 24 px of room under the last row (D31).
			return rows == 0 ? 0 : padding + rows * tileH(tileW(width, cols)) + (rows - 1) * GAP + Ds.S24;
		}

		@Override
		protected void layout() {
			int cols = columns(w);
			float tw = tileW(w, cols);
			float th = tileH(tw);
			int n = shownTiles.size();
			// One tile width for the whole grid; a short last row stays short, from the left (checklist 12: no ragged rows of
			// another width, review 12-22).
			for (int i = 0; i < n; i++) {
				int col = i % cols;
				int row = i / cols;
				shownTiles.get(i).setBounds(x + padding + col * (tw + GAP), y + padding + row * (th + GAP), tw, th);
			}
		}

		@Override
		protected void paintChildren(Canvas c) {
			ModTileView held = dragged;
			for (int i = 0; i < childCount(); i++) {
				Node child = child(i);
				if (child.visible() && child != held) {
					paintChild(c, child);
				}
			}
			if (held != null && held.visible()) {
				c.pushOffset(Math.round(dragDx * c.unitScale()), Math.round(dragDy * c.unitScale()));
				try {
					paintChild(c, held);
				} finally {
					c.popOffset();
				}
			}
		}
	}
}
