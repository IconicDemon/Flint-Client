package com.flintclient.client.compat;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.function.Supplier;

/**
 * A texture of pixels Flint keeps and uploads again when they change: Minecraft's own dynamic texture here. 26.4 dropped that
 * class; its overlay has one of Flint's own with the same constructors and methods, so the shared sources name one type.
 */
public class DynamicTexture extends net.minecraft.client.renderer.texture.DynamicTexture {
	public DynamicTexture(Supplier<String> label, NativeImage pixels) {
		super(label, pixels);
	}

	public DynamicTexture(Supplier<String> label, int width, int height, boolean clear) {
		super(label, width, height, clear);
	}
}
