package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.Mc263Pov;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** POV: every block change in the client's world (before and after), for rolling a saved clip's chunks back to its start. */
@Mixin(LevelChunk.class)
abstract class PovBlockMixin {
	@Shadow
	@Final
	Level level;

	@Inject(method = "setBlockState", at = @At("RETURN"))
	private void flint$povBlock(BlockPos pos, BlockState state, boolean moving, CallbackInfoReturnable<BlockState> cir) {
		BlockState before = cir.getReturnValue();
		if (before != null && level.isClientSide()) {
			Mc263Pov.blockChanged(level, pos, before, state);
		}
	}
}
