package com.flintclient.client.control.feature.clips;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * Flint Clips: the instant-replay engine (one engine for every Minecraft line; each line only provides the frame grab and the
 * key). Get it with {@link Clips#service()}. Every method is safe on the render thread: none of them blocks (work happens on
 * Flint's clip threads and comes back through futures, completed off the render thread; hop to the game thread before touching
 * the game).
 *
 * <p>Library: {@code <gameDir>/flint/clips/<id>/} (see {@link ClipInfo}); the rolling buffer lives in
 * {@code <gameDir>/flint/clips/.buffer/} and is never shown. Clips stay until {@link #delete}; export and POV can be repeated
 * any number of times.
 */
public interface ClipService {

	// ---------------------------------------------------------------- buffer

	/** The current settings (normalized). */
	ClipSettings settings();

	/** Saves and applies settings (restarts the buffer when size/fps/encoder changed; the export path applies at once). */
	void apply(ClipSettings settings);

	/** What the buffer is doing now. */
	ClipStatus status();

	/** Saves the last {@code seconds} (clamped to what is buffered and to 10–120) as a new clip: the save key calls this. */
	CompletableFuture<ClipInfo> saveLast(int seconds);

	/** {@link #saveLast} with the length from settings. */
	default CompletableFuture<ClipInfo> saveLast() {
		return saveLast(settings().lengthSeconds());
	}

	// ---------------------------------------------------------------- library

	/** Every clip, newest first (reads the library folder off-thread; cached until something changes). */
	CompletableFuture<List<ClipInfo>> list();

	@Nullable ClipInfo find(String id);

	/** Renames a clip (title only; the folder keeps its id). */
	CompletableFuture<ClipInfo> rename(String id, String title);

	/** Deletes the clip's folder: video, thumbnail, metadata and POV sidecar. */
	CompletableFuture<Void> delete(String id);

	/** Library changes (saved, renamed, deleted) and status changes; called off the render thread. Returns a remover. */
	Runnable addListener(Consumer<Event> listener);

	// ---------------------------------------------------------------- export

	/** The export folder: the settings' path when set and usable, else {@link #defaultExportDir}. */
	Path exportDir();

	/** Default export folder: {@code <gameDir>/flint/clips/exports} (the mod's own folder). */
	Path defaultExportDir();

	/**
	 * Writes the clip to {@code folder} (null = {@link #exportDir}) as {@code <title or id>.mp4}: a plain file copy of the
	 * already-finished MP4 (no re-encode), about a second even for 2 minutes. Completes with the written file.
	 */
	CompletableFuture<Path> export(String id, @Nullable Path folder);

	// ---------------------------------------------------------------- playback

	/** Opens a clip for the in-game player (instant; decoding runs ahead on a worker). */
	ClipPlayer open(String id);

	// ---------------------------------------------------------------- offline encoder (POV export)

	/** Starts an offline encode on the buffer's encoder (see {@link FrameSink}). */
	FrameSink beginFrames(FrameSink.Spec spec);

	// ---------------------------------------------------------------- sidecars

	/**
	 * Registers a writer called while a clip is saved, with the clip's folder and the video's wall-clock range
	 * ({@code System.currentTimeMillis}); POV uses it to write {@code clip.flintpov}. Runs on the save worker.
	 */
	void addSidecarWriter(SidecarWriter writer);

	@FunctionalInterface
	interface SidecarWriter {
		/** Writes the sidecar into {@code clipFolder}; returns false when it had nothing to write. */
		boolean write(Path clipFolder, long clipStartEpochMs, long clipEndEpochMs) throws Exception;
	}

	/** What changed. {@code clip} is null for a pure status change. */
	record Event(Kind kind, @Nullable ClipInfo clip, ClipStatus status) {
		public enum Kind {
			SAVED, RENAMED, DELETED, STATUS, SAVE_FAILED
		}
	}
}
