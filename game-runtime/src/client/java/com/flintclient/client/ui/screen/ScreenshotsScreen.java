package com.flintclient.client.ui.screen;

import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.platform.Keys;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Pixels;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ScrollView;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsChip;
import com.flintclient.client.ui.kit.ds.DsChipFace;
import com.flintclient.client.ui.kit.ds.DsDropdown;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsKeyCap;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPages;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsSound;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsToasts;
import com.flintclient.client.ui.kit.ds.DsTopBar;
import com.flintclient.client.ui.kit.ds.DsType;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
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
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Flint's screenshots gallery (1.0.9, the owner-eye pass of 12-20): the profile's screenshots, and the other screenshot folders
 * on this PC (read-only, {@link ScreenshotSources}; one "Other folders" chip, never an app's name), on a flat, opaque page. The
 * grid fills the width (auto-fill columns, about 6 at 1920 and 5 at 1280) and scrolls; it pages only past {@link #PAGE_SIZE}
 * pictures. Grouped by day ("Today", "Yesterday", "Dec 14") with only the time under each tile; newest first, oldest first or by
 * name. Thumbnails are decoded around the visible rows ahead of the scroll, and the grid shows once the first screenful is
 * ready (no empty tiles). The viewer: the date as its title ("Dec 19, 2026 · 9:05 PM"), "1920 × 1080 · 1.7 MB" under it, Copy
 * image (the Screenshot mod's clipboard code), Open, Show in folder and Delete (another folder's picture: Save to Flint instead,
 * never Delete); previous / next by the side chevrons (and the arrow keys), back by the top-left arrow (and Esc). Delete moves
 * the file into Flint's screenshot trash ({@link ScreenshotTrash}) and offers Undo (accent) in a band the picture never
 * reaches; Undo (or Ctrl+Z) brings the picture back and shows it again. With no screenshots the page says how to take one, with
 * the player's own screenshot key as a key cap, and offers the folder. Platform-free: the folder, the system calls and the
 * clipboard come from {@link MenuHost}, pictures are decoded off the render thread ({@link com.flintclient.client.render.ScaledPicture}, size limits checked first). Opened from the
 * main menu's camera and the pause screen; Esc goes back to where it came from.
 *
 * <p>Under the kit's one top bar ({@link DsTopBar}) its tabs are the media pages: the Library (where the Flint app offers it,
 * {@link com.flintclient.client.control.rshift.FlintLibraryScreen}, which opens this screen on that page) and this gallery,
 * changed with the kit's page motion ({@link DsPages}).
 */
public class ScreenshotsScreen extends DsScreen {
	/** The top bar's tabs where the Library is offered (the media pages). */
	static final String[] MEDIA_TABS = {"Library", "Screenshots"};
	/** A tile's narrowest width in units (280 px at 1080p): 6 columns at 1920 × 1080, 5 at 1280 × 720, 3 at 854 × 480. */
	static final float TILE_MIN = 140;
	static final int MAX_COLUMNS = 8;
	static final float GAP = Ds.S12;
	/** Room around the grid's tiles inside its scroll view (their focus rings). */
	static final float GRID_INSET = 2;
	/** The line under a tile with its time. */
	static final float CAPTION_H = 18;
	/** More pictures than this are split into pages (a pager in the footer); fewer simply scroll. */
	static final int PAGE_SIZE = 200;
	/** Thumbnails are decoded at the tile's size on screen, rounded up to this step, within these bounds (pixels wide, 16:9). */
	static final int THUMB_STEP = 64;
	static final int THUMB_MIN_W = 256;
	static final int THUMB_MAX_W = 960;
	/** The viewer's picture is scaled down to fit the window (at least this box; a 4K picture is 33 MB of video memory). */
	static final int VIEW_MAX_W = 2560;
	static final int VIEW_MAX_H = 1440;
	/** How long a delete can be undone. */
	static final long UNDO_MILLIS = 8000;
	/** The viewer's bottom band, kept free of the picture: the undo bar and toasts (36 units, 24 up) sit in it, 8 clear. */
	static final float VIEW_FOOTER = Ds.S24 + UndoBar.H + Ds.S16;
	/** Tooltips keep at least this far from the screen's edges. */
	static final float TIP_EDGE = Ds.S16;
	/** The grid waits at most this long for the first screenful of thumbnails before it shows. */
	static final long REVEAL_WAIT_MILLIS = 1500;

	static final String[] SORTS = {"Newest first", "Oldest first", "Name"};
	static final int NEWEST = 0;
	static final int OLDEST = 1;
	static final int NAME = 2;
	/** The most screenshots read from one folder (its newest), so a huge folder elsewhere stays quick. */
	static final int MAX_PER_FOLDER = 500;
	/** All the other folders together list at most this many pictures (as the Flint app's MAX_OTHERS). */
	static final int MAX_OTHERS = 2_000;
	/** Pictures larger than this across or down are read scaled down for the gallery (a 5K or ultrawide screenshot). */
	static final int PICTURE_MAX_SIDE = 4096;
	/** The sort, for this session (newest first by default). */
	private static int sort = NEWEST;
	private static int uploads;

	/** One low-priority thread for the folder, the pictures and the trash (it ends after 30 s idle). */
	static final ExecutorService WORKER = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
		Thread t = new Thread(r, "Flint screenshots");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private enum State {
		LOADING,
		READY,
		FAILED
	}

	/** One screenshot. Its textures are made and freed on the render thread. */
	static final class Shot {
		final Path path;
		final String name;
		final long modified;
		final long bytes;
		/** When it was taken: Minecraft's file-name time, else the file's modified time. */
		final long taken;
		final LocalDate day;
		/** {@link ScreenshotSources#FLINT} or {@link ScreenshotSources#OTHER}; only Flint's own may be deleted. */
		final String source;
		final boolean readOnly;
		/** "9:05 PM" (under a day heading) and "Dec 19, 2026 · 9:05 PM" (sorted by name; the viewer's title). */
		final TextLine timeLine;
		final TextLine whenLine;
		@Nullable Texture thumb;
		/** The width the thumbnail was decoded at (0: none yet). */
		int thumbW;
		int thumbH;
		State thumbState = State.LOADING;
		boolean thumbAsked;
		int token;
		int width;
		int height;

		Shot(Path path, long modified, long bytes) {
			this(path, modified, bytes, ScreenshotSources.FLINT);
		}

		Shot(Path path, long modified, long bytes, String source) {
			this.path = path;
			this.name = path.getFileName().toString();
			this.modified = modified;
			this.bytes = bytes;
			this.taken = ScreenshotSources.takenAt(name, modified);
			this.day = LocalDateTime.ofInstant(Instant.ofEpochMilli(taken), ZoneId.systemDefault()).toLocalDate();
			this.source = source;
			this.readOnly = !ScreenshotSources.FLINT.equals(source);
			this.timeLine = DsType.line(DsType.CAPTION, ScreenshotSources.timeText(taken));
			this.whenLine = DsType.line(DsType.CAPTION, ScreenshotSources.whenText(taken));
		}

		void freeThumb() {
			if (thumb != null) {
				thumb.release();
				thumb = null;
			}
			thumbW = 0;
			thumbState = State.LOADING;
			thumbAsked = false;
			token++;
		}
	}

	private final @Nullable Object parent;
	private final Queue<Runnable> done = new ConcurrentLinkedQueue<>();
	/** What the gallery shows: {@link #allShots} under the picked source. */
	private final List<Shot> shots = new ArrayList<>();
	/** Every screenshot found: this profile's, then the other folders' (read-only). */
	private final List<Shot> allShots = new ArrayList<>();
	/** The sources with pictures, Flint first (a chip each when there are both); the picked one, "" for all. */
	private final List<String> sourceNames = new ArrayList<>();
	private final Map<String, List<Path>> sourceFolders = new HashMap<>();
	private static String sourceFilter = "";
	private final Map<LocalDate, Integer> perDay = new HashMap<>();
	private State listState = State.LOADING;
	private int listToken;
	private int page;
	private final int perPage = PAGE_SIZE;
	private int columns = 4;
	/** A picture brought back by Undo: shown in the viewer again once the folder is read. */
	private @Nullable Path restoreTo;
	private boolean opened;
	private boolean closeCue;
	private final boolean libraryFirst;

	private @Nullable DsTopBar bar;
	private @Nullable DsPages pageArea;
	private @Nullable Node library;
	private @Nullable Gallery gallery;
	private @Nullable Viewer viewer;
	private @Nullable UndoBar undoBar;

	public ScreenshotsScreen(@Nullable Object parent) {
		this(parent, false);
	}

	/** {@code libraryFirst}: opens on the Library page (where the Flint app offers it). */
	protected ScreenshotsScreen(@Nullable Object parent, boolean libraryFirst) {
		super(libraryFirst ? "Library" : "Screenshots", 560, 320);
		this.parent = parent;
		this.libraryFirst = libraryFirst;
	}

	/** Opens the gallery over the screen shown now (Esc returns to it). */
	public static void open() {
		MenuHost.show(new ScreenshotsScreen(com.flintclient.client.platform.HostScreen.current()));
	}

	/** The Library page's Back (its side column): as Esc. */
	public void leave() {
		closeRequested();
	}

	// ---------- the screen ----------

	@Override
	protected void build(Node root) {
		// The kit's one top bar over the media pages: the Library where the Flint app offers it, and this gallery.
		pageArea = root.add(new DsPages());
		gallery = new Gallery();
		library = MenuHost.libraryOffered() ? com.flintclient.client.control.rshift.FlintLibraryScreen.page(this) : null;
		String[] tabs = library != null ? MEDIA_TABS : new String[] {"Screenshots"};
		// Text-only tabs (owner rule 12-20: no decorative icons).
		int first = library != null && libraryFirst ? 0 : tabs.length - 1;
		bar = root.add(new DsTopBar(tabs, null, first, i -> showPage(i, true)).onClose(this::closeRequested));
		showPage(first, false);
		viewer = root.add(new Viewer());
		viewer.setVisible(false);
		// Undo goes over both (it shows in the viewer's bottom band), then the toasts.
		undoBar = root.add(new UndoBar());
		toasts();
	}

	/**
	 * One flat, opaque page over the whole window, on the title screen and in a world alike (audit I-1): no world, item frame,
	 * particle or snow shows through the header, the chips, the grid or the empty state. It fades in with the screen.
	 */
	@Override
	protected void paintBackdrop(Canvas c) {
		float previous = c.opacity();
		c.setOpacity(previous * opacity());
		c.fill(0, 0, Math.max(c.px(hostGuiWidth()), hostWindowWidth()) + c.scale(),
			Math.max(c.px(hostGuiHeight()), hostWindowHeight()) + c.scale(), DsTheme.BG);
		c.setOpacity(previous);
	}

	@Override
	protected void layoutContent(float width, float height) {
		if (bar != null) {
			bar.setBounds(0, 0, width, DsTopBar.HEIGHT);
		}
		if (pageArea != null) {
			pageArea.setBounds(0, DsTopBar.HEIGHT, width, height - DsTopBar.HEIGHT);
		}
		if (viewer != null) {
			viewer.setBounds(0, 0, width, height);
		}
		if (undoBar != null) {
			// Where the kit's toasts sit: bottom centre, 24 units up (in the viewer, inside its reserved band).
			float uw = Math.min(undoBar.prefWidth(), width - 2 * Ds.S24);
			undoBar.setBounds((width - uw) / 2, height - Ds.S24 - UndoBar.H, uw, UndoBar.H);
		}
		// The toast host is laid out with the page, so a toast shown since the last layout takes its place at once.
		toasts().setBounds(0, 0, width, height);
	}

	@Override
	protected void shown() {
		super.shown();
		closeCue = false;
		if (!opened) {
			opened = true;
			// Sound map: the Library is a Flint menu (open and close cues); the Screenshots page alone is silent.
			if (libraryFirst) {
				DsSound.open();
			}
		}
		reload();
	}

	/** Shows top-bar page {@code index} (the Library first where it is offered) with the kit's page change when {@code animate}. */
	private void showPage(int index, boolean animate) {
		if (pageArea == null || gallery == null) {
			return;
		}
		Node next = library != null && index == 0 ? library : gallery;
		if (next == pageArea.current()) {
			return;
		}
		if (animate) {
			DsSound.page();
		}
		pageArea.show(next, animate);
		if (animate) {
			focusPage(false);
		}
	}

	/** The Library page takes typing at once (its search); the gallery starts with nothing focused. */
	private void focusPage(boolean keyboard) {
		Node search = library != null && pageArea != null && pageArea.current() == library
			? com.flintclient.client.control.rshift.FlintLibraryScreen.searchField(library) : null;
		if (search != null) {
			focus(search);
		} else if (!keyboard) {
			focus(null);
		}
	}

	@Override
	protected void initialFocus(boolean keyboard) {
		if (library != null && pageArea != null && pageArea.current() == library) {
			focusPage(keyboard);
		} else {
			super.initialFocus(keyboard);
		}
	}

	@Override
	protected void hidden() {
		super.hidden();
		// The pictures' textures are freed (they are read again if the screen comes back).
		for (Shot shot : allShots) {
			shot.freeThumb();
		}
		if (viewer != null) {
			viewer.freePicture();
		}
	}

	@Override
	protected void update() {
		Runnable task;
		while ((task = done.poll()) != null) {
			task.run();
		}
		if (library != null) {
			com.flintclient.client.control.rshift.FlintLibraryScreen.step(library);
		}
		if (gallery != null && gallery.visible() && (pageArea == null || pageArea.current() == gallery)) {
			gallery.grid.stream();
		}
		if (undoBar != null) {
			undoBar.tick();
		}
	}

	@Override
	protected void onEscape() {
		if (viewer != null && viewer.visible()) {
			closeViewer();
			return;
		}
		super.onEscape();
	}

	@Override
	protected boolean keyDown(KeyInput event) {
		// Ctrl+Z (Command+Z on macOS) brings back the last deleted screenshot while Undo is offered.
		boolean onGallery = pageArea == null || pageArea.current() == gallery || viewer != null && viewer.visible();
		if (onGallery && !typing() && !hasModal() && event.hasControlDownWithQuirk() && event.shortcutKey() == 'z' && undoBar != null
			&& undoBar.available()) {
			undoBar.runUndo();
			return true;
		}
		if (viewer != null && viewer.visible() && !typing() && !hasModal()) {
			if (event.isLeft()) {
				viewer.step(-1);
				return true;
			}
			if (event.isRight()) {
				viewer.step(1);
				return true;
			}
			if (event.key() == Keys.DELETE) {
				deleteShown();
				return true;
			}
			if (event.isCopy()) {
				copy(viewer.shot());
				return true;
			}
		}
		return super.keyDown(event);
	}

	@Override
	protected void closeRequested() {
		if (!closeCue && libraryFirst) {
			closeCue = true;
			DsSound.close();
		}
		super.closeRequested();
	}

	@Override
	protected void finishClose() {
		if (hostIsShown()) {
			hostShow(parent);
		} else {
			super.finishClose();
		}
	}

	// ---------- the list ----------

	/** Reads the folders again (off the render thread); the page keeps its place where it can. */
	private void reload() {
		int token = ++listToken;
		Path folder = MenuHost.screenshotsFolder();
		if (shots.isEmpty()) {
			listState = State.LOADING;
			refresh(true);
		}
		WORKER.execute(() -> {
			ScreenshotTrash.emptyLeftovers();
			List<Shot> found = new ArrayList<>();
			boolean ok = true;
			if (Files.isDirectory(folder)) {
				try {
					listInto(found, folder, ScreenshotSources.FLINT, MAX_PER_FOLDER);
				} catch (IOException | RuntimeException e) {
					ok = false;
				}
			}
			// The other screenshot folders on this PC, read-only, all under one "Other folders" chip.
			Map<String, List<Path>> folders = new java.util.LinkedHashMap<>();
			folders.put(ScreenshotSources.FLINT, List.of(folder));
			// All the other folders together list at most MAX_OTHERS pictures (each folder its newest), as the Flint app does.
			int others = 0;
			for (Path f : ScreenshotSources.discover()) {
				if (others >= MAX_OTHERS) {
					break;
				}
				if (f.toAbsolutePath().normalize().equals(folder.toAbsolutePath().normalize())) {
					continue;
				}
				try {
					int listed = listInto(found, f, ScreenshotSources.OTHER, Math.min(MAX_PER_FOLDER, MAX_OTHERS - others));
					others += listed;
					if (listed > 0) {
						folders.computeIfAbsent(ScreenshotSources.OTHER, k -> new ArrayList<>()).add(f);
					}
				} catch (IOException | RuntimeException ignored) {
					// Unreadable: left out.
				}
			}
			boolean read = ok;
			done.add(() -> {
				if (token == listToken) {
					sourceFolders.clear();
					sourceFolders.putAll(folders);
					applyList(found, read);
				}
			});
		});
	}

	/** The pictures directly in {@code dir} (at most {@code limit}, newest kept), added to {@code into}; how many. */
	private static int listInto(List<Shot> into, Path dir, String source, int limit) throws IOException {
		List<Shot> here = new ArrayList<>();
		try (Stream<Path> files = Files.list(dir)) {
			for (Path p : (Iterable<Path>) files::iterator) {
				if (!isPicture(p.getFileName().toString())) {
					continue;
				}
				try {
					if (Files.isRegularFile(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
						here.add(new Shot(p, Files.getLastModifiedTime(p).toMillis(), Files.size(p), source));
					}
				} catch (IOException ignored) {
					// Gone while listing.
				}
			}
		}
		if (here.size() > limit) {
			here.sort(order(NEWEST));
			here.subList(limit, here.size()).clear();
		}
		into.addAll(here);
		return here.size();
	}

	static boolean isPicture(String fileName) {
		String n = fileName.toLowerCase(Locale.ROOT);
		return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg");
	}

	private void applyList(List<Shot> found, boolean ok) {
		// Keep the pictures already decoded for files still there.
		Map<Path, Shot> old = new HashMap<>();
		for (Shot s : allShots) {
			old.put(s.path, s);
		}
		List<Shot> next = new ArrayList<>(found.size());
		for (Shot s : found) {
			Shot kept = old.remove(s.path);
			next.add(kept != null && kept.modified == s.modified ? kept : s);
		}
		for (Shot gone : old.values()) {
			if (viewer == null || viewer.shot() != gone) {
				gone.freeThumb();
			}
		}
		allShots.clear();
		allShots.addAll(next);
		sourceNames.clear();
		for (Shot s : allShots) {
			if (!sourceNames.contains(s.source)) {
				sourceNames.add(s.source);
			}
		}
		sourceNames.sort(Comparator.comparingInt(n -> ScreenshotSources.FLINT.equals(n) ? 0 : 1));
		if (!sourceFilter.isEmpty() && !sourceNames.contains(sourceFilter)) {
			sourceFilter = "";
		}
		filterShots();
		listState = ok ? State.READY : State.FAILED;
		page = Math.max(0, Math.min(page, pages() - 1));
		// Undo: back to the picture it brought back, in the viewer.
		Shot restored = null;
		if (restoreTo != null) {
			for (Shot s : shots) {
				if (s.path.equals(restoreTo)) {
					restored = s;
					break;
				}
			}
			restoreTo = null;
		}
		boolean inViewer = viewer != null && viewer.visible();
		refresh(!inViewer && restored == null);
		if (restored != null) {
			page = shots.indexOf(restored) / perPage;
			if (inViewer && viewer != null) {
				viewer.show(restored);
			} else {
				openViewer(restored);
			}
		} else if (inViewer && viewer != null) {
			viewer.syncMeta();
		}
	}

	/** {@link #shots} = every screenshot from the picked source (all of them with none picked), sorted. */
	private void filterShots() {
		Shot showing = viewer != null ? viewer.shot() : null;
		shots.clear();
		for (Shot s : allShots) {
			if (sourceFilter.isEmpty() || s.source.equals(sourceFilter)) {
				shots.add(s);
			} else if (s != showing && (s.thumb != null || s.thumbAsked)) {
				s.freeThumb();
			}
		}
		sortShots();
	}

	void pickSource(String name) {
		if (name.equals(sourceFilter)) {
			return;
		}
		sourceFilter = name;
		filterShots();
		page = 0;
		refresh(true);
	}

	private void sortShots() {
		shots.sort(order(sort));
		perDay.clear();
		for (Shot s : shots) {
			perDay.merge(s.day, 1, Integer::sum);
		}
	}

	static Comparator<Shot> order(int sort) {
		Comparator<Shot> byName = Comparator.comparing(s -> s.name.toLowerCase(Locale.ROOT));
		Comparator<Shot> oldest = Comparator.<Shot>comparingLong(s -> s.taken).thenComparing(byName);
		return switch (sort) {
			case OLDEST -> oldest;
			case NAME -> byName;
			default -> oldest.reversed();
		};
	}

	int pages() {
		return pages(shots.size(), perPage);
	}

	static int pages(int count, int per) {
		return Math.max(1, (count + Math.max(1, per) - 1) / Math.max(1, per));
	}

	/** "Today", "Yesterday", "Dec 14" this year, "Dec 14, 2025" before ({@link ScreenshotSources#dayLabel}). */
	static String dayLabel(LocalDate day, LocalDate today) {
		return ScreenshotSources.dayLabel(day, today);
	}

	/** "1.4 MB", "820 KB". */
	static String sizeText(long bytes) {
		if (bytes >= 1024L * 1024L) {
			return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
		}
		return Math.max(1, Math.round(bytes / 1024.0)) + " KB";
	}

	/** The viewer's line under the date: "1920 × 1080 · 1.7 MB" (no app or folder name). */
	static String metaText(int width, int height, long bytes) {
		return (width > 0 ? width + " × " + height + " · " : "") + sizeText(bytes);
	}

	/** Columns for {@code width} units: as many {@link #TILE_MIN}-wide tiles as fit, 2 to {@link #MAX_COLUMNS}. */
	static int columnsFor(float width) {
		return Math.max(2, DsScreen.columns(width, TILE_MIN, GAP, MAX_COLUMNS));
	}

	/** The width to decode a thumbnail at for a tile {@code tilePx} pixels wide: rounded up to a step, within bounds. */
	static int thumbWidthFor(float tilePx) {
		int w = (int) Math.ceil(tilePx / THUMB_STEP) * THUMB_STEP;
		return Math.max(THUMB_MIN_W, Math.min(THUMB_MAX_W, w));
	}

	/** Rebuilds the gallery; {@code fresh}: a new list, sort, source or page (back to the top, the grid waits for its pictures). */
	private void refresh(boolean fresh) {
		if (gallery != null) {
			gallery.rebuild(fresh);
		}
	}

	private void turnPage(int to) {
		int target = Math.max(0, Math.min(pages() - 1, to));
		if (target == page) {
			return;
		}
		page = target;
		refresh(true);
	}

	// ---------- pictures ----------

	/** Decodes {@code shot}'s thumbnail {@code tw} pixels wide off the render thread (the one shown stays until it is ready). */
	private void askThumb(Shot shot, int tw) {
		if (shot.thumbAsked) {
			return;
		}
		shot.thumbAsked = true;
		int th = Math.round(tw * 9 / 16.0F);
		int token = shot.token;
		WORKER.execute(() -> {
			Pixels thumb = null;
			int w = 0;
			int h = 0;
			try {
				// The size limits are checked before reading; a picture over 4096 across is read scaled down (ScaledPicture).
				com.flintclient.client.render.ScaledPicture read = com.flintclient.client.render.ScaledPicture.read(shot.path, PICTURE_MAX_SIDE);
				if (read != null) {
					w = read.sourceWidth();
					h = read.sourceHeight();
					thumb = cover(read.pixels(), tw, th);
				}
			} catch (IOException | RuntimeException | OutOfMemoryError e) {
				thumb = null;
			}
			Pixels ready = thumb;
			int fw = w;
			int fh = h;
			done.add(() -> {
				if (shot.token != token) {
					return;
				}
				if (ready == null) {
					if (shot.thumb == null) {
						shot.thumbState = State.FAILED;
					}
					return;
				}
				shot.width = fw;
				shot.height = fh;
				if (shot.thumb != null) {
					shot.thumb.release();
				}
				shot.thumb = Texture.upload("screenshots/t" + (uploads++), ready.width(), ready.height(), ready.argb(), true);
				shot.thumbW = ready.width();
				shot.thumbH = ready.height();
				shot.thumbState = State.READY;
			});
		});
	}

	/** {@code src} cropped to {@code dw:dh} (from its middle) and scaled to {@code dw × dh} by averaging. */
	static Pixels cover(Pixels src, int dw, int dh) {
		int sw = src.width();
		int sh = src.height();
		int cw = sw;
		int ch = (int) Math.round(sw * (double) dh / dw);
		if (ch > sh) {
			ch = sh;
			cw = (int) Math.round(sh * (double) dw / dh);
		}
		return scale(src, (sw - cw) / 2, (sh - ch) / 2, cw, ch, Math.min(dw, cw), Math.min(dh, ch));
	}

	/** {@code src} scaled to fit {@code maxW × maxH} (never up), whole. */
	static Pixels fit(Pixels src, int maxW, int maxH) {
		int sw = src.width();
		int sh = src.height();
		if (sw <= maxW && sh <= maxH) {
			return src;
		}
		double k = Math.min(maxW / (double) sw, maxH / (double) sh);
		int dw = Math.max(1, (int) Math.round(sw * k));
		int dh = Math.max(1, (int) Math.round(sh * k));
		return scale(src, 0, 0, sw, sh, dw, dh);
	}

	/** The {@code cw × ch} region at ({@code cx}, {@code cy}) of {@code src}, box-filtered to {@code dw × dh}, opaque. */
	static Pixels scale(Pixels src, int cx, int cy, int cw, int ch, int dw, int dh) {
		int[] in = src.argb();
		int sw = src.width();
		int[] out = new int[dw * dh];
		for (int y = 0; y < dh; y++) {
			int y0 = cy + (int) ((long) y * ch / dh);
			int y1 = Math.max(y0 + 1, cy + (int) ((long) (y + 1) * ch / dh));
			for (int x = 0; x < dw; x++) {
				int x0 = cx + (int) ((long) x * cw / dw);
				int x1 = Math.max(x0 + 1, cx + (int) ((long) (x + 1) * cw / dw));
				long r = 0;
				long g = 0;
				long b = 0;
				int n = 0;
				for (int yy = y0; yy < y1; yy++) {
					int row = yy * sw;
					for (int xx = x0; xx < x1; xx++) {
						int p = in[row + xx];
						r += (p >>> 16) & 0xFF;
						g += (p >>> 8) & 0xFF;
						b += p & 0xFF;
						n++;
					}
				}
				out[y * dw + x] = 0xFF000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
			}
		}
		return new Pixels(dw, dh, out);
	}

	// ---------- actions ----------

	private void openViewer(Shot shot) {
		if (viewer == null || gallery == null) {
			return;
		}
		viewer.show(shot);
		viewer.setVisible(true);
		gallery.setVisible(false);
		if (bar != null) {
			bar.setVisible(false);
		}
		focus(viewer.firstFocus());
	}

	private void closeViewer() {
		if (viewer == null || gallery == null) {
			return;
		}
		Shot was = viewer.shot();
		viewer.freePicture();
		viewer.forget();
		viewer.setVisible(false);
		gallery.setVisible(true);
		if (bar != null) {
			bar.setVisible(true);
		}
		// Back on the page the picture is on, where it was in the grid.
		int at = was != null ? shots.indexOf(was) : -1;
		int onPage = at >= 0 ? at / perPage : page;
		boolean turned = onPage != page;
		page = onPage;
		refresh(turned);
		focus(was != null ? gallery.tileFor(was) : null);
	}

	private void copy(@Nullable Shot shot) {
		if (shot == null) {
			return;
		}
		Path path = shot.path;
		WORKER.execute(() -> {
			boolean ok = MenuHost.copyImage(path);
			done.add(() -> {
				if (ok) {
					toasts().show(DsIcon.CIRCLE_CHECK, "Image copied").kind(DsToasts.Kind.SUCCESS);
				} else {
					DsSound.error();
					toasts().show(DsIcon.ALERT_CIRCLE, "Couldn't copy the image").kind(DsToasts.Kind.ERROR).millis(6000);
				}
			});
		});
	}

	/**
	 * Deletes the viewer's picture: it moves into Flint's screenshot trash (emptied when the game closes) and Undo is offered.
	 * The viewer moves on to the next picture, or closes when it was the last.
	 */
	private void deleteShown() {
		if (viewer == null) {
			return;
		}
		Shot shot = viewer.shot();
		if (shot == null || shot.readOnly || !ScreenshotSources.directlyIn(shot.path, List.of(MenuHost.screenshotsFolder()))) {
			// Another folder's screenshot: Flint never deletes there.
			return;
		}
		int at = shots.indexOf(shot);
		shots.remove(shot);
		allShots.remove(shot);
		sortShots();
		if (shots.isEmpty()) {
			closeViewer();
		} else {
			viewer.show(shots.get(Math.max(0, Math.min(at, shots.size() - 1))));
			page = Math.max(0, Math.min(page, pages() - 1));
			refresh(false);
		}
		WORKER.execute(() -> {
			Path trashed = ScreenshotTrash.move(shot.path);
			done.add(() -> {
				if (trashed == null) {
					DsSound.error();
					toasts().show(DsIcon.ALERT_CIRCLE, "Couldn't delete this screenshot").kind(DsToasts.Kind.ERROR).millis(6000);
					reload();
					return;
				}
				shot.freeThumb();
				if (undoBar != null) {
					undoBar.offer(() -> undo(shot, trashed));
				}
			});
		});
	}

	/**
	 * Copies another folder's screenshot into this profile's screenshots folder under a free name (the original is left as it
	 * is), then lists again so the copy shows under Flint.
	 */
	private void saveToFlint(@Nullable Shot shot) {
		if (shot == null || !shot.readOnly || !ScreenshotSources.directlyIn(shot.path, sourceFolders.getOrDefault(shot.source, List.of()))) {
			return;
		}
		Path from = shot.path;
		Path folder = MenuHost.screenshotsFolder();
		WORKER.execute(() -> {
			Path to = null;
			try {
				Files.createDirectories(folder);
				Path free = ScreenshotSources.freeName(folder, from.getFileName().toString());
				if (free != null) {
					Files.copy(from, free, java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
					to = free;
				}
			} catch (IOException | RuntimeException e) {
				to = null;
			}
			Path copied = to;
			done.add(() -> {
				if (copied == null) {
					DsSound.error();
					toasts().show(DsIcon.ALERT_CIRCLE, "Couldn't save it to Flint").kind(DsToasts.Kind.ERROR).millis(6000);
					return;
				}
				toasts().show(DsIcon.CIRCLE_CHECK, "Saved to Flint").kind(DsToasts.Kind.SUCCESS);
				reload();
			});
		});
	}

	/** Puts a deleted picture back from the trash, then shows it again in the viewer. */
	private void undo(Shot shot, Path trashed) {
		WORKER.execute(() -> {
			// Where it really went back to (beside the original as name_1.png when that name was taken since), so the viewer finds it.
			Path back = ScreenshotTrash.restore(trashed, shot.path);
			done.add(() -> {
				if (back != null) {
					restoreTo = back;
				} else {
					DsSound.error();
					toasts().show(DsIcon.ALERT_CIRCLE, "Couldn't bring the screenshot back").kind(DsToasts.Kind.ERROR).millis(6000);
				}
				reload();
			});
		});
	}

	// ---------- the gallery page ----------

	/** The page: the source chips (with both), the count, sort and Open folder; the scrolling grid; the hint and (past 200) pages. */
	private final class Gallery extends Node {
		private final DsDropdown sortBox;
		private final DsButton folder;
		private final DsScroll scroll;
		final Grid grid;
		private final Empty empty;
		private final DsIconButton prev;
		private final DsIconButton next;
		private final List<PageNumber> numbers = new ArrayList<>();
		/** "All", "Flint", "Other folders": only when there are pictures in both. */
		private final List<DsChip> chips = new ArrayList<>();
		private final List<String> chipNames = new ArrayList<>();
		private final TextLine count = DsType.line(DsType.BODY, "");
		private final TextLine hintPress = DsType.line(DsType.BODY, "Press");
		private final TextLine hintKey = DsType.line(DsType.LABEL, "F2");
		private final TextLine hintEnd = DsType.line(DsType.BODY, "in game to take a screenshot");
		private float barY;
		private float countX;
		private float countY;
		private float countLimit;
		private boolean showHint;
		/** Where the pager starts (its left edge), or the page's right edge without one: the hint must end before it. */
		private float pagerLeft;
		private float contentLeft;

		Gallery() {
			sortBox = add(new DsDropdown(SORTS, sort, i -> {
				sort = i;
				sortShots();
				page = 0;
				refresh(true);
			}));
			folder = add(new DsButton("Open folder", DsButton.Kind.SECONDARY, () -> MenuHost.openFolder("screenshots")));
			grid = new Grid();
			scroll = add(new DsScroll(grid));
			// No fade at the edges: the last row ends on a clean line (audit H-34).
			scroll.fade(false);
			empty = add(new Empty());
			prev = add(new SafeTipButton(DsIcon.CHEVRON_LEFT, "Previous page", () -> turnPage(page - 1)).kind(DsButton.Kind.GHOST).size(DsButton.Size.SM));
			next = add(new SafeTipButton(DsIcon.CHEVRON_RIGHT, "Next page", () -> turnPage(page + 1)).kind(DsButton.Kind.GHOST).size(DsButton.Size.SM));
			for (int i = 0; i < 7; i++) {
				numbers.add(add(new PageNumber()));
			}
		}

		@Nullable Tile tileFor(Shot shot) {
			return grid.tileFor(shot);
		}

		boolean listShown() {
			return listState == State.READY && !shots.isEmpty();
		}

		void rebuild(boolean fresh) {
			boolean list = listShown();
			boolean none = listState != State.LOADING && shots.isEmpty();
			empty.setVisible(none);
			scroll.setVisible(!none);
			// With none, the empty state's own Open folder is the one action (not two).
			folder.setVisible(!none);
			sortBox.setVisible(list);
			sortBox.setSelected(sort);
			int pages = pages();
			hintKey.set(MenuHost.screenshotKeyName());
			empty.sync();
			int[] buttons = pageButtons(page, pages);
			for (int i = 0; i < numbers.size(); i++) {
				PageNumber n = numbers.get(i);
				n.setVisible(list && pages > 1 && i < buttons.length);
				if (i < buttons.length) {
					n.set(buttons[i]);
				}
			}
			prev.setVisible(list && pages > 1);
			next.setVisible(list && pages > 1);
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
			syncChips();
			grid.rebuild(fresh);
			if (fresh) {
				scroll.scrollToTop();
			}
			syncCount();
			invalidate();
		}

		/** "24 screenshots" ("· page 2 of 3" past 200), or that the folder is being read. */
		void syncCount() {
			int pages = pages();
			count.set(listState == State.LOADING || listShown() && !grid.revealed ? "Looking for screenshots…"
				: listShown() ? plural(shots.size(), "screenshot") + (pages > 1 ? " · page " + (page + 1) + " of " + pages : "")
				: "");
		}

		/** The source chips, made again only when the sources change; the picked one selected. */
		private void syncChips() {
			List<String> want = new ArrayList<>();
			if (sourceNames.size() > 1) {
				want.add("");
				want.addAll(sourceNames);
			}
			if (!want.equals(chipNames)) {
				for (DsChip chip : chips) {
					remove(chip);
				}
				chips.clear();
				chipNames.clear();
				for (String n : want) {
					chips.add(add(new DsChip(n.isEmpty() ? "All" : n, n.equals(sourceFilter), on -> pickSource(n))));
					chipNames.add(n);
				}
				layout();
			}
			for (int i = 0; i < chips.size(); i++) {
				chips.get(i).setSelected(chipNames.get(i).equals(sourceFilter));
			}
		}

		@Override
		protected void layout() {
			float m = Ds.PAGE_MARGIN;
			float avail = w - 2 * m;
			// A very wide window keeps the page to the kit's content width, centred.
			float width = wide() ? Math.min(avail, maxContentWidth()) : avail;
			float left = x + (w - width) / 2;
			float right = left + width;
			contentLeft = left;
			float top = y + m;
			// The controls row: the chips (or the count) on the left; Sort and Open folder on the right.
			float fw = folder.visible() ? folder.prefWidth() : 0;
			folder.setBounds(right - fw, top, fw, Ds.H_MD);
			float sw = Math.max(sortBox.prefWidth(), 88);
			float sx = right - (fw > 0 ? fw + Ds.S8 : 0) - sw;
			sortBox.setBounds(sx, top, sw, Ds.H_MD);
			float controlsLeft = sortBox.visible() ? sx : fw > 0 ? folder.x() : right;
			float chipsW = 0;
			for (DsChip chip : chips) {
				chipsW += chip.prefWidth() + (chipsW > 0 ? Ds.S8 : 0);
			}
			float rowBottom = top + Ds.H_MD;
			float chipY = top + (Ds.H_MD - DsChip.HEIGHT) / 2;
			// Chips that don't fit beside the controls get their own row under them (a narrow window).
			boolean ownRow = !chips.isEmpty() && left + chipsW > controlsLeft - Ds.S16;
			if (ownRow) {
				chipY = rowBottom + Ds.S8;
				rowBottom = chipY + DsChip.HEIGHT;
			}
			float cx = left;
			for (DsChip chip : chips) {
				float cw = chip.prefWidth();
				boolean fits = cx + cw <= right;
				chip.setVisible(fits);
				chip.setBounds(cx, chipY, fits ? cw : 0, fits ? DsChip.HEIGHT : 0);
				cx += fits ? cw + Ds.S8 : 0;
			}
			countX = chips.isEmpty() || ownRow ? left : cx + Ds.S8;
			countY = top + Ds.H_MD / 2;
			countLimit = controlsLeft - Ds.S16 - countX;
			float bodyTop = rowBottom + Ds.S16;
			// The footer: the hint (left) and, past 200 pictures, the pager (right). A short window drops the hint.
			boolean list = listShown();
			boolean pager = list && pages() > 1;
			showHint = list && !shortHeight();
			barY = y + h - m - Ds.H_SM;
			float bodyBottom = pager || showHint ? barY - Ds.S12 : y + h - m;
			float bodyH = Math.max(0, bodyBottom - bodyTop);
			int cols = columnsFor(width);
			if (cols != columns) {
				columns = cols;
				grid.invalidate();
			}
			// The scroll view places the grid; its bar sits in its own gutter right of the tiles (inside the page margin).
			float gw = width + 2 * GRID_INSET;
			// DsScroll keeps its gutter whether or not the grid overflows: the view is the column plus the gutter.
			scroll.setBounds(left - GRID_INSET, bodyTop, gw + ScrollView.GUTTER, bodyH);
			empty.setBounds(left, bodyTop, width, y + h - m - bodyTop);
			float bx = right;
			float bw = Ds.H_SM;
			next.setBounds(bx - bw, barY, bw, Ds.H_SM);
			bx -= bw + Ds.S4;
			for (int i = numbers.size() - 1; i >= 0; i--) {
				PageNumber n = numbers.get(i);
				if (!n.visible()) {
					n.setBounds(x, y, 0, 0);
					continue;
				}
				float nw = n.prefWidth();
				n.setBounds(bx - nw, barY, nw, Ds.H_SM);
				bx -= nw + Ds.S4;
			}
			prev.setBounds(bx - bw, barY, bw, Ds.H_SM);
			pagerLeft = pager ? bx - bw : right;
		}

		@Override
		protected void paint(Canvas c) {
			if (countLimit > Ds.S24) {
				DsPaint.text(c, count, countX, countY, countLimit, DsTheme.TEXT_2);
			}
			float kw = Math.max(DsKeyCap.HEIGHT, DsPaint.width(c, hintKey) + Ds.S8);
			float hintW = DsPaint.width(c, hintPress) + Ds.S4 + kw + Ds.S4 + DsPaint.width(c, hintEnd);
			// Only whole, and only where it ends a gap clear of the pager (854x480 with pages: the pager wins, the hint goes).
			if (showHint && grid.revealed && contentLeft + hintW + Ds.S16 <= pagerLeft) {
				// "Press [F2] in game to take a screenshot", with the player's own key.
				float cy = barY + Ds.H_SM / 2;
				float hx = contentLeft;
				DsPaint.text(c, hintPress, hx, cy, 0, DsTheme.TEXT_2);
				hx += DsPaint.width(c, hintPress) + Ds.S4;
				DsKeyCap.paintCap(c, hintKey, hx, cy - DsKeyCap.HEIGHT / 2, kw, DsChipFace.NEUTRAL.ink(0));
				hx += kw + Ds.S4;
				DsPaint.text(c, hintEnd, hx, cy, 0, DsTheme.TEXT_2);
			}
		}
	}

	/** The page's day headings and tiles. Sorted by name: no headings. */
	private final class Grid extends Node {
		private final List<Tile> tiles = new ArrayList<>();
		private final List<DayHeading> headings = new ArrayList<>();
		/** Whether the first screenful's thumbnails are ready (the grid shows only then, or after {@link #REVEAL_WAIT_MILLIS}). */
		boolean revealed;
		private long waitingSince;

		void rebuild(boolean fresh) {
			int from = page * perPage;
			int to = Math.min(shots.size(), from + perPage);
			// Free the thumbnails of pictures on other pages.
			for (int i = 0; i < shots.size(); i++) {
				Shot s = shots.get(i);
				if ((i < from || i >= to) && (viewer == null || viewer.shot() != s) && (s.thumb != null || s.thumbAsked)) {
					s.freeThumb();
				}
			}
			clearChildren();
			tiles.clear();
			headings.clear();
			if (fresh) {
				revealed = false;
				waitingSince = Clock.millis();
			}
			LocalDate today = LocalDate.now();
			LocalDate last = null;
			for (int i = from; i < to && listState == State.READY; i++) {
				Shot s = shots.get(i);
				if (sort != NAME && !s.day.equals(last)) {
					last = s.day;
					headings.add(add(new DayHeading(dayLabel(s.day, today), perDay.getOrDefault(s.day, 0), tiles.size())));
				}
				tiles.add(add(new Tile(s)));
			}
			invalidate();
		}

		@Nullable Tile tileFor(Shot shot) {
			for (Tile t : tiles) {
				if (t.shot == shot) {
					return t;
				}
			}
			return null;
		}

		/**
		 * Asks for the thumbnails of the tiles in view and up to two screens below it (one above), at the tiles' size on screen;
		 * frees those far out of view. Shows the grid once every tile in view has its picture (or the wait is over).
		 */
		void stream() {
			Node view = parent();
			KitScreen s = screen();
			if (view == null || s == null || tiles.isEmpty() || listState != State.READY) {
				return;
			}
			float vh = Math.max(1, view.height());
			float viewTop = view.y();
			float viewBottom = view.bottom();
			int want = thumbWidthFor((tiles.get(0).width()) * s.unitScale());
			boolean inViewReady = true;
			boolean laidOut = false;
			for (Tile t : tiles) {
				Shot shot = t.shot;
				if (t.width() <= 0) {
					continue;
				}
				laidOut = true;
				float top = t.y();
				float bottom = t.bottom();
				boolean inView = bottom > viewTop && top < viewBottom;
				boolean near = bottom > viewTop - vh && top < viewBottom + 2 * vh;
				boolean far = bottom < viewTop - 4 * vh || top > viewBottom + 5 * vh;
				if (near) {
					if (shot.thumbW > 0 && shot.thumbW < want && !shot.thumbAsked) {
						// The window grew: decode it sharper (the one shown stays until the new one is ready).
						askThumb(shot, want);
					} else if (shot.thumb == null && shot.thumbState != State.FAILED) {
						askThumb(shot, want);
					}
				} else if (far && (shot.thumb != null || shot.thumbAsked) && (viewer == null || viewer.shot() != shot)) {
					shot.freeThumb();
				}
				if (inView && shot.thumb == null && shot.thumbState == State.LOADING) {
					inViewReady = false;
				}
				if (shot.thumb != null && shot.thumbW >= want) {
					shot.thumbAsked = false;
				}
			}
			if (!revealed && laidOut && (inViewReady || Clock.millis() - waitingSince > REVEAL_WAIT_MILLIS)) {
				revealed = true;
				if (gallery != null) {
					gallery.syncCount();
				}
			}
		}

		private float tileW(float width) {
			return (width - GAP * (columns - 1)) / columns;
		}

		/** Lays the page out from {@code top} (or only measures it when {@code apply} is false); its height. */
		private float place(float left, float top, float width, boolean apply) {
			float tw = tileW(width);
			float th = tw * 9 / 16 + CAPTION_H;
			float cy = top;
			int col = 0;
			int hi = 0;
			for (int i = 0; i < tiles.size(); i++) {
				if (hi < headings.size() && headings.get(hi).before == i) {
					if (col != 0) {
						cy += th + GAP;
						col = 0;
					}
					if (hi > 0) {
						cy += Ds.S8;
					}
					if (apply) {
						headings.get(hi).setBounds(left, cy, width, DayHeading.H);
					}
					hi++;
					cy += DayHeading.H;
				}
				if (apply) {
					tiles.get(i).setBounds(left + col * (tw + GAP), cy, tw, th);
				}
				col++;
				if (col == columns) {
					cy += th + GAP;
					col = 0;
				}
			}
			if (col != 0) {
				cy += th + GAP;
			}
			return Math.max(0, cy - top - GAP);
		}

		@Override
		public float prefHeight(float width) {
			return place(0, 0, width - 2 * GRID_INSET, false) + 2 * GRID_INSET;
		}

		@Override
		protected void layout() {
			place(x + GRID_INSET, y + GRID_INSET, w - 2 * GRID_INSET, true);
		}
	}

	/** "Today  4". */
	private final class DayHeading extends Node {
		static final float H = 24;
		final int before;
		private final TextLine label;
		private final TextLine count;

		DayHeading(String label, int count, int before) {
			this.label = DsType.line(DsType.STRONG, label);
			this.count = DsType.line(DsType.BODY, Integer.toString(count));
			this.before = before;
		}

		@Override
		protected void paint(Canvas c) {
			if (gallery == null || !gallery.grid.revealed) {
				return;
			}
			float cy = y + H / 2 - 2;
			DsPaint.text(c, label, x, cy, w, DsTheme.TEXT);
			DsPaint.text(c, count, x + DsPaint.width(c, label) + Ds.S8, cy, 0, DsTheme.TEXT_2);
		}
	}

	/** A screenshot's tile: the picture, with its time on the line under it; opens the viewer. */
	private final class Tile extends Pressable {
		final Shot shot;
		private final TextLine failedLine = DsType.line(DsType.CAPTION, "Can't show this picture");

		Tile(Shot shot) {
			super(null);
			this.shot = shot;
			name(shot.name);
		}

		@Override
		public void activate() {
			openViewer(shot);
		}

		@Override
		public String narration() {
			return ScreenshotSources.whenText(shot.taken);
		}

		@Override
		protected void paint(Canvas c) {
			if (gallery == null || !gallery.grid.revealed) {
				return;
			}
			float r = Ds.rCard();
			float ph0 = h - CAPTION_H;
			if (shot.thumb == null) {
				// Still decoding (scrolled faster than the pictures) or unreadable: a flat block, never a pulse.
				DsPaint.surface(c, x, y, w, ph0, r, DsTheme.SURFACE_2, DsTheme.LINE);
				if (shot.thumbState == State.FAILED) {
					DsPaint.textCentered(c, failedLine, x + w / 2, y + ph0 / 2, w - Ds.S16, DsTheme.TEXT_2);
				}
			} else {
				int px = px0(c);
				int py = py0(c);
				int pw = pxW(c);
				int ph = c.px(y + ph0) - py;
				c.texture(shot.thumb, px, py, pw, ph, shot.thumbW, shot.thumbH, 0xFFFFFFFF);
				c.roundCorners(px, py, pw, ph, c.px(r), DsTheme.BG);
				DsPaint.surface(c, x, y, w, ph0, r, 0, DsTheme.alpha(DsTheme.TEXT, 0.10F + 0.45F * hover));
			}
			DsPaint.focusRing(c, x, y, w, ph0, r, focus);
			// The time (its day is the heading above); sorted by name there are no headings, so the date too.
			TextLine when = sort == NAME ? shot.whenLine : shot.timeLine;
			DsPaint.text(c, when, x + 1, y + ph0 + CAPTION_H / 2 + 1, w - 2, DsTheme.TEXT_2);
		}
	}

	/** A page number in the pager (the current one selected). */
	private final class PageNumber extends Pressable {
		private int number;
		private final TextLine line = DsType.line(DsType.LABEL, "");

		PageNumber() {
			super(null);
		}

		void set(int value) {
			number = value;
			line.set(value < 0 ? "…" : Integer.toString(value + 1));
			name(value < 0 ? "More pages" : "Page " + (value + 1));
			setEnabled(value >= 0);
		}

		@Override
		public void activate() {
			if (number >= 0) {
				turnPage(number);
			}
		}

		@Override
		public float prefWidth() {
			return number + 1 >= 100 ? 22 : Ds.H_SM;
		}

		@Override
		public String narration() {
			return number < 0 ? "More pages" : "Page " + (number + 1);
		}

		@Override
		protected void paint(Canvas c) {
			boolean current = number == page;
			if (current) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.SELECTED, DsTheme.LINE_STRONG);
			} else if (hover > 0.01F && number >= 0) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, hover), 0);
			}
			DsPaint.textCentered(c, line, x + w / 2, y + h / 2, w, current ? DsTheme.TEXT : DsTheme.TEXT_2);
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}
	}

	/** Up to 7 page buttons: the first, the last and the ones round the current page, -1 for a gap. */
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

	static String plural(int n, String word) {
		return String.format(Locale.ROOT, "%,d %s%s", n, word, n == 1 ? "" : "s");
	}

	/**
	 * Nothing to show: one line on the flat page, "Press [F2] in game to take your first screenshot" with the player's own key,
	 * and Open folder (no icon, no well). When the folder couldn't be read: that, with Try again.
	 */
	private final class Empty extends Node {
		private final TextLine press = DsType.line(DsType.BODY, "Press");
		private final TextLine key = DsType.line(DsType.LABEL, "F2");
		private final TextLine rest = DsType.line(DsType.BODY, "in game to take your first screenshot");
		private final TextLine failed = DsType.line(DsType.BODY, "Couldn't read the screenshots folder");
		private final DsButton open;
		private final DsButton retry;
		private float top;
		/** Narrow: "Press [F2]" on one line, the rest under it (wrapped, never cut). */
		private boolean twoLines;

		Empty() {
			open = add(new DsButton("Open folder", DsButton.Kind.SECONDARY, () -> MenuHost.openFolder("screenshots")));
			retry = add(new DsButton("Try again", DsButton.Kind.PRIMARY, ScreenshotsScreen.this::reload));
		}

		void sync() {
			key.set(MenuHost.screenshotKeyName());
			retry.setVisible(listState == State.FAILED);
			invalidate();
		}

		@Override
		protected void layout() {
			Canvas m = measure();
			float lineH = Math.max(DsKeyCap.HEIGHT, DsType.lineHeight(DsType.BODY));
			float kw = Math.max(DsKeyCap.HEIGHT, DsPaint.width(m, key) + Ds.S8);
			twoLines = listState != State.FAILED && DsPaint.width(m, press) + kw + DsPaint.width(m, rest) + Ds.S4 * 2 > w - Ds.S32;
			float content = (twoLines ? lineH * 2 + Ds.S4 : lineH) + Ds.S16 + Ds.H_MD;
			top = y + Math.max(Ds.S16, (h - content) / 2 - Ds.S24);
			float by = top + content - Ds.H_MD;
			float ow = open.prefWidth();
			float rw = retry.visible() ? retry.prefWidth() : 0;
			float total = ow + (rw > 0 ? rw + Ds.S8 : 0);
			float bx = x + (w - total) / 2;
			if (rw > 0) {
				retry.setBounds(bx, by, rw, Ds.H_MD);
				bx += rw + Ds.S8;
			}
			open.setBounds(bx, by, ow, Ds.H_MD);
		}

		@Override
		protected void paint(Canvas c) {
			float cx = x + w / 2;
			float ly = top + Math.max(DsKeyCap.HEIGHT, DsType.lineHeight(DsType.BODY)) / 2;
			if (listState == State.FAILED) {
				DsPaint.textCentered(c, failed, cx, ly, w - Ds.S32, DsTheme.TEXT);
				return;
			}
			float pw = DsPaint.width(c, press);
			float kw = Math.max(DsKeyCap.HEIGHT, DsPaint.width(c, key) + Ds.S8);
			float rw = DsPaint.width(c, rest);
			if (twoLines) {
				float lx = cx - (pw + kw + Ds.S4) / 2;
				DsPaint.text(c, press, lx, ly, 0, DsTheme.TEXT);
				DsKeyCap.paintCap(c, key, lx + pw + Ds.S4, ly - DsKeyCap.HEIGHT / 2, kw, DsChipFace.NEUTRAL.ink(0));
				float lineH = Math.max(DsKeyCap.HEIGHT, DsType.lineHeight(DsType.BODY));
				DsPaint.textCentered(c, rest, cx, ly + lineH + Ds.S4, 0, DsTheme.TEXT);
				return;
			}
			float lx = cx - (pw + kw + rw + Ds.S4 * 2) / 2;
			DsPaint.text(c, press, lx, ly, 0, DsTheme.TEXT);
			lx += pw + Ds.S4;
			DsKeyCap.paintCap(c, key, lx, ly - DsKeyCap.HEIGHT / 2, kw, DsChipFace.NEUTRAL.ink(0));
			lx += kw + Ds.S4;
			DsPaint.text(c, rest, lx, ly, 0, DsTheme.TEXT);
		}
	}

	// ---------- undo ----------

	/**
	 * "Screenshot deleted · Undo": the toast's look in the toast's place (bottom centre, the viewer's reserved band), with Undo
	 * in the accent at weight 600 (the kit's toast action is a grey ghost button). Gone after {@link #UNDO_MILLIS}, paused while
	 * the pointer is on it.
	 */
	private final class UndoBar extends Node {
		static final float H = 36;
		private final TextLine text = DsType.line(DsType.LABEL, "Screenshot deleted");
		private final UndoButton undo;
		private final DsMotion.Tween appear = new DsMotion.Tween(0);
		private @Nullable Runnable run;
		private long until;
		private float opacityBefore = 1;

		UndoBar() {
			undo = add(new UndoButton(this));
			setVisible(false);
		}

		void offer(Runnable action) {
			run = action;
			until = Clock.millis() + UNDO_MILLIS;
			setVisible(true);
			appear.entryCurve().to(1, DsMotion.SLOW);
			KitScreen s = screen();
			if (s != null) {
				float uw = Math.min(prefWidth(), s.uiWidth() - 2 * Ds.S24);
				setBounds((s.uiWidth() - uw) / 2, s.uiHeight() - Ds.S24 - H, uw, H);
			}
		}

		boolean available() {
			return run != null && Clock.millis() < until;
		}

		void runUndo() {
			Runnable r = run;
			dismiss();
			if (r != null) {
				r.run();
			}
		}

		void dismiss() {
			run = null;
			appear.exitCurve().to(0, DsMotion.LEAVE);
		}

		void tick() {
			if (run != null) {
				boolean pointerOn = screen() != null && containsPoint(screen().mouseX(), screen().mouseY());
				if (pointerOn) {
					until = Math.max(until, Clock.millis() + 1500);
				} else if (Clock.millis() >= until) {
					dismiss();
				}
			} else if (visible() && appear.done() && appear.value() <= 0.001F) {
				setVisible(false);
			}
		}

		@Override
		public boolean interactive() {
			return visible();
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			return true;
		}

		@Override
		public float prefWidth() {
			Canvas c = measure();
			return (float) Math.ceil(Ds.S16 + c.width(text) / c.unitScale() + Ds.S16 + undo.prefWidth() + Ds.S8);
		}

		@Override
		protected void layout() {
			float uw = undo.prefWidth();
			undo.setBounds(x + w - Ds.S8 - uw, y + (h - Ds.H_SM) / 2, uw, Ds.H_SM);
		}

		@Override
		protected void paint(Canvas c) {
			float t = appear.value();
			opacityBefore = c.opacity();
			c.setOpacity(opacityBefore * t);
			c.pushOffset(0, c.px(DsMotion.rise(t)));
			float r = Ds.rCard();
			DsPaint.elevation(c, x, y, w, h, r, 2);
			DsPaint.surface(c, x, y, w, h, r, DsTheme.SURFACE_3, DsTheme.LINE_STRONG);
			DsPaint.text(c, text, x + Ds.S16, y + h / 2, undo.x() - Ds.S8 - x - Ds.S16, DsTheme.TEXT);
		}

		@Override
		protected void paintOver(Canvas c) {
			c.popOffset();
			c.setOpacity(opacityBefore);
		}

		@Override
		public String narration() {
			return "Screenshot deleted";
		}
	}

	/** Undo, in the accent (weight 600), with a 32 px hit area. */
	private static final class UndoButton extends Pressable {
		private final UndoBar owner;
		private final TextLine label = DsType.line(DsType.STRONG, "Undo");

		UndoButton(UndoBar owner) {
			super(null);
			this.owner = owner;
			name("Undo");
		}

		@Override
		public void activate() {
			owner.runUndo();
		}

		@Override
		public float prefWidth() {
			Canvas c = measure();
			return (float) Math.ceil(c.width(label) / c.unitScale() + 2 * Ds.S12);
		}

		@Override
		protected void paint(Canvas c) {
			if (hover > 0.01F) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, hover), 0);
			}
			DsPaint.textCentered(c, label, x + w / 2, y + h / 2, w, DsTheme.ACCENT_TEXT);
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}
	}

	/**
	 * An icon button whose tooltip keeps {@link #TIP_EDGE} from the screen's edges (the kit centres it under the button and
	 * only keeps it on screen): the anchor it reports is moved inward by as much as the tooltip would overhang.
	 */
	private static class SafeTipButton extends DsIconButton {
		private final TextLine tip;
		private final TextLine reason = DsType.line(DsType.LABEL, "");

		SafeTipButton(DsIcon icon, String tooltip, Runnable action) {
			super(icon, tooltip, action);
			tip = DsType.line(DsType.LABEL, tooltip);
		}

		@Override
		public void setDisabled(String why) {
			reason.set(why == null ? "" : why);
			super.setDisabled(why);
		}

		@Override
		protected void tooltipAnchor(float[] out) {
			super.tooltipAnchor(out);
			KitScreen s = screen();
			if (s == null) {
				return;
			}
			Canvas c = measure();
			float textW = Math.max(c.width(tip), enabled() ? 0 : c.width(reason)) / c.unitScale();
			float tw = textW * 1.15F + 2 * Ds.S12;
			float cx = out[0] + out[2] / 2;
			float lo = TIP_EDGE + tw / 2;
			float hi = s.uiWidth() - TIP_EDGE - tw / 2;
			float want = hi < lo ? s.uiWidth() / 2 : Math.max(lo, Math.min(hi, cx));
			out[0] += want - cx;
		}
	}

	// ---------- the viewer ----------

	/** One screenshot large: its date, size and actions on top, previous / next at the sides, "3 of 19" in the bottom band. */
	private final class Viewer extends Node {
		private final DsIconButton back;
		private final DsButton copy;
		private final DsButton open;
		private final DsButton show;
		private final DsButton delete;
		/** Another folder's screenshot: save a copy into this profile instead of Delete (read-only there). */
		private final DsButton toFlint;
		private final DsIconButton prev;
		private final DsIconButton next;
		private final TextLine title = DsType.line(DsType.STRONG, "");
		private final TextLine meta = DsType.line(DsType.CAPTION, "");
		private final TextLine position = DsType.line(DsType.CAPTION, "");
		private final TextLine failedLine = DsType.line(DsType.BODY, "Couldn't open this picture");
		private @Nullable Shot shot;
		private @Nullable Texture picture;
		private int pictureW;
		private int pictureH;
		private int token;
		private boolean failed;

		Viewer() {
			back = add(new SafeTipButton(DsIcon.ARROW_LEFT, "Back to screenshots", ScreenshotsScreen.this::closeViewer).kind(DsButton.Kind.GHOST));
			copy = add(new DsButton("Copy image", DsButton.Kind.SECONDARY, () -> ScreenshotsScreen.this.copy(shot)));
			open = add(new DsButton("Open", DsButton.Kind.SECONDARY, () -> {
				if (shot != null) {
					MenuHost.openPath(shot.path);
				}
			}));
			show = add(new DsButton("Show in folder", DsButton.Kind.SECONDARY, () -> {
				Shot s = shot;
				if (s == null || !s.readOnly) {
					MenuHost.openFolder("screenshots");
				} else if (s.path.getParent() != null) {
					MenuHost.openPath(s.path.getParent());
				}
			}));
			delete = add(new DsButton("Delete", DsButton.Kind.DANGER, ScreenshotsScreen.this::deleteShown));
			toFlint = add(new DsButton("Save to Flint", DsButton.Kind.SECONDARY, () -> saveToFlint(shot)));
			prev = add(new SafeTipButton(DsIcon.CHEVRON_LEFT, "Previous screenshot", () -> step(-1)).kind(DsButton.Kind.SECONDARY));
			next = add(new SafeTipButton(DsIcon.CHEVRON_RIGHT, "Next screenshot", () -> step(1)).kind(DsButton.Kind.SECONDARY));
			// Named for screen readers and the QA tours.
			copy.name("Copy image");
			open.name("Open");
			show.name("Show in folder");
			delete.name("Delete");
			toFlint.name("Save to Flint");
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			return true;
		}

		@Nullable Shot shot() {
			return shot;
		}

		void forget() {
			shot = null;
		}

		Node firstFocus() {
			return next.canFocus() && next.enabled() ? next : back;
		}

		void step(int by) {
			if (shot == null || shots.isEmpty()) {
				return;
			}
			int at = shots.indexOf(shot);
			int to = Math.max(0, Math.min(shots.size() - 1, at + by));
			if (to != at && at >= 0) {
				show(shots.get(to));
			}
		}

		void show(Shot next) {
			if (next == shot && !failed) {
				return;
			}
			freePicture();
			shot = next;
			failed = false;
			title.set(ScreenshotSources.whenText(next.taken));
			syncMeta();
			// Delete or Save to Flint, by where the picture is from.
			layout();
			int mine = token;
			Shot s = next;
			int maxW = Math.max(VIEW_MAX_W, hostWindowWidth());
			int maxH = Math.max(VIEW_MAX_H, hostWindowHeight());
			WORKER.execute(() -> {
				Pixels ready = null;
				int fw = 0;
				int fh = 0;
				try {
					com.flintclient.client.render.ScaledPicture read = com.flintclient.client.render.ScaledPicture.read(s.path, PICTURE_MAX_SIDE);
					if (read != null) {
						fw = read.sourceWidth();
						fh = read.sourceHeight();
						ready = fit(read.pixels(), maxW, maxH);
					}
				} catch (IOException | RuntimeException | OutOfMemoryError e) {
					ready = null;
				}
				Pixels px = ready;
				int w0 = fw;
				int h0 = fh;
				done.add(() -> {
					if (mine != token || shot != s) {
						return;
					}
					if (px == null) {
						failed = true;
						return;
					}
					s.width = w0;
					s.height = h0;
					pictureW = px.width();
					pictureH = px.height();
					picture = Texture.upload("screenshots/v" + (uploads++), pictureW, pictureH, px.argb(), true);
					syncMeta();
				});
			});
			invalidate();
		}

		void syncMeta() {
			Shot s = shot;
			if (s == null) {
				return;
			}
			meta.set(metaText(s.width, s.height, s.bytes) + (s.readOnly ? " · From another folder" : ""));
			int at = shots.indexOf(s);
			position.set(at >= 0 ? (at + 1) + " of " + shots.size() : "");
			if (at > 0) {
				prev.setEnabled(true);
			} else {
				prev.setDisabled("This is the first screenshot");
			}
			if (at >= 0 && at < shots.size() - 1) {
				next.setEnabled(true);
			} else {
				next.setDisabled("This is the last screenshot");
			}
		}

		void freePicture() {
			if (picture != null) {
				picture.release();
				picture = null;
			}
			token++;
		}

		@Override
		protected void layout() {
			float m = Ds.PAGE_MARGIN;
			float top = y + m;
			back.setBounds(x + m, top, Ds.H_MD, Ds.H_MD);
			float bx = x + w - m;
			boolean other = shot != null && shot.readOnly;
			delete.setVisible(!other);
			toFlint.setVisible(other);
			DsButton[] row = {other ? toFlint : delete, show, open, copy};
			(other ? delete : toFlint).setBounds(x, y, 0, 0);
			for (DsButton b : row) {
				float bw = b.prefWidth();
				b.setBounds(bx - bw, top, bw, Ds.H_MD);
				bx -= bw + Ds.S8;
			}
			float side = Ds.H_LG;
			float areaTop = top + Ds.H_MD + Ds.S16;
			float cy = areaTop + (y + h - VIEW_FOOTER - areaTop) / 2 - side / 2;
			prev.setBounds(x + m, cy, side, side);
			next.setBounds(x + w - m - side, cy, side, side);
		}

		@Override
		protected void paint(Canvas c) {
			c.fill(px0(c), py0(c), px0(c) + pxW(c), py0(c) + pxH(c), DsTheme.BG);
			float m = Ds.PAGE_MARGIN;
			float tx = x + m + Ds.H_MD + Ds.S8;
			float limit = copy.x() - Ds.S16 - tx;
			DsPaint.text(c, title, tx, y + m + 7, limit, DsTheme.TEXT);
			DsPaint.text(c, meta, tx, y + m + 20, limit, DsTheme.TEXT_2);
			// The picture: as large as fits between the side buttons, the top row and the bottom band (kept for Undo and toasts).
			float areaX = x + m + Ds.H_LG + Ds.S16;
			float areaW = w - 2 * (m + Ds.H_LG + Ds.S16);
			float areaY = y + m + Ds.H_MD + Ds.S16;
			float areaH = y + h - VIEW_FOOTER - areaY;
			Shot s = shot;
			int iw = picture != null ? pictureW : s != null && s.width > 0 ? s.width : 16;
			int ih = picture != null ? pictureH : s != null && s.height > 0 ? s.height : 9;
			float k = Math.min(areaW / iw, areaH / ih);
			float dw = iw * k;
			float dh = ih * k;
			float dx = areaX + (areaW - dw) / 2;
			float dy = areaY + (areaH - dh) / 2;
			if (picture != null) {
				int px = c.px(dx);
				int py = c.px(dy);
				int pw = c.px(dx + dw) - px;
				int ph = c.px(dy + dh) - py;
				c.texture(picture, px, py, pw, ph, pictureW, pictureH, 0xFFFFFFFF);
				c.roundCorners(px, py, pw, ph, c.px(Ds.rCard()), DsTheme.BG);
			} else if (failed) {
				DsPaint.surface(c, dx, dy, dw, dh, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE);
				DsPaint.textCentered(c, failedLine, dx + dw / 2, dy + dh / 2, dw, DsTheme.TEXT_2);
			} else {
				DsPaint.surface(c, dx, dy, dw, dh, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE);
			}
			// "3 of 19" in the bottom band, unless Undo or a toast is there.
			boolean busy = undoBar != null && undoBar.visible() || toasts().count() > 0;
			if (!busy) {
				DsPaint.textCentered(c, position, x + w / 2, y + h - Ds.S24 - UndoBar.H / 2, w, DsTheme.TEXT_2);
			}
		}
	}
}
