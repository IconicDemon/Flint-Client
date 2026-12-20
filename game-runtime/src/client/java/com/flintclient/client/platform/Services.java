package com.flintclient.client.platform;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.util.StringUtil;
import net.minecraft.util.Util;

/**
 * What Flint's screens ask of the game beyond drawing and input: background work and the render thread, the clipboard,
 * the click sound, the reduced-motion signal, the Shift key. Platform class (see {@link Clock}).
 */
public final class Services {
	private Services() {
	}

	/** Runs {@code task} on the game's background workers. */
	public static void background(Runnable task) {
		Util.backgroundExecutor().execute(task);
	}
	/**
	 * Runs {@code task} on Flint's own warm-up thread: one daemon thread at the lowest priority, so work made ahead of use (the
	 * Right Shift menu's classes, icons, sounds and glyphs, readied when the title screen shows) never takes a core from the
	 * game's own workers while a world is created, opened or joined right after (on a two-core PC they shared Minecraft's
	 * worker pool with world generation). It runs when the game leaves a core free; what isn't made by first use is made then.
	 */
	public static void warmUp(Runnable task) {
		WARM_UP.execute(task);
	}

	private static final java.util.concurrent.ExecutorService WARM_UP = java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "Flint warm-up");
		thread.setDaemon(true);
		thread.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
		return thread;
	});

	/** Whether the Right Shift window (its mod grid) is readied out of sight after a world is joined, as the HUD page and pause are. */
	public static boolean readyWindowAhead() {
		return true;
	}

	/** Whether a world and its player are there (a loading screen over a world just joined, or the world itself). Render thread. */
	public static boolean worldAndPlayer() {
		Minecraft minecraft = Minecraft.getInstance();
		return minecraft.level != null && minecraft.player != null;
	}

	/**
	 * Starts preparing on workers (files, faces and glyphs, with their fallbacks) the next of {@code fonts} whose set isn't made
	 * and whose preparation hasn't started, while fewer than {@code atOnce} are being prepared, so the workers that build the
	 * world's chunks are never all taken; returns how many are being prepared now. Render thread.
	 */
	public static int prepareSomeFonts(java.util.List<FontRef> fonts, int atOnce) {
		int preparing = 0;
		for (FontRef font : fonts) {
			if (com.flintclient.client.render.FontPreload.unmade(font) && com.flintclient.client.render.FontPreload.preparing(font)) {
				preparing++;
			}
		}
		for (FontRef font : fonts) {
			if (preparing >= atOnce) {
				break;
			}
			if (com.flintclient.client.render.FontPreload.unmade(font) && !com.flintclient.client.render.FontPreload.preparing(font)
				&& !com.flintclient.client.render.FontPreload.prepared(font)) {
				com.flintclient.client.render.FontPreload.prepareRefs(java.util.List.of(font));
				if (com.flintclient.client.render.FontPreload.preparing(font)) {
					preparing++;
				}
			}
		}
		return preparing;
	}

	/**
	 * Makes the first of {@code fonts} whose set isn't made yet and whose preparation has finished (cheap then: 0.3-0.9 ms);
	 * never one that isn't prepared (10-20 ms on the render thread). Returns how many are still unmade (0: all made). Render
	 * thread.
	 */
	public static int makeNextFont(java.util.List<FontRef> fonts) {
		int left = 0;
		boolean made = false;
		for (FontRef font : fonts) {
			if (!com.flintclient.client.render.FontPreload.unmade(font)) {
				continue;
			}
			if (!made && com.flintclient.client.render.FontPreload.prepared(font)) {
				com.flintclient.client.render.FontPreload.make(font);
				made = true;
				if (!com.flintclient.client.render.FontPreload.unmade(font)) {
					continue;
				}
			}
			left++;
		}
		return left;
	}

	/** How many of Flint's font sets were made without a finished preparation so far (each one a 10-20 ms frame). */
	public static int fontsMadeUnprepared() {
		return com.flintclient.client.render.FontPreload.unpreparedMakes();
	}

	/** The name of the last font set made without a finished preparation ("" for none). */
	public static String lastFontMadeUnprepared() {
		return com.flintclient.client.render.FontPreload.lastUnprepared();
	}

	/** Runs {@code task} on the render thread (from a worker or a network reply), at the game's next chance. */
	public static void onRenderThread(Runnable task) {
		Minecraft.getInstance().execute(task);
	}

	/**
	 * Minecraft has no "reduce motion" setting; a panorama speed of 0 (Accessibility settings) is the closest signal, so
	 * Flint then switches transitions off and shows everything immediately.
	 */
	public static boolean reducedMotion() {
		Minecraft minecraft = Minecraft.getInstance();
		return minecraft.options != null && minecraft.options.panoramaSpeed().get() <= 0.0;
	}

	/** The click Minecraft's own buttons make. */
	public static void playClick() {
		AbstractWidget.playButtonClickSound(Minecraft.getInstance().getSoundManager());
	}

	/** The clipboard's text ("" when it holds none). */
	public static String clipboard() {
		return Minecraft.getInstance().keyboardHandler.getClipboard();
	}

	public static void setClipboard(String text) {
		Minecraft.getInstance().keyboardHandler.setClipboard(text);
	}

	/** {@code text} without what Minecraft doesn't allow in a text field (line breaks, control characters). */
	public static String filterText(String text) {
		return StringUtil.filterText(text);
	}

	/** The graphics card Minecraft draws with, as its driver names it (F3's). Render thread. */
	public static String gpu() {
		return com.flintclient.client.compat.McCompat.f3Gpu()[0];
	}

	/** A short Flint notice (a toast), queued onto the game's thread. */
	public static void notice(String text) {
		com.flintclient.client.control.platform.Mc263NoticeToast.show(text);
	}

	/** A Shift key is held down right now. */
	public static boolean shiftDown() {
		return Minecraft.getInstance().hasShiftDown();
	}

	/** Whether {@code key} ({@link Keys}) is held down right now. */
	public static boolean keyDown(int key) {
		return com.flintclient.client.control.platform.Mc263ControlPlatform.keyDown(key);
	}
}
