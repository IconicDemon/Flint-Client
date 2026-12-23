package com.flintclient.client.mixin.feature;

import com.flintclient.client.platform.FontGamma;
import com.mojang.blaze3d.platform.NativeImage;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Face;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Raises the coverage of glyphs from faces drawn in dark ink as FreeType's bitmap is copied into the glyph's image
 * ({@link FontGamma}). 26.x and 1.21.x; 1.19.x has its own (stb_truetype there).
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
	private void flint$darkInk(FT_Face face, int index, CallbackInfoReturnable<Boolean> callback) {
		if (callback.getReturnValueZ() && FontGamma.darkFace(face.address()) && format().components() == 1 && pixels != 0L) {
			long count = (long) getWidth() * getHeight();
			for (long i = 0; i < count; i++) {
				MemoryUtil.memPutByte(pixels + i, FontGamma.LUT[MemoryUtil.memGetByte(pixels + i) & 255]);
			}
		}
	}
}
