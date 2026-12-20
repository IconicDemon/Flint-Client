package com.flintclient.legacy.mixin;

import com.flintclient.client.platform.HudData;
import com.flintclient.legacy.Flint;
import net.minecraft.client.gui.GameGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hit Indicator: its crescent and hit marker, over the HUD Minecraft just drew (F1 hides them with it). */
@Mixin(GameGui.class)
public abstract class HitIndicator189Mixin {
	@Inject(method = "render", at = @At("TAIL"))
	private void flint$hitIndicator(float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().hitIndicator.enabled()) {
			try {
				Flint.modules().hitIndicator.draw(HudData.guiWidth(), HudData.guiHeight());
			} catch (RuntimeException e) {
				Flint.fault(Flint.modules().hitIndicator, e);
			}
		}
	}
}
