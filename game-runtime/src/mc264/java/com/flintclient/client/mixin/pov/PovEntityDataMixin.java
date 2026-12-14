package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.Mc263Pov;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV: an entity's metadata changed (reached on the game thread only): the recorder keyframes it on the next tick. */
@Mixin(ClientPacketListener.class)
abstract class PovEntityDataMixin {
	@Inject(method = "handleSetEntityData", at = @At("TAIL"))
	private void flint$povMeta(ClientboundSetEntityDataPacket packet, CallbackInfo ci) {
		Mc263Pov.metaChanged((ClientPacketListener) (Object) this, packet.id());
	}
}
