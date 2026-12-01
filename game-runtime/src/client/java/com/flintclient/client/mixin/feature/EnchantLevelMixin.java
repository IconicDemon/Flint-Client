package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.feature.EnchantLevels;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Glint's numbers for enchantment levels: the level part of an enchantment's name as a number (Sharpness 5) when it is on. */
@Mixin(Enchantment.class)
abstract class EnchantLevelMixin {
	@WrapOperation(method = "getFullname", require = 0, at = @At(value = "INVOKE",
		target = "Lnet/minecraft/network/chat/Component;translatable(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;"))
	private static MutableComponent flint$numericLevel(String key, Operation<MutableComponent> original) {
		String level = EnchantLevels.levelOf(key);
		try {
			if (level != null && EnchantLevels.numeric()) {
				return Component.literal(level);
			}
		} catch (RuntimeException | LinkageError e) {
			// The level's word, as Minecraft writes it.
		}
		return original.call(key);
	}
}
