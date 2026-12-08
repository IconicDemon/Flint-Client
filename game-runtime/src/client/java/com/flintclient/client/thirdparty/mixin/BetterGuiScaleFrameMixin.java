package com.flintclient.client.thirdparty.mixin;

import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.GuiScaleState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Better GUI Scale's smooth mode ({@code GuiSupersampler}) draws a frame's whole GUI into a picture at the whole GUI scale (1.2×
 * the window at 2.5) and stretches it over the window, softly. Flint's own screens are drawn for window pixels at the exact
 * fraction, so while one is shown the frame is drawn straight to the window instead: that mod's own direct path (its
 * projection and scissors at the fraction), crisp. Vanilla screens and the HUD keep its smooth mode; Flint then draws on that
 * picture's pixels ({@link GuiScaleState#foreignSupersampled}, {@code Frame.supersampledNow}). Render thread.
 */
@Pseudo
@Mixin(targets = "com.ingottt.betterguiscale.render.GuiSupersampler", remap = false)
abstract class BetterGuiScaleFrameMixin {
	@Shadow(remap = false)
	private static boolean active;

	@Inject(method = "beginFrame()V", at = @At("TAIL"), require = 0, remap = false)
	private static void flint$flintScreensDirect(CallbackInfo callback) {
		GuiScaleState.setForeignSupersampled(active);
		if (active && Frame.flintScreenShown()) {
			active = false;
		}
	}
}
