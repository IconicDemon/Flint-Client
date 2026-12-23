package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The gallery's reads: wide pictures shown scaled down, limits checked before decoding. */
class ScaledPictureTest {
	@TempDir
	Path dir;

	private Path write(String name, int w, int h, String format) throws Exception {
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		image.setRGB(0, 0, 0xFF3366);
		Path file = dir.resolve(name);
		assertTrue(ImageIO.write(image, format, file.toFile()));
		return file;
	}

	@Test
	void anUltrawideScreenshotShowsScaledDown() throws Exception {
		ScaledPicture read = ScaledPicture.read(write("wide.png", 5120, 1440, "png"), 4096);
		assertNotNull(read, "over 4096 across: still shown");
		assertEquals(5120, read.sourceWidth());
		assertEquals(1440, read.sourceHeight());
		assertEquals(2560, read.pixels().width());
		assertEquals(720, read.pixels().height());
		assertEquals(0xFF3366, read.pixels().argb()[0] & 0xFFFFFF, "colours stay ARGB");
	}

	@Test
	void anOrdinaryScreenshotIsReadAsIsWhateverItsName() throws Exception {
		ScaledPicture png = ScaledPicture.read(write("a.png", 1920, 1080, "png"), 4096);
		assertNotNull(png);
		assertEquals(1920, png.pixels().width());
		ScaledPicture jpeg = ScaledPicture.read(write("b.png", 640, 360, "jpg"), 4096);
		assertNotNull(jpeg, "a JPEG named .png");
		assertEquals(640, jpeg.pixels().width());
	}

	@Test
	void limitsAreCheckedBeforeDecoding() throws Exception {
		// A header claiming 65536 x 65536: refused by the header.
		Path huge = write("huge.png", 1, 1, "png");
		byte[] bytes = Files.readAllBytes(huge);
		bytes[16] = 0; bytes[17] = 1; bytes[18] = 0; bytes[19] = 0;
		bytes[20] = 0; bytes[21] = 1; bytes[22] = 0; bytes[23] = 0;
		Files.write(huge, bytes);
		assertNull(ScaledPicture.read(huge, 4096));
		// Over 64 MB (sparse): refused by its size, never read.
		Path big = dir.resolve("big.png");
		try (RandomAccessFile file = new RandomAccessFile(big.toFile(), "rw")) {
			file.setLength(ScaledPicture.MAX_FILE_BYTES + 1);
		}
		assertNull(ScaledPicture.read(big, 4096));
		assertNull(ScaledPicture.read(Files.writeString(dir.resolve("notes.png"), "not a picture"), 4096));
	}

	@Test
	void theStepKeepsTheLongestSideWithinTheLimit() {
		assertEquals(1, ScaledPicture.step(4096, 2304, 4096));
		assertEquals(2, ScaledPicture.step(4097, 100, 4096));
		assertEquals(4, ScaledPicture.step(100, 15360, 4096));
	}
}
