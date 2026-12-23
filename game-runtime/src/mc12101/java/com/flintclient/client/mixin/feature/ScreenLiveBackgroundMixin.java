package com.flintclient.client.mixin.feature;

import com.flintclient.client.backdrop.BehindMinecraft;
import com.flintclient.client.platform.Frame;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft's own menu screens (the world list, the server list, options, connecting) draw the menu background (Flint Live, or
 * the season's Village with Winter) where they would draw the panorama; their blur and menu shade still go over it as they do
 * over the panorama. Classic keeps the panorama. Minecraft 1.21.1, which draws in call order: the picture is flushed before
 * the screen blurs what is drawn so far.
 */
@Mixin(Screen.class)
abstract class ScreenLiveBackgroundMixin {
	@Unique
	private static boolean flint$warned;
	/** This frame's panorama showed where the menu background wasn't ready (or is fading in over it). */
	@Unique
	private boolean flint$over;

	@Shadow
	public int width;
	@Shadow
	public int height;

	@Inject(method = "renderPanorama(Lnet/minecraft/client/gui/GuiGraphics;F)V", at = @At("HEAD"), cancellable = true)
	private void flint$livePanorama(GuiGraphics graphics, float partialTick, CallbackInfo callback) {
		// Minecraft's own title screen (Vanilla on the menu switch) keeps Minecraft's own panorama (owner 12-21).
		if (com.flintclient.client.ui.screen.MenuBlend.vanillaTitle(this)) {
			return;
		}
		try {
			if (BehindMinecraft.wanted()) {
				if (BehindMinecraft.paint(Frame.of(graphics), width, height, 0.0F)) {
					graphics.flush();
					callback.cancel();
				} else {
					flint$over = true;
				}
			}
		} catch (RuntimeException | LinkageError e) {
			if (!flint$warned) {
				flint$warned = true;
				com.flintclient.client.FlintClient.LOGGER.warn("Flint: the menu background couldn't draw behind {}", getClass().getSimpleName(), e);
			}
		}
	}

	/** After the panorama: Flint Live fades in over it (250 ms) when it was only just ready. */
	@Inject(method = "renderPanorama(Lnet/minecraft/client/gui/GuiGraphics;F)V", at = @At("TAIL"))
	private void flint$overPanorama(GuiGraphics graphics, float partialTick, CallbackInfo callback) {
		if (!flint$over) {
			return;
		}
		flint$over = false;
		try {
			BehindMinecraft.over(Frame.of(graphics), width, height);
			graphics.flush();
		} catch (RuntimeException | LinkageError e) {
			if (!flint$warned) {
				flint$warned = true;
				com.flintclient.client.FlintClient.LOGGER.warn("Flint: the menu background couldn't fade in behind {}", getClass().getSimpleName(), e);
			}
		}
	}
}
