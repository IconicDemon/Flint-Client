package com.flintclient.client.mixin.control;

import com.flintclient.client.control.ControlCenter;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The end of every client tick, after other mods' own end-of-tick work (a high priority puts this hook last): Flint's menu, when
 * its key was pressed this tick and another mod might answer it too ({@code ControlCenter.onTickEnd}). Once per tick.
 */
@Mixin(value = Minecraft.class, priority = 2000)
abstract class MinecraftTickEndMixin {
	@Inject(method = "tick()V", at = @At("TAIL"))
	private void flint$menuAfterOtherMods(CallbackInfo callback) {
		ControlCenter.onTickEnd();
	}
}
