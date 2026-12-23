package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.ParticleManager;
import net.minecraft.client.entity.particle.Particle;
import net.minecraft.entity.Entity;
import net.minecraft.entity.particle.ParticleType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Particle Changer: each critical or enchanted hit emitter Minecraft makes, made as many times as the multiplier says; each
 * particle the first-person filter or its kind's amount leaves out never made, a kind shown more often copied, and each one made
 * given its kind's size and tint. Overlay's Hide Elder Guardian curse leaves out the curse's face (MOB_APPEARANCE).
 */
@Mixin(ParticleManager.class)
public abstract class ParticleEmitterMixin {
	@Unique
	private boolean flint$adding;

	@Inject(method = "addEmitter(Lnet/minecraft/entity/Entity;Lnet/minecraft/entity/particle/ParticleType;)V", at = @At("HEAD"))
	private void flint$more(Entity entity, ParticleType type, CallbackInfo ci) {
		if (flint$adding || !Flint.ready() || !Flint.modules().particleChanger.enabled()) {
			return;
		}
		int extra = Flint.modules().particleChanger.emitters(type) - 1;
		if (extra <= 0) {
			return;
		}
		flint$adding = true;
		try {
			for (int i = 0; i < extra; i++) {
				((ParticleManager) (Object) this).addEmitter(entity, type);
			}
		} finally {
			flint$adding = false;
		}
	}

	@Inject(method = "addParticle(IDDDDDD[I)Lnet/minecraft/client/entity/particle/Particle;", at = @At("HEAD"), cancellable = true)
	private void flint$filter(int type, double x, double y, double z, double xd, double yd, double zd, int[] params,
		CallbackInfoReturnable<Particle> cir) {
		if (Flint.ready() && (Flint.modules().overlay.hideParticle(type) || !Flint.modules().particleChanger.create((ParticleManager) (Object) this, type, x, y, z, xd, yd, zd, params))) {
			cir.setReturnValue(null);
		}
	}

	@Inject(method = "addParticle(IDDDDDD[I)Lnet/minecraft/client/entity/particle/Particle;", at = @At("RETURN"))
	private void flint$made(int type, double x, double y, double z, double xd, double yd, double zd, int[] params,
		CallbackInfoReturnable<Particle> cir) {
		if (Flint.ready()) {
			Flint.modules().particleChanger.made(type, cir.getReturnValue());
		}
	}
}
