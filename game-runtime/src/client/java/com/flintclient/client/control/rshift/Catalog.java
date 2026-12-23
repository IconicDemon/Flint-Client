package com.flintclient.client.control.rshift;

import com.flintclient.client.control.model.Appearance;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.SettingSection;
import com.flintclient.client.control.model.VideoOptions;
import com.flintclient.client.control.store.ControlSettings;
import com.flintclient.client.render.Icon;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * What the Right Shift menu lists, in the reference menu's structure: its categories, its mods in its order, each mod's
 * sections and rows by the reference's names, and the five settings tabs (General, Social, Graphics, Performance,
 * Cosmetic). It comes from {@code assets/flintclient/rshift/catalog.json}; each row there names the Flint setting that
 * does the same thing, and is resolved here against {@link ModuleRegistry} and {@link ControlSettings}. A row without
 * one is something Flint doesn't have yet: the menu shows it, marked, with no control.
 *
 * <p>Every Flint setting appears exactly once: on the row it was mapped to, else in a "More in Flint" section of the mod
 * its module belongs to (or of the General tab, for Flint's own client settings). A Flint module that no reference mod
 * covers keeps a card of its own after the reference's mods. {@code CatalogTest} holds the file to these rules.
 * Read once; no Minecraft classes, so it is unit-tested as it is.
 */
public final class Catalog {
	static final String RESOURCE = "/assets/flintclient/rshift/catalog.json";
	/** Where a Flint module's leftover settings go on its mod's page. */
	static final String MORE = "More in Flint";

	/** The mod filter chips after "All", in order (1.0.9: All · New · HUD · PvP · Visual · Camera · World · Utility · Hypixel). */
	public enum Category {
		NEW("New"),
		HUD("HUD"),
		PVP("PvP"),
		VISUAL("Visual"),
		CAMERA("Camera"),
		WORLD("World"),
		UTILITY("Utility"),
		HYPIXEL("Hypixel");

		private final String label;

		Category(String label) {
			this.label = label;
		}

		public String label() {
			return label;
		}

		static @Nullable Category of(String label) {
			for (Category c : values()) {
				if (c.label.equalsIgnoreCase(label)) {
					return c;
				}
			}
			return null;
		}
	}

	/**
	 * One row. {@code module} with {@code setting}: a module's setting; {@code module} alone: that module on or off;
	 * {@code global}: one of Flint's client settings ({@link ControlSettings}) or one of Minecraft's own video options
	 * ({@link VideoOptions}); {@code look}: a field of the HUD look ({@link Appearance}) of {@code module}, or of the profile
	 * when there is no module; none of them: not in Flint yet. {@code action}: a button row ({@code global}, no setting: what
	 * it does, {@link #ACTIONS}), or {@link #LINK} on a module row: a shortcut to a mod (its switch, and its page a click
	 * away), which the mod's own card still switches too.
	 */
	public record Row(String label, String kind, @Nullable ModuleDescriptor module, @Nullable SettingDescriptor<?> setting, boolean global,
		boolean look, @Nullable String unavailable, @Nullable String action) {
		public Row(String label, String kind, @Nullable ModuleDescriptor module, @Nullable SettingDescriptor<?> setting, boolean global) {
			this(label, kind, module, setting, global, false, null, null);
		}

		public Row(String label, String kind, @Nullable ModuleDescriptor module, @Nullable SettingDescriptor<?> setting, boolean global,
			boolean look) {
			this(label, kind, module, setting, global, look, null, null);
		}

		public Row(String label, String kind, @Nullable ModuleDescriptor module, @Nullable SettingDescriptor<?> setting, boolean global,
			boolean look, @Nullable String unavailable) {
			this(label, kind, module, setting, global, look, unavailable, null);
		}

		public boolean inFlint() {
			return module != null || global || look;
		}

		/** Whether this row turns a whole module on or off (a mod's own switch, not a shortcut to it). */
		public boolean toggle() {
			return module != null && setting == null && action == null;
		}

		/** Whether this row is one of Minecraft's own options (the value lives in Minecraft's {@code options.txt}). */
		public boolean minecraft() {
			return global && setting != null && VideoOptions.ALL.contains(setting);
		}
	}

	/** A row that is a shortcut to a mod ({@code link/<module id>}): its switch and a way to its page. */
	public static final String LINK = "link";
	/** A line of credits (Winter Music's): text only, no control. */
	public static final String CREDIT = "credit";
	/** What a button row ({@code action/<id>}) can do. */
	public static final List<String> ACTIONS = List.of("screenshots", "resourcepacks", "theme", "flint", "logs", "profiles", "graphics");
	/** The button rows that lead to another page of Settings rather than doing something ({@code action/profiles}). */
	public static final List<String> PAGE_LINKS = List.of("theme", "profiles", "graphics");
	/**
	 * The Theme row ({@code action/theme}), first in General › Menu (added here, so a regenerated catalog keeps it): a way to the
	 * Theme tab, the one place the theme is picked.
	 */
	public static final String THEME = "theme";

	/**
	 * A titled list of rows. On a group card (1.0.9) each section is one member: {@code member} is the module whose on/off is the
	 * section's switch (null on other sections), {@code rows} all of the member's rows in order, and {@code parts} the member's own
	 * sections as its card had them ("Mod", "General", "More in Flint · Look"...), for a page that shows them as sub-sections
	 * (their rows are {@code rows}, split). Elsewhere {@code parts} is empty.
	 */
	public record Section(String title, List<Row> rows, @Nullable ModuleDescriptor member, List<Section> parts) {
		public Section {
			rows = List.copyOf(rows);
			parts = List.copyOf(parts);
		}

		public Section(String title, List<Row> rows) {
			this(title, rows, null, List.of());
		}
	}

	/** The favourite key a group card is saved under ({@code group:<card key>}): never a module id (Camera is both). */
	public static final String GROUP_FAVORITE = "group:";

	/**
	 * A mod card. {@code module} is the Flint module its card switches on and off (null: Flint doesn't have it, so the card
	 * has no switch; or a group card, which has no one switch); {@code extra} marks a Flint module that isn't in the reference's
	 * list.
	 *
	 * <p>1.0.9 grid cards ({@link Catalog#cards()}): {@code members} are the modules the card holds on this line, in order (a single
	 * card: its module); {@code group} whether it is a group card (Stats, Position...: one section per member, each with the
	 * member's switch, and no switch of its own); {@code tagline} a short line for its tile (at most about 26 characters, null
	 * when none fits); {@code aliases} the members' names and the names of the cards they had before (search finds a group by
	 * them: "FPS" finds Stats).
	 */
	public record Mod(String key, String name, String description, Icon icon, Set<Category> categories, @Nullable ModuleDescriptor module,
		List<Section> sections, boolean extra, @Nullable String unavailable, List<ModuleDescriptor> members, boolean group,
		@Nullable String tagline, List<String> aliases) {
		public Mod(String key, String name, String description, Icon icon, Set<Category> categories, @Nullable ModuleDescriptor module,
			List<Section> sections, boolean extra, @Nullable String unavailable) {
			this(key, name, description, icon, categories, module, sections, extra, unavailable, module == null ? List.of() : List.of(module), false,
				null, List.of());
		}

		public Mod(String key, String name, String description, Icon icon, Set<Category> categories, @Nullable ModuleDescriptor module,
			List<Section> sections, boolean extra) {
			this(key, name, description, icon, categories, module, sections, extra, null);
		}

		public Mod {
			categories = Collections.unmodifiableSet(categories.isEmpty() ? EnumSet.noneOf(Category.class) : EnumSet.copyOf(categories));
			sections = List.copyOf(sections);
			members = List.copyOf(members);
			aliases = List.copyOf(aliases);
		}

		public boolean in(@Nullable Category category) {
			return category == null || categories.contains(category);
		}

		/**
		 * The id favourites are saved under: the Flint module's (so favourites made before this menu carry over), a group card's
		 * {@code group:<key>}, else the mod's.
		 */
		public String favoriteKey() {
			return group ? GROUP_FAVORITE + key : module != null ? module.id() : "ref:" + key;
		}

		/** How many of its members are switched on in the layout in use ("3 of 7 on"; a single card: 1 or 0). */
		public int membersOn() {
			return membersOn(m -> com.flintclient.client.control.ControlState.layout().module(m).enabled());
		}

		/** How many of its members {@code on} says are on. */
		public int membersOn(java.util.function.Predicate<ModuleDescriptor> on) {
			int n = 0;
			for (ModuleDescriptor m : members) {
				if (on.test(m)) {
					n++;
				}
			}
			return n;
		}

		/**
		 * What a search matches it by, lower case: its name, description and tagline, each member's name and keywords, and the
		 * names of the cards its members had before 1.0.9 ("FPS" finds Stats, "System Resources" too).
		 */
		public String searchText() {
			StringBuilder out = new StringBuilder(name).append(' ').append(description);
			if (tagline != null) {
				out.append(' ').append(tagline);
			}
			for (String alias : aliases) {
				out.append(' ').append(alias);
			}
			for (ModuleDescriptor m : members) {
				out.append(' ').append(m.name());
				for (String k : m.keywords()) {
					out.append(' ').append(k);
				}
			}
			return out.toString().toLowerCase(java.util.Locale.ROOT);
		}

		/** Where it goes in the list: the reference's own key ("armorstatus"), or a Flint module's name squeezed the same way. */
		String sortKey() {
			return extra ? name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "") : key;
		}
	}

	/** A settings tab beside the mods (General, Social, Graphics, Performance, Cosmetic). */
	public record Page(String key, String name, List<Section> sections, @Nullable String unavailable) {
		public Page {
			sections = List.copyOf(sections);
		}

		public Page(String key, String name, List<Section> sections) {
			this(key, name, sections, null);
		}
	}

	/** {@code sections} of page {@code key}, with the Theme row first in General › Menu (once). */
	static List<Section> withTheme(String key, List<Section> sections) {
		if (!key.equals("general") || sections.isEmpty()) {
			return sections;
		}
		Section menu = sections.get(0);
		if (menu.rows().stream().anyMatch(r -> THEME.equals(r.action()))) {
			return sections;
		}
		List<Row> rows = new ArrayList<>();
		rows.add(new Row("Theme", "theme", null, null, true, false, null, THEME));
		rows.addAll(menu.rows());
		List<Section> out = new ArrayList<>(sections);
		out.set(0, new Section(menu.title(), rows));
		return out;
	}

	/** Volatile: the Right Shift menu's warm-up reads it on a worker. */
	private static volatile @Nullable Catalog loaded;

	private final List<Mod> mods;
	private final List<Page> pages;
	private final List<Spec> specs;
	private final List<Mod> cards;

	private Catalog(List<Mod> mods, List<Page> pages, List<Spec> specs) {
		this.mods = List.copyOf(mods);
		this.pages = List.copyOf(pages);
		this.specs = List.copyOf(specs);
		this.cards = List.copyOf(cards(this.mods, this.specs));
	}

	/**
	 * A card of the 1.0.9 grid as the file gives it (a {@code "mods"} entry with {@code "members"}): its members by module id, in
	 * order. {@code titles}: a member's section title when not its old card's name (View Model's "Hand & Items"), by module id,
	 * or by {@code <module id>/<section title>} for a member it {@code expand}s (one section per section of its card: Overlay's
	 * Fire and Screen Overlays). {@code links}: sections of one shortcut row each (View Model's Totem).
	 */
	record Spec(String key, String name, String description, @Nullable String tagline, Icon icon, Set<Category> categories, List<String> members,
		boolean group, Map<String, String> titles, Set<String> expand, List<Section> links) {
	}

	/**
	 * The grid: each spec's card from the member cards this line lists ({@code mods}), in the file's order. A member missing
	 * here is left out; a card with no member left is hidden. A card no spec names (none should: {@code CatalogTest}) keeps its
	 * place after them, so no mod is ever lost from the grid.
	 */
	private static List<Mod> cards(List<Mod> mods, List<Spec> specs) {
		if (specs.isEmpty()) {
			return mods;
		}
		Map<String, Mod> own = new LinkedHashMap<>();
		for (Mod m : mods) {
			if (m.module() != null) {
				own.putIfAbsent(m.module().id(), m);
			}
		}
		List<Mod> out = new ArrayList<>();
		Set<String> covered = new java.util.HashSet<>();
		for (Spec spec : specs) {
			List<Mod> members = new ArrayList<>();
			for (String id : spec.members()) {
				covered.add(id);
				Mod m = own.get(id);
				if (m != null) {
					members.add(m);
				}
			}
			if (members.isEmpty()) {
				continue;
			}
			List<String> aliases = new ArrayList<>();
			List<ModuleDescriptor> modules = new ArrayList<>();
			for (Mod m : members) {
				modules.add(m.module());
				if (!aliases.contains(m.name())) {
					aliases.add(m.name());
				}
			}
			if (!spec.group()) {
				Mod m = members.get(0);
				out.add(new Mod(spec.key(), spec.name(), spec.description().isEmpty() ? m.description() : spec.description(), spec.icon(),
					spec.categories(), m.module(), m.sections(), m.extra(), null, modules, false, spec.tagline(), aliases));
				continue;
			}
			List<Section> sections = new ArrayList<>();
			for (Mod m : members) {
				String id = m.module().id();
				if (spec.expand().contains(id)) {
					// One section per section of its card, each with the member's switch; its Mod section (toggle key) joins the first.
					List<Row> modRows = new ArrayList<>();
					List<Section> own2 = new ArrayList<>();
					for (Section s : m.sections()) {
						if (s.title().equals("Mod")) {
							modRows.addAll(s.rows());
						} else {
							own2.add(s);
						}
					}
					for (int i = 0; i < own2.size(); i++) {
						Section s = own2.get(i);
						List<Row> rows = new ArrayList<>(s.rows());
						if (i == 0) {
							rows.addAll(modRows);
						}
						String title = spec.titles().getOrDefault(id + "/" + s.title(), s.title());
						sections.add(new Section(title, rows, m.module(), List.of(new Section(s.title(), rows))));
					}
					continue;
				}
				List<Row> rows = new ArrayList<>();
				for (Section s : m.sections()) {
					rows.addAll(s.rows());
				}
				sections.add(new Section(spec.titles().getOrDefault(id, m.name()), rows, m.module(), m.sections()));
			}
			for (Section link : spec.links()) {
				Row r = link.rows().get(0);
				if (own.containsKey(r.module().id())) {
					sections.add(link);
				}
			}
			out.add(new Mod(spec.key(), spec.name(), spec.description(), spec.icon(), spec.categories(), null, sections, false, null, modules, true,
				spec.tagline(), aliases));
		}
		for (Mod m : mods) {
			if (m.module() != null && !covered.contains(m.module().id())) {
				out.add(m);
			}
		}
		return out;
	}

	/**
	 * The mod grid (1.0.9): about 40 cards, group cards (Stats, Position, Camera...) and single ones (Zoom, Totem...), in the
	 * grid's order, each with only the members this line runs. {@link #mods()} stays the list of every module's own card, which
	 * a group card's sections are made of (a favourited member shows as its own card from there).
	 */
	public List<Mod> cards() {
		return cards;
	}

	/** The grid card {@code key} ("stats", "zoom"), or null when this line has none. */
	public @Nullable Mod card(String key) {
		for (Mod m : cards) {
			if (m.key().equals(key)) {
				return m;
			}
		}
		return null;
	}

	/**
	 * The card a saved favourite key shows (ControlSettings' favourites, in their order): {@code group:<key>} its group card; a
	 * module id its single grid card (Zoom), or, for a group member favourited on its own, the member's own card from
	 * {@link #mods()} (FPS pinned beside Stats); null when this line lists neither.
	 */
	public @Nullable Mod favorite(String key) {
		if (key.startsWith(GROUP_FAVORITE)) {
			Mod group = card(key.substring(GROUP_FAVORITE.length()));
			return group != null && group.group() ? group : null;
		}
		Mod card = cardFor(key);
		if (card != null && !card.group()) {
			return card;
		}
		for (Mod m : mods) {
			if (m.module() != null && m.module().id().equals(key)) {
				return m;
			}
		}
		return null;
	}

	/** The grid card that holds {@code moduleId} (its group, or its own card), or null when the grid doesn't list it here. */
	public @Nullable Mod cardFor(String moduleId) {
		for (Mod m : cards) {
			for (ModuleDescriptor member : m.members()) {
				if (member.id().equals(moduleId)) {
					return m;
				}
			}
		}
		return null;
	}

	/**
	 * Favourite keys saved before 1.0.9 that now belong to a group card, mapped to that card's {@link Mod#favoriteKey()}: each
	 * group member's module id to {@code group:<key>}. Whatever the line runs, so a
	 * favourite carries over the same on every line. Single cards keep their module id, so they aren't in it.
	 */
	public Map<String, String> favoriteMoves() {
		Map<String, String> out = new LinkedHashMap<>();
		for (Spec spec : specs) {
			if (spec.group()) {
				for (String id : spec.members()) {
					out.put(id, GROUP_FAVORITE + spec.key());
				}
			}
		}
		return out;
	}

	/** The catalog, read from the jar the first time it's asked for. */
	/**
	 * What a Minecraft line runs, for the catalog to list. Every line but 1.8.9 runs every module and row Flint has (no engine is
	 * set); 1.8.9 lists the mods it has a backend for, and of each only the rows that backend honours, so nothing on a page is
	 * a switch that does nothing there.
	 */
	public interface Engine {
		/** Whether this line runs {@code module} (its card is listed). */
		boolean runs(ModuleDescriptor module);

		/** Whether this line honours {@code row} (a mod's setting, a client setting, a HUD look field, a button). */
		boolean shows(Row row);
	}

	private static volatile @Nullable Engine engine;

	/** Lists only what {@code e} runs from now on (the next {@link #get} reads the catalog again). Set once, at start-up. */
	public static void engine(Engine e) {
		engine = e;
		loaded = null;
	}

	/** Whether this line honours {@code row} (every line but 1.8.9 honours them all): a panel of its own asks before it shows one. */
	public static boolean shows(Row row) {
		Engine e = engine;
		return (row.module() == null || onLine(row.module())) && (e == null ? !legacyOnly(row) : e.shows(row));
	}

	/** Whether {@code row} is one only Minecraft 1.8.9 needs ({@link GameOptions#LEGACY_ONLY}: Modern key handling). */
	static boolean legacyOnly(Row row) {
		return row.setting() != null && GameOptions.LEGACY_ONLY.contains(row.setting());
	}

	/** Whether this line runs {@code module} (every line but 1.8.9 runs them all, less what has nothing to do there: {@link #onLine}). */
	public static boolean runs(ModuleDescriptor module) {
		Engine e = engine;
		return onLine(module) && (e == null || e.runs(module));
	}

	/**
	 * Whether {@code module} has something to do on this Minecraft at all, by the line's own compile-time facts ({@code McCompat}),
	 * so no menu code is per version: Model Gap Fix only where Minecraft builds item models with gaps (1.21.10, 1.21.1, 1.19.2,
	 * 1.19; 1.21.11 and 26.x build them without, and 1.8.9 has no backend for it).
	 */
	public static boolean onLine(ModuleDescriptor module) {
		return !module.id().equals(com.flintclient.client.control.model.mods.VisualMods.ModelGapFix.ID)
			|| com.flintclient.client.compat.McCompat.ITEM_MODEL_GAPS;
	}

	/** What this line lists: {@link #onLine} and, on 1.8.9, its {@link Engine}. */
	private static Engine line(@Nullable Engine e) {
		return new Engine() {
			@Override
			public boolean runs(ModuleDescriptor module) {
				return onLine(module) && (e == null || e.runs(module));
			}

			@Override
			public boolean shows(Row row) {
				// Rows only 1.8.9 needs (Modern key handling) are left out on every other line.
				return (row.module() == null || onLine(row.module())) && (e == null ? !legacyOnly(row) : e.shows(row));
			}
		};
	}

	public static Catalog get() {
		Catalog c = loaded;
		if (c == null) {
			try (InputStream in = Catalog.class.getResourceAsStream(RESOURCE)) {
				if (in == null) {
					throw new IllegalStateException("Flint's Right Shift catalog is missing from the jar: " + RESOURCE);
				}
				c = read(new InputStreamReader(in, StandardCharsets.UTF_8)).on(line(engine));
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
			loaded = c;
		}
		return c;
	}

	public List<Mod> mods() {
		return mods;
	}

	public List<Page> pages() {
		return pages;
	}

	/** The mod whose card switches {@code moduleId}, or the card that lists it; null if none. */
	public @Nullable Mod modFor(String moduleId) {
		for (Mod m : mods) {
			if (m.module() != null && m.module().id().equals(moduleId)) {
				return m;
			}
		}
		for (Mod m : mods) {
			for (Section s : m.sections()) {
				for (Row r : s.rows()) {
					if (r.module() != null && r.module().id().equals(moduleId)) {
						return m;
					}
				}
			}
		}
		return null;
	}

	/**
	 * The settings page whose row switches {@code moduleId} (1.0.9: the eleven modules that moved off the grid, Toast Control to
	 * General, Clumps to Performance...), or null when a card switches it (or this line doesn't list it).
	 */
	public @Nullable Page pageFor(String moduleId) {
		for (Page p : pages) {
			for (Section s : p.sections()) {
				for (Row r : s.rows()) {
					if (r.toggle() && r.module().id().equals(moduleId)) {
						return p;
					}
				}
			}
		}
		return null;
	}

	/** The settings page {@code key} ("general", "graphics", "performance", "theme"...), or null when this line has none. */
	public @Nullable Page page(String key) {
		for (Page p : pages) {
			if (p.key().equals(key)) {
				return p;
			}
		}
		return null;
	}

	public @Nullable Mod mod(String key) {
		for (Mod m : mods) {
			if (m.key().equals(key)) {
				return m;
			}
		}
		return null;
	}

	/** Client settings the Theme page shows (its Appearance and Sounds), so General doesn't list them again. */
	static final List<SettingDescriptor<?>> ON_THEME_PAGE = List.of(ControlSettings.SOUNDS, ControlSettings.VOLUME, GameOptions.MENU_SOUND,
		GameOptions.MENU_GLASS, GameOptions.MENU_BACKGROUND);

	/**
	 * Flint's client settings a catalog row can name as {@code global/<id>}. Not listed (their values are kept, nothing shows
	 * them): Interface size and the older UI scaling slider (Menu size is the one size setting), High-contrast outlines and Follow Minecraft's
	 * reduced motion (they changed only Flint's older screens), and Gameplay motion blur with its strength (the Motion Blur
	 * mod is the one switch for that effect; the row stays while an old setting has it on, so it can be turned off). Nor are
	 * Borderless fullscreen (Graphics › Fullscreen mode sets it with F11, {@code minecraft/fullscreenMode}) and Flint's background
	 * limiter (Limit when unfocused / idle, the idle minutes and seconds, Inactive FPS): Performance › In the background's rows
	 * set them where Dynamic FPS doesn't run ({@code MinecraftOptions}), so the background has one set of rows.
	 */
	static final List<SettingDescriptor<?>> GLOBALS = List.of(ControlSettings.SOUNDS, ControlSettings.VOLUME, ControlSettings.ANIMATIONS,
		ControlSettings.TRANSITION_BLUR, ControlSettings.GAMEPLAY_BLUR, ControlSettings.SHOW_WITH_DEBUG_SCREEN,
		GameOptions.MENU_KEY, GameOptions.MENU_KEY_CHOICE, GameOptions.HUD_EDITOR_KEY, GameOptions.NO_HOTBAR_LOOPING, GameOptions.MINIMAL_BOBBING, GameOptions.CLOCK_24H, GameOptions.LEAVE_KEY,
		GameOptions.LEAVE_CONFIRM, GameOptions.MOD_KEYS,
		GameOptions.SMOOTH_SHARING, GameOptions.HUD_SCALE_STEP, GameOptions.MENU_SIZE, GameOptions.MENU_TRANSPARENCY,
		GameOptions.MENU_BLUR,
		GameOptions.MENU_SOUND, GameOptions.FLINT_BADGE, GameOptions.SHARE_PRESENCE, GameOptions.STORE_CAPES, GameOptions.OTHERS_COSMETICS,
		GameOptions.CAPE_ELYTRA, GameOptions.VANILLA_MAIN_MENU, GameOptions.VANILLA_PAUSE, GameOptions.WATERMARK, GameOptions.FRIEND_MESSAGE_NOTICES, GameOptions.FRIEND_NOTICES,
		GameOptions.QUICK_LOADING_SCREEN, GameOptions.MENU_GLASS, GameOptions.MENU_BACKGROUND,
		// 1.0.9: General's new rows
		GameOptions.NO_HOTBAR_SCROLLING, GameOptions.FRIEND_ONLINE_NOTICES, GameOptions.MODERN_KEYS,
		GameOptions.MOD_KEY_NOTICES, GameOptions.NEXT_PROFILE_KEY);

	/** Parses and resolves a catalog; an unknown module, setting or icon is an error (the test reads the shipped file). */
	static Catalog read(Reader reader) {
		JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
		Map<String, Icon> extraIcons = new LinkedHashMap<>();
		if (root.has("extraIcons")) {
			for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("extraIcons").entrySet()) {
				extraIcons.put(e.getKey(), Icon.valueOf(e.getValue().getAsString()));
			}
		}
		List<Page> pages = new ArrayList<>();
		for (JsonElement e : root.getAsJsonArray("pages")) {
			JsonObject o = e.getAsJsonObject();
			String unavailable = o.has("unavailable") ? o.get("unavailable").getAsString() : null;
			pages.add(new Page(o.get("key").getAsString(), o.get("name").getAsString(), withTheme(o.get("key").getAsString(),
				sections(o.getAsJsonArray("sections"), unavailable)), unavailable));
		}
		List<Mod> mods = new ArrayList<>();
		List<Spec> specs = new ArrayList<>();
		Set<String> last = new java.util.LinkedHashSet<>();
		for (JsonElement e : root.getAsJsonArray("mods")) {
			JsonObject o = e.getAsJsonObject();
			if (o.has("members")) {
				specs.add(spec(o));
				continue;
			}
			if (o.has("last") && o.get("last").getAsBoolean()) {
				last.add(o.get("key").getAsString());
			}
			EnumSet<Category> categories = EnumSet.noneOf(Category.class);
			for (JsonElement c : o.getAsJsonArray("categories")) {
				Category category = Category.of(c.getAsString());
				if (category == null) {
					throw new IllegalArgumentException("unknown category " + c);
				}
				categories.add(category);
			}
			ModuleDescriptor module = o.has("flint") ? ModuleRegistry.get(o.get("flint").getAsString()) : null;
			String unavailable = o.has("unavailable") ? o.get("unavailable").getAsString() : null;
			String description = o.get("description").getAsString();
			mods.add(new Mod(o.get("key").getAsString(), o.get("name").getAsString(), description.isEmpty() && module != null ? module.description()
				: description, Icon.valueOf(o.get("icon").getAsString()), categories, module, sections(o.getAsJsonArray("sections"), unavailable),
				false, unavailable));
		}
		return complete(mods, pages, extraIcons, last, specs);
	}

	/** A grid card of the file ({@code "members"}): see {@link Spec}. */
	private static Spec spec(JsonObject o) {
		EnumSet<Category> categories = EnumSet.noneOf(Category.class);
		for (JsonElement c : o.getAsJsonArray("categories")) {
			Category category = Category.of(c.getAsString());
			if (category == null) {
				throw new IllegalArgumentException("unknown category " + c);
			}
			categories.add(category);
		}
		List<String> members = new ArrayList<>();
		for (JsonElement m : o.getAsJsonArray("members")) {
			// A module this build leaves out (Recap without FlintFeatures.RECAP) is simply not there; CatalogTest checks the ids.
			members.add(m.getAsString());
		}
		Map<String, String> titles = new LinkedHashMap<>();
		if (o.has("titles")) {
			for (Map.Entry<String, JsonElement> t : o.getAsJsonObject("titles").entrySet()) {
				titles.put(t.getKey(), t.getValue().getAsString());
			}
		}
		Set<String> expand = new java.util.LinkedHashSet<>();
		if (o.has("expand")) {
			for (JsonElement x : o.getAsJsonArray("expand")) {
				expand.add(x.getAsString());
			}
		}
		List<Section> links = new ArrayList<>();
		if (o.has("links")) {
			for (JsonElement l : o.getAsJsonArray("links")) {
				JsonObject link = l.getAsJsonObject();
				Row r = row(link.get("label").getAsString(), "link", link.get("bind").getAsString());
				if (!LINK.equals(r.action())) {
					throw new IllegalArgumentException("a card's link must be link/<module id>: " + link);
				}
				links.add(new Section(link.get("title").getAsString(), List.of(r)));
			}
		}
		boolean group = o.has("group") ? o.get("group").getAsBoolean() : members.size() > 1;
		String tagline = o.has("tagline") ? o.get("tagline").getAsString() : null;
		return new Spec(o.get("key").getAsString(), o.get("name").getAsString(), o.has("description") ? o.get("description").getAsString() : "",
			tagline, Icon.valueOf(o.get("icon").getAsString()), categories, members, group, titles, expand, links);
	}

	/** {@code whole}: why the whole mod or page is unavailable, which its rows then don't repeat (their reason becomes ""). */
	private static List<Section> sections(JsonArray array, @Nullable String whole) {
		List<Section> sections = new ArrayList<>();
		for (JsonElement e : array) {
			JsonObject o = e.getAsJsonObject();
			List<Row> rows = new ArrayList<>();
			for (JsonElement r : o.getAsJsonArray("rows")) {
				JsonObject row = r.getAsJsonObject();
				Row made = row(row.get("label").getAsString(), row.get("kind").getAsString(), row.has("bind") ? row.get("bind").getAsString() : null);
				String why = row.has("unavailable") ? row.get("unavailable").getAsString() : null;
				rows.add(why == null ? made : new Row(made.label(), made.kind(), made.module(), made.setting(), made.global(), made.look(),
					why.equals(whole) ? "" : why));
			}
			sections.add(new Section(o.get("title").getAsString(), rows));
		}
		return sections;
	}

	private static Row row(String label, String kind, @Nullable String bind) {
		if (bind == null) {
			return new Row(label, kind, null, null, false);
		}
		int slash = bind.indexOf('/');
		String owner = bind.substring(0, slash);
		String id = bind.substring(slash + 1);
		if (id.startsWith("look.")) {
			SettingDescriptor<?> field = Appearance.field(id.substring(5));
			if (field == null) {
				throw new IllegalArgumentException("no HUD look field " + bind);
			}
			if (owner.equals("profile")) {
				return new Row(label, kind, null, field, false, true);
			}
			ModuleDescriptor module = ModuleRegistry.get(owner);
			if (!panelLook(module)) {
				throw new IllegalArgumentException(owner + " draws its own look (" + bind + ")");
			}
			return new Row(label, kind, module, field, false, true);
		}
		if (owner.equals("global")) {
			for (SettingDescriptor<?> g : GLOBALS) {
				if (g.id().equals(id)) {
					return new Row(label, kind, null, g, true);
				}
			}
			throw new IllegalArgumentException("no Flint client setting " + id);
		}
		if (owner.equals("minecraft")) {
			SettingDescriptor<?> option = VideoOptions.byId(id);
			if (option == null) {
				throw new IllegalArgumentException("no Minecraft option " + id);
			}
			return new Row(label, kind, null, option, true);
		}
		if (owner.equals("action")) {
			if (!ACTIONS.contains(id)) {
				throw new IllegalArgumentException("no action " + id);
			}
			return new Row(label, kind, null, null, true, false, null, id);
		}
		if (owner.equals(LINK)) {
			return new Row(label, kind, ModuleRegistry.get(id), null, false, false, null, LINK);
		}
		ModuleDescriptor module = ModuleRegistry.get(owner);
		if (id.equals("@enabled")) {
			return new Row(label, kind, module, null, false);
		}
		SettingDescriptor<?> setting = module.setting(id);
		if (setting == null) {
			throw new IllegalArgumentException("no setting " + bind);
		}
		return new Row(label, kind, module, setting, false);
	}

	/**
	 * Adds what the file leaves implicit: each Flint module's settings that no row names (under "More in Flint" on the mod
	 * that has that module), Flint's own client settings on the General tab, and a card for every Flint module no
	 * reference mod covers. The cards the file marks {@code "last"} (Music Player) go after all the others, in the file's
	 * order.
	 */
	private static Catalog complete(List<Mod> given, List<Page> pages, Map<String, Icon> icons, Set<String> last, List<Spec> specs) {
		// A mod Flint doesn't have is a preview of what's coming, so none of its rows work there: a Flint setting one names
		// stays on its own module's card instead (Animations names Hurt Cam's strength and Damage Tint's switch).
		List<Mod> mods = new ArrayList<>(given.size());
		for (Mod m : given) {
			mods.add(m.module() == null ? preview(m) : m);
		}
		Set<SettingDescriptor<?>> named = Collections.newSetFromMap(new IdentityHashMap<>());
		Set<String> looks = new java.util.HashSet<>();
		Map<String, Integer> home = new LinkedHashMap<>();
		for (int i = 0; i < mods.size(); i++) {
			Mod m = mods.get(i);
			if (m.module() != null) {
				home.put(m.module().id(), i);
			}
			collect(m.sections(), named, looks);
		}
		for (Page p : pages) {
			collect(p.sections(), named, looks);
		}
		// A module switched by a row of a mod (not its card) lives on that mod's page.
		for (int i = 0; i < mods.size(); i++) {
			for (Section s : mods.get(i).sections()) {
				for (Row r : s.rows()) {
					if (r.toggle()) {
						home.putIfAbsent(r.module().id(), i);
					}
				}
			}
		}
		// A module switched by a row of a settings page (1.0.9: Toast Control, Reconnect, Clumps...) lives on that page, in that
		// section: its other settings follow its switch there, and it has no card.
		List<Page> pagesDone = new ArrayList<>(pages);
		Map<String, int[]> onPage = new LinkedHashMap<>();
		for (int p = 0; p < pages.size(); p++) {
			List<Section> sections = pages.get(p).sections();
			for (int s = 0; s < sections.size(); s++) {
				for (Row r : sections.get(s).rows()) {
					if (r.toggle() && !home.containsKey(r.module().id())) {
						onPage.putIfAbsent(r.module().id(), new int[] {p, s});
					}
				}
			}
		}
		List<Mod> done = new ArrayList<>(mods);
		for (ModuleDescriptor module : ModuleRegistry.all()) {
			Integer at = home.get(module.id());
			List<Section> rest = leftovers(module, named);
			if (panelLook(module)) {
				List<Row> lookRows = new ArrayList<>();
				for (SettingDescriptor<?> field : Appearance.FIELDS) {
					if (!looks.contains(module.id() + "/" + field.id()) && !ownColors(module, field)) {
						lookRows.add(new Row(titleCase(field.label()), kindOf(field), module, field, false, true));
					}
				}
				if (!lookRows.isEmpty()) {
					rest.add(new Section(MORE + " · Look", lookRows));
				}
			}
			int[] page = at == null ? onPage.get(module.id()) : null;
			if (page != null) {
				if (!rest.isEmpty()) {
					Page p = pagesDone.get(page[0]);
					List<Section> sections = new ArrayList<>(p.sections());
					List<Row> rows = new ArrayList<>(sections.get(page[1]).rows());
					for (Section s : rest) {
						rows.addAll(s.rows());
					}
					sections.set(page[1], new Section(sections.get(page[1]).title(), rows));
					pagesDone.set(page[0], new Page(p.key(), p.name(), sections, p.unavailable()));
				}
				continue;
			}
			if (at != null) {
				if (!rest.isEmpty()) {
					Mod m = done.get(at);
					done.set(at, new Mod(m.key(), m.name(), m.description(), m.icon(), m.categories(), m.module(), joined(m.sections(), rest, folded(module)), m.extra(),
						m.unavailable()));
				}
				continue;
			}
			EnumSet<Category> categories = EnumSet.noneOf(Category.class);
			if (module.hud()) {
				categories.add(Category.HUD);
			}
			if (module.category() == com.flintclient.client.control.model.Category.COMBAT) {
				categories.add(Category.PVP);
			}
			// Winter Music shows only while a season is on with its effects (the app's "Seasonal effects" off: no card, no music).
			if (module.requirement() == com.flintclient.client.control.model.ModuleDescriptor.Requirement.SEASON
				&& !(com.flintclient.client.season.Season.on() && com.flintclient.client.season.Season.state().effects())) {
				continue;
			}
			// A module Flint keeps switched off (it needs another company's permission) gets no card.
			if (!module.status().usable()) {
				continue;
			}
			// Its own card: the Mod section (toggle key) first, as on every other page.
			List<Section> own = joined(List.of(), rest, folded(module));
			own.sort(java.util.Comparator.comparing(s -> !s.title().equals("Mod")));
			if (module.id().equals(com.flintclient.client.control.model.mods.MusicMods.WinterMusic.ID)) {
				// The music's credits, last on its page: each recording's performers, as Musopen asks.
				List<Row> credits = new ArrayList<>();
				for (String line : com.flintclient.client.control.model.mods.MusicMods.WinterMusic.CREDIT_LINES) {
					credits.add(new Row(line, "other", module, null, false, false, null, CREDIT));
				}
				own.add(new Section("Music credits", credits));
			}
			done.add(new Mod(module.id(), module.name(), module.description(), icons.getOrDefault(module.id(), Icon.GAUGE), categories, module, own, true));
		}
		List<Row> clientRows = new ArrayList<>();
		for (SettingDescriptor<?> g : GLOBALS) {
			if (!named.contains(g) && !ON_THEME_PAGE.contains(g)) {
				clientRows.add(new Row(g.label(), kindOf(g), null, g, true));
			}
		}
		// The reference lists mods alphabetically by key; Flint's own modules slot in among them. A card marked "last" closes the
		// list (as the reference's Media Player does).
		done.sort(java.util.Comparator.comparing(Mod::sortKey));
		for (String key : last) {
			for (int i = 0; i < done.size(); i++) {
				if (done.get(i).key().equals(key)) {
					done.add(done.remove(i));
					break;
				}
			}
		}
		// The profile's own HUD look (every module that doesn't choose its own follows it); the layout keeps no label switch.
		List<Row> profileLook = new ArrayList<>();
		for (SettingDescriptor<?> field : Appearance.FIELDS) {
			if (field != Appearance.SHOW_LABEL && !looks.contains("profile/" + field.id())) {
				profileLook.add(new Row(field.label(), kindOf(field), null, field, false, true));
			}
		}
		if (!pagesDone.isEmpty()) {
			Page general = pagesDone.get(0);
			List<Section> sections = new ArrayList<>(general.sections());
			// The menu's own key leads the Keybinds section.
			List<Row> menuKey = new ArrayList<>();
			clientRows.removeIf(row -> row.setting() == GameOptions.MENU_KEY && menuKey.add(row));
			for (int i = 0; i < sections.size() && !menuKey.isEmpty(); i++) {
				if (sections.get(i).title().equals("Keybinds")) {
					List<Row> rows = new ArrayList<>(menuKey);
					rows.addAll(sections.get(i).rows());
					sections.set(i, new Section("Keybinds", rows));
					menuKey.clear();
				}
			}
			clientRows.addAll(0, menuKey);
			// The Flint mark on nametags (and showing yours to others) is one of Flint's own touches: in plain view, not in the folded extras.
			List<Row> nametags = new ArrayList<>();
			clientRows.removeIf(row -> (row.setting() == GameOptions.FLINT_BADGE || row.setting() == GameOptions.SHARE_PRESENCE) && nametags.add(row));
			if (!nametags.isEmpty()) {
				sections.add(new Section("Nametags", nametags));
			}
			// What players equipped in the Flint Store (in the launcher): beside the marks, also in plain view.
			List<Row> cosmetics = new ArrayList<>();
			clientRows.removeIf(row -> (row.setting() == GameOptions.STORE_CAPES || row.setting() == GameOptions.OTHERS_COSMETICS
				|| row.setting() == GameOptions.CAPE_ELYTRA) && cosmetics.add(row));
			if (!cosmetics.isEmpty()) {
				sections.add(new Section("Cosmetics", cosmetics));
			}
			if (!clientRows.isEmpty()) {
				sections.add(new Section(MORE, clientRows));
			}
			if (!profileLook.isEmpty()) {
				// 1.0.9: the profile's HUD look sits right after General › HUD (its own link in the Settings nav), else last.
				int hud = -1;
				for (int i = 0; i < sections.size(); i++) {
					if (sections.get(i).title().equals("HUD")) {
						hud = i;
					}
				}
				if (hud >= 0) {
					sections.add(hud + 1, new Section("HUD look", profileLook));
				} else {
					sections.add(new Section(MORE + " · HUD look (this profile)", profileLook));
				}
			}
			pagesDone.set(0, new Page(general.key(), general.name(), sections, general.unavailable()));
		}
		// A mod Flint can't offer at all (it needs another company's service) isn't listed; a working mod or tab lists only
		// the rows Flint runs, so nothing on a page is a placeholder.
		done.removeIf(m -> m.unavailable() != null);
		done.replaceAll(m -> m.module() == null ? m : new Mod(m.key(), m.name(), m.description(), m.icon(), m.categories(), m.module(),
			working(m.sections()), m.extra(), null));
		pagesDone.replaceAll(p -> p.unavailable() != null ? p : new Page(p.key(), p.name(), working(p.sections()), null));
		return new Catalog(done, pagesDone, specs);
	}

	/** This catalog as {@code e} runs it: the mods it runs, each page and mod with only the rows it honours, and no empty page. */
	public Catalog on(Engine e) {
		List<Mod> mods = new ArrayList<>();
		for (Mod m : mods()) {
			if (m.module() != null && e.runs(m.module())) {
				mods.add(new Mod(m.key(), m.name(), m.description(), m.icon(), m.categories(), m.module(), shown(m.sections(), e), m.extra(),
					m.unavailable()));
			}
		}
		List<Page> pages = new ArrayList<>();
		for (Page p : pages()) {
			// A page Flint can't offer stays as it is (the window leaves it out on every line).
			List<Section> sections = p.unavailable() != null ? p.sections() : shown(p.sections(), e);
			if (!sections.isEmpty()) {
				pages.add(new Page(p.key(), p.name(), sections, p.unavailable()));
			}
		}
		return new Catalog(mods, pages, specs);
	}

	/** {@code sections} with only the rows {@code e} honours (a link to a mod only when it runs the mod), leaving out empty ones. */
	private static List<Section> shown(List<Section> sections, Engine e) {
		List<Section> out = new ArrayList<>(sections.size());
		for (Section s : sections) {
			List<Row> rows = new ArrayList<>(s.rows().size());
			for (Row r : s.rows()) {
				if ((r.module() == null || e.runs(r.module())) && e.shows(r)) {
					rows.add(r);
				}
			}
			if (!rows.isEmpty()) {
				out.add(rows.size() == s.rows().size() ? s : new Section(s.title(), rows));
			}
		}
		return out;
	}

	/** {@code sections} with only the rows Flint runs, leaving out a section that has none. */
	private static List<Section> working(List<Section> sections) {
		List<Section> out = new ArrayList<>(sections.size());
		for (Section s : sections) {
			List<Row> rows = s.rows().stream().filter(Row::inFlint).toList();
			if (!rows.isEmpty()) {
				out.add(rows.size() == s.rows().size() ? s : new Section(s.title(), rows));
			}
		}
		return out;
	}

	private static void collect(List<Section> sections, Set<SettingDescriptor<?>> named, Set<String> looks) {
		for (Section s : sections) {
			for (Row r : s.rows()) {
				if (r.look()) {
					looks.add((r.module() != null ? r.module().id() : "profile") + "/" + r.setting().id());
				} else if (r.setting() != null) {
					named.add(r.setting());
				}
			}
		}
	}

	/** Whether {@code module} is drawn in the HUD look ({@link Appearance}): a HUD module that doesn't set its own look. */
	public static boolean panelLook(ModuleDescriptor module) {
		return module.hud() && module.boxStyle() == null && !module.drawnByMinecraft() && module.status().usable();
	}

	/**
	 * A HUD look field a module's page leaves out because the module's own settings say it more plainly: Music Player's Accent and
	 * Text choices stand for the look's accent and text colours (their "HUD style" follows the look, so a colour set in the HUD
	 * editor still shows), and it has no label.
	 */
	static boolean ownColors(ModuleDescriptor module, SettingDescriptor<?> field) {
		return module.id().equals(com.flintclient.client.control.model.mods.MusicMods.MusicPlayer.ID)
			&& (field == Appearance.TEXT_COLOR || field == Appearance.ACCENT_COLOR || field == Appearance.SHOW_LABEL);
	}

	/** {@code mod} with none of its rows bound to Flint. */
	private static Mod preview(Mod mod) {
		List<Section> sections = new ArrayList<>(mod.sections().size());
		for (Section s : mod.sections()) {
			List<Row> rows = new ArrayList<>(s.rows().size());
			for (Row r : s.rows()) {
				rows.add(r.inFlint() ? new Row(r.label(), r.kind(), null, null, false, false, r.unavailable()) : r);
			}
			sections.add(new Section(s.title(), rows));
		}
		return new Mod(mod.key(), mod.name(), mod.description(), mod.icon(), mod.categories(), null, sections, mod.extra(), mod.unavailable());
	}

	/** Flint's sections a page folds until opened: the fine detail most players never change. */
	private static final Set<String> FOLDED = Set.of("Advanced", "Background and Border", "Look");

	/**
	 * The titles of {@code module}'s own advanced sections ({@link SettingSection#advanced}, in the page's Title Case): they fold
	 * too, as the module asked (Minimap's Look, Cave Mode and Entity Details, 1.0.8).
	 */
	private static Set<String> folded(ModuleDescriptor module) {
		Set<String> out = new java.util.HashSet<>();
		for (SettingSection section : module.sections()) {
			if (section.advanced()) {
				out.add(titleCase(section.title()));
			}
		}
		return out;
	}

	/**
	 * A page's sections with a module's leftover ones ({@link #leftovers}) added: one whose title the page already has joins
	 * that section (a page never shows two of the same name); the rest follow, open, except the {@link #FOLDED} detail and the
	 * module's own advanced sections ({@code folded}).
	 */
	private static List<Section> joined(List<Section> page, List<Section> rest, Set<String> folded) {
		List<Section> out = new ArrayList<>(page);
		for (Section s : rest) {
			String title = s.title().substring(MORE.length() + 3);
			int same = -1;
			for (int i = 0; i < out.size(); i++) {
				if (out.get(i).title().equalsIgnoreCase(title)) {
					same = i;
				}
			}
			if (same >= 0) {
				List<Row> rows = new ArrayList<>(out.get(same).rows());
				rows.addAll(s.rows());
				out.set(same, new Section(out.get(same).title(), rows));
			} else {
				out.add(new Section(FOLDED.contains(title) || folded.contains(title) ? s.title() : title, s.rows()));
			}
		}
		return out;
	}

	/** A Flint label in the reference's Title Case ("Background and Border"); words already capitalized are kept. */
	static String titleCase(String label) {
		StringBuilder out = new StringBuilder(label.length());
		boolean first = true;
		for (String word : label.split(" ", -1)) {
			if (!first) {
				out.append(' ');
			}
			boolean small = !first && SMALL_WORDS.contains(word);
			out.append(!small && !word.isEmpty() && Character.isLowerCase(word.charAt(0)) ? Character.toUpperCase(word.charAt(0)) + word.substring(1) : word);
			first = false;
		}
		return out.toString();
	}

	private static final Set<String> SMALL_WORDS = Set.of("a", "an", "and", "as", "at", "by", "for", "in", "of", "on", "or", "per", "the", "to", "vs",
		"with");

	/**
	 * {@code module}'s settings no row names, in its own sections, titled "More in Flint · <section>". A module whose page is its
	 * own panel ({@link ModuleDescriptor#ownPage}, Item Customizer) shows the rest itself: only its Mod section comes as rows.
	 */
	private static List<Section> leftovers(ModuleDescriptor module, Set<SettingDescriptor<?>> named) {
		List<Section> rest = new ArrayList<>();
		for (SettingSection section : module.sections()) {
			if (module.ownPage() && !section.title().equals("Mod")) {
				continue;
			}
			List<Row> rows = new ArrayList<>();
			for (SettingDescriptor<?> setting : section.settings()) {
				if (!named.contains(setting)) {
					rows.add(new Row(titleCase(setting.label()), kindOf(setting), module, setting, false));
				}
			}
			if (!rows.isEmpty()) {
				rest.add(new Section(MORE + " · " + titleCase(section.title()), rows));
			}
		}
		return rest;
	}

	/** The catalog's word for how a Flint setting is edited. */
	static String kindOf(SettingDescriptor<?> setting) {
		// (instanceof, not a switch with patterns: the shared sources build for Java 17 too, Minecraft 1.19.x)
		if (setting instanceof com.flintclient.client.control.model.BoolSetting) {
			return "toggle";
		}
		if (setting instanceof com.flintclient.client.control.model.IntSetting || setting instanceof com.flintclient.client.control.model.FloatSetting) {
			return "slider";
		}
		if (setting instanceof com.flintclient.client.control.model.RgbSetting || setting instanceof com.flintclient.client.control.model.ColorSetting) {
			return "color";
		}
		if (setting instanceof com.flintclient.client.control.model.ChoiceSetting<?> || setting instanceof com.flintclient.client.control.model.OptionSetting) {
			return "choice";
		}
		if (setting instanceof com.flintclient.client.control.model.KeySetting) {
			return "key";
		}
		return setting instanceof com.flintclient.client.control.model.TextSetting ? "text" : "list";
	}
}
