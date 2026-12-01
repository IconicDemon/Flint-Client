package com.flintclient.legacy.mixin;

import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.PlayerModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Wavy Capes: the player model's cape part (where it hangs from: lower while crouching). */
@Mixin(PlayerModel.class)
public interface WavyCapesModelAccessor189 {
	@Accessor("cape")
	ModelPart flint$cape();
}
