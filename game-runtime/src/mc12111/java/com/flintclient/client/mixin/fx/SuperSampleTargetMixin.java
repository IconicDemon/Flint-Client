package com.flintclient.client.mixin.fx;

import com.flintclient.client.control.fx.SuperSample;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Render quality ({@link SuperSample}): while the world is drawn, Minecraft's main target is the larger one. */
@Mixin(Minecraft.class)
abstract class SuperSampleTargetMixin {
	@Inject(method = "getMainRenderTarget", at = @At("HEAD"), cancellable = true)
	private void flint$renderQuality(CallbackInfoReturnable<RenderTarget> cir) {
		RenderTarget big = SuperSample.target();
		if (big != null) {
			cir.setReturnValue(big);
		}
	}
}
