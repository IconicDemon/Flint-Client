package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.Mc263PovViewer;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * POV export: the frame is copied right after the HUD is drawn (the watched player's hotbar, hearts, armour, food/XP, held
 * item, crosshair and its attack indicator, exactly as the viewer shows it) and before the viewer's own controls, which this
 * line draws later in the same frame.
 */
@Mixin(GameRenderer.class)
abstract class PovExportMixin {
	@Inject(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/Gui;render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
		shift = At.Shift.AFTER))
	private void flint$povExport(CallbackInfo ci, @Local GuiGraphics g) {
		if (Mc263PovViewer.exporting()) {
			g.flush();
			Mc263PovViewer.afterGui();
		}
	}
}
