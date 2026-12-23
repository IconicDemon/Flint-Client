package com.flintclient.client.compat;

/**
 * The game's own pictures (an item, the player) fading with their Flint layer through a target of their own, on the lines whose
 * GUI has no render states to fade them by (1.21.1 and 1.19.x: their overlays replace this file). Here
 * {@link com.flintclient.client.render.GuiFade} fades them in the GUI renderer, so this does nothing. {@code platform.Frame}
 * calls it around every picture.
 */
public final class PictureFade {
	private PictureFade() {
	}

	/** Whether a picture can fade here through its own target (else it waits for its layer). */
	public static boolean works() {
		return false;
	}

	/** Before a picture on a layer {@code reveal} of the way in. */
	public static void begin(float reveal) {
	}

	/** After the picture. */
	public static void end() {
	}
}
