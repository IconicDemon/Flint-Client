package com.flintclient.client.control.model;

/**
 * Graphics › Fullscreen mode ({@link VideoOptions#FULLSCREEN_MODE}): one choice over the two switches it replaces on the
 * pages, Minecraft's Fullscreen (F11) and Flint's Borderless fullscreen ({@link GameOptions#BORDERLESS_FULLSCREEN}).
 * Windowed, Borderless (macOS: Native full screen) or Exclusive. Both switches stay what they are (F11, Video Settings and
 * {@code options.txt} keep working); this only reads and sets them together. Pure logic: the platform's
 * {@code MinecraftOptions} applies it.
 */
public final class FullscreenChoice {
	public static final int WINDOWED = 0;
	public static final int BORDERLESS = 1;
	public static final int EXCLUSIVE = 2;

	private FullscreenChoice() {
	}

	/** The choice the two switches make now. */
	public static int of(boolean fullscreen, boolean borderless) {
		if (!fullscreen) {
			return WINDOWED;
		}
		return borderless ? BORDERLESS : EXCLUSIVE;
	}

	/** Minecraft's Fullscreen switch for {@code choice}. */
	public static boolean fullscreen(int choice) {
		return choice == BORDERLESS || choice == EXCLUSIVE;
	}

	/**
	 * Flint's Borderless switch for {@code choice}: Windowed keeps it as it is ({@code current}), so the next F11 makes the
	 * fullscreen kind the player chose last.
	 */
	public static boolean borderless(int choice, boolean current) {
		if (choice == BORDERLESS) {
			return true;
		}
		if (choice == EXCLUSIVE) {
			return false;
		}
		return current;
	}
}
