package com.flintclient.legacy.mixin.pov;

import com.flintclient.legacy.pov.PovSession189;
import net.minecraft.client.gui.GameGui;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV on 1.8.9: an opponent's food and XP aren't drawn (a server never sends another player's). */
@Mixin(GameGui.class)
public abstract class PovHud189Mixin {
	@Redirect(method = "renderStatusBars", at = @At(value = "FIELD", target = "Lnet/minecraft/entity/living/player/PlayerEntity;vehicle:Lnet/minecraft/entity/Entity;",
		opcode = org.objectweb.asm.Opcodes.GETFIELD))
	private Entity flint$povNoFood(PlayerEntity player) {
		if (PovSession189.hidesFoodXp()) {
			Entity hider = PovSession189.foodHider();
			if (hider != null) {
				return hider;
			}
		}
		return player.vehicle;
	}

	@Inject(method = "renderXpBar", at = @At("HEAD"), cancellable = true)
	private void flint$povNoXp(CallbackInfo ci) {
		if (PovSession189.hidesFoodXp()) {
			ci.cancel();
		}
	}
}
