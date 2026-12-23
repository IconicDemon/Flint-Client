package com.flintclient.client.backdrop;

import com.flintclient.client.FlintLog;
import com.flintclient.client.backdrop.live.EmberLake;
import com.flintclient.client.backdrop.live.LiveDrift;
import com.flintclient.client.backdrop.live.LiveLight;
import com.flintclient.client.backdrop.live.LiveMesh;
import com.flintclient.client.backdrop.live.LivePano;
import com.flintclient.client.backdrop.live.LiveRenderer;
import com.flintclient.client.backdrop.live.LiveScene;
import com.flintclient.client.backdrop.live.LiveShots;
import com.flintclient.client.backdrop.live.LiveSky;
import com.flintclient.client.backdrop.live.LiveTextures;
import com.flintclient.client.platform.Services;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntUnaryOperator;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;

/**
 * The live background's worker side. It builds the scene once (textures, blocks, mesh, baked light), then renders what the
 * menu asks for on low-priority threads: the still where the camera rests (supersampled, kept on disk per place and size,
 * so it shows at once next time), and the frames of a camera move between places. Finished frames wait in a slot the render
 * thread takes them from; the render thread never waits on this side. At rest nothing here runs. Pure JDK.
 */
final class LiveEngine {
	/** Bump when the scene or the look changes: stills on disk from an older look are not used. */
	static final int LOOK = 11;
	/** The season's snow is falling (it falls only from a cloud deck, so the sky gets one): fixed for this engine. */
	final boolean clouds = snowing();
	/** The most internal pixels a still is drawn at (2x supersampling up to 1080p, less above), and a moving frame. */
	private static final double STILL_PIXELS = 8.3e6;
	private static final double MOTION_PIXELS = 1.45e6;
	/** The most internal pixels of the quick first picture drawn while nothing shows ({@link #handPreview}). */
	private static final double PREVIEW_PIXELS = 1.44e6;

	/** A finished frame: {@code w × h} pixels already in the texture's write layout. */
	static final class Frame {
		final boolean still;
		final LiveShots.Spot spot;
		final int w;
		final int h;
		final int[] pixels;
		/** A still of the drifting cloud deck (its pixels come back through {@link LiveEngine#giveBackStill}). */
		boolean drift;
		/** A quick first picture (drawn smaller, nothing on screen yet): the supersampled still follows and fades in over it. */
		boolean preview;
		/** A still read from disk at the window's own size ({@link #askCold}), not another size's covering it. */
		boolean exact;

		Frame(boolean still, LiveShots.Spot spot, int w, int h, int[] pixels) {
			this.still = still;
			this.spot = spot;
			this.w = w;
			this.h = h;
			this.pixels = pixels;
		}
	}

	private static final class Move {
		final LiveRenderer.Camera from;
		final LiveRenderer.Camera to;
		final LiveShots.Spot origin;
		final LiveShots.Spot target;
		final long start;
		final long length;
		// What the glide cost (director only): its new scene frames, their render times, and its internal scale (lowered
		// mid-glide when the frames come too slowly, never below MOTION_FLOOR).
		float scale = -1;
		float lowest = 1;
		int frames;
		long firstStart;
		long lastEnd;
		final long[] took = new long[1024];
		/** Replaced mid-glide by another (set under the lock; the director logs it). */
		boolean cut;
		/** Stopped by a world load or a connection (the join, or a world or a server already there): never judged. */
		boolean held;
		boolean logged;

		Move(LiveRenderer.Camera from, LiveRenderer.Camera to, LiveShots.Spot origin, LiveShots.Spot target, long start, long length) {
			this.from = from;
			this.to = to;
			this.origin = origin;
			this.target = target;
			this.start = start;
			this.length = length;
		}
	}

	/** New scene frames a glide should reach each second: below it, the glide's internal scale drops (the still's never does). */
	private static final double GLIDE_FPS = 50;
	private static final float MOTION_FLOOR = 0.33F;
	/** A finished glide between menus with fewer new frames a second than this is too slow to read as smooth. */
	static final double WEAK_GLIDE_FPS = 24;
	/** The session's verdict on glides (never saved: the next launch tries again). */
	private static final GlideJudge JUDGE = new GlideJudge();
	/**
	 * A world load or a server connection began (the join screens): nothing glides or renders until a menu place shows again;
	 * the menu keeps the still it has.
	 */
	private volatile boolean held;
	/** The director's last move (a cut one is logged once the next starts). */
	private @Nullable Move lastMove;
	/**
	 * A first build costing more CPU than this a thread (it would take this long with every thread to itself), or a machine
	 * with WEAK_CORES or fewer: Live off (its last still or the flat backdrop), for the session. CPU, not the clock: the
	 * game's own start-up or another program busy beside the build stretches the clock, never Live's cost.
	 */
	static final long WEAK_BUILD_NS = Long.getLong("flint.live.weakBuildMs", 12_000L) * 1_000_000L;
	/** Where the JVM can't measure threads' CPU: a first build longer than this (from a menu waiting for it) on the clock. */
	static final long WEAK_WALL_NS = 25_000_000_000L;
	/** A first build still going after this long (from a menu waiting for it), whatever it cost: Live off, this session only. */
	static final long BUILD_CEILING_NS = 60_000_000_000L;
	/** The build's threads (the director and the pool), for their CPU time. */
	private final java.util.List<Thread> workers = new java.util.concurrent.CopyOnWriteArrayList<>();

	/** A first build's verdict so far. */
	enum BuildVerdict {
		/** Fine so far. */
		OK,
		/** Too slow for this machine: Live off, and one more slow launch counted (kept from WEAK_LAUNCHES in a row). */
		WEAK,
		/** Past the ceiling on a busy machine: Live off this session only, nothing kept. */
		CEILING
	}

	/**
	 * The verdict on a first build under way: {@code ownNs} how long it would have taken so far with its threads to itself
	 * (negative: the JVM can't tell), {@code wallNs} the time since a menu began waiting for it (negative: none waits yet). Pure.
	 */
	static BuildVerdict buildVerdict(long ownNs, long wallNs) {
		if (ownNs >= 0) {
			if (ownNs > WEAK_BUILD_NS) {
				return BuildVerdict.WEAK;
			}
		} else if (wallNs > WEAK_WALL_NS) {
			return BuildVerdict.WEAK;
		}
		return wallNs > BUILD_CEILING_NS ? BuildVerdict.CEILING : BuildVerdict.OK;
	}

	/**
	 * How long the build would have taken so far with its threads to itself: the director's CPU (the steps it does alone) and
	 * the pool's CPU shared over its threads (the steps they split). Pure.
	 */
	static long ownTime(long directorCpuNs, long poolCpuNs, int threads) {
		return directorCpuNs + poolCpuNs / Math.max(1, threads);
	}

	/** {@link #ownTime} of the build so far, nanoseconds; -1 where the JVM doesn't measure threads' CPU. Any thread. */
	@SuppressWarnings("deprecation")
	private long buildOwnNs() {
		try {
			java.lang.management.ThreadMXBean bean = java.lang.management.ManagementFactory.getThreadMXBean();
			if (!bean.isThreadCpuTimeSupported() || !bean.isThreadCpuTimeEnabled()) {
				return -1;
			}
			long alone = 0;
			long shared = 0;
			for (Thread t : workers) {
				long ns = bean.getThreadCpuTime(t.getId());
				if (ns <= 0) {
					continue;
				}
				if (t == director) {
					alone += ns;
				} else {
					shared += ns;
				}
			}
			return ownTime(alone, shared, threads);
		} catch (RuntimeException | LinkageError e) {
			return -1;
		}
	}
	private static final int WEAK_CORES = 2;
	/** Away this long: the scene (about 66 MB) is let go; the next Live menu builds it again (its stills from disk first). */
	private static final long FREE_NS = 30_000_000_000L;
	/** Set once the machine proved too slow: no engine builds again this session. */
	private static volatile boolean weakSession;

	private final Path cache;
	private final LiveTextures.Source source;
	private final String sourceKey;
	private final IntUnaryOperator layout;
	private final int threads;
	private final ExecutorService pool;
	private final Thread director;
	private volatile boolean closed;
	private final Object lock = new Object();

	/** Set by the director once the scene is built (null before, and for good if it failed). */
	private volatile @Nullable LiveRenderer renderer;
	private volatile boolean failed;
	/** Set with the scene: what it wears in place of what it was made with (empty when this game's own art covers it). */
	private volatile @Nullable List<String> standIns;
	/** Scene, mesh, light and the first small frame, ms (for the log and the QA numbers). */
	volatile long buildMs;
	volatile long lastStillMs;
	final AtomicInteger motionFrames = new AtomicInteger();
	volatile double motionMsSum;
	/** The last glide's line for the log and the QA numbers ("" before the first). */
	volatile String lastGlide = "";
	/** Too slow for Live (see WEAK_CORES, WEAK_BUILD_NS): {@link #failed} from then on. */
	private volatile boolean weak;
	/** When the build started (0: not yet), when a Live menu was last painted (0: never), and whether the menu is gone. */
	private volatile long buildStart;
	private volatile long seenAt;
	/** When a Live menu was first painted (0: not yet): the weak-build clock starts there. */
	private volatile long firstSeenAt;
	/** The game's frame count when a Live menu was last painted ({@link com.flintclient.client.perf.HitchRecorder#frames}). */
	private volatile long seenFrame;
	private volatile boolean away;
	/**
	 * Nothing of Live is on screen (set by the render thread each frame Live paints; true before the first): a still the engine
	 * must draw for it is drawn quickly first ({@link LiveStart#preview}).
	 */
	volatile boolean nothingShown = true;
	/** A quick picture was handed over for this opening (the director's; again after {@link #stillGone}). */
	private volatile boolean previewed;
	/** The first picture's read ({@link #askFirst}): its file's name (null: none found, or not read yet), and whether it is done. */
	private volatile @Nullable String firstName;
	private volatile boolean firstDone;

	// What the render thread asks for (under lock).
	private int wantW;
	private int wantH;
	private LiveShots.Spot rest = LiveShots.Spot.TITLE;
	private volatile @Nullable Move move;
	/** The still last handed over (its place and size). */
	private LiveShots.@Nullable Spot stillSpot;
	private int stillW;
	private int stillH;
	/** Places already looked for on disk at (wantW, wantH) (cleared when the size changes). */
	private final boolean[] checked = new boolean[LiveShots.Spot.values().length];
	private final LiveRenderer.Camera shown = LiveShots.of(LiveShots.Spot.TITLE);

	private final AtomicReference<@Nullable Frame> stillOut = new AtomicReference<>();
	private final AtomicReference<@Nullable Frame> motionOut = new AtomicReference<>();
	/** Moving frames' pixel arrays, reused: the director takes one, the render thread gives it back once uploaded. */
	private final ArrayBlockingQueue<int[]> spare = new ArrayBlockingQueue<>(3);

	/**
	 * The cloud deck drifts east at rest, DRIFT blocks a second (a slow wind), a new still every DRIFT_STEP_NS (the sky alone
	 * redrawn, see LiveDrift), each cross-fading into the next over the step: steady motion at a few percent of one core.
	 */
	private static final float DRIFT = 0.06F;
	static final long DRIFT_STEP_NS = 3_000_000_000L;
	private volatile @Nullable LiveSky sky;
	// The director's: the drift over the resting still (its place), how far the deck has drifted (blocks), when it last moved.
	private @Nullable LiveDrift driftState;
	private LiveShots.@Nullable Spot driftSpot;
	private float drift;
	private long driftAt;
	/** How long the director waits for work when there is none (shorter while the clouds drift). */
	private long idleWaitMs = 1000;
	/** Drifting stills' pixel arrays, reused once uploaded. */
	private final ArrayBlockingQueue<int[]> driftSpare = new ArrayBlockingQueue<>(2);

	/** The title's turning view's four faces of size {@code n} ({@link LivePano}), in the texture's write layout. */
	static final class Pano {
		final int n;
		final int w;
		final int h;
		final int[][] faces;

		Pano(int n, int w, int h, int[][] faces) {
			this.n = n;
			this.w = w;
			this.h = h;
			this.faces = faces;
		}
	}

	/** The render thread wants the turning view's faces (the title turns here: Live on, motion allowed). */
	private volatile boolean panoWanted;
	/** The face size last handed over (0: none yet) and the faces made so far for the size being made (ARGB). */
	private int panoDone;
	private int panoWorkN;
	private final int[][] panoWork = new int[4][];
	private boolean panoDiskTried;
	private final AtomicReference<@Nullable Pano> panoOut = new AtomicReference<>();
	/** A face is being drawn (a click stops it at its next band, see navigate), and a click did stop one. Under the lock. */
	private boolean facesBusy;
	private boolean faceCancelled;
	/** Face pictures kept on disk at most: two sizes' four faces (windowed and fullscreen). */
	static final int KEEP_PANO = 8;

	LiveEngine(Path cache, LiveTextures.Source source, String sourceKey, IntUnaryOperator layout) {
		this(cache, source, sourceKey, layout, true);
	}

	/**
	 * {@code first}: this engine starts the menus' pictures (it reads the first picture from disk at once); false for one built
	 * beside the shown one (the fetched textures' scene, which takes over at a menu opening with its own still).
	 */
	LiveEngine(Path cache, LiveTextures.Source source, String sourceKey, IntUnaryOperator layout, boolean first) {
		this.cache = cache;
		this.source = source;
		this.sourceKey = sourceKey;
		this.layout = layout;
		int cores = Runtime.getRuntime().availableProcessors();
		this.threads = Math.max(2, Math.min(10, cores - 2));
		this.weak = weakSession || cores <= WEAK_CORES || weakSaved(cache);
		AtomicInteger n = new AtomicInteger();
		this.pool = Executors.newFixedThreadPool(threads, r -> {
			Thread t = new Thread(r, "Flint live background " + n.incrementAndGet());
			t.setDaemon(true);
			// Below the game's own threads: a move never takes the render thread's core.
			t.setPriority(Thread.MIN_PRIORITY + 1);
			workers.add(t);
			return t;
		});
		this.director = new Thread(this::direct, "Flint live background");
		workers.add(director);
		director.setDaemon(true);
		director.setPriority(Thread.MIN_PRIORITY + 1);
		if (weak) {
			tooWeak(cores <= WEAK_CORES ? cores + " cores" : "too slow on an earlier launch");
			return;
		}
		if (first) {
			// The first menu frame's picture, read while the game starts (the title never opens empty).
			askFirst();
		} else {
			firstDone = true;
		}
		director.start();
		Thread watch = new Thread(this::watch, "Flint live background watch");
		watch.setDaemon(true);
		watch.start();
	}

	/** Stops the workers; the scene goes with the engine (the menu background was switched to another). Render thread. */
	void close() {
		closed = true;
		director.interrupt();
		pool.shutdownNow();
		closeSource();
	}

	/** Closes the textures' jar, when they come from one (once; reading after that finds nothing). */
	private void closeSource() {
		if (source instanceof java.io.Closeable c) {
			try {
				c.close();
			} catch (java.io.IOException | RuntimeException e) {
				FlintLog.LOGGER.debug("Flint: the live background's texture jar didn't close", e);
			}
		}
	}

	boolean ready() {
		return renderer != null;
	}

	/** The build failed, or the machine is too slow for Live: its last still or the flat backdrop shows (LiveBackdrop). */
	boolean failed() {
		return failed || weak || closed;
	}

	/** A Live menu was painted now (each frame one shows). Render thread. */
	void seen(long nowNanos) {
		if (firstSeenAt == 0) {
			firstSeenAt = nowNanos;
		}
		seenFrame = com.flintclient.client.perf.HitchRecorder.frames();
		seenAt = nowNanos;
		if (away) {
			away = false;
			LiveRenderer r = renderer;
			if (r != null) {
				r.stop = false;
			}
			synchronized (lock) {
				lock.notifyAll();
			}
		}
	}

	/**
	 * Every quarter second while the engine lives: a first build past WEAK_BUILD_NS makes the machine weak; with no Live menu
	 * painted while the game draws other frames ({@link LiveStart#away}: a second and a few frames, never one long frame of a
	 * busy render thread), or at once in a world or on a server ({@link Services#connected}), a build is cancelled at once and
	 * nothing new is drawn, and after FREE_NS the scene is let go ({@link LiveBackdrop#dropped}).
	 */
	private void watch() {
		long awaySince = 0;
		while (!closed) {
			try {
				Thread.sleep(250);
			} catch (InterruptedException e) {
				return;
			}
			long now = System.nanoTime();
			boolean building = renderer == null && !failed;
			if (building && buildStart != 0) {
				// Live's own cost: its threads' CPU (the game's start-up beside it doesn't count); the clock, from when a menu first
				// waits for Live, only where the JVM can't tell CPU, and as the ceiling.
				long own = buildOwnNs();
				long wall = firstSeenAt == 0 ? -1 : now - Math.max(buildStart, firstSeenAt);
				BuildVerdict v = buildVerdict(own, wall);
				if (v != BuildVerdict.OK) {
					if (v == BuildVerdict.WEAK) {
						tooWeak(own >= 0 ? "a first build over " + WEAK_BUILD_NS / 1_000_000_000L + " s of its own CPU"
							: "a first build over " + WEAK_WALL_NS / 1_000_000_000L + " s");
						saveWeak(cache);
					} else {
						tooWeak("a first build still going after " + BUILD_CEILING_NS / 1_000_000_000L + " s on a busy machine (this session only)");
					}
					// The pictures from disk go too: the last still or the flat backdrop shows from now on.
					handBack();
					return;
				}
			}
			long seenFrameNow = seenFrame;
			long seen = seenAt;
			// In a world or on a server (every line, 1.8.9 included; a server's transfer between worlds too) away at once, the
			// picture being drawn stopped; out of them, a menu not painted while the game draws other frames. A render thread
			// busy in one long frame (1.8.9's first title frame, a window change, a screenshot) is not a menu gone: that cancelled
			// the first build again and again, and the title stayed empty for seconds (review 12-22 T6).
			boolean world = inWorld();
			if (world) {
				halt();
			}
			boolean gone = world || LiveStart.away(now, seen, com.flintclient.client.perf.HitchRecorder.frames(), seenFrameNow);
			away = gone;
			if (!gone) {
				awaySince = 0;
				continue;
			}
			if (awaySince == 0) {
				awaySince = now;
			}
			if (building) {
				drop(world ? "build cancelled (a world joined)" : "build cancelled (the menu closed: a world or a server)");
				return;
			}
			if (now - awaySince > FREE_NS) {
				drop("scene let go after " + FREE_NS / 1_000_000_000L + " s without a menu");
				return;
			}
		}
	}

	private static boolean inWorld() {
		try {
			return Services.connected();
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	/**
	 * A world or a server is being joined: nothing more is drawn until a Live menu shows again, and the picture being drawn
	 * stops at its next band (a real pause, whatever the system makes of thread priorities). Any thread.
	 */
	void halt() {
		away = true;
		LiveRenderer r = renderer;
		if (r != null) {
			r.stop = true;
		}
		if (move != null) {
			// A glide under way stops now (a world load, a connection), never lands over a world.
			synchronized (lock) {
				stopMoveLocked();
			}
		}
	}

	/** Too slow for Live: its last still or the flat backdrop from now on, no retries this session (logged once). */
	private void tooWeak(String why) {
		boolean first = !weakSession;
		weak = true;
		weakSession = true;
		if (first) {
			FlintLog.LOGGER.info("Flint: live background off on this machine ({}): its last still or the flat backdrop shows instead", why);
		}
		close();
		renderer = null;
	}

	/** The weak verdict kept on disk: this machine (cores, CPU) proved too slow within WEAK_DAYS; each launch then skips the 12 s try. */
	private static final long WEAK_DAYS = 30;

	private static String machine() {
		return Runtime.getRuntime().availableProcessors() + "|" + System.getProperty("os.arch", "") + "|" + System.getenv().getOrDefault("PROCESSOR_IDENTIFIER", "");
	}

	/** Launches in a row whose first build ran out of time before the verdict is kept (one can be a busy moment). */
	static final int WEAK_LAUNCHES = 2;

	private static boolean weakSaved(Path cache) {
		return weakLaunches(cache) >= WEAK_LAUNCHES;
	}

	/** Launches in a row this machine's first build ran out of time (the note on disk, within WEAK_DAYS). */
	private static int weakLaunches(Path cache) {
		try {
			Path f = cache.resolve("weak-machine.txt");
			if (!Files.isRegularFile(f) || System.currentTimeMillis() - Files.getLastModifiedTime(f).toMillis() > WEAK_DAYS * 86_400_000L) {
				return 0;
			}
			return weakCount(Files.readString(f), machine());
		} catch (java.io.IOException | RuntimeException e) {
			return 0;
		}
	}

	/** The slow launches a note counts for {@code machine}: its first line is the machine, its second the count. Pure. */
	static int weakCount(String note, String machine) {
		String[] lines = note.trim().split("\\R");
		if (lines.length == 0 || !lines[0].trim().equals(machine)) {
			return 0;
		}
		if (lines.length < 2) {
			// A note from before the count: one slow launch.
			return 1;
		}
		try {
			return Math.max(0, Integer.parseInt(lines[1].trim()));
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	/** The note for {@code machine} after {@code launches} slow launches in a row. Pure. */
	static String weakNote(String machine, int launches) {
		return machine + "\n" + launches + "\n";
	}

	/** One more launch whose first build ran out of time; the machine is kept as weak from WEAK_LAUNCHES in a row. */
	private static void saveWeak(Path cache) {
		try {
			Files.createDirectories(cache);
			Files.writeString(cache.resolve("weak-machine.txt"), weakNote(machine(), weakLaunches(cache) + 1));
		} catch (java.io.IOException | RuntimeException e) {
			FlintLog.LOGGER.debug("Flint: the live background's weak-machine note couldn't be kept", e);
		}
	}

	/** A build made it in time: the count of slow launches starts again. */
	private static void clearWeak(Path cache) {
		try {
			Files.deleteIfExists(cache.resolve("weak-machine.txt"));
		} catch (java.io.IOException | RuntimeException e) {
			FlintLog.LOGGER.debug("Flint: the live background's weak-machine note couldn't be removed", e);
		}
	}

	/** Whether no engine builds again this session (the machine proved too slow). */
	static boolean weakSession() {
		return weakSession;
	}

	/** Stops and lets the scene go; the render thread frees the pictures and forgets this engine (the next paint builds anew). */
	private void drop(String why) {
		FlintLog.LOGGER.info("Flint: live background {}", why);
		close();
		renderer = null;
		handBack();
	}

	/** The render thread frees this engine's pictures (through {@link LiveBackdrop#release}) and forgets it. */
	private void handBack() {
		try {
			Services.onRenderThread(() -> LiveBackdrop.dropped(this));
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.debug("Flint: couldn't hand the live background's release to the render thread", e);
		}
	}

	/** The scene's stand-ins once it is built (null before): non-empty means the full textures are worth fetching. */
	@Nullable List<String> standIns() {
		return standIns;
	}

	/** The size the menu is drawn at, in pixels (a change brings a new still). Render thread. */
	void size(int w, int h) {
		synchronized (lock) {
			if (w == wantW && h == wantH) {
				return;
			}
			wantW = w;
			wantH = h;
			Arrays.fill(checked, false);
			stillSpot = null;
			lock.notifyAll();
		}
	}

	/** Moves the camera to {@code spot}, from wherever it is (mid-move too). Render thread. */
	void navigate(LiveShots.Spot spot, long nowNanos) {
		navigate(spot, nowNanos, 0);
	}

	/**
	 * {@link #navigate(LiveShots.Spot, long)} from the title's turning view turned {@code turnedDeg} (0: the title's own view):
	 * a glide that leaves the title at rest starts from the direction it looks now, never from a jump back to 0. Render thread.
	 */
	void navigate(LiveShots.Spot spot, long nowNanos, double turnedDeg) {
		synchronized (lock) {
			if (!glides(spot)) {
				// A world loads or a server connects: no glide, the CPU is the game's. The still in memory stays.
				if (!held) {
					held = true;
					stopMoveLocked();
				}
				return;
			}
			if (held) {
				held = false;
				LiveRenderer r = renderer;
				if (r != null && !away) {
					r.stop = false;
				}
				lock.notifyAll();
			}
			Move m = move;
			LiveShots.Spot at = m != null ? m.target : rest;
			if (at == spot) {
				return;
			}
			if (facesBusy) {
				// A pano face is being drawn: it stops at its next band so the glide starts now (it is drawn again after).
				LiveRenderer r = renderer;
				if (r != null) {
					faceCancelled = true;
					r.stop = true;
				}
			}
			if (m != null) {
				m.cut = true;
			}
			LiveRenderer.Camera to = LiveShots.of(spot);
			if (JUDGE.off()) {
				// Too slow for smooth glides on this machine: the new place's still cross-fades in (250 ms) instead.
				move = null;
				rest = spot;
				shown.set(to.x, to.y, to.z, to.yaw, to.pitch, to.fov, to.focus);
				shown.ev = to.ev;
				lock.notifyAll();
				return;
			}
			LiveRenderer.Camera from = shown.copy();
			if (m == null && rest == LiveShots.Spot.TITLE) {
				from.yaw += (float) turnedDeg;
				// Where the camera is now (a click undone before the glide's first frame leaves from here too).
				shown.yaw = from.yaw;
			}
			move = new Move(from, to, at, spot, nowNanos, LiveShots.duration(from, to));
			lock.notifyAll();
		}
	}

	/** Whether a move to {@code spot} glides: never toward the join (a world loading, a server connecting). Pure. */
	static boolean glides(LiveShots.Spot spot) {
		return spot != LiveShots.Spot.JOIN;
	}

	/** Whether a world load or a connection holds the engine (see {@link #held}). */
	boolean held() {
		return held;
	}

	/**
	 * The glide under way, if any, stops where it is: the camera goes back where it rests (the still's place), and the picture
	 * being drawn stops at its next band. Under the lock.
	 */
	private void stopMoveLocked() {
		Move m = move;
		if (m != null) {
			m.cut = true;
			m.held = true;
			move = null;
		}
		LiveRenderer.Camera c = LiveShots.of(rest);
		shown.set(c.x, c.y, c.z, c.yaw, c.pitch, c.fov, c.focus);
		shown.ev = c.ev;
		LiveRenderer r = renderer;
		if (r != null) {
			r.stop = true;
		}
		lock.notifyAll();
	}

	/** Where the camera rests, or is heading. */
	LiveShots.Spot target() {
		synchronized (lock) {
			Move m = move;
			return m != null ? m.target : rest;
		}
	}

	boolean moving() {
		return move != null;
	}

	/** The newest still, if a new one is ready. Render thread. */
	@Nullable Frame takeStill() {
		return stillOut.getAndSet(null);
	}

	/** The newest moving frame, if a new one is ready; its pixels come back through {@link #giveBack}. Render thread. */
	@Nullable Frame takeMotion() {
		return motionOut.getAndSet(null);
	}

	void giveBack(int[] pixels) {
		spare.offer(pixels);
	}

	/** A still the render thread has uploaded: a drifting one's pixels are used again. Render thread. */
	void giveBackStill(Frame f) {
		if (f.drift) {
			driftSpare.offer(f.pixels);
		}
	}

	/**
	 * The render thread let its pictures go (a world): the still is sent again when a Live menu next shows. Render thread.
	 */
	void stillGone() {
		synchronized (lock) {
			stillSpot = null;
			// The next opening starts with nothing on screen: a quick picture again if nothing is kept.
			previewed = false;
			lock.notifyAll();
		}
	}

	private final AtomicReference<@Nullable Frame> coldOut = new AtomicReference<>();
	private volatile boolean coldAsked;

	/**
	 * The first picture of a launch, asked as the engine starts (while the game is still loading, before any window size is
	 * known): the newest title still kept on disk, any size ({@link LiveStart#firstStill}), read and decoded on a thread of its
	 * own; it comes through {@link #takeCold} and covers the window from the first menu frame. With none (a first launch) the
	 * game's own panorama is made instead ({@link LiveFallback}).
	 */
	private void askFirst() {
		Thread t = new Thread(() -> {
			try {
				File f = LiveStart.firstStill(cache, LOOK, sourceKey, clouds);
				Frame fr = f != null ? stillFromFile(f) : null;
				if (closed) {
					return;
				}
				if (f == null || fr == null) {
					// Nothing kept (a first launch): the game's own panorama, in case the scene isn't ready for the first frame.
					LiveFallback.request();
					return;
				}
				firstName = f.getName();
				offerCold(fr);
				FlintLog.LOGGER.info("Flint: live background's first picture read from disk ({}x{}, {})", fr.w, fr.h, f.getName());
			} catch (RuntimeException | LinkageError e) {
				FlintLog.LOGGER.debug("Flint: the live background's first picture couldn't be read", e);
			} finally {
				firstDone = true;
			}
		}, "Flint live background first still");
		t.setDaemon(true);
		t.start();
	}

	/**
	 * The first picture of a menu opening while there is none (a launch, the way back from a world): the still of {@code spot}
	 * at the window's size kept on disk (TITLE's when it has none), else the newest title still of any size, read and decoded on
	 * a thread of its own, never the render thread; it comes through {@link #takeCold}. Once per opening (again after
	 * {@link #stillGone}); the launch's first picture ({@link #askFirst}) isn't read twice. Render thread.
	 */
	void askCold(LiveShots.Spot spot, int w, int h) {
		if (coldAsked) {
			return;
		}
		coldAsked = true;
		String already = firstName;
		Thread t = new Thread(() -> {
			File f = file(spot, w, h).toFile();
			if (!f.isFile()) {
				f = file(LiveShots.Spot.TITLE, w, h).toFile();
			}
			boolean exact = f.isFile();
			if (!exact) {
				f = LiveStart.firstStill(cache, LOOK, sourceKey, clouds);
			}
			if (f == null) {
				// Nothing kept at all (the cache went, or no still was ever made): the game's own panorama until Live's first.
				if (firstDone) {
					LiveFallback.request();
				}
				return;
			}
			if (f.getName().equals(already)) {
				return;
			}
			Frame fr = stillFromFile(f);
			if (fr != null && !closed) {
				fr.exact = exact;
				offerCold(fr);
			}
		}, "Flint live background still");
		t.setDaemon(true);
		t.start();
	}

	/** Keeps the better of two cold stills waiting (one of the window's own size before another size's). Any thread. */
	private void offerCold(Frame f) {
		coldOut.accumulateAndGet(f, (old, now) -> old == null || now.exact && !old.exact ? now : old);
	}

	/** The still {@link #askCold} or {@link #askFirst} read, once it is ready. Render thread. */
	@Nullable Frame takeCold() {
		return coldOut.getAndSet(null);
	}

	/** Allows another {@link #askCold} (the pictures were let go). Render thread. */
	void coldAgain() {
		coldAsked = false;
		firstName = null;
		coldOut.set(null);
	}

	/** A kept still's file read in the write layout (its place and size from its name), or null. Any thread. */
	@Nullable Frame stillFromFile(File f) {
		LiveStart.Kept k = LiveStart.parse(f.getName());
		if (k == null) {
			return null;
		}
		LiveShots.Spot spot;
		try {
			spot = LiveShots.Spot.valueOf(k.spot().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			return null;
		}
		try {
			BufferedImage img = ImageIO.read(f);
			if (img == null || img.getWidth() != k.w() || img.getHeight() != k.h()) {
				return null;
			}
			int[] px = img.getRGB(0, 0, k.w(), k.h(), null, 0, k.w());
			for (int i = 0; i < px.length; i++) {
				px[i] = layout.applyAsInt(px[i] | 0xFF000000);
			}
			// Used now: the newest in the cache's count (see prune), and the next launch's first picture.
			f.setLastModified(System.currentTimeMillis());
			return new Frame(true, spot, k.w(), k.h(), px);
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	/** Whether the launch's first picture was looked for on disk (found or not). */
	boolean firstDone() {
		return firstDone;
	}

	// ------------------------------------------------------------------------------------------------------- the director

	private void direct() {
		try {
			build();
		} catch (Throwable e) {
			if (closed) {
				return;
			}
			failed = true;
			FlintLog.LOGGER.warn("Flint: the live background couldn't be built", e);
			pool.shutdown();
			return;
		}
		while (!closed) {
			try {
				if (!step()) {
					synchronized (lock) {
						lock.wait(idleWaitMs);
					}
				}
			} catch (InterruptedException e) {
				return;
			} catch (java.util.concurrent.CancellationException e) {
				// Stopped for a join (halt): nothing to report.
			} catch (Throwable e) {
				if (closed) {
					return;
				}
				FlintLog.LOGGER.warn("Flint: a live background frame failed", e);
				try {
					Thread.sleep(500);
				} catch (InterruptedException ie) {
					return;
				}
			}
		}
	}

	private void build() throws Exception {
		// QA only: a slow machine's first launch (the scene not ready when the title opens), -Dflint.live.buildDelayMs=<ms>.
		long delay = Long.getLong("flint.live.buildDelayMs", 0L);
		if (delay > 0) {
			Thread.sleep(delay);
		}
		long t0 = System.nanoTime();
		buildStart = t0;
		try {
			// What earlier launches kept beyond the newest stills (an older look, other sizes) goes.
			prune(cache, KEEP_STILLS);
			prunePano(cache, KEEP_PANO);
		} catch (RuntimeException e) {
			FlintLog.LOGGER.debug("Flint: the live background's cache couldn't be trimmed", e);
		}
		LiveTextures tex = new LiveTextures(source);
		LiveScene scene = EmberLake.build(tex);
		standIns = List.copyOf(tex.standIns);
		LiveMesh mesh = LiveMesh.of(scene, tex);
		LiveSky sky = new LiveSky();
		this.sky = sky;
		sky.moonFrom(tex);
		sky.clouds = clouds;
		LiveLight.bake(scene, mesh, sky, pool, threads);
		LiveRenderer r = new LiveRenderer(scene, mesh, tex, sky, pool, threads);
		// Small frames first: the JIT compiles the drawing code now, not on the first click.
		for (int k = 0; k < 3; k++) {
			r.render(LiveShots.of(LiveShots.Spot.TITLE), 480, 270, k == 2 ? 1.5F : 0.67F, null);
		}
		buildMs = (System.nanoTime() - t0) / 1_000_000;
		FlintLog.LOGGER.info("Flint: live background built in {} ms ({} quads, {} threads)", buildMs, mesh.quads(), threads);
		long own = buildOwnNs();
		// Live's own cost against the weak limit, beside the clock that includes whatever else ran.
		FlintLog.LOGGER.info("Flint: live build cost {} (weak past {} ms), {} ms on the clock",
			own < 0 ? "unknown (no thread CPU time: the clock judges, past " + WEAK_WALL_NS / 1_000_000 + " ms)" : own / 1_000_000 + " ms of its own CPU",
			WEAK_BUILD_NS / 1_000_000, buildMs);
		// The textures are read: a jar they came from is let go (on Windows an open jar stays locked).
		closeSource();
		if (closed || weak) {
			throw new InterruptedException("closed while building");
		}
		renderer = r;
		// Built in time: a slow launch before this one was a busy moment.
		clearWeak(cache);
	}

	/** Does the most urgent piece of work; false when there is none. */
	private boolean step() throws Exception {
		LiveRenderer r = renderer;
		Move cutOne = lastMove;
		if (cutOne != null && cutOne != move && cutOne.cut && !cutOne.logged && cutOne.frames > 0) {
			// A glide cut short (another click, a world load, a connection) is logged as soon as it stops.
			logGlide(cutOne, true);
		}
		if (r == null || away || held) {
			// Nothing new while no Live menu shows (a world, a server), or while one loads or connects.
			return false;
		}
		int w;
		int h;
		Move m;
		LiveShots.Spot restAt;
		boolean needStill;
		synchronized (lock) {
			w = wantW;
			h = wantH;
			m = move;
			restAt = rest;
			needStill = stillSpot != rest || stillW != w || stillH != h;
		}
		if (w <= 0 || h <= 0) {
			// Built before the first menu frame of a first launch (nothing kept on disk): a quick 16:9 picture of where the menu
			// rests waits for that frame, so the title opens on Live (it covers any window; the window's own follows).
			if (!previewed && firstDone && firstName == null && nothingShown && restAt != LiveShots.Spot.JOIN) {
				previewed = true;
				handPreview(r, restAt, LiveStart.GUESS_W, LiveStart.GUESS_H);
				return true;
			}
			return false;
		}
		if (m != null) {
			lastMove = m;
		}
		if (m != null) {
			motionFrame(r, m, w, h);
			return true;
		}
		// A resize at the title while its turning view shows: the faces for the new size first, ahead of the still (the view
		// keeps turning on the old faces, scaled, meanwhile; the still is under it and comes next).
		if (needStill && restAt == LiveShots.Spot.TITLE && panoWanted && panoShowing && panoDone > 0 && panoDone != faceSize(w, h)) {
			return panoStep(r, w, h);
		}
		if (needStill) {
			int[] argb = load(restAt, w, h);
			// With a cloud deck, a still also needs its sky cover from disk (one kept before it had none is drawn again).
			// At the join (a world or a server about to load): the still from disk, or a plain one, no deck drift.
			boolean join = restAt == LiveShots.Spot.JOIN;
			byte[] cover = clouds && !join && argb != null ? loadCover(restAt, w, h) : null;
			if (clouds && !join && cover == null) {
				argb = null;
			}
			if (argb == null && join) {
				argb = renderStill(r, restAt, w, h, 1.0F);
			}
			if (LiveStart.preview(nothingShown && !previewed, argb != null)) {
				// Nothing on screen and nothing kept (a first launch): a quick picture now, the supersampled still next step
				// (it fades in over this one).
				previewed = true;
				handPreview(r, restAt, w, h);
				return true;
			}
			boolean fresh = argb == null;
			if (argb == null) {
				long t0 = System.nanoTime();
				argb = renderStill(r, restAt, w, h, stillScale(w, h));
				cover = clouds ? r.skyCover(w, h) : null;
				lastStillMs = (System.nanoTime() - t0) / 1_000_000;
			}
			int[] out;
			if (cover != null) {
				// The deck where it has drifted to (the camera may land mid-drift: no jump).
				startDrift(r, restAt, w, h, argb, cover);
				out = driftFrame(r);
			} else {
				out = new int[w * h];
				for (int k = 0; k < out.length; k++) {
					out[k] = layout.applyAsInt(argb[k] | 0xFF000000);
				}
			}
			synchronized (lock) {
				if (move != null || rest != restAt || wantW != w || wantH != h) {
					// Asked for something else meanwhile.
					return true;
				}
				stillSpot = restAt;
				stillW = w;
				stillH = h;
			}
			Frame f = new Frame(true, restAt, w, h, out);
			f.drift = cover != null;
			stillOut.set(f);
			if (fresh) {
				save(restAt, w, h, argb);
				if (cover != null) {
					saveCover(restAt, w, h, cover);
				}
			}
			checked[restAt.ordinal()] = true;
			return true;
		}
		if (restAt == LiveShots.Spot.JOIN) {
			// A world or a server is loading: nothing more until it is in (then the engine halts) or the menu is back.
			idleWaitMs = 1000;
			return false;
		}
		// Right after the still of where the menu rests: the title's turning view (its four faces, from disk or drawn).
		if (panoWanted && panoDone != faceSize(w, h)) {
			return panoStep(r, w, h);
		}
		// At rest: the other places' stills, one at a time, onto disk, so a click lands on a sharp picture at once.
		for (LiveShots.Spot spot : LiveShots.Spot.values()) {
			if (checked[spot.ordinal()]) {
				continue;
			}
			checked[spot.ordinal()] = true;
			if (!file(spot, w, h).toFile().isFile() || clouds && !coverFile(spot, w, h).toFile().isFile()) {
				save(spot, w, h, renderStill(r, spot, w, h, stillScale(w, h)));
				if (clouds) {
					saveCover(spot, w, h, r.skyCover(w, h));
				}
			}
			return true;
		}
		// At rest under a cloud deck: the deck drifts, a new still every DRIFT_STEP_NS.
		LiveDrift d = driftState;
		if (clouds && d != null && driftSpot == restAt && d.w == w && d.h == h && !(panoShowing && restAt == LiveShots.Spot.TITLE)) {
			long now = System.nanoTime();
			long due = driftAt + DRIFT_STEP_NS - now;
			if (due > 0) {
				idleWaitMs = Math.max(1, due / 1_000_000);
				return false;
			}
			// A pause (a world, a hidden window) doesn't make the clouds jump: at most one step's way a step.
			drift += DRIFT * Math.min(DRIFT_STEP_NS / 1e9F, (now - driftAt) / 1e9F);
			driftAt = now;
			Frame f = new Frame(true, restAt, w, h, driftFrame(r));
			f.drift = true;
			stillOut.set(f);
			return true;
		}
		idleWaitMs = 1000;
		return false;
	}

	/**
	 * A quick picture of {@code spot} for a w × h window, drawn at a glide frame's internal size (a few tens of ms) while nothing
	 * shows: handed over as a still marked {@link Frame#preview}, the supersampled still of that place and size fading in over it
	 * when it is ready. Never recorded as the still handed over (that one is still drawn). Director only.
	 */
	private void handPreview(LiveRenderer r, LiveShots.Spot spot, int w, int h) throws Exception {
		// About a glide frame and a half of pixels (at most the window's own): a few tens of ms on a normal machine.
		float scale = (float) Math.min(1.0, Math.max(motionScale(w, h), Math.sqrt(PREVIEW_PIXELS / ((double) w * h))));
		int[] size = LiveRenderer.size(w, h, scale);
		LiveSky s = sky;
		if (s != null) {
			s.cloudDrift = drift;
		}
		long t0 = System.nanoTime();
		int[] px = r.render(LiveShots.of(spot), w, h, scale, null);
		int need = size[0] * size[1];
		int[] out = new int[need];
		for (int k = 0; k < need; k++) {
			out[k] = layout.applyAsInt(px[k] | 0xFF000000);
		}
		synchronized (lock) {
			if (move != null || rest != spot) {
				// Asked for something else meanwhile.
				return;
			}
		}
		Frame f = new Frame(true, spot, size[0], size[1], out);
		f.preview = true;
		stillOut.set(f);
		FlintLog.LOGGER.info("Flint: live background's quick first picture drawn ({}x{} for {}x{}) in {} ms", size[0], size[1], w, h,
			(System.nanoTime() - t0) / 1_000_000);
	}

	/**
	 * One piece of the turning view's faces for a window {@code h} tall: all four from disk if they are kept (one step), else
	 * one face drawn (supersampled like a still, kept on disk at once); when all four are there they are handed over in the
	 * write layout. A click stops a face being drawn (it is drawn again at the next rest). Director only.
	 */
	private boolean panoStep(LiveRenderer r, int w, int h) throws Exception {
		int n = faceSize(w, h);
		if (panoWorkN != n) {
			panoWorkN = n;
			panoDiskTried = false;
			java.util.Arrays.fill(panoWork, null);
			java.util.Arrays.fill(panoFresh, false);
		}
		int tw = LivePano.textureWidth(n);
		int th = LivePano.textureHeight(n);
		if (!panoDiskTried) {
			panoDiskTried = true;
			long t0 = System.nanoTime();
			int found = 0;
			for (int k = 0; k < 4; k++) {
				panoWork[k] = loadFace(n, k, tw, th);
				found += panoWork[k] != null ? 1 : 0;
			}
			if (found > 0) {
				FlintLog.LOGGER.info("Flint: live pano faces {} of 4 read from disk ({}x{}) in {} ms", found, tw, th, (System.nanoTime() - t0) / 1_000_000);
			}
			return true;
		}
		for (int k = 0; k < 4; k++) {
			if (panoWork[k] != null) {
				continue;
			}
			LiveSky s = sky;
			if (s != null) {
				s.cloudDrift = 0;
			}
			int wh = LivePano.windowHeightOf(n);
			float still = stillScale(Math.round(wh * 16 / 9.0F), wh);
			long t0 = System.nanoTime();
			synchronized (lock) {
				if (move != null) {
					return true;
				}
				facesBusy = true;
			}
			int[] argb;
			try {
				argb = LivePano.renderFace(r, k, n, stillScale(tw, th), LivePano.reflectionHeight(n, wh, still));
			} catch (java.util.concurrent.CancellationException e) {
				return true;
			} finally {
				synchronized (lock) {
					facesBusy = false;
					if (faceCancelled) {
						faceCancelled = false;
						if (!away && !held) {
							r.stop = false;
						}
					}
				}
			}
			panoWork[k] = argb;
			FlintLog.LOGGER.info("Flint: live pano face {} drawn ({}x{}) in {} ms", k, tw, th, (System.nanoTime() - t0) / 1_000_000);
			// Kept on disk once all four are handed over (a face's PNG takes longer to write than to draw: written between
			// the faces it held the new set back by half a second a face), unless the write layout can't be undone then.
			panoFresh[k] = true;
			if (!unlayoutKnown) {
				unlayoutKnown = true;
				unlayout = undo(layout);
			}
			if (unlayout == null) {
				saveFace(n, k, tw, th, argb, null);
				panoFresh[k] = false;
			}
			return true;
		}
		int[][] out = new int[4][];
		for (int k = 0; k < 4; k++) {
			int[] px = panoWork[k];
			// In place: the ARGB copy isn't needed after (no second set of 14 MB arrays at 1080p).
			for (int i = 0; i < px.length; i++) {
				px[i] = layout.applyAsInt(px[i] | 0xFF000000);
			}
			out[k] = px;
			panoWork[k] = null;
		}
		panoDone = n;
		// The render thread lets each face go from the set once it is up: the faces still to be kept are held here.
		int[][] kept = out.clone();
		panoOut.set(new Pano(n, tw, th, out));
		FlintLog.LOGGER.info("Flint: live pano faces {}x{} ready", tw, th);
		for (int k = 0; k < 4; k++) {
			if (panoFresh[k]) {
				panoFresh[k] = false;
				saveFace(n, k, tw, th, kept[k], unlayout);
			}
		}
		return true;
	}

	/**
	 * The face size the turning view is drawn at for a {@code w × h} window: from the frame's highest pixels per degree (its
	 * wide edges, {@link LivePano#faceFor}); a 4K or 32:9 window: 3584, if the heap has room (else 3072).
	 */
	static int faceSize(int w, int h) {
		return LivePano.faceFor(w, h, Integer.MAX_VALUE, Runtime.getRuntime().maxMemory());
	}

	/** Faces drawn but not yet kept on disk (written after the set is handed over). Director only. */
	private final boolean[] panoFresh = new boolean[4];
	/** The write layout undone, to keep handed-over faces on disk (worked out at first use; null: not a plain reordering of bytes). */
	private @Nullable IntUnaryOperator unlayout;
	private boolean unlayoutKnown;

	/**
	 * {@code layout} undone when it only reorders a pixel's four bytes (every texture write layout does: ARGB as it is, RGBA
	 * bytes on either byte order); null otherwise. Pure; package-private for its test.
	 */
	static @Nullable IntUnaryOperator undo(IntUnaryOperator layout) {
		int probe = layout.applyAsInt(0x04030201);
		int[] from = new int[4];
		boolean[] seen = new boolean[5];
		for (int b = 0; b < 4; b++) {
			int v = probe >>> (b * 8) & 0xFF;
			if (v < 1 || v > 4 || seen[v]) {
				return null;
			}
			seen[v] = true;
			// Output byte b holds input byte v - 1.
			from[b] = v - 1;
		}
		IntUnaryOperator back = px -> {
			int out = 0;
			for (int b = 0; b < 4; b++) {
				out |= (px >>> (b * 8) & 0xFF) << (from[b] * 8);
			}
			return out;
		};
		// A layout that reorders by value (not by place) would fail this.
		int check = 0x8C3A17E5;
		return back.applyAsInt(layout.applyAsInt(check)) == check ? back : null;
	}

	/** Whether the render thread wants the turning view (it shows it at the title). Render thread. */
	void wantPano(boolean want) {
		if (want && !panoWanted) {
			panoWanted = true;
			synchronized (lock) {
				lock.notifyAll();
			}
		} else if (!want) {
			panoWanted = false;
		}
	}

	/** The faces, once ready (each size once). Render thread. */
	@Nullable Pano takePano() {
		return panoOut.getAndSet(null);
	}

	/** The title's still at w × h from disk, ARGB (null: none kept). Any thread (the copy kept through a world, {@link LiveThumb}). */
	int @Nullable [] titleFromDisk(int w, int h) {
		return load(LiveShots.Spot.TITLE, w, h);
	}

	/** The faces were let go with the pictures (a world): handed over again at the next menu. Render thread. */
	void panoGone() {
		synchronized (lock) {
			panoDone = 0;
			panoWorkN = 0;
			lock.notifyAll();
		}
	}

	/** The turning view shows over the title's still: its cloud deck doesn't drift then (nothing runs at rest). Render thread. */
	volatile boolean panoShowing;

	private Path faceFile(int n, int k) {
		return cache.resolve(LivePano.fileName(LOOK, sourceKey, clouds, n, k));
	}

	private int @Nullable [] loadFace(int n, int k, int w, int h) {
		File f = faceFile(n, k).toFile();
		if (!f.isFile()) {
			return null;
		}
		try {
			BufferedImage img = ImageIO.read(f);
			if (img == null || img.getWidth() != w || img.getHeight() != h) {
				return null;
			}
			f.setLastModified(System.currentTimeMillis());
			return img.getRGB(0, 0, w, h, null, 0, w);
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	/** Keeps face {@code k} on disk: {@code px} is ARGB, or in the write layout when {@code undo} (that layout undone) is given. */
	private void saveFace(int n, int k, int w, int h, int[] px, @Nullable IntUnaryOperator undo) {
		try {
			Files.createDirectories(cache);
			BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			int[] data = ((java.awt.image.DataBufferInt) img.getRaster().getDataBuffer()).getData();
			for (int i = 0; i < data.length; i++) {
				data[i] = undo != null ? undo.applyAsInt(px[i]) : px[i];
			}
			Path target = faceFile(n, k);
			Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
			ImageIO.write(img, "png", tmp.toFile());
			Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
			prunePano(cache, KEEP_PANO);
		} catch (Exception | LinkageError e) {
			FlintLog.LOGGER.debug("Flint: a live pano face couldn't be kept on disk", e);
		}
	}

	/**
	 * Keeps the {@code keep} pano faces ("pano*.png") used most lately in {@code dir} and deletes the others (another size, an
	 * older look, other textures). Package-private for its test.
	 */
	static void prunePano(Path dir, int keep) {
		File[] faces = dir.toFile().listFiles((d, name) -> name.startsWith("pano") && name.endsWith(".png"));
		if (faces != null) {
			Arrays.sort(faces, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
			for (int k = 0; k < faces.length; k++) {
				if (k >= keep || !faces[k].getName().startsWith("pano" + LOOK + "-")) {
					faces[k].delete();
				}
			}
		}
	}

	/** A still: the camera at {@code spot}, supersampled, the cloud deck where the stills on disk have it (drift 0). */
	private int[] renderStill(LiveRenderer r, LiveShots.Spot spot, int w, int h, float scale) throws Exception {
		LiveSky s = sky;
		if (s != null) {
			s.cloudDrift = 0;
		}
		return r.render(LiveShots.of(spot), w, h, scale, null);
	}

	/** The still the drift works from: {@code argb} (drift 0) and its sky cover; the sky alone there at drift 0 for the edges. */
	private void startDrift(LiveRenderer r, LiveShots.Spot spot, int w, int h, int[] argb, byte[] cover) throws Exception {
		LiveSky s = sky;
		if (s != null) {
			s.cloudDrift = 0;
		}
		driftState = LiveDrift.start(r, LiveShots.of(spot), w, h, argb, cover, layout);
		driftSpot = spot;
		driftAt = System.nanoTime();
	}

	/** The drift's still now, in the write layout (see {@link LiveDrift}). */
	private int[] driftFrame(LiveRenderer r) throws Exception {
		LiveDrift d = driftState;
		LiveShots.Spot spot = driftSpot;
		LiveSky s = sky;
		if (d == null || spot == null || s == null) {
			return new int[0];
		}
		int n = d.w * d.h;
		int[] out = driftSpare.poll();
		if (out == null || out.length != n) {
			out = new int[n];
		}
		s.cloudDrift = drift;
		d.frame(r, LiveShots.of(spot), layout, out);
		return out;
	}

	private void motionFrame(LiveRenderer r, Move m, int w, int h) throws Exception {
		if (m.scale < 0) {
			m.scale = motionScale(w, h);
		}
		float scale = m.scale;
		int[] size = LiveRenderer.size(w, h, scale);
		long now = System.nanoTime();
		// The frame shows about one render time from now: the camera is placed for then.
		int done = motionFrames.get();
		double ahead = done == 0 ? 16 : motionMsSum / done;
		float t = (float) Math.min(1.0, (now - m.start + ahead * 1e6) / (m.length * 1e6));
		LiveRenderer.Camera cam = LiveShots.between(m.from, m.to, t, new LiveRenderer.Camera());
		int need = size[0] * size[1];
		int[] buffer = spare.poll();
		if (buffer == null || buffer.length < need) {
			buffer = new int[need];
		}
		LiveSky s = sky;
		if (s != null) {
			// The deck holds where it drifted to while the camera moves (a glide is under a second).
			s.cloudDrift = drift;
		}
		int[] px = r.render(cam, w, h, scale, null);
		for (int k = 0; k < need; k++) {
			buffer[k] = layout.applyAsInt(px[k] | 0xFF000000);
		}
		long end = System.nanoTime();
		motionMsSum += (end - now) / 1e6;
		motionFrames.incrementAndGet();
		noteGlideFrame(m, now, end, scale);
		boolean landed = false;
		synchronized (lock) {
			if (move != m) {
				// Stopped (a world load, a connection) or replaced while this frame was drawn: it isn't shown.
				spare.offer(buffer);
				return;
			}
			shown.set(cam.x, cam.y, cam.z, cam.yaw, cam.pitch, cam.fov, cam.focus);
			shown.ev = cam.ev;
			if (t >= 1.0F) {
				move = null;
				rest = m.target;
				landed = true;
			}
		}
		if (landed) {
			logGlide(m, false);
		}
		Frame old = motionOut.getAndSet(new Frame(false, m.target, size[0], size[1], buffer));
		if (old != null) {
			spare.offer(old.pixels);
		}
	}

	/**
	 * Counts one new scene frame of {@code m} (start..end, nanos, drawn at {@code scale}) and, when the last few came slower
	 * than GLIDE_FPS, lowers the glide's internal scale for its next frames (the pixels go as the square of the scale).
	 */
	private static void noteGlideFrame(Move m, long start, long end, float scale) {
		if (m.frames == 0) {
			m.firstStart = start;
		}
		m.took[Math.min(m.took.length - 1, m.frames)] = end - start;
		m.frames++;
		m.lastEnd = end;
		m.lowest = Math.min(m.lowest, scale);
		if (m.frames < 2) {
			return;
		}
		int n = Math.min(4, m.frames);
		long sum = 0;
		for (int k = m.frames - n; k < m.frames; k++) {
			sum += m.took[Math.min(m.took.length - 1, k)];
		}
		double avgMs = sum / 1e6 / n;
		double budgetMs = 1000 / GLIDE_FPS * 0.95;
		if (avgMs > budgetMs) {
			float lower = (float) Math.max(MOTION_FLOOR, m.scale * Math.sqrt(budgetMs / avgMs));
			if (lower < m.scale * 0.97F) {
				m.scale = lower;
			}
		}
	}

	/** One log line per glide: its new scene frames a second (not redraws of a finished picture) and the render p95. */
	private void logGlide(Move m, boolean cut) {
		int n = Math.min(m.frames, m.took.length);
		if (n == 0) {
			return;
		}
		long[] sorted = Arrays.copyOf(m.took, n);
		Arrays.sort(sorted);
		double p95 = sorted[Math.max(0, Math.min(n - 1, (int) Math.ceil(n * 0.95) - 1))] / 1e6;
		double wallMs = Math.max(1, (m.lastEnd - m.firstStart) / 1e6);
		String line = String.format(Locale.ROOT,
			"%s->%s%s %d frames in %.0f ms = %.1f new frames/s, render p95 %.1f ms, scale %.2f (lowest %.2f), threads %d",
			m.origin.name().toLowerCase(Locale.ROOT), m.target.name().toLowerCase(Locale.ROOT),
			m.held ? " (cut by a world load or a connection)" : cut ? " (cut)" : "", m.frames, wallMs,
			m.frames * 1000.0 / wallMs, p95, m.scale, m.lowest, threads);
		m.logged = true;
		lastGlide = line;
		FlintLog.LOGGER.info("Flint: live glide {}", line);
		double fps = m.frames * 1000.0 / wallMs;
		if (JUDGE.note(m.origin, m.target, cut || m.held, fps)) {
			FlintLog.LOGGER.info("Flint: live glides off for this session ({} slow menu glides in a row): places cross-fade instead",
				GlideJudge.IN_A_ROW);
		}
	}

	/**
	 * Whether glides are too slow on this machine, judged on finished glides between menus only: one cut short (another
	 * click, a world load, a connection) or to or from the join says nothing about the machine, and a smooth one starts the
	 * count again. Session only: never saved, the next launch tries again.
	 */
	static final class GlideJudge {
		static final int IN_A_ROW = 3;
		private int slowInARow;
		private volatile boolean off;

		/** Notes one glide ({@code fps}: its new scene frames a second); true when glides just went off. */
		synchronized boolean note(LiveShots.Spot origin, LiveShots.Spot target, boolean cutOrHeld, double fps) {
			if (off || cutOrHeld || origin == LiveShots.Spot.JOIN || target == LiveShots.Spot.JOIN) {
				return false;
			}
			if (fps >= WEAK_GLIDE_FPS) {
				slowInARow = 0;
				return false;
			}
			if (++slowInARow >= IN_A_ROW) {
				off = true;
				return true;
			}
			return false;
		}

		boolean off() {
			return off;
		}
	}

	/**
	 * Whether the season's snow falls over the menus now (a season on with its effects, as the season's own scene decides; the
	 * {@code flint.live.clouds} property forces it either way for tests).
	 */
	static boolean snowing() {
		String forced = System.getProperty("flint.live.clouds", "");
		if (!forced.isEmpty()) {
			return Boolean.parseBoolean(forced);
		}
		try {
			// The menus' winter ends January 1 (the same rule as the Winter background's offer).
			return com.flintclient.client.control.model.MenuBackground.winterOffered()
				&& com.flintclient.client.season.Season.state().effects();
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	static float stillScale(int w, int h) {
		return (float) Math.max(1.0, Math.min(2.0, Math.sqrt(STILL_PIXELS / ((double) w * h))));
	}

	static float motionScale(int w, int h) {
		return (float) Math.max(0.4, Math.min(0.67, Math.sqrt(MOTION_PIXELS / ((double) w * h))));
	}

	// ---------------------------------------------------------------------------------------------------------------- disk

	private Path file(LiveShots.Spot spot, int w, int h) {
		return cache.resolve("look" + LOOK + "-" + sourceKey + (clouds ? "-snow" : "") + "-" + w + "x" + h + "-" + spot.name().toLowerCase(Locale.ROOT) + ".png");
	}

	private int @Nullable [] load(LiveShots.Spot spot, int w, int h) {
		File f = file(spot, w, h).toFile();
		if (!f.isFile()) {
			return null;
		}
		try {
			BufferedImage img = ImageIO.read(f);
			if (img == null || img.getWidth() != w || img.getHeight() != h) {
				return null;
			}
			// Used now: the newest in the cache's count (see prune).
			f.setLastModified(System.currentTimeMillis());
			return img.getRGB(0, 0, w, h, null, 0, w);
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	/**
	 * The stills kept on disk at most (two window sizes' places: windowed and fullscreen, so F11 back and forth reads them from
	 * disk instead of building them again): the least lately used go, with their sky covers.
	 */
	static final int KEEP_STILLS = 12;

	/**
	 * Keeps the {@code keep} stills ("look*.png") used most lately in {@code dir} (by their file time, which a read sets) and
	 * deletes the others (another size, an older look, other textures) and the sky covers ("cover-look*.png") left without
	 * their still. Package-private for its test.
	 */
	static void prune(Path dir, int keep) {
		File[] stills = dir.toFile().listFiles((d, n) -> n.startsWith("look") && n.endsWith(".png"));
		if (stills != null && stills.length > keep) {
			Arrays.sort(stills, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
			for (int k = keep; k < stills.length; k++) {
				stills[k].delete();
			}
		}
		File[] covers = dir.toFile().listFiles((d, n) -> n.startsWith("cover-look") && n.endsWith(".png"));
		if (covers != null) {
			for (File c : covers) {
				if (!new File(c.getParentFile(), c.getName().substring("cover-".length())).isFile()) {
					c.delete();
				}
			}
		}
	}

	private void save(LiveShots.Spot spot, int w, int h, int[] argb) {
		try {
			Files.createDirectories(cache);
			BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			img.setRGB(0, 0, w, h, argb, 0, w);
			Path target = file(spot, w, h);
			Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
			ImageIO.write(img, "png", tmp.toFile());
			Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
			prune(cache, KEEP_STILLS);
			prunePano(cache, KEEP_PANO);
		} catch (Exception | LinkageError e) {
			FlintLog.LOGGER.debug("Flint: a live background still couldn't be kept on disk", e);
		}
	}

	/** Where a still's sky cover is kept (with a cloud deck): beside the still, one grey byte a pixel. */
	private Path coverFile(LiveShots.Spot spot, int w, int h) {
		return cache.resolve("cover-" + file(spot, w, h).getFileName());
	}

	private byte @Nullable [] loadCover(LiveShots.Spot spot, int w, int h) {
		File f = coverFile(spot, w, h).toFile();
		if (!f.isFile()) {
			return null;
		}
		try {
			BufferedImage img = ImageIO.read(f);
			if (img == null || img.getWidth() != w || img.getHeight() != h || img.getType() != BufferedImage.TYPE_BYTE_GRAY) {
				return null;
			}
			return (byte[]) img.getRaster().getDataElements(0, 0, w, h, null);
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	private void saveCover(LiveShots.Spot spot, int w, int h, byte[] cover) {
		try {
			Files.createDirectories(cache);
			BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
			img.getRaster().setDataElements(0, 0, w, h, cover);
			Path target = coverFile(spot, w, h);
			Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
			ImageIO.write(img, "png", tmp.toFile());
			Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
		} catch (Exception | LinkageError e) {
			FlintLog.LOGGER.debug("Flint: a live background sky cover couldn't be kept on disk", e);
		}
	}
}
