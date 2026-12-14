package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.Mc263Pov;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * POV: a chunk (re)loaded from the server; a clip that started before can't roll it back, so its save leaves it out.
 * (No target arguments captured: the method's parameters differ between 26.x lines; the loaded chunk says where.)
 */
@Mixin(ClientChunkCache.class)
abstract class PovChunkLoadMixin {
	@Shadow
	@Final
	ClientLevel level;

	@Inject(method = "replaceWithPacketData", at = @At("RETURN"))
	private void flint$povChunk(CallbackInfoReturnable<LevelChunk> cir) {
		LevelChunk chunk = cir.getReturnValue();
		if (chunk != null) {
			Mc263Pov.chunkLoaded(level, chunk.getPos().x(), chunk.getPos().z());
		}
	}
}
