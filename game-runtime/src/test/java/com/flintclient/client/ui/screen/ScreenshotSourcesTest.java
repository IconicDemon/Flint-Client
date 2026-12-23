package com.flintclient.client.ui.screen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Other screenshot folders, found in a fake home and app-data tree (never the real ones). */
class ScreenshotSourcesTest {
	@TempDir
	Path root;

	private Path dir(String path) throws IOException {
		return Files.createDirectories(root.resolve(path));
	}

	@Test
	void findsTheOtherFoldersInAFixedOrderAndLeavesOutTheMissing() throws IOException {
		Path home = dir("home");
		Path appData = dir("appdata");
		Path vanilla = dir("appdata/.minecraft/screenshots");
		Path profile = dir("appdata/ModrinthApp/profiles/Acme Pack/screenshots");
		dir("appdata/ModrinthApp/profiles/Empty");
		Path instance = dir("appdata/PrismLauncher/instances/PvP/.minecraft/screenshots");
		Path curse = dir("home/curseforge/minecraft/Instances/Skyblock/screenshots");
		List<Path> found = ScreenshotSources.discover(home, appData);
		assertEquals(List.of(vanilla, profile, instance, curse), found, "a profile without a screenshots folder adds nothing");
		assertTrue(ScreenshotSources.discover(dir("empty-home"), dir("empty-appdata")).isEmpty());
	}

	@Test
	void aMacsMinecraftFolderHasNoDotAndCurseForgeIsInDocuments() throws IOException {
		Path home = dir("Users/steve");
		Path appData = dir("Users/steve/Library/Application Support");
		Path vanilla = dir("Users/steve/Library/Application Support/minecraft/screenshots");
		Path curse = dir("Users/steve/Documents/curseforge/minecraft/Instances/Pack/screenshots");
		assertEquals(List.of(vanilla, curse), ScreenshotSources.discover(home, appData));
	}

	@Test
	void linuxFindsInstancesInItsDataFoldersButNotAPlainMinecraftFolder() throws IOException {
		Path home = dir("home/steve");
		Path vanilla = dir("home/steve/.minecraft/screenshots");
		Path xdg = dir("home/steve/.local/share");
		Path modrinth = dir("home/steve/.local/share/ModrinthApp/profiles/Fabric/screenshots");
		Path prism = dir("home/steve/.local/share/PrismLauncher/instances/PvP/minecraft/screenshots");
		Path flatpak = dir("home/steve/.var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher/instances/Flat/.minecraft/screenshots");
		// On Linux the app-data folder is the home folder: a folder there named "minecraft" is the player's own.
		dir("home/steve/minecraft/screenshots");
		List<Path> found = ScreenshotSources.discover(home, home, ScreenshotSources.linuxDataRoots(home, xdg));
		assertEquals(List.of(vanilla, modrinth, prism, flatpak), found);
		assertEquals(List.of(vanilla), ScreenshotSources.discover(home, home), "without the data roots, as before");
	}

	@Test
	void everyOtherFolderIsOneSourceWithAPlainName() {
		assertEquals("Other folders", ScreenshotSources.OTHER);
		assertEquals("Flint", ScreenshotSources.FLINT);
	}

	@Test
	void deepSearchesStopAtTheirDepth() throws IOException {
		dir("home/acme/a/b/c/screenshots");
		Path near = dir("home/acme/a/screenshots");
		dir("home/acme/a/b/c/d/e/screenshots");
		List<Path> found = ScreenshotSources.deep(root.resolve("home/acme"));
		assertTrue(found.contains(near));
		assertTrue(found.contains(root.resolve("home/acme/a/b/c/screenshots")));
		assertFalse(found.contains(root.resolve("home/acme/a/b/c/d/e/screenshots")), "past 4 levels isn't searched");
	}

	@Test
	void whenTakenComesFromTheFileNameElseTheFile() {
		long fallback = 1_700_000_000_000L;
		long fromName = ScreenshotSources.takenAt("2026-12-20_16.40.12.png", fallback);
		LocalDateTime at = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(fromName), ZoneId.systemDefault());
		assertEquals(LocalDateTime.of(2026, 12, 20, 16, 40, 12), at);
		assertEquals(fromName, ScreenshotSources.takenAt("2026-12-20_16.40.12_2.png", fallback), "two in one second");
		assertEquals(fallback, ScreenshotSources.takenAt("my best build.png", fallback));
		assertEquals(fallback, ScreenshotSources.takenAt("2026-13-45_99.99.99.png", fallback), "not a real date");
		assertEquals("Dec 20, 2026 · 4:40 PM", ScreenshotSources.whenText(fromName));
		assertEquals("4:40 PM", ScreenshotSources.timeText(fromName), "12-hour time only under a day heading");
	}

	@Test
	void dayHeadings() {
		LocalDate today = LocalDate.of(2026, 12, 20);
		assertEquals("Today", ScreenshotSources.dayLabel(today, today));
		assertEquals("Yesterday", ScreenshotSources.dayLabel(today.minusDays(1), today));
		assertEquals("Dec 18", ScreenshotSources.dayLabel(today.minusDays(2), today));
		assertEquals("Dec 18, 2025", ScreenshotSources.dayLabel(LocalDate.of(2025, 12, 18), today));
	}

	@Test
	void onlyDirectChildrenOfAFoundFolderAndCopiesNeverOverwrite() throws IOException {
		Path other = dir("acme/screenshots");
		assertTrue(ScreenshotSources.directlyIn(other.resolve("a.png"), List.of(other)));
		assertFalse(ScreenshotSources.directlyIn(other.resolve("../../secret.png"), List.of(other)));
		assertFalse(ScreenshotSources.directlyIn(other.resolve("sub/a.png"), List.of(other)));
		Path flint = dir("flint/screenshots");
		assertEquals(flint.resolve("a.png"), ScreenshotSources.freeName(flint, "a.png"));
		Files.writeString(flint.resolve("a.png"), "x");
		assertEquals(flint.resolve("a_1.png"), ScreenshotSources.freeName(flint, "a.png"));
	}
}
