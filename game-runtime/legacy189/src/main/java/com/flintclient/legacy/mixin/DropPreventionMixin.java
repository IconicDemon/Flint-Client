package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.entity.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Drop Prevention: the drop key does nothing while the held item is protected (nothing is sent to the server). */
@Mixin(LocalClientPlayerEntity.class)
public abstract class DropPreventionMixin {
	@Inject(method = "dropItem(Z)Lnet/minecraft/entity/ItemEntity;", at = @At("HEAD"), cancellable = true)
	private void flint$protect(boolean all, CallbackInfoReturnable<ItemEntity> cir) {
		if (!Flint.ready()) {
			return;
		}
		try {
			LocalClientPlayerEntity self = (LocalClientPlayerEntity) (Object) this;
			if (Flint.modules().dropPrevention.blockDrop(self.inventory.getSelectedItem())) {
				cir.setReturnValue(null);
			}
		} catch (RuntimeException | LinkageError e) {
			Flint.fault(Flint.modules().dropPrevention, e);
		}
	}
}
