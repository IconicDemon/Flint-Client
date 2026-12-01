package com.flintclient.client.cosmetics;

import com.flintclient.client.module.social.SocialLink.Item;
import com.flintclient.client.platform.Frame;
import org.jspecify.annotations.Nullable;

/**
 * Where the menus (the Store's and Cosmetics' tiles, the item page and the Cosmetics preview) meet the pet renderer: the
 * renderer registers a {@link Drawer} here, and the menus ask it to draw a pet, animated, in a box: a tile's picture, or
 * standing beside the preview player. Until one is registered (or while it can't draw that pet yet) {@link #draw} answers
 * false and the menus show the pet's picture instead. Render thread; platform-free (1.8.9 too).
 */
public final class PetPreview {
	private PetPreview() {
	}

	/** What a pet renderer offers the menus. Called on the render thread; must never throw. */
	public interface Drawer {
		/**
		 * Draws {@code pet} (a Store item of kind "pet") playing its idle animation at {@code millis} (the wall clock, so every
		 * tile of the same pet plays in step), turned {@code yaw} degrees (0: facing the viewer), fitted and centred in the
		 * pixel box ({@code x}, {@code y}, {@code w}, {@code h}) of {@code frame}, its feet on the box's bottom edge. False
		 * when it can't (yet: its files are loading), and the caller draws the pet's picture instead.
		 */
		boolean draw(Frame frame, Item pet, int x, int y, int w, int h, float yaw, long millis);
	}

	private static volatile @Nullable Drawer drawer;

	/** The pet renderer registers itself (null: unregisters). */
	public static void register(@Nullable Drawer d) {
		drawer = d;
	}

	/** Whether a pet renderer is registered. */
	public static boolean available() {
		return drawer != null;
	}

	/** {@link Drawer#draw}, or false with no renderer (or one that failed: it is then dropped, and the pictures show). */
	public static boolean draw(Frame frame, Item pet, int x, int y, int w, int h, float yaw, long millis) {
		Drawer d = drawer;
		if (d == null || w <= 0 || h <= 0) {
			return false;
		}
		try {
			return d.draw(frame, pet, x, y, w, h, yaw, millis);
		} catch (RuntimeException | LinkageError e) {
			drawer = null;
			com.flintclient.client.FlintLog.LOGGER.warn("Flint cosmetics: the pet preview failed; pets show their picture instead", e);
			return false;
		}
	}
}
