package com.flintclient.legacy.mixin.pov;

import net.minecraft.client.render.ItemInHandRenderer;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** POV on 1.8.9: the first-person hand's item and its raise, set to the recorded player's for a POV frame. */
@Mixin(ItemInHandRenderer.class)
public interface PovItemInHandAccess {
	@Accessor("itemInHand")
	ItemStack flint$povItem();

	@Accessor("itemInHand")
	void flint$povSetItem(ItemStack item);

	@Accessor("handHeight")
	float flint$povHeight();

	@Accessor("handHeight")
	void flint$povSetHeight(float v);

	@Accessor("lastHandHeight")
	float flint$povLastHeight();

	@Accessor("lastHandHeight")
	void flint$povSetLastHeight(float v);
}
