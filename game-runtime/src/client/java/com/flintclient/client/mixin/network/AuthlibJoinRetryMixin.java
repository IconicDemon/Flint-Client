package com.flintclient.client.mixin.network;

import com.flintclient.client.control.feature.SessionJoins;
import com.flintclient.client.network.JoinRetry;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Joining an online server retries when Mojang's session server can't be reached (see {@link JoinRetry}). authlib 7.x and
 * 9.x (1.21.x, 26.1.x, 26.2) keep {@code joinServer} in {@code YggdrasilMinecraftSessionService}; 10.x and 13.x (26.3,
 * 26.4.x) keep it in {@code MinecraftServicesSessionService}. Each version has one of them, hence {@link Pseudo}; the
 * mixin plugin skips the absent one so Mixin doesn't warn about it (FlintMixinPlugin.pseudoTargetPresent).
 */
@Pseudo
@Mixin(targets = {"com.mojang.authlib.services.MinecraftServicesSessionService", "com.mojang.authlib.yggdrasil.YggdrasilMinecraftSessionService"}, remap = false)
abstract class AuthlibJoinRetryMixin {
	@WrapMethod(method = "joinServer(Ljava/util/UUID;Ljava/lang/String;Ljava/lang/String;)V", remap = false)
	private void flint$joinWithRetry(UUID profileId, String authenticationToken, String serverId, Operation<Void> original) {
		// Flint's own proof of the account keeps clear of this join while its server checks it (SessionJoins).
		SessionJoins.joined();
		try {
			JoinRetry.run(() -> original.call(profileId, authenticationToken, serverId));
		} finally {
			SessionJoins.joined();
		}
	}
}
