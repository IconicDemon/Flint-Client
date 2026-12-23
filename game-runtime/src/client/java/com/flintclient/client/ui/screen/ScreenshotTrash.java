package com.flintclient.client.ui.screen;

import com.flintclient.client.control.ControlState;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Flint's screenshot trash (1.0.9): the gallery's Delete moves a screenshot here, so its toast's Undo can put it back; the
 * trash is emptied when the game closes (and, once a session, before anything is trashed, of what a game that didn't close
 * cleanly left). It sits beside Flint's settings in the profile. File calls only: run them off the render thread.
 */
public final class ScreenshotTrash {
	static final String FOLDER = "screenshot-trash";
	private static final AtomicBoolean HOOKED = new AtomicBoolean();
	private static final AtomicBoolean SWEPT = new AtomicBoolean();
	private static final AtomicInteger SEQ = new AtomicInteger();
	private static volatile @Nullable Path folder;

	private ScreenshotTrash() {
	}

	static Path folder() {
		Path f = folder;
		if (f == null) {
			f = ControlState.settings().file().resolveSibling(FOLDER);
			folder = f;
		}
		return f;
	}

	/** Moves {@code file} into the trash: its place there, or null when it couldn't be moved (open elsewhere, gone). */
	static @Nullable Path move(Path file) {
		try {
			Path dir = folder();
			Files.createDirectories(dir);
			hook();
			Path to = dir.resolve(System.currentTimeMillis() + "-" + SEQ.incrementAndGet() + "-" + file.getFileName());
			Files.move(file, to);
			return to;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/**
	 * Puts {@code trashed} back at {@code original}, or beside it under Minecraft's own copy name ("name_1.png", as
	 * {@link ScreenshotSources#freeName}) if a file of that name came since: where it went, or null when it couldn't be moved.
	 */
	static @Nullable Path restore(Path trashed, Path original) {
		try {
			Path parent = original.getParent();
			if (parent == null) {
				return null;
			}
			Files.createDirectories(parent);
			Path target = ScreenshotSources.freeName(parent, original.getFileName().toString());
			if (target == null) {
				return null;
			}
			Files.move(trashed, target);
			return target;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** Once a session: empties what a game that didn't close cleanly left in the trash. */
	static void emptyLeftovers() {
		if (SWEPT.compareAndSet(false, true)) {
			empty();
		}
	}

	/** Deletes everything in the trash, and the trash. */
	static void empty() {
		Path dir;
		try {
			dir = folder();
		} catch (RuntimeException | LinkageError e) {
			return;
		}
		if (!Files.isDirectory(dir)) {
			return;
		}
		try (Stream<Path> files = Files.list(dir)) {
			for (Path p : (Iterable<Path>) files::iterator) {
				try {
					Files.deleteIfExists(p);
				} catch (IOException ignored) {
					// Held open elsewhere: the next empty takes it.
				}
			}
		} catch (IOException | RuntimeException ignored) {
			return;
		}
		try {
			Files.deleteIfExists(dir);
		} catch (IOException ignored) {
			// Not empty yet.
		}
	}

	/** Empties the trash when the game closes (registered with the first screenshot trashed). */
	private static void hook() {
		if (HOOKED.compareAndSet(false, true)) {
			Thread t = new Thread(ScreenshotTrash::empty, "Flint screenshot trash");
			t.setDaemon(false);
			Runtime.getRuntime().addShutdownHook(t);
		}
	}
}
