package com.flintclient.client.mixin.feature;

import com.flintclient.client.platform.FontGamma;
import com.mojang.blaze3d.platform.NativeImage;
import org.lwjgl.stb.STBTTFontinfo;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Raises the coverage of glyphs from faces drawn in dark ink as stb_truetype renders them into the glyph's image
 * ({@link FontGamma}). 1.19.x (26.x and 1.21.x use FreeType: the shared mixin of this name).
 */
@Mixin(NativeImage.class)
abstract class FontGammaMixin {
	@Shadow
	private long pixels;

	@Shadow
	public abstract NativeImage.Format format();

	@Shadow
	public abstract int getWidth();

	@Shadow
	public abstract int getHeight();

	@Inject(method = "copyFromFont", at = @At("RETURN"))
	private void flint$darkInk(STBTTFontinfo info, int glyph, int width, int height, float scaleX, float scaleY, float shiftX, float shiftY,
		int x, int y, CallbackInfo callback) {
		if (FontGamma.darkFace(info.address()) && format().components() == 1 && pixels != 0L) {
			// The glyph's own image (one per glyph): every pixel is the glyph's.
			long count = (long) getWidth() * getHeight();
			for (long i = 0; i < count; i++) {
				MemoryUtil.memPutByte(pixels + i, FontGamma.LUT[MemoryUtil.memGetByte(pixels + i) & 255]);
			}
		}
	}
}
