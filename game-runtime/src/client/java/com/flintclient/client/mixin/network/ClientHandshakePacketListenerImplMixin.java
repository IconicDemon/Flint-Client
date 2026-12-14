package com.flintclient.client.mixin.network;

import com.flintclient.client.network.platform.NetworkHooks;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Login. None of these handlers hands its packet to the main thread, so each runs once, on the Netty
 * thread (the session check on the I/O pool); onDisconnect runs on the main thread when the connect screen
 * ticks a closed connection. Once per connection each, so plain callbacks are fine. The session check is
 * hooked where every line has it (authenticateServer: 26.4 replaced the hello and setEncryption with a key
 * exchange, handleKey and sendKeys, around the same check): it runs only when the server asks for one, and
 * encryption starts right after it unless it failed (on a LAN world a failure is only logged).
 */
@Mixin(ClientHandshakePacketListenerImpl.class)
abstract class ClientHandshakePacketListenerImplMixin {
	@Shadow
	@Final
	private Connection connection;
	@Shadow
	@Final
	private @Nullable ServerData serverData;

	@Inject(method = "authenticateServer", at = @At("HEAD"))
	private void flint$authenticating(String serverHash, CallbackInfoReturnable<@Nullable Component> callback) {
		NetworkHooks.hello(connection, true);
	}

	@Inject(method = "authenticateServer", at = @At("RETURN"))
	private void flint$authenticated(String serverHash, CallbackInfoReturnable<@Nullable Component> callback) {
		if (callback.getReturnValue() == null || serverData != null && serverData.isLan()) {
			NetworkHooks.encrypting(connection);
		}
	}

	@Inject(method = "handleLoginFinished", at = @At("HEAD"))
	private void flint$loginFinished(CallbackInfo callback) {
		NetworkHooks.loginFinished(connection);
	}

	@Inject(method = "handleDisconnect", at = @At("HEAD"))
	private void flint$kicked(ClientboundLoginDisconnectPacket packet, CallbackInfo callback) {
		NetworkHooks.kicked(connection, packet.reason());
	}

	@Inject(method = "onDisconnect", at = @At("HEAD"))
	private void flint$disconnected(DisconnectionDetails details, CallbackInfo callback) {
		NetworkHooks.disconnected(connection, details);
	}
}
