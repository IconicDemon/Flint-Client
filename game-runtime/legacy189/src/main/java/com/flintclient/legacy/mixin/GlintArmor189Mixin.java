package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.Glint;
import net.minecraft.client.render.entity.layer.AbstractArmorLayer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Glint on worn armor: off, or the glint's brightness in Glint's colour, at the strength Minecraft draws its own armor glint
 * (0.76 of the colour per pass); Default leaves Minecraft's.
 */
@Mixin(AbstractArmorLayer.class)
abstract class GlintArmor189Mixin {
	/** Minecraft's armor glint passes take its colour at this strength. */
	private static final float STRENGTH = 0.76F;

	@Inject(method = "renderEnchantmentGlint", at = @At("HEAD"), cancellable = true)
	private void flint$off(CallbackInfo ci) {
		if (!Glint.drawn(true)) {
			ci.cancel();
		}
	}

	@ModifyArg(method = "renderEnchantmentGlint", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/entity/LivingEntityRenderer;bindTexture(Lnet/minecraft/resource/Identifier;)V"))
	private Identifier flint$texture(Identifier vanilla) {
		return Glint.texture(true, vanilla);
	}

	@Inject(method = "renderEnchantmentGlint", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/platform/GlStateManager;color4f(FFFF)V", ordinal = 1, shift = At.Shift.AFTER))
	private void flint$color(CallbackInfo ci) {
		int rgb = Glint.color(true);
		if (rgb >= 0) {
			GlStateManager.color4f((rgb >> 16 & 255) / 255F * STRENGTH, (rgb >> 8 & 255) / 255F * STRENGTH, (rgb & 255) / 255F * STRENGTH, 1);
		}
	}
}
