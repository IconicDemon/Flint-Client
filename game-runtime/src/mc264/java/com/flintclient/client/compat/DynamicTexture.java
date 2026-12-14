package com.flintclient.client.compat;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * A texture of pixels Flint keeps and uploads again when they change, as 26.3's dynamic texture was (26.4 dropped it): an
 * RGBA texture the pixels' size, sampled nearest and repeating unless a subclass sets {@link #sampler}, the pixels uploaded
 * when made and at each {@link #upload}. Render thread.
 */
public class DynamicTexture extends AbstractTexture {
	private @Nullable NativeImage pixels;

	public DynamicTexture(Supplier<String> label, NativeImage pixels) {
		this.pixels = pixels;
		create(label, pixels.getWidth(), pixels.getHeight());
		upload();
	}

	public DynamicTexture(Supplier<String> label, int width, int height, boolean clear) {
		this.pixels = new NativeImage(width, height, clear);
		create(label, width, height);
	}

	private void create(Supplier<String> label, int width, int height) {
		var device = RenderSystem.getDevice();
		this.texture = device.createTexture(label, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM,
			width, height, 1, 1);
		this.sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST);
		this.textureView = device.createTextureView(this.texture);
	}

	/** Uploads all of the pixels. */
	public void upload() {
		NativeImage image = pixels;
		if (image != null && texture != null && !texture.isClosed()) {
			image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture);
		}
	}

	public @Nullable NativeImage getPixels() {
		return pixels;
	}

	/** Replaces the pixels kept (the old ones are closed); not uploaded until {@link #upload}. */
	public void setPixels(NativeImage pixels) {
		if (this.pixels != null) {
			this.pixels.close();
		}
		this.pixels = pixels;
	}

	@Override
	public void close() {
		if (pixels != null) {
			pixels.close();
			pixels = null;
		}
		super.close();
	}
}
