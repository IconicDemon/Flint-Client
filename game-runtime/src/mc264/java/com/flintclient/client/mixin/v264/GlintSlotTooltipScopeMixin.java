package com.flintclient.client.mixin.v264;

import com.flintclient.client.compat.GlintTooltips;
import net.minecraft.client.gui.components.ItemDisplayWidget;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.4 only (with {@link GlintScreenTooltipMixin}): marks the span in which a slot widget (its updateTooltip), or an item display widget,
 * builds the item tooltip it shows this frame, so Glint styles exactly those (see {@link GlintTooltips}).
 */
@Mixin({SlotWidget.class, ItemDisplayWidget.class})
abstract class GlintSlotTooltipScopeMixin {
	@Inject(method = "extractTooltipForNextRenderPass(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("HEAD"))
	private void flint$glintScopeStart(CallbackInfo callback) {
		GlintTooltips.begin();
	}

	@Inject(method = "extractTooltipForNextRenderPass(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("RETURN"))
	private void flint$glintScopeEnd(CallbackInfo callback) {
		GlintTooltips.end();
	}
}
