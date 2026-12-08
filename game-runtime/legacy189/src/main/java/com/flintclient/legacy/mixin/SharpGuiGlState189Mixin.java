package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.SharpGui189;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Sharp half-step GUI scales ({@link SharpGui189}): while the GUI is drawn into the larger target, every blend writes the
 * target's alpha as coverage ({@code ONE, ONE_MINUS_SRC_ALPHA}) whatever Minecraft asks for its alpha (its colour factors are
 * untouched), so the target can go over the world; the factors asked for are noted and put back after. A viewport set in window
 * pixels while the target is bound is scaled to it. The blend factors and clear colour sent to GL are noted, so the pass puts
 * them back without asking GL.
 */
@Mixin(GlStateManager.class)
abstract class SharpGuiGlState189Mixin {
	@Redirect(method = "blendFunc(II)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glBlendFunc(II)V", remap = false))
	private static void flint$sharpBlend(int src, int dst) {
		SharpGui189.blendRgb(src, dst);
		SharpGui189.askedAlpha(src, dst);
		if (SharpGui189.blendsCoverage()) {
			GLX.blendFuncSeparate(src, dst, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		} else {
			GL11.glBlendFunc(src, dst);
		}
	}

	@Redirect(method = "blendFuncSeparate(IIII)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GLX;blendFuncSeparate(IIII)V"))
	private static void flint$sharpBlendSeparate(int src, int dst, int srcAlpha, int dstAlpha) {
		SharpGui189.blendRgb(src, dst);
		SharpGui189.askedAlpha(srcAlpha, dstAlpha);
		if (SharpGui189.blendsCoverage()) {
			GLX.blendFuncSeparate(src, dst, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		} else {
			GLX.blendFuncSeparate(src, dst, srcAlpha, dstAlpha);
		}
	}

	@Redirect(method = "clearColor(FFFF)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glClearColor(FFFF)V", remap = false))
	private static void flint$sharpClearColor(float r, float g, float b, float a) {
		SharpGui189.clearColor(r, g, b, a);
		GL11.glClearColor(r, g, b, a);
	}

	@Redirect(method = "viewport(IIII)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glViewport(IIII)V", remap = false))
	private static void flint$sharpViewport(int x, int y, int w, int h) {
		if (SharpGui189.active()) {
			SharpGui189.viewport(x, y, w, h);
		} else {
			GL11.glViewport(x, y, w, h);
		}
	}
}
