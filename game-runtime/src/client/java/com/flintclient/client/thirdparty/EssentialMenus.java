package com.flintclient.client.thirdparty;

import com.flintclient.client.FlintLog;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;
import org.jspecify.annotations.Nullable;

/**
 * Essential's own menus on Flint's main menu and pause screen. Essential (the "essential" mod) draws its menu (Host or Invite,
 * Social, Wardrobe, Pictures, Settings, its Account switcher on the main menu, and the player in their outfit) over Minecraft's
 * title screen and pause menu: it starts it from its hook on Minecraft's own screen drawing, and only for those two screens.
 * Flint's main menu draws itself (that hook never runs there) and Flint's pause screen isn't Minecraft's pause menu, so in Flint
 * none of Essential's menu showed and it was out of reach (QA 12-17, 26.4: no Essential layer at all on either screen). Here it
 * is put on Flint's screens the way Essential puts it on Minecraft's: one of Essential's layers over the screen, filled by
 * Essential's own menu code (its main-menu form on Flint's main menu, a Minecraft title screen), so every button is Essential's
 * own and does exactly what it does there (Essential's settings decide whether it shows at all).
 *
 * <p>Two things Essential's menu needs from a screen that Flint's didn't give it (QA 12-17: the layer was on, nothing drew):
 * Essential draws a screen's layer from its hook on Minecraft's own screen drawing, which Flint's screens draw in place of, so
 * Flint's layer is one Essential draws over whatever screen is shown ({@code AboveScreen}; it is taken off whenever Flint's
 * screen goes); and Essential lays its buttons out against Minecraft's own Singleplayer, Multiplayer and Quit (or Back to
 * Game and Save and Quit) buttons, found among the screen's controls by their text, so Flint's screens carry invisible
 * stand-ins of those over their own buttons that do the same ({@link #anchor}).
 *
 * <p>Reflection only (Flint doesn't build against Essential): without Essential nothing happens, and anything that fails leaves
 * Essential's menu off Flint's screens and is logged once. Render thread.
 */
public final class EssentialMenus {
	/** The texts' keys of Minecraft's buttons Essential lays its menu out against (title screen, then pause menu). */
	public static final String SINGLEPLAYER = "menu.singleplayer";
	public static final String MULTIPLAYER = "menu.multiplayer";
	public static final String QUIT = "menu.quit";
	public static final String BACK_TO_GAME = "menu.returnToGame";
	public static final String LEAVE = "menu.returnToMenu";

	/** Essential's layers on Flint's screens, by screen. */
	private static final Map<Object, Object> LAYERS = new WeakHashMap<>();
	/** The stand-ins made ({@link #anchor}), so a screen that drops other mods' controls keeps them. */
	private static final java.util.Set<Object> ANCHORS = java.util.Collections.newSetFromMap(new WeakHashMap<>());
	private static volatile @Nullable Api api;
	private static volatile boolean known;
	private static boolean warned;
	private static @Nullable Method anchorMaker;
	private static boolean anchorMakerKnown;

	private EssentialMenus() {
	}

	/** What is used of Essential, looked up once. */
	private record Api(Object overlay, Method createLayer, Method addLayer, Method removeLayer, Method window, Object aboveScreen,
		Class<?> display, Method initContent, Method enabled, Object noProxies) {
	}

	/** Whether Essential is in the game (its menu can go on Flint's screens). */
	public static boolean present() {
		return api() != null;
	}

	/** Whether Essential's menu shows on Flint's screens now: Essential is in the game and its menu is on in its own settings. */
	public static boolean shows() {
		Api essential = api();
		if (essential == null) {
			return false;
		}
		try {
			return Boolean.TRUE.equals(essential.enabled.invoke(null));
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			warn("reading whether Essential's menu is on", e);
			return false;
		}
	}

	/**
	 * An invisible stand-in of Minecraft's own button with the text {@code key}, over {@code x, y, w, h} (GUI units: where
	 * Flint's button that does the same is), for a Flint screen to put among its controls ({@code addWidget}) so Essential's
	 * menu lands by Flint's buttons as it does by Minecraft's. It is never drawn (no renderable), focused, hovered, pressed or
	 * read out (not visible, not active). Null without Essential, or on a line without such buttons (1.8.9).
	 */
	public static @Nullable Object anchor(String key, float x, float y, float w, float h) {
		if (api() == null) {
			return null;
		}
		if (!anchorMakerKnown) {
			anchorMakerKnown = true;
			try {
				anchorMaker = Class.forName("com.flintclient.client.thirdparty.EssentialAnchors")
					.getMethod("make", String.class, int.class, int.class, int.class, int.class);
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				anchorMaker = null;
			}
		}
		Method maker = anchorMaker;
		if (maker == null) {
			return null;
		}
		try {
			Object made = maker.invoke(null, key, Math.round(x), Math.round(y), Math.max(1, Math.round(w)), Math.max(1, Math.round(h)));
			ANCHORS.add(made);
			return made;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			warn("making the stand-ins Essential lays its menu out against", e);
			return null;
		}
	}

	/** Whether {@code widget} is one of the stand-ins ({@link #anchor}). */
	public static boolean isAnchor(Object widget) {
		return ANCHORS.contains(widget);
	}

	private static @Nullable Api api() {
		if (known) {
			return api;
		}
		known = true;
		try {
			ClassLoader loader = EssentialMenus.class.getClassLoader();
			if (loader.getResource("gg/essential/handlers/PauseMenuDisplay.class") == null) {
				return null;
			}
			Class<?> guiUtil = Class.forName("gg.essential.util.GuiUtil");
			Object overlay = guiUtil.getField("INSTANCE").get(null);
			Class<?> layer = Class.forName("gg.essential.gui.overlay.Layer");
			Class<?> priority = Class.forName("gg.essential.gui.overlay.LayerPriority");
			Class<?> display = Class.forName("gg.essential.handlers.PauseMenuDisplay");
			Class<?> proxies = Class.forName("gg.essential.gui.proxies.ProxiesHandler");
			Method initContent = null;
			for (Method m : display.getMethods()) {
				if (m.getName().equals("initContent") && m.getParameterCount() == 3 && m.getParameterTypes()[2] == proxies) {
					initContent = m;
				}
			}
			if (initContent == null) {
				throw new NoSuchMethodException("PauseMenuDisplay.initContent(screen, window, proxies)");
			}
			api = new Api(overlay, guiUtil.getMethod("createLayer", priority), guiUtil.getMethod("addLayer", layer), guiUtil.getMethod("removeLayer", layer),
				layer.getMethod("getWindow"), Class.forName("gg.essential.gui.overlay.LayerPriority$AboveScreen").getField("INSTANCE").get(null),
				display, initContent,
				display.getMethod("isEnabled"), Class.forName("gg.essential.gui.proxies.ProxiesHandler$None").getField("INSTANCE").get(null));
			FlintLog.LOGGER.info("Flint: Essential found; its menu shows on Flint's main menu and pause screen");
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			warn("reading Essential's menu code", e);
			api = null;
		}
		return api;
	}

	/**
	 * Puts Essential's menu on {@code screen} (Flint's main menu or pause screen, now laid out), in place of any it had: as
	 * Essential does each time Minecraft's title screen or pause menu is opened or resized. Nothing without Essential, or with
	 * Essential's menu turned off in its own settings.
	 */
	public static void attach(Object screen) {
		Api essential = api();
		if (essential == null) {
			return;
		}
		detach(screen);
		try {
			if (!Boolean.TRUE.equals(essential.enabled.invoke(null))) {
				return;
			}
			Object layer = essential.createLayer.invoke(essential.overlay, essential.aboveScreen);
			Object window = essential.window.invoke(layer);
			essential.initContent.invoke(essential.display.getConstructor().newInstance(), screen, window, essential.noProxies);
			essential.addLayer.invoke(essential.overlay, layer);
			LAYERS.put(screen, layer);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			warn("putting Essential's menu on a Flint screen", e);
		}
	}

	/** Puts it back where it is laid out afresh (the window resized), only where it was put. */
	public static void relayout(Object screen) {
		if (LAYERS.containsKey(screen)) {
			attach(screen);
		}
	}

	/** Takes Essential's menu off {@code screen} (it closed, or another screen replaced it). */
	public static void detach(Object screen) {
		Object layer = LAYERS.remove(screen);
		Api essential = api;
		if (layer == null || essential == null) {
			return;
		}
		try {
			essential.removeLayer.invoke(essential.overlay, layer);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			warn("taking Essential's menu off a Flint screen", e);
		}
	}

	private static void warn(String what, Throwable error) {
		if (!warned) {
			warned = true;
			FlintLog.LOGGER.warn("Flint: Essential's menu isn't on Flint's screens ({})", what, error);
		}
	}
}
