package com.flintclient.client.mixin.pov;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A living entity's swing (26.x keeps it in SwingState): read while recording, set each frame on POV copies. */
@Mixin(LivingEntity.SwingState.class)
public interface PovSwingAccessor {
	@Accessor("currentSwing")
	LivingEntity.SwingDescription flint$swing();

	@Accessor("currentSwing")
	void flint$setSwing(LivingEntity.SwingDescription swing);

	@Accessor("animation")
	float flint$animation();

	@Accessor("animation")
	void flint$setAnimation(float animation);

	@Accessor("oldAnimation")
	void flint$setOldAnimation(float animation);
}
