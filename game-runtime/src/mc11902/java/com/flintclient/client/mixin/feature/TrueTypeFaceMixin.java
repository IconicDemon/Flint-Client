package com.flintclient.client.mixin.feature;

import com.flintclient.client.platform.FontGamma;
import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import org.lwjgl.stb.STBTTFontinfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Minecraft's TrueType glyph provider names its stb_truetype font for {@link FontGamma} (dark ink). 1.19.x. */
@Mixin(TrueTypeGlyphProvider.class)
abstract class TrueTypeFaceMixin implements FontGamma.Face {
	@Shadow
	@Final
	STBTTFontinfo font;

	@Override
	public long flint$faceAddress() {
		return font.address();
	}
}
