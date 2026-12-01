package com.flintclient.client.mixin.fx;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Minecraft's GUI clip, never empty. On the frame a window shrinks a lot (4K to 854x480), a clip recorded in the old layout can lie
 * past the new window's edge; GuiRenderer then clamps it to 0 pixels wide or tall and the render pass refuses it ("Scissor size must
 * be >0"), crashing the game. An empty clip shows nothing, so a 1x1 clip in the corner draws the same (at most one pixel, for that one
 * frame); the next frame is laid out at the new size. Optional: another mod taking the call keeps Minecraft's behaviour.
 */
@Mixin(GuiRenderer.class)
abstract class ScissorGuardMixin {
	@WrapOperation(method = "enableScissor", require = 0, at = @At(value = "INVOKE",
		target = "Lcom/mojang/renderpearl/api/commands/RenderPass;enableScissor(IIII)V"))
	private void flint$neverEmpty(RenderPass pass, int x, int y, int width, int height, Operation<Void> original) {
		if (width <= 0 || height <= 0) {
			original.call(pass, 0, 0, 1, 1);
		} else {
			original.call(pass, x, y, width, height);
		}
	}
}
