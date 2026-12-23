package com.flintclient.client.compat;

/**
 * Minecraft 1.8.9's side of Flint Live's turning title view: the quads go through this line's own {@code platform.Frame}
 * batch ({@code Frame.quads}); 1.8.9 has no Panorama Speed option, so the title turns at the game's own speed.
 */
public final class LivePanoGpu {
	private LivePanoGpu() {
	}

	/** 1.8.9 has no Panorama Speed: the title turns at the game's own speed. */
	public static double panoramaSpeed() {
		return 1.0;
	}
}
