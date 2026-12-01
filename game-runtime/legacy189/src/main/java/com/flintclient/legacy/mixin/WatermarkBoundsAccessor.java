package com.flintclient.legacy.mixin;

import net.minecraft.client.gui.screen.game.inventory.InventoryMenuScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A 1.8.9 container screen's place and size, for the Flint watermark to keep clear of it ({@code Watermark189}). */
@Mixin(InventoryMenuScreen.class)
public interface WatermarkBoundsAccessor {
	@Accessor("x")
	int flint$x();

	@Accessor("y")
	int flint$y();

	@Accessor("backgroundWidth")
	int flint$backgroundWidth();

	@Accessor("backgroundHeight")
	int flint$backgroundHeight();
}
