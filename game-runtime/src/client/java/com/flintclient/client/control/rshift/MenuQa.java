package com.flintclient.client.control.rshift;

import java.lang.ref.WeakReference;
import java.util.Locale;

import org.jetbrains.annotations.Nullable;

import com.flintclient.client.control.model.MenuTheme;
import com.flintclient.client.platform.MenuHost;

/**
 * The hidden QA tours' way into the Right Shift menu (the tour's {@code call} step, by reflection): opens it on a page in a
 * theme, then changes page. Off unless the game started with {@code -Dflint.menuQa=true}. Render thread.
 */
public final class MenuQa {
	public static final boolean ENABLED = Boolean.getBoolean("flint.menuQa");
	private static WeakReference<FlintMenu> current = new WeakReference<>(null);

	private MenuQa() {
	}

	/**
	 * Opens the menu in {@code theme} ("keep" keeps it; otherwise a look id such as {@code flint}, {@code ember} or
	 * {@code icecream}) on {@code page}: {@code home}, {@code mods}, {@code mod:<card key>}, {@code module:<module id>} or
	 * {@code settings[:<page key>]}.
	 */
	public static String open(String theme, String page) {
		if (!ENABLED) {
			return "off (start with -Dflint.menuQa=true)";
		}
		String picked = theme(theme);
		route(page);
		FlintMenu menu = new FlintMenu(null);
		current = new WeakReference<>(menu);
		MenuHost.show(menu);
		return "open " + page + " in " + picked;
	}

	/** Shows {@code page} (as in {@link #open}) in the open menu. */
	public static String page(String page) {
		FlintMenu menu = current.get();
		if (!ENABLED || menu == null) {
			return "no menu";
		}
		String p = page.trim();
		String lower = p.toLowerCase(Locale.ROOT);
		if (lower.equals("home")) {
			menu.showHome();
		} else if (lower.equals("mods")) {
			menu.showMods();
		} else if (lower.startsWith("mod:")) {
			menu.openMod(p.substring(4));
		} else if (lower.startsWith("module:")) {
			menu.openModule(p.substring(7));
		} else if (lower.startsWith("settings")) {
			menu.showSettings(p.length() > 9 ? p.substring(9) : null);
		} else if (lower.equals("hud")) {
			menu.openHudEditor();
		} else {
			return "unknown page " + page;
		}
		return "page " + page;
	}

	/** Adds a sample ReplayMod row to Third-party mods (before the menu opens), to capture the Not compatible tag. */
	public static String sampleIncompatible() {
		if (!ENABLED) {
			return "off";
		}
		ThirdPartyMods.addSample("replaymod", "ReplayMod");
		return "sample replaymod";
	}

	/** Shows the mods page with its filter {@code label} picked ("Installed": the third-party mods). */
	public static String filter(String label) {
		FlintMenu menu = current.get();
		if (!ENABLED || menu == null) {
			return "no menu";
		}
		menu.showMods();
		ModGridView grid = menu.gridView();
		return grid != null && grid.selectNamed(label.replace('_', ' ')) ? "filter " + label : "no filter " + label;
	}

	/** Mod tiles with their icon plate ("on") or without it ("off": the name moves up); the open grid lays out again. */
	public static String tileIcons(String on) {
		if (!ENABLED) {
			return "off";
		}
		ModTileView.plates = !"off".equalsIgnoreCase(on.trim());
		FlintMenu menu = current.get();
		ModGridView grid = menu == null ? null : menu.gridView();
		if (grid != null) {
			grid.retile();
		}
		return "tile icons " + (ModTileView.plates ? "on" : "off");
	}

	/** On a mod page: opens every folded section ("Advanced"), so a capture shows all its rows. */
	public static String unfold() {
		FlintMenu menu = current.get();
		if (!ENABLED || menu == null) {
			return "no menu";
		}
		return menu.currentView() instanceof ModPageView p ? "unfolded " + p.unfoldAll() : "not a mod page";
	}

	/** On a mod page: scrolls to screen {@code n} (0 the top; each 90% of the view), for the second shot of a long page. */
	public static String scroll(String n) {
		FlintMenu menu = current.get();
		if (!ENABLED || menu == null) {
			return "no menu";
		}
		int screen;
		try {
			screen = Integer.parseInt(n.trim());
		} catch (NumberFormatException e) {
			return "not a number: " + n;
		}
		return menu.currentView() instanceof ModPageView p ? (p.scrollScreen(screen) ? "screen " + screen : "short page") : "not a mod page";
	}

	/** Scrolls the open Settings page to its section {@code title} (underscores for spaces), as the nav link does. */
	public static String section(String title) {
		FlintMenu menu = current.get();
		if (!ENABLED || menu == null) {
			return "no menu";
		}
		String t = title.replace('_', ' ');
		return menu.currentView() instanceof SettingsView s && s.scrollToSection(t) ? "section " + t : "no section " + t;
	}

	/** Theme › Glass on ("on") or off (anything else), through the real row (the Theme page's way). */
	public static String glass(String on) {
		if (!ENABLED) {
			return "off";
		}
		boolean value = "on".equalsIgnoreCase(on.trim());
		Rows.Access.of(new Catalog.Row("Glass", "toggle", null, com.flintclient.client.control.model.GameOptions.MENU_GLASS, true)).set(value);
		return "glass " + (value ? "on" : "off");
	}

	/** General › Menu size ("small", "medium", "large"), through the real row: the open menu resizes as the player's click does. */
	public static String size(String name) {
		if (!ENABLED) {
			return "off";
		}
		com.flintclient.client.control.model.MenuSize value = com.flintclient.client.control.model.MenuSize.valueOf(
			name.trim().toUpperCase(java.util.Locale.ROOT));
		Rows.Access.of(new Catalog.Row("Menu size", "choice", null, com.flintclient.client.control.model.GameOptions.MENU_SIZE, true)).set(value);
		return "menu size " + value.label();
	}

	/**
	 * The scaled font table for a tour's log: faces made this session, fonts handed out (a face at one pixel scale each), and the
	 * pixel sizes the menu's types are drawn at now ({@link MenuStyle#typeSizes}), to compare a resized session with a fresh one.
	 */
	public static String fonts() {
		if (!ENABLED) {
			return "off";
		}
		return "faces " + com.flintclient.client.render.ScaledFont.count() + " fonts " + com.flintclient.client.render.ScaledFont.fontCount()
			+ " types " + MenuStyle.typeSizes();
	}

	/** General › Menu transparency (0-100, the row's track; the QA call passes a number), through the real row. */
	public static String seeThrough(int percent) {
		if (!ENABLED) {
			return "off";
		}
		int value = percent;
		Rows.Access.of(new Catalog.Row("Menu transparency", "slider", null, com.flintclient.client.control.model.GameOptions.MENU_TRANSPARENCY,
			true)).set(value);
		return "menu transparency " + value;
	}

	/**
	 * Motion shots: "hold" stops Flint's clock where it is, a number moves it on by that many milliseconds (the next frame shows
	 * that moment of the open or close motion), "live" lets it run again.
	 */
	public static String clock(String step) {
		if (!ENABLED) {
			return "off";
		}
		String s = step.trim();
		if (s.equals("live")) {
			com.flintclient.client.platform.Clock.hold(-1);
			return "clock live";
		}
		long ms = s.equals("hold") ? 0 : Long.parseLong(s.startsWith("+") ? s.substring(1) : s);
		com.flintclient.client.platform.Clock.hold(Math.max(0, ms));
		return "clock " + com.flintclient.client.platform.Clock.millis();
	}

	/** General › Animations on ("on") or off (anything else: the reduced-motion path), through the real setting. */
	public static String animations(String on) {
		if (!ENABLED) {
			return "off";
		}
		boolean value = "on".equalsIgnoreCase(on.trim());
		com.flintclient.client.control.ControlState.settings().setAnimations(value);
		return "animations " + (value ? "on" : "off") + ", reduced " + com.flintclient.client.ui.kit.ds.DsMotion.reduced();
	}

	/** Switches the look through the real setting (the Theme page's way); "keep" (or nothing) keeps it. */
	public static String theme(@Nullable String theme) {
		if (!ENABLED) {
			return "off";
		}
		// The tour's "current" arrives as the screen open (none in a world), so "keep" is the word for "leave the look as is".
		if (theme != null && !"keep".equals(theme) && !"current".equals(theme)) {
			MenuTheme.Look look = look(theme);
			if (look != null) {
				ThemeGrid.use(look);
			}
		}
		return com.flintclient.client.ui.kit.ds.DsTheme.id();
	}

	private static void route(String page) {
		String p = page.trim();
		String lower = p.toLowerCase(Locale.ROOT);
		if (lower.equals("mods")) {
			FlintMenu.nextMods();
		} else if (lower.startsWith("module:")) {
			FlintMenu.nextModule(p.substring(7));
		} else if (lower.startsWith("settings")) {
			FlintMenu.nextSettings(p.length() > 9 ? p.substring(9) : null);
		}
	}

	private static @Nullable MenuTheme.Look look(String id) {
		String key = id.trim().toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
		for (MenuTheme.Look look : MenuTheme.Look.values()) {
			if (look.id().replace("_", "").equals(key) || look.name().toLowerCase(Locale.ROOT).replace("_", "").equals(key)
				|| look.label().toLowerCase(Locale.ROOT).replace(" ", "").equals(key)) {
				return look;
			}
		}
		return MenuTheme.Look.forLauncher(id);
	}
}
