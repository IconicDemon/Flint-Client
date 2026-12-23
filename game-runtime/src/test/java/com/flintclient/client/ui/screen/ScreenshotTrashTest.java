package com.flintclient.client.ui.screen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Undo puts a screenshot back where the gallery will look for it (a fake folder tree, never the real one). */
class ScreenshotTrashTest {
	@TempDir
	Path root;

	@Test
	void restoreReturnsWhereThePictureWentBack() throws Exception {
		Path shots = Files.createDirectories(root.resolve("screenshots"));
		Path trashed = Files.writeString(root.resolve("1-1-2026-12-20_16.40.12.png"), "a");
		Path original = shots.resolve("2026-12-20_16.40.12.png");
		assertEquals(original, ScreenshotTrash.restore(trashed, original));
		assertEquals("a", Files.readString(original));
	}

	@Test
	void aNameTakenSinceGetsMinecraftsCopyName() throws Exception {
		Path shots = Files.createDirectories(root.resolve("screenshots"));
		Path original = Files.writeString(shots.resolve("2026-12-20_16.40.12.png"), "new");
		Path trashed = Files.writeString(root.resolve("1-1-2026-12-20_16.40.12.png"), "old");
		Path back = ScreenshotTrash.restore(trashed, original);
		assertEquals(shots.resolve("2026-12-20_16.40.12_1.png"), back, "one naming scheme: name_1.png, as Save to Flint and the app");
		assertEquals("old", Files.readString(back));
		assertEquals("new", Files.readString(original));
	}

	@Test
	void aMissingTrashFileIsReportedNotInvented() {
		Path shots = root.resolve("screenshots");
		assertNull(ScreenshotTrash.restore(root.resolve("gone.png"), shots.resolve("gone.png")));
		assertTrue(Files.isDirectory(shots) || !Files.exists(shots));
	}
}
