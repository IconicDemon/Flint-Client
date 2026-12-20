package com.flintclient.client.compat;

import com.flintclient.client.mixin.feature.OverlayTextureAccessor;
import com.flintclient.client.mixin.feature.TextureManagerAccessor;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureProvider2d;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import org.jspecify.annotations.Nullable;

/**
 * Flint's textures and the texture manager, the same calls in every 26.x overlay. 26.4 replaced Minecraft's texture classes
 * with providers and handles: a texture Flint made is registered through an external provider that hands out Flint's own handle
 * and closes it when the id is released or replaced (26.3's manager closed the texture it held the same way); a cape's levels
 * are {@code McCompat}'s {@link TextureResources}, kept in a {@link Mip}. Render thread.
 */
public final class Textures {
	/** Downloaded skins' pixels, copied as the downloader uploads them (26.4 keeps none on the CPU): 3D Skins reads their alpha. */
	private static final Map<Identifier, NativeImage> SKINS = new ConcurrentHashMap<>();

	private Textures() {
	}

	/** Registers {@code texture} as {@code id} (one registered under the same id is closed and replaced). */
	public static void register(Identifier id, AbstractTexture texture) {
		Minecraft.getInstance().getTextureManager().registerProvider(id, new Owned(texture));
	}

	/**
	 * Registers {@code texture} as {@code id}: made from its contents the first time it is drawn, from the resource again at each
	 * resource reload (sampled as its {@code .mcmeta} says, as Minecraft's own textures are).
	 */
	public static void register(Identifier id, SimpleTexture texture) {
		Minecraft.getInstance().getTextureManager().registerProvider(id, new Preloaded(texture.contents));
		texture.contents = null;
	}

	/** See {@link McCompat#mipTexture(String, int, int, int, boolean)}. */
	public static AbstractTexture mipTexture(String label, int width, int height, int levels, boolean smooth) {
		return new Mip(McCompat.mipTexture(label, width, height, levels, smooth));
	}

	/** See {@link McCompat#writeMip}. */
	public static void writeMip(AbstractTexture texture, NativeImage image, int level, int x, int y) {
		McCompat.writeMip(((Mip) texture).resources, image, level, x, y);
	}

	/** See {@link McCompat#canCopyMips}. */
	public static boolean canCopyMips(AbstractTexture into) {
		return into instanceof Mip mip && McCompat.canCopyMips(mip.resources);
	}

	/** See {@link McCompat#copyMip}. */
	public static void copyMip(AbstractTexture from, AbstractTexture into, int level, int width, int height) {
		McCompat.copyMip(((Mip) from).resources, ((Mip) into).resources, level, width, height);
	}

	/** Uploads all of {@code image} to ({@code x}, {@code y}) of {@code texture}: one write of that rectangle only. */
	public static void writeImage(DynamicTexture texture, NativeImage image, int x, int y) {
		image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture.getTexture(), 0, 0, x, y);
	}

	/**
	 * The pixels of the texture registered as {@code id}, without loading anything: null when nothing is registered there yet;
	 * empty when it keeps no pixels of its own (a texture loaded from a resource pack: read its file).
	 */
	public static @Nullable Optional<NativeImage> keptPixels(Identifier id) {
		NativeImage skin = SKINS.get(id);
		if (skin != null) {
			return Optional.of(skin);
		}
		if (!((TextureManagerAccessor) Minecraft.getInstance().getTextureManager()).flint$byPath().containsKey(id)) {
			return null;
		}
		TextureHandle handle = Minecraft.getInstance().getTextureManager().getTexture(id);
		return handle instanceof DynamicTexture dynamic ? Optional.ofNullable(dynamic.getPixels()) : Optional.empty();
	}

	/** Keeps a copy of a downloaded skin's pixels as they are uploaded ({@code mixin/feature/SkinPixelsMixin}). */
	public static void keepSkin(Identifier id, NativeImage image) {
		NativeImage copy = new NativeImage(image.format(), image.getWidth(), image.getHeight(), false);
		copy.copyFrom(image);
		NativeImage old = SKINS.put(id, copy);
		if (old != null) {
			old.close();
		}
	}

	private static @Nullable NativeImage overlay;

	/**
	 * The overlay texture's pixels (16×16; the red rows are the flash things get when hit), to change and then
	 * {@link #uploadOverlay}. 26.4 keeps none on the CPU: they are made here as Minecraft made the texture (red at 70% in the
	 * top 8 rows, white fading across the bottom 8).
	 */
	public static NativeImage overlayPixels() {
		NativeImage image = overlay;
		if (image == null) {
			image = new NativeImage(16, 16, false);
			for (int y = 0; y < 16; y++) {
				for (int x = 0; x < 16; x++) {
					if (y < 8) {
						image.setPixel(x, y, 0xB2FF0000);
					} else {
						image.setPixel(x, y, net.minecraft.util.ARGB.white((int) ((1.0F - x / 15.0F * 0.75F) * 255.0F)));
					}
				}
			}
			overlay = image;
		}
		return image;
	}

	/** Flint's overlay texture and its view, once {@link #uploadOverlay} has put them in place of Minecraft's. */
	private static @Nullable GpuTexture overlayTexture;
	private static @Nullable GpuTextureView overlayView;

	/**
	 * Uploads {@link #overlayPixels} after a change. 26.4 closes its overlay texture as soon as it has made the view (the view
	 * keeps it alive for drawing, but it can't be written again), so the first upload makes Flint's own 16×16 texture, which
	 * stays open, and puts its view in place of Minecraft's; every draw reads the view from the overlay texture, so the
	 * swap shows at once. Minecraft's view is left open: it is 1 KB, made once a session, and a frame in flight may still read it.
	 */
	public static void uploadOverlay() {
		NativeImage image = overlay;
		if (image == null) {
			return;
		}
		GpuDevice device = RenderSystem.getDevice();
		OverlayTextureAccessor owner = (OverlayTextureAccessor) Minecraft.getInstance().gameRenderer.overlayTexture();
		GpuTexture texture = overlayTexture;
		if (texture == null || texture.isClosed() || owner.flint$textureView() != overlayView) {
			texture = device.createTexture(() -> "Flint overlay", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
				GpuFormat.RGBA8_UNORM, 16, 16, 1, 1);
			GpuTextureView view = device.createTextureView(texture);
			image.writeToGpuTexture(device.createCommandEncoder(), texture);
			owner.flint$setTextureView(view);
			overlayTexture = texture;
			overlayView = view;
			return;
		}
		image.writeToGpuTexture(device.createCommandEncoder(), texture);
	}

	/** A cape's mipmapped texture ({@code McCompat.mipTexture}). */
	private static final class Mip extends AbstractTexture {
		final TextureResources resources;

		Mip(TextureResources resources) {
			this.resources = resources;
			this.texture = resources.texture();
			this.textureView = resources.textureView();
			this.sampler = resources.sampler();
		}
	}

	/** Hands out Flint's texture for its id and closes it when the id is released or replaced (26.3's manager did the same). */
	private static final class Owned extends ExternalTextureProvider {
		/** Set while the manager reloads resources: it releases and makes the texture again, and must get the same one back. */
		private volatile boolean reloading;

		Owned(AbstractTexture texture) {
			super(texture, (id, dir) -> {
			});
		}

		@Override
		public ExternalTexture prepareState(ResourceManager resources, Identifier id) throws java.io.IOException {
			reloading = true;
			return super.prepareState(resources, id);
		}

		@Override
		public TextureHandle createTexture(ExternalTexture state, Identifier id) {
			reloading = false;
			return super.createTexture(state, id);
		}

		@Override
		public void releaseTexture(TextureHandle handle) {
			if (!reloading && handle instanceof AbstractTexture texture) {
				texture.close();
			}
		}
	}

	/** A texture from a resource whose first contents were decoded ahead; later ones (reloads) are read as Minecraft reads them. */
	private static final class Preloaded extends TextureProvider2d {
		private @Nullable TextureContents first;

		Preloaded(@Nullable TextureContents first) {
			this.first = first;
		}

		@Override
		public TextureContents prepareState(ResourceManager resources, Identifier id) throws java.io.IOException {
			TextureContents made = first;
			if (made != null) {
				first = null;
				return made;
			}
			return super.prepareState(resources, id);
		}
	}
}
