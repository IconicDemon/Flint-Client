package com.flintclient.client.mixin.feature;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Animations' damage colour: the texture whose red rows are the flash things get when hit. 26.4 keeps only its view (the
 * pixels Flint writes are {@code compat.Textures.overlayPixels}).
 */
@Mixin(OverlayTexture.class)
public interface OverlayTextureAccessor {
	@Accessor("textureView")
	GpuTextureView flint$textureView();
}
