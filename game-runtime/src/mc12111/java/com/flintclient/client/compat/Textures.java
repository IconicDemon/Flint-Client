package com.flintclient.client.compat;

import com.flintclient.client.mixin.feature.OverlayTextureAccessor;
import com.flintclient.client.mixin.feature.TextureManagerAccessor;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * Flint's textures and the texture manager, the calls the 26.x overlays make the same on every line (26.4 replaced Minecraft's texture classes
 * with texture providers and handles): registering a texture Flint made, a cape's mip levels, rewriting a rectangle, the
 * pixels of a texture Minecraft keeps, and the overlay texture's rows (damage colour). Render thread.
 */
public final class Textures {
	private Textures() {
	}

	/** Registers {@code texture} as {@code id} (one registered under the same id is closed and replaced). */
	public static void register(Identifier id, net.minecraft.client.renderer.texture.AbstractTexture texture) {
		Minecraft.getInstance().getTextureManager().register(id, texture);
	}

	/** See {@link McCompat#mipTexture(String, int, int, int, boolean)}. */
	public static net.minecraft.client.renderer.texture.AbstractTexture mipTexture(String label, int width, int height, int levels, boolean smooth) {
		return McCompat.mipTexture(label, width, height, levels, smooth);
	}

	/** See {@link McCompat#writeMip}. */
	public static void writeMip(net.minecraft.client.renderer.texture.AbstractTexture texture, NativeImage image, int level, int x, int y) {
		McCompat.writeMip(texture, image, level, x, y);
	}

	/** See {@link McCompat#canCopyMips}. */
	public static boolean canCopyMips(net.minecraft.client.renderer.texture.AbstractTexture into) {
		return McCompat.canCopyMips(into);
	}

	/** See {@link McCompat#copyMip}. */
	public static void copyMip(net.minecraft.client.renderer.texture.AbstractTexture from, net.minecraft.client.renderer.texture.AbstractTexture into, int level, int width, int height) {
		McCompat.copyMip(from, into, level, width, height);
	}

	/** See {@link McCompat#writeImage}. */
	public static void writeImage(net.minecraft.client.renderer.texture.DynamicTexture texture, NativeImage image, int x, int y) {
		McCompat.writeImage(texture, image, x, y);
	}

	/**
	 * The pixels of the texture registered as {@code id}, without loading anything: null when nothing is registered there yet;
	 * empty when it keeps no pixels of its own (a texture loaded from a resource pack: read its file).
	 */
	public static @Nullable Optional<NativeImage> keptPixels(Identifier id) {
		var loaded = ((TextureManagerAccessor) Minecraft.getInstance().getTextureManager()).flint$byPath().get(id);
		if (loaded == null) {
			return null;
		}
		return loaded instanceof net.minecraft.client.renderer.texture.DynamicTexture dynamic ? Optional.ofNullable(dynamic.getPixels())
			: Optional.empty();
	}

	/**
	 * The overlay texture's pixels (16×16; the red rows are the flash things get when hit), to change and then
	 * {@link #uploadOverlay}; null if it keeps none.
	 */
	public static @Nullable NativeImage overlayPixels() {
		return ((OverlayTextureAccessor) Minecraft.getInstance().gameRenderer.overlayTexture()).flint$texture().getPixels();
	}

	/** Uploads {@link #overlayPixels} after a change. */
	public static void uploadOverlay() {
		((OverlayTextureAccessor) Minecraft.getInstance().gameRenderer.overlayTexture()).flint$texture().upload();
	}
}
