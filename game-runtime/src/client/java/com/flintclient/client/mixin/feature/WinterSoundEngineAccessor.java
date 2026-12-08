package com.flintclient.client.mixin.feature;

import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Winter Music: whether the sound engine is up (it starts after the first resource load; a sound played before is lost). */
@Mixin(SoundEngine.class)
public interface WinterSoundEngineAccessor {
	@Accessor("loaded")
	boolean flint$loaded();
}
