package com.flintclient.client.mixin.fx;

import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Visual Polish's Clarity ({@code control.fx.ClarityGl}): the finished world (and hand) sharpened, before the HUD is drawn. */
@Mixin(GameRenderer.class)
abstract class ClarityMixin {
	@org.spongepowered.asm.mixin.Shadow
	private net.minecraft.resources.Identifier postEffectId;
	@org.spongepowered.asm.mixin.Shadow
	private boolean effectActive;

	/** Render quality: the world into the larger target ({@code control.fx.SuperSample}). */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V"))
	private void flint$renderQuality(CallbackInfo ci) {
		com.flintclient.client.control.fx.SuperSample.begin(postEffectId != null && effectActive);
	}

	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V", shift = At.Shift.AFTER))
	private void flint$clarity(CallbackInfo ci) {
		// Render quality: the larger world shrunk into the frame first (the outlines, effects and HUD then draw at its size).
		com.flintclient.client.control.fx.SuperSample.end();
		if (com.flintclient.client.control.fx.VisualPolish.clarity() <= 0 && !com.flintclient.client.control.fx.VisualPolish.antiAliasing()) {
			return;
		}
		var main = com.flintclient.client.compat.McCompat.mainRenderTarget();
		// OpenGL only: on another backend (Vulkan) the frame is no GL texture and ClarityGl is never reached.
		if (main != null && main.getColorTexture() instanceof com.mojang.blaze3d.opengl.GlTexture gl) {
			com.flintclient.client.control.fx.ClarityGl.apply(gl.glId(), main.width, main.height);
		}
	}
}
