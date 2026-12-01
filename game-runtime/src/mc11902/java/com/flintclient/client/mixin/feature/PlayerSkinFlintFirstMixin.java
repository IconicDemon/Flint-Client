package com.flintclient.client.mixin.feature;

import com.flintclient.client.compat.PlayerSkin;
import com.flintclient.client.cosmetics.platform.FlintFirst;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Minecraft 1.19.x: the cape texture everything that draws a player asks for ({@code AbstractClientPlayer.getCloakTextureLocation}:
 * the cape layer, the elytra layer), with the Flint Store cape kept on a player Flint shows one on. Essential answers this method
 * itself (a cancellable injection at its head) whenever its outfit for that player names a cape: its own, a Minecraft cape picked
 * in it, or none for its "cape off". The method is wrapped whole ({@code @WrapMethod} goes around every other mod's injections),
 * so for a Flint cape's wearer the cape of the skin Flint chose at the player info ({@code PlayerInfoMixin}) is the answer
 * ({@link FlintFirst#storeCapeSkin}); anyone else gets what the method and the mods answered.
 */
@Mixin(value = AbstractClientPlayer.class, priority = 1100)
abstract class PlayerSkinFlintFirstMixin {
	@Shadow
	protected abstract @Nullable PlayerInfo getPlayerInfo();

	@WrapMethod(method = "getCloakTextureLocation")
	private @Nullable ResourceLocation flint$flintCapeFirst(Operation<ResourceLocation> original) {
		ResourceLocation given = original.call();
		PlayerSkin flint = FlintFirst.storeCapeSkin((AbstractClientPlayer) (Object) this, getPlayerInfo(), null);
		return flint == null || flint.capeTexture() == given ? given : flint.capeTexture();
	}
}
