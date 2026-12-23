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
	 * Whether the Right Shift menu ({@code control.rshift.FlintMenu}) is readied out of sight, on the title screen and after a
	 * world is joined (with the HUD page and the pause screen). Its glyphs are rasterised on Flint's warm-up thread meanwhile and
	 * placed a few at a time ({@link #deferText}, {@link #makeNextFont}): its first readying in a world cost one 30 ms frame when
	 * they were rasterised as they were measured (QA R21).
	 */
	public static boolean readyWindowAhead() {
		return true;
	}

	/** 1.8.9 readies nothing ahead of a world's first frame ({@code MenuRehearsal.loadingFrame} isn't called there). */
	public static boolean worldAndPlayer() {
		return false;
	}

	/**
	 * Whether a world or a server is joined: a world is there, or a connection. Never the integrated server alone: 1.8.9 keeps
	 * an unstarted one from launch on (a world loading is the join screens' hold, see LiveEngine.navigate). The live background
	 * never builds, moves or loads anything then. Read from any thread (a glance at two fields).
	 */
	public static boolean connected() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft == null) {
			return false;
		}
		if (minecraft.world != null || minecraft.getNetworkHandler() != null) {
			inSession = true;
			return true;
		}
		// Between a world and the next (a lost connection, a loading screen): the session holds until a menu place shows.
		if (inSession) {
			String place = menuPlace();
			if (!place.isEmpty() && !place.equals("join")) {
				inSession = false;
			}
		}
		return inSession;
	}

	/** Set while a world or a server was joined and no menu place has shown since (see {@link #connected}). */
	private static volatile boolean inSession;

	/** The open screen's class name (simple), "" with none: for the log. Render thread. */
	public static String screenName() {
		Screen screen = Minecraft.getInstance().screen;
		return screen == null ? "" : screen.getClass().getSimpleName();
	}

	/**
	 * Which place of the menus the open screen is, for the live background's camera: "title", "singleplayer", "multiplayer",
	 * "settings", "store", "join", or "" (keep where it is). Minecraft's own screens by type, Flint's by name. Render thread.
	 */
	public static String menuPlace() {
		Screen screen = Minecraft.getInstance().screen;
		if (screen == null) {
			return "";
		}
		if (screen instanceof net.minecraft.client.gui.screen.menu.TitleScreen) {
			return "title";
		}
		if (screen instanceof net.minecraft.client.gui.screen.menu.world.SelectWorldScreen) {
			return "singleplayer";
		}
		if (screen instanceof net.minecraft.client.gui.screen.menu.multiplayer.MultiplayerScreen) {
			return "multiplayer";
		}
		if (screen instanceof net.minecraft.client.gui.screen.menu.options.OptionsScreen
			|| screen instanceof net.minecraft.client.gui.screen.menu.options.VideoOptionsScreen
			|| screen instanceof net.minecraft.client.gui.screen.menu.options.ControlsOptionsScreen
			|| screen instanceof net.minecraft.client.gui.screen.menu.options.LanguageOptionsScreen
			|| screen instanceof net.minecraft.client.gui.screen.menu.options.ChatOptionsScreen) {
			return "settings";
		}
		if (screen instanceof net.minecraft.client.gui.screen.menu.multiplayer.ConnectScreen
			|| screen instanceof net.minecraft.client.gui.screen.ProgressScreen) {
			return "join";
		}
		String n = screen.getClass().getName().startsWith("com.flintclient.") ? screen.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT) : "";
		if (n.contains("reconfig") || n.contains("disconnect") || n.contains("transfer")) {
			return "";
		}
		if (n.contains("title")) {
			return "title";
		}
		if (n.contains("store") || n.contains("cosmetic") || n.contains("wardrobe") || n.contains("emote")) {
			return "store";
		}
		// The last world ending before the next one starts (SavingWorldScreen189), a loading screen: the join.
		if (n.contains("saving") || n.contains("loading")) {
			return "join";
		}
		if (n.contains("server") || n.contains("multiplayer") || n.contains("partner")) {
			return "multiplayer";
		}
		if (n.contains("world")) {
			return "singleplayer";
		}
		if (n.contains("option") || n.contains("setting") || n.contains("modmenu") || n.contains("pack")) {
			return "settings";
		}
		return "";
	}

	/** 1.8.9 rasterises Flint's faces glyph by glyph as they are measured: nothing to prepare. */
	public static int prepareSomeFonts(java.util.List<FontRef> fonts, int atOnce) {
		return 0;
	}

	/**
	 * Places glyphs rasterised ahead ({@link #deferText}) onto their pages for up to half a millisecond. Returns how many still
	 * wait (0: all placed). 1.8.9 has no font sets: {@code fonts} isn't needed. Render thread.
	 */
	public static int makeNextFont(java.util.List<FontRef> fonts) {
		return TrueTypeText.adoptPrepared(500_000L);
	}

	/**
	 * On while a menu is readied out of sight ({@code control.rshift.MenuRehearsal}): text whose glyphs aren't rasterised isn't
	 * measured then ({@link #deferText}). Render thread.
	 */
	public static void deferFonts(boolean on) {
		TrueTypeText.deferring(on);
	}

	/**
	 * From {@code render.TextLine} about to measure {@code text} in {@code font}: true while fonts are deferred ({@link #deferFonts})
	 * and a glyph of it isn't rasterised yet (1-2 ms each in Java's font engine): those are rasterised on Flint's warm-up thread
	 * and the line is left unmeasured. False otherwise (measure as always). Render thread.
	 */
	public static boolean deferText(FontRef font, String text) {
		return TrueTypeText.defer(font, text);
	}

	/** 1.8.9 has no font sets: what text waits for is glyphs ({@link #fontsPending}). */
	public static java.util.List<FontRef> takeDeferredFonts() {
		return java.util.List.of();
	}

	/** Whether glyphs asked for by {@link #deferText} are still being rasterised or placed. */
	public static boolean fontsPending() {
		return TrueTypeText.backlog() > 0;
	}

	/** 1.8.9 has no font sets to make. */
	public static boolean fontUnmade(FontRef font) {
		return false;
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
