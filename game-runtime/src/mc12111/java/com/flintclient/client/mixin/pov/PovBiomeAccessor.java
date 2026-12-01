package com.flintclient.client.mixin.pov;

import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The world's biome zoom seed (biome borders, so grass and water colours match), recorded for POV. */
@Mixin(BiomeManager.class)
public interface PovBiomeAccessor {
	@Accessor("biomeZoomSeed")
	long flint$zoomSeed();
}
