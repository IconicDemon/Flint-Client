package com.flintclient.client.control.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.image.BufferedImage;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class ImageClipboardToolsTest {
	@TempDir
	Path dir;

	@Test
	@DisabledOnOs(value = OS.WINDOWS, disabledReason = "Windows refuses a file name holding a double quote; the command is macOS-only")
	void aFileNameNeverBecomesPartOfTheAppleScript() {
		Path evil = dir.resolve("x\" & (do shell script \"touch /tmp/pwned\") & \".png");
		List<String> command = ImageClipboardTools.macCommand(evil);
		assertEquals("osascript", command.get(0));
		assertEquals(evil.toAbsolutePath().toString(), command.get(command.size() - 1), "the path is the script's argument");
		for (int i = 1; i < command.size() - 1; i++) {
			assertFalse(command.get(i).contains("pwned"), "no script line holds the file name: " + command.get(i));
		}
	}

	@Test
	void pngAndJpegAreReadWhateverTheirName() throws Exception {
		BufferedImage image = new BufferedImage(8, 4, BufferedImage.TYPE_INT_RGB);
		Path jpeg = dir.resolve("shot.png");
		javax.imageio.ImageIO.write(image, "jpg", jpeg.toFile());
		BufferedImage read = ImageClipboardTools.readCapped(jpeg);
		assertNotNull(read);
		assertEquals(8, read.getWidth());
		Path png = dir.resolve("shot.jpg");
		javax.imageio.ImageIO.write(image, "png", png.toFile());
		assertNotNull(ImageClipboardTools.readCapped(png));
	}

	@Test
	void hugeAndOversizedFilesAreRefusedBeforeDecoding() throws Exception {
		// A PNG whose header claims 65536 x 65536: refused by the header, never decoded.
		BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
		Path png = dir.resolve("huge.png");
		javax.imageio.ImageIO.write(image, "png", png.toFile());
		byte[] bytes = Files.readAllBytes(png);
		bytes[16] = 0; bytes[17] = 1; bytes[18] = 0; bytes[19] = 0;
		bytes[20] = 0; bytes[21] = 1; bytes[22] = 0; bytes[23] = 0;
		Files.write(png, bytes);
		assertNull(ImageClipboardTools.readCapped(png));
		// A file over the byte cap (sparse, so the test writes almost nothing).
		Path big = dir.resolve("big.png");
		try (RandomAccessFile file = new RandomAccessFile(big.toFile(), "rw")) {
			file.setLength(ImageClipboardTools.MAX_FILE_BYTES + 1);
		}
		assertNull(ImageClipboardTools.readCapped(big));
		assertNull(ImageClipboardTools.readCapped(dir.resolve("missing.png")));
	}
}
