package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263DamageTint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Damage Tint: the server's critical hit particles on an entity mark its hit as a critical one. At the return: the packet's first
 * call (on the network thread) hands it to the game thread by throwing before the body.
 */
@Mixin(ClientPacketListener.class)
abstract class DamageTintPacketMixin {
	@Inject(method = "handleAnimate", at = @At("RETURN"))
	private void flint$crit(ClientboundAnimatePacket packet, CallbackInfo callback) {
		if (packet.getAction() == ClientboundAnimatePacket.CRITICAL_HIT) {
			ClientLevel level = Minecraft.getInstance().level;
			if (level != null) {
				Mc263DamageTint.crit(level.getEntity(packet.getId()));
			}
		}
	}
}
