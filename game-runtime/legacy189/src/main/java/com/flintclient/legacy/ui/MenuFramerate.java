package com.flintclient.legacy.ui;

/**
 * The frame rate of menus without a world on 1.8.9 (Minecraft caps them at 30, see {@code MinecraftMixin.flint$menuFramerate}):
 * the screen's refresh rate, at least 60, and never above the player's frame limit (Video Settings, Max Framerate; 260 is
 * "Unlimited").
 */
public final class MenuFramerate {
	private static final int AT_LEAST = 60;
	/** The desktop's refresh rate, read once (0: not read yet; LWJGL 2 reads it from the display driver). */
	private static int refresh;

	private MenuFramerate() {
	}

	public static int cap(int playerLimit) {
		if (refresh == 0) {
			int hz;
			try {
				hz = org.lwjgl.opengl.Display.getDesktopDisplayMode().getFrequency();
			} catch (RuntimeException | LinkageError e) {
				hz = AT_LEAST;
			}
			refresh = Math.max(AT_LEAST, hz);
		}
		return of(refresh, playerLimit);
	}

	/** The menu cap for a screen of {@code refreshHz} and the player's {@code playerLimit}. */
	static int of(int refreshHz, int playerLimit) {
		return Math.max(1, Math.min(Math.max(AT_LEAST, refreshHz), playerLimit));
	}
}
