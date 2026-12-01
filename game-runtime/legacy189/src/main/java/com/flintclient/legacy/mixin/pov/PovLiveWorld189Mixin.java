package com.flintclient.legacy.mixin.pov;

import com.flintclient.legacy.pov.PovSound189;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV on 1.8.9: while the viewer is open, the live world (still ticking) puts no particles, sounds or world effects in it. */
@Mixin(World.class)
abstract class PovLiveWorld189Mixin {
	@Inject(method = {"addParticle*", "doEvent*", "playSound*"}, at = @At("HEAD"), cancellable = true, require = 0)
	private void flint$povLiveMuted(CallbackInfo ci) {
		if (PovSound189.liveMuted((World) (Object) this)) {
			ci.cancel();
		}
	}
}
