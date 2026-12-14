package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.Mc263Glint;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * 26.4's version of the shared {@code feature.GlintTooltipMixin}: 26.4's item tooltip makes its lines into tooltip parts
 * ({@code createTooltipComponents}) and hands the style to {@code setTooltipForNextFrameInternal}, where 26.3 passed both to
 * one {@code setTooltipForNextFrame} call.
 *
 * <p>Glint's tooltips: an item's tooltip set up with Glint's style and its enchantment lines' room for their icons.
 */
@Mixin(GuiGraphicsExtractor.class)
abstract class GlintTooltipMixin {
	@ModifyArg(method = "setTooltipForNextFrame(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;II)V", index = 0,
		at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;createTooltipComponents(Ljava/util/List;Ljava/util/Optional;)Ljava/util/List;"))
	private List<Component> flint$glintLines(List<Component> lines, @Local(argsOnly = true) ItemStack stack) {
		return Mc263Glint.lines(stack, lines, stack.get(DataComponents.TOOLTIP_STYLE), stack.getTooltipImage().isPresent());
	}

	@ModifyArg(method = "setTooltipForNextFrame(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;II)V", index = 5,
		at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;setTooltipForNextFrameInternal(Lnet/minecraft/client/gui/Font;Ljava/util/List;IILnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;ZI)V"))
	private Identifier flint$glintStyle(Identifier style, @Local(argsOnly = true) ItemStack stack) {
		return Mc263Glint.style(stack, style);
	}
}
