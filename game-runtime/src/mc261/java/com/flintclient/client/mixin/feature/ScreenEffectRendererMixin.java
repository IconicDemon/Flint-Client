package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Visuals;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Overlay: the first-person fire's height and opacity (or hidden), and the underwater tint hidden. */
@Mixin(ScreenEffectRenderer.class)
abstract class ScreenEffectRendererMixin {
	@org.spongepowered.asm.mixin.Unique
	private static boolean flint$fireMoved;

	/** Overlay's Fire height and Hide with Fire Resistance / 0% opacity: the flames moved, or left out. */
	@Inject(method = "renderFire", at = @At("HEAD"), cancellable = true)
	private static void flint$fireStart(PoseStack poseStack, MultiBufferSource buffers, TextureAtlasSprite sprite, CallbackInfo callback) {
		flint$fireMoved = false;
		if (Mc263Visuals.fireHidden()) {
			callback.cancel();
			return;
		}
		float height = Mc263Visuals.fireHeight();
		if (height != 0) {
			flint$fireMoved = true;
			poseStack.pushPose();
			poseStack.translate(0.0F, height, 0.0F);
		}
	}

	@Inject(method = "renderFire", at = @At("RETURN"))
	private static void flint$fireEnd(PoseStack poseStack, MultiBufferSource buffers, TextureAtlasSprite sprite, CallbackInfo callback) {
		if (flint$fireMoved) {
			flint$fireMoved = false;
			poseStack.popPose();
		}
	}

	/** Overlay's Fire opacity: each corner's alpha scaled. */
	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "renderFire", at = @At(value = "INVOKE",
		target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;setColor(FFFF)Lcom/mojang/blaze3d/vertex/VertexConsumer;"), index = 3)
	private static float flint$fireOpacity(float alpha) {
		return Mc263Visuals.fireAlpha(alpha);
	}

	@org.spongepowered.asm.mixin.Unique
	private static boolean flint$popMoved;

	/** Totem: the big totem on screen at its own place (its size: flint$popScale). */
	@Inject(method = "renderItemActivationAnimation", at = @At("HEAD"))
	private void flint$popStart(PoseStack poseStack, float partialTick, SubmitNodeCollector collector, CallbackInfo callback) {
		flint$popMoved = com.flintclient.client.control.platform.Mc263MoreMods.popOffset(poseStack);
	}

	@Inject(method = "renderItemActivationAnimation", at = @At("RETURN"))
	private void flint$popEnd(PoseStack poseStack, float partialTick, SubmitNodeCollector collector, CallbackInfo callback) {
		if (flint$popMoved) {
			flint$popMoved = false;
			com.flintclient.client.control.platform.Mc263MoreMods.popEnd(poseStack);
		}
	}

	@Inject(method = "renderWater", at = @At("HEAD"), cancellable = true)
	private static void flint$water(net.minecraft.client.Minecraft minecraft, PoseStack poseStack, MultiBufferSource buffers, CallbackInfo callback) {
		if (Mc263Visuals.hideUnderwater()) {
			callback.cancel();
		}
	}

	/** Totem: the big totem's size, at Minecraft's own scale of it (so it shrinks in place rather than coming nearer). */
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "renderItemActivationAnimation", at = @At(value = "INVOKE",
		target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V"))
	private void flint$popScale(PoseStack pose, float x, float y, float z, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		float scale = com.flintclient.client.control.platform.Mc263MoreMods.popScale();
		original.call(pose, x * scale, y * scale, z * scale);
	}
}
