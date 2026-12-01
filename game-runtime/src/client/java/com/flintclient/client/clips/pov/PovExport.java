package com.flintclient.client.clips.pov;

import com.flintclient.client.control.feature.clips.FrameSink;

/**
 * POV export's meeting point with the clip engine (platform-free). An export re-renders the clip offline: the viewer steps
 * the clip clock by exactly one video frame per rendered frame (not wall-clock time, so the GPU renders as fast as it can,
 * faster than real time where it allows), and after each frame's world is drawn (before Flint's own controls) it asks the
 * line's {@link Grabber} to copy the picture into the engine's {@link FrameSink} (the same hardware encoder as the replay
 * buffer). The engine installs the grabber for its line ({@code PovExport.grabber = ...}); without one, export is unavailable.
 */
public final class PovExport {
	/** The line's frame copy: the main render target as drawn so far, scaled to {@code width x height}, into the sink. */
	public interface Grabber {
		/**
		 * Copies the current picture. May wait for the GPU or for the sink's queue (export only, never during live play).
		 * Returns false when it couldn't (the export then stops with an error).
		 */
		boolean grab(FrameSink sink, int width, int height) throws InterruptedException;
	}

	public static volatile Grabber grabber;

	private PovExport() {
	}

	/** Frames an export of {@code seconds} at {@code fps} renders (the last one included). */
	public static int frames(double seconds, int fps) {
		return Math.max(1, (int) Math.ceil(seconds * fps));
	}

	/** The clip time of export frame {@code index} (exactly {@code index / fps}). */
	public static double timeOf(int index, int fps) {
		return index / (double) fps;
	}
}
