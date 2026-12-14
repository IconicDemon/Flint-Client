package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.Mc263Zoom;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.SpyglassItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Zoom and the spyglass (Zoomify) on 26.4 (the shared feature.SpyglassZoomMixin is 26.3's; 26.4's playSound takes only the
 * sound): the spyglass's sound when raised follows the zoom's sound rule (only the sound of raising it; lowering plays
 * through another call).
 */
@Mixin(SpyglassItem.class)
abstract class SpyglassZoomMixin {
	@WrapWithCondition(method = "use", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/player/Player;playSound(Lnet/minecraft/sounds/SoundEvent;)V"))
	private boolean flint$spyglassSound(Player player, SoundEvent sound) {
		return Mc263Zoom.spyglassSound();
	}
}
