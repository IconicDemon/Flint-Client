package com.flintclient.client.mixin.pov;

import net.minecraft.client.entity.ClientAvatarState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** POV: the watched copy's view bobbing (walk distance and bob), rebuilt from its recorded ticks (PovBob). */
@Mixin(ClientAvatarState.class)
public interface PovAvatarAccessor {
	@Accessor("walkDist")
	void flint$setWalkDist(float v);

	@Accessor("walkDistO")
	void flint$setWalkDistO(float v);

	@Accessor("bob")
	void flint$setBob(float v);

	@Accessor("bobO")
	void flint$setBobO(float v);
}
