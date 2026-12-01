package com.flintclient.client.mixin.pov;

import net.minecraft.world.entity.WalkAnimationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** POV: a recorded copy's walk cycle shown at the replay's own moment inside its tick (not the live game's partial tick). */
@Mixin(WalkAnimationState.class)
public interface PovWalkAccessor {
	@Accessor("speedOld")
	float flint$speedOld();

	@Accessor("speedOld")
	void flint$setSpeedOld(float v);

	@Accessor("speed")
	float flint$speed();

	@Accessor("speed")
	void flint$setSpeed(float v);

	@Accessor("position")
	float flint$position();

	@Accessor("position")
	void flint$setPosition(float v);
}
