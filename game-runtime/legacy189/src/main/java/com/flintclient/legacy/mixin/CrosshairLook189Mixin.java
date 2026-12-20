package com.flintclient.legacy.mixin;

import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Your crosshair points where your camera looks, at every frame. On 1.8.9 a living entity's look direction is taken from its
 * head turn, and your own head turn only catches up with the mouse once a tick (20 times a second), so the block outline and
 * the player or block you hit trailed the camera by up to a tick while you turned. For you (the local player) the look now
 * comes from the same turn the camera is drawn with, as in Minecraft 1.9 and newer. Other players and mobs keep their head.
 */
@Mixin(LivingEntity.class)
abstract class CrosshairLook189Mixin extends Entity {
	CrosshairLook189Mixin(World world) {
		super(world);
	}

	@Inject(method = "getRotationVector(F)Lnet/minecraft/util/math/Vec3d;", at = @At("HEAD"), cancellable = true)
	private void flint$cameraLook(float tickDelta, CallbackInfoReturnable<Vec3d> callback) {
		if ((Object) this instanceof LocalClientPlayerEntity) {
			if (tickDelta == 1.0F) {
				callback.setReturnValue(this.getRotationVector(this.pitch, this.yaw));
			} else {
				callback.setReturnValue(this.getRotationVector(this.lastPitch + (this.pitch - this.lastPitch) * tickDelta,
					this.lastYaw + (this.yaw - this.lastYaw) * tickDelta));
			}
		}
	}
}
