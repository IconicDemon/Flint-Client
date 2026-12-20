package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.Freelook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Freelook: while it is on, the mouse turns only the camera, and the camera is placed with the camera's angles. */
@Mixin(GameRenderer.class)
public abstract class FreelookMixin {
	@Shadow
	private Minecraft minecraft;

	@Redirect(method = "render(FJ)V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/entity/living/player/LocalClientPlayerEntity;updateLocalPlayerCamera(FF)V"))
	private void flint$turn(LocalClientPlayerEntity player, float dx, float dy) {
		if (Flint.ready() && Freelook.active()) {
			Flint.modules().freelook.turn(dx, dy);
		} else {
			player.updateLocalPlayerCamera(dx, dy);
		}
	}

	@Inject(method = "transformCamera(F)V", at = @At("HEAD"))
	private void flint$cameraAngles(float tickDelta, CallbackInfo ci) {
		if (Flint.ready()) {
			Freelook.beginCamera(minecraft.getCamera());
		}
	}

	@Inject(method = "transformCamera(F)V", at = @At("RETURN"))
	private void flint$ownAngles(float tickDelta, CallbackInfo ci) {
		Freelook.endCamera();
	}
}
