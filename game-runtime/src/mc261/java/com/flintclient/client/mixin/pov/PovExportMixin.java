package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.Mc263PovViewer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * POV export: the frame is copied once the GUI is drawn, so it carries the watched player's HUD (hotbar, hearts, armour,
 * food/XP, held item, crosshair and its attack indicator) exactly as the viewer shows it; the viewer's own controls are left
 * out of that pass ({@code Mc263PovViewer.hideControls}) and drawn over the copied frame for the window right after.
 */
@Mixin(GameRenderer.class)
abstract class PovExportMixin {
	@Shadow
	@Final
	private Minecraft minecraft;
	@Shadow
	@Final
	private GameRenderState gameRenderState;
	@Shadow
	@Final
	private GuiRenderer guiRenderer;
	@Shadow
	@Final
	private FogRenderer fogRenderer;

	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;endFrame()V"))
	private void flint$povExport(CallbackInfo ci) {
		if (!Mc263PovViewer.afterGui()) {
			return;
		}
		Minecraft mc = minecraft;
		Screen screen = mc.screen;
		if (screen == null) {
			return;
		}
		int x = (int) mc.mouseHandler.getScaledXPos(mc.getWindow());
		int y = (int) mc.mouseHandler.getScaledYPos(mc.getWindow());
		Mc263PovViewer.controlsPass = true;
		try {
			gameRenderState.guiRenderState.reset();
			screen.extractRenderStateWithTooltipAndSubtitles(new GuiGraphicsExtractor(mc, gameRenderState.guiRenderState, x, y), x, y, 1.0F);
			guiRenderer.render(fogRenderer.getBuffer(FogRenderer.FogMode.NONE));
		} finally {
			Mc263PovViewer.controlsPass = false;
		}
	}
}
