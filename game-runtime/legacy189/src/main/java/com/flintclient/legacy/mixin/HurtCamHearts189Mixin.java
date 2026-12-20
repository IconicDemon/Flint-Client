package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.gui.GameGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Hurt Cam's Health bar blinking: off, your hearts don't flash when you're hurt or healed (the status bars' first switch). */
@Mixin(GameGui.class)
public abstract class HurtCamHearts189Mixin {
	@ModifyVariable(method = "renderStatusBars", at = @At("STORE"), ordinal = 0)
	private boolean flint$heartBlink(boolean blinking) {
		return Flint.ready() ? Flint.modules().hurtCam.heartBlink(blinking) : blinking;
	}
}
