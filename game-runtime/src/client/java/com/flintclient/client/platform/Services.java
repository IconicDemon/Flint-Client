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

	/**
	 * Whether the Right Shift menu ({@code control.rshift.FlintMenu}) is readied out of sight, on the title screen and after a
	 * world is joined (with the HUD page and the pause screen).
	 */
	public static boolean readyWindowAhead() {
		return true;
	}

	/**
	 * Which place of the menus the open screen is, for the live background's camera: "title", "singleplayer", "multiplayer",
	 * "settings", "store", "join", or "" (keep where it is). Minecraft's own screens by type, Flint's by name. Render thread.
	 */
	public static String menuPlace() {
		net.minecraft.client.gui.screens.Screen screen = Minecraft.getInstance().gui.screen();
		if (screen == null) {
			return "";
		}
		if (screen instanceof net.minecraft.client.gui.screens.TitleScreen) {
			return "title";
		}
		if (screen instanceof net.minecraft.client.gui.screens.worldselection.SelectWorldScreen
			|| screen instanceof net.minecraft.client.gui.screens.worldselection.CreateWorldScreen) {
			return "singleplayer";
		}
		if (screen instanceof net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen) {
			return "multiplayer";
		}
		// By type too: 1.21.x and 1.19.x run with Minecraft's names obfuscated, where the names below can't tell.
		if (screen instanceof net.minecraft.client.gui.screens.options.OptionsScreen
			|| screen instanceof net.minecraft.client.gui.screens.options.OptionsSubScreen) {
			return "settings";
		}
		if (screen instanceof net.minecraft.client.gui.screens.ConnectScreen || screen instanceof net.minecraft.client.gui.screens.LevelLoadingScreen
			|| screen instanceof net.minecraft.client.gui.screens.ProgressScreen) {
			return "join";
		}
		return placeByName(screen.getClass().getSimpleName());
	}

	/** A screen's place by its class name (Flint's screens, and Minecraft's own where its names are kept). Pure. */
	static String placeByName(String name) {
		String n = name.toLowerCase(java.util.Locale.ROOT);
		// A server's transfer or reconfiguration, a lost connection: no place of the menus (Live doesn't move for them).
		if (n.contains("reconfig") || n.contains("disconnect") || n.contains("transfer")) {
			return "";
		}
		if (n.contains("title")) {
			return "title";
		}
		if (n.contains("store") || n.contains("cosmetic") || n.contains("wardrobe") || n.contains("emote")) {
			return "store";
		}
		// A world loading or a server connecting (a "saving" screen too: the last world ending before the next one starts).
		if (n.contains("connect") || n.contains("loading") || n.contains("receiving") || n.contains("progress") || n.contains("saving")) {
			return "join";
		}
		if (n.contains("multiplayer") || n.contains("server") || n.contains("partner") || n.contains("realms")) {
			return "multiplayer";
		}
		if (n.contains("world") || n.contains("singleplayer")) {
			return "singleplayer";
		}
		if (n.contains("option") || n.contains("setting") || n.contains("modmenu") || n.contains("controls") || n.contains("keybind")
			|| n.contains("language") || n.contains("pack") || n.contains("accessibility") || n.contains("video") || n.contains("sound")) {
			return "settings";
		}
		return "";
	}

	/** Whether a world and its player are there (a loading screen over a world just joined, or the world itself). Render thread. */
	public static boolean worldAndPlayer() {
		Minecraft minecraft = Minecraft.getInstance();
		return minecraft.level != null && minecraft.player != null;
	}

	/**
	 * Whether a world or a server is joined: a world is there, or a connection (also while a server transfers or reconfigures
	 * the player between worlds, with no world). Never the integrated server alone (a world loading is the join screens' hold,
	 * see LiveEngine.navigate). The live background never builds, moves or loads anything then. Read from any thread (a glance
	 * at two fields).
	 */
	public static boolean connected() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft == null) {
			return false;
		}
		boolean joined = minecraft.level != null || minecraft.getConnection() != null;
		inSession = session(joined, inSession, joined || !inSession ? "" : menuPlace());
		return inSession;
	}

	/**
	 * The session after a look: on while a world or a connection is there; after them it holds (a server's transfer between
	 * worlds, 1.20.2+ ServerReconfigScreen, clears the world and the player, so neither shows a connection) until a menu place
	 * shows that isn't the join (the server list, the title, a Flint menu). Never on before a world or a server. Pure.
	 */
	static boolean session(boolean joined, boolean wasInSession, String place) {
		if (joined) {
			return true;
		}
		return wasInSession && (place.isEmpty() || place.equals("join"));
	}

	/** Set while a world or a server was joined and no menu place has shown since (see {@link #connected}). */
	private static volatile boolean inSession;

	/** The open screen's class name (simple), "" with none: for the log. Render thread. */
	public static String screenName() {
		net.minecraft.client.gui.screens.Screen screen = Minecraft.getInstance().gui.screen();
		return screen == null ? "" : screen.getClass().getSimpleName();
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

	/** While on: a menu is being readied out of sight ({@code control.rshift.MenuRehearsal}), see {@link #deferText}. */
	private static boolean deferringFonts;
	/** The fonts {@link #deferText} was asked for since {@link #takeDeferredFonts} last took them. */
	private static final java.util.List<FontRef> DEFERRED = new java.util.ArrayList<>();

	/**
	 * On while a menu is readied out of sight ({@code control.rshift.MenuRehearsal}): text in a font whose set isn't made isn't
	 * measured then ({@link #deferText}); its font is made in a step of its own. Render thread.
	 */
	public static void deferFonts(boolean on) {
		deferringFonts = on;
	}

	/**
	 * From {@code render.TextLine} about to measure {@code text} in {@code font}: true while fonts are deferred
	 * ({@link #deferFonts}) and {@code font}'s set isn't made yet (making it is a 1-20 ms step): the font is noted for
	 * {@link #takeDeferredFonts} and the line is left unmeasured. False otherwise (measure as always), and always when fonts can't
	 * be prepared on workers (the {@code fontPreload} module off: made where they are measured, as before). Render thread.
	 */
	public static boolean deferText(FontRef font, String text) {
		if (!deferringFonts || !com.flintclient.client.render.FontPreload.on() || !com.flintclient.client.render.FontPreload.unmade(font)) {
			return false;
		}
		if (!DEFERRED.contains(font)) {
			DEFERRED.add(font);
		}
		return true;
	}

	/** The fonts {@link #deferText} left unmeasured since the last call, for the readying to make (and forgets them). */
	public static java.util.List<FontRef> takeDeferredFonts() {
		if (DEFERRED.isEmpty()) {
			return java.util.List.of();
		}
		java.util.List<FontRef> taken = java.util.List.copyOf(DEFERRED);
		DEFERRED.clear();
		return taken;
	}

	/** Whether text the readying left unmeasured still waits for something not in a font list (1.8.9's glyphs): never here. */
	public static boolean fontsPending() {
		return false;
	}

	/** Whether {@code font} is one of Flint's fonts whose set isn't made yet. */
	public static boolean fontUnmade(FontRef font) {
		return com.flintclient.client.render.FontPreload.unmade(font);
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
