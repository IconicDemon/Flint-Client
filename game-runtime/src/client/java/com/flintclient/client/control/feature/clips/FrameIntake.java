package com.flintclient.client.control.feature.clips;

import java.nio.ByteBuffer;

/**
 * Where a line's frame grabber hands Recap its frames (render thread). The grabber asks {@link #due} once per presented frame:
 * only then does it start a GPU readback (downscaled to {@link #width} x {@link #height}). When the readback is done (a frame or
 * more later, polled, never waited on) it calls {@link #submit} with the mapped memory; the encoder thread reads it and calls
 * {@code release} (from its own thread) when the memory may be unmapped. Everything here is non-blocking.
 */
public interface FrameIntake {

	/** True when a video frame is due now and the encoder has room for it; false = skip this frame (the game is unaffected). */
	boolean due(long nowNanos, int sourceWidth, int sourceHeight);

	/** Capture size for the current source (even numbers, never larger than the source). */
	int width();

	int height();

	/**
	 * A finished readback: RGBA8, {@code width*height*4} bytes from {@code rgba}'s position, rows bottom-up when
	 * {@code bottomUp}. {@code captureNanos} is the {@link System#nanoTime} the frame was presented at. {@code release} runs
	 * once, on the encoder thread, when the memory is no longer read.
	 */
	void submit(ByteBuffer rgba, int width, int height, boolean bottomUp, long captureNanos, Runnable release);

	/** The grabber can't run on this backend (e.g. no readback support): the engine reports it. */
	void unsupported(String why);
}
