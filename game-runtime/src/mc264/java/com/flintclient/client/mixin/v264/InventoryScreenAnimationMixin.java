package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.Mc263Inventory;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Inventory's open/close animations on 26.4 (the shared feature.InventoryScreenAnimationMixin is 26.3's; 26.4 draws the
 * player's picture through EntityPortraitWidget): the picture sits in a fixed screen box that can't move with the container,
 * so it waits until the container is in place.
 */
@Mixin(InventoryScreen.class)
abstract class InventoryScreenAnimationMixin {
	@WrapWithCondition(method = "extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/screens/social/EntityPortraitWidget;extractEntityInInventoryFollowsMouse(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIIIFFLnet/minecraft/world/entity/Entity;)V"))
	private boolean flint$playerWhenInPlace(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, float size, float offset,
		Entity entity) {
		return !Mc263Inventory.moving();
	}
}
