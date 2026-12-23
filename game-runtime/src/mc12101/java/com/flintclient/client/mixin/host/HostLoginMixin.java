package com.flintclient.client.mixin.host;

import com.flintclient.client.host.HostSession;
import com.mojang.authlib.GameProfile;
import java.net.SocketAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Host with friends' login check (see the shared one) for 1.21.1, 1.19.2 and 1.19, whose login check takes a game profile:
 * a player the host's world doesn't take is turned away at login, before they spawn. The host's own (in-memory) connection is
 * never asked. Optional ({@code require = 0}).
 */
@Mixin(PlayerList.class)
abstract class HostLoginMixin {
	@Inject(method = "canPlayerLogin", at = @At("HEAD"), cancellable = true, require = 0)
	private void flint$hostLogin(SocketAddress address, GameProfile player, CallbackInfoReturnable<Component> cir) {
		if (address instanceof io.netty.channel.local.LocalAddress || player == null || player.getId() == null) {
			return;
		}
		String refusal = HostSession.get().loginRefusal(player.getName(), player.getId().toString());
		if (refusal != null) {
			cir.setReturnValue(Component.literal(refusal));
		}
	}
}
