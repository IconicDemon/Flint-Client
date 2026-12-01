package com.flintclient.legacy;

import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.model.GuiScaleChoice;
import com.flintclient.client.control.model.mods.VisualMods;
import net.minecraft.client.Minecraft;

/**
 * The GUI Scale module on 1.8.9, with the half steps (1.5, 2.5, 3.5) the newer lines have. 1.8.9 works its GUI size out in one
 * place, the {@code Window} it builds wherever it needs the scaled resolution ({@code ScaledResolution} in Mojang's names): a
 * whole scale, the GUI size {@code ceil(pixels / scale)}, and the exact {@code pixels / scale} its HUD and screen projection is
 * set up from ({@code GameRenderer.setupGuiState}). {@code WindowScaleMixin} replaces those with the module's scale while it is
 * on, so the hotbar, chat, inventories, F3 and every menu are laid out and drawn at it; mouse positions follow, as 1.8.9 maps
 * them by the ratio of the GUI size to the window's. The whole-number field holds the nearest whole scale above a half step
 * (what the newer lines' {@code Window} does), so code that wants a whole number still gets a sane one.
 *
 * <p>The scale is the module's choice clamped to what the window holds ({@link GuiScaleChoice}), so nothing overflows. The math
 * is pure and tested ({@code GuiScale189Test}); {@link #poll} (every tick) notices the choice change and refits the open
 * screen, as Minecraft's own options screen does after its GUI Scale button.
 */
public final class GuiScale189 {
	/** The module's index in the shared state, looked up by the first {@link #poll} (Mods isn't touched before the game runs). */
	private static int index = -1;
	/** Set by the first {@link #poll}: until then (Minecraft starting up, the Mojang screen) Minecraft's own scale is used. */
	private static volatile boolean ready;
	/** The module's choice the GUI was last fitted to (-1: off). */
	private static int fittedChoice = Integer.MIN_VALUE;

	private GuiScale189() {
	}

	// ---------- pure ----------

	/** The scale to draw the GUI at on a {@code w × h} window for choice {@code index} (Auto, 1, 1.5, … 5), clamped to fit. */
	static double applied(int index, int w, int h) {
		return GuiScaleChoice.appliedFor(index, w, h);
	}

	/** The whole scale Minecraft's field holds for a scale: the scale itself when whole, else the nearest whole above it. */
	public static int wholeField(double scale) {
		return Math.max(1, (int) Math.ceil(scale - 1e-6));
	}

	/** A window size in GUI units, exactly ({@code pixels / scale}; what the GUI's projection spans). */
	public static double units(int pixels, double scale) {
		return pixels / scale;
	}

	/** A window size in whole GUI units, rounded up as 1.8.9 rounds it ({@code MathHelper.ceil(pixels / scale)}). */
	public static int unitsCeil(int pixels, double scale) {
		return Math.max(1, (int) Math.ceil(units(pixels, scale)));
	}

	/**
	 * A mouse position in window pixels re-expressed so that dividing it by the whole field ({@link #wholeField}) gives the
	 * position at the exact scale ({@code pixels / scale}): for 1.8.9 code that divides raw pixels by the whole scale (chat's
	 * click and hover lookup).
	 */
	public static int pixelsForWhole(int pixels, double scale) {
		return (int) Math.floor(pixels / scale * wholeField(scale) + 1e-6);
	}

	/** A GUI-unit length in window pixels at {@code scale}, rounded to the nearest pixel (viewports). */
	public static int pixels(double units, double scale) {
		return (int) Math.round(units * scale);
	}

	// ---------- live ----------

	/**
	 * The scale the module draws the GUI at on a {@code w × h} window now, or 0 when Minecraft's own scale applies (the module
	 * off, or the game still starting). Called from 1.8.9's {@code Window} constructor, many times a frame: a field and two reads.
	 */
	public static double active(int w, int h) {
		if (!ready || index < 0 || !Mods.on(index)) {
			return 0;
		}
		return applied(Mods.state(index).option(VisualMods.GuiScale.SCALE), w, h);
	}

	/** The scale the module draws at now when it is a half step (1.5, 2.5, 3.5), else 0 (a whole scale or the module off). */
	public static double fractional() {
		Minecraft mc = Minecraft.getInstance();
		double s = active(mc.width, mc.height);
		return s > 0 && !GuiScaleChoice.whole(s) ? s : 0;
	}

	/**
	 * Every tick: when the module is switched or its scale changed, the GUI is refitted (the open screen laid out again at the
	 * new size, Flint's cached scale dropped), so the change shows at once, menu open or not.
	 */
	public static void poll(Minecraft mc) {
		if (!ready) {
			index = Mods.index(VisualMods.GuiScale.ID);
			ready = true;
		}
		int choice = !Mods.on(index) ? -1 : Mods.state(index).option(VisualMods.GuiScale.SCALE);
		if (choice == fittedChoice) {
			return;
		}
		boolean first = fittedChoice == Integer.MIN_VALUE;
		fittedChoice = choice;
		if (first && choice < 0) {
			return;
		}
		refit(mc);
	}

	/** Lays the open screen out again at the GUI size the scale gives now. */
	static void refit(Minecraft mc) {
		com.flintclient.client.platform.Frame.scaleChanged();
		if (mc.screen != null) {
			net.minecraft.client.render.Window window = new net.minecraft.client.render.Window(mc);
			mc.screen.resize(mc, window.getWidth(), window.getHeight());
		}
	}
}
