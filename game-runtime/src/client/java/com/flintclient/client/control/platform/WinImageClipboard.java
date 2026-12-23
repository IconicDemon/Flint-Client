package com.flintclient.client.control.platform;

import com.sun.jna.Function;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

/**
 * An image onto the Windows clipboard through user32 and kernel32 (JNA, which every Minecraft line ships), for when Java's own
 * clipboard can't be used in the game (Minecraft starts Java without a window toolkit, and on some lines that can't be
 * undone). The picture goes up twice: as a device-independent bitmap, which every program pastes, and as a PNG, which
 * browsers and chat programs prefer. Windows only; false when any step fails (nothing is left half-written: the clipboard
 * is closed either way). Any thread. Public for 1.8.9's screenshots gallery (platform/MenuHost there), which has no
 * Screenshot mod of this kind.
 */
public final class WinImageClipboard {
	public static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");
	private static final int CF_DIB = 8;
	private static final int GMEM_MOVEABLE = 0x0002;

	private WinImageClipboard() {
	}

	public static synchronized boolean copy(BufferedImage image) {
		if (!WINDOWS) {
			return false;
		}
		try {
			byte[] dib = dib(image);
			byte[] png = png(image);
			Function open = user32("OpenClipboard");
			Function close = user32("CloseClipboard");
			if (!opened(open)) {
				return false;
			}
			try {
				if (user32("EmptyClipboard").invokeInt(new Object[0]) == 0) {
					return false;
				}
				boolean ok = put(CF_DIB, dib);
				int pngFormat = user32("RegisterClipboardFormatW").invokeInt(new Object[] {new WString("PNG")});
				if (ok && pngFormat != 0 && png != null) {
					put(pngFormat, png);
				}
				return ok;
			} finally {
				close.invokeInt(new Object[0]);
			}
		} catch (Throwable e) {
			return false;
		}
	}

	/** Opens the clipboard, trying a few times: another program may have it open for a moment. */
	private static boolean opened(Function open) throws InterruptedException {
		for (int attempt = 0; attempt < 10; attempt++) {
			if (open.invokeInt(new Object[] {Pointer.NULL}) != 0) {
				return true;
			}
			Thread.sleep(20);
		}
		return false;
	}

	/** {@code data} in global memory handed to the clipboard as {@code format} (which then owns it). */
	private static boolean put(int format, byte[] data) {
		Pointer memory = kernel32("GlobalAlloc").invokePointer(new Object[] {GMEM_MOVEABLE, (long) data.length});
		if (memory == null) {
			return false;
		}
		Pointer at = kernel32("GlobalLock").invokePointer(new Object[] {memory});
		if (at == null) {
			kernel32("GlobalFree").invokePointer(new Object[] {memory});
			return false;
		}
		at.write(0, data, 0, data.length);
		kernel32("GlobalUnlock").invokeInt(new Object[] {memory});
		if (user32("SetClipboardData").invokePointer(new Object[] {format, memory}) == null) {
			kernel32("GlobalFree").invokePointer(new Object[] {memory});
			return false;
		}
		return true;
	}

	/** A 32-bit bottom-up BITMAPINFOHEADER bitmap (BGRA rows, last row first). */
	static byte[] dib(BufferedImage image) {
		int w = image.getWidth();
		int h = image.getHeight();
		byte[] out = new byte[40 + w * h * 4];
		int[] header = {40, w, h};
		for (int i = 0; i < header.length; i++) {
			putInt(out, i * 4, header[i]);
		}
		// biPlanes 1, biBitCount 32, biCompression BI_RGB (0), biSizeImage.
		out[12] = 1;
		out[14] = 32;
		putInt(out, 20, w * h * 4);
		int[] row = new int[w];
		for (int y = 0; y < h; y++) {
			image.getRGB(0, h - 1 - y, w, 1, row, 0, w);
			int base = 40 + y * w * 4;
			for (int x = 0; x < w; x++) {
				int argb = row[x];
				out[base + x * 4] = (byte) argb;
				out[base + x * 4 + 1] = (byte) (argb >> 8);
				out[base + x * 4 + 2] = (byte) (argb >> 16);
				out[base + x * 4 + 3] = (byte) (argb >>> 24);
			}
		}
		return out;
	}

	private static void putInt(byte[] out, int at, int value) {
		out[at] = (byte) value;
		out[at + 1] = (byte) (value >> 8);
		out[at + 2] = (byte) (value >> 16);
		out[at + 3] = (byte) (value >>> 24);
	}

	private static byte[] png(BufferedImage image) {
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			return javax.imageio.ImageIO.write(image, "png", bytes) ? bytes.toByteArray() : null;
		} catch (Exception e) {
			return null;
		}
	}

	private static Function user32(String name) {
		return Function.getFunction("user32", name, Function.ALT_CONVENTION);
	}

	private static Function kernel32(String name) {
		return Function.getFunction("kernel32", name, Function.ALT_CONVENTION);
	}
}
