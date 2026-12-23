package com.flintclient.client.backdrop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Flint Live never opens on an empty title (review 12-22 T6): the menu-gone rule, the first picture, the quick picture. */
class LiveStartTest {
	private static final long MS = 1_000_000L;
	private static final long S = 1_000_000_000L;

	@TempDir
	Path dir;

	@Test
	void aLongFrameIsNotTheMenuGone() {
		// 1.8.9: the title painted at 10 s (frame 500), then one frame of 1.2 s (its first frame, a window change, a screenshot):
		// no frame finished meanwhile, so the first build goes on.
		assertFalse(LiveStart.away(10 * S + 1200 * MS, 10 * S, 500, 500));
		assertFalse(LiveStart.away(10 * S + 1200 * MS, 10 * S, 501, 500), "the long frame itself ending is one frame");
		// Even a 5 s stall (a dragged window on Windows holds the render thread) keeps it.
		assertFalse(LiveStart.away(15 * S, 10 * S, 501, 500));
	}

	@Test
	void framesWithoutLiveAreTheMenuGone() {
		// A world's loading screen or a screen without Live: frames go by, nothing paints Live.
		assertTrue(LiveStart.away(10 * S + 1100 * MS, 10 * S, 500 + LiveStart.AWAY_FRAMES, 500));
		assertFalse(LiveStart.away(10 * S + 900 * MS, 10 * S, 560, 500), "under a second: still the menu (a screen change)");
	}

	@Test
	void neverPaintedOrNoFrameCountFallsBackToTheClock() {
		assertFalse(LiveStart.away(100 * S, 0, 9000, 0), "never painted: not gone (the game is still starting)");
		// A line whose frame hook never ran counts no frames: the clock alone, as before.
		assertTrue(LiveStart.away(10 * S + 1100 * MS, 10 * S, 0, 0));
		assertFalse(LiveStart.away(10 * S + 900 * MS, 10 * S, 0, 0));
	}

	@Test
	void keptStillNamesAreRead() {
		LiveStart.Kept k = LiveStart.parse("look8-26.4.1-snow-1920x1080-title.png");
		assertNotNull(k);
		assertEquals(8, k.look());
		assertEquals("26.4.1", k.source());
		assertTrue(k.snow());
		assertEquals(1920, k.w());
		assertEquals(1080, k.h());
		assertEquals("title", k.spot());
		LiveStart.Kept g = LiveStart.parse("look7-game-1366x768-singleplayer.png");
		assertNotNull(g);
		assertEquals("game", g.source());
		assertFalse(g.snow());
		assertEquals("singleplayer", g.spot());
		LiveStart.Kept dashed = LiveStart.parse("look8-26.4-rc1-snow-854x480-title.png");
		assertNotNull(dashed);
		assertEquals("26.4-rc1", dashed.source());
		assertNull(LiveStart.parse("cover-look8-26.4.1-snow-1920x1080-title.png"), "a sky cover is not a still");
		assertNull(LiveStart.parse("pano8-26.4.1-1792-f0.png"));
		assertNull(LiveStart.parse("look8-26.4.1-title.png"), "no size");
		assertNull(LiveStart.parse("lookX-26.4.1-1920x1080-title.png"));
		assertNull(LiveStart.parse("look8-26.4.1-snow-1920x1080-title.png.tmp"));
	}

	private File still(String name, long time) throws IOException {
		BufferedImage img = new BufferedImage(32, 18, BufferedImage.TYPE_INT_RGB);
		File f = dir.resolve(name).toFile();
		ImageIO.write(img, "png", f);
		assertTrue(f.setLastModified(time));
		return f;
	}

	@Test
	void noKeptTitleStillMeansNoFirstPicture() throws IOException {
		assertNull(LiveStart.firstStill(dir, 8, "26.4.1", true), "a first launch: nothing (the game's panorama shows)");
		assertNull(LiveStart.firstStill(dir.resolve("missing"), 8, "26.4.1", true), "no cache folder at all");
		still("look8-26.4.1-snow-1920x1080-singleplayer.png", 1_000_000);
		still("cover-look8-26.4.1-snow-1920x1080-title.png", 1_000_000);
		still("look9-26.4.1-snow-1920x1080-title.png", 1_000_000);
		assertNull(LiveStart.firstStill(dir, 8, "26.4.1", true), "other places, sky covers and a newer look never show first");
	}

	@Test
	void theNewestTitleStillOfThisLookShowsFirstAtAnySize() throws IOException {
		still("look8-26.4.1-snow-1366x768-title.png", 1_000_000);
		File newest = still("look8-26.4.1-snow-1920x1080-title.png", 2_000_000);
		still("look8-26.4.1-snow-2560x1440-title.png", 1_500_000);
		assertEquals(newest, LiveStart.firstStill(dir, 8, "26.4.1", true), "the size the player used last");
	}

	@Test
	void thisLookBeforeAnOlderOneThenTheSameTexturesAndSky() throws IOException {
		File old = still("look7-26.4.1-snow-1920x1080-title.png", 9_000_000);
		assertEquals(old, LiveStart.firstStill(dir, 8, "26.4.1", true), "an older look's still beats an empty title");
		File otherSky = still("look8-26.4.1-1920x1080-title.png", 1_000_000);
		assertEquals(otherSky, LiveStart.firstStill(dir, 8, "26.4.1", true), "this look first, even older on disk");
		File game = still("look8-game-snow-1920x1080-title.png", 500_000);
		assertEquals(otherSky, LiveStart.firstStill(dir, 8, "26.4.1", true), "the same textures before the same sky");
		File same = still("look8-26.4.1-snow-1920x1080-title.png", 100_000);
		assertEquals(same, LiveStart.firstStill(dir, 8, "26.4.1", true), "the same textures and sky first of all");
		assertEquals(game, LiveStart.firstStill(dir, 8, "game", true));
	}

	@Test
	void aQuickPictureOnlyWithNothingShownAndNothingKept() {
		assertTrue(LiveStart.preview(true, false), "a first launch's first frames");
		assertFalse(LiveStart.preview(true, true), "kept on disk: it is read at once instead");
		assertFalse(LiveStart.preview(false, false), "something already shows (a still of another size covers the window)");
	}

	@Test
	void aBetterStillReplacesTheOneShown() {
		assertTrue(LiveStart.replaces(LiveStart.OTHER_SIZE, LiveStart.NONE));
		assertTrue(LiveStart.replaces(LiveStart.OWN_SIZE, LiveStart.OTHER_SIZE), "the window's own size over a covering one");
		assertTrue(LiveStart.replaces(LiveStart.ENGINE, LiveStart.OWN_SIZE));
		assertFalse(LiveStart.replaces(LiveStart.OTHER_SIZE, LiveStart.OWN_SIZE), "a late first pick never undoes a sharper one");
		assertFalse(LiveStart.replaces(LiveStart.OTHER_SIZE, LiveStart.OTHER_SIZE), "no swap between equals (no extra fades)");
	}
}
