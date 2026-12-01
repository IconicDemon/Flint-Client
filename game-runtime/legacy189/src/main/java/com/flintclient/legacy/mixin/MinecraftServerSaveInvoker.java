package com.flintclient.legacy.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Backups: saves every world of the integrated server before it is zipped (what Save and Quit does first). */
@Mixin(MinecraftServer.class)
public interface MinecraftServerSaveInvoker {
	@Invoker("saveWorlds")
	void flint$saveWorlds(boolean silent);
}
