package com.flintclient.client.mixin.feature;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Animations' damage colour and Damage Tint: the texture whose red rows are the flash things get when hit. 26.4 keeps only its
 * view, and closes the texture under it once it is made, so Flint puts its own texture's view in its place to write the rows
 * ({@code compat.Textures.uploadOverlay}; the pixels are {@code compat.Textures.overlayPixels}). Every draw reads the view
 * from here, so the swap takes effect at once.
 */
@Mixin(OverlayTexture.class)
public interface OverlayTextureAccessor {
	@Accessor("textureView")
	GpuTextureView flint$textureView();

	@Mutable
	@Accessor("textureView")
	void flint$setTextureView(GpuTextureView view);
}
