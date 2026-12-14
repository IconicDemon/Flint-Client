package com.flintclient.client.mixin.v264;

import com.flintclient.client.compat.GlintTooltips;
import com.flintclient.client.control.platform.Mc263Glint;
import java.util.List;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import com.llamalad7.mixinextras.sugar.Local;

/**
 * 26.4's version of the shared {@code feature.GlintScreenTooltipMixin}: 26.4's inventory slots are widgets whose tooltip is a
 * {@code Tooltip} made by {@code Tooltip.createForItem}, built each frame the slot shows it (see {@link GlintTooltips} and
 * {@link GlintSlotTooltipScopeMixin}); 26.3's container screen passed the lines and style straight to the graphics.
 *
 * <p>Glint's tooltips in inventories: the hovered slot's item tooltip set up with Glint's style and room for its icons.
 */
@Mixin(Tooltip.class)
abstract class GlintScreenTooltipMixin {
	@ModifyVariable(method = "createForItem(Ljava/util/List;Lnet/minecraft/network/chat/Component;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/client/gui/components/Tooltip;",
		at = @At("HEAD"), argsOnly = true)
	private static List<Component> flint$glintLines(List<Component> lines, @Local(argsOnly = true) ItemStack stack) {
		if (!GlintTooltips.building()) {
			return lines;
		}
		return Mc263Glint.lines(stack, lines, stack.get(DataComponents.TOOLTIP_STYLE), stack.getTooltipImage().isPresent());
	}

	// The item's own style, as createForItem reads it (its only Identifier local).
	@ModifyVariable(method = "createForItem(Ljava/util/List;Lnet/minecraft/network/chat/Component;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/client/gui/components/Tooltip;",
		at = @At("STORE"), ordinal = 0)
	private static Identifier flint$glintStyle(Identifier style, @Local(argsOnly = true) ItemStack stack) {
		return GlintTooltips.building() ? Mc263Glint.style(stack, style) : style;
	}
}
