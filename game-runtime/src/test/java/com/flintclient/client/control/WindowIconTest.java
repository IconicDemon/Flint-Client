package com.flintclient.client.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * The game window's icon (WindowIcon): Minecraft's own on every line, Flint ships no picture of its own; on Windows the SDL
 * window class gets the size of Minecraft's pictures that suits it.
 */
class WindowIconTest {
	/** Minecraft's icon sizes, in the order IconSet.getStandardIcons hands them. */
	private static final int[] MINECRAFT_SIZES = {256, 128, 48, 32, 16};

	@Test
	void flintShipsNoWindowIconOfItsOwn() {
		for (int size : new int[] {16, 32, 48, 64, 128, 256}) {
			assertNull(WindowIcon.class.getResource("/assets/flintclient/textures/window/icon_" + size + ".png"),
				"a Flint window icon picture is back in the jar (" + size + " px): the game window must keep Minecraft's");
		}
	}

	@Test
	void sideReadsASquarePngsHeader() {
		for (int size : MINECRAFT_SIZES) {
			assertEquals(size, WindowIcon.side(png(size, size)));
		}
		assertEquals(0, WindowIcon.side(png(32, 16)), "not square");
		assertEquals(0, WindowIcon.side(null));
		assertEquals(0, WindowIcon.side(new byte[0]));
		assertEquals(0, WindowIcon.side(new byte[64]));
		byte[] broken = png(32, 32);
		broken[13] = 'X';
		assertEquals(0, WindowIcon.side(broken), "no IHDR chunk");
	}

	@Test
	void picksTheSmallestPictureAtLeastAsBig() {
		List<byte[]> minecraft = minecraftLike();
		assertEquals(16, WindowIcon.side(WindowIcon.pick(minecraft, 16)), "small icon at 100%");
		assertEquals(32, WindowIcon.side(WindowIcon.pick(minecraft, 20)), "small icon at 125%: scaled down from 32");
		assertEquals(32, WindowIcon.side(WindowIcon.pick(minecraft, 32)), "big icon at 100%");
		assertEquals(48, WindowIcon.side(WindowIcon.pick(minecraft, 40)), "big icon at 125%");
		assertEquals(48, WindowIcon.side(WindowIcon.pick(minecraft, 48)), "big icon at 150%");
		assertEquals(128, WindowIcon.side(WindowIcon.pick(minecraft, 64)), "big icon at 200%: Minecraft has no 64");
		assertEquals(256, WindowIcon.side(WindowIcon.pick(minecraft, 300)), "bigger than any: the biggest");
	}

	@Test
	void anyOrderAndBrokenPicturesSkipped() {
		List<byte[]> mixed = new ArrayList<>(minecraftLike());
		java.util.Collections.reverse(mixed);
		mixed.add(0, new byte[] {1, 2, 3});
		mixed.add(png(24, 12));
		assertEquals(32, WindowIcon.side(WindowIcon.pick(mixed, 24)));
		byte[] only = png(16, 16);
		assertSame(only, WindowIcon.pick(List.of(new byte[10], only), 32), "only one good picture: that one");
		assertNull(WindowIcon.pick(List.of(), 32));
		assertNull(WindowIcon.pick(List.of(new byte[40]), 32));
	}

	@Test
	void classIconOnWindowsOnly() {
		assertTrue(WindowIcon.classIconWanted("Windows 11"));
		assertTrue(WindowIcon.classIconWanted("Windows 10"));
		assertFalse(WindowIcon.classIconWanted("Linux"), "no window class icon on Linux: the window's own icon is Minecraft's");
		assertFalse(WindowIcon.classIconWanted("Mac OS X"), "macOS keeps Minecraft's Dock icon");
	}

	private static List<byte[]> minecraftLike() {
		return Arrays.stream(MINECRAFT_SIZES).mapToObj(size -> png(size, size)).toList();
	}

	private static byte[] png(int width, int height) {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		image.setRGB(width / 2, height / 2, 0xFF5D9E3A);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try {
			ImageIO.write(image, "png", out);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return out.toByteArray();
	}
}
