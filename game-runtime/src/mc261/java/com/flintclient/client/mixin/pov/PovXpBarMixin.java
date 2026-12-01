package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.Mc263PovViewer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV: an opponent's XP bar isn't drawn (a server never sends another player's XP). */
@Mixin(net.minecraft.client.gui.contextualbar.ExperienceBarRenderer.class)
abstract class PovXpBarMixin {
	@Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
	private void flint$povNoXpBack(CallbackInfo ci) {
		if (Mc263PovViewer.hidesFoodXp()) {
			ci.cancel();
		}
	}

	@Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
	private void flint$povNoXp(CallbackInfo ci) {
		if (Mc263PovViewer.hidesFoodXp()) {
			ci.cancel();
		}
	}
}
