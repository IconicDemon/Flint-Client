package com.flintclient.client.control.feature;

/**
 * Chat's message screenshot: where in the frame one message sits, and how far its picture reaches. The open chat draws the
 * message's lines over a solid background while the picture is taken; the picture is that background's box, cut back on the
 * right to just past the text (a short message makes a small picture). Platform-free; allocation-free but for the result.
 */
public final class ChatShotArea {
	private ChatShotArea() {
	}

	/**
	 * The box {@code x0 y0 x1 y1} in GUI pixels, in a frame {@code ratio} frame pixels per GUI pixel and {@code width} x
	 * {@code height} big, as frame pixels {x, y, w, h} kept inside the frame; null when nothing of it is in the frame.
	 */
	public static int[] toFrame(float x0, float y0, float x1, float y1, double ratio, int width, int height) {
		int left = Math.max(0, (int) Math.floor(x0 * ratio));
		int top = Math.max(0, (int) Math.floor(y0 * ratio));
		int right = Math.min(width, (int) Math.ceil(x1 * ratio));
		int bottom = Math.min(height, (int) Math.ceil(y1 * ratio));
		if (right - left < 2 || bottom - top < 2) {
			return null;
		}
		return new int[] {left, top, right - left, bottom - top};
	}

	/**
	 * The background colour of the picture {@code argb}: its pixel at column {@code x}, row {@code y}: left of the text and right
	 * of the message's tag bar (Minecraft marks some messages with a bar at the very left).
	 */
	public static int background(int[] argb, int width, int x, int y) {
		if (argb.length == 0 || width <= 0) {
			return 0;
		}
		int height = argb.length / width;
		return argb[Math.max(0, Math.min(height - 1, y)) * width + Math.max(0, Math.min(width - 1, x))];
	}

	/**
	 * How wide the picture {@code argb} ({@code width} x {@code height}, rows top first) needs to be: up to the last column
	 * holding anything but {@code background}, plus {@code pad} columns, never wider than it is. A box of background only
	 * keeps its full width.
	 */
	public static int trimmedWidth(int[] argb, int width, int height, int pad, int background) {
		if (width <= 0 || height <= 0 || argb.length < width * height) {
			return Math.max(0, width);
		}
		for (int x = width - 1; x >= 0; x--) {
			for (int y = 0; y < height; y++) {
				if (!near(argb[y * width + x], background)) {
					return Math.min(width, x + 1 + Math.max(0, pad));
				}
			}
		}
		return width;
	}

	/** Whether two colours look the same (a step or two apart per channel: blending rounds differently across GPUs). */
	static boolean near(int a, int b) {
		for (int shift = 0; shift <= 16; shift += 8) {
			if (Math.abs((a >> shift & 0xFF) - (b >> shift & 0xFF)) > 2) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Paints the top {@code rows} rows of {@code argb} ({@code width} wide), from column {@code fromX} on, in {@code background}:
	 * the message's first line starts with a blank pixel row, where the line above's underline can reach down.
	 */
	public static void clearTop(int[] argb, int width, int height, int rows, int fromX, int background) {
		if (width <= 0 || height <= 0 || argb.length < width * height) {
			return;
		}
		int start = Math.max(0, Math.min(width, fromX));
		int n = Math.min(height, Math.max(0, rows));
		// That underline's shadow falls one pixel right and one down, into the first text row, a quarter as bright: it goes too
		// (the message's own letters there are full colour).
		for (int y = n; y < Math.min(height, 2 * n); y++) {
			for (int x = Math.max(start, n); x < width; x++) {
				int above = argb[(y - n) * width + x - n];
				if (!near(above, background) && near(argb[y * width + x], shadow(above))) {
					argb[y * width + x] = background;
				}
			}
		}
		for (int y = 0; y < n; y++) {
			java.util.Arrays.fill(argb, y * width + start, (y + 1) * width, background);
		}
	}

	/** Minecraft's text shadow of {@code argb}: each colour channel at a quarter. */
	static int shadow(int argb) {
		return argb & 0xFF000000 | (argb & 0xFCFCFC) >> 2;
	}

	/** The rows {@code [x, x + w)} of {@code argb} ({@code fullWidth} wide), opaque, as a new picture {@code w} wide. */
	public static int[] cropColumns(int[] argb, int fullWidth, int height, int w) {
		int[] out = new int[w * height];
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < w; x++) {
				out[y * w + x] = argb[y * fullWidth + x] | 0xFF000000;
			}
		}
		return out;
	}
}
