package com.flintclient.legacy.mixin;

import net.minecraft.client.gui.screen.game.inventory.ChestScreen;
import net.minecraft.inventory.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The chest a chest screen shows (the Ender Chest HUD module reads the ender chest's slots while it is open). */
@Mixin(ChestScreen.class)
public interface ChestScreenAccessor {
	@Accessor("inventory")
	Inventory flint$inventory();
}
