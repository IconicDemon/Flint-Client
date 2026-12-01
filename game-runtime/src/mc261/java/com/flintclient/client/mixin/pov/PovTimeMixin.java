package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.Mc263Pov;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV: the server's time-of-day updates (reached on the game thread only), replayed for the clip's sky. */
@Mixin(ClientPacketListener.class)
abstract class PovTimeMixin {
	@Inject(method = "handleSetTime", at = @At("TAIL"))
	private void flint$povTime(ClientboundSetTimePacket packet, CallbackInfo ci) {
		Mc263Pov.timePacket((ClientPacketListener) (Object) this, packet);
	}
}
