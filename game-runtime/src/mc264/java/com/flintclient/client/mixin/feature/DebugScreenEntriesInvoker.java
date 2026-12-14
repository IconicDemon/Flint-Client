package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Food;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Saturation: adds its debug screen entry (food_stats) to Minecraft's. 26.4 keeps the entries in a client registry that is
 * filled once at start-up and then frozen, so the entry goes in with Minecraft's own, at the end of that bootstrap (26.3 and
 * before register it the first time the module syncs, through an invoker of the same name).
 */
@Mixin(DebugScreenEntries.class)
abstract class DebugScreenEntriesInvoker {
	@Inject(method = "bootstrap", at = @At("TAIL"))
	private static void flint$register(WritableRegistry<DebugScreenEntry> registry, CallbackInfo callback) {
		Registry.register(registry, ResourceKey.create(registry.key(), Mc263Food.Debug.ID), new Mc263Food.Debug());
	}
}
