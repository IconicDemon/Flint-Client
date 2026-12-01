package com.flintclient.legacy.mixin;

import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.block.entity.HumanoidSkullModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A player head's hat part (3D Skins gives it its skin's voxel hat: Skins3dRender.skull). */
@Mixin(HumanoidSkullModel.class)
public interface Skins3dSkullModel189Accessor {
	@Accessor("hat")
	ModelPart flint$hat();
}
