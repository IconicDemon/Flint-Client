package com.flintclient.client.platform;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.instance.SimpleSoundInstance;
import net.minecraft.resource.Identifier;

/**
 * What Flint's screens ask of the game beyond drawing and input, on Minecraft 1.8.9: background work and the render thread,
 * the clipboard, the click sound, the Shift key. Platform class (see {@link Clock}).
 */
public final class Services {
	private static final ExecutorService WORKERS = Executors.newFixedThreadPool(2, task -> {
		Thread t = new Thread(task, "Flint worker");
		t.setDaemon(true);
		t.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
		return t;
	});

	private Services() {
	}

	/** Runs {@code task} on Flint's background workers (1.8.9 has no shared pool for this). */
	public static void background(Runnable task) {
		WORKERS.execute(task);
	}
	/**
	 * Runs {@code task} on Flint's own warm-up thread: one daemon thread at the lowest priority, so work made ahead of use (the
	 * Right Shift menu's classes, icons, sounds and glyphs, readied when the title screen shows) never takes a core from the
	 * game's own workers while a world is created, opened or joined right after (on a two-core PC they shared Minecraft's
	 * worker pool with world generation). It runs when the game leaves a core free; what isn't made by first use is made then.
	 */
	/**
	 * Not on 1.8.9: its mod grid's out-of-sight paint cost one 30 ms frame in a world (QA R21: its text is rasterised glyph by
	 * glyph as it is measured), more than its first opening saves; 1.8.9 readies the window at the title screen (ModMenuScreen.warmUp).
	 */
	public static boolean readyWindowAhead() {
		return false;
	}

	/** 1.8.9 readies nothing ahead of a world's first frame ({@code MenuRehearsal.loadingFrame} isn't called there). */
	public static boolean worldAndPlayer() {
		return false;
	}

	/** 1.8.9 rasterises Flint's faces glyph by glyph as they are measured: nothing to prepare. */
	public static int prepareSomeFonts(java.util.List<FontRef> fonts, int atOnce) {
		return 0;
	}

	/** Nothing to make ahead on 1.8.9 (see {@link #prepareSomeFonts}). */
	public static int makeNextFont(java.util.List<FontRef> fonts) {
		return 0;
	}

	/** 1.8.9 has no font sets to make. */
	public static int fontsMadeUnprepared() {
		return 0;
	}

	public static String lastFontMadeUnprepared() {
		return "";
	}

	public static void warmUp(Runnable task) {
		WARM_UP.execute(task);
	}

	private static final java.util.concurrent.ExecutorService WARM_UP = java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "Flint warm-up");
		thread.setDaemon(true);
		thread.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
		return thread;
	});

	/** Runs {@code task} on the render thread (from a worker or a network reply), at the game's next chance. */
	public static void onRenderThread(Runnable task) {
		Minecraft.getInstance().executeTask(task);
	}

	/** 1.8.9 has no reduced-motion signal (the menu's own Animations setting still applies). */
	public static boolean reducedMotion() {
		return false;
	}

	/** The click Minecraft's own buttons make. */
	public static void playClick() {
		Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.of(new Identifier("gui.button.press"), 1.0F));
	}

	/** The clipboard's text ("" when it holds none). */
	public static String clipboard() {
		return Screen.getClipboard();
	}

	public static void setClipboard(String text) {
		Screen.setClipboard(text);
	}

	/** {@code text} without what Minecraft doesn't allow in a text field (line breaks, control characters). */
	public static String filterText(String text) {
		return SharedConstants.stripInvalidChars(text);
	}

	/** The graphics card Minecraft draws with, as its driver names it. Render thread. */
	public static String gpu() {
		String name = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER);
		return name == null ? "" : name;
	}

	/** A short Flint notice (1.8.9's notice card). Render thread. */
	public static void notice(String text) {
		// One line on 1.8.9 (the shared text puts its second line after a middle dot).
		com.flintclient.legacy.FriendNotices189.show(text.replace(" \u00b7 ", ": "));
	}

	/** A Shift key is held down right now. */
	public static boolean shiftDown() {
		return Screen.isShiftDown();
	}

	/** Whether {@code key} ({@link Keys}) is held down right now. */
	public static boolean keyDown(int key) {
		return org.lwjgl.input.Keyboard.isKeyDown(key);
	}
}
