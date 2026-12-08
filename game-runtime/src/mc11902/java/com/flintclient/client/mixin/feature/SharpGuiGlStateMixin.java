package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGui119;
import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sharp half-step GUI scales on 1.19.x ({@link SharpGui119}): while the GUI is drawn into the larger target, every blend writes
 * the target's alpha as coverage ({@code ONE, ONE_MINUS_SRC_ALPHA}) whatever alpha factors Minecraft asks for (its colour
 * factors are untouched), so the target can go over the world; the factors asked for are noted and put back after. Viewports
 * and scissor boxes given in window pixels while the target is bound are scaled to it. The state the pass changes to shrink the
 * target (tests, blend, program, framebuffer, scissor box) is noted as GlStateManager sets it, so it is put back without asking
 * GL. Nothing else changes outside the pass.
 */
@Mixin(GlStateManager.class)
abstract class SharpGuiGlStateMixin {
	@Unique
	private static final int[] FLINT$BOX = new int[4];

	@Redirect(method = "_blendFunc", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glBlendFunc(II)V", remap = false))
	private static void flint$sharpBlend(int src, int dst) {
		SharpGui119.blendRgb(src, dst);
		SharpGui119.askedAlpha(src, dst);
		if (SharpGui119.active()) {
			GlStateManager.glBlendFuncSeparate(src, dst, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		} else {
			GL11.glBlendFunc(src, dst);
		}
	}

	@Redirect(method = "_blendFuncSeparate", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/GlStateManager;glBlendFuncSeparate(IIII)V"))
	private static void flint$sharpBlendSeparate(int src, int dst, int srcAlpha, int dstAlpha) {
		SharpGui119.blendRgb(src, dst);
		SharpGui119.askedAlpha(srcAlpha, dstAlpha);
		if (SharpGui119.active()) {
			GlStateManager.glBlendFuncSeparate(src, dst, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		} else {
			GlStateManager.glBlendFuncSeparate(src, dst, srcAlpha, dstAlpha);
		}
	}

	@Inject(method = "_glBindFramebuffer", at = @At("HEAD"))
	private static void flint$sharpBound(int target, int fbo, CallbackInfo callback) {
		SharpGui119.boundFramebuffer(target, fbo);
	}

	@Inject(method = "_enableScissorTest", at = @At("HEAD"))
	private static void flint$sharpScissorOn(CallbackInfo callback) {
		SharpGui119.STATE.scissor = true;
	}

	@Inject(method = "_disableScissorTest", at = @At("HEAD"))
	private static void flint$sharpScissorOff(CallbackInfo callback) {
		SharpGui119.STATE.scissor = false;
	}

	@Inject(method = "_enableDepthTest", at = @At("HEAD"))
	private static void flint$sharpDepthOn(CallbackInfo callback) {
		SharpGui119.STATE.depth = true;
	}

	@Inject(method = "_disableDepthTest", at = @At("HEAD"))
	private static void flint$sharpDepthOff(CallbackInfo callback) {
		SharpGui119.STATE.depth = false;
	}

	@Inject(method = "_enableCull", at = @At("HEAD"))
	private static void flint$sharpCullOn(CallbackInfo callback) {
		SharpGui119.STATE.cull = true;
	}

	@Inject(method = "_disableCull", at = @At("HEAD"))
	private static void flint$sharpCullOff(CallbackInfo callback) {
		SharpGui119.STATE.cull = false;
	}

	@Inject(method = "_enableBlend", at = @At("HEAD"))
	private static void flint$sharpBlendOn(CallbackInfo callback) {
		SharpGui119.STATE.blend = true;
	}

	@Inject(method = "_disableBlend", at = @At("HEAD"))
	private static void flint$sharpBlendOff(CallbackInfo callback) {
		SharpGui119.STATE.blend = false;
	}

	@Inject(method = "_glUseProgram", at = @At("HEAD"))
	private static void flint$sharpProgram(int program, CallbackInfo callback) {
		SharpGui119.STATE.program = program;
	}

	@Redirect(method = "_viewport", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glViewport(IIII)V", remap = false))
	private static void flint$sharpViewport(int x, int y, int w, int h) {
		if (SharpGui119.active()) {
			int[] b = SharpGui119.toTarget(x, y, w, h, FLINT$BOX);
			GL11.glViewport(b[0], b[1], b[2], b[3]);
		} else {
			GL11.glViewport(x, y, w, h);
		}
	}

	@Redirect(method = "_scissorBox", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL20;glScissor(IIII)V", remap = false))
	private static void flint$sharpScissor(int x, int y, int w, int h) {
		SharpGui119.CLIP.set(x, y, w, h);
		if (SharpGui119.active()) {
			int[] b = SharpGui119.toTarget(x, y, w, h, FLINT$BOX);
			GL20.glScissor(b[0], b[1], b[2], b[3]);
		} else {
			GL20.glScissor(x, y, w, h);
		}
	}
}
