package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Features;
import com.flintclient.client.control.platform.Mc263Inventory;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Inventory's open/close animations: once a container screen's dimmed backdrop is drawn, the container itself (and what
 * is drawn over it) moves and scales, and the pointer it's drawn for follows it.
 */
@Mixin(Screen.class)
abstract class ScreenContainerAnimationMixin {
	/**
	 * Menu Blur behind an inventory, chest or shop: Minecraft only darkens the game behind those (its blur is for its other
	 * menus), so Menu Blur blurs it first, once a frame, at its amount ({@code Mc263Features.menuBlurBehindContainer}).
	 */
	@Inject(method = "extractTransparentBackground", at = @At("HEAD"))
	private void flint$blurBehindContainer(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		if (Mc263Features.menuBlurBehindContainer((Screen) (Object) this)) {
			try {
				graphics.blurBeforeThisStratum();
			} catch (IllegalStateException alreadyBlurred) {
				// Minecraft allows one blur a frame, and something blurred this frame already.
			}
		}
	}

	@Inject(method = "extractBackground", at = @At("RETURN"))
	private void flint$containerMoves(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo callback) {
		// Menu Blur's Gradient: over the blurred backdrop, under everything the menu draws (and before a container starts moving).
		Screen screen = (Screen) (Object) this;
		int[] gradient = Mc263Features.menuBlurGradient(screen);
		if (gradient != null) {
			graphics.fillGradient(0, 0, screen.width, screen.height, gradient[0], gradient[1]);
		}
		if ((Object) this instanceof AbstractContainerScreen<?>) {
			Mc263Inventory.animationBegin(graphics, (Screen) (Object) this);
		}
	}

	@WrapOperation(method = "extractRenderStateWithTooltipAndSubtitles", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"))
	private void flint$containerPointer(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick,
		Operation<Void> original) {
		original.call(screen, graphics, (int) Math.floor(Mc263Inventory.pointer(screen, mouseX, false)),
			(int) Math.floor(Mc263Inventory.pointer(screen, mouseY, true)), partialTick);
	}

	@Inject(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("RETURN"))
	private void flint$containerDone(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo callback) {
		Mc263Inventory.animationEnd(graphics);
	}
}
