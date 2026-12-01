package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.ParticleChanger;
import net.minecraft.client.entity.particle.Particle;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Particle Changer while a particle is drawn: see-through near your eyes in first person (its alpha), and a fading kind shrunk by
 * the life it has left (its size); both only while drawn.
 */
@Mixin(Particle.class)
public abstract class ParticleOpacity189Mixin implements ParticleChanger.Fading {
	@Shadow
	protected float alpha;
	@Shadow
	protected float size;
	@Shadow
	protected int age;
	@Shadow
	protected int lifetime;
	@Unique
	private float flint$alpha = Float.NaN;
	@Unique
	private float flint$size = Float.NaN;
	@Unique
	private boolean flint$fades;

	@Override
	public void flint$setFades(boolean fades) {
		flint$fades = fades;
	}

	@Inject(method = "render(Lnet/minecraft/client/render/vertex/BufferBuilder;Lnet/minecraft/entity/Entity;FFFFFF)V", at = @At("HEAD"))
	private void flint$seeThrough(BufferBuilder buffer, Entity camera, float tickDelta, float a, float b, float c, float d, float e,
		CallbackInfo ci) {
		flint$alpha = Float.NaN;
		flint$size = Float.NaN;
		if (!Flint.ready()) {
			return;
		}
		Entity self = (Entity) (Object) this;
		float shown = Flint.modules().particleChanger.alpha(self.x - Particle.cameraX, self.y - Particle.cameraY, self.z - Particle.cameraZ, alpha);
		if (shown != alpha) {
			flint$alpha = alpha;
			alpha = shown;
		}
		if (flint$fades && lifetime > 0) {
			flint$size = size;
			size *= Math.max(0, Math.min(1, 1 - (age + tickDelta) / lifetime));
		}
	}

	@Inject(method = "render(Lnet/minecraft/client/render/vertex/BufferBuilder;Lnet/minecraft/entity/Entity;FFFFFF)V", at = @At("RETURN"))
	private void flint$restore(BufferBuilder buffer, Entity camera, float tickDelta, float a, float b, float c, float d, float e,
		CallbackInfo ci) {
		if (!Float.isNaN(flint$alpha)) {
			alpha = flint$alpha;
			flint$alpha = Float.NaN;
		}
		if (!Float.isNaN(flint$size)) {
			size = flint$size;
			flint$size = Float.NaN;
		}
	}
}
