package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263CleanView;
import com.flintclient.client.control.platform.Mc263Particles;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Particle Changer: a particle the first-person filter (CleanView) or its kind's amount leaves out is never created, a kind
 * shown more often gets its copies, and each one made gets its kind's size and tint. Overlay leaves out the Elder Guardian's
 * curse ghost when asked.
 */
@Mixin(ParticleEngine.class)
abstract class ParticleVisibilityMixin {
	@Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
	private void flint$filter(ParticleOptions options, double x, double y, double z, double xd, double yd, double zd,
		CallbackInfoReturnable<Particle> callback) {
		// Overlay's Hide Elder Guardian curse: its ghost is a particle (only that kind is ever checked further).
		if (com.flintclient.client.control.platform.Mc263Visuals.hideParticle(options) || !Mc263CleanView.create(options, x, y, z)
			|| !Mc263Particles.create((ParticleEngine) (Object) this, options, x, y, z, xd, yd, zd)) {
			callback.setReturnValue(null);
		}
	}

	@Inject(method = "createParticle", at = @At("RETURN"))
	private void flint$made(ParticleOptions options, double x, double y, double z, double xd, double yd, double zd,
		CallbackInfoReturnable<Particle> callback) {
		Mc263Particles.made(options, callback.getReturnValue());
	}
}
