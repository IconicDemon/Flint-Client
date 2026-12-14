package com.flintclient.client.mixin.v264;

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
 * 26.4's version of the shared {@code feature.GuiRendererScaleMixin}: 26.4 renamed the scissor step {@code tryEnableScissor}
 * (it now skips an empty rectangle, measured at the whole scale, which is never empty when the fraction's isn't).
 *
 * <p>Half-step GUI scales (1.5, 2.5, 3.5), the drawing side ({@code WindowGuiScaleMixin} sizes the GUI to the fraction). The
 * window keeps the whole step above the fraction as its GUI scale, and Minecraft's GUI renderer projects the GUI and converts
 * scissor rectangles with that whole number: at 2.5 the whole GUI came out 1.2x too large (hotbar off the bottom, crosshair off
 * centre) and scissors clipped in the wrong place. Here the projection is the GUI's own size (what the mouse maps to) and
 * scissors are converted at the same ratio. At a whole scale (or with the module off) nothing changes. Render thread.
 */
@Mixin(GuiRenderer.class)
abstract class GuiRendererScaleMixin {
	@Unique
	private ScreenRectangle flint$scissor;

	@ModifyArgs(method = "draw", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Projection;setupOrtho(FFFFZ)V"))
	private void flint$fractionalProjection(Args args) {
		if (GuiScaleState.fractional() > 0) {
			Window window = Minecraft.getInstance().getWindow();
			args.set(2, (float) window.getGuiScaledWidth());
			args.set(3, (float) window.getGuiScaledHeight());
		}
	}

	@ModifyVariable(method = "tryEnableScissor", at = @At("HEAD"), argsOnly = true)
	private ScreenRectangle flint$scissorRect(ScreenRectangle rect) {
		flint$scissor = rect;
		return rect;
	}

	@ModifyArgs(method = "tryEnableScissor", at = @At(value = "INVOKE", target = "enableScissor(IIII)V"))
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
