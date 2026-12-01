package com.flintclient.client.mixin.feature;

import com.flintclient.client.cosmetics.platform.FlintFirst;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * A player's skin as everything that draws them asks for it ({@code AbstractClientPlayer.getSkin}: the renderer, the cape and
 * elytra layers, Wavy Capes, the inventory doll), with the Flint Store cape kept on a player Flint shows one on. Mods that change
 * the cape here, after the player info answered (Essential: its own cape, a Minecraft cape picked in it, or none for its "cape
 * off"), are wrapped whole ({@code @WrapMethod} goes around every other mod's injections into the method), so for a Flint cape's
 * wearer the skin Flint chose at the player info ({@code PlayerInfoMixin}) is the answer ({@link FlintFirst#storeCapeSkin}).
 * Anyone else gets exactly what the method and the mods answered.
 */
@Mixin(value = AbstractClientPlayer.class, priority = 1100)
abstract class PlayerSkinFlintFirstMixin {
	@Shadow
	protected abstract @Nullable PlayerInfo getPlayerInfo();

	@WrapMethod(method = "getSkin")
	private PlayerSkin flint$flintCapeFirst(Operation<PlayerSkin> original) {
		PlayerSkin given = original.call();
		PlayerSkin flint = FlintFirst.storeCapeSkin((AbstractClientPlayer) (Object) this, getPlayerInfo(), given);
		return flint == null ? given : flint;
	}
}
