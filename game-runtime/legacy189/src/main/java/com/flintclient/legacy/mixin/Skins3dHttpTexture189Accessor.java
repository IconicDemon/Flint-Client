package com.flintclient.legacy.mixin;

import java.awt.image.BufferedImage;
import net.minecraft.client.render.texture.HttpTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A downloaded skin's pixels, which its texture keeps after uploading them (3D Skins reads their alpha once: Skins3dRender). */
@Mixin(HttpTexture.class)
public interface Skins3dHttpTexture189Accessor {
	@Accessor("image")
	BufferedImage flint$image();
}
