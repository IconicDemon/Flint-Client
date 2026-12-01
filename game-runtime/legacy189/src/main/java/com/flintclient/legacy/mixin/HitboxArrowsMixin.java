package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.render.entity.layer.StuckArrowLayer;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hitbox's Hide stuck arrows: the arrows stuck in a player or mob aren't drawn (only how it looks). */
@Mixin(StuckArrowLayer.class)
public abstract class HitboxArrowsMixin {
	@Inject(method = "render(Lnet/minecraft/entity/living/LivingEntity;FFFFFFF)V", at = @At("HEAD"), cancellable = true)
	private void flint$hideArrows(LivingEntity entity, float a, float b, float c, float d, float e, float f, float g, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().hitbox.hidesArrows()) {
			ci.cancel();
		}
	}
}
