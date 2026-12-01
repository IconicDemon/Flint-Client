package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Weather Changer: the client world's rain and thunder as the sky, rain and snow read them; the server's worlds keep their own. */
@Mixin(World.class)
public abstract class ClientWorldWeatherMixin {
	@Inject(method = "getRain(F)F", at = @At("RETURN"), cancellable = true)
	private void flint$rain(float tickDelta, CallbackInfoReturnable<Float> cir) {
		if ((Object) this instanceof ClientWorld && Flint.ready() && Flint.modules().weatherChanger.enabled()) {
			cir.setReturnValue(Flint.modules().weatherChanger.rain(cir.getReturnValueF()));
		}
	}

	@Inject(method = "getThunder(F)F", at = @At("RETURN"), cancellable = true)
	private void flint$thunder(float tickDelta, CallbackInfoReturnable<Float> cir) {
		if ((Object) this instanceof ClientWorld && Flint.ready() && Flint.modules().weatherChanger.enabled()) {
			cir.setReturnValue(Flint.modules().weatherChanger.thunder(cir.getReturnValueF()));
		}
	}
}
