package com.flintclient.client.mixin.pov;

import java.util.Map;
import java.util.UUID;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The POV viewer's own (unconnected) packet listener: its level, and the player infos that carry the recorded skins. */
@Mixin(ClientPacketListener.class)
public interface PovListenerAccessor {
	@Accessor("level")
	void flint$setLevel(ClientLevel level);

	@Accessor("playerInfoMap")
	Map<UUID, PlayerInfo> flint$playerInfos();
}
