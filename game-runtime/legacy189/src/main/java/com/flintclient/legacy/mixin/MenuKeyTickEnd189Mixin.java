package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The very end of every tick, after other mods' own end-of-tick work (a high priority puts this hook last): Flint's menu, when
 * its key was pressed this tick and another mod might answer it too ({@code Flint.onTickEnd}), as on every line.
 */
@Mixin(value = Minecraft.class, priority = 2000)
public abstract class MenuKeyTickEnd189Mixin {
	@Inject(method = "tick", at = @At("TAIL"))
	private void flint$menuAfterOtherMods(CallbackInfo ci) {
		Flint.onTickEnd((Minecraft) (Object) this);
	}
}
