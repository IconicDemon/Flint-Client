package com.flintclient.client.control.feature.clips;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/**
 * An offline encoder (POV export and any rendered video): frames go in as fast as the caller makes them, faster than real time,
 * on the same hardware encoder the replay buffer uses ({@link ClipService#beginFrames}). Frames are queued to the encoder thread
 * (bounded: {@link #pushFrame} blocks the caller only when {@link #QUEUE} frames are waiting, which paces an offline render to
 * the encoder's speed; never call it on a thread that must not wait, such as the live game's render thread).
 *
 * <p>For a GL texture or PBO, read it back with the line's GL helper first ({@code ClipsGl.readTexture(textureId, w, h, buffer)},
 * per Minecraft line) and push the buffer: this interface stays free of OpenGL so every line shares it.
 */
public interface FrameSink extends AutoCloseable {

	int QUEUE = 6;

	/** What to encode. {@code audioPcm} (48 kHz stereo s16le raw file) may be null: the video is then silent. */
	record Spec(int width, int height, int fps, Path output, ClipSettings.Quality quality, @Nullable Path audioPcm) {
	}

	/**
	 * Adds the next frame: RGBA8, {@code width*height*4} bytes from the buffer's position. {@code bottomUp} = rows from the
	 * bottom (as glReadPixels gives them). The buffer may be reused as soon as this returns.
	 */
	void pushFrame(ByteBuffer rgba, boolean bottomUp) throws InterruptedException;

	/** Frames accepted so far. */
	long framesPushed();

	/** Finishes the file (adds the audio when given); completes with the output path, or exceptionally on failure/cancel. */
	CompletableFuture<Path> end();

	/** Progress of {@link #end}'s work, 0..1 (encoding catching up, then muxing). */
	double progress();

	/** Stops and deletes the partial output. */
	void cancel();

	@Override
	default void close() {
		cancel();
	}
}
