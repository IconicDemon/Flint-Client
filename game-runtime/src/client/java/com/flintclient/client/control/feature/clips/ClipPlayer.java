package com.flintclient.client.control.feature.clips;

import java.nio.ByteBuffer;
import org.jspecify.annotations.Nullable;

/**
 * A clip opened for the in-game player ({@link ClipService#open}). Opening is instant: nothing is decoded up front; a worker
 * thread decodes a few frames ahead of the play head (at most {@link #AHEAD} frames held, so memory stays bounded for a 2 min
 * clip), and {@link #frameAt} only hands out what is ready. The render thread uploads {@link VideoFrame#rgba} into its own
 * texture; it never waits on the decoder.
 *
 * <p>Audio: {@link #audioAt} gives 48 kHz stereo s16 PCM for the play head; the player feeds it to the game's sound system or
 * Java Sound. Close the player when the screen closes.
 */
public interface ClipPlayer extends AutoCloseable {

	/** Frames decoded ahead of the play head, at most. */
	int AHEAD = 8;

	ClipInfo clip();

	int width();

	int height();

	long durationMs();

	/** Moves the play head (seek); the decoder restarts from the keyframe before it. */
	void seek(long positionMs);

	/** Playing advances the play head in real time on the decoder's clock; paused holds it. */
	void setPlaying(boolean playing);

	boolean playing();

	/** Current play head. */
	long positionMs();

	/**
	 * The frame to show now (the newest decoded frame at or before the play head), or null while the first frame after a seek
	 * is still decoding. Same object until the next frame: compare {@link VideoFrame#ptsMs} to skip re-uploads.
	 */
	@Nullable VideoFrame frameAt();

	/**
	 * Fills {@code out} with up to its remaining bytes of PCM following the last call (48 kHz, stereo, s16 little-endian);
	 * returns the bytes written, 0 when none is ready yet, -1 at the end.
	 */
	int audioAt(ByteBuffer out);

	/** True when the clip ended or failed to decode ({@link #error}). */
	boolean finished();

	@Nullable String error();

	@Override
	void close();

	/**
	 * One decoded frame: RGBA8, top row first, {@code width*4} bytes per row. Valid until the player's next {@link #frameAt}
	 * returns a different frame; copy or upload it on the render thread.
	 */
	record VideoFrame(long ptsMs, int width, int height, ByteBuffer rgba) {
	}
}
