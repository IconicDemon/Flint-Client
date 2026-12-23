package com.flintclient.client.control.platform;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * The system tools that put a picture on the clipboard where Java's own can't be trusted inside the game: macOS's
 * {@code osascript}, and Linux's {@code wl-copy} (Wayland) or {@code xclip} (X11). Pure JDK, so every line shares it.
 *
 * <p>Safety: the picture is always written by Flint to a temporary PNG whose name Flint chose, and that path reaches
 * AppleScript only as an argument ({@code on run argv}), never inside the script's text, so no file name can become code.
 * No tool's output is read; each one is waited for with a time limit and killed when it runs over. Blocks: call it off the
 * render thread.
 */
public final class ImageClipboardTools {
	public static final boolean MAC = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
	public static final boolean LINUX = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
	private static final long TIMEOUT_S = 10;

	private ImageClipboardTools() {
	}

	/** The largest picture file Copy image reads (as the launcher's gallery, screenshots.rs MAX_DECODE_BYTES). */
	public static final long MAX_FILE_BYTES = 64L << 20;
	/** The most pixels Copy image decodes (a 16K-by-4K screenshot): above it the copy is refused, not attempted. */
	public static final long MAX_PIXELS = 16384L * 4096;

	/**
	 * The picture in {@code file} (PNG or JPEG, whatever its name says), or null when it can't be read, is over
	 * {@link #MAX_FILE_BYTES}, or its header says it is over {@link #MAX_PIXELS}: both limits are checked before decoding.
	 */
	public static BufferedImage readCapped(Path file) {
		try {
			if (Files.size(file) > MAX_FILE_BYTES) {
				return null;
			}
			try (javax.imageio.stream.ImageInputStream in = javax.imageio.ImageIO.createImageInputStream(file.toFile())) {
				if (in == null) {
					return null;
				}
				java.util.Iterator<javax.imageio.ImageReader> readers = javax.imageio.ImageIO.getImageReaders(in);
				if (!readers.hasNext()) {
					return null;
				}
				javax.imageio.ImageReader reader = readers.next();
				try {
					reader.setInput(in, true, true);
					if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) {
						return null;
					}
					return reader.read(0);
				} finally {
					reader.dispose();
				}
			}
		} catch (IOException | RuntimeException | LinkageError e) {
			return null;
		}
	}

	/** The AppleScript that reads the PNG named by its first argument onto the clipboard (the path never enters the script). */
	static List<String> macCommand(Path png) {
		return List.of("osascript", "-e", "on run argv", "-e",
			"set the clipboard to (read (POSIX file (item 1 of argv)) as \u00abclass PNGf\u00bb)", "-e", "end run",
			png.toAbsolutePath().toString());
	}

	/** macOS: {@code image} on the clipboard through a temporary PNG and AppleScript. False when it didn't work. */
	public static boolean copyMac(BufferedImage image) {
		Path file = null;
		try {
			file = Files.createTempFile("flint-copy-", ".png");
			if (!javax.imageio.ImageIO.write(image, "png", file.toFile())) {
				return false;
			}
			return run(new ProcessBuilder(macCommand(file)), null);
		} catch (IOException | RuntimeException | LinkageError e) {
			return false;
		} finally {
			deleteQuietly(file);
		}
	}

	/**
	 * Linux: {@code image} on the clipboard through {@code wl-copy} on Wayland, else {@code xclip} on X11 (each keeps serving
	 * the clipboard after Flint's call returns). False when neither is there or it failed: Flint then says it couldn't copy.
	 */
	public static boolean copyLinux(BufferedImage image) {
		byte[] png;
		try {
			java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
			if (!javax.imageio.ImageIO.write(image, "png", bytes)) {
				return false;
			}
			png = bytes.toByteArray();
		} catch (IOException | RuntimeException | LinkageError e) {
			return false;
		}
		if (System.getenv("WAYLAND_DISPLAY") != null && onPath("wl-copy")
			&& run(new ProcessBuilder("wl-copy", "--type", "image/png"), png)) {
			return true;
		}
		return System.getenv("DISPLAY") != null && onPath("xclip")
			&& run(new ProcessBuilder("xclip", "-selection", "clipboard", "-t", "image/png", "-i"), png);
	}

	/** Whether {@code tool} is an executable file in one of PATH's folders. */
	static boolean onPath(String tool) {
		String path = System.getenv("PATH");
		if (path == null) {
			return false;
		}
		for (String dir : path.split(java.io.File.pathSeparator)) {
			if (!dir.isEmpty() && Files.isExecutable(Path.of(dir, tool))) {
				return true;
			}
		}
		return false;
	}

	/** Runs the tool (its output thrown away), feeding it {@code input} when given; true when it ended well in time. */
	private static boolean run(ProcessBuilder builder, byte[] input) {
		Process process = null;
		try {
			builder.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
			if (input == null) {
				builder.redirectInput(ProcessBuilder.Redirect.PIPE);
			}
			process = builder.start();
			try (OutputStream in = process.getOutputStream()) {
				if (input != null) {
					in.write(input);
				}
			}
			if (!process.waitFor(TIMEOUT_S, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				return false;
			}
			return process.exitValue() == 0;
		} catch (IOException | RuntimeException e) {
			if (process != null) {
				process.destroyForcibly();
			}
			return false;
		} catch (InterruptedException e) {
			process.destroyForcibly();
			Thread.currentThread().interrupt();
			return false;
		}
	}

	private static void deleteQuietly(Path file) {
		if (file != null) {
			try {
				Files.deleteIfExists(file);
			} catch (IOException | RuntimeException ignored) {
				// A temporary file the system clears anyway.
			}
		}
	}
}
