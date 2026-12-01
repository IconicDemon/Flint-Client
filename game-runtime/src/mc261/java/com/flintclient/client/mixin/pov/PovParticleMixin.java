package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.PovParticles;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** POV particles: every particle the game creates is kept for a save (PovParticles), never while the viewer is open. */
@Mixin(ParticleEngine.class)
abstract class PovParticleMixin {
	@Inject(method = "createParticle", at = @At("HEAD"), require = 0)
	private void flint$povParticle(ParticleOptions options, double x, double y, double z, double dx, double dy, double dz,
		CallbackInfoReturnable<?> cir) {
		PovParticles.particle(options, x, y, z, dx, dy, dz);
	}

	/** While the POV viewer is open its particles age by clip time ({@code PovParticles.play}), not the wall clock. */
	@Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 0)
	private void flint$povClipTimeTick(CallbackInfo ci) {
		if (PovParticles.holdsRealTimeTick()) {
			ci.cancel();
		}
	}
}
