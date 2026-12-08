package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGuiGl;
import com.mojang.renderpearl.backend.opengl.GlRenderPipeline;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft's OpenGL command encoder, for sharp half-step GUI scaling ({@link SharpGuiGl}): noted when made, and told when the
 * filter bound its own program, so its next draw binds the program and pipeline state again (it only binds them when they
 * change).
 */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlCommandEncoder")
abstract class GlEncoderSharpMixin implements SharpGuiGl.Forgetful {
	@Shadow
	private GlRenderPipeline lastPipeline;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void flint$noteEncoder(CallbackInfo callback) {
		SharpGuiGl.encoder = this;
	}

	@Override
	public void flint$forgetBindings() {
		lastPipeline = null;
	}
}
