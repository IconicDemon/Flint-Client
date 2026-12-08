package com.flintclient.client.thirdparty.mixin;

import com.flintclient.client.platform.GuiScaleState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Better GUI Scale ({@code betterguiscale}, 1.21.11), when installed: the exact fraction it sizes the GUI to (2.5, while the
 * window keeps the whole step above it, 3, as its GUI scale) reaches {@link GuiScaleState#foreign}, so Flint's menus are laid out and take clicks at
 * the GUI size the window really has and draw on whole window pixels ({@code Frame.windowGuiRatio}). Read after it decided,
 * every time the window's GUI scale is set; its scale is a plain static field.
 */
@Pseudo
@Mixin(targets = "com.ingottt.betterguiscale.BetterGuiScale", remap = false)
abstract class BetterGuiScaleStateMixin {
	@Shadow(remap = false)
	private static double currentScale;

	@Inject(method = "onWindowScaleSet(I)Z", at = @At("RETURN"), require = 0, remap = false)
	private static void flint$foreignScale(int wholeScale, CallbackInfoReturnable<Boolean> callback) {
		double scale = currentScale;
		boolean fractional = Math.abs(scale - Math.rint(scale)) > 1e-6;
		GuiScaleState.setForeign(fractional ? scale : 0);
	}
}
