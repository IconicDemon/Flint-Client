package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** FOV Changer: the player's FOV modifier with each of Minecraft's parts scaled (vanilla's whenever the mod is off). */
@Mixin(ClientPlayerEntity.class)
public abstract class ClientPlayerFovMixin {
	@Inject(method = "getFovModifier()F", at = @At("HEAD"), cancellable = true)
	private void flint$fovChanger(CallbackInfoReturnable<Float> cir) {
		if (Flint.ready() && Flint.modules().fovChanger.enabled()) {
			try {
				cir.setReturnValue(Flint.modules().fovChanger.modifier((ClientPlayerEntity) (Object) this));
			} catch (RuntimeException e) {
				Flint.fault(Flint.modules().fovChanger, e);
			}
		}
	}
}
