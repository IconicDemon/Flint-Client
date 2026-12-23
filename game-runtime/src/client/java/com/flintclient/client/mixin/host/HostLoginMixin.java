package com.flintclient.client.mixin.host;

import com.flintclient.client.host.HostSession;
import java.net.SocketAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Host with friends: a player the host's world doesn't take (Friends only and not a Flint friend, removed by the host this
 * session) is turned away at login, after Minecraft's own sign-in check and before they ever spawn, with the reason on their
 * screen. The host's own connection (in memory) is never asked; every other one is, whatever carries it (e4mc's relay, LAN). Optional ({@code require = 0}): a
 * Minecraft where this moved still hosts, with the hosting thread's once-a-second check behind it. 26.x, 1.21.11 and 1.21.10
 * (a player's name and id); 1.21.1 and 1.19.x have their own (a game profile).
 */
@Mixin(PlayerList.class)
abstract class HostLoginMixin {
	@Inject(method = "canPlayerLogin", at = @At("HEAD"), cancellable = true, require = 0)
	private void flint$hostLogin(SocketAddress address, NameAndId player, CallbackInfoReturnable<Component> cir) {
		if (address instanceof io.netty.channel.local.LocalAddress || player == null || player.id() == null) {
			return;
		}
		String refusal = HostSession.get().loginRefusal(player.name(), player.id().toString());
		if (refusal != null) {
			cir.setReturnValue(Component.literal(refusal));
		}
	}
}
