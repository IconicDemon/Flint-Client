package com.flintclient.client.mixin.feature;

import com.flintclient.client.platform.GuiScaleState;
import com.flintclient.client.render.FractionalScissor;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/**
 * Half-step GUI scales (1.5, 2.5, 3.5), the drawing side ({@link WindowGuiScaleMixin} sizes the GUI to the fraction). The window
 * keeps the whole step above the fraction as its GUI scale, and Minecraft's GUI renderer projects the GUI and converts scissor
 * rectangles with that whole number: at 2.5 the whole GUI came out 1.2x too large (hotbar off the bottom, crosshair off centre)
 * and scissors clipped in the wrong place. Here the projection is the GUI's own size (what the mouse maps to) and scissors are
 * converted at the same ratio. At a whole scale (or with the module off) nothing changes. Render thread.
 *
 * <p>1.21.11 and 1.21.10: the projection comes from the window's GUI scale through a cached ortho buffer.
 */
@Mixin(GuiRenderer.class)
abstract class GuiRendererScaleMixin {
	@Unique
	private ScreenRectangle flint$scissor;

	@ModifyArgs(method = "draw", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/CachedOrthoProjectionMatrixBuffer;getBuffer(FF)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
	private void flint$fractionalProjection(Args args) {
		if (GuiScaleState.fractional() > 0) {
			Window window = Minecraft.getInstance().getWindow();
			args.set(0, (float) window.getGuiScaledWidth());
			args.set(1, (float) window.getGuiScaledHeight());
		}
	}

	@ModifyVariable(method = "enableScissor", at = @At("HEAD"), argsOnly = true)
	private ScreenRectangle flint$scissorRect(ScreenRectangle rect) {
		flint$scissor = rect;
		return rect;
	}

	@ModifyArgs(method = "enableScissor", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderPass;enableScissor(IIII)V"))
	private void flint$fractionalScissor(Args args) {
		ScreenRectangle rect = flint$scissor;
		if (GuiScaleState.fractional() > 0 && rect != null) {
			Window window = Minecraft.getInstance().getWindow();
			// Into sharp GUI scaling's larger target (GuiRendererSharpMixin), clips land on its pixels.
			int[] box = FractionalScissor.box(rect.left(), rect.top(), rect.right(), rect.bottom(),
				com.flintclient.client.platform.GuiSharp.clipWidth(window.getWidth()), com.flintclient.client.platform.GuiSharp.clipHeight(window.getHeight()),
				window.getGuiScaledWidth(), window.getGuiScaledHeight());
			args.set(0, box[0]);
			args.set(1, box[1]);
			args.set(2, box[2]);
			args.set(3, box[3]);
		}
	}
}
