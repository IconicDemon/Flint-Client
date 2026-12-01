package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.ParticleLife;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.particle.SingleQuadParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Particle Changer's Fade out: a particle of a fading kind shrinks away over its life instead of vanishing at once. */
@Mixin(SingleQuadParticle.class)
abstract class ParticleFadeMixin {
	@ModifyReturnValue(method = "getQuadSize(F)F", at = @At("RETURN"))
	private float flint$fade(float size) {
		ParticleLife life = (ParticleLife) (Object) this;
		return life.flint$fades() ? size * life.flint$lifeLeft() : size;
	}
}
