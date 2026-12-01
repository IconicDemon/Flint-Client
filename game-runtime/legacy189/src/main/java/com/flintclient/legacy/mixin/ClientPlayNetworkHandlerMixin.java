package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.LoginS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldTimeS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The server's game time, sent about once a second: the shared {@code ServerTicks} measures the server's ticks per second from
 * it (TPS), as 26.x's packet listener feeds it. At the tail: 1.8.9 first calls the handler on the network thread, which hands
 * the packet to the game thread by throwing before the handler's body, so only the game thread's call gets here. The login
 * the same way: Chat's Session markers line, once the world is joined.
 */
@Mixin(ClientPlayNetworkHandler.class)
public abstract class ClientPlayNetworkHandlerMixin {
	@Inject(method = "handleWorldTime", at = @At("TAIL"))
	private void flint$serverTicks(WorldTimeS2CPacket packet, CallbackInfo ci) {
		com.flintclient.client.control.feature.Features.SERVER_TICKS.record(packet.getTime(), System.nanoTime());
	}

	@Inject(method = "handleLogin", at = @At("TAIL"), require = 0)
	private void flint$sessionStarted(LoginS2CPacket packet, CallbackInfo ci) {
		if (!Flint.ready()) {
			return;
		}
		try {
			Flint.modules().chat.sessionStarted();
		} catch (RuntimeException e) {
			Flint.fault(Flint.modules().chat, e);
		}
	}
}
