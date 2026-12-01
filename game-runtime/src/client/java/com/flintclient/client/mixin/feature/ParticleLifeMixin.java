package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.ParticleLife;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Particle Changer's Fade out: a particle remembers whether its kind fades, and tells how much of its life is left. */
@Mixin(Particle.class)
abstract class ParticleLifeMixin implements ParticleLife {
	@Shadow
	protected int age;
	@Shadow
	protected int lifetime;
	@Unique
	private boolean flint$fades;

	@Override
	public boolean flint$fades() {
		return flint$fades;
	}

	@Override
	public void flint$setFades(boolean fades) {
		flint$fades = fades;
	}

	@Override
	public float flint$lifeLeft() {
		return lifetime <= 0 ? 1 : Math.max(0, Math.min(1, 1 - age / (float) lifetime));
	}
}
