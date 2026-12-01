package com.flintclient.client.mixin.pov;

import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** POV: the first-person hand shows the watched player's held items, raised (Minecraft fills these from its own player each tick). */
@Mixin(ItemInHandRenderer.class)
public interface PovHandStateAccessor {
	@Accessor("mainHandItem")
	void flint$setMainHandItem(ItemStack stack);

	@Accessor("offHandItem")
	void flint$setOffHandItem(ItemStack stack);

	@Accessor("mainHandHeight")
	void flint$setMainHandHeight(float height);

	@Accessor("oMainHandHeight")
	void flint$setOMainHandHeight(float height);

	@Accessor("offHandHeight")
	void flint$setOffHandHeight(float height);

	@Accessor("oOffHandHeight")
	void flint$setOOffHandHeight(float height);
}
