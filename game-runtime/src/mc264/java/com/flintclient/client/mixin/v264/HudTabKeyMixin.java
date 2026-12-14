package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.Mc263Overlay;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 26.4's home of the shared {@code feature.HudFeatureMixin#flint$tabKey}: 26.4 moved the tab key check (and whether the list
 * shows) from {@code Hud.extractTabList} into {@code PlayerTabOverlay.extractRenderState}, the same check.
 *
 * <p>Tab Editor's Toggle tablist: a tap shows the list until the next tap.
 */
@Mixin(PlayerTabOverlay.class)
abstract class HudTabKeyMixin {
	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z"))
	private boolean flint$tabKey(boolean held) {
		return Mc263Overlay.tabShown(held);
	}
}
