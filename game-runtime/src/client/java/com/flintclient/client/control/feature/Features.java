package com.flintclient.client.control.feature;

import java.lang.management.ManagementFactory;

/**
 * The state Flint's feature modules share across Minecraft versions: the combat tracker, the session clocks and the
 * movement toggles. Version-neutral; the version layer feeds it from its hooks and reads it back. Render thread.
 */
public final class Features {
	public static final CombatTracker COMBAT = new CombatTracker();

	static {
		// Fight Review's and Fight Highlights' log hears every fight event the version layer feeds the tracker.
		COMBAT.listen(com.flintclient.client.control.feature.fight.FightLog.SHARED);
	}
	public static final MovementToggles MOVEMENT = new MovementToggles();
	/** Toggle Sprint's Fly boost: the flying speed it raised, to put back. */
	public static final FlyBoost FLY_BOOST = new FlyBoost();
	public static final ZoomState ZOOM = new ZoomState();
	public static final FreelookState FREELOOK = new FreelookState();
	public static final SpeedTracker SPEED = new SpeedTracker();
	/** The server's tick rate, from its time updates (the TPS module). */
	public static final ServerTicks SERVER_TICKS = new ServerTicks();
	/** The Stopwatch module's watch. */
	public static final StopwatchState STOPWATCH = new StopwatchState();
	/** Snaplook and Auto Perspective's views. */
	public static final CameraViews VIEWS = new CameraViews();
	/** The Camera module's third-person distance, gliding. */
	public static final CameraDistance CAMERA_DISTANCE = new CameraDistance();
	/** Autohide HUD's timers. */
	public static final AutoHide AUTO_HIDE = new AutoHide();
	private static @org.jspecify.annotations.Nullable WaypointStore waypoints;
	private static @org.jspecify.annotations.Nullable PackFolders packFolders;
	/** When the game process started (wall clock, ms). */
	private static final long LAUNCHED_AT = launchTime();
	/** When the current world was joined (monotonic ms), or -1 outside a world. */
	private static long worldJoinedAt = -1;
	/** Flint's folder in the game's config folder (null before start-up finished). */
	private static java.nio.file.@org.jspecify.annotations.Nullable Path flintDir;

	private Features() {
	}

	private static long launchTime() {
		try {
			return ManagementFactory.getRuntimeMXBean().getStartTime();
		} catch (RuntimeException | Error e) {
			return System.currentTimeMillis();
		}
	}

	/** Reads where Flint keeps per-world data (once, at start-up). */
	public static void init(java.nio.file.Path configDir) {
		flintDir = configDir.resolve("flintclient");
		waypoints = new WaypointStore(configDir.resolve("flintclient").resolve("waypoints"));
		packFolders = new PackFolders(configDir.resolve("flintclient").resolve("pack-folders.json"));
	}

	/** Flint's folder in the game's config folder, or null before start-up finished (keep things in memory then). */
	public static java.nio.file.@org.jspecify.annotations.Nullable Path flintDir() {
		return flintDir;
	}

	/** Pack Organizer's folders (kept in memory only before start-up finished). */
	public static PackFolders packFolders() {
		PackFolders folders = packFolders;
		if (folders == null) {
			folders = new PackFolders(null);
			packFolders = folders;
		}
		return folders;
	}

	/** This world's waypoints (an empty store before start-up finished). */
	public static WaypointStore waypoints() {
		WaypointStore store = waypoints;
		if (store == null) {
			store = new WaypointStore(java.nio.file.Path.of("config", "flintclient", "waypoints"));
			waypoints = store;
		}
		return store;
	}

	/** Monotonic milliseconds, the clock every tracker here uses. */
	public static long nowMs() {
		return System.nanoTime() / 1_000_000L;
	}

	/** Milliseconds since the game started. */
	public static long sinceLaunchMs() {
		return Math.max(0, System.currentTimeMillis() - LAUNCHED_AT);
	}

	/** Milliseconds since this world was joined, or -1 outside a world. */
	public static long inWorldMs() {
		return worldJoinedAt < 0 ? -1 : nowMs() - worldJoinedAt;
	}

	/**
	 * A world was joined ({@code true}) or left. A dimension change (a portal, a respawn: a new world straight after another)
	 * resets the trackers but not the time in the world (Server Address' play time): only leaving does.
	 */
	/** QA: your combo as Combo Counter counts it now. */
	public static String qaCombo() {
		return "combo=" + COMBAT.combo(nowMs());
	}

	public static void worldChanged(boolean inWorld) {
		if (!inWorld) {
			worldJoinedAt = -1;
		} else if (worldJoinedAt < 0) {
			worldJoinedAt = nowMs();
		}
		COMBAT.reset();
		com.flintclient.client.control.feature.fight.FightLog.SHARED.worldChanged(nowMs());
		com.flintclient.client.control.feature.lag.LagSource.SHARED.worldChanged(nowMs());
		// Toggle Sprint and Sneak stay latched through a world change (a portal, a respawn, a proxy moving you from the lobby to a
		// duel): only a tap of the key, or the module turned off, lets go.
		SPEED.reset();
		SERVER_TICKS.reset();
		CAMERA_DISTANCE.reset();
		AUTO_HIDE.reset();
	}
}
