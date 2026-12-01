package com.flintclient.client.mixin.fx;

import com.flintclient.client.control.fx.SuperSample;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Render quality ({@link SuperSample}) on 1.21.1 and 1.19.x: whenever the larger target is bound for drawing, the viewport is
 * its own size. Minecraft binds its main target again with {@code bindWrite(false)} (keeping the viewport) after it drew into a
 * window-sized one (the entity outline target's clear, say); with the larger target in its place the viewport stayed the
 * window's, so entities, the block outline and the hand were drawn shrunk into its corner while the terrain filled it all.
 */
@Mixin(RenderTarget.class)
abstract class SuperSampleBindMixin {
	@Inject(method = "bindWrite", at = @At("RETURN"), require = 0)
	private void flint$fullViewport(boolean setViewport, CallbackInfo ci) {
		RenderTarget self = (RenderTarget) (Object) this;
		if (!setViewport && self == SuperSample.target()) {
			GlStateManager._viewport(0, 0, self.viewWidth, self.viewHeight);
		}
	}
}
