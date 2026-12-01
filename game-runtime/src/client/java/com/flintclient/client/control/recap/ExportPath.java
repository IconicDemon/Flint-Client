package com.flintclient.client.control.recap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * Recap's export folder, as the player pastes it: checked as it is typed, saved by itself when it is good, never when it isn't
 * (the folder saved before stays, and the row says why in a line under it). Empty is Recap's own folder; pasting that folder is
 * the same as empty. A folder that doesn't exist yet is fine when it can be made (its nearest existing parent is a folder Flint
 * can write in): Export makes it. Plain Java, no game classes, so it is unit-tested.
 */
public final class ExportPath {
	private static final String NOT_FULL = "needs a full path, like C:\\Videos";

	private ExportPath() {
	}

	/**
	 * What a paste comes to: {@code ok} with what to store ({@code ""} for the default folder) and the folder it means, or not
	 * ok with the reason to show (and nothing is stored).
	 */
	public record Check(boolean ok, String stored, @Nullable Path folder, @Nullable String error) {
		static Check good(String stored, Path folder) {
			return new Check(true, stored, folder, null);
		}

		static Check bad(String error) {
			return new Check(false, "", null, error);
		}
	}

	/**
	 * Checks {@code typed} against {@code defaultFolder} (Recap's own). Quotes and spaces around a pasted path (Windows' Copy as
	 * path adds quotes) are dropped; {@code %USERPROFILE%}-style names are not expanded, so they are refused as not a full path.
	 */
	public static Check check(String typed, Path defaultFolder) {
		String text = clean(typed);
		if (text.isEmpty()) {
			return Check.good("", defaultFolder);
		}
		if (text.length() > 400) {
			return Check.bad("path too long");
		}
		if (text.indexOf('%') >= 0 || text.startsWith("~")) {
			return Check.bad(NOT_FULL);
		}
		Path path;
		try {
			path = Path.of(text);
		} catch (InvalidPathException e) {
			return Check.bad("can't contain " + badChar(text));
		}
		if (!path.isAbsolute()) {
			return Check.bad(NOT_FULL);
		}
		path = path.normalize();
		if (path.equals(defaultFolder.toAbsolutePath().normalize())) {
			return Check.good("", defaultFolder);
		}
		if (Files.exists(path)) {
			if (!Files.isDirectory(path)) {
				return Check.bad("that's a file, not a folder");
			}
			return writable(path) ? Check.good(path.toString(), path) : Check.bad("Flint can't write there");
		}
		// Not there yet: fine when Flint can make it, inside the nearest folder that exists.
		Path parent = path.getParent();
		while (parent != null && !Files.exists(parent)) {
			parent = parent.getParent();
		}
		if (parent == null) {
			Path root = path.getRoot();
			return Check.bad(root != null ? "no drive " + root.toString().replace("\\", "").replace("/", "") + " on this PC"
				: "that folder can't be made");
		}
		if (!Files.isDirectory(parent)) {
			return Check.bad(parent.getFileName() + " is a file");
		}
		return writable(parent) ? Check.good(path.toString(), path) : Check.bad("Flint can't make a folder there");
	}

	/** The folder {@code stored} means: the default for empty (or a value that no longer checks out), else the stored path. */
	public static Path folder(String stored, Path defaultFolder) {
		if (stored == null || stored.isBlank()) {
			return defaultFolder;
		}
		try {
			Path p = Path.of(stored.strip());
			return p.isAbsolute() ? p : defaultFolder;
		} catch (InvalidPathException e) {
			return defaultFolder;
		}
	}

	/** {@code typed} without the quotes and spaces a paste brings, and without a trailing separator (but a drive's own). */
	static String clean(@Nullable String typed) {
		if (typed == null) {
			return "";
		}
		String t = typed.strip();
		while (t.length() >= 2 && (t.startsWith("\"") && t.endsWith("\"") || t.startsWith("'") && t.endsWith("'"))) {
			t = t.substring(1, t.length() - 1).strip();
		}
		while (t.length() > 3 && (t.endsWith("\\") || t.endsWith("/"))) {
			t = t.substring(0, t.length() - 1);
		}
		return t;
	}

	private static String badChar(String text) {
		for (char ch : text.toCharArray()) {
			if ("<>\"|?*".indexOf(ch) >= 0 || ch < 32) {
				return ch < 32 ? "control characters" : String.valueOf(ch);
			}
		}
		return "characters Windows can't use";
	}

	/** Whether Flint can make a file in {@code dir}: tried for real (a share or a read-only drive can say yes and still refuse). */
	private static boolean writable(Path dir) {
		if (!Files.isWritable(dir)) {
			return false;
		}
		try {
			Path probe = Files.createTempFile(dir, ".flint-recap-", ".tmp");
			Files.deleteIfExists(probe);
			return true;
		} catch (IOException | SecurityException | UnsupportedOperationException e) {
			return false;
		}
	}
}
