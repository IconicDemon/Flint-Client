package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.Mc263Features;
import com.flintclient.client.control.platform.Mc263Inventory;
import com.flintclient.client.mixin.feature.GuiMouseAccessor;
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
 * 26.4's version of the shared {@code feature.ScreenContainerAnimationMixin}: 26.4's screen draws take only the graphics and
 * read the pointer from it, so the pointer the container is drawn for is set in the graphics for the span of its draw.
 *
 * <p>Inventory's open/close animations: once a container screen's dimmed backdrop is drawn, the container itself (and what
 * is drawn over it) moves and scales, and the pointer it's drawn for follows it.
 */
@Mixin(Screen.class)
abstract class ScreenContainerAnimationMixin {
	/**
	 * Menu Blur behind an inventory, chest or shop: 26.4 only darkens the game behind those ({@code isInGameUi}: its blur is for
	 * its other menus), so Menu Blur blurs it first, once a frame, at its amount ({@code Mc263Features.menuBlurBehindContainer}).
	 */
	@Inject(method = "extractTransparentBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("HEAD"))
	private void flint$blurBehindContainer(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		if (Mc263Features.menuBlurBehindContainer((Screen) (Object) this)) {
			try {
				graphics.blurBeforeThisStratum();
			} catch (IllegalStateException alreadyBlurred) {
				// Minecraft allows one blur a frame, and something blurred this frame already.
			}
		}
	}

	@Inject(method = "extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("RETURN"))
	private void flint$containerMoves(GuiGraphicsExtractor graphics, CallbackInfo callback) {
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

	@WrapOperation(method = "extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
	private void flint$containerPointer(Screen screen, GuiGraphicsExtractor graphics, Operation<Void> original) {
		GuiMouseAccessor mouse = (GuiMouseAccessor) graphics;
		int x = mouse.flint$mouseX();
		int y = mouse.flint$mouseY();
		int movedX = (int) Math.floor(Mc263Inventory.pointer(screen, x, false));
		int movedY = (int) Math.floor(Mc263Inventory.pointer(screen, y, true));
		if (movedX == x && movedY == y) {
			original.call(screen, graphics);
			return;
		}
		mouse.flint$setMouseX(movedX);
		mouse.flint$setMouseY(movedY);
		try {
			original.call(screen, graphics);
		} finally {
			mouse.flint$setMouseX(x);
			mouse.flint$setMouseY(y);
		}
	}

	@Inject(method = "extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("RETURN"))
	private void flint$containerDone(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		Mc263Inventory.animationEnd(graphics);
	}
}
