package com.flintclient.client.mixin.pov;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** 1.21.1: Minecraft's own level swap without its loading screen (setLevel there takes a ReceivingLevelScreen reason and shows it). */
@Mixin(Minecraft.class)
public interface PovLevelAccessor {
	@Invoker("updateLevelInEngines")
	void flint$updateLevelInEngines(ClientLevel level);
}
