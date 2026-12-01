package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Watermark;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Flint watermark once a screen is drawn (1.21.1 draws a screen through renderWithTooltip); a later priority than
 * {@code ScreenContainerAnimationMixin}, so the inventory's open animation has put its pose back.
 */
@Mixin(value = Screen.class, priority = 1100)
abstract class ScreenWatermarkMixin {
	@Inject(method = "renderWithTooltip", at = @At("RETURN"), require = 0)
	private void flint$watermark(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo callback) {
		Mc263Watermark.draw((Screen) (Object) this, graphics);
	}
}
