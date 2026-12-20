package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hurt Cam: Hurtcam enabled off skips Minecraft's hurt camera; otherwise its tilt and its death roll (the turns about the view
 * axis) are times the multiplier. The two turns about the up axis only set the tilt's direction and stay Minecraft's.
 */
@Mixin(GameRenderer.class)
public abstract class HurtCam189Mixin {
	@Inject(method = "applyHurtCam(F)V", at = @At("HEAD"), cancellable = true)
	private void flint$hurtCamOff(float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && !Flint.modules().hurtCam.runs()) {
			ci.cancel();
		}
	}

	@Redirect(method = "applyHurtCam(F)V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/platform/GlStateManager;rotatef(FFFF)V"))
	private void flint$hurtCamTurn(float angle, float x, float y, float z) {
		GlStateManager.rotatef(z != 0 && Flint.ready() ? Flint.modules().hurtCam.angle(angle) : angle, x, y, z);
	}
}
