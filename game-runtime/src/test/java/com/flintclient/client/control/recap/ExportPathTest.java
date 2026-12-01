package com.flintclient.client.control.recap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Recap's export folder as the player pastes it: what saves by itself, what is refused with a reason (and never stored), and
 * the revert (empty) meaning Recap's own folder.
 */
class ExportPathTest {
	@TempDir
	Path temp;

	private Path defaults() {
		return temp.resolve("flint").resolve("clips").resolve("exports");
	}

	@Test
	void emptyIsTheDefaultFolder() {
		ExportPath.Check check = ExportPath.check("", defaults());
		assertTrue(check.ok());
		assertEquals("", check.stored());
		assertEquals(defaults(), check.folder());
		assertEquals(defaults(), ExportPath.folder("", defaults()), "the revert arrow stores empty: Recap's own folder");
		assertEquals(defaults(), ExportPath.folder("   ", defaults()));
	}

	@Test
	void anExistingWritableFolderSavesAsPasted() throws Exception {
		Path videos = Files.createDirectories(temp.resolve("Videos"));
		ExportPath.Check check = ExportPath.check(videos.toString(), defaults());
		assertTrue(check.ok(), String.valueOf(check.error()));
		assertEquals(videos.toString(), check.stored());
		assertEquals(videos, ExportPath.folder(check.stored(), defaults()));
		try (var files = Files.list(videos)) {
			assertEquals(0, files.count(), "the write test leaves nothing behind");
		}
	}

	@Test
	void quotesSpacesAndATrailingSlashFromAPasteAreDropped() throws Exception {
		Path videos = Files.createDirectories(temp.resolve("My Clips"));
		ExportPath.Check check = ExportPath.check("  \"" + videos + java.io.File.separator + "\"  ", defaults());
		assertTrue(check.ok(), String.valueOf(check.error()));
		assertEquals(videos.toString(), check.stored());
	}

	@Test
	void aMissingFolderInsideAWritableOneIsFine() {
		Path later = temp.resolve("New").resolve("Deeper");
		ExportPath.Check check = ExportPath.check(later.toString(), defaults());
		assertTrue(check.ok(), String.valueOf(check.error()));
		assertEquals(later.toString(), check.stored());
		assertFalse(Files.exists(later), "checking makes no folder; Export does");
	}

	@Test
	void pastingTheDefaultFolderIsTheSameAsEmpty() {
		ExportPath.Check check = ExportPath.check(defaults().toString(), defaults());
		assertTrue(check.ok());
		assertEquals("", check.stored());
	}

	@Test
	void aRelativePathOrAVariableIsRefused() {
		for (String typed : new String[] {"Videos", "clips\\here", "%USERPROFILE%\\Videos", "~/Videos"}) {
			ExportPath.Check check = ExportPath.check(typed, defaults());
			assertFalse(check.ok(), typed);
			assertNotNull(check.error());
			assertTrue(check.error().startsWith("needs a full path"), check.error());
		}
	}

	@Test
	void aFileIsNotAFolder() throws Exception {
		Path file = Files.writeString(temp.resolve("clip.mp4"), "x");
		ExportPath.Check check = ExportPath.check(file.toString(), defaults());
		assertFalse(check.ok());
		assertEquals("that's a file, not a folder", check.error());
		ExportPath.Check under = ExportPath.check(file.resolve("inside").toString(), defaults());
		assertFalse(under.ok());
		assertEquals("clip.mp4 is a file", under.error());
	}

	@Test
	void badCharactersAMissingDriveAndLengthAreRefused() {
		if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win")) {
			ExportPath.Check check = ExportPath.check(temp + "\\a|b", defaults());
			assertFalse(check.ok());
			assertEquals("can't contain |", check.error());
			ExportPath.Check drive = ExportPath.check(freeDrive() + ":\\Nope\\Clips", defaults());
			assertFalse(drive.ok());
			assertTrue(drive.error().startsWith("no drive "), drive.error());
		}
		ExportPath.Check longOne = ExportPath.check(temp + "/" + "a".repeat(420), defaults());
		assertFalse(longOne.ok());
		assertEquals("path too long", longOne.error());
	}

	@Test
	void aStoredValueThatNoLongerReadsFallsBackToTheDefault() {
		assertEquals(defaults(), ExportPath.folder("relative\\path", defaults()));
	}

	@Test
	void wordsForTheScreens() {
		assertEquals("0:07", Recaps.time(7_400));
		assertEquals("1:30", Recaps.time(90_000));
		assertEquals("820 KB", Recaps.size(820_000));
		assertEquals("14.2 MB", Recaps.size(14_200_000));
		assertEquals("1.3 GB", Recaps.size(1_300_000_000L));
		ZoneId zone = ZoneId.of("UTC");
		LocalDate today = LocalDate.of(2026, 11, 20);
		long at = ZonedDateTime.of(2026, 11, 20, 14, 5, 0, 0, zone).toInstant().toEpochMilli();
		assertEquals("Today 14:05", Recaps.date(at, today, zone));
		assertEquals("Yesterday 14:05", Recaps.date(at - 86_400_000L, today, zone));
		assertEquals("Nov 3 14:05", Recaps.date(ZonedDateTime.of(2026, 11, 3, 14, 5, 0, 0, zone).toInstant().toEpochMilli(), today, zone));
	}

	private static char freeDrive() {
		for (char d = 'Z'; d > 'D'; d--) {
			if (!Files.exists(Path.of(d + ":\\"))) {
				return d;
			}
		}
		return 'Q';
	}
}
