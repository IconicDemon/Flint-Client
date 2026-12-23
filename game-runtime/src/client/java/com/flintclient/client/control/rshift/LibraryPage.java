package com.flintclient.client.control.rshift;

import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.module.account.LauncherLink.LinkException;
import com.flintclient.client.module.social.LibraryLink;
import com.flintclient.client.module.social.LibraryLink.Counts;
import com.flintclient.client.module.social.LibraryLink.Hit;
import com.flintclient.client.module.social.LibraryLink.Item;
import com.flintclient.client.module.social.MenuArt;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsChip;
import com.flintclient.client.ui.kit.ds.DsDialog;
import com.flintclient.client.ui.kit.ds.DsDropdown;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsPopover;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsSearch;
import com.flintclient.client.ui.kit.ds.DsSkeleton;
import com.flintclient.client.ui.kit.ds.DsSound;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * The in-game Library ({@link FlintLibraryScreen}), 1.0.9 design (direction A), on an opaque page: a side column ("Library",
 * Mods, Resource packs, Shaders where a shader loader runs, Your mods with its count, and this profile's card, the one place
 * that names the game version) and the page beside it. A browse page has its title, one toolbar (the source joined to the
 * search; "Sort by …"; results per page), one row of category chips ending in "More", the restart strip while mod changes wait,
 * and one closed panel holding the results as flat list rows (picture, name, author, two lines of summary, then fixed
 * downloads and action columns; packs and shaders lead with a 128×72 picture) with the pager in its footer. A result opens its
 * detail sheet ({@link LibraryDetail} in a {@link LibrarySheet}). Your mods lists what the profile has in the same rows, with a
 * ⋯ menu (Turn on for packs, Show in folder, Remove after a confirmation) and Undo for a removal waiting on a restart.
 * Descriptions never recommend another client or launcher ({@link ModText}).
 *
 * <p>Everything goes through the Flint app ({@link LibraryLink}): searches, installs and removals are the app's own, asked off
 * the render thread. Results per page (10, 20, 50 or 100; CurseForge shows at most 50), the sort and the source are remembered
 * for this profile ({@link LibraryPrefs}); an app that pages by its own size is asked again until the page is full. A mod added
 * or taken out works after a restart: the first time in a game session a dialog says so (Later, Restart now through Instant
 * Swap), then the strip keeps Restart now. Where Flint has the same mod built in, the result offers it. Sounds: confirm on an
 * install, error when one fails; everything else is silent. Sizes are kit units ({@link Ds}); colours are theme tokens.
 */
final class LibraryPage extends Node {
	/**
	 * One row (112 px at 1080p), mods and packs alike, in Browse and in Your mods: the name line and two summary lines of the
	 * 10-unit body ramp (45.5 units) with 5 units above and below. A pack's or shader's row carries its 128×72 picture.
	 */
	static final float ROW_H = 56;
	static final float PACK_ROW_H = 56;
	/** A pack's or shader's picture in its row: 128×72 px (16:9), the featured preview, else its pack.png whole. */
	static final float THUMB_W = 64;
	static final float THUMB_H = 36;
	/** A mod's picture: 64 px. */
	static final float ICON_ROW = 32;
	/** The fixed right columns of every row: downloads (112 px, right-aligned, its mark at a fixed x) and the action (168 px). */
	static final float COUNT_W = 56;
	static final float ACTION_W = 84;
	/** The panel's footer (the pager, or Your mods' note): 64 px, a small control with 5 units above and below. */
	static final float FOOTER_H = 32;
	private static final long TYPE_DELAY = 280;
	/** Results per page the player can pick, and CurseForge's most. */
	static final int[] PER_PAGE = {10, 20, 50, 100};
	static final int CURSEFORGE_MAX = 50;
	/** The app pages no further than this offset. */
	static final int MAX_OFFSET = 9000;

	enum Tab {
		MODS("Mods", "mod", DsIcon.PUZZLE, "Search mods"),
		PACKS("Resource packs", "resourcepack", DsIcon.PHOTO, "Search resource packs"),
		SHADERS("Shaders", "shader", DsIcon.SUN, "Search shaders"),
		YOURS("Your mods", null, DsIcon.FOLDER, "Search your mods");

		final String text;
		final @Nullable String kind;
		final DsIcon icon;
		final String hint;

		Tab(String text, @Nullable String kind, DsIcon icon, String hint) {
			this.text = text;
			this.kind = kind;
			this.icon = icon;
			this.hint = hint;
		}
	}

	/**
	 * The same thing built into Flint, by the project's slug (letters and digits only): offered on the result as Flint's own
	 * mod, on at once.
	 */
	private static final Map<String, String> BUILT_IN = new HashMap<>();

	static {
		String[][] pairs = {
			{"appleskin", "saturation"}, {"zoomify", "zoom"}, {"okzoomer", "zoom"}, {"logicalzoom", "zoom"}, {"wizoom", "zoom"},
			{"freelook", "freelook"}, {"perspectivemodredux", "freelook"}, {"3dskinlayers", "3d_skins"}, {"skinlayers3d", "3d_skins"},
			{"betterf3", "custom_f3"}, {"shulkerboxtooltip", "shulker_preview"}, {"controlling", "keybind_search"},
			{"xaerosminimap", "minimap"}, {"xaerosworldmap", "world_map"}, {"togglesprint", "toggle_sneak_sprint"},
			{"soundphysicsremastered", "sound_physics"}, {"clumps", "clumps"}, {"nochatreports", "no_chat_reports"},
			{"fallingleaves", "falling_leaves"}, {"itemphysic", "item_physics"}, {"itemphysiclite", "item_physics"},
			{"autoreconnect", "reconnect"}, {"waveycapes", "wavy_capes"}, {"chunkborders", "chunk_borders"},
		};
		for (String[] p : pairs) {
			BUILT_IN.put(p[0], p[1]);
		}
	}

	private static final ExecutorService WORKER = worker();
	/** Installs run here, one thread each (they wait on a download for minutes), so searches, plans and removes never queue behind them. */
	private static final ExecutorService INSTALLS = installs();
	private static final String[] SOURCES = {"modrinth", "curseforge"};
	private static final String[] SOURCE_NAMES = {"Modrinth", "CurseForge"};
	private static final String[] SORTS = {"relevance", "downloads", "updated"};
	/**
	 * The sort's words sit inside its dropdown ("Sort by downloads"), no loose label beside it, and no colon: at 720p and below
	 * the face's colon is two faint dots, so the words carry it.
	 */
	private static final String[] SORT_NAMES = {"Sort by relevance", "Sort by downloads", "Sort by last update"};

	private final Object screen;
	private final Consumer<Object> openScreen;
	private final @Nullable LibraryLink link = LibraryLink.get();
	private final Queue<Runnable> answers = new ConcurrentLinkedQueue<>();
	private final LibraryPrefs prefs = LibraryPrefs.load();

	// ---------- the side column (no Back: the top bar's X closes) ----------
	private final TextLine sideTitle = DsType.line(DsType.HEADLINE, "Library");
	private final List<NavItem> nav = new ArrayList<>();
	private final TextLine profileLabel = DsType.line(DsType.CAPTION, "This profile");
	private final TextLine profileGame = DsType.line(DsType.LABEL, "");
	private final TextLine profileCounts = DsType.line(DsType.CAPTION, "");
	private float sideDividerY;
	private float profileY;

	// ---------- the page ----------
	/** The page's title alone: where results come from is the source dropdown, what they fit is the profile card. */
	private final TextLine pageTitle = DsType.line(DsType.HEADLINE, "Mods");
	private final DsDropdown source;
	private final DsSearch search = new DsSearch("Search mods");
	private final DsDropdown sort;
	private final DsDropdown perPage;
	/**
	 * Modrinth's categories for this page, as one row of chips under the search ("All" first); those that don't fit go in
	 * the last chip's menu ("More"). Not on CurseForge or Your mods.
	 */
	private final List<DsChip> chips = new ArrayList<>();
	private final List<String[]> hiddenCategories = new ArrayList<>();
	private final DsChip moreChip;
	private String category = "";
	private final DsButton restartButton;
	private final TextLine waitingTitle = DsType.line(DsType.LABEL, "");
	private final TextLine waitingNote = DsType.line(DsType.BODY, "");
	private final Results results = new Results();
	private final DsScroll scroll;
	private @Nullable Node state;
	private String stateKey = "";
	private final Pager pager = new Pager();
	/**
	 * Your mods' footer note, inside the panel, only while the list has items (the menu key drawn as a key cap; with no key on
	 * the menu, another mod having Right Shift, the note names the Flint menu instead).
	 */
	private final TextLine yoursNoteA = DsType.line(DsType.BODY, "Flint's built-in mods live in the");
	private final TextLine yoursKey = DsType.line(DsType.CAPTION, "Right Shift");
	private final TextLine yoursNoteB = DsType.line(DsType.BODY, "menu.");
	private final TextLine yoursNoteKeyless = DsType.line(DsType.BODY, "Flint's built-in mods are on the Mods page.");
	/** Your mods with 3 items or fewer: Browse mods in the footer. */
	private final DsButton browseButton;
	/** A short message over the content (installed, removed, couldn't): anchored to the results, never over the pager. */
	private final TextLine noticeLine = DsType.line(DsType.LABEL, "");
	private boolean noticeBad;
	private long noticeAt = Long.MIN_VALUE;
	private long noticeMillis;
	private float headerY;
	private float waitingY;
	private float waitingH;
	private float listTop;
	private float listBottom;
	/** The closed panel the results sit in (1 px border, the kit's card radius) and its footer's top. */
	private float panelX;
	private float panelY;
	private float panelW;
	private float panelH;
	private float footerY;

	// ---------- what is shown ----------
	private Tab tab = Tab.MODS;
	private Counts counts = Counts.NONE;
	private List<Hit> hits = List.of();
	private long total;
	private int page;
	private boolean searching;
	private @Nullable String problem;
	private int searchSeq;
	private long typedAt = Long.MIN_VALUE;
	private String asked = "";
	/** Installs and removals going on, by project id or file name. */
	private final Map<String, String> busy = new HashMap<>();
	/**
	 * The restart dialog showed in this game session (closing it means later mod changes only say so on their row): once a
	 * session, as the class lives as long as the game does.
	 */
	private static boolean restartOffered;
	/** The "Restarting Minecraft…" dialog while a restart goes on. */
	private @Nullable DsDialog restartingCard;
	private long restartAskedAt = Long.MIN_VALUE;
	/** The detail sheet showing now (its hit follows installs and removals). */
	private @Nullable LibraryDetail detail;
	private @Nullable DsPopover menu;

	LibraryPage(Object screen, Consumer<Object> openScreen) {
		this.screen = screen;
		this.openScreen = openScreen;
		for (Tab t : Tab.values()) {
			// A Minecraft no shader loader runs on (1.8.9) has no Shaders page.
			if (t != Tab.SHADERS || MenuHost.shadersOffered()) {
				nav.add(add(new NavItem(t)));
			}
		}
		int src = Math.max(0, indexOf(SOURCES, prefs.source()));
		source = add(new DsDropdown(SOURCE_NAMES, src, i -> {
			onSourceChanged(i);
			focusSearch();
		}));
		source.name("Source: Modrinth or CurseForge");
		add(search).name("Search mods");
		search.onChange(text -> {
			typedAt = Clock.millis();
			if (tab == Tab.YOURS) {
				showYours();
			}
		});
		// Enter searches at once (the typing pause is skipped, never waited on).
		search.onSubmit(text -> {
			typedAt = Long.MIN_VALUE;
			if (tab != Tab.YOURS) {
				page = 0;
				runSearch();
			}
		});
		sort = add(new DsDropdown(SORT_NAMES, 0, i -> {
			prefs.setSort(SORTS[i]);
			page = 0;
			runSearch();
		}));
		sort.name("Sort");
		perPage = add(new DsDropdown(perPageNames(false), 0, i -> {
			prefs.setPerPage(PER_PAGE[Math.min(i, PER_PAGE.length - 1)]);
			page = 0;
			runSearch();
		}));
		perPage.name("Results per page");
		syncPerPage();
		moreChip = add(new MoreChip(this::openMoreCategories));
		moreChip.name("More categories");
		moreChip.setVisible(false);
		restartButton = add(new DsButton("Restart now", DsButton.Kind.PRIMARY, this::restartNow).size(DsButton.Size.SM));
		restartButton.name("Restart now");
		restartButton.setVisible(false);
		browseButton = add(new DsButton("Browse mods", DsButton.Kind.SECONDARY, () -> pick(Tab.MODS)).size(DsButton.Size.SM));
		browseButton.name("Browse mods");
		browseButton.setVisible(false);
		// Rows are clipped inside the panel and fade out over its edge where more lies beyond (a row is never sliced flat by the
		// footer or the panel's top).
		scroll = add(new DsScroll(results));
		add(pager);
		syncSort();
		applyTab();
		refreshCounts();
		runSearch();
	}

	private static ExecutorService installs() {
		return java.util.concurrent.Executors.newCachedThreadPool(task -> {
			Thread thread = new Thread(task, "Flint library install");
			thread.setDaemon(true);
			thread.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
			return thread;
		});
	}

	private static ExecutorService worker() {
		ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
			Thread thread = new Thread(task, "Flint library");
			thread.setDaemon(true);
			thread.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
			return thread;
		});
		pool.allowCoreThreadTimeOut(true);
		return pool;
	}

	/** The search field (focused when the Library opens, so typing searches at once). */
	Node searchField() {
		return search;
	}

	private void focusSearch() {
		KitScreen s = screen();
		if (s != null && search.visible()) {
			if (s.focusVisible()) {
				s.focusFromKeyboard(search);
			} else {
				s.focus(search);
			}
		}
	}

	private @Nullable DsScreen dsScreen() {
		return screen instanceof DsScreen ds ? ds : null;
	}

	/** Whether mods added or taken out while this game runs wait for a restart (and this game can restart). */
	private boolean restartWaits() {
		return counts.restartChanges() > 0 && com.flintclient.client.module.social.InstantSwap.available();
	}

	private String sourceValue() {
		return SOURCES[source.selected()];
	}

	private String sourceName() {
		return SOURCE_NAMES[source.selected()];
	}

	private boolean curseforge() {
		return "curseforge".equals(sourceValue());
	}

	// ---------- results per page, sort ----------

	/** Results per page as asked, CurseForge's most at most there. */
	static int effectivePerPage(int perPage, boolean curseforge) {
		int n = perPage <= 0 ? 20 : perPage;
		return curseforge ? Math.min(n, CURSEFORGE_MAX) : Math.min(n, 100);
	}

	static String[] perPageNames(boolean curseforge) {
		List<String> out = new ArrayList<>();
		for (int n : PER_PAGE) {
			if (!curseforge || n <= CURSEFORGE_MAX) {
				out.add(n + " per page");
			}
		}
		return out.toArray(new String[0]);
	}

	private int per() {
		return effectivePerPage(prefs.perPage(), curseforge());
	}

	/** The per-page list for this source, showing the remembered value (CurseForge shows its most for 100). */
	private void syncPerPage() {
		boolean cf = curseforge();
		int want = effectivePerPage(prefs.perPage(), cf);
		int index = 0;
		for (int i = 0; i < PER_PAGE.length; i++) {
			if (PER_PAGE[i] == want) {
				index = i;
			}
		}
		perPage.setOptions(perPageNames(cf), index);
		perPage.tooltip(cf ? "CurseForge shows up to 50 at a time. Remembered for this profile." : "Remembered for this profile.");
	}

	/** The sort shown: the one picked, else Downloads with no words typed and Relevance with some (as before 1.0.9). */
	private String sortValue() {
		String chosen = prefs.sort();
		if (indexOf(SORTS, chosen) >= 0) {
			return chosen;
		}
		return search.text().strip().isEmpty() ? "downloads" : "relevance";
	}

	private void syncSort() {
		sort.setSelected(Math.max(0, indexOf(SORTS, sortValue())));
	}

	static int pages(long total, int per) {
		if (per <= 0 || total <= 0) {
			return 1;
		}
		long reachable = Math.min(total, MAX_OFFSET + (long) per);
		return (int) Math.max(1, (reachable + per - 1) / per);
	}

	/**
	 * The page buttons for {@code page} of {@code pages} (0-based): at most 7 slots, -1 for a gap ("…"): the first, the last,
	 * and the pages around the current one.
	 */
	static int[] pageButtons(int page, int pages) {
		if (pages <= 7) {
			int[] all = new int[pages];
			for (int i = 0; i < pages; i++) {
				all[i] = i;
			}
			return all;
		}
		if (page < 4) {
			return new int[] {0, 1, 2, 3, 4, -1, pages - 1};
		}
		if (page > pages - 5) {
			return new int[] {0, -1, pages - 5, pages - 4, pages - 3, pages - 2, pages - 1};
		}
		return new int[] {0, -1, page - 1, page, page + 1, -1, pages - 1};
	}

	/** "1–20 of 12,480". */
	static String range(int page, int per, int shown, long total) {
		if (shown <= 0) {
			return "";
		}
		long from = (long) page * per + 1;
		long to = from + shown - 1;
		return String.format(Locale.ROOT, "%,d–%,d of %,d", from, to, Math.max(total, to));
	}

	private static int indexOf(String[] values, @Nullable String value) {
		for (int i = 0; i < values.length; i++) {
			if (values[i].equals(value)) {
				return i;
			}
		}
		return -1;
	}

	// ---------- asking the app ----------

	interface Call<T> {
		T run(LibraryLink link) throws LinkException;
	}

	<T> void ask(Call<T> call, Consumer<T> done, Consumer<String> failed) {
		ask(WORKER, call, done, failed);
	}

	/** {@link #ask} on {@code pool}: {@link #WORKER} for quick calls, {@link #INSTALLS} for an install. */
	<T> void ask(ExecutorService pool, Call<T> call, Consumer<T> done, Consumer<String> failed) {
		LibraryLink l = link;
		if (l == null) {
			failed.accept("unreachable");
			return;
		}
		try {
			pool.execute(() -> {
				T result = null;
				String error = null;
				try {
					result = call.run(l);
				} catch (LinkException e) {
					error = e.unreachable() ? "unreachable" : e.getMessage() == null ? "Flint couldn't do that" : e.getMessage();
				} catch (RuntimeException e) {
					error = "Flint sent an answer this game can't read";
				}
				T got = result;
				String why = error;
				answers.add(() -> {
					if (why == null) {
						done.accept(got);
					} else {
						failed.accept(why);
					}
				});
			});
		} catch (RuntimeException e) {
			failed.accept("busy");
		}
	}

	static String words(String why) {
		return switch (why) {
			case "unreachable" -> "Flint isn't running. Open the Flint app, then try again.";
			case "bad request" -> "This Flint app doesn't have the in-game Library yet. Update Flint.";
			case "timeout" -> "That took too long. Try again.";
			default -> why;
		};
	}

	/** Your mods' Retry: clear the problem and ask the app for the profile's items again. */
	private void retryYours() {
		problem = null;
		showYours();
		refreshCounts();
	}

	private void refreshCounts() {
		ask(LibraryLink::counts, c -> {
			counts = c;
			if (tab == Tab.YOURS) {
				problem = null;
			}
			updateProfile();
			if (tab == Tab.YOURS) {
				showYours();
			}
			invalidate();
		}, why -> {
			if (tab == Tab.YOURS) {
				problem = words(why);
				showYours();
			}
		});
	}

	private void updateProfile() {
		if (counts.mods() < 0) {
			profileGame.set("");
			profileCounts.set("");
			return;
		}
		profileGame.set("Minecraft " + (counts.gameVersion().isEmpty() ? MenuHost.minecraftVersion() : counts.gameVersion()) + (counts.fabric() ? " · Fabric" : ""));
		profileCounts.set(plural(counts.mods(), "mod", "mods") + " · " + plural(counts.resourcepacks(), "pack", "packs")
			+ (MenuHost.shadersOffered() ? " · " + plural(counts.shaders(), "shader", "shaders") : ""));
		for (NavItem item : nav) {
			item.refreshCount();
		}
	}

	static String plural(int n, String one, String many) {
		return n + " " + (n == 1 ? one : many);
	}

	private void runSearch() {
		if (tab == Tab.YOURS) {
			searching = false;
			showYours();
			return;
		}
		syncPerPage();
		syncSort();
		String query = search.text().strip();
		asked = query;
		int seq = ++searchSeq;
		int per = per();
		int offset = Math.min(MAX_OFFSET, page * per);
		searching = true;
		problem = null;
		String kind = tab.kind;
		String src = sourceValue();
		String order = sortValue();
		String cat = category.isEmpty() || "curseforge".equals(src) ? null : category;
		ask(l -> fill(l, src, kind, query, offset, order, per, cat), got -> {
			if (seq != searchSeq) {
				return;
			}
			searching = false;
			if (cat != null && got.category() == null && got.unavailable() == null) {
				// A Flint app from before 1.0.9 searched every category: say so, and show what it found as "All".
				category = "";
				syncChips();
				say("Update the Flint app to filter by category", false);
			}
			problem = got.unavailable() == null ? null : switch (got.unavailable()) {
				case "no_mods" -> "This profile can't take mods or shader packs.";
				case "ornithe" -> "CurseForge doesn't mark Ornithe builds for 1.8.9. Find 1.8.9 mods on Modrinth.";
				case "not_configured", "unavailable", "offline" -> "CurseForge didn't answer. Your installed mods still work.";
				default -> got.hits().isEmpty() ? "CurseForge isn't available right now (" + got.unavailable() + ")." : null;
			};
			hits = got.hits();
			total = got.total();
			results.setHits(hits);
			scroll.scrollToTop();
			refreshState();
		}, why -> {
			if (seq != searchSeq) {
				return;
			}
			searching = false;
			problem = words(why);
			hits = List.of();
			results.setHits(hits);
			refreshState();
		});
		refreshState();
	}

	/**
	 * One page of {@code per} results from {@code offset}: asked with that size; an app that answers with its own page size
	 * (before 1.0.9) is asked again from where it stopped until the page is full or there is no more.
	 */
	static LibraryLink.Page fill(LibraryLink l, String src, @Nullable String kind, String query, int offset, String order, int per, @Nullable String category)
		throws LinkException {
		List<Hit> got = new ArrayList<>();
		long total = 0;
		String unavailable = null;
		String used = null;
		int at = offset;
		for (int round = 0; round < 8 && got.size() < per; round++) {
			LibraryLink.Page p = l.search(src, kind == null ? "mod" : kind, query, at, order, per - got.size(), category);
			total = p.total();
			unavailable = p.unavailable();
			used = p.category();
			for (Hit h : p.hits()) {
				if (got.size() < per && got.stream().noneMatch(x -> x.id().equals(h.id()))) {
					got.add(h);
				}
			}
			at += p.hits().size();
			if (p.hits().isEmpty() || unavailable != null || at >= total || at > MAX_OFFSET) {
				break;
			}
		}
		return new LibraryLink.Page(List.copyOf(got), total, offset, unavailable, used);
	}

	/** Takes answers and runs a search once typing pauses. Render thread. */
	void step() {
		for (Runnable a; (a = answers.poll()) != null;) {
			a.run();
		}
		// The pictures (MenuArt) come back through the menu feeds' answers.
		com.flintclient.client.module.social.MenuFeeds.get().tick();
		if (typedAt != Long.MIN_VALUE && Clock.millis() - typedAt >= TYPE_DELAY) {
			typedAt = Long.MIN_VALUE;
			if (tab != Tab.YOURS && !search.text().strip().equals(asked)) {
				page = 0;
				runSearch();
			}
		}
		boolean waits = restartWaits() && restartingCard == null;
		if (restartButton.visible() != waits) {
			restartButton.setVisible(waits);
			invalidate();
		}
		if ((counts.restartChanges() > 0) != (waitingH > 0)) {
			invalidate();
		}
		keepRestartingCard();
		results.followBusy();
	}

	/**
	 * A short message (installed, removed, couldn't): drawn by the page at the bottom of its results panel, centred on what the
	 * detail sheet leaves showing, never over the pager. Silent, as the toasts it replaces were (the outcome cues are played
	 * where installs and removals finish).
	 */
	void say(String text, boolean bad) {
		noticeLine.set(text);
		noticeBad = bad;
		noticeAt = Clock.millis();
		noticeMillis = bad ? 6000 : 4000;
	}

	// ---------- the state over the results ----------

	/** The loading, empty, error or nothing-found state: made again only when what it says changes. */
	private void refreshState() {
		String key;
		boolean empty = tab == Tab.YOURS ? results.count() == 0 && !searching : hits.isEmpty() && !searching;
		if (link == null) {
			key = "nolink";
		} else if (searching) {
			key = "";
		} else if (problem != null) {
			key = "problem:" + problem + ":" + sourceValue();
		} else if (!empty) {
			key = "";
		} else if (tab == Tab.YOURS) {
			key = counts.items().isEmpty() ? "yours-empty" : "yours-none:" + search.text();
		} else {
			key = "none:" + tab + ":" + asked + ":" + sourceValue();
		}
		if (key.equals(stateKey)) {
			return;
		}
		stateKey = key;
		if (state != null) {
			remove(state);
			state = null;
		}
		if (!key.isEmpty()) {
			state = add(makeState(key));
		}
		scroll.setVisible(state == null);
		invalidate();
	}

	private StateView makeState(String key) {
		String other = curseforge() ? "Modrinth" : "CurseForge";
		if (key.equals("nolink")) {
			return new StateView("Open Flint to use the Library",
				"The Library comes from the Flint app. Start Minecraft from Flint to add mods, resource packs and shaders.");
		}
		if (key.startsWith("problem:")) {
			StateView s = new StateView(link == null || problem == null || !problem.startsWith("CurseForge") ? "The Library isn't available right now"
				: "Can't reach " + sourceName(), problem + " Tried " + clockNow() + ".");
			// Retry asks again for what this page shows (Your mods: the profile's items); a search can also try the other source.
			s.primary("Retry", tab == Tab.YOURS ? this::retryYours : this::runSearch);
			if (tab != Tab.YOURS && link != null) {
				s.text("Use " + other, this::switchSource);
			}
			return s;
		}
		if (key.equals("yours-empty")) {
			return new StateView("Nothing installed yet", MenuHost.shadersOffered() ? "Mods, resource packs and shaders you add show here."
				: "Mods and resource packs you add show here.")
				.primary("Browse mods", () -> pick(Tab.MODS));
		}
		if (key.startsWith("yours-none:")) {
			return new StateView("Nothing here matches “" + search.text().strip() + "”", "Check the spelling.")
				.text("Clear search", this::clearSearch);
		}
		String what = switch (tab) {
			case PACKS -> "resource packs";
			case SHADERS -> "shaders";
			default -> "mods";
		};
		if (asked.isEmpty()) {
			return new StateView("No " + what + " here yet", sourceName() + " has nothing for this version. Try " + other + ".")
				.primary("Search " + other, this::switchSource);
		}
		// Nothing found: the useful action (the other source, or Flint's own mod) is the primary; Clear is a text button.
		ModuleDescriptor own = tab == Tab.MODS ? builtIn(asked, asked) : null;
		StateView s = new StateView("No " + what + " match “" + asked + "”", "Check the spelling, or search " + other + ".");
		if (own != null) {
			s.primary("Use Flint's " + own.name(), () -> useBuiltIn(own)).text("Search " + other, this::switchSource);
		} else {
			s.primary("Search " + other, this::switchSource).text("Clear search", this::clearSearch);
		}
		return s;
	}

	/**
	 * An empty, error or nothing-found state inside the results panel: a title, one or two lines (at most 440 px wide, so no
	 * word is left alone), the primary action and at most one text button. No icon tile.
	 */
	private static final class StateView extends Node {
		private static final float TEXT_W = 220;
		private final TextLine title;
		private final com.flintclient.client.ui.kit.Wrap body;
		private @Nullable DsButton primary;
		private @Nullable DsButton plain;
		private float top;

		StateView(String title, String body) {
			this.title = DsType.line(DsType.TITLE, title);
			this.body = new com.flintclient.client.ui.kit.Wrap(DsType.BODY, body);
		}

		StateView primary(String label, Runnable run) {
			primary = add(new DsButton(label, DsButton.Kind.PRIMARY, run));
			primary.name(label);
			return this;
		}

		StateView text(String label, Runnable run) {
			plain = add(new DsButton(label, DsButton.Kind.GHOST, run));
			plain.name(label);
			return this;
		}

		private float contentH(float width) {
			float hgt = DsType.lineHeight(DsType.TITLE) + Ds.S4 + body.height(measure(), Math.min(TEXT_W, width));
			return primary != null || plain != null ? hgt + Ds.S24 + Ds.H_MD : hgt;
		}

		@Override
		protected void layout() {
			top = y + Math.max(Ds.S16, (h - contentH(w)) / 2);
			float by = top + contentH(w) - Ds.H_MD;
			float pw = primary != null ? primary.prefWidth() : 0;
			float tw = plain != null ? plain.prefWidth() : 0;
			float bx = x + (w - pw - tw - (pw > 0 && tw > 0 ? Ds.S8 : 0)) / 2;
			if (primary != null) {
				primary.setBounds(bx, by, pw, Ds.H_MD);
				bx += pw + Ds.S8;
			}
			if (plain != null) {
				plain.setBounds(bx, by, tw, Ds.H_MD);
			}
		}

		@Override
		protected void paint(Canvas c) {
			float lh = DsType.lineHeight(DsType.TITLE);
			DsPaint.textCentered(c, title, x + w / 2, top + lh / 2, w - Ds.S32, DsTheme.TEXT);
			float tw = Math.min(TEXT_W, w - Ds.S32);
			List<TextLine> lines = body.lines(c, Math.max(1, c.px(tw)));
			float pitch = body.lineHeight();
			float ty = top + lh + Ds.S4;
			for (int i = 0; i < lines.size(); i++) {
				DsPaint.textCentered(c, lines.get(i), x + w / 2, ty + i * pitch + pitch / 2, tw, DsTheme.TEXT_2);
			}
		}
	}

	/** The time now as the player reads it ("10:42 PM"). */
	static String clockNow() {
		return java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH));
	}

	private void clearSearch() {
		search.setText("");
		typedAt = Long.MIN_VALUE;
		page = 0;
		if (tab == Tab.YOURS) {
			showYours();
		} else {
			runSearch();
		}
		focusSearch();
	}

	private void switchSource() {
		int next = 1 - source.selected();
		source.setSelected(next);
		onSourceChanged(next);
	}

	/** The source became {@code index} (the dropdown or a "Use …" button): its own chips, no rows of the other, a new search. */
	private void onSourceChanged(int index) {
		prefs.setSource(SOURCES[index]);
		page = 0;
		category = "";
		rebuildChips();
		hits = List.of();
		results.setHits(hits);
		runSearch();
	}

	// ---------- actions ----------

	void install(Hit hit, String kind) {
		if (busy.containsKey(hit.id())) {
			return;
		}
		busy.put(hit.id(), "Installing…");
		ask(INSTALLS, l -> l.install(kind, hit.id()), done -> {
			busy.remove(hit.id());
			String file = done.fileName();
			String pending = done.restart() ? LibraryLink.ADDED : "";
			replaceHit(hit.id(), h -> h.withInstalled(new LibraryLink.Have(file == null ? "" : file, true, pending)));
			int extra = done.added().size() - 1;
			String what = extra > 0 ? hit.title() + " installed, with " + plural(extra, "library", "libraries") + " it needs" : hit.title() + " installed";
			if (done.restart()) {
				afterRestart(hit.title() + " is installed", "It works after you restart Minecraft. Your world and chat stay as they are until then.", what);
			} else {
				say(what, false);
			}
			com.flintclient.client.control.sound.MenuSounds.outcome(true);
			refreshCounts();
		}, why -> {
			busy.remove(hit.id());
			say(hit.title() + " couldn't be installed. " + words(why), true);
			LibraryDetail d = detail;
			if (d != null && d.hit().id().equals(hit.id())) {
				d.installRefused(why);
			}
			com.flintclient.client.control.sound.MenuSounds.outcome(false);
		});
	}

	void uninstall(String key, String kind, String fileName, String name, @Nullable String hitId) {
		uninstall(key, kind, fileName, name, hitId, false);
	}

	private void uninstall(String key, String kind, String fileName, String name, @Nullable String hitId, boolean also) {
		if (busy.containsKey(key)) {
			return;
		}
		if (fileName.isEmpty()) {
			// The app didn't say which file it is: never a silent dead button. Ask for the profile's items again.
			say("Couldn't find " + name + "'s file. Try again in a moment.", true);
			refreshCounts();
			return;
		}
		busy.put(key, "Removing…");
		ask(l -> l.remove(kind, fileName, also), done -> {
			busy.remove(key);
			if (!done.removed() && !done.needs().isEmpty()) {
				askAboutDependents(key, kind, fileName, name, hitId, done);
				return;
			}
			// A mod this game has loaded stays until the restart (its row says so, with Undo); one put in since goes at once.
			boolean later = done.restart();
			if (hitId != null) {
				replaceHit(hitId, h -> h.withInstalled(later ? new LibraryLink.Have(fileName, true, LibraryLink.REMOVED) : null));
			}
			String what = also ? name + " and what needed it removed" : name + " removed";
			if (later) {
				afterRestart(name + " is removed", "It's gone after you restart Minecraft.", what);
			} else {
				say(what, false);
			}
			refreshCounts();
		}, why -> {
			busy.remove(key);
			DsSound.error();
			say(name + " couldn't be removed. " + words(why), true);
		});
	}

	/** A mod waiting to go at the next start stays after all (Undo on its row). */
	void keep(String key, String fileName, String name, @Nullable String hitId) {
		if (busy.containsKey(key)) {
			return;
		}
		busy.put(key, "Undoing…");
		ask(l -> l.keep(fileName), done -> {
			busy.remove(key);
			if (hitId != null) {
				replaceHit(hitId, h -> h.withInstalled(new LibraryLink.Have(fileName, true)));
			}
			say(name + " stays", false);
			refreshCounts();
		}, why -> {
			busy.remove(key);
			DsSound.error();
			say(name + " couldn't be kept. " + words(why), true);
		});
	}

	private void replaceHit(String id, java.util.function.UnaryOperator<Hit> change) {
		List<Hit> out = new ArrayList<>(hits.size());
		for (Hit h : hits) {
			out.add(h.id().equals(id) ? change.apply(h) : h);
		}
		hits = List.copyOf(out);
		results.setHits(hits);
		LibraryDetail d = detail;
		if (d != null && d.hit().id().equals(id)) {
			d.setHit(change.apply(d.hit()));
		}
	}

	/**
	 * A mod change that works after a restart: the first one in this game session shows the dialog (Later or Restart now);
	 * after that the toast and the row say so ("After restart"), and the restart strip keeps Restart now.
	 */
	private void afterRestart(String title, String body, String what) {
		say(what + " · applies after a restart", false);
		if (restartOffered) {
			return;
		}
		restartOffered = true;
		DsScreen s = dsScreen();
		if (s == null) {
			return;
		}
		if (com.flintclient.client.module.social.InstantSwap.available()) {
			s.openDialog(new DsDialog(title, body).secondary("Later", null).primary("Restart now", this::restartNow));
		} else {
			s.openDialog(new DsDialog(title, body + " Close Minecraft and play again from Flint.").primary("OK", () -> {
			}));
		}
	}

	/** Restart now: "Restarting Minecraft…" over the page (the frame the launcher shows until Minecraft is back), then the handover. */
	void restartNow() {
		if (restartingCard != null || com.flintclient.client.module.social.InstantSwap.restarting()) {
			return;
		}
		restartingCard = new DsDialog("Restarting Minecraft…", "Minecraft opens again right where you are, with your new mods.") {
			@Override
			public boolean modalEscape() {
				// Escape doesn't take it away while the restart goes on.
				return true;
			}
		};
		keepRestartingCard();
		com.flintclient.client.module.social.InstantSwap.restart(why -> {
			dropRestartingCard();
			DsSound.error();
			say("Minecraft couldn't restart. " + why, true);
		});
	}

	/** The restarting dialog stays up while the restart goes on, and goes once it is over. */
	private void keepRestartingCard() {
		DsDialog card = restartingCard;
		if (card == null) {
			return;
		}
		if (!com.flintclient.client.module.social.InstantSwap.restarting() && card.screen() != null && Clock.millis() - restartAskedAt > 1500) {
			dropRestartingCard();
			return;
		}
		DsScreen s = dsScreen();
		if (card.screen() == null && s != null) {
			if (restartAskedAt == Long.MIN_VALUE) {
				restartAskedAt = Clock.millis();
			}
			s.openDialog(card);
		}
	}

	private void dropRestartingCard() {
		DsDialog card = restartingCard;
		restartingCard = null;
		restartAskedAt = Long.MIN_VALUE;
		if (card != null) {
			card.close();
		}
	}

	/** "Iris needs Sodium. Remove Iris too?": both go, or nothing does (never a mod set that can't start). */
	private void askAboutDependents(String key, String kind, String fileName, String name, @Nullable String hitId, LibraryLink.Removed done) {
		String what = done.title().isEmpty() ? name : done.title();
		List<String> names = new ArrayList<>();
		for (LibraryLink.Need n : done.needs()) {
			names.add(n.title());
		}
		String them = names.size() == 1 ? names.get(0) : String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
		String title = "Remove " + them + " too?";
		String body = them + (names.size() == 1 ? " needs " : " need ") + what + ". Without " + what + ", Minecraft wouldn't start, so they go together or not at all.";
		DsScreen s = dsScreen();
		if (s != null) {
			s.openDialog(new DsDialog(title, body).width(260).secondary("Cancel", null)
				.danger(names.size() == 1 ? "Remove both" : "Remove all", () -> uninstall(key, kind, fileName, name, hitId, true)));
		} else {
			say(them + " needs " + what + ": nothing was removed", true);
		}
	}

	/** Minecraft's resource pack screen, or Iris' shader pack screen, to turn an installed pack on. */
	void turnOn(String kind) {
		Object next = "shader".equals(kind) ? MenuHost.shaderPacksScreen(screen) : MenuHost.resourcePacksScreen(screen);
		if (next == null) {
			say("shader".equals(kind) ? "Shaders need Iris: install it from Mods, then turn the pack on in Iris' screen." : "Open Options › Resource Packs to turn it on.", true);
			return;
		}
		openScreen.accept(next);
	}

	/** The project's page on its source, after Minecraft's own link check. */
	void openPage(Hit hit, String kind) {
		String url = projectUrl(sourceValue(), kind, hit.slug(), hit.id());
		if (url != null) {
			MenuHost.openLink(screen, url);
		}
	}

	/** A slug or id fit for a page address: letters, digits, dot, dash or underscore, 1 to 64, not starting with a dot. */
	private static final java.util.regex.Pattern URL_PART = java.util.regex.Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9._-]{0,63}");

	static @Nullable String projectUrl(String source, String kind, String slug, String id) {
		// Remote words go into the path only when they are plain: anything else gets no link at all.
		slug = slug != null && URL_PART.matcher(slug).matches() ? slug : "";
		id = id != null && URL_PART.matcher(id).matches() ? id : "";
		if (slug.isEmpty() && id.isEmpty()) {
			return null;
		}
		String ref = slug.isEmpty() ? id : slug;
		if ("curseforge".equals(source)) {
			String path = switch (kind) {
				case "resourcepack" -> "texture-packs";
				case "shader" -> "shaders";
				default -> "mc-mods";
			};
			return slug.isEmpty() ? null : "https://www.curseforge.com/minecraft/" + path + "/" + slug;
		}
		String path = switch (kind) {
			case "resourcepack" -> "resourcepack";
			case "shader" -> "shader";
			default -> "mod";
		};
		return "https://modrinth.com/" + path + "/" + ref;
	}

	static void showFolder(String kind) {
		MenuHost.openFolder(switch (kind) {
			case "resourcepack" -> "resourcepacks";
			case "shader" -> "shaderpacks";
			default -> "mods";
		});
	}

	static @Nullable ModuleDescriptor builtIn(String slug, String title) {
		String id = BUILT_IN.get(key(slug));
		if (id == null) {
			id = BUILT_IN.get(key(title));
		}
		return id == null ? null : ModuleRegistry.find(id);
	}

	static String key(String text) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < text.length(); i++) {
			char ch = Character.toLowerCase(text.charAt(i));
			if (ch >= 'a' && ch <= 'z' || ch >= '0' && ch <= '9') {
				out.append(ch);
			}
		}
		return out.toString();
	}

	void useBuiltIn(ModuleDescriptor module) {
		Rows.Enabled access = new Rows.Enabled(module);
		if (!Boolean.TRUE.equals(access.get())) {
			access.set(true);
		}
		say("Flint's " + module.name() + " is on. Change it in " + MenuHost.menuRef() + ".", false);
		results.refreshAll();
	}

	static boolean on(ModuleDescriptor module) {
		return Boolean.TRUE.equals(new Rows.Enabled(module).get());
	}

	/** Opens a result's detail sheet: under the top bar, at the right, as tall as what it shows. */
	void openDetail(Hit hit, String kind) {
		DsScreen s = dsScreen();
		if (s == null) {
			return;
		}
		LibraryDetail d = new LibraryDetail(this, hit, kind, counts, link, sourceName());
		detail = d;
		LibrarySheet sheet = new LibrarySheet(d, Math.min(320, Math.max(240, w * 0.42F)), () -> {
			if (detail == d) {
				detail = null;
				sheetLeft = Float.NaN;
			}
		});
		sheet.open(s);
		openSheet = sheet;
	}

	/** The detail sheet showing now, for where notices go (left of it). */
	private @Nullable LibrarySheet openSheet;
	private float sheetLeft = Float.NaN;

	@Nullable String busyFor(String key) {
		return busy.get(key);
	}

	/** The manage menu for an installed result (Details, its page, its folder, Remove). */
	private void openMenu(Node anchor, Hit hit, String kind) {
		DsScreen s = dsScreen();
		if (s == null) {
			return;
		}
		closeMenu();
		MenuList list = new MenuList();
		list.item("Details", () -> openDetail(hit, kind), false);
		list.item("Open on " + sourceName(), () -> openPage(hit, kind), false);
		list.item("Show in folder", () -> showFolder(kind), false);
		if (hit.installed() != null && !hit.installed().fileName().isEmpty()) {
			list.divider();
			list.item("Remove", () -> confirmRemove(hit.title(), kind, () -> uninstall(hit.id(), kind, hit.installed().fileName(), hit.title(), hit.id())), true);
		}
		menu = s.popover(menuAnchor(anchor, 112), list, 112);
	}

	/** Your mods' ⋯ menu for an installed item: turn a pack on, its folder, and Remove (asked first). */
	private void openItemMenu(Node anchor, Item item) {
		DsScreen s = dsScreen();
		if (s == null) {
			return;
		}
		closeMenu();
		MenuList list = new MenuList();
		if (!"mod".equals(item.kind())) {
			list.item("shader".equals(item.kind()) ? "Turn on in Shaders" : "Turn on in Resource packs", () -> turnOn(item.kind()), false);
		}
		list.item("Show in folder", () -> showFolder(item.kind()), false);
		list.divider();
		list.item("Remove", () -> confirmRemove(item.title(), item.kind(), () -> uninstall(item.fileName(), item.kind(), item.fileName(), item.title(), null)), true);
		menu = s.popover(menuAnchor(anchor, 112), list, 112);
	}

	/** "Remove Sodium?": nothing is removed without a yes. */
	/** Where a row's ⋯ menu hangs: under the button, its right edge on the button's, never past the panel. */
	private final Node menuAnchor = new Node() {
	};

	private Node menuAnchor(Node button, float menuW) {
		float pw = menuW + 2 * Ds.S4;
		float ax = Math.min(button.right() - pw, panelX + panelW - Ds.S8 - pw);
		menuAnchor.setBounds(Math.max(panelX + Ds.S8, ax), button.y(), pw, button.bottom() - button.y());
		return menuAnchor;
	}

	void confirmRemove(String name, String kind, Runnable remove) {
		DsScreen s = dsScreen();
		if (s == null) {
			return;
		}
		// Only a mod waits for a restart; a pack or shader is gone from the list at once.
		String body = "mod".equals(kind) ? "It's taken out of this profile. Mods go after you restart Minecraft." : "It's taken out of this profile.";
		DsDialog dialog = new DsDialog("Remove " + name + "?", body).width(260)
			.secondary("Cancel", null).danger("Remove", remove);
		// Its buttons by their labels, for screen readers and the QA tours (the kit's DsButton names none itself).
		for (DsButton b : dialog.actions()) {
			b.name(b.label());
		}
		s.openDialog(dialog);
	}

	private void closeMenu() {
		DsPopover m = menu;
		menu = null;
		if (m != null) {
			m.close();
		}
	}

	// ---------- pages ----------

	private void pick(Tab next) {
		if (tab == next) {
			return;
		}
		tab = next;
		DsSound.page();
		// Each kind starts from its first page and no words.
		search.setText("");
		typedAt = Long.MIN_VALUE;
		page = 0;
		hits = List.of();
		problem = null;
		applyTab();
		if (next == Tab.YOURS) {
			refreshCounts();
		}
		runSearch();
		scroll.scrollToTop();
		focusSearch();
	}

	/**
	 * Modrinth's categories offered as filters on each page (shown name, Modrinth's slug): a short list of the ones players
	 * look for, in Modrinth's own words.
	 */
	static final String[][] MOD_CATEGORIES = {{"Optimization", "optimization"}, {"Utility", "utility"}, {"Decoration", "decoration"},
		{"Social", "social"}, {"Game mechanics", "game-mechanics"}, {"Adventure", "adventure"}, {"Equipment", "equipment"},
		{"Storage", "storage"}, {"Technology", "technology"}, {"Magic", "magic"}};
	static final String[][] PACK_CATEGORIES = {{"Combat", "combat"}, {"Simplistic", "simplistic"}, {"Vanilla-like", "vanilla-like"},
		{"Tweaks", "tweaks"}, {"Utility", "utility"}, {"Realistic", "realistic"}, {"Themed", "themed"}};
	static final String[][] SHADER_CATEGORIES = {{"Vanilla-like", "vanilla-like"}, {"Semi-realistic", "semi-realistic"},
		{"Realistic", "realistic"}, {"Fantasy", "fantasy"}, {"Cartoon", "cartoon"}, {"Low impact", "low"}, {"Potato", "potato"}};

	static String[][] categoriesFor(@Nullable String kind) {
		if (kind == null) {
			return new String[0][];
		}
		return switch (kind) {
			case "mod" -> MOD_CATEGORIES;
			case "resourcepack" -> PACK_CATEGORIES;
			case "shader" -> SHADER_CATEGORIES;
			default -> new String[0][];
		};
	}

	/** The category chips for this page and source (none on CurseForge, whose categories are numbered, or on Your mods). */
	private void rebuildChips() {
		for (DsChip chip : chips) {
			remove(chip);
		}
		chips.clear();
		chipSlugs.clear();
		String[][] offered = tab == Tab.YOURS || curseforge() ? new String[0][] : categoriesFor(tab.kind);
		if (offered.length == 0) {
			category = "";
			moreChip.setVisible(false);
			invalidate();
			return;
		}
		chips.add(add(new DsChip("All", category.isEmpty(), on -> pickCategory(""))));
		chipSlugs.add("");
		for (String[] c : offered) {
			String slug = c[1];
			chips.add(add(new DsChip(c[0], slug.equals(category), on -> pickCategory(slug))));
			chipSlugs.add(slug);
		}
		invalidate();
	}

	/** Each chip's category slug ("" for All), by index. */
	private final List<String> chipSlugs = new ArrayList<>();

	/** One category at a time; picking the chosen one again (or All) shows every category. */
	private void pickCategory(String slug) {
		category = slug.equals(category) ? "" : slug;
		syncChips();
		page = 0;
		runSearch();
	}

	private void syncChips() {
		boolean hiddenOn = false;
		for (int i = 0; i < chips.size(); i++) {
			boolean on = chipSlugs.get(i).equals(category);
			chips.get(i).setSelected(on);
			hiddenOn |= on && !chips.get(i).visible();
		}
		moreChip.setSelected(hiddenOn);
	}

	/** "More": the categories that didn't fit the chip row, in a menu under it. */
	private void openMoreCategories() {
		DsScreen s = dsScreen();
		if (s == null || hiddenCategories.isEmpty()) {
			syncChips();
			return;
		}
		closeMenu();
		MenuList list = new MenuList();
		for (String[] c : hiddenCategories) {
			String slug = c[1];
			list.item(slug.equals(category) ? c[0] + " ✓" : c[0], () -> pickCategory(slug), false);
		}
		menu = s.popover(moreChip, list, 112);
		// The chip shows whether a hidden category is picked, not that its menu is open.
		syncChips();
	}

	private void applyTab() {
		pageTitle.set(tab.text);
		search.setPlaceholder(tab.hint);
		search.name(tab.hint);
		boolean browse = tab != Tab.YOURS;
		source.setVisible(browse);
		sort.setVisible(browse);
		perPage.setVisible(browse);
		pager.setVisible(browse);
		syncYoursSearch();
		category = "";
		rebuildChips();
		results.mode(tab);
		invalidate();
	}

	/** Your mods offers its search only once there are 8 or more items (fewer read at a glance). */
	private void syncYoursSearch() {
		boolean show = tab != Tab.YOURS || counts.items().size() >= 8 || !search.text().isEmpty();
		if (search.visible() != show) {
			search.setVisible(show);
			invalidate();
		}
	}

	/** Your mods: everything this profile has (mods, packs and shaders together; the side column already splits by kind). */
	private void showYours() {
		String words = key(search.text());
		List<Item> shown = new ArrayList<>();
		for (Item item : counts.items()) {
			if ("shader".equals(item.kind()) && !MenuHost.shadersOffered()) {
				continue;
			}
			if (!words.isEmpty() && !key(item.title()).contains(words) && !key(item.fileName()).contains(words)) {
				continue;
			}
			shown.add(item);
		}
		results.setItems(shown);
		syncYoursSearch();
		refreshState();
	}

	private void turnPage(int to) {
		int pages = pages(total, per());
		int next = Math.max(0, Math.min(pages - 1, to));
		if (next != page) {
			page = next;
			DsSound.page();
			runSearch();
		}
	}

	// ---------- layout ----------

	private float contentLeft() {
		return x + Ds.PAGE_MARGIN + Ds.SIDE_W + Ds.S32;
	}

	/** This profile's card at the side column's foot: its three lines with 4 units above and below. */
	private static float profileCardH() {
		return 2 * Ds.S8 + 2 * DsType.lineHeight(DsType.CAPTION) + DsType.lineHeight(DsType.LABEL);
	}

	/** Whether the panel has its footer now: the pager under results, Your mods' note under its items. */
	private boolean footer() {
		if (state != null) {
			return false;
		}
		return tab == Tab.YOURS ? !counts.items().isEmpty() && results.count() > 0 : !hits.isEmpty();
	}

	@Override
	protected void layout() {
		float m = Ds.PAGE_MARGIN;
		// The side column: "Library", the pages, this profile's card at the bottom.
		float ny = y + m + DsType.lineHeight(DsType.HEADLINE) + Ds.S16;
		for (NavItem item : nav) {
			if (item.of == Tab.YOURS) {
				sideDividerY = ny + Ds.S4;
				ny += Ds.S16;
			}
			item.setBounds(x + m, ny, Ds.SIDE_W, Ds.H_MD);
			ny += Ds.H_MD + Ds.S4;
		}
		profileY = y + h - m - profileCardH();
		// The page.
		float cx = contentLeft();
		float cw = x + w - m - cx;
		headerY = y + m;
		float barY = headerY + DsType.lineHeight(DsType.HEADLINE) + Ds.S16;
		float bh = Ds.H_MD;
		float top = barY + bh + Ds.S16;
		if (tab == Tab.YOURS) {
			if (search.visible()) {
				float sw = Math.min(Ds.SIDE_W * 1.4F, cw * 0.4F);
				search.setBounds(x + w - m - sw, headerY + (DsType.lineHeight(DsType.HEADLINE) - bh) / 2, sw, bh);
			}
			// Your mods has no toolbar: the panel starts under the title (its search sits beside the title).
			top = barY;
		} else {
			// The per-page dropdown is exactly as wide as its menu, so the menu opens flush under it (never past it).
			float perW = perPage.prefWidth() + 2 * Ds.S4;
			float sortW = sort.prefWidth() + 2 * Ds.S4;
			float srcW = Math.max(60, source.prefWidth());
			float right = x + w - m;
			boolean roomy = cw - perW - sortW - srcW - 3 * Ds.S8 >= 140;
			perPage.setVisible(roomy);
			if (roomy) {
				perPage.setBounds(right - perW, barY, perW, bh);
				right -= perW + Ds.S8;
			}
			sort.setBounds(right - sortW, barY, sortW, bh);
			right -= sortW + Ds.S8;
			source.setBounds(cx, barY, srcW, bh);
			search.setBounds(cx + srcW + Ds.S4, barY, Math.max(60, right - cx - srcW - Ds.S4), bh);
		}
		// The category chips: one row at their natural widths; those that don't fit go under "More" at the row's end.
		hiddenCategories.clear();
		if (!chips.isEmpty()) {
			float chipsY = barY + bh + Ds.S8;
			float limit = x + w - m;
			float all = 0;
			for (DsChip chip : chips) {
				all += chip.prefWidth() + Ds.S4;
			}
			boolean overflow = all - Ds.S4 > limit - cx;
			float reserve = overflow ? moreChip.prefWidth() + Ds.S4 : 0;
			float chx = cx;
			boolean full = false;
			String[][] offered = categoriesFor(tab.kind);
			for (int i = 0; i < chips.size(); i++) {
				DsChip chip = chips.get(i);
				float cw2 = chip.prefWidth();
				boolean fits = !full && chx + cw2 + reserve <= limit;
				full |= !fits;
				chip.setVisible(fits);
				chip.setBounds(chx, chipsY, fits ? cw2 : 0, fits ? DsChip.HEIGHT : 0);
				if (fits) {
					chx += cw2 + Ds.S4;
				} else if (i > 0 && i - 1 < offered.length) {
					hiddenCategories.add(offered[i - 1]);
				}
			}
			moreChip.setVisible(overflow && !hiddenCategories.isEmpty());
			if (moreChip.visible()) {
				moreChip.setBounds(chx, chipsY, moreChip.prefWidth(), DsChip.HEIGHT);
			}
			syncChips();
			top = chipsY + DsChip.HEIGHT + Ds.S12;
		} else {
			moreChip.setVisible(false);
		}
		// Mod changes waiting for a restart: a strip above the results says how many and when they apply, with Restart now.
		int changes = counts.restartChanges();
		if (changes > 0) {
			waitingY = top;
			waitingH = Math.max(Ds.H_SM, DsType.lineHeight(DsType.LABEL)) + 2 * Ds.S8;
			boolean canRestart = com.flintclient.client.module.social.InstantSwap.available();
			waitingTitle.set(changes == 1 ? "1 change to mods applies after a restart" : changes + " changes to mods apply after a restart");
			waitingNote.set(canRestart ? "" : "They apply the next time you play from Flint.");
			float rw = restartButton.prefWidth();
			restartButton.setBounds(x + w - m - Ds.S8 - rw, waitingY + (waitingH - Ds.H_SM) / 2, rw, Ds.H_SM);
			top = waitingY + waitingH + Ds.S12;
		} else {
			waitingH = 0;
		}
		// The closed panel: rows clipped inside it, the pager (or Your mods' note) in its footer.
		panelX = cx;
		panelY = top;
		panelW = cw;
		panelH = Math.max(60, y + h - m - top);
		boolean foot = footer();
		footerY = foot ? panelY + panelH - FOOTER_H : panelY + panelH;
		pager.setVisible(tab != Tab.YOURS && foot);
		pager.setBounds(panelX + Ds.S16, footerY, panelW - 2 * Ds.S16, FOOTER_H);
		// A short Your mods (3 items or fewer) offers Browse mods at the footer's right.
		boolean browseOffer = tab == Tab.YOURS && foot && results.count() <= 3;
		browseButton.setVisible(browseOffer);
		float bbw = browseButton.prefWidth();
		browseButton.setBounds(panelX + panelW - Ds.S16 - bbw, footerY + (FOOTER_H - Ds.H_SM) / 2, browseOffer ? bbw : 0, browseOffer ? Ds.H_SM : 0);
		listTop = panelY + 1;
		listBottom = footerY - (foot ? 0 : 1);
		scroll.setBounds(panelX + 1, listTop, panelW - 2, Math.max(20, listBottom - listTop));
		if (state != null) {
			state.setBounds(panelX + 1, panelY + 1, panelW - 2, panelH - 2);
		}
	}

	@Override
	protected void paint(Canvas c) {
		float m = Ds.PAGE_MARGIN;
		// The side column.
		DsPaint.text(c, sideTitle, x + m, y + m + DsType.lineHeight(DsType.HEADLINE) / 2, Ds.SIDE_W, DsTheme.TEXT);
		DsPaint.divider(c, x + m, sideDividerY, Ds.SIDE_W, DsTheme.LINE);
		if (!profileGame.text().isEmpty()) {
			float cardH = profileCardH();
			DsPaint.surface(c, x + m, profileY, Ds.SIDE_W, cardH, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE);
			float tx = x + m + Ds.S12;
			float tw = Ds.SIDE_W - 2 * Ds.S12;
			float ly = profileY + Ds.S8 + DsType.lineHeight(DsType.CAPTION) / 2;
			DsPaint.text(c, profileLabel, tx, ly, tw, DsTheme.TEXT_3);
			ly += DsType.lineHeight(DsType.CAPTION) / 2 + DsType.lineHeight(DsType.LABEL) / 2;
			DsPaint.text(c, profileGame, tx, ly, tw, DsTheme.TEXT);
			ly += DsType.lineHeight(DsType.LABEL) / 2 + DsType.lineHeight(DsType.CAPTION) / 2;
			DsPaint.text(c, profileCounts, tx, ly, tw, DsTheme.TEXT_3);
		}
		// The page title.
		float cx = contentLeft();
		float cw = x + w - m - cx;
		DsPaint.text(c, pageTitle, cx, headerY + DsType.lineHeight(DsType.HEADLINE) / 2, cw, DsTheme.TEXT);
		if (waitingH > 0) {
			paintWaiting(c, cx, cw);
		}
		// The panel and its footer.
		DsPaint.surface(c, panelX, panelY, panelW, panelH, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE);
		if (footer()) {
			DsPaint.divider(c, panelX, footerY, panelW, DsTheme.LINE);
			if (tab == Tab.YOURS) {
				paintYoursNote(c);
			}
		}
		if (searching && results.count() == 0 && state == null) {
			paintSkeleton(c);
		}
	}

	/** "Flint's built-in mods live in the [Right Shift] menu." (the key that opens it), centred in the footer. */
	private void paintYoursNote(Canvas c) {
		if (!MenuHost.openKeyBound()) {
			float w = DsPaint.width(c, yoursNoteKeyless);
			float x = browseButton.visible() ? panelX + Ds.S16 : panelX + Math.max(Ds.S16, (panelW - w) / 2);
			DsPaint.text(c, yoursNoteKeyless, x, footerY + FOOTER_H / 2, w + 1, DsTheme.TEXT_2);
			return;
		}
		yoursKey.set(MenuHost.openKeyName());
		float aw = DsPaint.width(c, yoursNoteA);
		float kw = DsPaint.width(c, yoursKey) + Ds.S12;
		float bw = DsPaint.width(c, yoursNoteB);
		float total = aw + Ds.S4 + kw + Ds.S4 + bw;
		float tx = browseButton.visible() ? panelX + Ds.S16 : panelX + Math.max(Ds.S16, (panelW - total) / 2);
		float cy = footerY + FOOTER_H / 2;
		DsPaint.text(c, yoursNoteA, tx, cy, aw + 1, DsTheme.TEXT_2);
		tx += aw + Ds.S4;
		com.flintclient.client.ui.kit.ds.DsKeyCap.paintCap(c, yoursKey, tx, cy - com.flintclient.client.ui.kit.ds.DsKeyCap.HEIGHT / 2, kw, DsTheme.TEXT);
		tx += kw + Ds.S4;
		DsPaint.text(c, yoursNoteB, tx, cy, bw + 1, DsTheme.TEXT_2);
	}

	/** The notice over the results' bottom edge (above the footer), left of the detail sheet while one is open. */
	@Override
	protected void paintOver(Canvas c) {
		// Drawn this frame: toasts wait (marked here too, not only per tick, so a slow tick can't let one through).
		LibraryToasts.shown();
		if (noticeAt == Long.MIN_VALUE || noticeLine.text().isEmpty()) {
			return;
		}
		long age = Clock.millis() - noticeAt;
		if (age > noticeMillis) {
			noticeAt = Long.MIN_VALUE;
			return;
		}
		float in = Math.min(1, age / 160F);
		float out = Math.min(1, (noticeMillis - age) / 200F);
		float a = com.flintclient.client.ui.kit.ds.DsMotion.easeOut(Math.min(in, out));
		LibrarySheet sheet = detail != null ? openSheet : null;
		float right = panelX + panelW;
		if (sheet != null && sheet.left() > panelX + 120) {
			right = Math.min(right, sheet.left() - Ds.S16);
		}
		float tw = DsPaint.width(c, noticeLine);
		float bw = Math.min(tw + 2 * Ds.S16, right - panelX - 2 * Ds.S16);
		float bh = Ds.H_MD + Ds.S4;
		float bx = panelX + (right - panelX - bw) / 2;
		float by = listBottom - Ds.S12 - bh + (1 - a) * Ds.S8;
		float previous = c.opacity();
		c.setOpacity(previous * a);
		DsPaint.elevation(c, bx, by, bw, bh, Ds.rControl(), 2);
		DsPaint.surface(c, bx, by, bw, bh, Ds.rControl(), DsTheme.SURFACE_3, noticeBad ? DsTheme.DANGER : DsTheme.LINE_STRONG);
		DsPaint.textCentered(c, noticeLine, bx + bw / 2, by + bh / 2, bw - 2 * Ds.S16, DsTheme.TEXT);
		c.setOpacity(previous);
	}

	/** The restart strip: neutral, how many changes wait, and Restart now (the page's one primary). */
	private void paintWaiting(Canvas c, float sx, float sw) {
		DsPaint.surface(c, sx, waitingY, sw, waitingH, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE_STRONG);
		float cy = waitingY + waitingH / 2;
		float tx = sx + Ds.S16;
		float right = (restartButton.visible() ? restartButton.x() : sx + sw) - Ds.S16;
		float t1 = DsPaint.width(c, waitingTitle);
		DsPaint.text(c, waitingTitle, tx, cy, right - tx, DsTheme.TEXT);
		if (!waitingNote.text().isEmpty() && tx + t1 + Ds.S12 < right) {
			DsPaint.text(c, waitingNote, tx + t1 + Ds.S12, cy, right - tx - t1 - Ds.S12, DsTheme.TEXT_3);
		}
	}

	/** Loading: skeleton rows inside the panel where the results will be. */
	private void paintSkeleton(Canvas c) {
		boolean packs = tab == Tab.PACKS || tab == Tab.SHADERS;
		float rh = packs ? PACK_ROW_H : ROW_H;
		float pw = packs ? THUMB_W : ICON_ROW;
		float ph = packs ? THUMB_H : ICON_ROW;
		float sx = panelX + 1;
		float sw = panelW - 2;
		for (int i = 0; i < 12; i++) {
			float ry = listTop + i * rh;
			if (ry + rh > listBottom) {
				break;
			}
			if (i > 0) {
				DsPaint.divider(c, sx, ry, sw, DsTheme.LINE);
			}
			float tx = sx + Ds.S16 + pw + Ds.S16;
			DsSkeleton.paintBlock(c, sx + Ds.S16, ry + (rh - ph) / 2, pw, ph, Ds.rControl());
			// The name line and two summary lines, where a row draws them (10-unit type: 14.5-unit lines).
			DsSkeleton.paintBlock(c, tx, ry + rh / 2 - 19, Math.min(140, sw * 0.25F), 8, 4);
			DsSkeleton.paintBlock(c, tx, ry + rh / 2 - 2, Math.min(320, sw * 0.5F), 7, 3.5F);
			DsSkeleton.paintBlock(c, tx, ry + rh / 2 + 12, Math.min(220, sw * 0.35F), 7, 3.5F);
		}
	}

	// ---------- the side column's items ----------

	/** One item of the side column: its label (no icon) and Your mods' count; the current page filled with the accent mark at its left. */
	private final class NavItem extends Pressable {
		final Tab of;
		private final TextLine label;
		private final TextLine count = DsType.line(DsType.CAPTION, "");

		NavItem(Tab of) {
			super(null);
			this.of = of;
			this.label = DsType.line(DsType.LABEL, of.text);
			setAction(() -> pick(of));
			name(of.text);
		}

		void refreshCount() {
			count.set(of == Tab.YOURS && counts.mods() >= 0 ? Integer.toString(counts.items().size()) : "");
		}

		@Override
		public String narration() {
			return accessibleName() + (tab == of ? ", selected" : "");
		}

		@Override
		protected void paint(Canvas c) {
			boolean on = tab == of;
			int fill = on ? DsTheme.SELECTED : DsTheme.alpha(DsTheme.HOVER, hover);
			DsPaint.surface(c, x, y, w, h, Ds.rControl(), fill, 0);
			if (on) {
				DsPaint.surface(c, x, y + Ds.S8, 1.5F, h - 2 * Ds.S8, 1, DsTheme.ACCENT_MARK, 0);
			}
			int ink = on ? DsTheme.TEXT : DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, hover);
			float right = x + w - Ds.S12;
			if (!count.text().isEmpty()) {
				DsPaint.textRight(c, count, right, y + h / 2, 0, DsTheme.TEXT_3);
				right -= DsPaint.width(c, count) + Ds.S8;
			}
			DsPaint.text(c, label, x + Ds.S16, y + h / 2, right - x - Ds.S16, ink);
			if (of == Tab.YOURS && counts.restartChanges() > 0 && !on) {
				// Changes wait for a restart: a dot after Your mods, where they are listed.
				float lw = Math.min(DsPaint.width(c, label), right - x - Ds.S16);
				DsPaint.surface(c, x + Ds.S16 + lw + Ds.S4, y + h / 2 - 1.5F, 3, 3, Ds.PILL, DsTheme.ACCENT_MARK, 0);
			}
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}
	}

	// ---------- the results ----------

	/** The results (or Your mods): flat list rows inside the panel, divided by hairlines; only rows on screen draw. */
	private final class Results extends Node {
		private final List<Entry> list = new ArrayList<>();
		private Tab mode = Tab.MODS;

		void mode(Tab next) {
			mode = next;
			invalidate();
		}

		int count() {
			return list.size();
		}

		boolean packs() {
			return mode == Tab.PACKS || mode == Tab.SHADERS;
		}

		void setHits(List<Hit> found) {
			List<Entry> next = new ArrayList<>();
			String kind = tab.kind == null ? "mod" : tab.kind;
			for (Hit hit : found) {
				Entry e = null;
				for (Entry old : list) {
					if (old.hit != null && old.hit.id().equals(hit.id())) {
						e = old;
						break;
					}
				}
				if (e == null) {
					e = new Entry();
				}
				e.show(hit, kind);
				next.add(e);
			}
			swap(next);
		}

		void setItems(List<Item> items) {
			List<Entry> next = new ArrayList<>();
			for (Item item : items) {
				Entry e = new Entry();
				e.show(item);
				next.add(e);
			}
			swap(next);
		}

		private void swap(List<Entry> next) {
			clearChildren();
			list.clear();
			for (int i = 0; i < next.size(); i++) {
				Entry e = next.get(i);
				e.index = i;
				list.add(add(e));
			}
			invalidate();
			LibraryPage.this.invalidate();
		}

		void refreshAll() {
			for (Entry e : list) {
				e.refresh();
			}
		}

		/** Rows follow installs and removals going on (their buttons say "Installing…"), checked once a tick. */
		void followBusy() {
			for (Entry e : list) {
				boolean doing = busy.containsKey(e.key());
				if (doing != e.shownBusy) {
					e.refresh();
				}
			}
		}

		@Override
		public float prefHeight(float width) {
			float sum = 0;
			for (Entry e : list) {
				sum += e.heightFor(width);
			}
			return sum;
		}

		/** Each row as tall as its words need at this width (never cut: the name, the author, the whole summary). */
		@Override
		protected void layout() {
			float ry = y;
			for (Entry e : list) {
				float rh = e.heightFor(w);
				e.setBounds(x, ry, w, rh);
				ry += rh;
			}
		}

		@Override
		protected void paintChildren(Canvas c) {
			Node view = parent();
			float top = view == null ? Float.NEGATIVE_INFINITY : view.y();
			float bottom = view == null ? Float.POSITIVE_INFINITY : view.bottom();
			for (Entry e : list) {
				if (e.bottom() >= top && e.y() <= bottom) {
					paintChild(c, e);
				}
			}
		}
	}

	/**
	 * One result or one installed item, as a list row: its picture (a 56 px icon for mods, a 128×72 picture for packs and
	 * shaders), the name with its author (the author on its own line when both don't fit), the whole summary (Your mods: what it is
	 * and its version), the row as tall as those need and nothing cut, then two fixed
	 * columns at the right: downloads (right-aligned, the mark at a fixed x) and the action (Install, or "Installed" and ⋯).
	 */
	private final class Entry extends Pressable {
		private @Nullable Hit hit;
		private @Nullable Item item;
		private String kind = "mod";
		int index;
		boolean shownBusy;
		private final TextLine name = DsType.line(DsType.STRONG, "");
		private final com.flintclient.client.ui.kit.Wrap nameWrap = new com.flintclient.client.ui.kit.Wrap(DsType.STRONG, "");
		/** The width (px), scale and font the name and author were lined up for, and whether "by author" went below the name. */
		private int linesPx = -1;
		private float linesScale = -1;
		private int linesFont = -1;
		private boolean byBelow;
		private final TextLine by = DsType.line(DsType.BODY, "");
		private final TextLine meta = DsType.line(DsType.BODY, "");
		private final List<TextLine> metaLines = List.of(meta);
		private final TextLine downloads = DsType.line(DsType.BODY, "");
		private final TextLine status = DsType.line(DsType.LABEL, "");
		private final com.flintclient.client.ui.kit.Wrap summaryWrap = new com.flintclient.client.ui.kit.Wrap(DsType.BODY, "");
		private String artKey = "";
		private String previewKey = "";
		/** The picture fetches, built when the row is filled so painting allocates nothing. */
		private MenuArt.@Nullable ArtFetch iconFetch;
		private MenuArt.@Nullable ArtFetch previewFetch;
		private MenuArt.@Nullable ArtFetch fileFetch;
		private String fileArtKey = "";
		private final DsButton main;
		private final DsButton builtInButton;
		private final DsIconButton manage;
		private final DsButton turnOnButton;
		private @Nullable ModuleDescriptor builtIn;
		private float textRight;
		private float countLeft;
		/** Whether the downloads column shows (results only; a half-screen window gives its room to the name and summary). */
		private boolean countShown;

		Entry() {
			super(null);
			setAction(this::opened);
			main = add(new DsButton("Install", DsButton.Kind.SECONDARY, this::mainPressed).size(DsButton.Size.SM));
			builtInButton = add(new DsButton("Use Flint's", DsButton.Kind.GHOST, this::builtInPressed).size(DsButton.Size.SM));
			manage = add(new LibraryMoreButton("Manage", this::managePressed));
			turnOnButton = add(new DsButton("Turn on", DsButton.Kind.GHOST, () -> turnOn(kind)).size(DsButton.Size.SM));
		}

		void show(Hit h, String k) {
			hit = h;
			item = null;
			kind = k;
			name.set(h.title());
			nameWrap.set(h.title());
			linesPx = -1;
			by.set(h.author().isEmpty() ? "" : "by " + h.author());
			String about = ModText.description(h.description());
			if (!about.equals(summaryWrap.text())) {
				summaryWrap.set(about);
				linesPx = -1;
			}
			downloads.set(downloadsText(h.downloads()));
			artKey = h.icon() == null ? "" : "library/" + h.icon();
			previewKey = h.preview() == null ? "" : "library/preview/" + h.preview();
			LibraryLink l = link;
			String iconUrl = h.icon();
			String previewUrl = h.preview();
			iconFetch = iconUrl == null || l == null ? null : ignored -> l.art(iconUrl);
			previewFetch = previewUrl == null || l == null ? null : ignored -> l.art(previewUrl);
			fileFetch = null;
			fileArtKey = "";
			builtIn = "mod".equals(k) ? builtIn(h.slug(), h.title()) : null;
			name(h.title());
			tooltip(null);
			refresh();
		}

		void show(Item it) {
			item = it;
			hit = null;
			kind = it.kind();
			name.set(it.title());
			nameWrap.set(it.title());
			linesPx = -1;
			by.set("");
			summaryWrap.set("");
			linesPx = -1;
			downloads.set("");
			// What it is and its version in words ("Mod · Version 0.9.4"), never its file name.
			String what = switch (it.kind()) {
				case "resourcepack" -> "Resource pack";
				case "shader" -> "Shader";
				default -> "Mod";
			};
			String version = ModText.version(it.version(), counts.gameVersion());
			meta.set(what + (version.isEmpty() ? "" : " · " + version) + (it.enabled() ? "" : " · Off"));
			// No address (put in by hand): the file's own picture, keyed by the file (see paintIcon).
			artKey = it.icon() != null ? "library/" + it.icon() : "shader".equals(it.kind()) ? "" : "library/local/" + it.kind() + "/" + it.fileName();
			previewKey = "";
			LibraryLink l = link;
			String iconUrl = it.icon();
			iconFetch = iconUrl == null || l == null ? null : ignored -> l.art(iconUrl);
			previewFetch = null;
			fileFetch = l == null ? null : ignored -> localArt(it);
			fileArtKey = artKey + "#file";
			builtIn = null;
			name(it.title());
			tooltip(null);
			refresh();
		}

		String key() {
			return hit != null ? hit.id() : item != null ? item.fileName() : "";
		}

		private boolean installed() {
			return item != null || hit != null && hit.installed() != null;
		}

		/** {@link LibraryLink#ADDED} or {@link LibraryLink#REMOVED} while that waits for a restart, else empty. */
		private String pending() {
			return item != null ? item.pending() : hit != null && hit.installed() != null ? hit.installed().pending() : "";
		}

		private String fileName() {
			return item != null ? item.fileName() : hit != null && hit.installed() != null ? hit.installed().fileName() : "";
		}

		/** The controls for what the entry is now. */
		void refresh() {
			String doing = busy.get(key());
			shownBusy = doing != null;
			boolean pack = !"mod".equals(kind);
			String waits = pending();
			boolean yours = item != null;
			boolean removing = LibraryLink.REMOVED.equals(waits);
			main.loading(false);
			if (doing != null) {
				main.setVisible(true);
				main.setLabel(doing);
				main.loading(true);
				main.setKind(DsButton.Kind.SECONDARY);
				main.setDisabled(doing);
			} else if (removing) {
				// Taken out, going at the restart: Undo keeps it.
				main.setVisible(true);
				main.setLabel("Undo");
				main.setKind(DsButton.Kind.SECONDARY);
				main.setEnabled(true);
			} else if (installed()) {
				main.setVisible(false);
				main.setEnabled(true);
			} else {
				main.setVisible(true);
				main.setLabel("Install");
				main.setKind(DsButton.Kind.SECONDARY);
				main.setEnabled(true);
			}
			status.set(installed() && !yours && doing == null && !removing ? "Installed" : "");
			by.set(hit == null ? "" : (hit.author().isEmpty() ? "" : "by " + hit.author())
				+ (LibraryLink.ADDED.equals(waits) ? (hit.author().isEmpty() ? "" : " · ") + "Applies after a restart"
				: removing ? (hit.author().isEmpty() ? "" : " · ") + "Removed after a restart" : ""));
			if (yours && item != null) {
				String base = meta.text().replace(" · Removed after a restart", "");
				meta.set(removing ? base + " · Removed after a restart" : base);
			}
			manage.setVisible(installed() && doing == null && !removing);
			turnOnButton.setVisible(!yours && pack && installed() && doing == null && !removing);
			turnOnButton.setLabel("Turn on");
			boolean offer = builtIn != null && doing == null && !installed();
			builtInButton.setVisible(offer);
			if (offer) {
				boolean isOn = on(builtIn);
				builtInButton.setLabel(isOn ? "Flint's " + builtIn.name() + " is on" : "Use Flint's " + builtIn.name());
				if (isOn) {
					builtInButton.setDisabled("Already on in the Flint menu");
				} else {
					builtInButton.setEnabled(true);
				}
			}
			invalidate();
		}

		private void opened() {
			if (hit != null) {
				openDetail(hit, kind);
			}
		}

		private void mainPressed() {
			if (LibraryLink.REMOVED.equals(pending())) {
				keep(key(), fileName(), name.text(), hit == null ? null : hit.id());
			} else if (hit != null && !installed()) {
				install(hit, kind);
			}
			refresh();
		}

		private void managePressed() {
			if (hit != null) {
				openMenu(manage, hit, kind);
			} else if (item != null) {
				openItemMenu(manage, item);
			}
		}

		private void builtInPressed() {
			if (builtIn != null) {
				useBuiltIn(builtIn);
			}
		}

		@Override
		public boolean focusable() {
			return hit != null;
		}

		@Override
		public boolean interactive() {
			return hit != null;
		}

		private float pictureW() {
			return results.packs() ? THUMB_W : ICON_ROW;
		}

		@Override
		protected void layout() {
			float bh = Ds.H_SM;
			float by0 = y + (h - bh) / 2;
			float right = x + w - Ds.S16;
			float actionLeft = right - ACTION_W;
			// The action column: Install (Undo, Installing…) filling it, or "Installed" (drawn) and ⋯ at its right end.
			if (main.visible()) {
				main.setBounds(actionLeft, by0, ACTION_W, bh);
			} else {
				main.setBounds(x, y, 0, 0);
			}
			if (manage.visible()) {
				manage.setBounds(right - Ds.H_SM, by0, Ds.H_SM, bh);
			} else {
				manage.setBounds(x, y, 0, 0);
			}
			countShown = item == null && w >= 400;
			countLeft = countShown ? actionLeft - Ds.S16 - COUNT_W : actionLeft;
			textRight = textRight(x, w, by0, true);
		}

		/**
		 * The text column's right edge for a row at {@code rx} that wide: the downloads column (results only), then the optional
		 * buttons while the text keeps room. {@code place}: also puts those buttons (layout); without, it only measures.
		 */
		private float textRight(float rx, float rw, float by0, boolean place) {
			float actionLeft = rx + rw - Ds.S16 - ACTION_W;
			float edge = item == null && rw >= 400 ? actionLeft - Ds.S16 - COUNT_W : actionLeft;
			float textLeast = rx + Ds.S16 + pictureW() + Ds.S16 + 140;
			for (int i = 0; i < 2; i++) {
				DsButton extra = i == 0 ? turnOnButton : builtInButton;
				if (!extra.visible()) {
					if (place) {
						extra.setBounds(rx, y, 0, 0);
					}
					continue;
				}
				float tw = extra.prefWidth();
				if (edge - Ds.S16 - tw > textLeast) {
					if (place) {
						extra.setBounds(edge - Ds.S16 - tw, by0, tw, Ds.H_SM);
					}
					edge -= Ds.S16 + tw;
				} else if (place) {
					extra.setBounds(rx, y, 0, 0);
				}
			}
			return edge - Ds.S16;
		}

		/** The row's height at {@code rowW}: what its name, author and summary need there, never less than the picture's row. */
		float heightFor(float rowW) {
			Canvas m = measure();
			float tw = Math.max(40, textRight(0, rowW, 0, false) - (Ds.S16 + pictureW() + Ds.S16));
			lineUp(m, tw);
			float least = results.packs() ? PACK_ROW_H : ROW_H;
			return Math.max(least, textBlockH(m) + 2 * Ds.S8);
		}

		/** Lines the name up at {@code tw} (it wraps) and decides whether "by author" fits after it or goes below. */
		private void lineUp(Canvas c, float tw) {
			int px = Math.max(1, c.px(tw));
			int font = com.flintclient.client.render.PixelFace.everywhere();
			if (px == linesPx && c.unitScale() == linesScale && font == linesFont) {
				return;
			}
			linesPx = px;
			linesScale = c.unitScale();
			linesFont = font;
			List<TextLine> names = nameWrap.lines(c, px);
			float last = names.isEmpty() ? 0 : DsPaint.width(c, names.get(names.size() - 1));
			byBelow = !by.text().isEmpty() && last + Ds.S8 + DsPaint.width(c, by) > tw;
		}

		/** The text block's height as lined up: the name's lines, the author's own line when it went below, the summary. */
		private float textBlockH(Canvas c) {
			float nameH = DsType.lineHeight(DsType.STRONG);
			float lineH = DsType.lineHeight(DsType.BODY);
			int summary = item != null ? 1 : summaryWrap.text().isEmpty() ? 0 : summaryWrap.lines(c, linesPx).size();
			return nameWrap.lines(c, linesPx).size() * nameH + (byBelow ? lineH : 0) + (summary > 0 ? Ds.S4 / 2 + summary * lineH : 0);
		}

		@Override
		protected void paint(Canvas c) {
			if (index > 0) {
				DsPaint.divider(c, x, y, w, DsTheme.LINE);
			}
			if (hit != null && hover > 0.01F) {
				DsPaint.surface(c, x + Ds.S4, y + 2, w - Ds.S8, h - 4, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, hover), 0);
			}
			float pw = pictureW();
			float px = x + Ds.S16;
			if (results.packs()) {
				paintPreview(c, px, y + (h - THUMB_H) / 2, THUMB_W, THUMB_H);
			} else {
				paintIcon(c, px, y + (h - ICON_ROW) / 2, ICON_ROW);
			}
			float tx = px + pw + Ds.S16;
			float tw = Math.max(40, textRight - tx);
			// The name (wrapped), "by author" after it or on its own line, then the whole summary (Your mods: one meta line),
			// centred as a block in the row. Lined up once per width (heightFor did it at layout); nothing is cut.
			lineUp(c, tw);
			List<TextLine> names = nameWrap.lines(c, linesPx);
			List<TextLine> lines = item != null ? metaLines : summaryWrap.text().isEmpty() ? List.of() : summaryWrap.lines(c, linesPx);
			float nameH = DsType.lineHeight(DsType.STRONG);
			float lineH = DsType.lineHeight(DsType.BODY);
			float top = y + (h - textBlockH(c)) / 2;
			float firstNy = top + nameH / 2;
			float ny = firstNy;
			for (int i = 0; i < names.size(); i++) {
				ny = top + nameH / 2 + i * nameH;
				DsPaint.text(c, names.get(i), tx, ny, tw, DsTheme.TEXT);
			}
			float bottom = ny + nameH / 2;
			if (!by.text().isEmpty()) {
				if (byBelow) {
					DsPaint.text(c, by, tx, bottom + lineH / 2, tw, DsTheme.TEXT_3);
					bottom += lineH;
				} else {
					float nw = names.isEmpty() ? 0 : DsPaint.width(c, names.get(names.size() - 1));
					DsPaint.text(c, by, tx + nw + Ds.S8, ny, tw - nw - Ds.S8, DsTheme.TEXT_3);
				}
			}
			float ly = bottom + Ds.S4 / 2 + lineH / 2;
			for (TextLine line : lines) {
				DsPaint.text(c, line, tx, ly, tw, item != null ? DsTheme.TEXT_3 : DsTheme.TEXT_2);
				ly += lineH;
			}
			// Downloads: right-aligned in their column on the name line, the mark just before the number.
			if (countShown && !downloads.text().isEmpty()) {
				float room = COUNT_W - Ds.ICON_SM - Ds.S4;
				float numberLeft = countLeft + COUNT_W - Math.min(DsPaint.width(c, downloads), room);
				DsIcons.drawCentered(c, DsIcon.DOWNLOAD, numberLeft - Ds.S4 - Ds.ICON_SM / 2, firstNy, Ds.ICON_SM, DsTheme.TEXT_3);
				DsPaint.textRight(c, downloads, countLeft + COUNT_W, firstNy, room, DsTheme.TEXT_2);
			}
			if (!status.text().isEmpty()) {
				float sr = manage.visible() ? manage.x() - Ds.S4 : x + w - Ds.S16;
				DsPaint.textRight(c, status, sr, y + h / 2, ACTION_W - Ds.H_SM - Ds.S4, DsTheme.TEXT_2);
			}
			if (hit != null) {
				DsPaint.focusRing(c, x + Ds.S4, y + 2, w - Ds.S8, h - 4, Ds.rControl(), focus);
			}
		}

		/**
		 * A pack's or shader's 128×72 picture: its featured preview filling the box (cropped, never stretched), else its own
		 * pack.png whole on a quiet tile; a flat tile while nothing has loaded (never a glyph).
		 */
		private void paintPreview(Canvas c, float px, float py, float pw, float ph) {
			MenuArt.Entry preview = null;
			if (!previewKey.isEmpty() && previewFetch != null) {
				preview = MenuArt.art(previewKey, 384, 216, previewFetch);
			}
			int x0 = c.px(px);
			int y0 = c.px(py);
			int w0 = c.px(px + pw) - x0;
			int h0 = c.px(py + ph) - y0;
			int radius = c.px(Ds.rControl());
			if (preview != null && preview.texture() != null && preview.width() > 0) {
				cover(c, preview, x0, y0, w0, h0);
				c.roundCorners(x0, y0, w0, h0, radius, DsTheme.SURFACE_2);
				return;
			}
			DsPaint.surface(c, px, py, pw, ph, Ds.rControl(), DsTheme.SURFACE_3, DsTheme.LINE);
			MenuArt.Entry icon = null;
			if (!artKey.isEmpty() && iconFetch != null) {
				icon = MenuArt.art(artKey, 128, 128, iconFetch);
			}
			if (icon != null && icon.texture() != null && icon.width() > 0) {
				float side = ph - Ds.S8;
				int s = c.px(px + pw / 2 + side / 2) - c.px(px + pw / 2 - side / 2);
				int ix = c.px(px + pw / 2 - side / 2);
				int iy = c.px(py + Ds.S4);
				c.texture(icon.texture(), ix, iy, s, s, icon.width(), icon.height(), 0xFFFFFFFF);
			}
		}

		/** Draws the picture over the whole pixel box, cropping the overflow evenly (object-fit: cover). */
		private void cover(Canvas c, MenuArt.Entry e, int x0, int y0, int w0, int h0) {
			int ew = e.width();
			int eh = e.height();
			float scale = Math.max(w0 / (float) ew, h0 / (float) eh);
			int sw = Math.max(1, Math.min(ew, Math.round(w0 / scale)));
			int sh = Math.max(1, Math.min(eh, Math.round(h0 / scale)));
			c.textureRegion(e.texture(), x0, y0, w0, h0, (ew - sw) / 2, (eh - sh) / 2, sw, sh, ew, eh, 0xFFFFFFFF);
		}

		/** The project's picture; a flat neutral tile (no glyph) until it loads or when there is none. */
		private void paintIcon(Canvas c, float ix, float iy, float size) {
			Texture texture = null;
			MenuArt.Entry entry = null;
			if (!artKey.isEmpty() && iconFetch != null) {
				entry = MenuArt.art(artKey, 128, 128, iconFetch);
				texture = entry.texture();
			} else if (item != null && item.icon() == null && fileFetch != null && !artKey.isEmpty()) {
				// Put in by hand (no address): the pack's own pack.png, the mod's own icon, read from its file.
				entry = MenuArt.art(artKey, 128, 128, fileFetch);
				texture = entry.texture();
			}
			if (entry != null && entry.failed() && item != null && iconFetch != null && fileFetch != null && !artKey.isEmpty()) {
				// Its host's icon couldn't be had (an animated GIF, say): the installed file's own icon instead.
				entry = MenuArt.art(fileArtKey, 128, 128, fileFetch);
				texture = entry.texture();
			}
			paintArt(c, ix, iy, size, entry, texture);
		}
	}

	/**
	 * A mod's icon in its square: the picture, else a flat tile while it loads, else (none to be had) the tile with the mod
	 * glyph, never an empty square.
	 */
	static void paintArt(Canvas c, float ix, float iy, float size, MenuArt.@Nullable Entry entry, @Nullable Texture texture) {
		if (entry != null && texture != null && entry.width() > 0) {
			int px = c.px(ix);
			int py = c.px(iy);
			int ps = c.px(ix + size) - px;
			c.texture(texture, px, py, ps, ps, entry.width(), entry.height(), 0xFFFFFFFF);
			c.roundCorners(px, py, ps, ps, c.px(Ds.rControl()), DsTheme.SURFACE_2);
			return;
		}
		DsPaint.surface(c, ix, iy, size, size, Ds.rControl(), DsTheme.SURFACE_3, DsTheme.LINE);
		if (entry == null || entry.failed()) {
			float glyph = size >= 32 ? Ds.ICON_LG : Ds.ICON_MD;
			DsIcons.drawCentered(c, DsIcon.PUZZLE, ix + size / 2, iy + size / 2, glyph, DsTheme.TEXT_3);
		}
	}

	/** An installed item's own picture, read from its file on the art worker (see {@link LibraryLocalArt}). */
	static com.flintclient.client.module.social.MenuLink.Art localArt(Item it) throws LinkException {
		byte[] bytes = LibraryLocalArt.read(MenuHost.gameFolder(), it.kind(), it.fileName());
		if (bytes == null) {
			throw new LinkException("no picture", false);
		}
		return new com.flintclient.client.module.social.MenuLink.Art(true, bytes);
	}

	/**
	 * A download count as the column shows it: one decimal under 100 ("8.9M", "12.0M", "4.5K"), none from 100 up ("305M",
	 * "120K"), so neighbouring rows read alike. Pure.
	 */
	static String downloadsText(long n) {
		if (n >= 1_000_000) {
			double m = n / 1_000_000.0;
			return m >= 99.95 ? Math.round(m) + "M" : String.format(Locale.ROOT, "%.1fM", m);
		}
		if (n >= 1_000) {
			double k = n / 1_000.0;
			return k >= 999.5 ? "1.0M" : k >= 99.95 ? Math.round(k) + "K" : String.format(Locale.ROOT, "%.1fK", k);
		}
		return Long.toString(n);
	}

	// ---------- the pager ----------

	/**
	 * The panel's footer: "1–20 of 12,480" at the left; previous, the page numbers (with gaps) and next at the right. With one
	 * page there is no pager, only "1 result" / "12 results".
	 */
	private final class Pager extends Node {
		private final TextLine rangeLine = DsType.line(DsType.BODY, "");
		private final DsIconButton prev;
		private final DsIconButton next;
		private final List<PageNumber> numbers = new ArrayList<>();
		private int shownPage = -1;
		private int shownPages = -1;
		private int shownCount = -1;
		private long shownTotal = -1;

		Pager() {
			prev = add(new DsIconButton(DsIcon.CHEVRON_LEFT, "Previous page", () -> turnPage(page - 1)).kind(DsButton.Kind.GHOST).size(DsButton.Size.SM));
			next = add(new DsIconButton(DsIcon.CHEVRON_RIGHT, "Next page", () -> turnPage(page + 1)).kind(DsButton.Kind.GHOST).size(DsButton.Size.SM));
			for (int i = 0; i < 7; i++) {
				numbers.add(add(new PageNumber()));
			}
		}

		private void sync() {
			int per = per();
			int pages = pages(total, per);
			if (page == shownPage && pages == shownPages && hits.size() == shownCount && total == shownTotal) {
				return;
			}
			shownPage = page;
			shownPages = pages;
			shownCount = hits.size();
			shownTotal = total;
			boolean paged = pages > 1 && hits.size() > 0;
			rangeLine.set(paged ? range(page, per, hits.size(), total) : resultCount(hits.size()));
			int[] buttons = pageButtons(page, pages);
			for (int i = 0; i < numbers.size(); i++) {
				PageNumber n = numbers.get(i);
				n.setVisible(paged && i < buttons.length);
				if (i < buttons.length) {
					n.set(buttons[i]);
				}
			}
			prev.setVisible(paged);
			next.setVisible(paged);
			if (page > 0) {
				prev.setEnabled(true);
			} else {
				prev.setDisabled("This is the first page");
			}
			if (page < pages - 1) {
				next.setEnabled(true);
			} else {
				next.setDisabled("This is the last page");
			}
			invalidate();
		}

		@Override
		protected void layout() {
			sync();
			float bw = Ds.H_SM;
			float by = y + (h - bw) / 2;
			float right = x + w;
			next.setBounds(right - bw, by, bw, bw);
			right -= bw + Ds.S4;
			for (int i = numbers.size() - 1; i >= 0; i--) {
				PageNumber n = numbers.get(i);
				if (!n.visible()) {
					n.setBounds(x, y, 0, 0);
					continue;
				}
				float nw = n.prefWidth();
				n.setBounds(right - nw, by, nw, bw);
				right -= nw + Ds.S4;
			}
			prev.setBounds(right - bw, by, bw, bw);
		}

		@Override
		protected void paint(Canvas c) {
			sync();
			if (!rangeLine.text().isEmpty()) {
				float limit = prev.visible() ? prev.x() - x - Ds.S16 : w;
				DsPaint.text(c, rangeLine, x, y + h / 2, Math.max(0, limit), DsTheme.TEXT_2);
			}
		}
	}

	/** "1 result", "12 results". */
	static String resultCount(int n) {
		return String.format(Locale.ROOT, "%,d %s", n, n == 1 ? "result" : "results");
	}

	/** One page number (or a gap, "…", that does nothing). */
	private final class PageNumber extends Pressable {
		private final TextLine label = DsType.line(DsType.LABEL, "");
		private int value = -1;

		PageNumber() {
			super(null);
			setAction(() -> {
				if (value >= 0) {
					turnPage(value);
				}
			});
		}

		void set(int v) {
			value = v;
			label.set(v < 0 ? "…" : String.format(Locale.ROOT, "%,d", v + 1));
			name(v < 0 ? "More pages" : "Page " + (v + 1));
		}

		@Override
		public boolean focusable() {
			return value >= 0;
		}

		@Override
		public boolean interactive() {
			return value >= 0;
		}

		@Override
		public float prefWidth() {
			return Math.max(Ds.H_SM, DsPaint.width(measure(), label) + Ds.S16);
		}

		@Override
		public String narration() {
			return accessibleName() + (value == page ? ", current" : "");
		}

		@Override
		protected void paint(Canvas c) {
			boolean on = value == page;
			if (on) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.SELECTED, DsTheme.LINE_FOCUS);
			} else if (value >= 0 && hover > 0.01F) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, hover), 0);
			}
			DsPaint.textCentered(c, label, x + w / 2, y + h / 2, w, on ? DsTheme.TEXT : value < 0 ? DsTheme.TEXT_4 : DsTheme.TEXT_2);
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}
	}

	/**
	 * The chip row's last chip, "More" with a down chevron (the kit's chip face; the chevron says it opens a menu): it shows as
	 * selected while the picked category is one of those inside it.
	 */
	private static final class MoreChip extends DsChip {
		MoreChip(Runnable open) {
			super("More", false, on -> open.run());
			name("More categories");
		}

		@Override
		public float prefWidth() {
			return super.prefWidth() + Ds.ICON_SM + Ds.S4;
		}

		@Override
		protected void paint(Canvas c) {
			super.paint(c);
			int ink = enabled() ? com.flintclient.client.ui.kit.ds.DsChipFace.mixInk(isSelected() ? 1 : 0, hover) : DsTheme.TEXT_4;
			DsIcons.drawCentered(c, DsIcon.CHEVRON_DOWN, x + w - Ds.S12 - Ds.ICON_SM / 2, y + h / 2, Ds.ICON_SM, ink);
		}
	}

	// ---------- the manage menu ----------

	/** A popover's list of actions: a label each (no icons), a divider, a destructive item in the danger colour. */
	static final class MenuList extends Node {
		private final List<Node> rows = new ArrayList<>();

		void item(String text, Runnable run, boolean danger) {
			rows.add(add(new MenuRow(text, run, danger)));
			invalidate();
		}

		void divider() {
			rows.add(add(new Node() {
				@Override
				public float prefHeight(float width) {
					return Ds.S12;
				}

				@Override
				protected void paint(Canvas c) {
					DsPaint.divider(c, x + Ds.S8, y + h / 2, w - 2 * Ds.S8, DsTheme.LINE);
				}
			}));
		}

		@Override
		public float prefHeight(float width) {
			float hgt = 2 * Ds.S4;
			for (Node r : rows) {
				hgt += r.prefHeight(width);
			}
			return hgt;
		}

		@Override
		protected void layout() {
			float ry = y + Ds.S4;
			for (Node r : rows) {
				float rh = r.prefHeight(w);
				r.setBounds(x + Ds.S4, ry, w - 2 * Ds.S4, rh);
				ry += rh;
			}
		}
	}

	private static final class MenuRow extends Pressable {
		private final TextLine label;
		private final boolean danger;
		private final Runnable run;

		MenuRow(String text, Runnable run, boolean danger) {
			super(null);
			this.label = DsType.line(DsType.LABEL, text);
			this.danger = danger;
			this.run = run;
			setAction(this::pressed);
			name(text);
		}

		private void pressed() {
			KitScreen s = screen();
			Node n = parent();
			while (n != null && !(n instanceof DsPopover)) {
				n = n.parent();
			}
			if (n instanceof DsPopover p) {
				p.close();
			} else if (s != null) {
				s.closeModal(this);
			}
			run.run();
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_MD;
		}

		@Override
		protected void paint(Canvas c) {
			if (hover > 0.01F || focus > 0.01F) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, Math.max(hover, focus)), 0);
			}
			int ink = danger ? DsTheme.DANGER : DsTheme.TEXT;
			DsPaint.text(c, label, x + Ds.S16, y + h / 2, w - Ds.S16 - Ds.S8, ink);
		}
	}
}
