package com.flintclient.client.mixin.pov;

import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** POV on 26.3: the hand player's first-person items and hand heights, set each frame at the replay's moment (PovHand). */
@Mixin(FirstPersonHandsAndItems.class)
public interface PovHandsAccessor {
	@Accessor("mainHandItem")
	void flint$setMainHandItem(ItemStack stack);

	@Accessor("offHandItem")
	void flint$setOffHandItem(ItemStack stack);

	@Accessor("mainHandHeight")
	void flint$setMainHandHeight(float v);

	@Accessor("oMainHandHeight")
	void flint$setOMainHandHeight(float v);

	@Accessor("offHandHeight")
	void flint$setOffHandHeight(float v);

	@Accessor("oOffHandHeight")
	void flint$setOOffHandHeight(float v);
}
