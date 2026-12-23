package com.flintclient.client.mixin.feature;

import com.flintclient.client.platform.FontGamma;
import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import org.lwjgl.util.freetype.FT_Face;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Minecraft's TrueType glyph provider names its FreeType face for {@link FontGamma} (dark ink). 26.x and 1.21.x. */
@Mixin(TrueTypeGlyphProvider.class)
abstract class TrueTypeFaceMixin implements FontGamma.Face {
	@Shadow
	private FT_Face face;

	@Override
	public long flint$faceAddress() {
		FT_Face open = face;
		return open == null ? 0L : open.address();
	}
}
