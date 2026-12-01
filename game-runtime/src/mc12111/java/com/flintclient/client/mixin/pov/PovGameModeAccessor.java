package com.flintclient.client.mixin.pov;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** POV: the HUD of a POV frame follows the watched player's game mode, not the viewer's (set without touching abilities). */
@Mixin(MultiPlayerGameMode.class)
public interface PovGameModeAccessor {
	@Accessor("localPlayerMode")
	GameType flint$mode();

	@Accessor("localPlayerMode")
	void flint$setMode(GameType mode);
}
