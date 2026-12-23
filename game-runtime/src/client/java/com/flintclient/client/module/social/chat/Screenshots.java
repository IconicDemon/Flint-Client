package com.flintclient.client.module.social.chat;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The player's screenshots for "Send a screenshot": the game folder's {@code screenshots}, newest first. Pure JDK, so the same
 * on every line (1.8.9 included). Reading the folder touches the disk: call it off the game's thread when the list opens
 * ({@code ScreenshotPickerNode} does), never every frame.
 */
public final class Screenshots {
	/** The most files a folder listing looks at (a folder of tens of thousands is read once, by name and date only). */
	private static final int MAX_SCANNED = 50_000;

	private static @Nullable Path folder;

	private Screenshots() {
	}

	/** One screenshot: its file, name, when it was taken (ms) and size in bytes. */
	public record Shot(Path path, String name, long modified, long size) {
		/** Over the 5 MB a message may carry (a 4K screenshot can be): listed, but it can't be sent. */
		public boolean tooLarge() {
			return size > com.flintclient.client.module.social.SocialLink.MAX_FILE;
		}
	}

	/** Tests point it at their own folder. */
	public static void useFolder(@Nullable Path dir) {
		folder = dir;
	}

	public static @Nullable Path folder() {
		Path dir = folder;
		if (dir != null) {
			return dir;
		}
		try {
			return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("screenshots");
		} catch (RuntimeException | LinkageError e) {
			return null;
		}
	}

	/** The newest {@code max} screenshots (PNG or JPEG), newest first; empty when there are none or the folder can't be read. */
	public static List<Shot> recent(int max) {
		Path dir = folder();
		if (dir == null || max <= 0 || !Files.isDirectory(dir)) {
			return List.of();
		}
		// The newest max by date, whatever order the folder lists them in (by name, on Windows): a small heap with the oldest
		// kept on top, so the whole folder is looked at and only the newest few are held.
		java.util.Comparator<Shot> newestFirst = (a, b) -> a.modified() != b.modified() ? Long.compare(b.modified(), a.modified())
			: a.name().compareTo(b.name());
		java.util.PriorityQueue<Shot> newest = new java.util.PriorityQueue<>(max + 1, newestFirst.reversed());
		int scanned = 0;
		try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
			for (Path file : files) {
				if (++scanned > MAX_SCANNED) {
					break;
				}
				String name = file.getFileName().toString();
				String lower = name.toLowerCase(Locale.ROOT);
				if (!(lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg"))) {
					continue;
				}
				try {
					BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
					if (attrs.isRegularFile()) {
						newest.add(new Shot(file.toAbsolutePath(), name, attrs.lastModifiedTime().toMillis(), attrs.size()));
						if (newest.size() > max) {
							newest.poll();
						}
					}
				} catch (IOException | RuntimeException e) {
					// Gone or unreadable: left out.
				}
			}
		} catch (IOException | RuntimeException e) {
			return List.of();
		}
		List<Shot> all = new ArrayList<>(newest);
		all.sort(newestFirst);
		return List.copyOf(all);
	}
}
