package com.flintclient.qa.mixin;

import net.minecraft.client.renderer.texture.AbstractTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** QaTexHazard: a texture's GL name as it holds it (getId() would make a new one when it holds none). */
@Mixin(AbstractTexture.class)
public interface QaAbstractTextureAccessor {
	@Accessor("id")
	int flintqa$id();
}
