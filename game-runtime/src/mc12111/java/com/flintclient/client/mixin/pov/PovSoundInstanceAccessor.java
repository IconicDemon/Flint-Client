package com.flintclient.client.mixin.pov;

import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** POV sound: a sound's own volume and pitch as asked for (its getters need the sound resolved first). */
@Mixin(AbstractSoundInstance.class)
public interface PovSoundInstanceAccessor {
	@Accessor("volume")
	float flint$volume();

	@Accessor("pitch")
	float flint$pitch();
}
