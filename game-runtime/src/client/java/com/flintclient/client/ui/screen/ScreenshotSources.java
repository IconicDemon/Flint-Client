package com.flintclient.client.ui.screen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Other folders on this PC where Minecraft screenshots are kept (other launchers' instances and profiles), so the gallery can
 * show them too, read-only (Flint never writes, moves or deletes anything there; it only opens, shows in folder and copies into
 * Flint). The gallery shows them all under one "Other folders" chip and never names the app a folder belongs to (owner rule:
 * Flint prints no other client's or launcher's name). The same places as the Flint app's Screenshots tab
 * (app/src-tauri/src/screenshots.rs). Platform-free; call it off the render thread.
 */
public final class ScreenshotSources {
	/** The current profile's own folder: the only source whose screenshots Flint may delete. */
	public static final String FLINT = "Flint";
	/** Every other folder found, together (read-only). */
	public static final String OTHER = "Other folders";
	/** Deep searches stop after visiting this many folders, so listing stays fast. */
	static final int MAX_DIRS = 2_000;
	static final int MAX_DEPTH = 4;
	/** Minecraft's own file names: 2026-12-20_16.40.12.png (and _2 when two land in one second). */
	private static final Pattern STAMP = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2}_\\d{2}\\.\\d{2}\\.\\d{2})");
	private static final DateTimeFormatter STAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss", Locale.ROOT);

	private ScreenshotSources() {
	}

	/**
	 * The other screenshot folders that exist under {@code home} and {@code appData} (Windows: %APPDATA%; macOS:
	 * ~/Library/Application Support; Linux: home), in a fixed order, each once. Folders that don't exist are left out; the
	 * caller leaves out folders with no pictures.
	 */
	public static List<Path> discover(Path home, Path appData) {
		return discover(home, appData, List.of());
	}

	/**
	 * {@link #discover(Path, Path)} with {@code dataRoots}: further folders (after {@code appData}) where launchers with one
	 * folder per profile or instance may keep them (Linux: $XDG_DATA_HOME and the Flatpak data folders, see
	 * {@link #linuxDataRoots}).
	 */
	public static List<Path> discover(Path home, Path appData, List<Path> dataRoots) {
		List<Path> found = new ArrayList<>();
		Path minecraft = appData.resolve(".minecraft");
		add(found, minecraft.resolve("screenshots"));
		// macOS: Minecraft's own folder is Application Support/minecraft, with no dot. Not where the app-data folder is the
		// home folder (Linux), where a folder named "minecraft" isn't Minecraft's.
		if (!appData.equals(home)) {
			add(found, appData.resolve("minecraft").resolve("screenshots"));
		}
		add(found, deep(home.resolve(".lunarclient")));
		add(found, minecraft.resolve("Badlion Client").resolve("screenshots"), appData.resolve("Badlion Client").resolve("screenshots"));
		add(found, deep(appData.resolve(".feather")));
		List<Path> roots = new ArrayList<>();
		roots.add(appData);
		roots.addAll(dataRoots);
		for (Path r : roots) {
			add(found, children(r.resolve("ModrinthApp").resolve("profiles"), "screenshots"));
			add(found, children(r.resolve("com.modrinth.theseus").resolve("profiles"), "screenshots"));
		}
		for (Path r : roots) {
			add(found, children(r.resolve("PrismLauncher").resolve("instances"), ".minecraft/screenshots"));
			add(found, children(r.resolve("PrismLauncher").resolve("instances"), "minecraft/screenshots"));
		}
		// CurseForge: ~/curseforge on Windows and Linux, ~/Documents/curseforge on macOS.
		add(found, children(home.resolve("curseforge").resolve("minecraft").resolve("Instances"), "screenshots"));
		add(found, children(home.resolve("Documents").resolve("curseforge").resolve("minecraft").resolve("Instances"), "screenshots"));
		return List.copyOf(found);
	}

	/** Linux: $XDG_DATA_HOME (else ~/.local/share), then the Flatpak builds' own data folders. */
	static List<Path> linuxDataRoots(Path home, Path xdgData) {
		Path flatpak = home.resolve(".var").resolve("app");
		return List.of(xdgData, flatpak.resolve("com.modrinth.ModrinthApp").resolve("data"),
			flatpak.resolve("org.prismlauncher.PrismLauncher").resolve("data"));
	}

	/** The real places on this machine ({@code flint.screenshotSources.home} / {@code .appData} override them for QA). */
	public static List<Path> discover() {
		String home = System.getProperty("flint.screenshotSources.home", System.getProperty("user.home", ""));
		String appData = System.getProperty("flint.screenshotSources.appData");
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (appData == null) {
			String env = System.getenv("APPDATA");
			appData = os.contains("win") && env != null ? env : os.contains("mac") ? home + "/Library/Application Support" : home;
		}
		if (home.isEmpty()) {
			return List.of();
		}
		try {
			Path homePath = Paths.get(home);
			List<Path> dataRoots = List.of();
			if (!os.contains("win") && !os.contains("mac")) {
				String xdg = System.getenv("XDG_DATA_HOME");
				Path xdgPath = xdg != null && !xdg.isBlank() && Paths.get(xdg).isAbsolute() ? Paths.get(xdg) : homePath.resolve(".local").resolve("share");
				dataRoots = linuxDataRoots(homePath, xdgPath);
			}
			return discover(homePath, Paths.get(appData), dataRoots);
		} catch (RuntimeException e) {
			return List.of();
		}
	}

	/** When a screenshot was taken: the time in Minecraft's file name, else the file's modified time (epoch ms). */
	public static long takenAt(String fileName, long modifiedMillis) {
		Matcher m = STAMP.matcher(fileName);
		if (m.find()) {
			try {
				return LocalDateTime.parse(m.group(1), STAMP_FORMAT).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
			} catch (DateTimeParseException ignored) {
				// Not a real date: the file's own time.
			}
		}
		return modifiedMillis;
	}

	/** A day heading: "Today", "Yesterday", "Dec 18" this year, "Dec 18, 2025" before. */
	public static String dayLabel(java.time.LocalDate day, java.time.LocalDate today) {
		if (day.equals(today)) {
			return "Today";
		}
		if (day.equals(today.minusDays(1))) {
			return "Yesterday";
		}
		return day.format(DateTimeFormatter.ofPattern(day.getYear() == today.getYear() ? "MMM d" : "MMM d, yyyy", Locale.ENGLISH));
	}

	/** "Dec 20, 2026 · 4:40 PM" (the viewer's title; a tile when sorted by name). */
	public static String whenText(long millis) {
		return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
			.format(DateTimeFormatter.ofPattern("MMM d, yyyy '·' h:mm a", Locale.ENGLISH));
	}

	/** "4:40 PM" (a tile under its day's heading: the day is the heading's). */
	public static String timeText(long millis) {
		return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
			.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH));
	}

	private static void add(List<Path> found, Path... folders) {
		add(found, List.of(folders));
	}

	private static void add(List<Path> found, List<Path> folders) {
		for (Path f : folders) {
			if (Files.isDirectory(f, LinkOption.NOFOLLOW_LINKS) && !found.contains(f)) {
				found.add(f);
			}
		}
	}

	/** {@code parent/<each child>/<rest>} (one level of instances or profiles). */
	private static List<Path> children(Path parent, String rest) {
		List<Path> out = new ArrayList<>();
		if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
			return out;
		}
		try (Stream<Path> kids = Files.list(parent)) {
			kids.limit(MAX_DIRS).forEach(k -> {
				if (Files.isDirectory(k, LinkOption.NOFOLLOW_LINKS)) {
					out.add(k.resolve(rest));
				}
			});
		} catch (IOException | RuntimeException ignored) {
			// Unreadable: none from here.
		}
		return out;
	}

	/** Every folder named "screenshots" under {@code root}, at most {@link #MAX_DEPTH} levels down, links skipped. */
	static List<Path> deep(Path root) {
		List<Path> out = new ArrayList<>();
		if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
			return out;
		}
		Deque<Path> queue = new ArrayDeque<>();
		Deque<Integer> depths = new ArrayDeque<>();
		queue.add(root);
		depths.add(0);
		int visited = 0;
		while (!queue.isEmpty() && visited < MAX_DIRS) {
			Path dir = queue.poll();
			int depth = depths.poll();
			visited++;
			try (Stream<Path> kids = Files.list(dir)) {
				for (Path k : (Iterable<Path>) kids::iterator) {
					if (!Files.isDirectory(k, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(k)) {
						continue;
					}
					if (k.getFileName().toString().equalsIgnoreCase("screenshots")) {
						out.add(k);
					} else if (depth + 1 < MAX_DEPTH) {
						queue.add(k);
						depths.add(depth + 1);
					}
				}
			} catch (IOException | RuntimeException ignored) {
				// Unreadable folder: skip it.
			}
		}
		return out;
	}

	/** True when {@code file} sits directly in one of {@code folders} (a path from the gallery is checked, never trusted). */
	public static boolean directlyIn(Path file, List<Path> folders) {
		Path parent = file.toAbsolutePath().normalize().getParent();
		for (Path f : folders) {
			if (f.toAbsolutePath().normalize().equals(parent)) {
				return true;
			}
		}
		return false;
	}

	/** A free name for {@code fileName} in {@code folder}: the same, else name_1, name_2 … (nothing is overwritten). */
	public static @Nullable Path freeName(Path folder, String fileName) {
		int dot = fileName.lastIndexOf('.');
		String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
		String ext = dot > 0 ? fileName.substring(dot) : "";
		for (int i = 0; i < 1000; i++) {
			Path p = folder.resolve(i == 0 ? fileName : stem + "_" + i + ext);
			if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
				return p;
			}
		}
		return null;
	}
}
