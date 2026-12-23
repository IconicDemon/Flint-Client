package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.KeySetting;
import com.flintclient.client.control.model.MenuTheme;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.VideoOptions;
import com.flintclient.client.control.model.mods.LookMods;
import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.client.control.store.ControlSettings;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Column;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsDropdown;
import com.flintclient.client.ui.kit.ds.DsEmptyState;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsInk;
import com.flintclient.client.ui.kit.ds.DsLabel;
import com.flintclient.client.ui.kit.ds.DsListRow;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsSearch;
import com.flintclient.client.ui.kit.ds.DsSection;
import com.flintclient.client.ui.kit.ds.DsSlider;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsToggle;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * The Settings tab of the 1.0.9 Right Shift menu (r2 review, 12-20): in the page frame every tab shares (the Mods grid's left edge
 * and width, {@link MenuView#containerLeft}), at the left the search ("Search", Ctrl F) and the nav, six places, text
 * only and never nested: General, Controls, Interface, HUD, Graphics (Performance included) and Privacy & data; at the right the
 * open group's title and its sections, each a card of rows. No version line (Home's Now playing says it once).
 *
 * <p>The groups gather the catalog's sections (what this Minecraft line runs, nothing else) by what they are about: Controls the
 * keys (the next-profile key too), Interface the menu, its sounds, the screens and the notifications, HUD the HUD and the
 * profile's HUD look, Graphics the graphics then the performance sections, Privacy & data privacy, folders and the profile in use
 * (switch here; Manage profiles opens the profiles page). Everything else is General. Theme, Profiles and Waypoints are today's
 * pages hosted in the column, reached from their rows (Interface › Menu › Theme, Privacy & data › Profiles, General › Servers and
 * worlds); the nav marks the group they belong to. Settings that a top-bar tab owns (the Cosmetics and Social service pages) are
 * not a Settings page. The search finds rows across every group and shows them as working rows under "Group › Section"; nothing
 * found says so and offers to clear it. Old page keys still land: "performance" opens Graphics at its first performance section.
 *
 * <p>A page shows one row per thing the player changes: one GUI scale (Minecraft's, or the profile's own while that is on), one
 * Dark Minecraft menus switch with one key, a toggle key's notice only once a key is set. The catalog keeps every setting; the
 * view leaves out or folds the ones that would say the same thing twice.
 *
 * <p>No row runs past the panel's edge (bug 5): the column gives each row its exact width, and every row (the shared
 * {@link RowFactory}'s kit rows) clamps its control to the row and gives the label the rest, never letting it run under the
 * control. Render thread.
 */
final class SettingsView extends MenuView implements Host {
	static final String GENERAL = "general";
	static final String CONTROLS = "controls";
	static final String INTERFACE = "interface";
	static final String HUD = "hud";
	static final String GRAPHICS = "graphics";
	static final String PRIVACY = "privacy";
	/** The catalog's performance page: its sections are under Graphics (the old key opens Graphics there). */
	static final String PERFORMANCE = "performance";
	static final String THEME = "theme";
	static final String WAYPOINTS = "waypoints";
	static final String PROFILES = "profiles";
	/** Catalog pages a top-bar tab owns: never a Settings page. */
	private static final List<String> TAB_PAGES = List.of("cosmetic", "social");
	/** At most this many rows answer a search (the rest: type more). */
	private static final int MAX_HITS = 40;
	/** The selected nav place's mark: 3 × 16 px at 1080p, 4 px in from the place's left edge (the mods sidebar's). */
	private static final float MARK_W = 1.5F;
	private static final float MARK_H = 8;
	private static final float MARK_INSET = 2;

	/** One place: a group of the catalog's sections (the nav's six) or a hosted page (Theme, Profiles, Waypoints: sections null). */
	private record Entry(String key, String name, @Nullable List<Catalog.Section> sections) {
	}

	/** A row the search can find: its page, its section's title and the row itself, with its words made once. */
	private record Hit(Entry entry, String section, Catalog.Row row, SearchMatch match) {
	}

	/** A row shown only while {@code when} holds (checked each frame). */
	private record Shown(Node row, BooleanSupplier when) {
	}

	/** The nav's places: the groups this line has, in order. */
	private final List<Entry> entries = new ArrayList<>();
	/** Hosted pages, reached from their rows (not places in the nav). */
	private final Entry waypoints = new Entry(WAYPOINTS, "Waypoints", null);
	private final Entry theme = new Entry(THEME, "Theme", null);
	private final Entry profiles = new Entry(PROFILES, "Profiles", null);
	/** The catalog's own rows for Theme (Dark Minecraft menus), shown after the themes; null if this line has none. */
	private final Catalog.@Nullable Page themePage;
	/** The next-profile key (General › Profiles' rows that aren't links): shown with the other keys on Controls. */
	private final List<Catalog.Row> profileKeys = new ArrayList<>();
	/** The first performance section's title (the old "performance" key scrolls Graphics to it), or null. */
	private @Nullable String performanceFirst;
	/** A section to scroll to once the open group is laid out (an old page key, a mod switched on a settings row), or null. */
	private @Nullable String pendingSection;
	private final List<Hit> index = new ArrayList<>();
	private final DsSearch search;
	private final List<NavItem> nav = new ArrayList<>();
	/** The nav's places (the nav never scrolls on its own: six places fit 854 × 480). */
	private final NavColumn navColumn = new NavColumn();
	private final DsScroll navScroll;
	private final DsLabel title = new DsLabel(MenuView.PAGE_TITLE, "", DsInk.TEXT);
	/** Privacy & data › Profiles' picker: the profile in use (its last option, "Manage profiles", opens the profiles page). */
	private final DsDropdown profilePicker = new DsDropdown(new String[] {"Default"}, 0, this::pickProfile);
	private final List<String> profileIds = new ArrayList<>();
	private final Column body = new Column(Ds.S32);
	private final DsScroll scroll;
	/** The page a nav click left: its sections and title, fading out under the new page (DsMotion.PAGE_OUT_FROM to 0; unused at 0). */
	private final Column ghostBody = new Column(Ds.S32);
	private final DsScroll ghostScroll;
	private final DsLabel ghostTitle = new DsLabel(MenuView.PAGE_TITLE, "", DsInk.TEXT);
	private final DsMotion.Tween ghostOut = new DsMotion.Tween(0).cubic();
	/** The shared pickers (colors, lists), over the whole view while one is open. */
	private final ColorPicker picker;
	private final ListPicker lists;
	/** The open page's sections, in order (the nav's links scroll to them). */
	private final List<Node> anchors = new ArrayList<>();
	/** The sections' titles, as {@link #anchors}. */
	private final List<String> anchorTitles = new ArrayList<>();
	/** The open page's rows that come and go (a toggle key's notice, the GUI scale in use). */
	private final List<Shown> conditional = new ArrayList<>();
	private final DsMotion.Tween enter = new DsMotion.Tween(0).cubic();
	/** The nav's highlight, by item index, gliding to the open page over DsMotion.markMillis (-1: none yet). */
	private final DsMotion.Tween navMark = new DsMotion.Tween(-1).cubic();
	private Entry current;
	/** Theme, Waypoints or Profiles: today's page, in the column. */
	private @Nullable Node hosted;
	private String query = "";
	/** Whether Dark Minecraft menus is showing (its shade, accent and hotbar rows show only then); null: no such switch. */
	private @Nullable BooleanSupplier darkOn;

	SettingsView(FlintMenu menu, @Nullable String pageKey) {
		super(menu);
		Catalog catalog = menu.catalog();
		Catalog.Page themeRows = null;
		java.util.Map<String, List<Catalog.Section>> groups = new java.util.LinkedHashMap<>();
		for (String key : List.of(GENERAL, CONTROLS, INTERFACE, HUD, GRAPHICS, PRIVACY)) {
			groups.put(key, new ArrayList<>());
		}
		List<Catalog.Section> performance = new ArrayList<>();
		for (Catalog.Page p : catalog.pages()) {
			// A page Flint can't offer (it needs another company's service) isn't listed, nor one a top-bar tab owns. The catalog's
			// Theme rows (Dark Mode's) go under the themes on Theme.
			if (p.unavailable() != null || p.sections().isEmpty() || TAB_PAGES.contains(p.key())) {
				continue;
			}
			if (p.key().equals(THEME)) {
				themeRows = p;
			} else if (p.key().equals(PERFORMANCE)) {
				performance.addAll(p.sections());
			} else if (p.key().equals(GRAPHICS)) {
				groups.get(GRAPHICS).addAll(p.sections());
			} else {
				for (Catalog.Section s : p.sections()) {
					if (p.key().equals(GENERAL) && s.title().equals("Profiles")) {
						// Its links (Manage profiles) go with the picker on Privacy & data, its key with the other keys.
						List<Catalog.Row> links = new ArrayList<>();
						for (Catalog.Row r : s.rows()) {
							(r.action() == null ? profileKeys : links).add(r);
						}
						groups.get(PRIVACY).add(new Catalog.Section(s.title(), links));
						continue;
					}
					groups.get(p.key().equals(GENERAL) ? groupOf(s.title()) : GENERAL).add(s);
				}
			}
		}
		if (!performance.isEmpty()) {
			performanceFirst = performance.get(0).title();
			groups.get(GRAPHICS).addAll(performance);
		}
		if (groups.get(PRIVACY).stream().noneMatch(s -> s.title().equals("Profiles"))) {
			groups.get(PRIVACY).add(new Catalog.Section("Profiles", List.of()));
		}
		if (!profileKeys.isEmpty() && groups.get(CONTROLS).isEmpty()) {
			groups.get(CONTROLS).add(new Catalog.Section("Keys", List.of()));
		}
		for (var g : groups.entrySet()) {
			if (!g.getValue().isEmpty()) {
				entries.add(new Entry(g.getKey(), groupName(g.getKey()), g.getValue()));
			}
		}
		this.themePage = themeRows;
		profilePicker.name("Profile in use");
		buildIndex();

		search = add(new DsSearch("Search"));
		search.shortcutHint("Ctrl F");
		search.onChange(this::searchFor);
		// Esc in the search: clears it, then (empty) leaves it, so the next Esc goes back or closes.
		search.onEscape(() -> {
			if (!search.text().isEmpty()) {
				search.setText("");
			} else if (screen() != null) {
				screen().focus(null);
			}
		});
		for (Entry e : entries) {
			nav.add(navColumn.add(new NavItem(e)));
		}
		navScroll = add(new DsScroll(navColumn));
		// The page left by a nav click, under the new one while it fades out (never an empty column on the press frame).
		ghostScroll = add(new DsScroll(ghostBody));
		add(ghostTitle);
		ghostScroll.setVisible(false);
		ghostScroll.setInert(true);
		ghostTitle.setVisible(false);
		add(title);
		scroll = add(new DsScroll(body));
		picker = add(new ColorPicker());
		lists = add(new ListPicker());
		current = entries.get(0);
		Entry first = entry(pageKey);
		open(first != null ? first : current);
		if (PERFORMANCE.equals(pageKey) && current.key().equals(GRAPHICS)) {
			pendingSection = performanceFirst;
		}
	}

	@Override
	FlintMenu.Tab tab() {
		return FlintMenu.Tab.SETTINGS;
	}

	/**
	 * The group a General section goes to: the keys to Controls; the menu, screens and notifications to Interface; the HUD and
	 * its look to HUD; privacy and folders to Privacy & data; the rest (gameplay, servers and worlds, nametags, cosmetics, More in
	 * Flint) stays on General.
	 */
	static String groupOf(String section) {
		return switch (section) {
			case "Keys", "Keybinds" -> CONTROLS;
			case "Menu", "Sounds", "Screens", "Notifications" -> INTERFACE;
			case "HUD", "HUD look" -> HUD;
			case "Privacy", "Folders", "Profiles" -> PRIVACY;
			default -> section.endsWith("HUD look (this profile)") ? HUD : GENERAL;
		};
	}

	static String groupName(String key) {
		return switch (key) {
			case CONTROLS -> "Controls";
			case INTERFACE -> "Interface";
			case HUD -> "HUD";
			case GRAPHICS -> "Graphics";
			case PRIVACY -> "Privacy & data";
			default -> "General";
		};
	}

	/** The place for {@code key}: a group, a hosted page, or an old page key's group ("performance": Graphics). */
	private @Nullable Entry entry(@Nullable String key) {
		if (key == null) {
			return null;
		}
		String k = key.equals(PERFORMANCE) ? GRAPHICS : key;
		for (Entry e : entries) {
			if (e.key().equals(k)) {
				return e;
			}
		}
		return switch (k) {
			case WAYPOINTS -> waypoints;
			case THEME -> theme;
			case PROFILES -> profiles;
			default -> null;
		};
	}

	/** The nav place a page belongs to: Theme to Interface, Profiles to Privacy & data, Waypoints to General; a group to itself. */
	private String owner(Entry e) {
		return e == theme ? INTERFACE : e == profiles ? PRIVACY : e == waypoints ? GENERAL : e.key();
	}

	/** Every row of every group, for the search; Theme's own row (Glass) and Interface's sounds too, as working rows. */
	private void buildIndex() {
		for (Entry e : entries) {
			for (Catalog.Section s : e.sections()) {
				for (Catalog.Row r : s.rows()) {
					if (!folded(r)) {
						index.add(new Hit(e, s.title(), r, new SearchMatch(r.label(), about(r) + " " + s.title() + " " + e.name())));
					}
				}
				if (s.title().equals("Menu")) {
					for (Catalog.Row r : soundRows()) {
						index.add(new Hit(e, "Sounds", r, new SearchMatch(r.label(), about(r) + " sounds audio menu")));
					}
				}
				if ((s.title().equals("Keys") || s.title().equals("Keybinds")) && e.key().equals(CONTROLS)) {
					for (Catalog.Row r : profileKeys) {
						index.add(new Hit(e, s.title(), r, new SearchMatch(r.label(), about(r) + " " + s.title() + " profile key")));
					}
				}
			}
		}
		Catalog.Row glass = glassRow();
		index.add(new Hit(theme, "Appearance", glass, new SearchMatch(glass.label(), about(glass) + " theme colours colors look")));
		if (themePage != null) {
			for (Catalog.Section s : themePage.sections()) {
				for (Catalog.Row r : s.rows()) {
					if (!folded(r)) {
						index.add(new Hit(theme, s.title(), r, new SearchMatch(r.label(), about(r) + " " + s.title() + " theme")));
					}
				}
			}
		}
	}

	/** Theme › Appearance's row. */
	private static Catalog.Row glassRow() {
		return new Catalog.Row("Glass", "toggle", null, GameOptions.MENU_GLASS, true);
	}

	/** General › Sounds' rows, where the game plays them. */
	private static List<Catalog.Row> soundRows() {
		List<Catalog.Row> rows = new ArrayList<>();
		if (MenuHost.menuSounds()) {
			rows.add(new Catalog.Row("Interface sounds", "toggle", null, ControlSettings.SOUNDS, true));
			rows.add(new Catalog.Row("Volume", "slider", null, ControlSettings.VOLUME, true));
			rows.add(new Catalog.Row("Open and close sound", "toggle", null, GameOptions.MENU_SOUND, true));
		}
		return rows;
	}

	private static String about(Catalog.Row r) {
		if (r.setting() != null && r.setting().description() != null) {
			return r.setting().description();
		}
		return r.module() != null ? r.module().name() + " " + r.module().description() : "";
	}

	/** A row another row already stands for: Dark Mode's "on" (folded into its switch). */
	private static boolean folded(Catalog.Row r) {
		return r.setting() == LookMods.DarkMode.ENABLED;
	}

	/** A mod's own toggle key (every mod has one). */
	private static boolean modKey(Catalog.Row r) {
		return r.module() != null && r.setting() != null && r.setting() == r.module().modKey();
	}

	/** A mod's "say when the key switches it" (every mod has one). */
	private static boolean modKeyNotice(Catalog.Row r) {
		return r.module() != null && r.setting() != null && r.module().modKey() != null && r.setting().id().equals("modKeyNotify");
	}

	/** Whether {@code module}'s own toggle key is set. */
	private static BooleanSupplier keySet(ModuleDescriptor module) {
		KeySetting key = module.modKey();
		if (key == null) {
			return () -> false;
		}
		Rows.Access a = Rows.Access.of(new Catalog.Row("", "key", module, key, false));
		return () -> {
			Object v = a.get();
			return v != null && !KeySetting.NONE.equals(v);
		};
	}

	/** The line under a settings row's name when the setting's own (written for a mod's page) doesn't fit here; else null. */
	private static @Nullable String aboutFor(Catalog.Row r) {
		if (modKey(r)) {
			return "Press it in a world to turn this on or off";
		}
		if (modKeyNotice(r)) {
			return "A short message says whether it turned on or off";
		}
		return null;
	}

	/** Shows {@code e}: its sections (or its hosted page), from the top, the nav marking it. */
	private void open(Entry e) {
		boolean animate = !DsMotion.reduced() && hosted == null && body.childCount() > 0;
		dropGhost();
		if (animate && DsMotion.pageOutDrawn()) {
			// Only while a page change keeps the page left (DsMotion.pageOutDrawn): the column left fading out under the new one.
			// Now a fade-through as the top bar's pages (review 12-22, round 2): the old rows are gone on the click frame and the
			// new column starts 45 % in, so no frame prints the old rows over the new ones.
			ghostBody.padding(Ds.S4, Ds.S8);
			while (body.childCount() > 0) {
				ghostBody.add(body.child(0));
			}
			ghostScroll.model().setSizes(scroll.model().contentHeight(), scroll.model().viewportHeight());
			ghostScroll.model().scrollTo(scroll.model().offset(), true);
			ghostTitle.setText(title.text());
			ghostScroll.setVisible(true);
			ghostTitle.setVisible(title.visible());
			ghostOut.snap(DsMotion.PAGE_OUT_FROM);
			ghostOut.to(0, DsMotion.PAGE_OUT);
		}
		current = e;
		if (!query.isEmpty()) {
			query = "";
			search.setText("");
		}
		rebuild();
		scroll.scrollToTop();
		if (animate) {
			enter.snap(DsMotion.PAGE_IN_FROM);
			enter.to(1, DsMotion.PAGE_IN);
		} else {
			enter.snap(1);
		}
	}

	/** Lets the page a nav click left go (its fade done, or another click). */
	private void dropGhost() {
		if (ghostScroll.visible() || ghostBody.childCount() > 0) {
			ghostBody.clearChildren();
			ghostScroll.setVisible(false);
			ghostTitle.setVisible(false);
			ghostOut.snap(0);
		}
	}

	/** Makes the column's content again: the open page, or the search's answer. */
	private void rebuild() {
		body.clearChildren();
		anchors.clear();
		anchorTitles.clear();
		conditional.clear();
		darkOn = null;
		pendingSection = null;
		if (hosted != null) {
			remove(hosted);
			hosted = null;
		}
		if (!query.isEmpty()) {
			title.setText("Search");
			showResults();
		} else if (current.sections() != null) {
			title.setText(current.name());
			showGroup(current);
		} else if (current == theme) {
			title.setText(current.name());
			showTheme();
		} else {
			title.setText(current.name());
			hosted = current == waypoints ? new WaypointsPage(this) : new ProfilesPage();
			add(hosted);
		}
		applyConditions();
		dividers();
		// The pickers stay last: over everything while open.
		remove(picker);
		remove(lists);
		add(picker);
		add(lists);
		scroll.setVisible(hosted == null);
		title.setVisible(hosted == null);
		invalidate();
	}

	/**
	 * A group's sections. The menu's sounds right after Menu, the next-profile key with the other keys, a way to Waypoints under
	 * Servers and worlds, and on Privacy & data the profile in use (a picker) above Manage profiles.
	 */
	private void showGroup(Entry e) {
		for (Catalog.Section s : e.sections()) {
			DsSection section = section(s.title());
			if (s.title().equals("Profiles") && e.key().equals(PRIVACY)) {
				refreshProfiles();
				section.row(new DsListRow("Profile in use", "Your mods, HUD layout and settings switch together").control(profilePicker));
			}
			addRows(section, s.rows());
			if ((s.title().equals("Keys") || s.title().equals("Keybinds")) && e.key().equals(CONTROLS)) {
				addRows(section, profileKeys);
			}
			if (s.title().equals("Servers and worlds")) {
				section.row(new DsListRow("Waypoints", "Your saved places, per world and server").onClick(() -> openPage(WAYPOINTS))
					.control(new LinkValue(() -> "")));
			}
			if (s.title().equals("Menu")) {
				List<Catalog.Row> sounds = soundRows();
				if (!sounds.isEmpty()) {
					addRows(section("Sounds"), sounds);
				}
			}
		}
	}

	// ---- Privacy & data › Profiles: the profile in use

	private void refreshProfiles() {
		com.flintclient.client.control.store.LayoutStore store = ControlState.layouts();
		List<com.flintclient.client.control.store.LayoutInfo> all = store.list();
		profileIds.clear();
		String[] names = new String[Math.max(1, all.size()) + 1];
		int active = 0;
		names[0] = "Default";
		for (int i = 0; i < all.size(); i++) {
			com.flintclient.client.control.store.LayoutInfo info = all.get(i);
			profileIds.add(info.id());
			names[i] = info.name();
			if (info.active()) {
				active = i;
			}
		}
		names[names.length - 1] = "Manage profiles";
		profilePicker.setOptions(names, active);
	}

	private void pickProfile(int index) {
		if (index >= profileIds.size()) {
			// "Manage profiles" (or the only, built-in profile): the profiles page; the picker keeps showing the profile in use.
			refreshProfiles();
			if (profileIds.isEmpty() && index == 0) {
				return;
			}
			openPage(PROFILES);
			return;
		}
		com.flintclient.client.control.store.LayoutStore store = ControlState.layouts();
		String id = profileIds.get(index);
		if (!id.equals(store.activeId())) {
			com.flintclient.client.control.store.LayoutResult result = store.switchTo(id);
			if (!result.succeeded()) {
				String error = result.error();
				menu.toasts().show(DsIcon.ALERT_TRIANGLE, error != null ? error : "That profile couldn't be loaded");
			}
		}
		refreshProfiles();
	}

	/** The rows of one section, one per thing the player changes (see the class comment). */
	private void addRows(DsSection section, List<Catalog.Row> rows) {
		for (Catalog.Row r : rows) {
			if (folded(r) || r.setting() == VisualMods.GuiScale.SCALE) {
				// Dark Mode's "on" is its switch's; the profile's GUI scale goes right after Minecraft's.
				continue;
			}
			if (r.inFlint() && r.setting() == VideoOptions.GUI_SCALE) {
				guiScale(section, r, rows);
				continue;
			}
			if (r.inFlint() && r.toggle() && r.module() != null && r.module().id().equals(LookMods.DarkMode.ID)) {
				section.row(darkSwitch(r, rows));
				continue;
			}
			Node node = RowFactory.brief(row(r));
			section.row(node);
			BooleanSupplier when = whenShown(r);
			if (when != null) {
				conditional.add(new Shown(node, when));
			}
		}
	}

	/** When a row comes and goes, or null for always. */
	private @Nullable BooleanSupplier whenShown(Catalog.Row r) {
		if (r.module() == null || !r.inFlint()) {
			return null;
		}
		boolean dark = r.module().id().equals(LookMods.DarkMode.ID);
		if (modKeyNotice(r) || dark && modKey(r)) {
			// The notice says something only once there is a key; Dark Mode's switch has its own key (its toggle key shows once set).
			return keySet(r.module());
		}
		if (dark && darkOn != null && r.setting() != null && r.setting() != LookMods.DarkMode.KEY) {
			// The shade, accent and hotbar matter while the dark menus show.
			return darkOn;
		}
		return null;
	}

	/**
	 * One GUI scale row: Minecraft's slider (Auto, 1, 2…), or, while "Remember GUI scale per profile" is on, the profile's own
	 * scale in its place, as a slider too (Auto, 1, 1.5, 2…).
	 */
	private void guiScale(DsSection section, Catalog.Row minecraft, List<Catalog.Row> rows) {
		Node game = RowFactory.brief(row(minecraft));
		section.row(game);
		Catalog.Row perProfile = find(rows, r -> r.toggle() && r.module() != null && r.module().id().equals(VisualMods.GuiScale.ID));
		Catalog.Row scale = find(rows, r -> r.setting() == VisualMods.GuiScale.SCALE);
		if (perProfile == null || scale == null || !perProfile.inFlint() || !scale.inFlint()) {
			return;
		}
		Rows.Access on = Rows.Access.of(perProfile);
		BooleanSupplier profile = () -> Boolean.TRUE.equals(on.get());
		conditional.add(new Shown(game, () -> !profile.getAsBoolean()));
		Rows.Access a = Rows.Access.of(scale);
		List<String> labels = VisualMods.GuiScale.SCALE.labels();
		int last = labels.size() - 1;
		DsSlider.Listener write = v -> a.set(Math.max(0, Math.min(last, Math.round(v))));
		DsSlider slider = new DsSlider(0, last, 1, ((Integer) a.get()).floatValue(), null, write)
			.format(v -> labels.get(Math.max(0, Math.min(last, Math.round(v))))).valueWidth(RowFactory.VALUE_W);
		RowFactory.SettingRow line = new RowFactory.SettingRow(minecraft.label(), "Kept with this profile (Auto: the largest that fits)", a,
			slider, true);
		line.brief();
		line.sync = () -> {
			if (!RowFactory.held(slider)) {
				float v = ((Integer) a.get()).floatValue();
				if (slider.value() != v) {
					slider.setValue(v);
				}
			}
		};
		section.row(line);
		conditional.add(new Shown(line, profile));
	}

	/**
	 * Dark Minecraft menus as one switch: on turns the mod on and the dark menus on; off turns the dark menus off and leaves the
	 * mod on, so its key ("Dark menus key") still brings them back.
	 */
	private Node darkSwitch(Catalog.Row enabled, List<Catalog.Row> rows) {
		Rows.Access module = Rows.Access.of(enabled);
		Catalog.Row onRow = find(rows, r -> r.setting() == LookMods.DarkMode.ENABLED);
		Rows.@Nullable Access shows = onRow != null && onRow.inFlint() ? Rows.Access.of(onRow) : null;
		Rows.Access both = new Rows.Access() {
			@Override
			Object get() {
				return Boolean.TRUE.equals(module.get()) && (shows == null || Boolean.TRUE.equals(shows.get()));
			}

			@Override
			boolean set(Object value) {
				if (Boolean.TRUE.equals(value)) {
					boolean a = shows != null && shows.set(Boolean.TRUE);
					boolean b = module.set(Boolean.TRUE);
					return a || b;
				}
				return shows != null ? shows.set(Boolean.FALSE) : module.set(Boolean.FALSE);
			}

			@Override
			boolean isDefault() {
				return module.isDefault() && (shows == null || shows.isDefault());
			}

			@Override
			boolean reset() {
				boolean a = module.reset();
				boolean b = shows != null && shows.reset();
				return a || b;
			}

			@Override
			@Nullable String inactive() {
				return module.inactive();
			}

			@Override
			@Nullable ModuleDescriptor module() {
				return module.module();
			}
		};
		darkOn = () -> Boolean.TRUE.equals(both.get());
		DsToggle toggle = new DsToggle(Boolean.TRUE.equals(both.get()), v -> both.set(v));
		RowFactory.SettingRow line = new RowFactory.SettingRow(enabled.label(), "A darker look for Minecraft's own menus and inventories", both,
			toggle, false);
		line.brief();
		line.sync = () -> {
			boolean v = Boolean.TRUE.equals(both.get());
			if (toggle.on() != v) {
				toggle.setOn(v);
			}
		};
		return line;
	}

	private static Catalog.@Nullable Row find(List<Catalog.Row> rows, Predicate<Catalog.Row> test) {
		for (Catalog.Row r : rows) {
			if (test.test(r)) {
				return r;
			}
		}
		return null;
	}

	/** Shows and hides the rows that come and go; whether any changed. */
	private boolean applyConditions() {
		boolean changed = false;
		for (Shown s : conditional) {
			boolean v = s.when().getAsBoolean();
			if (s.row().visible() != v) {
				s.row().setVisible(v);
				changed = true;
			}
		}
		return changed;
	}

	/** A line under every shown row of a card but its last (the card's edge is there). */
	private void dividers() {
		for (int i = 0; i < body.childCount(); i++) {
			if (body.child(i) instanceof DsSection section) {
				Node card = section.card();
				DsListRow last = null;
				for (int j = 0; j < card.childCount(); j++) {
					if (card.child(j) instanceof DsListRow row && row.visible()) {
						row.divider(true);
						last = row;
					}
				}
				if (last != null) {
					last.divider(false);
				}
			}
		}
	}

	/**
	 * Theme in the kit's look (today's Theme page, every part of it): the themes (Reset goes back to Flint's own), Appearance
	 * (Glass) and the catalog's Minecraft menus (Dark Mode: one switch and one key).
	 */
	private void showTheme() {
		DsSection themes = section("Themes");
		themes.action(new DsButton("Reset", DsButton.Kind.GHOST, () -> ThemeGrid.use(MenuTheme.FLINT.look())).size(DsButton.Size.SM));
		themes.row(new ThemeGrid());
		section("Appearance").row(RowFactory.brief(row(glassRow())));
		if (themePage != null) {
			for (Catalog.Section s : themePage.sections()) {
				addRows(section(s.title()), s.rows());
			}
		}
	}

	/** A new section titled {@code title} at the end of the column (an anchor a tour or a mod's row can scroll to). */
	private DsSection section(String title) {
		DsSection section = body.add(new DsSection(title));
		anchors.add(section);
		anchorTitles.add(title);
		return section;
	}

	/** The search's answer: matching rows, best first, under "Page › Section"; or nothing found, with a way on. */
	private void showResults() {
		String[] words = SearchMatch.query(query);
		List<Hit> hits = new ArrayList<>();
		for (Hit h : index) {
			if (h.match().rank(words) != SearchMatch.NONE) {
				hits.add(h);
			}
		}
		hits.sort(java.util.Comparator.comparingInt(h -> h.match().rank(words)));
		if (hits.size() > MAX_HITS) {
			hits = new ArrayList<>(hits.subList(0, MAX_HITS));
		}
		// Hosted pages answer by name (Waypoints, Profiles, Theme's themes).
		List<Entry> pages = new ArrayList<>();
		for (Entry e : List.of(theme, profiles, waypoints)) {
			if (new SearchMatch(e.name(), pageWords(e.key())).rank(words) != SearchMatch.NONE) {
				pages.add(e);
			}
		}
		if (hits.isEmpty() && pages.isEmpty()) {
			body.add(new DsEmptyState(DsIcon.SEARCH, "No setting matches “" + query.trim() + "”",
				"Check the spelling or try a shorter word, such as “blur”, “key” or “FPS”.").action("Clear search", () -> search.setText("")));
			return;
		}
		if (!pages.isEmpty()) {
			DsSection section = new DsSection("Pages");
			for (Entry e : pages) {
				section.row(new DsListRow(e.name(), pageAbout(e.key())).onClick(() -> open(e)).control(new LinkValue(() -> "")));
			}
			body.add(section);
		}
		// Rows of one section stay together, in the order of their best match.
		List<String> order = new ArrayList<>();
		for (Hit h : hits) {
			String key = h.entry().name() + " › " + h.section();
			if (!order.contains(key)) {
				order.add(key);
			}
		}
		for (String key : order) {
			DsSection section = new DsSection(key);
			for (Hit h : hits) {
				if (key.equals(h.entry().name() + " › " + h.section())) {
					section.row(RowFactory.brief(row(h.row())));
				}
			}
			body.add(section);
		}
	}

	private static String pageWords(String key) {
		return switch (key) {
			case THEME -> "theme colours colors look glass ember ice cream moss bloodstone raspberry dusk aurora";
			case WAYPOINTS -> "waypoints marks coordinates places death points";
			default -> "profiles layouts hud share codes import";
		};
	}

	private static String pageAbout(String key) {
		return switch (key) {
			case THEME -> "Flint's colors and Glass";
			case WAYPOINTS -> "Your saved places, per world and server";
			default -> "HUD layouts and mod setups, with share codes";
		};
	}

	/**
	 * The line for catalog row {@code r} in a section's card: the shared row factory's kit row (the mod pages' rows too), its
	 * control clamped to the row (bug 5). A way to another Settings page, or to a mod's page, is a link row: the whole row is the
	 * link, with what it leads to (the theme in use, a mod's On or Off) and a chevron.
	 */
	private Node row(Catalog.Row r) {
		if (r.action() != null && Catalog.PAGE_LINKS.contains(r.action())) {
			String key = r.action();
			DsListRow link = new DsListRow(r.label(), linkAbout(key)).onClick(() -> openPage(key));
			link.control(new LinkValue(switch (key) {
				case THEME -> () -> ControlState.settings().menuTheme().look().label();
				case GRAPHICS -> () -> "Graphics";
				default -> () -> "";
			}));
			return link;
		}
		if (r.inFlint() && Catalog.LINK.equals(r.action()) && r.module() != null) {
			// A mod with a page of its own (More brightness, Streamer Mode, Motion blur): one link, saying whether it is on (D75).
			ModuleDescriptor module = r.module();
			Rows.Access on = Rows.Access.of(r);
			return new DsListRow(r.label(), module.description()).onClick(() -> openModule(module.id()))
				.control(new LinkValue(() -> Boolean.TRUE.equals(on.get()) ? "On" : "Off"));
		}
		return RowFactory.row(this, r, aboutFor(r));
	}

	private static String linkAbout(String key) {
		return switch (key) {
			case THEME -> "The colors of every Flint menu, as in the app";
			case PROFILES -> "Switch, share and import HUD layouts and mod setups";
			case GRAPHICS -> "Menu blur and motion blur are set with the graphics";
			default -> "";
		};
	}

	private void searchFor(String text) {
		String q = text == null ? "" : text;
		if (q.trim().equals(query.trim())) {
			query = q;
			return;
		}
		query = q.trim().isEmpty() ? "" : q;
		rebuild();
		scroll.scrollToTop();
	}

	// ---- MenuView

	@Override
	void shown() {
		refreshProfiles();
		// The menu's page change (DsPages) already brings the whole page in: no second fade on top of it.
		enter.snap(1);
	}

	@Override
	boolean back() {
		if (picker.open()) {
			picker.close();
			return true;
		}
		if (lists.open()) {
			lists.close();
			return true;
		}
		if (hosted instanceof WaypointsPage w && w.escape()) {
			return true;
		}
		if (!query.isEmpty()) {
			search.setText("");
			return true;
		}
		if (current == waypoints || current == theme || current == profiles) {
			// A hosted page was opened from its group's row: back there.
			openPage(owner(current));
			return true;
		}
		return false;
	}

	@Override
	boolean focusSearch() {
		if (screen() != null) {
			screen().focus(search);
		}
		return true;
	}

	@Override
	boolean typeToSearch(int codepoint) {
		focusSearch();
		return search.charTyped(codepoint);
	}

	// ---- Host (the rows' pickers, and going to a mod or to Theme)

	@Override
	public void openColorPicker(Node anchor, String name, int defaultRgb, IntSupplier get, IntConsumer set, ColorPicker.@Nullable Clear clear) {
		lists.close();
		picker.show(anchor, name, defaultRgb, get, set, clear);
	}

	@Override
	public void openChooser(Node anchor, String name, List<ListPicker.Item> items, boolean allowNone, Supplier<String> current, Consumer<String> choose,
		@Nullable Consumer<String> preview) {
		picker.close();
		lists.choose(anchor, name, items, allowNone, current, choose, preview);
	}

	@Override
	public void openValues(Node anchor, String name, List<ListPicker.Item> items, ListPicker.Values model, @Nullable Consumer<String> preview) {
		picker.close();
		lists.values(anchor, name, items, model, preview);
	}

	/** The grid card that holds the module (its group or its own); else the settings page whose row switches it. */
	@Override
	public void openModule(String moduleId) {
		Catalog catalog = menu.catalog();
		Catalog.Mod card = catalog.cardFor(moduleId);
		if (card != null) {
			menu.openMod(card);
			return;
		}
		// Switched on a settings row: its group, scrolled to its section.
		for (Entry e : entries) {
			for (Catalog.Section s : e.sections()) {
				for (Catalog.Row r : s.rows()) {
					if (r.toggle() && r.module() != null && r.module().id().equals(moduleId)) {
						open(e);
						pendingSection = s.title();
						return;
					}
				}
			}
		}
		Catalog.Mod mod = catalog.modFor(moduleId);
		if (mod != null) {
			menu.openMod(mod);
		}
	}

	@Override
	public void openTheme() {
		openPage(THEME);
	}

	/**
	 * Opens page {@code key}: a group, a hosted page ("theme", "waypoints", "profiles"), an old key ("performance": Graphics at
	 * its first performance section) or a section's old page ("general" with Menu now on Interface lands on General); General
	 * when this line has no such page.
	 */
	@Override
	public void openPage(String key) {
		Entry e = entry(key);
		open(e != null ? e : entries.get(0));
		if (PERFORMANCE.equals(key) && current.key().equals(GRAPHICS)) {
			pendingSection = performanceFirst;
		}
	}

	// ---- Layout and paint

	/** The nav's width, narrower in a small window (1280 × 720 at GUI scale 2 is 640 units). */
	private float navW() {
		return w < 600 ? Ds.SIDE_W - Ds.S16 : Ds.SIDE_W;
	}

	/**
	 * The page frame every tab shares (the Mods grid's): its left edge and width ({@link #containerLeft}, 160 px in at 1920).
	 * One 40 px row at its top (16 units under the bar) holds the search over the nav and the group's title over the column; the
	 * nav and the column under it, the column taking the rest of the frame.
	 */
	@Override
	protected void layout() {
		float gap = w < 600 ? Ds.S16 : Ds.S32;
		float navW = navW();
		float left = containerLeft();
		float colW = Math.max(Ds.S64, containerWidth() - navW - gap);
		float top = y + Ds.S16;
		search.setBounds(left, top, navW, Ds.H_MD);
		float navTop = top + Ds.H_MD + Ds.S16;
		float navH = Math.max(0, y + h - navTop);
		navScroll.setBounds(left - Ds.S4, navTop, navW + Ds.S8 + DsScroll.GUTTER, navH);
		navColumn.invalidate();
		float colX = left + navW + gap;
		float th = DsType.lineHeight(MenuView.PAGE_TITLE);
		title.setBounds(colX, top + (Ds.H_MD - th) / 2, colW, th);
		float listTop = top + Ds.H_MD + Ds.S16;
		// The column's scroll keeps 4 units each side for focus rings, so the cards' edges sit on the frame's.
		scroll.setBounds(colX - Ds.S4, listTop, colW + Ds.S8 + DsScroll.GUTTER, Math.max(0, y + h - listTop));
		body.padding(Ds.S4, Ds.S8);
		ghostScroll.setBounds(scroll.x(), scroll.y(), scroll.width(), scroll.height());
		ghostTitle.setBounds(title.x(), title.y(), title.width(), title.height());
		if (hosted != null) {
			hosted.setBounds(colX, top, colW, Math.max(0, y + h - top));
		}
		picker.setBounds(x, y, w, h);
		lists.setBounds(x, y, w, h);
	}

	@Override
	protected void paint(Canvas c) {
		if (applyConditions()) {
			dividers();
			body.invalidate();
		}
		if (pendingSection != null && !anchors.isEmpty() && anchors.get(anchors.size() - 1).height() > 0) {
			String s = pendingSection;
			pendingSection = null;
			scrollToSection(s);
		}
	}

	/** The column fades in and rises 8 px as a page opens (the nav stays put); reduced motion: there at once. */
	@Override
	protected void paintChildren(Canvas c) {
		float k = enter.value();
		int rise = Math.round(DsMotion.rise(k) * c.unitScale());
		float g = 0;
		if (ghostScroll.visible()) {
			g = DsMotion.reduced() ? 0 : ghostOut.value();
			if (g <= 0.001F || ghostOut.done()) {
				dropGhost();
				g = 0;
			}
		}
		for (int i = 0; i < childCount(); i++) {
			Node child = child(i);
			boolean ghost = child == ghostScroll || child == ghostTitle;
			boolean column = child == scroll || child == title || child == hosted;
			if (ghost) {
				if (g > 0) {
					// The page left, under the new one, fading out where it was (no rise).
					c.pushLayer(g);
					try {
						paintChild(c, child);
					} finally {
						c.popLayer();
					}
				}
			} else if (column && k < 1) {
				c.pushLayer(k);
				c.pushOffset(0, rise);
				try {
					paintChild(c, child);
				} finally {
					c.popOffset();
					c.popLayer();
				}
			} else {
				paintChild(c, child);
			}
		}
	}

	/** Scrolls to the section titled {@code title} as its nav link does (the QA tours' way to a row below the fold); false: none. */
	boolean scrollToSection(String title) {
		for (int i = 0; i < anchorTitles.size(); i++) {
			if (anchorTitles.get(i).equalsIgnoreCase(title)) {
				scrollTo(i);
				return true;
			}
		}
		// A section another group holds now (General › Sounds before the regroup): that group, scrolled there once laid out.
		for (Entry e : entries) {
			for (Catalog.Section s : e.sections()) {
				boolean sounds = title.equalsIgnoreCase("Sounds") && s.title().equals("Menu") && !soundRows().isEmpty();
				if (e != current && (s.title().equalsIgnoreCase(title) || sounds)) {
					open(e);
					pendingSection = sounds ? "Sounds" : s.title();
					return true;
				}
			}
		}
		return false;
	}

	/** Scrolls the column so section {@code i} starts at its top. */
	private void scrollTo(int i) {
		if (i < 0 || i >= anchors.size()) {
			return;
		}
		float offset = anchors.get(i).y() - body.y() - Ds.S8;
		scroll.model().scrollTo(Math.max(0, offset), DsMotion.reduced());
	}

	// ---- Parts

	/** A link row's value (the theme in use, a mod's On or Off, read each frame) and the link's chevron after it; the row stays the link. */
	private static final class LinkValue extends Node {
		private static final float W = Ds.S64 * 2 + Ds.S16;
		private final Supplier<String> value;
		private final TextLine line = DsType.line(DsType.BODY, "");

		LinkValue(Supplier<String> value) {
			this.value = value;
		}

		@Override
		public float prefWidth() {
			return W;
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_SM;
		}

		@Override
		protected void paint(Canvas c) {
			String now = value.get();
			if (!now.equals(line.text())) {
				line.set(now);
			}
			float chevron = x + w - Ds.ICON_SM / 2;
			DsPaint.textRight(c, line, chevron - Ds.ICON_SM / 2 - Ds.S8, y + h / 2, w - Ds.ICON_SM - Ds.S8, DsTheme.TEXT_2);
			DsIcons.drawCentered(c, DsIcon.CHEVRON_RIGHT, chevron, y + h / 2, Ds.ICON_SM, DsTheme.TEXT_3);
		}
	}

	/** The nav's six places, one under another (4 units in, so focus rings show inside the scroll); never a nested list. */
	private final class NavColumn extends Node {
		@Override
		public float prefHeight(float width) {
			return Ds.S8 + nav.size() * (Ds.H_MD + Ds.S4) + Ds.S8;
		}

		@Override
		protected void layout() {
			float ny = y + Ds.S8;
			for (NavItem item : nav) {
				item.setBounds(x + Ds.S4, ny, w - Ds.S8, Ds.H_MD);
				ny += Ds.H_MD + Ds.S4;
			}
		}

		/** The open page's soft fill and accent mark, gliding under the items to a newly picked one (ease-out cubic, 120-180 ms by distance). */
		@Override
		protected void paint(Canvas c) {
			int at = -1;
			for (int i = 0; i < nav.size(); i++) {
				if (nav.get(i).on()) {
					at = i;
					break;
				}
			}
			if (at < 0) {
				navMark.snap(-1);
				return;
			}
			if (navMark.target() != at) {
				if (navMark.target() < 0 || DsMotion.reduced()) {
					navMark.snap(at);
				} else {
					// About a frame along on the press frame (the mark 20 % of the way), then seen travelling: 120 ms a row to 180 ms
					// from four rows (review 12-22, round 3). Fill and mark are this one tween, so the mark stays centred on the fill.
					int millis = DsMotion.markMillis(at - navMark.value());
					navMark.to(at, millis).lead(DsMotion.markLead(millis));
				}
			}
			float v = navMark.value();
			float my = y + Ds.S8 + v * (Ds.H_MD + Ds.S4);
			float mx = x + Ds.S4;
			float mw = w - Ds.S8;
			DsPaint.surface(c, mx, my, mw, Ds.H_MD, Ds.rControl(), DsTheme.alpha(DsTheme.TEXT, NAV_FILL), 0);
			DsPaint.surface(c, mx + MARK_INSET, my + (Ds.H_MD - MARK_H) / 2, MARK_W, MARK_H, MARK_W / 2, DsTheme.ACCENT_MARK, 0);
		}
	}

	/** The open nav place's soft fill (a hovered place gets half of it). */
	private static final float NAV_FILL = 0.08F;

	/**
	 * A place in the nav, text only as the mods sidebar's: the open one on a soft neutral fill with the accent mark at its left.
	 * Silent (the page change itself plays no sound).
	 */
	private final class NavItem extends Node {
		final Entry entry;
		private final TextLine label;

		NavItem(Entry entry) {
			this.entry = entry;
			this.label = DsType.line(DsType.LABEL, entry.name());
			name(entry.name());
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean focusable() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			return button == Kit.LEFT_BUTTON;
		}

		@Override
		public void mouseUp(float mx, float my, int button) {
			if (button == Kit.LEFT_BUTTON && containsPoint(mx, my)) {
				activate();
			}
		}

		@Override
		public void activate() {
			if (entry != current || !query.isEmpty()) {
				open(entry);
			} else {
				scroll.model().scrollTo(0, DsMotion.reduced());
			}
		}

		/** Whether this is the open page's place (a hosted page keeps its group marked: Theme: Interface, Profiles: Privacy & data). */
		boolean on() {
			return query.isEmpty() && entry.key().equals(owner(current));
		}

		@Override
		protected void paint(Canvas c) {
			// The open page's fill and mark are drawn by the column, gliding between items (NavColumn.paint).
			boolean on = on();
			// Hover is half the open place's fill and lifts the label half way, so it never reads as a second selection; the open
			// place's label is lit from the press frame (the click shows at once) while its fill glides there.
			if (!on && hover > 0.01F) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.TEXT, NAV_FILL / 2 * hover), 0);
			}
			float lit = on ? 1 : 0.5F * hover;
			int ink = DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, Math.min(1, lit));
			float tx = x + Ds.S16;
			DsPaint.text(c, label, tx, y + h / 2, x + w - Ds.S8 - tx, ink);
		}

		@Override
		protected void paintOver(Canvas c) {
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}
	}

}
