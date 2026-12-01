package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263LookMods;
import net.minecraft.client.renderer.RenderStateShard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Glint's speed on 1.21.10 and older (the glint's texturing is RenderStateShard's): its clock sped up or slowed down. */
@Mixin(RenderStateShard.class)
abstract class GlintSpeedMixin {
	@ModifyVariable(method = "setupGlintTexturing(F)V", at = @At("STORE"), ordinal = 0)
	private static long flint$glintSpeed(long time) {
		return Mc263LookMods.glintTime(time);
	}
}
