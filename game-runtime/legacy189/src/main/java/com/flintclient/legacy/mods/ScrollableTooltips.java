package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.TooltipScroll;
import com.flintclient.client.control.model.mods.UtilityMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;

/**
 * Scrollable Tooltips on 1.8.9, the shared module's backend, as on every line (26.x's {@code Mc263Tooltips}, the same
 * {@link TooltipScroll}): turning the mouse wheel while a tooltip shows moves one that doesn't fit the window (any one with
 * Free scrolling), sideways with the Horizontal key held, smaller or larger with the Scale key held; a new tooltip opens at its
 * first line (Snap to start) and at the Default scale. ScreenTooltipMixin places and scales 1.8.9's tooltip (which, unlike
 * newer Minecraft's, runs off the top of the window when it is too tall) and gives it the wheel first; a wheel notch the tooltip
 * doesn't use goes to the screen as before.
 */
public final class ScrollableTooltips extends Module {
	public final Setting.Bool snapStart = bool(UtilityMods.ScrollableTooltips.SNAP_START);
	public final Setting.Key verticalKey = key(UtilityMods.ScrollableTooltips.VERTICAL_KEY);
	public final Setting.Key horizontalKey = key(UtilityMods.ScrollableTooltips.HORIZONTAL_KEY);
	public final Setting.Bool free = bool(UtilityMods.ScrollableTooltips.FREE);
	public final Setting.Bool lineShift = bool(UtilityMods.ScrollableTooltips.LINE_SHIFT);
	public final Setting.Key scaleKey = key(UtilityMods.ScrollableTooltips.SCALE_KEY);
	public final Setting.Int defaultScale = integer(UtilityMods.ScrollableTooltips.DEFAULT_SCALE);
	public final Setting.Int scrollSpeed = integer(UtilityMods.ScrollableTooltips.SCROLL_SPEED);
	public final Setting.Bool invert = bool(UtilityMods.ScrollableTooltips.INVERT);
	public final Setting.Bool arrowKeys = bool(UtilityMods.ScrollableTooltips.ARROW_KEYS);

	public final TooltipScroll scroll = new TooltipScroll();

	public ScrollableTooltips() {
		super(UtilityMods.ScrollableTooltips.ID, "tooltips");
	}

	/**
	 * Before 1.8.9 draws a tooltip of {@code lines} at the pointer ({@code mouseX, mouseY}) on a screen {@code screenW x screenH}:
	 * pushes a transform that moves and scales the box vanilla is about to draw; false (nothing pushed) when off.
	 */
	public boolean begin(java.util.List<String> lines, int mouseX, int mouseY, int screenW, int screenH, TextRenderer font) {
		if (!enabled() || lines == null || lines.isEmpty()) {
			return false;
		}
		int w = 0;
		for (String line : lines) {
			w = Math.max(w, font.getWidth(line));
		}
		int h = 8 + (lines.size() > 1 ? 2 + (lines.size() - 1) * 10 : 0);
		long now = System.nanoTime();
		scroll.begin(w, h, lines.size(), now, snapStart.on(), defaultScale.value() / 100F);
		float s = scroll.scale();
		int sw = Math.max(1, Math.round(w * s));
		int sh = Math.max(1, Math.round(h * s));
		// Where 1.8.9 puts a box of the scaled size, then moved by the scroll.
		int x = place(mouseX, sw, screenW, true);
		int y = place(mouseY, sh, screenH, false);
		scroll.place(x, y, sw, sh, screenW, screenH, free.on(), now, !lineShift.on());
		if (arrowKeys.on()) {
			// LWJGL 2's arrow keys: up 200, down 208, left 203, right 205.
			scroll.keys(AutoText.held(200), AutoText.held(208), AutoText.held(203), AutoText.held(205), scrollSpeed.value(), now);
		}
		float drawX = x + scroll.offsetX();
		float drawY = y + scroll.offsetY();
		// Where 1.8.9 will draw the unscaled box: the transform takes that corner to (drawX, drawY), at the scale.
		int vx = place(mouseX, w, screenW, true);
		int vy = place(mouseY, h, screenH, false);
		GlStateManager.pushMatrix();
		GlStateManager.translatef(drawX, drawY, 0);
		GlStateManager.scalef(s, s, 1);
		GlStateManager.translatef(-vx, -vy, 0);
		return true;
	}

	/** 1.8.9's placement of a box {@code size} wide (or tall) for the pointer at {@code at}. */
	static int place(int at, int size, int screen, boolean horizontal) {
		if (horizontal) {
			int x = at + 12;
			return x + size > screen ? x - 28 - size : x;
		}
		int y = at - 12;
		return y + size + 6 > screen ? screen - size - 6 : y;
	}

	/** After the tooltip: the transform {@link #begin} pushed. */
	public void end() {
		GlStateManager.popMatrix();
	}

	/** A wheel event of {@code notches} (positive: up) in a screen: true when the tooltip took it (the screen then doesn't get it). */
	public boolean wheel(int notches) {
		if (!enabled() || notches == 0 || !scroll.showing(System.nanoTime())) {
			return false;
		}
		if (AutoText.held(scaleKey.code())) {
			return scroll.zoom(notches);
		}
		double amount = TooltipScroll.notches(notches, scrollSpeed.value(), invert.on());
		if (AutoText.held(horizontalKey.code())) {
			return scroll.scroll(false, amount, lineShift.on());
		}
		int vertical = verticalKey.code();
		return (vertical == 0 || AutoText.held(vertical)) && scroll.scroll(true, amount, lineShift.on());
	}
}
