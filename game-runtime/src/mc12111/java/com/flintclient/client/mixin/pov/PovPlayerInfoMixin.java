package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.Mc263PovViewer;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** POV: a recorded player's skin comes from the viewer's own player list (the recorded profile), not the live server's. */
@Mixin(AbstractClientPlayer.class)
abstract class PovPlayerInfoMixin {
	@Inject(method = "getPlayerInfo", at = @At("HEAD"), cancellable = true)
	private void flint$povInfo(CallbackInfoReturnable<PlayerInfo> cir) {
		AbstractClientPlayer self = (AbstractClientPlayer) (Object) this;
		if (Mc263PovViewer.isPovLevel(self.level())) {
			cir.setReturnValue(Mc263PovViewer.playerInfo(self.getUUID()));
		}
	}
}
