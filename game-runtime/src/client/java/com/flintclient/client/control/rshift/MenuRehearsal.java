package com.flintclient.client.control.rshift;

import com.flintclient.client.FlintLog;
import com.flintclient.client.platform.FontRef;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.HostScreen;
import com.flintclient.client.platform.PauseHost;
import com.flintclient.client.platform.Services;
import com.flintclient.client.render.MaskAtlas;
import com.flintclient.client.ui.FlintFrame;
import com.flintclient.client.ui.kit.KitScreen;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Readies the first opening of Flint's screens in a world out of sight: the HUD page Right Shift opens, the Right Shift window on
 * its mod grid, and Flint's pause screen. Their first opening after a world was joined made everything they draw on the spot,
 * between the key and the first frame (QA R20, 26.2: 40 to 70 ms more than later openings): the font sets of their text sizes
 * (about 10 ms each, files read and every glyph loaded on the render thread), the shapes of the mask atlas (which the world
 * join releases), the vanilla pause menu's classes and Flint's own code run for the first time.
 *
 * <p>After the world is joined (and again after anything that drops what was made: another world, a GUI scale change), with no
 * screen open, each screen is built out of sight one small step per frame: its font sets prepared on workers (two at a time) and
 * then made one a frame, its layout, and a paint into a silent frame ({@link Frame#silent}: nothing reaches the screen) spread
 * over frames, a slice of its nodes at a time sized to a 2 ms budget, during which shapes the atlas hasn't got are rasterised on
 * Flint's warm-up thread ({@link MaskAtlas#deferMissing}) and added a few at a time in later frames
 * ({@link MaskAtlas#adoptPrepared}); then painted again until it finds everything made. Nothing of a readied screen is kept but
 * what it made: the real opening builds its own as always, and looks exactly the same.
 *
 * <p>It never costs the game a frame (QA R21: the readying added 20-60 ms frames in the seconds after a join): it begins only
 * once the frames have been calm for a while after the join (the world's first chunks built and uploaded), a step runs only on a
 * frame that follows a calm one, never two frames in a row, and a font set is only ever made once its preparation has finished
 * (never read on the render thread, never waited for). A step that fails stops the readying for the session (the openings then
 * make what they need, as before). Render thread, from the HUD's frame.
 */
public final class MenuRehearsal {
	/** Render-thread time a step aims at in one frame (less when the game's own frames are already long). */
	private static final long STEP_BUDGET_NANOS = 2_000_000L;
	/** A frame plus a step stays under this ({@link #budget}). */
	private static final long FRAME_CEILING_NANOS = 7_000_000L;
	/** After a world is joined, nothing is readied before this. */
	private static final long JOIN_DELAY_NANOS = 3_000_000_000L;
	/** The frames must then have been calm this long in a row (the world's first chunks built and uploaded). */
	private static final long SETTLE_NANOS = 1_500_000_000L;
	/** Past this after the join, steps begin on calm frames even if the frames never stayed calm that long (a busy server). */
	private static final long SETTLE_LIMIT_NANOS = 15_000_000_000L;
	/**
	 * A font not prepared by then is never made here: the screen is left for its first opening, which makes it as before. Long:
	 * the game's workers that prepare fonts are busy with the world's first chunks for seconds after a join.
	 */
	private static final long FONT_WAIT_NANOS = 30_000_000_000L;
	/** Fonts prepared at once on the game's workers (the workers build the world's chunks too). */
	private static final int FONTS_AT_ONCE = 2;
	/** At most this many paints of a screen while new shapes keep appearing (block pictures come eight at a time). */
	private static final int MAX_SWEEPS = 8;
	/** Nodes in the first slice of a paint (the slices then follow what the last one cost). */
	private static final int FIRST_SLICE = 2;
	/** A step that took longer than this logs a line. */
	private static final long LOG_NANOS = 4_000_000L;

	private enum Step {
		WAIT, VANILLA, VANILLA_INIT, BUILD, OPEN, FONTS, LAYOUT, BACKDROP, PAINT, ADOPT, NEXT, DONE
	}

	private static boolean failed;
	private static boolean constructing;
	private static int generation = Integer.MIN_VALUE;
	private static long since;
	private static Step step = Step.DONE;
	/** Which screen: 0 the HUD page, 1 the Right Shift window (mod grid), 2 the pause screen. */
	private static int screenIndex;
	private static @Nullable KitScreen screen;
	private static @Nullable Object vanilla;
	/** Built and not yet opened out of sight (the two are a step each, so each frame does less). */
	private static @Nullable KitScreen built;
	private static List<FontRef> fonts = List.of();
	private static long fontsSince;
	/** The paint in slices: the next node to draw, how many a slice draws, the paints done, the shapes this paint asked for. */
	private static int sliceAt;
	private static int sliceSize = FIRST_SLICE;
	private static int sweeps;
	private static int sweepShapes;
	private static boolean classesAsked;
	/**
	 * Ahead of a world's first frame, on its loading screen (QA R22: the vanilla pause set-up's first run, 13 ms, and the mod
	 * grid's first build, 8 ms, were single steps after the join): armed while no world is there, one piece a loading frame,
	 * off at the world's first HUD frame. What it runs is thrown away (the pause menu is kept for the readying to build over).
	 */
	private static boolean aheadArmed;
	private static int aheadStep;
	private static @Nullable Object aheadVanilla;
	private static long aheadNanos;
	private static long aheadLongest;
	// The game's frames: when the last one began, a typical one's length, since when they have been calm (0: the last wasn't).
	private static long lastFrameAt;
	private static long typical;
	private static long calmSince;
	/** Frames to leave out before the next step. */
	private static int rest;
	// What the log line at the end says.
	private static int steps;
	private static long longest;
	private static String longestStep = "";
	private static int overLog;
	private static int busyFrames;
	private static int shapes;
	private static int slices;
	private static long begunAt;
	private static long firstStepAt;

	private MenuRehearsal() {
	}

	/** True while a screen is being constructed out of sight: its constructor then records nothing (the menu hint stays). */
	static boolean constructing() {
		return constructing;
	}

	/**
	 * The title screen's warm-up ({@link ModMenuScreen#warmUp}) loads the pause screen's classes too, so a world's join never
	 * shares its first seconds with that loading. Render thread.
	 */
	static void pauseClassesQueued() {
		classesAsked = true;
	}

	/**
	 * What the pause screen's first opening loaded on the render thread: the account's skin lookup, the platform's classes
	 * (loaded, never initialised: no static code runs) and the look-up of Replay Mod's library. On the warm-up thread.
	 */
	static void loadPauseClasses() {
		try {
			com.flintclient.client.ClassWarmer.load(MenuRehearsal.class, List.of("com/flintclient/client/module/account/",
				"com/flintclient/client/platform/", "com/flintclient/client/ui/widget/"));
			PauseHost.warmUp();
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.debug("Flint: couldn't load the pause screen's classes ahead", e);
		}
	}

	/**
	 * Every frame (from the frame-time hook), screens and world alike: with a world and its player there and a screen shown
	 * before the world's first HUD frame (its loading screen), what a first run costs most is run there, out of the world's
	 * frames: Minecraft's pause menu set up (kept for {@link #frame}'s pause screen), the HUD page and the mod grid built and
	 * set up (thrown away). Never throws.
	 */
	public static void loadingFrame() {
		if (failed) {
			return;
		}
		try {
			if (!Services.worldAndPlayer()) {
				if (!aheadArmed) {
					aheadArmed = true;
					aheadStep = 0;
					aheadNanos = 0;
					aheadLongest = 0;
				}
				aheadVanilla = null;
				return;
			}
			if (aheadArmed && HostScreen.current() != null) {
				runAhead("on the loading screen");
			}
		} catch (RuntimeException | LinkageError e) {
			aheadArmed = false;
			aheadVanilla = null;
			FlintLog.LOGGER.info("Flint: couldn't set the menus up ahead on the loading screen ({})", e.toString());
		}
	}

	/**
	 * From the end of every screen change ({@code PerformanceCore.onScreenSet}): when the loading screen of a world just joined
	 * closes before {@link #loadingFrame} found a frame for the set-ups ahead (QA R22, 1.21.11: the loading screen closes on the
	 * tick the player is made, so no frame has both), they run here, before the world's first frame. Never throws.
	 */
	public static void screenSet(@Nullable Object current, boolean levelLoaded) {
		if (failed || !aheadArmed || current != null || !levelLoaded) {
			return;
		}
		try {
			if (Services.worldAndPlayer()) {
				runAhead("as the loading screen closed");
			}
		} catch (RuntimeException | LinkageError e) {
			aheadArmed = false;
			aheadVanilla = null;
			FlintLog.LOGGER.info("Flint: couldn't set the menus up ahead as the loading screen closed ({})", e.toString());
		}
	}

	/** Every set-up ahead not yet run, now ({@code where}: for the log line); the narrator on: none. */
	private static void runAhead(String where) {
		if (HostScreen.hostNarrating()) {
			// A screen set up out of sight would be read out.
			aheadArmed = false;
			return;
		}
		// All of it at once: the loading screen may show only a few more frames (QA R22, 26.2: one), and a longer frame there
		// costs the world nothing.
		while (aheadArmed) {
			long began = System.nanoTime();
			int piece = aheadStep++;
			if (piece > 2) {
				aheadArmed = false;
				FlintLog.LOGGER.info("Flint: the pause menu, the HUD page and the mod grid set up ahead {} in {} ms (the longest {} ms)", where,
					millis(aheadNanos), millis(aheadLongest));
				return;
			}
			try {
				aheadPiece(piece);
			} catch (RuntimeException | LinkageError e) {
				// That piece is left to the readying in the world, as before; the others still run.
				FlintLog.LOGGER.info("Flint: setting up ahead {}: piece {} failed ({}); the readying in the world does it", where, piece,
					e.toString());
			}
			long took = System.nanoTime() - began;
			aheadNanos += took;
			aheadLongest = Math.max(aheadLongest, took);
		}
	}

	/** One piece of {@link #loadingFrame}: 0 the pause menu, 1 the HUD page, 2 the mod grid. */
	private static void aheadPiece(int piece) {
		constructing = true;
		try {
			switch (piece) {
				case 0 -> aheadVanilla = PauseHost.rehearsalVanilla(true);
				case 1 -> {
					HudPageScreen page = new HudPageScreen(null);
					page.rehearsed();
					page.rehearseOpen();
				}
				default -> {
					if (Services.readyWindowAhead()) {
						ModMenuScreen window = new ModMenuScreen(null);
						window.rehearsed();
						window.rehearseOpen();
					}
				}
			}
		} finally {
			constructing = false;
		}
	}

	/**
	 * Once a frame, from the HUD's drawing in a world (after the HUD drew), on the frame {@code frame}: one step of readying when
	 * one is due, no screen is open and the game's frames are calm. Never throws.
	 */
	public static void frame(Frame frame) {
		if (failed) {
			return;
		}
		if (aheadArmed) {
			// The world's first HUD frame: nothing more is set up ahead (the loading screen is gone).
			aheadArmed = false;
			FlintLog.LOGGER.info("Flint: the world's first frame came after {} of the 3 set-ups ahead on the loading screen ({} ms)",
				Math.min(aheadStep, 3), millis(aheadNanos));
		}
		long now = System.nanoTime();
		boolean calm = noteFrame(now);
		MaskAtlas atlas = MaskAtlas.get();
		if (atlas.generation() != generation) {
			// A world joined (the atlas was released) or the GUI scale changed: everything is to be readied again.
			generation = atlas.generation();
			restart();
		}
		if (step == Step.DONE || HostScreen.current() != null) {
			return;
		}
		if (step == Step.WAIT) {
			if (now - since < JOIN_DELAY_NANOS) {
				return;
			}
			boolean settled = calmSince != 0 && now - calmSince >= SETTLE_NANOS;
			if (!settled && now - since < SETTLE_LIMIT_NANOS) {
				return;
			}
		}
		if (!calm) {
			busyFrames++;
			return;
		}
		if (rest > 0) {
			rest--;
			return;
		}
		if (firstStepAt == 0) {
			firstStepAt = now;
		}
		Step running = step;
		int runningScreen = screenIndex;
		int unpreparedBefore = Services.fontsMadeUnprepared();
		// The menu's see-through state (the Right Shift window sets it as it draws, and other screens' greys follow it): put back
		// after the step, so a readied window never changes how anything else looks.
		float seeThrough = MenuStyle.seeThrough();
		FlintFrame.begin(frame.target());
		Frame.silent(true);
		atlas.deferMissing(true);
		try {
			run(frame, atlas, now);
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			screen = null;
			built = null;
			vanilla = null;
			FlintLog.LOGGER.warn("Flint: readying the menus out of sight failed; they make what they need when first opened", e);
		} finally {
			atlas.deferMissing(false);
			Frame.silent(false);
			FlintFrame.end();
			MenuStyle.useSeeThrough(seeThrough, false);
			MenuStyle.endSeeThrough();
		}
		long took = System.nanoTime() - now;
		steps++;
		// Never two steps in a row; after one over its budget, a few frames off.
		rest = took > 2 * budget() ? 8 : 1;
		if (took > longest) {
			longest = took;
			longestStep = running + " " + runningScreen;
		}
		if (Services.fontsMadeUnprepared() != unpreparedBefore) {
			FlintLog.LOGGER.info("Flint: readying the menus: step {} of screen {} made the font {} without its preparation ({} ms)", running,
				runningScreen, Services.lastFontMadeUnprepared(), millis(took));
		} else if (took > LOG_NANOS) {
			overLog++;
			FlintLog.LOGGER.info("Flint: readying the menus: step {} of screen {} took {} ms", running, runningScreen, millis(took));
		}
	}

	/**
	 * Counts the frame that began at {@code now}: calm when it came about as soon after the last as frames usually do (a world
	 * still building and uploading its chunks gives long and uneven frames). Every call, readying or not.
	 */
	private static boolean noteFrame(long now) {
		long interval = lastFrameAt == 0 ? 0 : now - lastFrameAt;
		lastFrameAt = now;
		if (interval <= 0 || interval > 1_000_000_000L) {
			// The first frame, or the first after the HUD wasn't drawn for a while (a loading screen, F1).
			calmSince = 0;
			return false;
		}
		if (typical == 0) {
			typical = interval;
		}
		boolean calm = interval <= typical + typical / 2 + 1_000_000L;
		// A typical frame follows the usual ones; one long frame barely moves it.
		typical += (Math.min(interval, 2 * typical) - typical) / 16;
		if (!calm) {
			calmSince = 0;
		} else if (calmSince == 0) {
			calmSince = now;
		}
		return calm;
	}

	/** A step's share of a frame: {@link #STEP_BUDGET_NANOS}, less when the game's frames are long, at least 0.5 ms. */
	private static long budget() {
		return Math.max(500_000L, Math.min(STEP_BUDGET_NANOS, FRAME_CEILING_NANOS - typical));
	}

	private static void restart() {
		step = Step.WAIT;
		since = System.nanoTime();
		calmSince = 0;
		rest = 0;
		screenIndex = 0;
		screen = null;
		built = null;
		vanilla = null;
		steps = 0;
		longest = 0;
		overLog = 0;
		busyFrames = 0;
		shapes = 0;
		slices = 0;
		begunAt = since;
		firstStepAt = 0;
		if (!classesAsked) {
			// Not loaded at the title screen (it didn't show): now, on the warm-up thread.
			classesAsked = true;
			Services.warmUp(MenuRehearsal::loadPauseClasses);
		}
	}

	private static void run(Frame frame, MaskAtlas atlas, long now) {
		switch (step) {
			case WAIT -> {
				if (HostScreen.hostNarrating()) {
					// A screen set up out of sight would be read out.
					step = Step.DONE;
					FlintLog.LOGGER.info("Flint: the narrator is on, so the menus aren't readied out of sight");
					return;
				}
				step = screenIndex == 2 ? Step.VANILLA : Step.BUILD;
			}
			case VANILLA -> {
				Object ahead = aheadVanilla;
				aheadVanilla = null;
				if (ahead != null) {
					// Set up on the loading screen (loadingFrame): no vanilla set-up in the world's frames.
					vanilla = ahead;
					step = Step.BUILD;
					return;
				}
				vanilla = PauseHost.rehearsalVanilla(false);
				step = vanilla == null ? Step.NEXT : Step.VANILLA_INIT;
			}
			case VANILLA_INIT -> {
				Object made = vanilla;
				vanilla = made == null ? null : PauseHost.rehearsalPrepare(made);
				step = vanilla == null ? Step.NEXT : Step.BUILD;
			}
			case BUILD -> {
				constructing = true;
				try {
					built = switch (screenIndex) {
						case 0 -> {
							HudPageScreen page = new HudPageScreen(null);
							page.rehearsed();
							yield page;
						}
						case 1 -> {
							ModMenuScreen window = new ModMenuScreen(null);
							window.rehearsed();
							yield window;
						}
						default -> {
							Object over = vanilla;
							if (over == null) {
								throw new IllegalStateException("no pause menu to ready over");
							}
							FlintPauseScreen pause = new FlintPauseScreen(over);
							pause.rehearsed();
							yield pause;
						}
					};
				} finally {
					constructing = false;
				}
				step = Step.OPEN;
			}
			case OPEN -> {
				KitScreen opening = built;
				built = null;
				if (opening == null) {
					step = Step.NEXT;
					return;
				}
				opening.rehearseOpen();
				if (opening.rehearsalBroken()) {
					step = Step.NEXT;
					return;
				}
				screen = opening;
				// The style now is this screen's (its interface scale applied it): its text's fonts, prepared on workers; the HUD
				// page's editor has a size of its own.
				fonts = MenuStyle.fontsAt(opening.uiScale());
				if (screenIndex == 0) {
					fonts.add(com.flintclient.client.control.editor.HudEditor.REASON_FACE.forScale(opening.uiScale()));
				}
				Services.prepareSomeFonts(fonts, FONTS_AT_ONCE);
				fontsSince = now;
				step = Step.FONTS;
			}
			case FONTS -> {
				// One font set a frame, each found prepared (files, faces and glyphs read on a worker); a few prepared at a time.
				Services.prepareSomeFonts(fonts, FONTS_AT_ONCE);
				if (Services.makeNextFont(fonts) == 0) {
					step = Step.LAYOUT;
				} else if (now - fontsSince > FONT_WAIT_NANOS) {
					// Never made here unprepared (a 10-20 ms frame): the screen's first opening makes it, as before.
					FlintLog.LOGGER.info("Flint: readying the menus: screen {}'s fonts weren't prepared in {} s; it is left for its first opening",
						screenIndex, FONT_WAIT_NANOS / 1_000_000_000L);
					step = Step.NEXT;
				}
			}
			case LAYOUT -> {
				screen().rehearseLayout();
				sliceAt = 0;
				sliceSize = FIRST_SLICE;
				sweeps = 0;
				sweepShapes = 0;
				step = Step.BACKDROP;
			}
			case BACKDROP -> {
				KitScreen shown = screen();
				shown.rehearseStyle();
				shown.rehearseBackdrop(frame);
				MenuStyle.endSeeThrough();
				step = Step.PAINT;
			}
			case PAINT -> {
				KitScreen shown = screen();
				// Its own style again (another screen's may have been applied since), then one slice of a silent frame of it.
				shown.rehearseStyle();
				// The backdrop again (cheap now): it sets what the content's colours follow, as each real frame does.
				shown.rehearseBackdrop(frame);
				long began = System.nanoTime();
				int nodes = shown.rehearsePaintSlice(frame, sliceAt, sliceAt + sliceSize);
				long took = System.nanoTime() - began;
				slices++;
				int drawn = Math.max(1, Math.min(sliceSize, nodes - sliceAt));
				if (took > LOG_NANOS) {
					FlintLog.LOGGER.info("Flint: readying the menus: paint slice of screen {} (nodes {} to {} of {}) took {} ms", screenIndex,
						sliceAt, sliceAt + drawn, nodes, millis(took));
				}
				sliceAt += sliceSize;
				// The next slice sized from what a node of this one cost, to half the budget (room for a dearer node), at most
				// twice this one.
				long budget = budget();
				long perNode = Math.max(1L, took / drawn);
				sliceSize = (int) Math.max(1L, Math.min(Math.min(sliceSize * 2L, 1 << 16), budget / 2 / perNode));
				int asked = atlas.deferred();
				sweepShapes += asked;
				shapes += asked;
				if (sliceAt >= nodes) {
					// The whole screen drawn once more: again after what it asked for is in, until it asks for nothing new.
					sweeps++;
					sliceAt = 0;
					boolean more = sweepShapes > 0 || atlas.pendingAhead();
					sweepShapes = 0;
					step = !more || sweeps >= MAX_SWEEPS ? Step.NEXT : Step.ADOPT;
				}
			}
			case ADOPT -> {
				// Shapes made on the warm-up thread (and block pictures made on workers) into the atlas, a few a frame.
				int left = atlas.adoptPrepared(Math.min(1_500_000L, budget()));
				if (left == 0) {
					step = Step.PAINT;
				}
			}
			case NEXT -> {
				screen = null;
				built = null;
				vanilla = null;
				fonts = List.of();
				if (++screenIndex == 1 && !Services.readyWindowAhead()) {
					// This engine readies the mod grid at the title screen instead (Services.readyWindowAhead).
					screenIndex++;
				}
				if (screenIndex > 2) {
					step = Step.DONE;
					FlintLog.LOGGER.info("Flint: the HUD page, the mod grid and the pause screen readied out of sight {} ms after the join, in {} ms "
						+ "({} steps, {} paint slices, the longest {} ms ({}), {} over {} ms; {} busy frames skipped; {} shapes made ahead)",
						(firstStepAt - begunAt) / 1_000_000L, (now - firstStepAt) / 1_000_000L, steps + 1, slices, millis(longest), longestStep,
						overLog, LOG_NANOS / 1_000_000L, busyFrames, shapes);
				} else {
					step = screenIndex == 2 ? Step.VANILLA : Step.BUILD;
				}
			}
			default -> {
			}
		}
	}

	private static KitScreen screen() {
		KitScreen s = screen;
		if (s == null) {
			throw new IllegalStateException("no screen being readied");
		}
		return s;
	}

	private static String millis(long nanos) {
		return String.format(java.util.Locale.ROOT, "%.1f", nanos / 1_000_000.0);
	}
}
