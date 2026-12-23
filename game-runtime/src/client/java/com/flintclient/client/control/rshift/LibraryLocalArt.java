package com.flintclient.client.control.rshift;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.jspecify.annotations.Nullable;

/**
 * An installed item's own picture, read from its file: a resource pack's {@code pack.png} (a zip or a folder), a mod's
 * icon named in its {@code fabric.mod.json}. Your mods shows these when the launcher has no icon address for the item
 * (a pack or mod the player put in by hand). Platform-free; call it off the render thread.
 */
final class LibraryLocalArt {
	/** A picture this big or bigger isn't read (pack.png files are small; this guards odd zips). */
	static final int MAX_BYTES = 1024 * 1024;
	private static final Pattern ICON_STRING = Pattern.compile("\"icon\"\\s*:\\s*\"([^\"]{1,200})\"");
	private static final Pattern ICON_OBJECT = Pattern.compile("\"icon\"\\s*:\\s*\\{([^}]{1,2000})\\}");
	private static final Pattern ICON_SIZE = Pattern.compile("\"(\\d{1,4})\"\\s*:\\s*\"([^\"]{1,200})\"");

	private LibraryLocalArt() {
	}

	/** The picture's bytes (PNG), or null when the item has none or it can't be read. */
	static byte @Nullable [] read(Path gameFolder, String kind, String fileName) {
		// A bare name in the folder only: no separators, no drive ("C:x.jar" resolves outside it), no NUL, not hidden.
		if (fileName.isEmpty() || fileName.contains("/") || fileName.contains("\\") || fileName.contains(":") || fileName.indexOf('\0') >= 0
			|| fileName.startsWith(".")) {
			return null;
		}
		try {
			if ("resourcepack".equals(kind)) {
				Path pack = gameFolder.resolve("resourcepacks").resolve(fileName);
				if (Files.isDirectory(pack)) {
					Path png = pack.resolve("pack.png");
					return Files.isRegularFile(png) && Files.size(png) < MAX_BYTES ? Files.readAllBytes(png) : null;
				}
				return Files.isRegularFile(pack) ? fromZip(pack, "pack.png") : null;
			}
			if ("mod".equals(kind)) {
				Path jar = gameFolder.resolve("mods").resolve(fileName);
				if (!Files.isRegularFile(jar)) {
					return null;
				}
				byte[] meta = fromZip(jar, "fabric.mod.json");
				String icon = meta == null ? null : iconPath(new String(meta, java.nio.charset.StandardCharsets.UTF_8));
				return icon == null ? null : fromZip(jar, icon);
			}
		} catch (IOException | RuntimeException e) {
			return null;
		}
		return null;
	}

	/** The icon a {@code fabric.mod.json} names: the string, or the largest of a size map. */
	static @Nullable String iconPath(String json) {
		Matcher one = ICON_STRING.matcher(json);
		if (one.find()) {
			return clean(one.group(1));
		}
		Matcher map = ICON_OBJECT.matcher(json);
		if (!map.find()) {
			return null;
		}
		Matcher size = ICON_SIZE.matcher(map.group(1));
		int best = -1;
		String path = null;
		while (size.find()) {
			int s = Integer.parseInt(size.group(1));
			if (s > best) {
				best = s;
				path = size.group(2);
			}
		}
		return path == null ? null : clean(path);
	}

	private static @Nullable String clean(String path) {
		String p = path.startsWith("/") ? path.substring(1) : path;
		return p.isEmpty() || p.contains("..") || !p.toLowerCase(java.util.Locale.ROOT).endsWith(".png") ? null : p;
	}

	private static byte @Nullable [] fromZip(Path zip, String name) throws IOException {
		try (ZipFile file = new ZipFile(zip.toFile())) {
			ZipEntry entry = file.getEntry(name);
			if (entry == null || entry.isDirectory() || entry.getSize() >= MAX_BYTES) {
				return null;
			}
			try (InputStream in = file.getInputStream(entry)) {
				byte[] bytes = in.readNBytes(MAX_BYTES);
				return bytes.length == 0 || bytes.length >= MAX_BYTES ? null : bytes;
			}
		}
	}
}
