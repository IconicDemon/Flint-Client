package com.flintclient.client.control.rshift;

/**
 * Minecraft's toasts (advancements, recipes, the tutorial's "open your inventory", 1.8.9's achievement pop-up) wait while the
 * Library is on screen, so none covers its Esc and ✕ in a world: the toast layer neither draws nor advances meanwhile and
 * what was queued shows once the Library closes. The page marks itself shown every frame ({@link #shown}); each line's toast
 * mixin asks {@link #held}.
 */
public final class LibraryToasts {
	/** How long after the page's last frame toasts stay held (a frame or two, so closing lets them go at once). */
	private static final long GRACE_MILLIS = 250;
	private static volatile long shownAt = Long.MIN_VALUE;

	private LibraryToasts() {
	}

	/** The Library page drew a frame (render thread). */
	static void shown() {
		shownAt = System.currentTimeMillis();
	}

	/** Whether toasts wait now: the Library page drew within the last moment. */
	public static boolean held() {
		long at = shownAt;
		return at != Long.MIN_VALUE && System.currentTimeMillis() - at < GRACE_MILLIS;
	}
}
