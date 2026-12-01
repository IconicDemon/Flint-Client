package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hitbox: while the mod is on, each F3+B hitbox Minecraft would draw is drawn the mod's way instead. */
@Mixin(EntityRenderDispatcher.class)
public abstract class HitboxMixin {
	@Inject(method = "renderHitbox(Lnet/minecraft/entity/Entity;DDDFF)V", at = @At("HEAD"), cancellable = true)
	private void flint$hitbox(Entity entity, double x, double y, double z, float yaw, float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().hitbox.enabled()) {
			ci.cancel();
			try {
				Flint.modules().hitbox.draw(entity, x, y, z, tickDelta);
			} catch (RuntimeException e) {
				Flint.fault(Flint.modules().hitbox, e);
			}
		}
	}
}
