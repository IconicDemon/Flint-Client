package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Visuals;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Overlay on Minecraft 1.21.1: the first-person fire's height and opacity (or hidden), and the underwater tint hidden. 1.21.1 draws both
 * straight away from static methods taking the game and the view's pose (the totem is GameRenderer's, TotemPopMixin).
 */
@Mixin(ScreenEffectRenderer.class)
abstract class ScreenEffectRendererMixin {
	@org.spongepowered.asm.mixin.Unique
	private static boolean flint$fireMoved;

	/** Overlay's Fire height and Hide with Fire Resistance / 0% opacity: the flames moved, or left out. */
	@Inject(method = "renderFire", at = @At("HEAD"), cancellable = true)
	private static void flint$fireStart(Minecraft minecraft, PoseStack poseStack, CallbackInfo callback) {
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
	private static void flint$fireEnd(Minecraft minecraft, PoseStack poseStack, CallbackInfo callback) {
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

	@Inject(method = "renderWater", at = @At("HEAD"), cancellable = true)
	private static void flint$water(Minecraft minecraft, PoseStack poseStack, CallbackInfo callback) {
		if (Mc263Visuals.hideUnderwater()) {
			callback.cancel();
		}
	}
}
