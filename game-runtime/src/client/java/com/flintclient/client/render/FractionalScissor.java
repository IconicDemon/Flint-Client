package com.flintclient.client.render;

/**
 * A GUI-unit scissor rectangle in window pixels at a half-step GUI scale (1.5, 2.5, 3.5), where Minecraft would multiply by the
 * window's whole GUI scale. The ratio is the window's own (framebuffer / GUI size, per axis), the one the GUI is projected and the
 * mouse is mapped with, so a clip lands exactly on what is drawn. Render thread (one reused result).
 */
public final class FractionalScissor {
	private static final int[] BOX = new int[4];

	private FractionalScissor() {
	}

	/**
	 * {@code {x, y from the bottom, width, height}} in window pixels, as a render pass's scissor takes them, clamped to the window.
	 * The array is reused: read it before the next call.
	 */
	public static int[] box(int left, int top, int right, int bottom, int windowWidth, int windowHeight, int guiWidth, int guiHeight) {
		float rx = guiWidth > 0 ? (float) windowWidth / guiWidth : 1;
		float ry = guiHeight > 0 ? (float) windowHeight / guiHeight : 1;
		int x0 = Math.max(0, Math.round(left * rx));
		int x1 = Math.min(windowWidth, Math.round(right * rx));
		int y0 = Math.max(0, Math.round(top * ry));
		int y1 = Math.min(windowHeight, Math.round(bottom * ry));
		BOX[0] = x0;
		BOX[1] = windowHeight - y1;
		BOX[2] = Math.max(0, x1 - x0);
		BOX[3] = Math.max(0, y1 - y0);
		return BOX;
	}
}
