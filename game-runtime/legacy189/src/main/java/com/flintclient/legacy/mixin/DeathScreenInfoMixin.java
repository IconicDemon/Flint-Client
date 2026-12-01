package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.game.DeathScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Death Info: where you died, one line under the score on the death screen (above its buttons), as on every line. */
@Mixin(DeathScreen.class)
public abstract class DeathScreenInfoMixin extends Screen {
	@Inject(method = "render", at = @At("TAIL"))
	private void flint$where(int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
		if (!Flint.ready()) {
			return;
		}
		try {
			String line = Flint.modules().deathInfo.screenLine(minecraft.player);
			if (line != null) {
				drawCenteredString(textRenderer, line, width / 2, 115, 0xAAAAAA);
			}
		} catch (RuntimeException | LinkageError e) {
			Flint.fault(Flint.modules().deathInfo, e);
		}
	}
}
