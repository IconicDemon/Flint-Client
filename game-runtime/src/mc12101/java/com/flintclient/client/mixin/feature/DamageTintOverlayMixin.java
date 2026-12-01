package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263DamageTint;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Damage Tint on 1.21.1 and 1.19.x, whose renderers ask for the overlay coordinates with the entity itself: a hurt entity's point
 * at its kind of damage and its fade step while the hurt tint is on.
 */
@Mixin(LivingEntityRenderer.class)
abstract class DamageTintOverlayMixin {
	@ModifyReturnValue(method = "getOverlayCoords(Lnet/minecraft/world/entity/LivingEntity;F)I", at = @At("RETURN"))
	private static int flint$tint(int coords, LivingEntity entity, float whiteOverlayProgress) {
		return Mc263DamageTint.coords(entity, coords);
	}
}
