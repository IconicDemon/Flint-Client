package com.flintclient.client.ui;

import com.flintclient.client.platform.Frame;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * The Old UI main menu's scale (1.9.1 "New vs Old"): 1.0.8's own menu scale, so the Old title is the size it was in 1.0.8 on
 * every window (1.0.9's {@link MenuScale} draws Flint's new screens smaller per unit, which made the 1.0.8 menu look shrunk).
 * Pixels per menu unit: the window's height over 370, in half steps from 2 to 3.5, as far as the layout's least size (520 × 240)
 * fits, never under 1; on a high-density framebuffer at least Minecraft's GUI scale where that fits ({@code UiScale.hiDpi}).
 */
public final class MenuScaleOld {
	static final float DESIGN_HEIGHT = 370.0F;
	static final float MIN_WIDTH = 520.0F;
	static final float MIN_HEIGHT = 240.0F;
	static final float MIN_SCALE = 2.0F;
	static final float MAX_SCALE = 3.5F;
	/** Half steps, as 1.0.9's scale: whole device pixels for text and edges far more often than 1.0.8's tenths (sharp on a recording). */
	static final float STEPS = 2.0F;

	private MenuScaleOld() {
	}

	/** Pixels per menu unit for the current window (half steps), at 1.0.8's size. */
	public static float pixels() {
		return forWindow(Frame.drawWidth(), Frame.drawHeight(), Frame.windowGuiScale(), Frame.backingScale());
	}

	static float forWindow(int width, int height, int guiScale, float backing) {
		float fits = (float) Math.floor(Math.min(width / MIN_WIDTH, height / MIN_HEIGHT) * STEPS) / STEPS;
		return com.flintclient.client.ui.kit.UiScale.hiDpi(forWindow(width, height), guiScale, backing, fits);
	}

	static float forWindow(int width, int height) {
		float wanted = Math.round(height / DESIGN_HEIGHT * STEPS) / STEPS;
		float scale = Math.clamp(wanted, MIN_SCALE, MAX_SCALE);
		float fits = (float) Math.floor(Math.min(width / MIN_WIDTH, height / MIN_HEIGHT) * STEPS) / STEPS;
		return Math.max(1.0F, Math.min(scale, fits));
	}

	/** Sets {@code screen}'s width and height to the window in menu units (from its {@code init()}). */
	public static void adopt(Screen screen) {
		float px = pixels();
		screen.width = Math.max(1, (int) (Frame.drawWidth() / px));
		screen.height = Math.max(1, (int) (Frame.drawHeight() / px));
	}

	/** Whether {@code screen}'s size in menu units no longer matches the window (resized, or the scale changed). */
	public static boolean stale(Screen screen) {
		float px = pixels();
		return screen.width != Math.max(1, (int) (Frame.drawWidth() / px)) || screen.height != Math.max(1, (int) (Frame.drawHeight() / px));
	}

	/** A position in GUI units (as Minecraft reports the mouse) in this menu's units. */
	public static double toMenu(double gui) {
		return gui * Frame.windowGuiRatio() / pixels();
	}

	public static MouseButtonEvent toMenu(MouseButtonEvent event) {
		return new MouseButtonEvent(toMenu(event.x()), toMenu(event.y()), event.buttonInfo());
	}
}
