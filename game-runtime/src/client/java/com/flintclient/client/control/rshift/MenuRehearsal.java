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
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Readies the first opening of Flint's screens out of sight: the Right Shift menu ({@link FlintMenu}, on Home), the HUD page and
 * Flint's pause screen in a world, and the Right Shift menu on the title screen. Their first opening made everything they draw
 * on the spot, between the key and the first frame (QA R20, 26.2: 40 to 70 ms more than later openings; 12-21, 26.4.1 and
 * 1.8.9: the menu's first frame 90 to 185 ms from the title): the font sets of their text sizes (about 10 ms each, files read and
 * every glyph loaded on the render thread; on 1.8.9 each glyph rasterised), the shapes of the mask atlas (which the world join
 * releases), the vanilla pause menu's classes and Flint's own code run for the first time.
 *
 * <p>On the title screen once it has been calm for a while, and after a world is joined (and again after anything that drops
 * what was made: another world, a GUI scale change, a window resize), each screen is built out of sight one small step per frame:
 * its font sets prepared on workers (two at a time) and then made one a frame, its layout, and a paint into a silent frame
 * ({@link Frame#silent}: nothing reaches the screen) spread over frames, a slice of its nodes at a time sized to a 0.5 ms budget.
 * Nothing heavy is made inside a layout or a paint step: a shape the atlas hasn't got is rasterised on Flint's warm-up thread
 * ({@link MaskAtlas#deferMissing}) and added a few at a time in later steps ({@link MaskAtlas#adoptPrepared}), and text in a font
 * that isn't made yet is left unmeasured ({@link Services#deferFonts}): its font is prepared on a worker and made in a step of its
 * own, then the screen is laid out or painted again, until it finds everything made. Nothing of a readied screen is kept but what
 * it made: the real opening builds its own as always, and looks exactly the same.
 *
 * <p>It never costs the game a frame (QA R21: the readying added 20-60 ms frames in the seconds after a join): it begins only
 * once the frames have been calm for a while (after a join, the world's first chunks built and uploaded), a step runs only on a
 * frame that follows a calm one, never two frames in a row, and a font set is only ever made once its preparation has finished
 * (never read on the render thread, never waited for). A step that fails stops the readying for the session (the openings then
 * make what they need, as before). Render thread, from the HUD's frame in a world and from the title screen's.
 */
public final class MenuRehearsal {
	/** Render-thread time a step aims at in one frame (less when the game's own frames are already long). */
	private static final long STEP_BUDGET_NANOS = 500_000L;
	/** A frame plus a step stays under this ({@link #budget}). */
	private static final long FRAME_CEILING_NANOS = 7_000_000L;
	/** After a world is joined, nothing is readied before this. */
	private static final long JOIN_DELAY_NANOS = 3_000_000_000L;
	/** The frames must then have been calm this long in a row (the world's first chunks built and uploaded). */
	private static final long SETTLE_NANOS = 1_500_000_000L;
	/** On the title screen nothing is readied before this after it showed (its own first frames, the live background's start). */
	private static final long TITLE_DELAY_NANOS = 1_500_000_000L;
	/** ... and the title's frames must then have been calm this long in a row. */
	private static final long TITLE_SETTLE_NANOS = 750_000_000L;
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
	/** At most this many layouts of a screen while its text keeps asking for fonts not made yet (one that never is can't loop). */
	private static final int MAX_LAYOUTS = 3;
	/** Nodes in the first slice of a paint (the slices then follow what the last one cost). */
	private static final int FIRST_SLICE = 2;
	/** A step that took longer than this logs a line. */
	private static final long LOG_NANOS = 4_000_000L;

	/** The screens, in the order they are readied: the Right Shift menu first (it is what the key opens). */
	private static final int MENU = 0;
	private static final int HUD_PAGE = 1;
	private static final int PAUSE = 2;
	private static final String[] NAMES = {"the Right Shift menu", "the HUD page", "the pause screen"};

	private enum Step {
		WAIT, VANILLA, VANILLA_INIT, BUILD, OPEN, FONTS, LAYOUT, BACKDROP, PAINT, ADOPT, NEXT, DONE
	}

	/** Where the readying runs now: on the title screen (the menu only), or in a world. */
	private enum Where {
		NONE, TITLE, WORLD
	}

	private static boolean failed;
	private static boolean constructing;
	private static Where where = Where.NONE;
	private static int generation = Integer.MIN_VALUE;
	/** The window's size when the readying began: a resize (F11) changes the menu's scale, and with it its fonts and shapes. */
	private static int windowW;
	private static int windowH;
	private static long since;
	private static Step step = Step.DONE;
	/** Which screen: {@link #MENU}, {@link #HUD_PAGE} or {@link #PAUSE}. */
	private static int screenIndex;
	private static @Nullable KitScreen screen;
	private static @Nullable Object vanilla;
	/** Built and not yet opened out of sight (the two are a step each, so each frame does less). */
	private static @Nullable KitScreen built;
	private static List<FontRef> fonts = new ArrayList<>();
	private static long fontsSince;
	/** The step the font steps go back to once every font asked for is made. */
	private static Step afterFonts = Step.LAYOUT;
	private static int layouts;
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
	/** Steps over 1 and 2 ms (with {@link #overLog}'s 4 ms: the step-length spread the summary logs). */
	private static int over1;
	private static int over2;
	/** What a step spent its time on ({@code ui.kit.OpenCost}), read before it for the line a long step logs. */
	private static final long[] COST_BEFORE = com.flintclient.client.ui.kit.OpenCost.counters();
	private static int busyFrames;
	private static int shapes;
	private static int slices;
	private static int fontsMade;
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
	 * The fonts the kit's type ramp ({@code DsType}) is drawn in at {@code unitScale} pixels per unit, each as its text is
	 * measured there ({@code TextLine}: the face at its size in pixels for a half-step scale), with their dark-ink twins on a
	 * light theme (where most text is dark ink): what a kit screen at that scale makes for its text first. None with Minecraft's
	 * font. Render thread.
	 */
	static List<FontRef> kitFonts(float unitScale) {
		List<FontRef> out = new ArrayList<>();
		if (com.flintclient.client.render.UiFont.minecraft()) {
			return out;
		}
		boolean light = com.flintclient.client.ui.kit.ds.DsTheme.light();
		for (com.flintclient.client.render.FontFace face : com.flintclient.client.ui.kit.ds.DsType.ALL) {
			FontRef font = com.flintclient.client.render.TextLine.fontAt(face, unitScale);
			if (font != null && !out.contains(font)) {
				out.add(font);
			}
			FontRef dark = font == null || !light ? null : font.dark();
			if (dark != null && dark != font && !out.contains(dark)) {
				out.add(dark);
			}
		}
		return out;
	}

	/**
	 * Every frame (from the frame-time hook), screens and world alike: with a world and its player there and a screen shown
	 * before the world's first HUD frame (its loading screen), what a first run costs most is run there, out of the world's
	 * frames: Minecraft's pause menu set up (kept for {@link #frame}'s pause screen), the HUD page and the Right Shift menu built,
	 * set up and laid out (thrown away; what they made stays). Never throws.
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
	private static void runAhead(String place) {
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
				FlintLog.LOGGER.info("Flint: the pause menu, the HUD page and the Right Shift menu set up ahead {} in {} ms (the longest {} ms)",
					place, millis(aheadNanos), millis(aheadLongest));
				return;
			}
			try {
				aheadPiece(piece);
			} catch (RuntimeException | LinkageError e) {
				// That piece is left to the readying in the world, as before; the others still run.
				FlintLog.LOGGER.info("Flint: setting up ahead {}: piece {} failed ({}); the readying in the world does it", place, piece,
					e.toString());
			}
			long took = System.nanoTime() - began;
			aheadNanos += took;
			aheadLongest = Math.max(aheadLongest, took);
		}
	}

	/** One piece of {@link #loadingFrame}: 0 the pause menu, 1 the HUD page, 2 the Right Shift menu. */
	private static void aheadPiece(int piece) {
		constructing = true;
		try {
			switch (piece) {
				case 0 -> aheadVanilla = PauseHost.rehearsalVanilla(true);
				case 1 -> {
					if (RightShiftMenu.old()) {
						// The Old Right Shift menu (1.0.8): its HUD page is what Right Shift opens in a world.
						ClassicHudScreen page = new ClassicHudScreen(null);
						page.rehearsed();
						page.rehearseOpen();
					} else {
						HudPageScreen page = new HudPageScreen(null);
						page.rehearsed();
						page.rehearseOpen();
					}
				}
				default -> {
					if (Services.readyWindowAhead() && RightShiftMenu.old()) {
						// The Old Right Shift menu's window (1.0.8), readied the same way.
						ModMenuScreen window = new ModMenuScreen(null);
						window.rehearsed();
						window.rehearseOpen();
						if (!window.rehearsalBroken()) {
							window.rehearseLayout();
						}
					} else if (Services.readyWindowAhead()) {
						// Built, set up and laid out: its fonts are made here (a longer loading frame costs the world nothing), so a
						// Right Shift the moment the world shows finds them.
						FlintMenu menu = new FlintMenu(null);
						menu.rehearsed();
						menu.rehearseOpen();
						if (!menu.rehearsalBroken()) {
							menu.rehearseLayout();
						}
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
		tick(frame, Where.WORLD, HostScreen.current() == null);
	}

	/**
	 * Once a frame, from the end of the open screen's drawing ({@code screen}, on the frame {@code frame}): on the title screen,
	 * one step of readying the Right Shift menu when one is due and the title's frames are calm, so its first opening from the
	 * title finds its fonts and shapes made. Nothing on any other screen. Never throws.
	 */
	public static void screenDrawn(@Nullable Object screen, Frame frame) {
		if (failed || screen == null) {
			return;
		}
		try {
			if (!"title".equals(Services.menuPlace()) || Services.connected()) {
				return;
			}
		} catch (RuntimeException | LinkageError e) {
			return;
		}
		tick(frame, Where.TITLE, true);
	}

	/** One frame where the readying runs: a step when one is due ({@code free}: no screen over it). */
	private static void tick(Frame frame, Where here, boolean free) {
		long now = System.nanoTime();
		if (where != here) {
			// From the title into a world or back: its frames start counting afresh, and everything is to be readied there.
			where = here;
			lastFrameAt = 0;
			typical = 0;
			generation = Integer.MIN_VALUE;
		}
		boolean calm = noteFrame(now);
		MaskAtlas atlas = MaskAtlas.get();
		int w = Frame.drawWidth();
		int h = Frame.drawHeight();
		if (atlas.generation() != generation || w != windowW || h != windowH) {
			// A world joined (the atlas was released), the GUI scale changed or the window was resized: everything is to be readied
			// again (once the frames are calm: a resize gives a few long ones).
			generation = atlas.generation();
			windowW = w;
			windowH = h;
			restart();
		}
		if (step == Step.DONE || !free) {
			return;
		}
		if (step == Step.WAIT) {
			boolean title = where == Where.TITLE;
			if (now - since < (title ? TITLE_DELAY_NANOS : JOIN_DELAY_NANOS)) {
				return;
			}
			boolean settled = calmSince != 0 && now - calmSince >= (title ? TITLE_SETTLE_NANOS : SETTLE_NANOS);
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
		Services.deferFonts(true);
		com.flintclient.client.ui.kit.OpenCost.snapshot(COST_BEFORE);
		try {
			run(frame, atlas, now);
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			screen = null;
			built = null;
			vanilla = null;
			FlintLog.LOGGER.warn("Flint: readying the menus out of sight failed; they make what they need when first opened", e);
		} finally {
			Services.deferFonts(false);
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
		over1 += took > 1_000_000L ? 1 : 0;
		over2 += took > 2_000_000L ? 1 : 0;
		if (Services.fontsMadeUnprepared() != unpreparedBefore) {
			FlintLog.LOGGER.info("Flint: readying the menus: step {} of screen {} made the font {} without its preparation ({} ms)", running,
				runningScreen, Services.lastFontMadeUnprepared(), millis(took));
		} else if (took > LOG_NANOS) {
			overLog++;
			String spent = com.flintclient.client.ui.kit.OpenCost.since(COST_BEFORE);
			FlintLog.LOGGER.info("Flint: readying the menus: step {} of screen {} took {} ms{}", running, runningScreen, millis(took),
				spent.isEmpty() ? "" : " (" + spent + ")");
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

	/** The first screen to ready where the readying runs now ({@code > PAUSE}: none). */
	private static int firstScreen() {
		if (Services.readyWindowAhead()) {
			return MENU;
		}
		// This engine doesn't ready the menu out of sight: on the title nothing, in a world the HUD page first.
		return where == Where.TITLE ? PAUSE + 1 : HUD_PAGE;
	}

	private static void restart() {
		step = Step.WAIT;
		since = System.nanoTime();
		calmSince = 0;
		rest = 0;
		screenIndex = firstScreen();
		screen = null;
		built = null;
		vanilla = null;
		fonts = new ArrayList<>();
		Services.takeDeferredFonts();
		steps = 0;
		longest = 0;
		overLog = 0;
		over1 = 0;
		over2 = 0;
		busyFrames = 0;
		shapes = 0;
		slices = 0;
		fontsMade = 0;
		begunAt = since;
		firstStepAt = 0;
		if (screenIndex > PAUSE) {
			step = Step.DONE;
			return;
		}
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
				step = screenIndex == PAUSE ? Step.VANILLA : Step.BUILD;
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
						case MENU -> {
							if (RightShiftMenu.old()) {
								// The Old Right Shift menu's window (1.0.8).
								ModMenuScreen window = new ModMenuScreen(null);
								window.rehearsed();
								yield window;
							}
							FlintMenu menu = new FlintMenu(null);
							menu.rehearsed();
							yield menu;
						}
						case HUD_PAGE -> {
							if (RightShiftMenu.old()) {
								// The Old Right Shift menu's HUD page (1.0.8), what Right Shift opens in a world.
								ClassicHudScreen page = new ClassicHudScreen(null);
								page.rehearsed();
								yield page;
							}
							HudPageScreen page = new HudPageScreen(null);
							page.rehearsed();
							yield page;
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
				// page's editor has a size of its own. What else its text turns out to need is asked for as it is laid out and
				// painted (Services.deferFonts) and made in these steps too.
				if (opening instanceof com.flintclient.client.ui.kit.ds.DsScreen) {
					// The kit's ramp at the screen's own scale (a half step at most window heights: the faces at their size in pixels).
					fonts = kitFonts(opening.unitScale());
				} else {
					fonts = new ArrayList<>(MenuStyle.fontsAt(opening.uiScale()));
				}
				if (screenIndex == HUD_PAGE) {
					fonts.add(com.flintclient.client.control.editor.HudEditor.REASON_FACE.forScale(opening.uiScale()));
					// The HUD's own scaled faces it draws at its scale (and their dark-ink twins) are asked for as its text is laid out
					// and painted (Services.deferFonts: TextLine, DigitRun), so painting it never makes one on the spot (8-11 ms each,
					// seen on 26.4.1). Every scaled face made so far was prepared and made here before: about 100 font sets at the page's
					// scale, most never drawn (QA 12-22: 106 a readying, 1-4 ms each on 1.21.11).
				}
				Services.prepareSomeFonts(fonts, FONTS_AT_ONCE);
				fontsSince = now;
				afterFonts = Step.LAYOUT;
				layouts = 0;
				step = Step.FONTS;
			}
			case FONTS -> {
				// One font set a frame, each found prepared (files, faces and glyphs read on a worker); a few prepared at a time.
				Services.prepareSomeFonts(fonts, FONTS_AT_ONCE);
				int unmadeBefore = fontsUnmade();
				int left = Services.makeNextFont(fonts);
				if (left < unmadeBefore) {
					fontsMade++;
				}
				if (left == 0 && !Services.fontsPending()) {
					step = afterFonts;
				} else if (now - fontsSince > FONT_WAIT_NANOS) {
					// Never made here unprepared (a 10-20 ms frame): the screen's first opening makes it, as before.
					FlintLog.LOGGER.info("Flint: readying the menus: screen {}'s fonts weren't prepared in {} s; it is left for its first opening",
						screenIndex, FONT_WAIT_NANOS / 1_000_000_000L);
					step = Step.NEXT;
				}
			}
			case LAYOUT -> {
				screen().rehearseLayout();
				layouts++;
				if (layouts < MAX_LAYOUTS && fontsAsked(now, Step.LAYOUT)) {
					// Its text asked for fonts not made yet: made first, then laid out again with them.
					return;
				}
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
					String slowest = KitScreen.rehearsalSlowestNode();
					FlintLog.LOGGER.info("Flint: readying the menus: paint slice of screen {} (nodes {} to {} of {}) took {} ms{}", screenIndex,
						sliceAt, sliceAt + drawn, nodes, millis(took), slowest.isEmpty() ? "" : " (the slowest node " + slowest + ")");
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
					// The whole screen drawn once more: again after what it asked for is in (fonts made, shapes added), until it asks
					// for nothing new.
					sweeps++;
					sliceAt = 0;
					boolean more = sweepShapes > 0 || atlas.pendingAhead();
					sweepShapes = 0;
					if (sweeps >= MAX_SWEEPS) {
						step = Step.NEXT;
					} else if (!fontsAsked(now, more ? Step.ADOPT : Step.PAINT)) {
						step = more ? Step.ADOPT : Step.NEXT;
					}
				}
			}
			case ADOPT -> {
				// Shapes made on the warm-up thread (and block pictures made on workers) into the atlas, a few a frame (an atlas
				// texture made anew, as it grows, ends the step: its upload is the step's own).
				int left = atlas.adoptPrepared(budget());
				if (left == 0) {
					step = Step.PAINT;
				}
			}
			case NEXT -> {
				screen = null;
				built = null;
				vanilla = null;
				fonts = new ArrayList<>();
				Services.takeDeferredFonts();
				screenIndex = where == Where.TITLE ? PAUSE + 1 : screenIndex + 1;
				if (screenIndex > PAUSE) {
					step = Step.DONE;
					String readied = where == Where.TITLE ? "the Right Shift menu readied out of sight on the title screen " + (firstStepAt - begunAt)
						/ 1_000_000L + " ms after it showed" : (Services.readyWindowAhead() ? NAMES[MENU] + ", " : "") + NAMES[HUD_PAGE] + " and "
						+ NAMES[PAUSE] + " readied out of sight " + (firstStepAt - begunAt) / 1_000_000L + " ms after the join";
					FlintLog.LOGGER.info("Flint: {}, in {} ms ({} steps, {} paint slices, the longest {} ms ({}), {} over 1 ms, {} over 2 ms, {} over {} ms; "
						+ "{} busy frames skipped; {} shapes made ahead, {} fonts made)", readied, (now - firstStepAt) / 1_000_000L, steps + 1, slices,
						millis(longest), longestStep, over1, over2, overLog, LOG_NANOS / 1_000_000L, busyFrames, shapes, fontsMade);
				} else {
					step = screenIndex == PAUSE ? Step.VANILLA : Step.BUILD;
				}
			}
			default -> {
			}
		}
	}

	/** How many of {@link #fonts} aren't made yet (for the count of fonts made). */
	private static int fontsUnmade() {
		int unmade = 0;
		for (FontRef font : fonts) {
			if (Services.fontUnmade(font)) {
				unmade++;
			}
		}
		return unmade;
	}

	/**
	 * Whether the step just run asked for fonts that aren't made yet (text left unmeasured, {@link Services#deferFonts}): then
	 * they are prepared on workers and the font steps come next, back to {@code then} once all are made.
	 */
	private static boolean fontsAsked(long now, Step then) {
		List<FontRef> asked = Services.takeDeferredFonts();
		for (FontRef font : asked) {
			if (!fonts.contains(font)) {
				fonts.add(font);
			}
		}
		if (asked.isEmpty() && !Services.fontsPending()) {
			return false;
		}
		Services.prepareSomeFonts(fonts, FONTS_AT_ONCE);
		fontsSince = now;
		afterFonts = then;
		step = Step.FONTS;
		return true;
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
