package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.EntityRef;
import com.flintclient.client.control.platform.Mc263DamageTint;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Damage Tint: a hurt entity's overlay coordinates (the hurt flash's row and column in Minecraft's overlay texture) point at its
 * kind of damage and its fade step while the hurt tint is on. Every renderer and layer that asks Minecraft for them gets the same.
 */
@Mixin(LivingEntityRenderer.class)
abstract class DamageTintOverlayMixin {
	@ModifyReturnValue(method = "getOverlayCoords(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)I", at = @At("RETURN"))
	private static int flint$tint(int coords, LivingEntityRenderState state, float whiteOverlayProgress) {
		return Mc263DamageTint.coords(((EntityRef) state).flint$entity(), coords);
	}
}
