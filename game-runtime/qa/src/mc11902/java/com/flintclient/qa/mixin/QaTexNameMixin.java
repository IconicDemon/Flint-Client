package com.flintclient.qa.mixin;

import com.flintclient.qa.QaTexHazard;
import com.mojang.blaze3d.platform.TextureUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** QaTexHazard: every GL texture name the game makes. */
@Mixin(TextureUtil.class)
abstract class QaTexNameMixin {
	@Inject(method = "generateTextureId", at = @At("RETURN"))
	private static void flintqa$generated(CallbackInfoReturnable<Integer> cir) {
		if (QaTexHazard.ON) {
			QaTexHazard.generated(cir.getReturnValueI());
		}
	}
}
