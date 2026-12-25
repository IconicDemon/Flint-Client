package com.flintclient.client.control;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.model.MenuTheme;
import com.flintclient.client.control.store.ControlSettings;
import com.flintclient.client.module.account.LauncherLink;
import com.flintclient.client.render.Palette;
import com.flintclient.client.render.UiFont;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jspecify.annotations.Nullable;

/**
 * One theme everywhere: the player's theme in the Flint app is the game's too (the Right Shift menu, the main menu, notices,
 * Friends, Cosmetics, every Flint screen), and a theme picked on the Right Shift menu's Theme page becomes the app's. The app's
 * font (Settings › Appearance › Font) is the game's too, between the two clean faces: Flint Default or Space Grotesk
 * ({@link UiFont#forLauncher}). The app's Minecraft choice keeps Flint's menus in the default face (no pixel font in Flint's
 * menus in 1.0.9), and the HUD seen while playing keeps Minecraft's font on its own.
 *
 * <ul>
 * <li>At start-up ({@link #init}) the theme the app wrote for this launch ({@code config/flint-performance.json},
 * {@code ui.theme}) replaces the saved one, so the first frame is already in it.</li>
 * <li>While a Flint screen is open ({@link #tick}, each frame) the app is asked over the game link every
 * {@link #POLL_MILLIS} on a worker thread; a change made in the app is taken at the next frame. An app without the question
 * (an older Flint) is asked once.</li>
 * <li>A pick in the game ({@link #chosenInGame}) is sent to the app, which saves it and shows it at once.</li>
 * </ul>
 *
 * The look is kept in the menu's own setting ({@code ControlSettings.menuTheme}); {@link Palette}'s accent follows it.
 * Platform-free (every line, 1.8.9 included). Render thread, except the link calls on the worker.
 */
public final class ThemeSync {
	/** How often the app is asked while a Flint screen is open. */
	static final long POLL_MILLIS = 2000;
	private static final String CONFIG_FILE = "flint-performance.json";

	/** The look {@link Palette} was last given; null before the first. */
	private static MenuTheme.@Nullable Look applied;
	/** The app's theme as last seen (its own name), so only a change made there is taken. */
	private static @Nullable String launcherTheme;
	/** The app's font as last seen (its id: default, minecraft, grotesk), likewise. */
	private static @Nullable String launcherFont;
	private static long lastPoll = Long.MIN_VALUE / 2;
	private static volatile boolean busy;
	/** False once the app turned the question down (an older Flint): it isn't asked again this session. */
	private static volatile boolean supported = true;
	/** Bumped at each pick in the game, so an answer asked for before it is dropped. */
	private static volatile int generation;
	/** What the worker heard for the render thread: the app's theme and font, and whether to take the theme (or only note it). */
	private static volatile @Nullable Heard heard;
	private static @Nullable ExecutorService worker;

	/**
	 * What a worker heard. {@code take}: whether to apply the theme, or only note what the app shows (after an in-game pick the
	 * app couldn't take). {@code font}: the app's font, or null when it didn't say (an older app); the game never picks one.
	 */
	private record Heard(String theme, @Nullable String font, boolean take, int generation) {
	}

	private ThemeSync() {
	}

	/**
	 * Takes the theme and font the app wrote for this launch, then gives {@link Palette} the look and {@link UiFont} the face
	 * (called by {@code ControlState.init}).
	 */
	static void init(Path configDir) {
		try {
			Path file = configDir.resolve(CONFIG_FILE);
			LookChoice.init(file);
			String theme = launchTheme(file);
			if (theme != null) {
				launcherTheme = theme;
				take(theme);
			}
			String font = launchFont(file);
			if (font != null) {
				launcherFont = font;
				takeFont(font);
			}
		} catch (RuntimeException e) {
			FlintLog.LOGGER.warn("Flint: couldn't read the app's theme for this launch", e);
		}
		apply();
	}

	/**
	 * Each frame a Flint screen draws: takes a theme the app changed to, keeps {@link Palette} on the chosen look and, every
	 * {@link #POLL_MILLIS}, asks the app again. Cheap: a few comparisons unless a question is due.
	 */
	public static void tick() {
		Heard got = heard;
		if (got != null) {
			heard = null;
			if (got.generation() == generation && !got.theme().equals(launcherTheme)) {
				launcherTheme = got.theme();
				if (got.take()) {
					take(got.theme());
				}
			}
			if (got.font() != null && !got.font().equals(launcherFont)) {
				launcherFont = got.font();
				takeFont(got.font());
			}
		}
		apply();
		long now = System.currentTimeMillis();
		if (busy || !supported || now - lastPoll < POLL_MILLIS) {
			return;
		}
		LauncherLink link = LauncherLink.get();
		if (link == null) {
			supported = false;
			return;
		}
		lastPoll = now;
		busy = true;
		int asked = generation;
		run(() -> {
			try {
				LauncherLink.Appearance shown = link.appearance();
				if (shown.theme() != null) {
					heard = new Heard(shown.theme(), shown.font(), true, asked);
				}
			} catch (LauncherLink.LinkException e) {
				if (!e.unreachable()) {
					supported = false;
				}
			} finally {
				busy = false;
			}
		});
	}

	/**
	 * The player picked {@code look} on the Theme page: it is saved as the menu's look (when a caller hasn't already), the game
	 * shows it now and the app takes it too.
	 */
	public static void chosenInGame(MenuTheme.Look look) {
		ControlSettings settings = ControlState.settings();
		if (settings.menuTheme().look() != look) {
			settings.setMenuTheme(settings.menuTheme().withLook(look));
		}
		generation++;
		heard = null;
		String theme = look.launcherId();
		launcherTheme = theme;
		apply();
		LauncherLink link = LauncherLink.get();
		if (link == null) {
			return;
		}
		int picked = generation;
		run(() -> {
			try {
				link.setTheme(theme);
			} catch (LauncherLink.LinkException e) {
				// An app that can't take it (an older Flint): note what it shows, so the next answer doesn't undo the pick.
				try {
					String shown = link.theme();
					if (shown != null) {
						heard = new Heard(shown, null, false, picked);
					}
				} catch (LauncherLink.LinkException again) {
					supported = false;
				}
			}
		});
	}

	/** Makes the app's {@code theme} the menu's look (unknown names leave it as it is). */
	private static void take(String theme) {
		MenuTheme.Look look = MenuTheme.Look.forLauncher(theme);
		if (look == null) {
			return;
		}
		ControlSettings settings = ControlState.settings();
		if (settings.menuTheme().look() != look) {
			settings.setMenuTheme(settings.menuTheme().withLook(look));
		}
	}

	/**
	 * QA tours only ({@code -Dflint.menuQa=true}): the app's theme changed to {@code id} (flint, icecream, raspberry, ...) as the
	 * game link would report it, taken the same way, so the kit and the menus' palette (and the Flint mark's colours) both
	 * follow. Returns the look now shown; does nothing without the QA switch.
	 */
	public static String qaLook(String id) {
		if (!Boolean.getBoolean("flint.menuQa")) {
			return "off";
		}
		// The tour stands in for the app from now on: no more link polls, which would hand back the app's own look a moment later.
		supported = false;
		generation++;
		heard = null;
		launcherTheme = id;
		take(id);
		apply();
		return ControlState.settings().menuTheme().look().name();
	}

	/**
	 * QA tours only ({@code -Dflint.menuQa=true}): the app's font changed to {@code id} as the game link would report it, taken
	 * the same way (no restart). Returns the face Flint's menus now draw in; does nothing without the QA switch.
	 */
	public static String qaFont(String id) {
		if (!Boolean.getBoolean("flint.menuQa")) {
			return "off";
		}
		supported = false;
		launcherFont = id;
		takeFont(id);
		apply();
		return UiFont.family().name();
	}

	/**
	 * Makes the app's {@code font} (its id) the menu's saved font, so a launch without the app (or before it answers) still
	 * draws in it; an id this game doesn't know (a newer app's, the retired Sora) is Flint's default.
	 */
	private static void takeFont(String font) {
		MenuTheme.Font chosen = MenuTheme.Font.forLauncher(font);
		ControlSettings settings = ControlState.settings();
		MenuTheme.Font value = chosen == null ? MenuTheme.Font.DEFAULT : chosen;
		if (settings.menuTheme().font() != value) {
			settings.setMenuTheme(settings.menuTheme().withFont(value));
		}
	}

	/**
	 * Gives {@link Palette} the accent of the chosen look, when it changed, and {@link UiFont} the face of the saved font
	 * ({@link #faceFor}); a change lays every Flint screen out again, at once.
	 */
	private static void apply() {
		MenuTheme theme = ControlState.settings().menuTheme();
		// The Old UI's font (ui.look.font = old) makes the default face Sora; the app's own pick stays on top (UiFont.withLook).
		UiFont.setFamily(UiFont.withLook(faceFor(theme.font()), LookChoice.isOld(LookChoice.Part.FONT)));
		MenuTheme.Look look = theme.look();
		if (look == applied) {
			return;
		}
		applied = look;
		useLook(look);
	}

	/** {@link Palette}'s accent for {@code look}: Flint's own orange for Ember, the app's colours for the others. */
	static void useLook(MenuTheme.Look look) {
		DsTheme.use(look.id());
		Palette.useLight(look.light());
		if (look == MenuTheme.Look.FLINT) {
			Palette.useEmberAccent();
		} else {
			Palette.useAccent(look.accent, look.accentHover, look.accentPress, look.accentInk, look.accentText);
		}
	}

	/** The {@code ui.theme} the app wrote into this launch's config; null when there is none (or the file can't be read). */
	static @Nullable String launchTheme(Path file) {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try {
			return themeIn(Files.readString(file, StandardCharsets.UTF_8));
		} catch (java.io.IOException | RuntimeException e) {
			return null;
		}
	}

	/**
	 * The face Flint's menus draw in for the saved font: Space Grotesk for the app's Space Grotesk, Flint's default face for
	 * the rest, Minecraft's included (no pixel font in Flint's menus in 1.0.9; the HUD keeps Minecraft's on its own). Pure.
	 */
	static UiFont.Family faceFor(MenuTheme.Font font) {
		return font == MenuTheme.Font.GROTESK ? UiFont.Family.GROTESK : UiFont.Family.DEFAULT;
	}

	/** The {@code ui.font} the app wrote into this launch's config; null when there is none (or the file can't be read). */
	static @Nullable String launchFont(Path file) {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try {
			return uiString(Files.readString(file, StandardCharsets.UTF_8), "font");
		} catch (java.io.IOException | RuntimeException e) {
			return null;
		}
	}

	/** {@code ui.theme} in a config's text; null when absent or not text. */
	static @Nullable String themeIn(String json) {
		return uiString(json, "theme");
	}

	/** {@code ui.<key>} in a config's text; null when absent or not text. */
	static @Nullable String uiString(String json, String key) {
		JsonElement root = JsonParser.parseString(json);
		if (!root.isJsonObject()) {
			return null;
		}
		JsonElement ui = root.getAsJsonObject().get("ui");
		if (ui == null || !ui.isJsonObject()) {
			return null;
		}
		JsonElement value = ((JsonObject) ui).get(key);
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
	}

	private static synchronized void run(Runnable task) {
		if (worker == null) {
			worker = Executors.newSingleThreadExecutor(r -> {
				Thread thread = new Thread(r, "Flint theme");
				thread.setDaemon(true);
				return thread;
			});
		}
		worker.execute(task);
	}
}
