package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGuiTarget;
import com.mojang.blaze3d.vertex.VertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sharp half-step GUI scaling on 1.21.1 ({@link SharpGuiTarget}): a draw while the larger target is bound means it holds something. */
@Mixin(VertexBuffer.class)
abstract class SharpGuiDrawNoteMixin {
	@Inject(method = "draw", at = @At("HEAD"))
	private void flint$drew(CallbackInfo callback) {
		SharpGuiTarget.drew();
	}
}
