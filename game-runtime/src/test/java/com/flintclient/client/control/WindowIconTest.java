package com.flintclient.client.control;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** The game window's icon (WindowIcon): Flint's flame at every size, the launcher's own pictures, Windows and Linux only. */
class WindowIconTest {
	@Test
	void everySizeIsAWholeSquarePictureWithSeeThroughCorners() throws IOException {
		List<byte[]> pngs = WindowIcon.pngs();
		assertEquals(WindowIcon.SIZES.length, pngs.size(), "a size is missing or broken, so Minecraft's icon would stay");
		for (int i = 0; i < WindowIcon.SIZES.length; i++) {
			int size = WindowIcon.SIZES[i];
			assertTrue(WindowIcon.isPng(pngs.get(i), size), size + " isn't a " + size + "x" + size + " PNG");
			BufferedImage image = ImageIO.read(new ByteArrayInputStream(pngs.get(i)));
			assertNotNull(image, size + " doesn't decode");
			assertEquals(size, image.getWidth());
			assertEquals(size, image.getHeight());
			assertTrue(image.getColorModel().hasAlpha(), size + " has no transparency");
			assertEquals(0, image.getRGB(0, 0) >>> 24, size + "'s corner isn't see-through");
			assertTrue(image.getRGB(size / 2, size / 2) >>> 24 > 0, size + " is empty in the middle");
		}
	}

	@Test
	void largestFirstAsMinecraftHandsThem() {
		for (int i = 1; i < WindowIcon.SIZES.length; i++) {
			assertTrue(WindowIcon.SIZES[i - 1] > WindowIcon.SIZES[i]);
		}
		assertEquals(16, WindowIcon.SIZES[WindowIcon.SIZES.length - 1], "1.8.9 and 1.19.2 need the 16 px picture");
	}

	@Test
	void streamsHandEachSizeAndNothingElse() throws IOException {
		for (int size : new int[] {16, 32}) {
			try (InputStream in = WindowIcon.stream(size)) {
				assertNotNull(in);
				assertTrue(WindowIcon.isPng(in.readAllBytes(), size));
			}
		}
		assertNull(WindowIcon.stream(20));
	}

	@Test
	void brokenBytesAreNoPicture() {
		assertFalse(WindowIcon.isPng(new byte[0], 16));
		assertFalse(WindowIcon.isPng(new byte[64], 16));
		assertFalse(WindowIcon.isPng(WindowIcon.pngs().get(0), 16), "the 256 px picture passed as 16 px");
	}

	@Test
	void windowsAndLinuxOnlyAndItCanBeTurnedOff() {
		assertTrue(WindowIcon.wanted("Windows 11", null));
		assertTrue(WindowIcon.wanted("Linux", null));
		assertFalse(WindowIcon.wanted("Mac OS X", null), "macOS keeps Minecraft's Dock icon");
		assertFalse(WindowIcon.wanted("Windows 11", "false"));
		assertTrue(WindowIcon.wanted("Linux", "true"));
	}

	/** The same flame as the launcher: its icon.ico's pictures (16, 32, 48, 64, 256) and its 128 px PNG, byte for byte. */
	@Test
	void theLaunchersOwnFlame() throws IOException {
		Path icons = launcherIcons();
		assumeTrue(icons != null, "the launcher's icons aren't beside this checkout");
		Map<Integer, byte[]> fromIco = icoPictures(Files.readAllBytes(icons.resolve("icon.ico")));
		List<byte[]> pngs = WindowIcon.pngs();
		for (int i = 0; i < WindowIcon.SIZES.length; i++) {
			int size = WindowIcon.SIZES[i];
			byte[] launcher = size == 128 ? Files.readAllBytes(icons.resolve("128x128.png")) : fromIco.get(size);
			assertNotNull(launcher, "the launcher has no " + size + " px picture");
			assertArrayEquals(launcher, pngs.get(i), size + " px isn't the launcher's picture");
		}
	}

	private static Path launcherIcons() {
		for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
			Path icons = dir.resolve("app/src-tauri/icons");
			if (Files.isRegularFile(icons.resolve("icon.ico"))) {
				return icons;
			}
		}
		return null;
	}

	private static Map<Integer, byte[]> icoPictures(byte[] ico) {
		ByteBuffer b = ByteBuffer.wrap(ico).order(ByteOrder.LITTLE_ENDIAN);
		Map<Integer, byte[]> out = new HashMap<>();
		int count = b.getShort(4) & 0xFFFF;
		for (int i = 0; i < count; i++) {
			int entry = 6 + i * 16;
			int width = ico[entry] == 0 ? 256 : ico[entry] & 0xFF;
			int length = b.getInt(entry + 8);
			int offset = b.getInt(entry + 12);
			byte[] picture = new byte[length];
			System.arraycopy(ico, offset, picture, 0, length);
			out.put(width, picture);
		}
		return out;
	}
}
