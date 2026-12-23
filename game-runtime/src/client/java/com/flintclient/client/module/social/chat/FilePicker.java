package com.flintclient.client.module.social.chat;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * "Choose a file…" for the chat: the system's open-file dialog through LWJGL's tinyfd, where the game has it (Minecraft 1.13
 * and later ship lwjgl-tinyfd; Minecraft 1.8.9's LWJGL 2 doesn't, so the option isn't offered there). Reached by reflection so
 * this class stays platform-free. The dialog blocks, so it runs on a thread of its own; the chosen file comes back on that
 * thread (hand it to the render thread yourself, or call {@code ChatFiles.send}, which only queues). One dialog at a time.
 */
public final class FilePicker {
	private static final AtomicBoolean OPEN = new AtomicBoolean();
	private static volatile @Nullable Method open;
	private static volatile boolean looked;

	private FilePicker() {
	}

	/** Whether this game can show the system's file dialog (not on 1.8.9). */
	public static boolean available() {
		return method() != null;
	}

	private static @Nullable Method method() {
		if (!looked) {
			try {
				Class<?> tinyfd = Class.forName("org.lwjgl.util.tinyfd.TinyFileDialogs", false, FilePicker.class.getClassLoader());
				Class<?> pointers = Class.forName("org.lwjgl.PointerBuffer", false, FilePicker.class.getClassLoader());
				open = tinyfd.getMethod("tinyfd_openFileDialog", CharSequence.class, CharSequence.class, pointers, CharSequence.class, boolean.class);
			} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
				open = null;
			}
			looked = true;
		}
		return open;
	}

	/**
	 * Opens the dialog at {@code folder} (null: the system's choice); {@code chosen} gets the file, or nothing when the player
	 * cancels. False when there is no dialog here or one is already open.
	 */
	public static boolean choose(@Nullable Path folder, Consumer<Path> chosen) {
		Method m = method();
		if (m == null || !OPEN.compareAndSet(false, true)) {
			return false;
		}
		Thread thread = new Thread(() -> {
			try {
				String start = folder == null ? "" : folder.toAbsolutePath() + java.io.File.separator;
				Object picked = m.invoke(null, "Send a file", start, null, null, false);
				if (picked instanceof String path && !path.isEmpty()) {
					Path file = Path.of(path);
					if (Files.isRegularFile(file)) {
						chosen.accept(file);
					}
				}
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				// No dialog after all: nothing chosen.
			} finally {
				OPEN.set(false);
			}
		}, "Flint file dialog");
		thread.setDaemon(true);
		thread.start();
		return true;
	}
}
