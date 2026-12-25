package com.flintclient.client.platform;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.legacy.mixin.ScreenButtonsAccessor;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.GameMenuScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.apache.logging.log4j.LogManager;
import org.jspecify.annotations.Nullable;

/**
 * What Flint's pause screen ({@code control.rshift.FlintPauseScreen}) asks of Minecraft 1.8.9: its own pause menu
 * ({@code GameMenuScreen}), laid out out of sight, whose buttons Flint's press through its {@code buttonClicked} (Back to Game,
 * Options, Achievements, Statistics, Open to LAN, Save and Quit or Disconnect: exactly 1.8.9's behaviour, Flint's leave
 * confirmation and other mods' hooks included). The swap itself is {@code legacy.ui.TitleChoice}'s. Same names as on every line.
 * Platform class (see {@link Clock}). Render thread.
 */
public final class PauseHost {
	public static final String BACK = "menu.returnToGame";
	public static final String OPTIONS = "menu.options";
	public static final String ADVANCEMENTS = "gui.advancements";
	public static final String STATS = "gui.stats";
	public static final String LAN = "menu.shareToLan";
	/** World Options (26.x: Open to LAN and the world's rules live there). */
	public static final String WORLD = "options.worldOptions.button";
	public static final String QUIT = "menu.returnToMenu";

	private static boolean probing;
	private static boolean failed;
	private static boolean warned;

	private PauseHost() {
	}

	public static boolean probing() {
		return probing;
	}

	public static boolean vanillaChosen() {
		try {
			return ControlState.settings().gameBool(GameOptions.VANILLA_PAUSE);
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	public static void remember(boolean vanilla) {
		try {
			if (ControlState.settings().setGame(GameOptions.VANILLA_PAUSE, vanilla)) {
				ControlState.saveAll();
			}
		} catch (RuntimeException | LinkageError e) {
			LogManager.getLogger("Flint").warn("Flint: couldn't save the pause screen choice", e);
		}
	}

	/**
	 * The screen to show in place of {@code screen}. New UI (1.0.9, the default): always {@code screen} itself, Minecraft 1.8.9's
	 * own pause menu (its buttons, order, layout and sounds) with Flint's strip of actions added to it ({@code ui.widget.PauseStrip},
	 * through {@code legacy.mixin.GameMenuScreenMixin}). Old UI ({@code control.PauseLook}, the 1.0.8 look): 1.8.9's pause menu
	 * becomes Flint's pause screen while the player keeps it; anything else is shown as it is.
	 */
	public static @Nullable Object swap(@Nullable Object screen) {
		if (!com.flintclient.client.control.PauseLook.flintScreen(com.flintclient.client.control.PauseLook.old(),
			screen != null && screen.getClass() == GameMenuScreen.class, vanillaChosen(), failed)) {
			return screen;
		}
		try {
			prepare(screen);
			return new com.flintclient.client.control.rshift.FlintPauseScreen(screen);
		} catch (RuntimeException | LinkageError e) {
			fail(e);
			return screen;
		}
	}

	public static void fail(Throwable error) {
		failed = true;
		if (!warned) {
			warned = true;
			LogManager.getLogger("Flint").warn("Flint: its pause screen failed; showing Minecraft's", error);
		}
	}

	/**
	 * 1.8.9's pause menu laid out out of sight for Flint's pause screen to be readied over: null with the New UI (Minecraft's stays,
	 * see {@link #swap}) and while the player keeps Minecraft's.
	 */
	public static @Nullable Object rehearsalVanilla(boolean prepared) {
		if (!com.flintclient.client.control.PauseLook.flintScreen(com.flintclient.client.control.PauseLook.old(), true,
			vanillaChosen(), failed)) {
			return null;
		}
		GameMenuScreen pause = new GameMenuScreen();
		return prepared ? rehearsalPrepare(pause) : pause;
	}

	/** {@link #prepare} for a menu from {@link #rehearsalVanilla}. */
	public static @Nullable Object rehearsalPrepare(Object pause) {
		prepare(pause);
		return pause;
	}

	/** Nothing to look up ahead on 1.8.9. */
	public static void warmUp() {
	}

	public static Object vanillaScreen() {
		return new GameMenuScreen();
	}

	/** Opens the pause menu as Esc in a world does (the one this launch shows, see {@link #swap}); for the QA tours. */
	public static void openPauseMenu() {
		Minecraft.getInstance().openScreen(new GameMenuScreen());
	}

	public static void prepare(Object vanilla) {
		Minecraft mc = Minecraft.getInstance();
		net.minecraft.client.render.Window window = new net.minecraft.client.render.Window(mc);
		probing = true;
		try {
			((Screen) vanilla).init(mc, window.getWidth(), window.getHeight());
		} finally {
			probing = false;
		}
	}

	/** 1.8.9's pause menu button ids for the names every line uses. */
	private static int id(String key) {
		return switch (key) {
			case OPTIONS -> 0;
			case QUIT -> 1;
			case BACK -> 4;
			case ADVANCEMENTS -> 5;
			case STATS -> 6;
			case LAN -> 7;
			default -> -1;
		};
	}

	private static @Nullable ButtonWidget find(Object vanilla, String key) {
		int id = id(key);
		for (ButtonWidget button : new ArrayList<>(((ScreenButtonsAccessor) vanilla).flint$buttons())) {
			if (button.id == id) {
				return button;
			}
		}
		return null;
	}

	public static @Nullable String label(Object vanilla, String key) {
		ButtonWidget button = find(vanilla, key);
		return button == null ? null : button.message;
	}

	public static boolean usable(Object vanilla, String key) {
		ButtonWidget button = find(vanilla, key);
		return button != null && button.active && button.visible;
	}

	public static boolean press(Object vanilla, String key) {
		ButtonWidget button = find(vanilla, key);
		if (button == null || !button.active) {
			return false;
		}
		((ScreenButtonsAccessor) vanilla).flint$buttonClicked(button);
		return true;
	}

	public static boolean onServer() {
		return !Minecraft.getInstance().isIntegratedServerRunning();
	}

	/**
	 * 1.8.9's HUD under its pause menu, for Flint's dock to stay above it ({@code ui.widget.PauseDock}): how far up from the
	 * window's bottom edge it reaches in GUI units (the hotbar in creative; the hearts, armor, food, air and experience rows too
	 * in survival or adventure; nothing in spectator or without a player), and half its width (the hotbar's: 1.8.9 has no
	 * off-hand slot). 1.8.9 draws the HUD under any screen, F1 or not.
	 */
	public static com.flintclient.client.ui.widget.PauseDock.HudBand hud() {
		Minecraft mc = Minecraft.getInstance();
		net.minecraft.client.entity.living.player.LocalClientPlayerEntity player = mc.player;
		if (player == null || player.isSpectator()) {
			return com.flintclient.client.ui.widget.PauseDock.HudBand.NONE;
		}
		net.minecraft.entity.Entity vehicle = player.vehicle;
		if (player.abilities.creativeMode) {
			return com.flintclient.client.ui.widget.PauseDock.creative(vehicle != null, false);
		}
		int mount = vehicle instanceof net.minecraft.entity.living.LivingEntity living
			? com.flintclient.client.ui.widget.PauseDock.mountHearts(living.getMaxHealth()) : 0;
		// 1.8.9 shows air while the head is under water; its air is back to full (300) the moment it is out.
		boolean air = player.isInWater() || player.getBreath() < 300;
		return com.flintclient.client.ui.widget.PauseDock.survival(player.getMaxHealth(), player.getAbsorption(),
			player.getArmorProtection(), air, mount, false);
	}

	public static Object serverList(Object parent) {
		return new net.minecraft.client.gui.screen.menu.multiplayer.MultiplayerScreen((Screen) parent);
	}

	// ---------- other mods' pause buttons ----------

	/** Every button other mods put on 1.8.9's pause menu {@code vanilla} (Replay Mod, ...): any visible one with an id not Minecraft's. */
	public static java.util.List<Object> modButtons(Object vanilla) {
		java.util.List<Object> out = new ArrayList<>();
		for (ButtonWidget button : new ArrayList<>(((ScreenButtonsAccessor) vanilla).flint$buttons())) {
			int id = button.id;
			boolean minecrafts = id == 0 || id == 1 || id == 4 || id == 5 || id == 6 || id == 7;
			if (!minecrafts && button.visible && !foreign(button)) {
				out.add(button);
			}
		}
		return out;
	}

	/**
	 * Controls never shown on Flint's pause screen (owner round 6): Essential's (its classes, gg.essential), Mod Menu's own Mods
	 * button (the grid icon opens Mod Menu's list), and any labelled with a raw "<...>" placeholder. Minecraft's menu keeps them.
	 */
	private static boolean foreign(ButtonWidget button) {
		String type = button.getClass().getName();
		String words = button.message == null ? "" : button.message.trim();
		return type.startsWith("gg.essential.") || type.contains(".modmenu.") || words.startsWith("<") && words.endsWith(">");
	}

	/** Mod Menu's own list of mods, coming back to {@code parent}, when Mod Menu is installed (its API); null without it. */
	public static @Nullable Object modMenuScreen(Object parent) {
		if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("modmenu")) {
			return null;
		}
		for (String api : new String[] {"com.terraformersmc.modmenu.api.ModMenuApi", "io.github.prospector.modmenu.api.ModMenuApi"}) {
			try {
				return Class.forName(api).getMethod("createModsScreen", Screen.class).invoke(null, parent);
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				// The next name, then Flint's own mods page.
			}
		}
		return null;
	}

	/** Presses a mod button through the pause menu's own {@code buttonClicked}, with the click sound, as a click would. */
	public static boolean pressButton(Object vanilla, Object button) {
		ButtonWidget widget = (ButtonWidget) button;
		if (!widget.active) {
			return false;
		}
		widget.playClickSound(Minecraft.getInstance().getSoundManager());
		((ScreenButtonsAccessor) vanilla).flint$buttonClicked(widget);
		return true;
	}

	/** 1.8.9's button column on its pause menu {@code vanilla} (Back to Game's top to Save and Quit's bottom): x, y, width, height. */
	public static int @Nullable [] columnBox(Object vanilla) {
		ButtonWidget back = find(vanilla, BACK);
		ButtonWidget quit = find(vanilla, QUIT);
		if (back == null || quit == null) {
			return null;
		}
		return new int[] {back.x, back.y, back.getWidth(), quit.y + 20 - back.y};
	}

	/** Nothing to anchor on 1.8.9 (no layer). */
	public static void anchorLayer(Object vanilla, int centerX, int bottomY, int layerWidth, int layerHeight) {
	}

	/** No mod draws its own layer over 1.8.9's pause menu that Flint knows of (Replay Mod 1.8.9 is Forge-only). */
	public static @Nullable Object layer(Object vanilla) {
		return null;
	}

	/**
	 * Whether Flint's HUD mods stay off the screen now: Minecraft's pause menu with Flint's parts on it is shown
	 * ({@code ui.widget.PauseStrip#hidesHud}), so no blurred ghost box sits round the switch. For the shared HUD.
	 */
	public static boolean hidesHud() {
		return !com.flintclient.client.control.PauseLook.old() && com.flintclient.client.ui.widget.PauseStrip.hidesHud();
	}
}
