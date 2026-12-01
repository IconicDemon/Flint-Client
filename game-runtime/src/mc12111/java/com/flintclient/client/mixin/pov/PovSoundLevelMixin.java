package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.PovSound;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV: while the viewer is open, the live world (still ticking for the server) makes no sound and no particles in the clip. */
@Mixin(ClientLevel.class)
abstract class PovSoundLevelMixin {
	@Inject(method = {"playSeededSound*", "playLocalSound*", "playPlayerSound*", "levelEvent*", "addParticle*", "addAlwaysVisibleParticle*"},
		at = @At("HEAD"), cancellable = true, require = 0)
	private void flint$povLiveMuted(CallbackInfo ci) {
		if (PovSound.liveMuted((ClientLevel) (Object) this)) {
			ci.cancel();
		}
	}
}
