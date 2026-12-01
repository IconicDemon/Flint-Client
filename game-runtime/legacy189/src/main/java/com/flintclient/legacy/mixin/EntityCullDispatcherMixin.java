package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.Culling189;
import net.minecraft.client.render.Culler;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Smart entity culling ({@link Culling189}): when Minecraft has decided an entity is on screen and would be drawn, an entity
 * that is in fact fully hidden behind solid blocks is skipped instead, for more frames where many entities pile up out of
 * sight. Only ever turns a "draw" into a "skip" (never the other way), only when Flint's Smart entity culling is on, and
 * only for an entity {@link Culling189} finds hidden; a visible entity is left exactly as Minecraft decided.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityCullDispatcherMixin {
	@Inject(method = "shouldRender(Lnet/minecraft/entity/Entity;Lnet/minecraft/client/render/Culler;DDD)Z",
		at = @At("RETURN"), cancellable = true)
	private void flint$cull(Entity entity, Culler culler, double camX, double camY, double camZ, CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValueZ() && Flint.ready() && Culling189.enabled()) {
			try {
				if (Culling189.occluded(entity, camX, camY, camZ)) {
					cir.setReturnValue(false);
				}
			} catch (RuntimeException | LinkageError e) {
				Culling189.fault(e);
			}
		}
	}
}
