package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263LookMods;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Glint's speed: the clock Minecraft moves the glint texture by, sped up or slowed down. */
@Mixin(TextureTransform.class)
abstract class GlintSpeedMixin {
	@ModifyVariable(method = "setupGlintTexturing(F)Lorg/joml/Matrix4f;", at = @At("STORE"), ordinal = 0)
	private static long flint$glintSpeed(long time) {
		return Mc263LookMods.glintTime(time);
	}
}
