package com.flintclient.client.ui;

import com.flintclient.client.platform.Frame;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * The size Flint's own menus (the main menu's pages, the pause menu's parts, Minecraft's title's switch) are drawn at: every
 * Flint screen's one rule ({@link com.flintclient.client.ui.kit.UiScale#flint}), so a menu unit is a kit unit. The window's
 * height over 540 times the Interface size's factor, in half steps (720p 1.5, 1080p 2, 1440p 2.5, 2160p 4), at least 1.5 where
 * the layout's least size fits at 1.5, lowered only where it would not fit, never under 1. Minecraft's GUI scale changes nothing
 * here: its automatic scale on a large screen (5 or 6) made every part of the menu far larger than it was designed for.
 *
 * <p>A menu screen works in "menu units": its {@code width} and {@code height} are the window in menu units
 * ({@link #adopt}), it draws inside one {@code Canvas.beginAtGuiScale(graphics, pixels())} frame (which rounds every edge to a
 * whole pixel and rasterises text for its exact size), and mouse positions from Minecraft (in GUI units) are converted with
 * {@link #toMenu}.
 */
public final class MenuScale {
	/** The width it needs at least (a page's column and its top bar's two ends side by side). */
	static final float MIN_WIDTH = 520.0F;
	/** The layout's smallest height in units (Minecraft's own smallest GUI is 240 tall). */
	static final float MIN_HEIGHT = 240.0F;

	private MenuScale() {
	}

	/** Pixels per menu unit for the current window and Interface size (half steps; the legible least in points on a dense screen). */
	public static float pixels() {
		return forWindow(com.flintclient.client.ui.kit.Kit.prefs().uiScaleDelta(), Frame.drawWidth(), Frame.drawHeight(), Frame.backingScale());
	}

	/** Pixels per menu unit for a {@code width} × {@code height} pixel window at the Interface size {@code delta} (-1, 0, +1). Pure. */
	static float forWindow(int delta, int width, int height) {
		return forWindow(delta, width, height, 1.0F);
	}

	/** {@link #forWindow(int, int, int)} on a framebuffer of {@code backing} pixels per point ({@code UiScale.flint}). Pure. */
	static float forWindow(int delta, int width, int height, float backing) {
		return com.flintclient.client.ui.kit.UiScale.flint(delta, width, height, (int) MIN_WIDTH, (int) MIN_HEIGHT, backing);
	}

	/** {@link #forWindow(int, int, int)} at the Interface size's default. */
	static float forWindow(int width, int height) {
		return forWindow(0, width, height);
	}

	/** Sets {@code screen}'s width and height to the window in menu units (from its {@code init()}). */
	public static void adopt(Screen screen) {
		float px = pixels();
		screen.width = Math.max(1, (int) (Frame.drawWidth() / px));
		screen.height = Math.max(1, (int) (Frame.drawHeight() / px));
	}

	/**
	 * Whether {@code screen} was laid out ({@link #adopt}) for another scale or window than now: the window system told the game
	 * of a resize in two steps and the layout was made between them, or the scale's inputs changed with no resize at all. A menu
	 * screen checks this each frame and lays itself out again once, so a stale layout never shows (it drew the menu short of the
	 * window, black at the right and bottom). Render thread.
	 */
	public static boolean stale(Screen screen) {
		return stale(screen.width, screen.height, Frame.drawWidth(), Frame.drawHeight(), pixels());
	}

	/** {@link #stale(Screen)} for a screen {@code width × height} menu units on a {@code drawW × drawH} window at {@code px}. Pure. */
	static boolean stale(int width, int height, int drawW, int drawH, float px) {
		return width != Math.max(1, (int) (drawW / px)) || height != Math.max(1, (int) (drawH / px));
	}

	/**
	 * A position in GUI units (as Minecraft reports the mouse) in menu units. A GUI unit is {@link Frame#windowGuiRatio()} window
	 * pixels: at the GUI Scale module's half steps (1.5, 2.5, 3.5) that is the fraction, not the whole number the window reports
	 * as its GUI scale (the step above it), so the pointer lands where the menu is drawn and clicks reach the control under it.
	 */
	public static double toMenu(double gui) {
		return gui * Frame.windowGuiRatio() / pixels();
	}

	public static MouseButtonEvent toMenu(MouseButtonEvent event) {
		return new MouseButtonEvent(toMenu(event.x()), toMenu(event.y()), event.buttonInfo());
	}
}
