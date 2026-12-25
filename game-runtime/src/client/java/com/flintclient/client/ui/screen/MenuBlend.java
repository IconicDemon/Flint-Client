package com.flintclient.client.ui.screen;

import com.flintclient.client.FlintClient;
import com.flintclient.client.ui.Motion;
import com.flintclient.client.ui.widget.MenuScaled;
import com.flintclient.client.ui.widget.MenuToggle;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * The blend between Flint's main menu and Minecraft's title screen, both ways, as one move on one timeline
 * ({@link MenuSwitchCurve}, lead 12-22, round 5): the menu picked is shown at once and the one left behind is drawn with it for
 * a moment. Each menu is two layers, its background (Flint's artwork, Minecraft's panorama) and its words (logo, splash,
 * buttons, icons, lines): the leaving menu's words go first, the backgrounds cross over the whole move, the picked menu's words
 * come in last, the same both ways. Minecraft's words fade through its title screen's own fade (the mixins set it from
 * {@link #fadeInStart}), apart from its panorama; Flint's artwork is drawn between the two ({@link #underVanillaWords}). Nothing
 * moves or scales, and the two menus' words never both show. What both menus have in the same place (the menu switch, its
 * thumb sliding) stays put and sharp throughout. Render thread.
 */
public final class MenuBlend {
	/** How long the switch takes (lead 12-22: about 300 ms, one move; QA slows it with -Dflint.qa.blendMillis to photograph it). */
	static final long MILLIS = Long.getLong("flint.qa.blendMillis", 300L);
	/** QA: each frame of a blend logged with its layers' opacities (-Dflint.qa.blendLog=true). */
	private static final boolean LOG = Boolean.getBoolean("flint.qa.blendLog");

	/** Going to Vanilla: Flint's menu, drawn with Minecraft's title screen while it fades. */
	private static @Nullable FlintTitleScreen leavingFlint;
	/** Coming back to Flint: Minecraft's title screen, drawn under Flint's menu while it fades in. */
	private static @Nullable Screen leavingVanilla;
	/** Coming back to Flint, while Minecraft's screen left behind is drawn: Flint's menu, whose artwork goes under its words. */
	private static @Nullable FlintTitleScreen arrivingFlint;
	private static long start;
	/** True while a menu left behind is being drawn (its own blend hooks do nothing then). */
	private static boolean drawingGhost;
	/** Whether this frame's drawing of Minecraft's screen left behind put Flint's artwork under its words. */
	private static boolean artworkUnderGhost;

	private MenuBlend() {
	}

	/** Flint's switch picked Vanilla: Minecraft's title screen is shown at once and Flint's menu dissolves over it. */
	static void toVanilla(FlintTitleScreen from) {
		finish();
		MenuToggle.slideTo(true);
		FlintTitleScreen.remember(true);
		if (!Motion.reduced()) {
			leavingFlint = from;
			start = Util.getMillis();
		}
		// Minecraft's title screen takes Flint's splash line as it opens (one line across the switch).
		openingVanilla = true;
		try {
			Minecraft.getInstance().gui.setScreen(new TitleScreen());
		} finally {
			openingVanilla = false;
		}
	}

	/** The Old UI's menu ({@link FlintTitleScreenOld}) picked Vanilla: Minecraft's title screen is shown at once, without a blend. */
	static void toVanillaPlain() {
		finish();
		MenuToggle.slideTo(true);
		FlintTitleScreen.remember(true);
		openingVanilla = true;
		try {
			Minecraft.getInstance().gui.setScreen(new TitleScreen());
		} finally {
			openingVanilla = false;
		}
	}

	/** True while the menu switch opens Minecraft's title screen from Flint's menu. */
	private static boolean openingVanilla;

	/**
	 * Whether the menu switch is opening Minecraft's title screen from Flint's menu: it shows Flint's splash line then
	 * ({@link com.flintclient.client.ui.widget.MinecraftSplash#line}); opened any other way, Flint's menu takes its line.
	 */
	public static boolean openingVanilla() {
		return openingVanilla;
	}

	/** The switch on Minecraft's title screen picked Flint: Flint's menu is shown at once and fades in over it. */
	public static void toFlint(Screen from) {
		finish();
		MenuToggle.slideTo(false);
		FlintTitleScreen.remember(false);
		if (!Motion.reduced()) {
			leavingVanilla = from;
			start = Util.getMillis();
		}
		// Gui.setScreen turns this into Flint's menu (FlintTitleScreen.titleFor).
		switching = true;
		try {
			Minecraft.getInstance().gui.setScreen(new TitleScreen());
		} finally {
			switching = false;
		}
	}

	/** True while the switch builds Flint's menu: it keeps the splash line it showed (the switch changes no text). */
	private static boolean switching;

	/** Whether Flint's menu is being built by the menu switch (it keeps its splash line then). */
	public static boolean switching() {
		return switching;
	}

	/**
	 * Whether {@code screen} is Minecraft's own title screen (Vanilla on the menu switch, or the one drawn under Flint's menu as
	 * it blends in): it keeps Minecraft's own panorama, never the menu background (owner 12-21).
	 */
	public static boolean vanillaTitle(Object screen) {
		return screen instanceof TitleScreen && !(screen instanceof FlintTitleScreen) && !(screen instanceof FlintTitleScreenOld);
	}

	/** True while a menu is being drawn as the one left behind. */
	public static boolean drawingGhost() {
		return drawingGhost;
	}

	/** True while {@code screen} is Flint's menu fading away (it keeps what it draws until the blend ends). */
	static boolean leaving(FlintTitleScreen screen) {
		return leavingFlint == screen;
	}

	/** True while Flint's menu dissolves over Minecraft's title screen (the switch and cards there are drawn after it). */
	public static boolean coveringVanilla() {
		return leavingFlint != null;
	}

	/** True while Flint's menu comes in over Minecraft's title screen (its own entrance is the blend then). */
	static boolean blendingIn() {
		return leavingVanilla != null;
	}

	/** How far the blend is (0..1, linear). */
	private static float raw() {
		return Math.min(1.0F, Math.max(0.0F, (Util.getMillis() - start) / (float) MILLIS));
	}

	private static boolean done() {
		return Util.getMillis() - start >= MILLIS;
	}

	/** Ends the blend: the menu left behind is let go. */
	static void finish() {
		FlintTitleScreen flint = leavingFlint;
		leavingFlint = null;
		leavingVanilla = null;
		if (flint != null) {
			flint.ghostDone();
		}
	}

	// ---------- Minecraft's title screen: its words apart from its panorama ----------

	/**
	 * How much of Minecraft's words (its buttons, logo, splash and lines; not its panorama) {@code screen}, Minecraft's own title
	 * screen, shows now: going to Vanilla they arrive, coming back (it is the screen left behind) they leave, both on the one
	 * timeline. -1 where the blend leaves its own fade alone.
	 */
	public static float vanillaWords(Object screen) {
		if (leavingFlint != null && !drawingGhost) {
			return MenuSwitchCurve.words(MenuSwitchCurve.arriving(raw()));
		}
		if (drawingGhost && leavingVanilla != null && screen == leavingVanilla) {
			return MenuSwitchCurve.words(MenuSwitchCurve.leaving(raw()));
		}
		return -1.0F;
	}

	/**
	 * Minecraft's title screen's {@code fadeInStart} that has its words at {@code words} now (from {@link #vanillaWords}; -1: at
	 * full, its fade over on the frame it next draws). Its own fade shows the widgets, logo, splash and lines from 0 to full
	 * over its second second (1 to 2 s after the start), with its panorama already full: so a start {@code 1 + words} seconds
	 * ago shows them at {@code words}, and nothing under 1 s ago.
	 */
	public static long fadeInStart(float words) {
		long now = Util.getMillis();
		if (words < 0.0F) {
			return now - 2001L;
		}
		return words <= 0.0F ? now - 999L : now - 1000L - Math.round(1000.0F * Math.min(1.0F, words));
	}

	/**
	 * From Minecraft's title screen's drawing ({@code screen}), right after its panorama, before its words: Flint's artwork
	 * crossing with that panorama (going to Vanilla Flint's leaves; coming back, on the screen left behind, Flint's arrives).
	 * True when Minecraft's words show nothing now: the rest of its drawing is skipped then (its words would be drawn at 0, and
	 * on 1.21.1 its own fade returns early there, past the hooks at its end).
	 */
	public static boolean underVanillaWords(GuiGraphicsExtractor graphics, Object screen) {
		float t = raw();
		FlintTitleScreen art = null;
		float shown = 0.0F;
		if (leavingFlint != null && !drawingGhost) {
			art = leavingFlint;
			shown = 1.0F - MenuSwitchCurve.scene(t);
		} else if (drawingGhost && leavingVanilla != null && screen == leavingVanilla && arrivingFlint != null) {
			art = arrivingFlint;
			shown = MenuSwitchCurve.scene(t);
			artworkUnderGhost = true;
		}
		if (art != null && shown > 0.0F) {
			graphics.nextStratum();
			boolean was = drawingGhost;
			drawingGhost = true;
			try {
				art.paintArtwork(graphics, shown);
			} catch (RuntimeException | LinkageError e) {
				FlintClient.LOGGER.warn("Flint: the main menu blend stopped", e);
				artworkUnderGhost = false;
			} finally {
				drawingGhost = was;
			}
			graphics.nextStratum();
		}
		return vanillaWords(screen) == 0.0F;
	}

	/**
	 * From the end of Minecraft's title screen's drawing: Flint's words leaving over it while the blend runs, then the screen's
	 * Flint parts ({@code extras}: the switch and the cards), which stay sharp on top.
	 */
	public static void paintOverVanilla(GuiGraphicsExtractor graphics, List<MenuScaled> extras, int mouseX, int mouseY, float partialTick) {
		FlintTitleScreen ghost = leavingFlint;
		if (drawingGhost || ghost == null) {
			return;
		}
		float t = raw();
		log("to Vanilla", t);
		float words = MenuSwitchCurve.words(MenuSwitchCurve.leaving(t));
		if (t < 1.0F && words > 0.0F) {
			graphics.nextStratum();
			drawingGhost = true;
			try {
				ghost.paintGhostWords(graphics, words);
			} catch (RuntimeException | LinkageError e) {
				FlintClient.LOGGER.warn("Flint: the main menu blend stopped", e);
				t = 1.0F;
			} finally {
				drawingGhost = false;
			}
		}
		graphics.nextStratum();
		for (MenuScaled extra : extras) {
			if (com.flintclient.client.compat.GameCompat.visible(extra)) {
				extra.paintInner(graphics, mouseX, mouseY, partialTick);
			}
		}
		if (t >= 1.0F || done()) {
			finish();
		}
	}

	// ---------- Flint's menu coming back ----------

	/**
	 * From the start of Flint's menu's background ({@code flint}): Minecraft's title screen as it was, under Flint's menu fading
	 * in, with Flint's artwork drawn between its panorama and its words ({@link #artworkUnderGhost}). False once there is
	 * nothing to draw (no blend, or it is over).
	 */
	static boolean paintVanillaUnder(GuiGraphicsExtractor graphics, FlintTitleScreen flint, float partialTick) {
		artworkUnderGhost = false;
		Screen ghost = leavingVanilla;
		if (ghost == null || drawingGhost) {
			return false;
		}
		if (done()) {
			finish();
			return false;
		}
		log("to Flint", raw());
		drawingGhost = true;
		arrivingFlint = flint;
		try {
			com.flintclient.client.compat.Widgets.drawBackground(ghost, graphics, -1, -1, partialTick);
			graphics.nextStratum();
			com.flintclient.client.compat.Widgets.drawScreen(ghost, graphics, -1, -1, partialTick);
		} catch (RuntimeException | LinkageError e) {
			FlintClient.LOGGER.warn("Flint: the main menu blend stopped", e);
			finish();
			artworkUnderGhost = false;
			return false;
		} finally {
			drawingGhost = false;
			arrivingFlint = null;
		}
		graphics.nextStratum();
		return true;
	}

	/** Whether this frame's {@link #paintVanillaUnder} drew Flint's artwork already (under Minecraft's words, as they leave). */
	static boolean artworkUnderGhost() {
		return artworkUnderGhost;
	}

	/** How much of Flint's artwork shows while it comes in over Minecraft's panorama (1 when it isn't blending). */
	static float flintScene() {
		return leavingVanilla == null ? 1.0F : MenuSwitchCurve.scene(raw());
	}

	/** How much of Flint's words and controls show while its menu comes in: after Minecraft's have gone (1 when it isn't blending). */
	static float flintControlsShown() {
		return leavingVanilla == null ? 1.0F : MenuSwitchCurve.words(MenuSwitchCurve.arriving(raw()));
	}

	/** QA: one line a frame while a blend runs (-Dflint.qa.blendLog): its progress and each layer's opacity as drawn. */
	private static void log(String way, float t) {
		if (LOG) {
			FlintClient.LOGGER.info("Flint QA blend: {} t={} ms={} leaving={} arriving={} scene={} knob={} nanos={}", way, t, Math.round(t * MILLIS),
				MenuSwitchCurve.words(MenuSwitchCurve.leaving(t)), MenuSwitchCurve.words(MenuSwitchCurve.arriving(t)), MenuSwitchCurve.scene(t),
				MenuToggle.knobNow(), System.nanoTime());
		}
	}
}
