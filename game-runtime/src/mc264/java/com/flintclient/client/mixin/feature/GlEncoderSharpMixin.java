package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGuiGl;
import com.mojang.renderpearl.backend.opengl.GlRenderPipeline;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft's OpenGL command encoder, for sharp half-step GUI scaling ({@link SharpGuiGl}): noted when made, asked for its
 * state manager (26.4 made the state manager an object the device hands its one encoder, where 26.3's was static), and told
 * when the filter bound its own program, so its next draw binds the program and pipeline state again (it only binds them when
 * they change).
 */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlCommandEncoder")
abstract class GlEncoderSharpMixin implements SharpGuiGl.Forgetful {
	@Shadow
	private GlRenderPipeline lastPipeline;
	@Shadow
	@Final
	private GlStateManager stateManager;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void flint$noteEncoder(CallbackInfo callback) {
		SharpGuiGl.encoder = this;
	}

	@Override
	public GlStateManager flint$stateManager() {
		return stateManager;
	}

	@Override
	public void flint$forgetBindings() {
		lastPipeline = null;
	}
}
