package com.flintclient.legacy.mixin.pov;

import com.flintclient.legacy.pov.PovParticles189;
import net.minecraft.block.state.BlockState;
import net.minecraft.client.ParticleManager;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** POV particles on 1.8.9: every particle and block-break effect is kept for a save; while viewing, only the clip's show. */
@Mixin(ParticleManager.class)
abstract class PovParticle189Mixin {
	@Inject(method = "addParticle(IDDDDDD[I)Lnet/minecraft/client/entity/particle/Particle;", at = @At("HEAD"), cancellable = true)
	private void flint$povParticle(int type, double x, double y, double z, double dx, double dy, double dz, int[] params,
		CallbackInfoReturnable<Object> cir) {
		if (!PovParticles189.particle(type, x, y, z, dx, dy, dz, params)) {
			cir.setReturnValue(null);
		}
	}

	@Inject(method = "addBlockMiningParticles(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/state/BlockState;)V", at = @At("HEAD"),
		cancellable = true)
	private void flint$povDestroy(BlockPos pos, BlockState state, CallbackInfo ci) {
		if (!PovParticles189.destroy(pos, state)) {
			ci.cancel();
		}
	}
}
