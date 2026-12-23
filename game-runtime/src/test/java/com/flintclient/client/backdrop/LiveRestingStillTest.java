package com.flintclient.client.backdrop;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Live off (a slow machine): its last still from disk, still; with none, nothing (the caller's flat backdrop). */
class LiveRestingStillTest {
	@TempDir
	Path dir;

	private File still(String name, int w, int h, int argb) throws IOException {
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				img.setRGB(x, y, argb);
			}
		}
		File f = dir.resolve(name).toFile();
		ImageIO.write(img, "png", f);
		return f;
	}

	private static String name(String size, String spot) {
		return "look" + LiveEngine.LOOK + "-26.4.1-snow-" + size + "-" + spot + ".png";
	}

	@Test
	void noStillMeansTheFlatBackdrop() throws IOException {
		assertNull(LiveRestingStill.read(dir, 1920, 1080), "an empty cache: nothing (the flat backdrop)");
		// Only other places, an older look and sky covers: still nothing for the title.
		still(name("64x36", "singleplayer"), 64, 36, 0xFF112233);
		still("look1-26.4.1-64x36-title.png", 64, 36, 0xFF112233);
		still("cover-" + name("64x36", "title"), 64, 36, 0xFF112233);
		assertNull(LiveRestingStill.read(dir, 64, 36));
		assertNull(LiveRestingStill.read(dir.resolve("missing"), 64, 36), "no cache folder at all");
	}

	@Test
	void theLastStillShowsAsItIs() throws IOException {
		still(name("32x18", "title"), 32, 18, 0xFF203040);
		LiveRestingStill.Picture p = LiveRestingStill.read(dir, 1920, 1080);
		assertNotNull(p, "the still kept on disk");
		assertEquals(32, p.w());
		assertEquals(18, p.h());
		assertEquals(0xFF203040, p.argb()[0]);
		assertEquals(32 * 18, p.argb().length);
	}

	@Test
	void theWindowsOwnSizeFirstElseTheLargest() throws IOException {
		still(name("32x18", "title"), 32, 18, 0xFF010101);
		still(name("96x54", "title"), 96, 54, 0xFF020202);
		still(name("64x36", "title"), 64, 36, 0xFF030303);
		assertEquals(name("64x36", "title"), LiveRestingStill.pick(dir, 64, 36).getName());
		assertEquals(name("96x54", "title"), LiveRestingStill.pick(dir, 1920, 1080).getName());
		assertEquals(0xFF020202, LiveRestingStill.read(dir, 2560, 1440).argb()[0]);
	}

	@Test
	void sizesAreReadFromTheName() {
		assertArrayEquals(new int[] {1920, 1080}, LiveRestingStill.size("look7-26.4.1-snow-1920x1080-title.png"));
		assertArrayEquals(new int[] {3840, 2160}, LiveRestingStill.size("look7-game-3840x2160-title.png"));
		assertNull(LiveRestingStill.size("look7-game-title.png"));
	}
}
