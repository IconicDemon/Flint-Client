package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.PovSound;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV: while the viewer is open, the server's sounds, particles and world effects for the live world are dropped. */
@Mixin(ClientPacketListener.class)
abstract class PovSoundPacketMixin {
	@Inject(method = {"handleSoundEvent", "handleSoundEntityEvent", "handleParticleEvent", "handleLevelEvent"}, at = @At("HEAD"),
		cancellable = true, require = 0)
	private void flint$povLivePackets(CallbackInfo ci) {
		if (PovSound.livePackets((ClientPacketListener) (Object) this)) {
			ci.cancel();
		}
	}
}
