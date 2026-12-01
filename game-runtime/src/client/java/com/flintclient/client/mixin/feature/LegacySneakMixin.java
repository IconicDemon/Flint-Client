package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263LegacyHands;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Animations' old sneak camera: while you sneak the camera eases to 1.7's and 1.8's eye height instead of the modern one, and
 * with 1.7 it is there at once. Only the camera moves (the player's own eye height, hitbox and reach are untouched).
 */
@Mixin(Camera.class)
abstract class LegacySneakMixin {
	@Shadow
	private Entity entity;
	@Shadow
	private float eyeHeight;
	@Shadow
	private float eyeHeightOld;

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getEyeHeight()F"))
	private float flint$legacySneakEye(float eye) {
		return Mc263LegacyHands.eyeHeight(entity, eye);
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void flint$legacySneakSnap(CallbackInfo callback) {
		float snap = Mc263LegacyHands.snapEye(entity);
		if (snap > 0) {
			eyeHeight = snap;
			eyeHeightOld = snap;
		}
	}
}
