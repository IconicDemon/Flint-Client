package com.flintclient.client.mixin.feature;

import com.flintclient.client.compat.state.HumanoidRenderState;
import com.flintclient.client.compat.state.RenderStates;
import com.flintclient.client.control.platform.Mc263Tools;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Animations' Armor hurt color on Minecraft 1.19.2: while a wearer's armor is drawn, the armor may take the wearer's red flash
 * instead of none. 1.19.2 draws armor in HumanoidArmorLayer.renderModel (later versions in EquipmentLayerRenderer) and has no
 * trims (1.20); its glint is drawn in the same call, and its shader reads no overlay.
 */
@Mixin(HumanoidArmorLayer.class)
abstract class ArmorHurtMixin {
	private static final String RENDER = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V";

	@Inject(method = RENDER, at = @At("HEAD"))
	private void flint$begin(PoseStack pose, MultiBufferSource buffers, int light, LivingEntity entity, float a, float b, float c, float d, float e,
		float f, CallbackInfo callback) {
		if (RenderStates.of(entity) instanceof HumanoidRenderState state) {
			state.hasRedOverlay = entity.hurtTime > 0 || entity.deathTime > 0;
			// The overlay the body is drawn with (Damage Tint's colour and fade when it is on).
			Mc263Tools.beginArmor(net.minecraft.client.renderer.entity.LivingEntityRenderer.getOverlayCoords(entity, 0));
		}
	}

	@Inject(method = RENDER, at = @At("RETURN"))
	private void flint$end(PoseStack pose, MultiBufferSource buffers, int light, LivingEntity entity, float a, float b, float c, float d, float e,
		float f, CallbackInfo callback) {
		Mc263Tools.endArmor();
	}

	@ModifyExpressionValue(method = "renderModel",
		at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/texture/OverlayTexture;NO_OVERLAY:I"))
	private int flint$overlay(int none) {
		return Mc263Tools.armorOverlay(none);
	}

	/** While the wearer flashes: the armor drawn with a render type that reads the overlay (the flash); armor's own reads none. */
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "renderModel", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/RenderType;armorCutoutNoCull(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/renderer/RenderType;"))
	private net.minecraft.client.renderer.RenderType flint$hurtArmor(net.minecraft.resources.ResourceLocation texture,
		com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.minecraft.client.renderer.RenderType> original) {
		return Mc263Tools.armorHurt() ? net.minecraft.client.renderer.RenderType.entityCutoutNoCull(texture) : original.call(texture);
	}
}
