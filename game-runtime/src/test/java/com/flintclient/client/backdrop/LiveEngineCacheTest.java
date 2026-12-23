package com.flintclient.client.backdrop;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The live background's still cache keeps only the stills used most lately, and the sky covers that still have theirs. */
class LiveEngineCacheTest {
	@TempDir
	Path dir;

	private Path file(String name, long time) throws Exception {
		Path f = dir.resolve(name);
		Files.write(f, new byte[] {1});
		f.toFile().setLastModified(time);
		return f;
	}

	@Test
	void keepsTheStillsUsedMostLately() throws Exception {
		Path[] stills = new Path[9];
		for (int k = 0; k < stills.length; k++) {
			stills[k] = file("look6-game-1920x1080-spot" + k + ".png", 1_000_000_000L + k * 60_000L);
		}
		Path oldLook = file("look5-game-1923x1082-title.png", 900_000_000L);
		Path keptCover = file("cover-look6-game-1920x1080-spot8.png", 1_000_000_000L);
		Path lostCover = file("cover-look6-game-1920x1080-spot0.png", 1_000_000_000L);
		Path other = file("weak-machine.txt", 1_000_000_000L);
		LiveEngine.prune(dir, 6);
		for (int k = 0; k < stills.length; k++) {
			assertTrue(Files.exists(stills[k]) == (k >= 3), "still " + k);
		}
		assertFalse(Files.exists(oldLook));
		assertTrue(Files.exists(keptCover));
		assertFalse(Files.exists(lostCover));
		assertTrue(Files.exists(other));
	}

	@Test
	void fewerThanTheLimitStay() throws Exception {
		Path a = file("look6-game-1280x720-title.png", 1_000_000_000L);
		Path b = file("look6-game-1280x720-join.png", 1_000_000_000L);
		LiveEngine.prune(dir, 6);
		assertTrue(Files.exists(a));
		assertTrue(Files.exists(b));
	}
}
