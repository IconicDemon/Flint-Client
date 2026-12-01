package com.flintclient.client.thirdparty.mixin;

import com.flintclient.client.cosmetics.platform.FlintFirst;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.Map;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Essential, when installed: Flint's items come first. Once a tick per player, Essential's {@code PlayerWearableManager}
 * ({@code updateCosmetics(AbstractClientPlayer)}, in every Essential 1.5.x build for Fabric) reads the player's slot-to-item map
 * into a local and works out from it what it shows: its cape (in the skin), the cape's glowing layer and its 3D models. That map
 * comes here first and loses the slots where Flint shows an item on that player ({@link FlintFirst#essentialCosmetics}), so
 * Essential draws nothing of its own there; everything else, and every player without a Flint item, is as Essential has it.
 * Nothing here links against Essential (the map's keys are read by their text); a later Essential without this method or local
 * skips it, and the Flint cape still wins in the skin itself ({@code mixin/feature/PlayerSkinFlintFirstMixin}).
 */
@Pseudo
@Mixin(targets = "gg.essential.cosmetics.PlayerWearableManager", remap = false)
abstract class EssentialCosmeticsMixin {
	@ModifyVariable(method = "updateCosmetics", at = @At("STORE"), ordinal = 0, require = 0, remap = false)
	private Map<Object, Object> flint$flintSlotsFirst(Map<Object, Object> cosmetics, @Local(argsOnly = true) AbstractClientPlayer player) {
		return FlintFirst.essentialCosmetics(player, cosmetics);
	}
}
