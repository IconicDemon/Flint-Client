package com.flintclient.client.platform;

import com.flintclient.client.render.SharpGui;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Sharp half-step GUI scaling ({@link SharpGui}), the render-thread state every line shares: whether this frame's GUI is drawn
 * into the larger target, and what stays out of it. Flint's own drawing (the Right Shift menu, Flint screens, the HUD) is already
 * placed on whole window pixels at the fraction ({@link Frame#windowGuiRatio}); shrunk with the vanilla GUI it would come out
 * softer, so it is drawn straight onto the window, in order: what the vanilla GUI drew before it is shrunk there first. On the
 * lines that batch the GUI (26.x, 1.21.2 and later) Flint's draws are told apart by their scissor rectangles: a {@link Frame}
 * always draws under one, and every rectangle pushed while a frame draws is noted ({@link #noteScissor}); the lines that draw
 * at once (1.21.1) switch targets where a frame begins and ends ({@link #segments}). Render thread.
 */
public final class GuiSharp {
	/** How many Flint frames are drawing now (nested frames count). */
	private static int flintDepth;
	/** The scissor rectangles Flint drew under this frame (compared by value; a handful a frame). */
	private static final Object[] FLINT_SCISSORS = new Object[64];
	private static int flintScissorCount;
	/** Pipelines (by identity) and whether they draw against the screen ({@link SharpGui#drawsAgainstScreen}). */
	private static final Map<Object, Boolean> AGAINST_SCREEN = new IdentityHashMap<>();
	/** Off for the session after a failure (logged once). */
	private static boolean failed;
	/** A line that draws the GUI at once: told where Flint's frames begin and end. */
	private static Segments segments;

	/** What a line that draws the GUI at once does where a Flint frame begins and ends. */
	public interface Segments {
		/** A Flint frame begins (outermost): what the vanilla GUI drew so far goes onto the window, and Flint draws there. */
		void flintBegins(Object graphics);

		/** The outermost Flint frame ended: the vanilla GUI goes back into the larger target. */
		void flintEnds(Object graphics);
	}

	private GuiSharp() {
	}

	/**
	 * The whole scale to draw the vanilla GUI at this frame, or 0 for no pass: a half-step GUI scale is applied, OpenGL draws
	 * (not VulkanMod), and nothing turned it off.
	 */
	public static int drawScale() {
		if (failed || paused || !SharpGui.enabled()|| !com.flintclient.client.ModConflicts.openGl() || foreignScaleMod()) {
			return 0;
		}
		return SharpGui.drawScale(GuiScaleState.fractional());
	}

	private static Boolean foreignScaleMod;

	/**
	 * Whether another mod sets the GUI scale (Better GUI Scale: Flint's GUI Scale steps aside, {@code ModConflicts.GUI_SCALE}):
	 * that mod draws the GUI its own way, so no pass here at all. Asked once; any fraction it reports counts too.
	 */
	private static boolean foreignScaleMod() {
		Boolean known = foreignScaleMod;
		if (known == null) {
			foreignScaleMod = known = com.flintclient.client.ModConflicts.handledBy(com.flintclient.client.ModConflicts.GUI_SCALE) != null;
		}
		return known || GuiScaleState.foreign() > 0;
	}

	private static boolean paused;

	/** Holds the pass off ({@code true}) or lets it run again: fault-finding and same-session timing (QA's {@code call}). */
	public static void pause(boolean off) {
		paused = off;
	}

	/** {@code -Dflint.sharpGui.timing=true}: the time the pass's own GL work takes on the CPU, logged every 600 frames. */
	private static final boolean TIMING = Boolean.getBoolean("flint.sharpGui.timing");
	private static long timedNanos;
	private static int timedFrames;
	private static int timedSteps;

	/** Adds {@code nanos} spent in the pass's own GL work (a shrink or a clear) to this frame's timing. */
	public static void timed(long nanos) {
		if (TIMING) {
			timedNanos += nanos;
			timedSteps++;
		}
	}

	/** Whether the pass is timed ({@link #timed}). */
	public static boolean timing() {
		return TIMING;
	}

	private static final StringBuilder TRACE = new StringBuilder();
	private static String lastTrace = "";

	/** Timed: notes a run of batched draws (onto the window or into the target), for the log. */
	public static void traceRun(boolean onWindow, Object location, Object scissor, int draws) {
		if (TIMING) {
			TRACE.append(onWindow ? " W" : " B").append(draws);
			if (onWindow) {
				TRACE.append("(").append(location).append(scissor == null ? "" : " clip").append(")");
			}
		}
	}

	/** A GUI frame with the pass ended: logs the average every 600 frames when timed. */
	public static void frameTimed() {
		if (TIMING) {
			lastTrace = TRACE.toString();
			TRACE.setLength(0);
		}
		if (TIMING && ++timedFrames >= 600) {
			com.flintclient.client.FlintLog.LOGGER.info("Flint sharp GUI runs:" + lastTrace);
			com.flintclient.client.FlintLog.LOGGER.info(String.format(java.util.Locale.ROOT,
				"Flint sharp GUI: %.3f ms a frame in its own GL work (%.1f steps a frame, %d frames)", timedNanos / 1e6 / timedFrames,
				(double) timedSteps / timedFrames, timedFrames));
			timedNanos = 0;
			timedFrames = 0;
			timedSteps = 0;
		}
	}

	/** Turns the pass off for the session after {@code error}(drawing goes back to straight at the fraction). */
	public static void fail(Throwable error) {
		if (!failed) {
			failed = true;
			com.flintclient.client.FlintLog.LOGGER.warn("Flint: sharp half-step GUI scaling is off for this session", error);
		}
	}

	/** Whether it failed this session. */
	public static boolean failed() {
		return failed;
	}

	/** The larger target's size while a batched range draws into it, else 0 (clips are converted to its pixels). */
	private static int intoWidth;
	private static int intoHeight;

	/** Notes that what draws now goes into the larger target ({@code w} x {@code h}), or back onto the window (0, 0). */
	public static void drawingInto(int w, int h) {
		intoWidth = w;
		intoHeight = h;
	}

	/** The width clips are converted to: the larger target's while drawing into it, else {@code windowWidth}. */
	public static int clipWidth(int windowWidth) {
		return intoWidth > 0 ? intoWidth : windowWidth;
	}

	/** The height to go with {@link #clipWidth}. */
	public static int clipHeight(int windowHeight) {
		return intoHeight > 0 ? intoHeight : windowHeight;
	}

	/**
	 * A new GUI frame: forget last frame's Flint rectangles, and how deep Flint frames were nested (a frame an exception left open
	 * must not hold the pass off for the rest of the session).
	 */
	public static void newFrame() {
		flintDepth = 0;
		frameCount++;
		for (int i = 0; i < flintScissorCount; i++) {
			FLINT_SCISSORS[i] = null;
		}
		flintScissorCount = 0;
	}

	private static int frameCount;

	/** Counts {@link #newFrame}: a {@link Frame} left open by an exception last frame starts again from nothing. */
	public static int frameCount() {
		return frameCount;
	}

	/** A {@link Frame} starts drawing (paired with {@link #flintEnd}). */
	public static void flintBegin(Object graphics) {
		if (flintDepth++ == 0 && segments != null) {
			segments.flintBegins(graphics);
		}
	}

	/** A {@link Frame} stops drawing. */
	public static void flintEnd(Object graphics) {
		if (flintDepth > 0 && --flintDepth == 0 && segments != null) {
			segments.flintEnds(graphics);
		}
	}

	/** Whether a Flint frame is drawing now. */
	public static boolean flintDrawing() {
		return flintDepth > 0;
	}

	/**
	 * Sets the line's handler for Flint frames ({@link Segments}): a line that draws the GUI at once sets it for good (its handler
	 * does nothing outside its pass), so Flint's frames push no marker clip there ({@link #marksClips}).
	 */
	public static void segments(Segments handler) {
		segments = handler;
	}

	/** Whether Flint's frames mark their draws with a clip (the batching lines: no {@link Segments} handler). */
	public static boolean marksClips() {
		return segments == null;
	}

	/** Notes a scissor rectangle pushed while a Flint frame draws: draws under it are Flint's. */
	public static void noteScissor(Object rect) {
		if (flintDepth == 0 || rect == null) {
			return;
		}
		for (int i = 0; i < flintScissorCount; i++) {
			if (rect.equals(FLINT_SCISSORS[i])) {
				return;
			}
		}
		if (flintScissorCount < FLINT_SCISSORS.length) {
			FLINT_SCISSORS[flintScissorCount++] = rect;
		}
	}

	/**
	 * Whether a batched draw goes straight onto the window: Flint's own (its scissor is one a Flint frame drew under) or a pipeline
	 * that blends against the screen (the crosshair). {@code location} names the pipeline (its {@code toString}).
	 */
	public static boolean drawsOnWindow(Object pipeline, Object location, Object scissor) {
		if (scissor != null) {
			for (int i = 0; i < flintScissorCount; i++) {
				if (scissor.equals(FLINT_SCISSORS[i])) {
					return true;
				}
			}
		}
		if (pipeline == null) {
			return false;
		}
		Boolean known = AGAINST_SCREEN.get(pipeline);
		if (known == null) {
			known = SharpGui.drawsAgainstScreen(String.valueOf(location));
			AGAINST_SCREEN.put(pipeline, known);
		}
		return known;
	}
}
