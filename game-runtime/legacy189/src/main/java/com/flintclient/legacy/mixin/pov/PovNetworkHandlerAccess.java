package com.flintclient.legacy.mixin.pov;

import java.util.Map;
import java.util.UUID;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** POV on 1.8.9: the viewer's stand-in connection lists the recorded players (their skins), as a server's player list does. */
@Mixin(ClientPlayNetworkHandler.class)
public interface PovNetworkHandlerAccess {
	@Accessor("onlinePlayers")
	Map<UUID, PlayerInfo> flint$povPlayers();
}
