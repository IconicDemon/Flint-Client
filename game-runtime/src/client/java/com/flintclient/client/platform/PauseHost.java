package com.flintclient.client.platform;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import net.minecraft.client.Minecraft;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jspecify.annotations.Nullable;

/**
 * What Flint's pause screen ({@code control.rshift.FlintPauseScreen}) asks of the game: Minecraft's own pause screen, laid out
 * out of sight, whose buttons Flint's press (Back to Game, Options, Advancements, Statistics, Open to LAN, Save and Quit or
 * Disconnect: exactly Minecraft's behaviour, its confirmations and other mods' hooks on them included), and the swap that shows
 * Flint's pause screen in place of Minecraft's while the player keeps it. Platform class (see {@link Clock}). Render thread.
 */
public final class PauseHost {
	/** Minecraft's pause buttons, by their text's key. */
	public static final String BACK = "menu.returnToGame";
	public static final String OPTIONS = "menu.options";
	public static final String ADVANCEMENTS = "gui.advancements";
	public static final String STATS = "gui.stats";
	public static final String LAN = "menu.shareToLan";
	/** World Options (26.x: Open to LAN and the world's rules live there). */
	public static final String WORLD = "options.worldOptions.button";
	public static final String QUIT = "menu.returnToMenu";
	private static final String DISCONNECT = "menu.disconnect";

	private static boolean probing;
	private static boolean warned;

	private PauseHost() {
	}

	/** True while Minecraft's pause screen is being laid out out of sight (Flint's strip isn't added to it then). */
	public static boolean probing() {
		return probing;
	}

	/** Whether the player keeps Minecraft's own pause screen (the pause screen's switch; Flint's by default). */
	public static boolean vanillaChosen() {
		try {
			return ControlState.settings().gameBool(GameOptions.VANILLA_PAUSE);
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	/** Remembers the choice of pause screen. */
	public static void remember(boolean vanilla) {
		try {
			if (ControlState.settings().setGame(GameOptions.VANILLA_PAUSE, vanilla)) {
				ControlState.saveAll();
			}
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint: couldn't save the pause screen choice", e);
		}
	}

	/**
	 * The screen to show in place of {@code screen} (from {@code Gui.setScreen}). New UI (1.0.9, the default): always
	 * {@code screen} itself, Minecraft's own pause menu on every line (its buttons, order, layout and sounds) with Flint's strip of
	 * actions added to it ({@code ui.widget.PauseStrip}). Old UI ({@code control.PauseLook}, the 1.0.8 look): Minecraft's own
	 * pause menu (the class itself, with its buttons: not the F3 + Esc pause without a menu) becomes Flint's pause screen, which
	 * presses that one's buttons, while the player keeps Flint's; anything else is shown as it is.
	 */
	public static @Nullable Object swap(@Nullable Object screen) {
		if (!com.flintclient.client.control.PauseLook.flintScreen(com.flintclient.client.control.PauseLook.old(),
			screen != null && screen.getClass() == PauseScreen.class, vanillaChosen(), failed)) {
			return screen;
		}
		PauseScreen pause = (PauseScreen) screen;
		try {
			// The pause without a menu (F3 + Esc) has no buttons: it stays Minecraft's.
			prepare(pause);
			if (find(pause, BACK) == null) {
				return screen;
			}
			return new com.flintclient.client.control.rshift.FlintPauseScreen(pause);
		} catch (RuntimeException | LinkageError e) {
			fail(e);
			return screen;
		}
	}

	private static boolean failed;

	/** Flint's pause screen failed: Minecraft's own is shown for the rest of the session. */
	public static void fail(Throwable error) {
		failed = true;
		if (!warned) {
			warned = true;
			FlintLog.LOGGER.warn("Flint: its pause screen failed; showing Minecraft's", error);
		}
	}

	/**
	 * Minecraft's pause menu laid out out of sight for Flint's pause screen to be readied over ({@code control.rshift.MenuRehearsal}):
	 * null with the New UI (Flint's pause screen is never shown then: Minecraft's stays, see {@link #swap}) and while the player
	 * keeps Minecraft's. Render thread.
	 */
	public static @Nullable Object rehearsalVanilla(boolean prepared) {
		if (!com.flintclient.client.control.PauseLook.flintScreen(com.flintclient.client.control.PauseLook.old(), true,
			vanillaChosen(), failed)) {
			return null;
		}
		PauseScreen pause = new PauseScreen(true);
		return prepared ? rehearsalPrepare(pause) : pause;
	}

	/** {@link #prepare} for a menu from {@link #rehearsalVanilla}: itself, or null when it has no buttons to press. */
	public static @Nullable Object rehearsalPrepare(Object pause) {
		prepare(pause);
		return find(pause, BACK) == null ? null : pause;
	}

	/** Loads Minecraft's pause menu class off the render thread, ahead of the first pause. */
	public static void warmUp() {
		if (com.flintclient.client.control.PauseLook.old()) {
			// Flint's pause screen (Old UI) looks up once, off the render thread, what its first opening would: Replay Mod's library.
			jgui();
		}
		// Loaded (not initialised) here rather than on the render thread at the first pause.
		try {
			Class.forName(PauseScreen.class.getName(), false, PauseHost.class.getClassLoader());
		} catch (ClassNotFoundException | LinkageError e) {
			// Loaded where it is first used.
		}
	}

	/** Minecraft's pause menu, to show when the player switches to it. */
	public static Object vanillaScreen() {
		return new PauseScreen(true);
	}

	/** Lays Minecraft's pause screen ({@code vanilla}, from {@link #swap}) out of sight at the window's size, so its buttons can be read and pressed. */
	public static void prepare(Object vanilla) {
		Minecraft minecraft = Minecraft.getInstance();
		probing = true;
		try {
			com.flintclient.client.compat.McCompat.initScreen((Screen) vanilla, minecraft.getWindow().getGuiScaledWidth(),
				minecraft.getWindow().getGuiScaledHeight());
		} finally {
			probing = false;
		}
		captureLayer(vanilla);
	}

	// ---------- a mod's own layer on the pause menu (Replay Mod) ----------

	/** Replay Mod's GUI library (jGui, relocated into it): it wraps a vanilla screen and draws its own controls over it. */
	private static final String JGUI_WRAPPER = "com.replaymod.lib.de.johni0702.minecraft.gui.container.VanillaGuiScreen";
	private static final java.util.Map<Object, Object> LAYERS = new java.util.WeakHashMap<>();
	private static boolean layerWarned;

	/**
	 * Replay Mod puts its recording controls (Pause/Stop Recording) on the pause menu not as Minecraft widgets but through jGui:
	 * at the menu's init it wraps the menu ({@code VanillaGuiScreen.wrap}) and draws its own screen over it while that menu is
	 * the one shown. Flint's pause screen is shown instead, so jGui lets go of the wrapper when it opens: the wrapper's own
	 * Minecraft screen is taken here, right after the menu's init, to be drawn and clicked on Flint's pause screen as itself.
	 */
	/** Replay Mod's wrapper class, or null without it: looked up once (a class not there costs a search of every jar each time). */
	private static volatile @Nullable Class<?> jguiClass;
	private static volatile boolean jguiKnown;

	private static @Nullable Class<?> jgui() {
		if (!jguiKnown) {
			try {
				jguiClass = Class.forName(JGUI_WRAPPER);
			} catch (ClassNotFoundException | LinkageError absent) {
				jguiClass = null;
			}
			jguiKnown = true;
		}
		return jguiClass;
	}

	private static void captureLayer(Object vanilla) {
		try {
			Class<?> wrapper = jgui();
			if (wrapper == null) {
				return;
			}
			java.lang.reflect.Field wrappers = wrapper.getDeclaredField("WRAPPERS");
			wrappers.setAccessible(true);
			Object wrapped = ((java.util.Map<?, ?>) wrappers.get(null)).get(vanilla);
			if (wrapped == null) {
				return;
			}
			java.lang.reflect.Method own = wrapper.getDeclaredMethod("getSuperMcGui");
			own.setAccessible(true);
			Object screen = own.invoke(wrapped);
			if (screen != null) {
				LAYERS.put(vanilla, screen);
			}
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			if (!layerWarned) {
				layerWarned = true;
				FlintLog.LOGGER.warn("Flint: couldn't read Replay Mod's pause menu controls", e);
			}
		}
	}

	/**
	 * Moves Minecraft's (hidden) Save and Quit button so its bottom centre is at ({@code centerX}, {@code bottomY}) GUI units:
	 * Replay Mod lays its controls out under that button, so they come out under Flint's column, at their own size and in their
	 * own coordinates (their library clips to those).
	 */
	private static int lastAnchorX = Integer.MIN_VALUE;
	private static int lastAnchorY = Integer.MIN_VALUE;

	public static void anchorLayer(Object vanilla, int centerX, int bottomY, int layerWidth, int layerHeight) {
		// Replay Mod centres its controls on the menu's own width: the (hidden) menu takes the layer's size in its units.
		((Screen) vanilla).width = layerWidth;
		((Screen) vanilla).height = layerHeight;
		AbstractWidget quit = find(vanilla, QUIT);
		if (quit != null) {
			int[] box = com.flintclient.client.compat.McCompat.widgetBox(quit);
			com.flintclient.client.compat.McCompat.moveWidget(quit, centerX - box[2] / 2, bottomY - box[3]);
			int[] now = com.flintclient.client.compat.McCompat.widgetBox(quit);
			if (now[0] != lastAnchorX || now[1] != lastAnchorY) {
				lastAnchorX = now[0];
				lastAnchorY = now[1];
				FlintLog.LOGGER.info("Flint: Save and Quit (hidden) moved to {},{} {}x{} for the mod layer", now[0], now[1], now[2], now[3]);
			}
		}
	}

	/** The layer another mod draws over Minecraft's pause menu {@code vanilla} (Replay Mod's controls), or null. */
	public static @Nullable Object layer(Object vanilla) {
		return LAYERS.get(vanilla);
	}

	/** Minecraft's own words on its button {@code key} (Save and Quit to Title or Disconnect for {@link #QUIT}), or null without it. */
	public static @Nullable String label(Object vanilla, String key) {
		AbstractWidget button = find(vanilla, key);
		return button == null ? null : button.getMessage().getString();
	}

	/** Whether Minecraft's button {@code key} is there and can be pressed (Open to LAN: single player, not open yet). */
	public static boolean usable(Object vanilla, String key) {
		AbstractWidget button = find(vanilla, key);
		return button != null && button.active && com.flintclient.client.compat.GameCompat.visible(button);
	}

	/** Presses Minecraft's button {@code key}; false when it isn't there. */
	public static boolean press(Object vanilla, String key) {
		AbstractWidget button = find(vanilla, key);
		if (button == null || !button.active) {
			return false;
		}
		return com.flintclient.client.compat.McCompat.clickWidget(button);
	}

	private static @Nullable AbstractWidget find(Object vanilla, String key) {
		for (GuiEventListener child : ((Screen) vanilla).children()) {
			if (child instanceof AbstractWidget widget && widget.getMessage().getContents() instanceof TranslatableContents translated) {
				String k = translated.getKey();
				if (k.equals(key) || key.equals(QUIT) && k.equals(DISCONNECT)) {
					return widget;
				}
			}
		}
		return null;
	}

	/** Whether the game is on a server (Disconnect), not a world of this computer. */
	public static boolean onServer() {
		return !Minecraft.getInstance().isLocalServer();
	}

	/**
	 * The game's HUD under the pause menu, for Flint's dock to stay above it ({@code ui.widget.PauseDock}): how far up from the
	 * window's bottom edge it reaches in GUI units (the hotbar in creative; the hearts, armor, food, air and experience rows too
	 * in survival or adventure; nothing in spectator or without a player), and half its width (the off-hand slot beside the
	 * hotbar while it holds something). The HUD stays drawn under the pause menu (blurred on the newer lines, plain on 1.19.x).
	 * F1 isn't asked (whether the HUD still shows under a screen with it on differs by line): the dock keeps clear of the HUD
	 * either way. Render thread.
	 */
	public static com.flintclient.client.ui.widget.PauseDock.HudBand hud() {
		var player = Minecraft.getInstance().player;
		if (player == null || player.isSpectator()) {
			return com.flintclient.client.ui.widget.PauseDock.HudBand.NONE;
		}
		net.minecraft.world.entity.Entity vehicle = player.getVehicle();
		boolean offhand = !player.getOffhandItem().isEmpty();
		if (player.isCreative()) {
			return com.flintclient.client.ui.widget.PauseDock.creative(vehicle != null, offhand);
		}
		int mount = vehicle instanceof net.minecraft.world.entity.LivingEntity living
			? com.flintclient.client.ui.widget.PauseDock.mountHearts(living.getMaxHealth()) : 0;
		boolean air = player.isUnderWater() || player.getAirSupply() < player.getMaxAirSupply();
		return com.flintclient.client.ui.widget.PauseDock.survival(player.getMaxHealth(), player.getAbsorptionAmount(),
			player.getArmorValue(), air, mount, offhand);
	}

	/** Minecraft's server list (Multiplayer), coming back to {@code parent}. */
	public static Object serverList(Object parent) {
		return new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen((Screen) parent);
	}

	// ---------- other mods' pause buttons ----------

	/**
	 * Every button other mods put on Minecraft's pause menu {@code vanilla} (Flashback, Replay Mod, Mod Menu, ...), in its order:
	 * any visible button whose words aren't Minecraft's own (a {@code menu.}, {@code gui.} or {@code options.} key). Flint's pause
	 * screen shows them as themselves and presses the real one ({@link #pressButton}).
	 */
	public static List<Object> modButtons(Object vanilla) {
		List<Object> out = new ArrayList<>();
		for (GuiEventListener child : ((Screen) vanilla).children()) {
			if (child instanceof AbstractButton button && com.flintclient.client.compat.GameCompat.visible(button) && !minecrafts(button) && !foreign(button)) {
				out.add(button);
			}
		}
		return out;
	}

	/**
	 * Controls never shown on Flint's pause screen (owner round 6), though Minecraft's own menu keeps them: Essential's (its own
	 * menu draws over stand-ins labelled "&lt;essential_...&gt;"), Mod Menu's Mods button (Flint's grid icon opens Mod Menu's
	 * list), any control labelled with a raw "&lt;...&gt;" placeholder, and ukulib's head button (owner round 12).
	 *
	 * <p>ukulib (uku3lig's library for uku's Armor HUD, TotemCounter, ...) puts an unlabelled square button with a player's head
	 * ({@code net.uku3lig.ukulib.utils.UkuButton}, from 26.2) in Minecraft's pause menu row of icons, opening its list of its mods'
	 * settings. Here it showed as an empty square. Those settings stay in Mod Menu when it is installed (Flint's grid icon opens
	 * it) and on Minecraft's own pause menu (the Original Pause Screen switch), where the button is kept.
	 */
	private static boolean foreign(AbstractWidget widget) {
		if (com.flintclient.client.ui.screen.ExternalButtons.essential(widget) || com.flintclient.client.ui.screen.ExternalButtons.placeholder(widget)) {
			return true;
		}
		if (widget.getClass().getName().startsWith("net.uku3lig.ukulib.") || "ukulib".equals(com.flintclient.client.ui.screen.ExternalButtons.ownerId(widget))) {
			return true;
		}
		if (widget.getClass().getName().startsWith("com.terraformersmc.modmenu.") || "modmenu".equals(com.flintclient.client.ui.screen.ExternalButtons.ownerId(widget))) {
			return true;
		}
		return widget.getMessage().getContents() instanceof TranslatableContents translated && translated.getKey().startsWith("modmenu.");
	}

	/** Whether Mod Menu is installed. */
	public static boolean modMenuInstalled() {
		return net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("modmenu");
	}

	/**
	 * Mod Menu's own list of mods (its "Mods" screen), coming back to {@code parent}, when Mod Menu is installed: through its API
	 * ({@code ModMenuApi.createModsScreen}), else its screen's class. Null without it, or when neither works (Flint's mods page then).
	 */
	public static @Nullable Object modMenuScreen(Object parent) {
		if (!modMenuInstalled()) {
			return null;
		}
		try {
			return Class.forName("com.terraformersmc.modmenu.api.ModMenuApi").getMethod("createModsScreen", Screen.class).invoke(null, parent);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError api) {
			try {
				return Class.forName("com.terraformersmc.modmenu.gui.ModsScreen").getConstructor(Screen.class).newInstance(parent);
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				FlintLog.LOGGER.warn("Flint: couldn't open Mod Menu's list of mods; Flint's mods page instead", e);
				return null;
			}
		}
	}

	private static boolean minecrafts(AbstractWidget widget) {
		if (widget.getMessage().getContents() instanceof TranslatableContents translated) {
			String key = translated.getKey();
			return key.startsWith("menu.") || key.startsWith("gui.") || key.startsWith("options.");
		}
		return false;
	}

	/** Presses a mod button as a click on it would. */
	public static boolean pressButton(Object vanilla, Object button) {
		AbstractWidget widget = (AbstractWidget) button;
		return widget.active && com.flintclient.client.compat.McCompat.clickWidget(widget);
	}

	/** Minecraft's button column on its pause menu {@code vanilla} (Back to Game's top to Save and Quit's bottom): x, y, width, height in GUI units. */
	public static int @Nullable [] columnBox(Object vanilla) {
		AbstractWidget back = find(vanilla, BACK);
		AbstractWidget quit = find(vanilla, QUIT);
		if (back == null || quit == null) {
			return null;
		}
		int[] top = com.flintclient.client.compat.McCompat.widgetBox(back);
		int[] end = com.flintclient.client.compat.McCompat.widgetBox(quit);
		return new int[] {top[0], top[1], top[2], end[1] + end[3] - top[1]};
	}

	/**
	 * Whether Flint's HUD mods stay off the screen now: Minecraft's pause menu with Flint's parts on it is shown
	 * ({@code ui.widget.PauseStrip#hidesHud}), so no blurred ghost box sits round the switch. For the shared HUD.
	 */
	public static boolean hidesHud() {
		return !com.flintclient.client.control.PauseLook.old() && com.flintclient.client.ui.widget.PauseStrip.hidesHud();
	}
}
