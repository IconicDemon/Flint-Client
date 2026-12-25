package com.flintclient.client.ui.screen;

import com.flintclient.client.FlintClient;
import com.flintclient.client.mc.GuiGraphicsExtractor;
import com.flintclient.client.mc.TitleScreen;
import com.flintclient.client.ui.Motion;
import com.flintclient.client.ui.widget.MenuScaled;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The blend between Flint's main menu and Minecraft's title screen, both ways, on Minecraft 1.8.9: the same one move on the same
 * timeline as on every line ({@link MenuSwitchCurve}: the leaving menu's words go first, the backgrounds cross over the whole
 * move, the picked menu's words come in last; the switch both menus have stays put and sharp), where Minecraft's title screen is
 * 1.8.9's own (drawn through its own {@code render}). 1.8.9's title has no fade of its own: its words are faded by the title
 * screen's mixin, which keeps a copy of the screen as it was before them (its panorama with Flint's artwork,
 * {@link #underVanillaWords}) and lays it back over them at the end, at {@code 1 - }{@link #vanillaWords}. Render thread.
 */
public final class MenuBlend {
	/** How long the switch takes (lead 12-22: about 300 ms, one move; QA slows it with -Dflint.qa.blendMillis to photograph it). */
	static final long MILLIS = Long.getLong("flint.qa.blendMillis", 300L);
	/** QA: each frame of a blend logged with its layers' opacities (-Dflint.qa.blendLog=true). */
	private static final boolean LOG = Boolean.getBoolean("flint.qa.blendLog");

	/** Going to Vanilla: Flint's menu, drawn with Minecraft's title screen while it fades. */
	private static @Nullable FlintTitleScreen leavingFlint;
	/** Coming back to Flint: Minecraft's title screen, drawn under Flint's menu while it fades in. */
	private static net.minecraft.client.gui.screen.@Nullable Screen leavingVanilla;
	/** Coming back to Flint, while Minecraft's screen left behind is drawn: Flint's menu, whose artwork goes under its words. */
	private static @Nullable FlintTitleScreen arrivingFlint;
	private static long start;
	private static boolean drawingGhost;
	/** Whether this frame's drawing of Minecraft's screen left behind put Flint's artwork under its words. */
	private static boolean artworkUnderGhost;

	private MenuBlend() {
	}

	private static long now() {
		return System.nanoTime() / 1_000_000L;
	}

	/** Flint's switch picked Vanilla: Minecraft's title screen is shown at once and Flint's menu dissolves over it. */
	static void toVanilla(FlintTitleScreen from) {
		finish();
		com.flintclient.client.ui.widget.MenuToggle.slideTo(true);
		FlintTitleScreen.remember(true);
		if (!Motion.reduced()) {
			leavingFlint = from;
			start = now();
		}
		// Minecraft's title screen takes Flint's splash line as it opens (one line across the switch).
		openingVanilla = true;
		try {
			com.flintclient.client.mc.Minecraft.getInstance().gui.setScreen(new TitleScreen());
		} finally {
			openingVanilla = false;
		}
	}

	/** The Old UI's menu ({@link FlintTitleScreenOld}) picked Vanilla: Minecraft's title screen is shown at once, without a blend. */
	static void toVanillaPlain() {
		finish();
		com.flintclient.client.ui.widget.MenuToggle.slideTo(true);
		FlintTitleScreen.remember(true);
		openingVanilla = true;
		try {
			com.flintclient.client.mc.Minecraft.getInstance().gui.setScreen(new TitleScreen());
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
	public static void toFlint(net.minecraft.client.gui.screen.Screen from) {
		finish();
		com.flintclient.client.ui.widget.MenuToggle.slideTo(false);
		FlintTitleScreen.remember(false);
		if (!Motion.reduced()) {
			leavingVanilla = from;
			start = now();
		}
		// Minecraft's title screen asked for again: the 1.8.9 MinecraftMixin shows Flint's menu in its place now.
		switching = true;
		try {
			com.flintclient.client.mc.Minecraft.getInstance().gui.setScreen(new TitleScreen());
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

	public static boolean drawingGhost() {
		return drawingGhost;
	}

	static boolean leaving(FlintTitleScreen screen) {
		return leavingFlint == screen;
	}

	public static boolean coveringVanilla() {
		return leavingFlint != null;
	}

	/** True while Flint's menu comes in over Minecraft's title screen (its own entrance is the blend then). */
	static boolean blendingIn() {
		return leavingVanilla != null;
	}

	private static float raw() {
		return Math.min(1.0F, Math.max(0.0F, (now() - start) / (float) MILLIS));
	}

	private static boolean done() {
		return now() - start >= MILLIS;
	}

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
	 * timeline. -1 where the blend doesn't touch them.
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
	 * From Minecraft's title screen's drawing ({@code screen}), right after its panorama and its gradients, before its words:
	 * Flint's artwork crossing with that panorama (going to Vanilla Flint's leaves; coming back, on the screen left behind,
	 * Flint's arrives). True when Minecraft's words show nothing now: the rest of its drawing is skipped then.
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
		}
		return vanillaWords(screen) == 0.0F;
	}

	/**
	 * From the end of Minecraft's title screen's drawing: Flint's words leaving over it while the blend runs, then the screen's
	 * Flint parts ({@code extras}: the switch and the cards), which stay sharp on top. The pointer is in GUI units.
	 */
	public static void paintOverVanilla(GuiGraphicsExtractor graphics, List<MenuScaled> extras, int mouseX, int mouseY, float partialTick) {
		FlintTitleScreen ghost = leavingFlint;
		if (drawingGhost) {
			return;
		}
		float t = ghost == null ? 1.0F : raw();
		if (ghost != null) {
			log("to Vanilla", t);
		}
		float words = MenuSwitchCurve.words(MenuSwitchCurve.leaving(t));
		if (ghost != null && t < 1.0F && words > 0.0F) {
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
			if (extra.visible) {
				extra.paintInner(graphics, mouseX, mouseY, partialTick);
			}
		}
		if (ghost != null && (t >= 1.0F || done())) {
			finish();
		}
	}

	// ---------- Flint's menu coming back ----------

	/**
	 * From the start of Flint's menu's background ({@code flint}): Minecraft's title screen as it was, under Flint's menu fading
	 * in, with Flint's artwork drawn between its panorama and its words ({@link #artworkUnderGhost}).
	 */
	static boolean paintVanillaUnder(GuiGraphicsExtractor graphics, FlintTitleScreen flint, float partialTick) {
		artworkUnderGhost = false;
		net.minecraft.client.gui.screen.Screen ghost = leavingVanilla;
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
			ghost.render(-1, -1, partialTick);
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

	static float flintScene() {
		return leavingVanilla == null ? 1.0F : MenuSwitchCurve.scene(raw());
	}

	static float flintControlsShown() {
		return leavingVanilla == null ? 1.0F : MenuSwitchCurve.words(MenuSwitchCurve.arriving(raw()));
	}

	/** QA: one line a frame while a blend runs (-Dflint.qa.blendLog): its progress and each layer's opacity as drawn. */
	private static void log(String way, float t) {
		if (LOG) {
			FlintClient.LOGGER.info("Flint QA blend: {} t={} ms={} leaving={} arriving={} scene={} knob={} nanos={}", way, t, Math.round(t * MILLIS),
				MenuSwitchCurve.words(MenuSwitchCurve.leaving(t)), MenuSwitchCurve.words(MenuSwitchCurve.arriving(t)), MenuSwitchCurve.scene(t),
				com.flintclient.client.ui.widget.MenuToggle.knobNow(), System.nanoTime());
		}
	}
}
