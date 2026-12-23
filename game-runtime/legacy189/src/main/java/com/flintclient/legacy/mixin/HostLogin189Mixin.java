package com.flintclient.legacy.mixin;

import com.flintclient.client.host.HostSession;
import com.mojang.authlib.GameProfile;
import java.net.SocketAddress;
import net.minecraft.server.PlayerManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Host with friends on 1.8.9: a player the host's world doesn't take (Friends only and not a Flint friend, removed by the host
 * this session) is turned away at login, after Minecraft's own sign-in check and before they spawn, with the reason on their
 * screen (1.8.9's login check answers a plain message). The host's own (in-memory) connection is never asked. Optional
 * ({@code require = 0}): the hosting thread's once-a-second check stays behind it.
 */
@Mixin(PlayerManager.class)
abstract class HostLogin189Mixin {
	@Inject(method = "canLogin", at = @At("HEAD"), cancellable = true, require = 0)
	private void flint$hostLogin(SocketAddress address, GameProfile player, CallbackInfoReturnable<String> cir) {
		if (address instanceof io.netty.channel.local.LocalAddress || player == null || player.getId() == null) {
			return;
		}
		String refusal = HostSession.get().loginRefusal(player.getName(), player.getId().toString());
		if (refusal != null) {
			cir.setReturnValue(refusal);
		}
	}
}
