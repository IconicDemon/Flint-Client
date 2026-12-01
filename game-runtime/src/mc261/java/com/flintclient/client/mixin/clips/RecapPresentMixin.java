package com.flintclient.client.mixin.clips;

import com.flintclient.client.clips.RecapHooks;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Recap's frame grab: the finished frame, right before the buffer swap (26.1: RenderSystem.flipFrame). */
@Mixin(Minecraft.class)
abstract class RecapPresentMixin {
	@Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;flipFrame(Lcom/mojang/blaze3d/TracyFrameCapture;)V"))
	private void flint$recapFrame(boolean renderLevel, CallbackInfo callback) {
		RecapHooks.beforePresent();
	}
}
