package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.Mc263Nametags;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.social.EntityPortraitWidget;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Nametags on 26.4 (the shared feature.InventoryDollMixin is 26.3's, whose InventoryScreen method 26.4 moved to
 * EntityPortraitWidget): your picture in the inventory (the survival and creative inventories and the mount screens) is not
 * you in the world, so it never gets the nametag Nametags shows over you in third person (Mc263Nametags.own). This overload
 * builds the picture's render state from the entity, which is where the nametag is decided. The HUD's picture is Flint's own
 * (ClientCompat.entityFollowsMouse) and hides it there.
 */
@Mixin(EntityPortraitWidget.class)
abstract class InventoryDollMixin {
	@WrapMethod(method = "extractEntityInInventoryFollowsMouse(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIIIFFLnet/minecraft/world/entity/Entity;)V")
	private static void flint$picture(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, float size, float offsetY, Entity entity,
		Operation<Void> original) {
		Mc263Nametags.picture(true);
		try {
			original.call(graphics, x0, y0, x1, y1, size, offsetY, entity);
		} finally {
			Mc263Nametags.picture(false);
		}
	}
}
