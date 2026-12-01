package com.flintclient.legacy.mixin.pov;

import com.flintclient.legacy.pov.PovRecorder189;
import net.minecraft.block.state.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** POV's block-change log on 1.8.9: every block the client world sets, and every chunk data the server sends (PovRecorder189). */
@Mixin(WorldChunk.class)
public abstract class PovChunkMixin {
	@Shadow
	@Final
	private World world;

	@Unique
	private char[][] flint$povBefore;

	@Inject(method = "setBlockState", at = @At("RETURN"))
	private void flint$povBlock(BlockPos pos, BlockState state, CallbackInfoReturnable<BlockState> cir) {
		BlockState before = cir.getReturnValue();
		if (before != null && world.isClient) {
			PovRecorder189.blockChanged((WorldChunk) (Object) this, world, pos, before, state);
		}
	}

	@Inject(method = "update", at = @At("HEAD"))
	private void flint$povBeforeData(byte[] data, int sections, boolean full, CallbackInfo ci) {
		flint$povBefore = PovRecorder189.beforeUpdate((WorldChunk) (Object) this, world, sections, full);
	}

	@Inject(method = "update", at = @At("RETURN"))
	private void flint$povAfterData(byte[] data, int sections, boolean full, CallbackInfo ci) {
		char[][] before = flint$povBefore;
		flint$povBefore = null;
		PovRecorder189.afterUpdate((WorldChunk) (Object) this, before);
	}
}
