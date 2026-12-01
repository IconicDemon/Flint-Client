package com.flintclient.legacy.mixin;

import net.minecraft.client.ClientPlayerInteractionManager;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The block being mined and how far (0..1): Block Indicator's percentage, as 26.x reads its game mode's. */
@Mixin(ClientPlayerInteractionManager.class)
public interface InteractionManagerAccessor {
	@Accessor("target")
	BlockPos flint$miningTarget();

	@Accessor("miningProgress")
	float flint$miningProgress();
}
