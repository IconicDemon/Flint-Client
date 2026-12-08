package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGui119;
import com.mojang.blaze3d.vertex.VertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sharp half-step GUI scales on 1.19.x ({@link SharpGui119}): every draw goes through VertexBuffer.draw; one made while the
 * larger target is bound means it has something to shrink (a clear target is never shrunk: the vignette's and the crosshair's
 * window turns cost nothing when the GUI drew nothing before them).
 */
@Mixin(VertexBuffer.class)
abstract class SharpGuiDrawMixin {
	@Inject(method = "draw", at = @At("HEAD"))
	private void flint$sharpDrew(CallbackInfo callback) {
		SharpGui119.drew();
	}
}
