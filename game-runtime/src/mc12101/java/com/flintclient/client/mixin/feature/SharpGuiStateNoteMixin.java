package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGuiTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sharp half-step GUI scaling on 1.21.1 ({@link SharpGuiTarget}): notes the blend, depth, cull, scissor and colour-mask state
 * every caller asks of the state manager (what GL holds, since it passes each change on), so the filter puts it back after its
 * own draw without asking GL (a query stalls the driver).
 */
@Mixin(GlStateManager.class)
abstract class SharpGuiStateNoteMixin {
	@Inject(method = "_enableBlend", at = @At("HEAD"))
	private static void flint$blendOn(CallbackInfo callback) {
		SharpGuiTarget.blend = true;
	}

	@Inject(method = "_disableBlend", at = @At("HEAD"))
	private static void flint$blendOff(CallbackInfo callback) {
		SharpGuiTarget.blend = false;
	}

	@Inject(method = "_blendFunc", at = @At("HEAD"))
	private static void flint$blendFunc(int src, int dst, CallbackInfo callback) {
		SharpGuiTarget.blendFunc(src, dst, src, dst);
	}

	@Inject(method = "_blendFuncSeparate", at = @At("HEAD"))
	private static void flint$blendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha, CallbackInfo callback) {
		SharpGuiTarget.blendFunc(srcRgb, dstRgb, srcAlpha, dstAlpha);
	}

	@Inject(method = "_blendEquation", at = @At("HEAD"))
	private static void flint$blendEquation(int mode, CallbackInfo callback) {
		SharpGuiTarget.blendEquation = mode;
	}

	@Inject(method = "_enableDepthTest", at = @At("HEAD"))
	private static void flint$depthOn(CallbackInfo callback) {
		SharpGuiTarget.depth = true;
	}

	@Inject(method = "_disableDepthTest", at = @At("HEAD"))
	private static void flint$depthOff(CallbackInfo callback) {
		SharpGuiTarget.depth = false;
	}

	@Inject(method = "_enableCull", at = @At("HEAD"))
	private static void flint$cullOn(CallbackInfo callback) {
		SharpGuiTarget.cull = true;
	}

	@Inject(method = "_disableCull", at = @At("HEAD"))
	private static void flint$cullOff(CallbackInfo callback) {
		SharpGuiTarget.cull = false;
	}

	@Inject(method = "_enableScissorTest", at = @At("HEAD"))
	private static void flint$scissorOn(CallbackInfo callback) {
		SharpGuiTarget.scissor = true;
	}

	@Inject(method = "_disableScissorTest", at = @At("HEAD"))
	private static void flint$scissorOff(CallbackInfo callback) {
		SharpGuiTarget.scissor = false;
	}

	@Inject(method = "_colorMask", at = @At("HEAD"))
	private static void flint$colorMask(boolean red, boolean green, boolean blue, boolean alpha, CallbackInfo callback) {
		SharpGuiTarget.colorMask = (red ? 1 : 0) | (green ? 2 : 0) | (blue ? 4 : 0) | (alpha ? 8 : 0);
	}
}
