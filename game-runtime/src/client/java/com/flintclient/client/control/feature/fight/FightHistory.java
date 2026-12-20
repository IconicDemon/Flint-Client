package com.flintclient.client.control.feature.fight;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.Features;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Fight Progress: every reviewed fight kept as one line of numbers (when, won or not, hits both ways, combos, sprint resets, hit
 * rhythm, click pace, what it said to work on; never a name, a server or a place), so the trend shows across days and sessions:
 * your last {@value #WINDOW} fights next to the {@value #WINDOW} before them. The newest {@value #KEEP} are kept, in
 * {@code <flint dir>/fight-progress.tsv}; reading and writing it happen on one quiet thread of its own, never the game's.
 * {@link #record} and {@link #summary} are for the render thread.
 */
public final class FightHistory {
	/** How many fights a comparison window holds. */
	public static final int WINDOW = 10;
	/** How many fights the chart shows. */
	public static final int BARS = 20;
	/** How many fights are kept, and how long the file may grow before it is cut back to that. */
	static final int KEEP = 300;
	static final int REWRITE_AT = 400;
	static final String FILE = "fight-progress.tsv";
	private static final String HEADER = "# Flint fight progress 1: at, flags (1 player, 2 won), landed, taken, best, their best, follow-ups, "
		+ "resets, rhythm ms, cps x10, spread %, focus";

	public static final FightHistory SHARED = new FightHistory(FightHistory::defaultFile, null);

	private final Supplier<@Nullable Path> file;
	private final @Nullable Executor givenIo;
	private @Nullable Executor io;
	/** Oldest first; guarded by {@code this}. */
	private final ArrayList<Entry> entries = new ArrayList<>();
	private boolean loadQueued;
	private volatile boolean loaded;
	private volatile int revision;
	private @Nullable Summary summary;
	private int summaryRevision = -1;
	/** Lines in the file as the IO thread last left it (-1: not read yet). IO thread only. */
	private int fileLines = -1;

	/** {@code io} runs the file work in order (null: a daemon thread of its own, started on first use). */
	FightHistory(Supplier<@Nullable Path> file, @Nullable Executor io) {
		this.file = file;
		this.givenIo = io;
	}

	private static @Nullable Path defaultFile() {
		Path dir = Features.flintDir();
		return dir == null ? null : dir.resolve(FILE);
	}

	private synchronized Executor io() {
		Executor e = io;
		if (e == null) {
			if (givenIo != null) {
				e = givenIo;
			} else {
				ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
					Thread t = new Thread(r, "Flint fight progress");
					t.setDaemon(true);
					t.setPriority(Thread.MIN_PRIORITY);
					return t;
				});
				pool.allowCoreThreadTimeOut(true);
				e = pool;
			}
			io = e;
		}
		return e;
	}

	/** Starts reading the kept fights (once); {@link #loaded} says when it is done. */
	public void load() {
		boolean queue;
		synchronized (this) {
			queue = !loadQueued;
			loadQueued = true;
		}
		if (queue) {
			io().execute(this::read);
		}
	}

	public boolean loaded() {
		return loaded;
	}

	/** Goes up by one with every change: a fight kept, the file read, a clear. */
	public int revision() {
		return revision;
	}

	public synchronized int size() {
		return entries.size();
	}

	/** Keeps {@code report}, a fight that just ended, finished at {@code wallMs} (the wall clock, for its date). */
	public void record(FightReport report, long wallMs) {
		load();
		Entry e = Entry.of(report, wallMs);
		synchronized (this) {
			entries.add(e);
			trim();
			revision++;
		}
		io().execute(() -> append(e));
	}

	/** Forgets every fight, here and on disk. */
	public void clear() {
		load();
		synchronized (this) {
			entries.clear();
			revision++;
		}
		io().execute(this::delete);
	}

	private void trim() {
		int over = entries.size() - KEEP;
		if (over > 0) {
			entries.subList(0, over).clear();
		}
	}

	/** The trend as of now, worked out again only after a change. */
	public synchronized Summary summary() {
		Summary s = summary;
		if (s == null || summaryRevision != revision) {
			s = new Summary(entries);
			summary = s;
			summaryRevision = revision;
		}
		return s;
	}

	// ---------- the file (IO thread) ----------

	private void read() {
		List<Entry> found = new ArrayList<>();
		int lines = 0;
		Path path = file.get();
		try {
			if (path != null && Files.isRegularFile(path)) {
				for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
					if (line.isEmpty() || line.charAt(0) == '#') {
						continue;
					}
					lines++;
					Entry e = Entry.parse(line);
					if (e != null) {
						found.add(e);
					}
				}
			}
		} catch (IOException | RuntimeException ex) {
			FlintLog.LOGGER.warn("Flint: couldn't read Fight Progress's fights", ex);
		}
		fileLines = lines;
		synchronized (this) {
			// Fights kept while the file was being read come after the ones in it.
			entries.addAll(0, found);
			trim();
			loaded = true;
			revision++;
		}
	}

	private void append(Entry e) {
		Path path = file.get();
		if (path == null) {
			return;
		}
		try {
			if (fileLines + 1 > REWRITE_AT || fileLines < 0) {
				rewrite(path, e);
				return;
			}
			Files.createDirectories(path.getParent());
			boolean fresh = !Files.exists(path);
			String text = (fresh ? HEADER + "\n" : "") + e.line() + "\n";
			Files.write(path, text.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			fileLines = fresh ? 1 : fileLines + 1;
		} catch (IOException | RuntimeException ex) {
			FlintLog.LOGGER.warn("Flint: couldn't keep a fight for Fight Progress", ex);
		}
	}

	/**
	 * Writes the kept fights afresh (the newest {@value #KEEP}, up to {@code upTo}: the ones after it have their own appends still
	 * to come), through a temporary file so a crash never leaves half a file. Nothing when {@code upTo} was cleared meanwhile.
	 */
	private void rewrite(Path path, Entry upTo) throws IOException {
		List<Entry> now;
		synchronized (this) {
			int end = -1;
			for (int i = entries.size() - 1; i >= 0; i--) {
				if (entries.get(i) == upTo) {
					end = i;
					break;
				}
			}
			if (end < 0) {
				return;
			}
			now = new ArrayList<>(entries.subList(0, end + 1));
		}
		StringBuilder text = new StringBuilder(64 * (now.size() + 1)).append(HEADER).append('\n');
		for (Entry e : now) {
			text.append(e.line()).append('\n');
		}
		Files.createDirectories(path.getParent());
		Path temp = path.resolveSibling(FILE + ".tmp");
		Files.write(temp, text.toString().getBytes(StandardCharsets.UTF_8));
		try {
			Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException ex) {
			Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
		}
		fileLines = now.size();
	}

	private void delete() {
		Path path = file.get();
		fileLines = 0;
		if (path == null) {
			return;
		}
		try {
			Files.deleteIfExists(path);
		} catch (IOException | RuntimeException ex) {
			FlintLog.LOGGER.warn("Flint: couldn't clear Fight Progress's fights", ex);
		}
	}

	/** One kept fight: only numbers. */
	public static final class Entry {
		public final long at;
		public final boolean player;
		public final boolean won;
		public final int landed;
		public final int taken;
		public final int best;
		public final int theirBest;
		public final int followUps;
		public final int resets;
		public final int rhythmMs;
		/** Clicks per second (one decimal), and their spread (whole percent), or -1. */
		public final float cps;
		public final int spreadPct;
		public final int focus;

		Entry(long at, boolean player, boolean won, int landed, int taken, int best, int theirBest, int followUps, int resets, int rhythmMs,
			float cps, int spreadPct, int focus) {
			this.at = at;
			this.player = player;
			this.won = won;
			this.landed = landed;
			this.taken = taken;
			this.best = best;
			this.theirBest = theirBest;
			this.followUps = followUps;
			this.resets = resets;
			this.rhythmMs = rhythmMs;
			this.cps = cps;
			this.spreadPct = spreadPct;
			this.focus = focus;
		}

		static Entry of(FightReport r, long at) {
			float cps = r.cps > 0 ? Math.round(r.cps * 10) / 10F : -1;
			int spread = r.cpsSpread >= 0 ? Math.round(r.cpsSpread * 100) : -1;
			return new Entry(at, r.opponentPlayer, r.won, r.landed, r.taken, r.bestCombo, r.theirBestCombo, r.followUps, r.sprintResets,
				r.rhythmMs, cps, spread, r.focus());
		}

		/** This fight's sprint resets as a share of its follow-up hits (0..1), or -1 with under 3 follow-ups to judge by. */
		public float resetShare() {
			return followUps >= 3 ? resets / (float) followUps : -1;
		}

		String line() {
			int flags = (player ? 1 : 0) | (won ? 2 : 0);
			return at + "\t" + flags + "\t" + landed + "\t" + taken + "\t" + best + "\t" + theirBest + "\t" + followUps + "\t" + resets + "\t"
				+ rhythmMs + "\t" + (cps < 0 ? -1 : Math.round(cps * 10)) + "\t" + spreadPct + "\t" + focus;
		}

		/** A line as {@link #line} writes it, or null when it isn't one (a damaged or a future line is skipped, never fatal). */
		static @Nullable Entry parse(String line) {
			String[] f = line.split("\t", -1);
			if (f.length < 12) {
				return null;
			}
			try {
				int flags = Integer.parseInt(f[1].trim());
				int landed = Integer.parseInt(f[2].trim());
				int taken = Integer.parseInt(f[3].trim());
				int followUps = Integer.parseInt(f[6].trim());
				int resets = Integer.parseInt(f[7].trim());
				int cps10 = Integer.parseInt(f[9].trim());
				int focus = Integer.parseInt(f[11].trim());
				if (landed < 0 || taken < 0 || followUps < 0 || resets < 0 || resets > followUps || focus < 0 || focus > FightReport.FOCUS_OPENING) {
					return null;
				}
				return new Entry(Long.parseLong(f[0].trim()), (flags & 1) != 0, (flags & 2) != 0, landed, taken, Integer.parseInt(f[4].trim()),
					Integer.parseInt(f[5].trim()), followUps, resets, Integer.parseInt(f[8].trim()), cps10 < 0 ? -1 : cps10 / 10F,
					Integer.parseInt(f[10].trim()), focus);
			} catch (NumberFormatException ex) {
				return null;
			}
		}

		@Override
		public String toString() {
			return String.format(Locale.ROOT, "Entry[%s]", line().replace('\t', ' '));
		}
	}

	/**
	 * The trend: your last {@value #WINDOW} fights ("recent") and the {@value #WINDOW} before them ("before"), each number -1 when
	 * the fights don't say (no follow-up hits, say), and the last {@value #BARS} fights' sprint resets for the chart.
	 */
	public static final class Summary {
		/** Fights kept in all, in the recent window, and in the window before it. */
		public final int total;
		public final int recent;
		public final int before;
		public final int wins;
		public final int winsBefore;
		/** Sprint resets over all follow-up hits (0..1). */
		public final float resets;
		public final float resetsBefore;
		/** The average best combo. */
		public final float combo;
		public final float comboBefore;
		/** The average time between your hits in a combo. */
		public final int rhythmMs;
		public final int rhythmMsBefore;
		/** Hits landed for each hit taken. */
		public final float trade;
		public final float tradeBefore;
		/** How even your clicks were: the average spread of the gaps, in percent (lower is steadier). */
		public final int spreadPct;
		public final int spreadPctBefore;
		/** What the recent fights most often said to work on, and in how many of them; or {@link FightReport#FOCUS_NONE}. */
		public final int focus;
		public final int focusFights;
		/** The chart: the last fights' sprint-reset shares (-1: too few follow-ups), oldest first, and which were won. */
		public final float[] bars;
		public final boolean[] barsWon;
		/** When the oldest and the newest kept fight ended (the wall clock), or 0. */
		public final long since;
		public final long latest;

		Summary(List<Entry> all) {
			int n = all.size();
			total = n;
			int recentFrom = Math.max(0, n - WINDOW);
			int beforeFrom = Math.max(0, recentFrom - WINDOW);
			recent = n - recentFrom;
			before = recentFrom - beforeFrom;
			Window now = new Window(all, recentFrom, n);
			Window then = new Window(all, beforeFrom, recentFrom);
			wins = now.wins;
			winsBefore = then.wins;
			resets = now.resets;
			resetsBefore = then.resets;
			combo = now.combo;
			comboBefore = then.combo;
			rhythmMs = now.rhythm;
			rhythmMsBefore = then.rhythm;
			trade = now.trade;
			tradeBefore = then.trade;
			spreadPct = now.spread;
			spreadPctBefore = then.spread;
			int[] counts = new int[FightReport.FOCUS_OPENING + 1];
			for (int i = recentFrom; i < n; i++) {
				counts[all.get(i).focus]++;
			}
			int best = FightReport.FOCUS_NONE;
			for (int f = FightReport.FOCUS_SPRINT; f <= FightReport.FOCUS_OPENING; f++) {
				// Ties go to the habit that costs more (the lower number), as in a single fight's tip.
				if (counts[f] > counts[best] || best == FightReport.FOCUS_NONE && counts[f] > 0) {
					best = f;
				}
			}
			focus = counts[best] >= 2 ? best : FightReport.FOCUS_NONE;
			focusFights = focus == FightReport.FOCUS_NONE ? 0 : counts[focus];
			int barFrom = Math.max(0, n - BARS);
			bars = new float[n - barFrom];
			barsWon = new boolean[n - barFrom];
			for (int i = barFrom; i < n; i++) {
				bars[i - barFrom] = all.get(i).resetShare();
				barsWon[i - barFrom] = all.get(i).won;
			}
			since = n > 0 ? all.get(0).at : 0;
			latest = n > 0 ? all.get(n - 1).at : 0;
		}
	}

	/** The numbers over fights {@code from} to {@code to} (exclusive). */
	private static final class Window {
		int wins;
		float resets = -1;
		float combo = -1;
		int rhythm = -1;
		float trade = -1;
		int spread = -1;

		Window(List<Entry> all, int from, int to) {
			if (to <= from) {
				return;
			}
			int followUps = 0;
			int resetHits = 0;
			int bestSum = 0;
			long rhythmSum = 0;
			int rhythmN = 0;
			int landed = 0;
			int taken = 0;
			int spreadSum = 0;
			int spreadN = 0;
			for (int i = from; i < to; i++) {
				Entry e = all.get(i);
				wins += e.won ? 1 : 0;
				followUps += e.followUps;
				resetHits += e.resets;
				bestSum += e.best;
				if (e.rhythmMs >= 0) {
					rhythmSum += e.rhythmMs;
					rhythmN++;
				}
				landed += e.landed;
				taken += e.taken;
				if (e.spreadPct >= 0) {
					spreadSum += e.spreadPct;
					spreadN++;
				}
			}
			int n = to - from;
			resets = followUps >= 3 ? resetHits / (float) followUps : -1;
			combo = bestSum / (float) n;
			rhythm = rhythmN > 0 ? (int) Math.round(rhythmSum / (double) rhythmN) : -1;
			trade = landed + taken > 0 ? landed / (float) Math.max(1, taken) : -1;
			spread = spreadN > 0 ? Math.round(spreadSum / (float) spreadN) : -1;
		}
	}
}
