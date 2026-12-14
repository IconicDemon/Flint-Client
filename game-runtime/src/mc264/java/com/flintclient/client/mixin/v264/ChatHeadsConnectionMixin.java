package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.Mc263ChatHeads;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Chat Heads: joining a server forgets what the last one said (whether it names senders, whether it opted out). 26.4 hands
 * the connection the server's details in one record ({@code ServerConnectionDetails}) instead of host and port.
 */
@Mixin(Connection.class)
abstract class ChatHeadsConnectionMixin {
	@Inject(method = {
		"initiateServerboundPlayConnection(Lnet/minecraft/network/ServerConnectionDetails;Lnet/minecraft/network/protocol/login/ClientLoginPacketListener;)V",
		"initiateServerboundPlayConnection(Lnet/minecraft/network/ServerConnectionDetails;Lnet/minecraft/network/ProtocolInfo;Lnet/minecraft/network/ProtocolInfo;Lnet/minecraft/network/ClientboundPacketListener;Z)V"},
		at = @At("HEAD"))
	private void flint$newServer(CallbackInfo callback) {
		Mc263ChatHeads.connecting();
	}
}
