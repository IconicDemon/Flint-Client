package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.SharpGui189;
import net.minecraft.client.render.platform.GLX;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sharp half-step GUI scales ({@link SharpGui189}): notes the framebuffer bound for drawing, so the pass never asks GL for it. */
@Mixin(GLX.class)
abstract class SharpGuiGlx189Mixin {
	@Inject(method = "bindFramebuffer(II)V", at = @At("HEAD"))
	private static void flint$sharpBound(int target, int fbo, CallbackInfo callback) {
		SharpGui189.boundFramebuffer(target, fbo);
	}
}
