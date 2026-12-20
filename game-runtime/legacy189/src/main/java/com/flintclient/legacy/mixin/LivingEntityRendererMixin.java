package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.OwnNametag;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Damage Tint (and, while it's off, Animations' Damage color): the hurt tint's colour and strength (Minecraft puts red, green, blue and strength into its tint buffer, in that
 * order, before any other colour). Nametags: your own nametag in third person, by Minecraft's own nametag rules (OwnNametag).
 */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin {
	private static final String SETUP = "setupOverlayColor(Lnet/minecraft/entity/living/LivingEntity;FZ)Z";
	private static final String PUT = "Ljava/nio/FloatBuffer;put(F)Ljava/nio/FloatBuffer;";

	@ModifyArg(method = SETUP, at = @At(value = "INVOKE", target = PUT, ordinal = 0, remap = false))
	private float flint$hurtRed(float v) {
		return Flint.ready() ? Flint.modules().damageTint.part(0, Flint.modules().hitColor.part(0, v)) : v;
	}

	@ModifyArg(method = SETUP, at = @At(value = "INVOKE", target = PUT, ordinal = 1, remap = false))
	private float flint$hurtGreen(float v) {
		return Flint.ready() ? Flint.modules().damageTint.part(1, Flint.modules().hitColor.part(1, v)) : v;
	}

	@ModifyArg(method = SETUP, at = @At(value = "INVOKE", target = PUT, ordinal = 2, remap = false))
	private float flint$hurtBlue(float v) {
		return Flint.ready() ? Flint.modules().damageTint.part(2, Flint.modules().hitColor.part(2, v)) : v;
	}

	@ModifyArg(method = SETUP, at = @At(value = "INVOKE", target = PUT, ordinal = 3, remap = false))
	private float flint$hurtStrength(float v) {
		return Flint.ready() ? Flint.modules().damageTint.part(3, Flint.modules().hitColor.part(3, v)) : v;
	}

	/** Damage Tint: whose hurt tint is set up now (its kind, fade step and colour are worked out once). */
	@Inject(method = SETUP, at = @At("HEAD"))
	private void flint$tintBegin(LivingEntity entity, float tickDelta, boolean combine, CallbackInfoReturnable<Boolean> cir) {
		if (Flint.ready()) {
			Flint.modules().damageTint.begin(entity, tickDelta);
		}
	}

	/** Damage Tint: the hurt tint shows for its own time (Minecraft's hurt timer as the tint sees it). */
	@Redirect(method = SETUP, at = @At(value = "FIELD", target = "Lnet/minecraft/entity/living/LivingEntity;damagedTimer:I"))
	private int flint$tintHurt(LivingEntity entity) {
		return Flint.ready() ? Flint.modules().damageTint.hurtTimer(entity, entity.damagedTimer, false) : entity.damagedTimer;
	}

	@Redirect(method = SETUP, at = @At(value = "FIELD", target = "Lnet/minecraft/entity/living/LivingEntity;deathTicks:I"))
	private int flint$tintDeath(LivingEntity entity) {
		return Flint.ready() ? Flint.modules().damageTint.hurtTimer(entity, entity.deathTicks, true) : entity.deathTicks;
	}

	/** A hat taller than the gap under the name: the name (standing or sneaking) moves up over it (Cosmetics189.nameLift). */
	@ModifyVariable(method = "renderNameTag(Lnet/minecraft/entity/living/LivingEntity;DDD)V", at = @At("HEAD"), argsOnly = true, ordinal = 1)
	private double flint$nameOverHat(double y, LivingEntity entity, double x, double sameY, double z) {
		return entity instanceof net.minecraft.entity.living.player.PlayerEntity player
			? y + com.flintclient.legacy.cosmetics.Cosmetics189.nameLift(player) : y;
	}

	@ModifyReturnValue(method = "shouldRenderNameTag(Lnet/minecraft/entity/living/LivingEntity;)Z", at = @At("RETURN"))
	private boolean flint$ownNametag(boolean shown, LivingEntity entity) {
		return OwnNametag.shown(entity, shown);
	}
}
