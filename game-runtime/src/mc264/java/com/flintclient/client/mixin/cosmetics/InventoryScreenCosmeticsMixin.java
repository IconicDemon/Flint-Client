package com.flintclient.client.mixin.cosmetics;

import com.flintclient.client.cosmetics.platform.Mc263Cosmetics;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.social.EntityPortraitWidget;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * While a player is extracted for a doll in a screen, what is on their head shows (even in first person). Minecraft 26.4 moved
 * the inventory doll from InventoryScreen to EntityPortraitWidget (the pointer now comes from the extractor); this overload
 * extracts the entity's render state and draws it, as InventoryScreen's did on 26.3.
 */
@Mixin(EntityPortraitWidget.class)
abstract class InventoryScreenCosmeticsMixin {
	@WrapMethod(method = "extractEntityInInventoryFollowsMouse(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIIIFFLnet/minecraft/world/entity/Entity;)V")
	private static void flint$doll(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, float size, float offset, Entity entity,
		Operation<Void> original) {
		Mc263Cosmetics.dollBegin();
		try {
			original.call(graphics, x0, y0, x1, y1, size, offset, entity);
		} finally {
			Mc263Cosmetics.dollEnd();
		}
	}
}
