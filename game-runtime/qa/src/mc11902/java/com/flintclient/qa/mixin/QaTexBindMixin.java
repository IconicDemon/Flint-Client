package com.flintclient.qa.mixin;

import com.flintclient.qa.QaTexHazard;
import com.mojang.blaze3d.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** QaTexHazard: every texture bind through the game's GL state (the shaders' samplers bind through it too). */
@Mixin(GlStateManager.class)
abstract class QaTexBindMixin {
	@Inject(method = "_bindTexture", at = @At("HEAD"))
	private static void flintqa$bind(int texture, CallbackInfo ci) {
		if (QaTexHazard.ON) {
			QaTexHazard.bound(texture);
		}
	}
}
