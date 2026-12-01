package com.flintclient.client.mixin.pov;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The swing state of a living entity, for POV recording and its copies. */
@Mixin(LivingEntity.class)
public interface PovLivingAccessor {
	@Accessor("swingState")
	LivingEntity.SwingState flint$swingState();

	/** The attack cooldown (the first-person hand stays lowered while it charges). */
	@Accessor("attackStrengthTicker")
	void flint$setAttackStrengthTicker(int ticks);

	/** The item swap timer (26.x raises the first-person hand by it). */
	@Accessor("itemSwapTicker")
	void flint$setItemSwapTicker(int ticks);
}
