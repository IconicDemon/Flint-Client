package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.Mc263Watermark;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.4's version of the shared {@code feature.ScreenWatermarkMixin} (26.4's screen draw takes only the graphics).
 *
 * <p>The Flint watermark at the bottom right of Minecraft's pause menu, containers and joining screens, once the screen is drawn
 * (and the inventory's open animation has put its pose back: a later priority than {@code ScreenContainerAnimationMixin}).
 * Tooltips are drawn after the screen, so they stay over it.
 */
@Mixin(value = Screen.class, priority = 1100)
abstract class ScreenWatermarkMixin {
	@Inject(method = "extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("RETURN"), require = 0)
	private void flint$watermark(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		Mc263Watermark.draw((Screen) (Object) this, graphics);
	}
}
