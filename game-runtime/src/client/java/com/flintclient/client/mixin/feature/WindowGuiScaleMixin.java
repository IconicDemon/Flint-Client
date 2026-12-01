package com.flintclient.client.mixin.feature;

import com.flintclient.client.platform.GuiScaleState;
import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Half-step GUI scales (1.5, 2.5, 3.5) for the GUI Scale module. Minecraft's own GUI scale is a whole number: {@code
 * setGuiScale} sizes the GUI to {@code ceil(framebuffer / scale)} units. When the module is drawing at a half step
 * ({@link GuiScaleState}), this recomputes the GUI size to the fraction once Minecraft's whole-number pass has run, so the HUD,
 * menus and the whole vanilla GUI sit at the half step. Everything Minecraft draws is laid out from this size, so it all follows
 * (no overflow: the module already clamped the scale to one the window holds). The scale came in as the nearest whole step above
 * the fraction, so Minecraft's own fields stay consistent; only the GUI size changes.
 *
 * <p>The method is matched by name so it fits every line (the scale is an {@code int} on 26.x and a {@code double} on the older
 * lines). Render thread.
 */
@Mixin(Window.class)
abstract class WindowGuiScaleMixin {
	@Shadow
	private int guiScaledWidth;
	@Shadow
	private int guiScaledHeight;

	@Shadow
	public abstract int getWidth();

	@Shadow
	public abstract int getHeight();

	@Inject(method = "setGuiScale", at = @At("TAIL"))
	private void flint$fractionalGuiScale(CallbackInfo callback) {
		double scale = GuiScaleState.fractional();
		if (scale > 0) {
			guiScaledWidth = Math.max(1, (int) Math.ceil(getWidth() / scale));
			guiScaledHeight = Math.max(1, (int) Math.ceil(getHeight() / scale));
		}
	}
}
