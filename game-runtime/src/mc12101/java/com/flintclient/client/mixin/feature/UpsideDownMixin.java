package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Animations;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Animations' Upside-down players: Minecraft's own Dinnerbone check (static on 1.21.1) says yes for every player. */
@Mixin(LivingEntityRenderer.class)
abstract class UpsideDownMixin {
	@ModifyReturnValue(method = "isEntityUpsideDown(Lnet/minecraft/world/entity/LivingEntity;)Z", at = @At("RETURN"))
	private static boolean flint$upsideDown(boolean original, LivingEntity entity) {
		return Mc263Animations.upsideDown(entity, original);
	}
}
