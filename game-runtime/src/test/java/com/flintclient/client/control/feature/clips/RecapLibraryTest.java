package com.flintclient.client.control.feature.clips;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Recap's pure parts: the segment ring, the clip library on disk, settings and capture size. */
class RecapLibraryTest {

	@Test
	void ringReadsCsvOnceAndInOrder() {
		SegmentRing ring = new SegmentRing();
		assertEquals(2, ring.addFromCsv("seg000000.ts,0.000000,1.000000\nseg000001.ts,1.000000,2.016667\n"));
		// the list grows; lines already seen and a half-written line are ignored
		assertEquals(1, ring.addFromCsv("seg000000.ts,0.000000,1.000000\nseg000001.ts,1.000000,2.016667\nseg000002.ts,2.016667,3.0\nseg0000"));
		assertEquals(3, ring.size());
		assertEquals(3.0, ring.end(), 1e-9);
		assertEquals(3.0, ring.held(), 1e-9);
	}

	@Test
	void ringPicksOverlappingSegmentsAndPrunesOldOnes() {
		SegmentRing ring = new SegmentRing();
		for (int i = 0; i < 40; i++) {
			ring.add(new SegmentRing.Segment("s" + i, i, i + 1));
		}
		List<SegmentRing.Segment> pick = ring.pick(10.5, 40);
		assertEquals("s10", pick.get(0).file(), "starts at the keyframe before the asked start");
		assertEquals("s39", pick.get(pick.size() - 1).file());
		assertEquals(30, pick.size());
		// exactly on a boundary: no extra segment
		assertEquals("s10", ring.pick(10.0, 12).get(0).file());
		List<SegmentRing.Segment> old = ring.prune(33);
		assertEquals(6, old.size(), "keeps 33 s behind the newest end (40)");
		assertEquals("s6", ring.pick(0, 40).get(0).file());
	}

	@Test
	void concatListQuotesPaths(@TempDir Path dir) {
		String list = SegmentRing.concatList(List.of(new SegmentRing.Segment("it's.ts", 0, 1.5)), dir);
		assertTrue(list.startsWith("ffconcat version 1.0\n"));
		assertTrue(list.contains("it'\\''s.ts'"), list);
		assertTrue(list.contains("duration 1.500000"), list);
	}

	@Test
	void libraryWritesReadsListsRenamesExportsDeletes(@TempDir Path root) throws Exception {
		ClipLibrary lib = new ClipLibrary(root);
		Path a = lib.newClipFolder(1_700_000_000_000L);
		Path b = lib.newClipFolder(1_700_000_000_000L);
		assertFalse(a.equals(b), "same millisecond: a second folder");
		for (Path p : List.of(a, b)) {
			Files.write(p.resolve(ClipLibrary.VIDEO), new byte[1234]);
		}
		ClipLibrary.writeMeta(a, new ClipLibrary.Meta("", 1_700_000_000_000L, 1_699_999_970_000L, 30_000, 1920, 1080, 60, true, "26.3", "play.example.net", "h264_nvenc"));
		ClipLibrary.writeMeta(b, new ClipLibrary.Meta("Clutch", 1_700_000_100_000L, 1_700_000_070_000L, 30_000, 1280, 720, 30, false, "1.8.9", "", "libx264"));
		Files.createDirectories(lib.bufferDir().resolve("123"));
		Files.createDirectories(lib.defaultExportDir());
		Files.createDirectories(root.resolve("not-a-clip"));
		List<ClipInfo> all = lib.list();
		assertEquals(2, all.size(), "buffer, exports and folders without a clip aren't clips");
		assertEquals("Clutch", all.get(0).title(), "newest first");
		ClipInfo first = lib.find(a.getFileName().toString());
		assertNotNull(first);
		assertEquals(1234, first.sizeBytes());
		assertEquals(30_000, first.durationMs());
		assertTrue(first.hasAudio());
		assertEquals("26.3", first.minecraftVersion());
		assertNull(first.thumbnail());
		assertNull(first.povSidecar());
		Files.writeString(a.resolve(ClipLibrary.POV), "x");
		assertNotNull(lib.find(first.id()).povSidecar());

		ClipInfo renamed = lib.rename(first.id(), "  A:b/c?  ");
		assertEquals("A:b/c?", renamed.title());
		Path out = ClipLibrary.export(renamed, root.resolve("out"));
		assertEquals("A_b_c_.mp4", out.getFileName().toString());
		Path again = ClipLibrary.export(renamed, root.resolve("out"));
		assertEquals("A_b_c_ (2).mp4", again.getFileName().toString());
		assertEquals(1234, Files.size(again));

		assertTrue(lib.delete(first.id()));
		assertFalse(Files.exists(a), "the whole folder, sidecar included");
		assertFalse(lib.delete("..\\x"));
		assertFalse(lib.delete(".buffer"));
		assertNull(lib.find("../etc"));
	}

	@Test
	void exportDirFallsBackToDefault(@TempDir Path root) {
		ClipLibrary lib = new ClipLibrary(root);
		assertEquals(lib.defaultExportDir(), lib.exportDir(""));
		assertEquals(lib.defaultExportDir(), lib.exportDir("relative\\dir"));
		Path abs = root.resolve("Clips").toAbsolutePath();
		assertEquals(abs, lib.exportDir("\"" + abs + "\""));
	}

	@Test
	void fileNamesAreWindowsSafe() {
		assertEquals("_CON", ClipLibrary.fileName("CON"));
		assertEquals("clip", ClipLibrary.fileName("..."));
		assertEquals("a_b", ClipLibrary.fileName("a|b"));
	}

	@Test
	void settingsClampAndPersist(@TempDir Path dir) {
		ClipSettings s = new ClipSettings(true, 500, null, 75, null, null, true, 140, null).normalized();
		assertEquals(120, s.lengthSeconds());
		assertEquals(120, s.fps());
		assertEquals(100, s.audioVolume());
		assertEquals("", s.exportPath());
		assertEquals(10, s.withLength(3).lengthSeconds());
		Path file = dir.resolve("recap.json");
		ClipSettings custom = new ClipSettings(false, 90, ClipSettings.Resolution.P1440, 30, ClipSettings.Quality.ULTRA, ClipSettings.EncoderChoice.SOFTWARE,
			false, 40, "D:\\Clips");
		RecapEngine.writeSettings(file, custom);
		assertEquals(custom, RecapEngine.readSettings(file));
		assertEquals(ClipSettings.defaults(), RecapEngine.readSettings(dir.resolve("missing.json")));
	}

	@Test
	void captureSizeFollowsWindowAndNeverUpscales() {
		assertArrayEquals(new int[] {1920, 1080}, RecapEngine.captureSize(ClipSettings.Resolution.P1080, 3840, 2160));
		assertArrayEquals(new int[] {1280, 720}, RecapEngine.captureSize(ClipSettings.Resolution.P1080, 1280, 720));
		assertArrayEquals(new int[] {3840, 2160}, RecapEngine.captureSize(ClipSettings.Resolution.NATIVE, 3840, 2160));
		assertArrayEquals(new int[] {3840, 2160}, RecapEngine.captureSize(ClipSettings.Resolution.NATIVE, 5120, 2880));
		int[] odd = RecapEngine.captureSize(ClipSettings.Resolution.P720, 1001, 701);
		assertEquals(0, odd[0] % 2);
		assertEquals(0, odd[1] % 2);
	}
}
