package com.flintclient.client.mixin.feature;

import com.flintclient.client.backdrop.BehindMinecraft;
import com.flintclient.client.compat.GuiGraphics;
import com.flintclient.client.compat.ScreenFrame;
import com.flintclient.client.platform.Frame;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft 1.19's own menu screens (options, the server list, packs, joining) draw the menu background (Flint Live, or the
 * season's Village with Winter) where they would draw their dirt, under Flint's page veil (1.19 has no menu blur or shade of
 * its own to keep its text readable over a picture). Classic keeps the dirt; so does a screen over a world. Their lists'
 * dirt: ListLiveBackgroundMixin.
 */
@Mixin(Screen.class)
abstract class ScreenLiveBackgroundMixin {
	@Unique
	private static boolean flint$warned;
	/** This frame's dirt showed where the menu background wasn't ready (or is fading in over it). */
	@Unique
	private boolean flint$over;

	@Shadow
	protected Minecraft minecraft;
	@Shadow
	public int width;
	@Shadow
	public int height;

	@Inject(method = "renderDirtBackground(I)V", at = @At("HEAD"), cancellable = true)
	private void flint$liveDirt(int vOffset, CallbackInfo callback) {
		PoseStack pose = ScreenFrame.pose();
		if (pose == null || minecraft == null || minecraft.level != null || ScreenFrame.flintScreen((Screen) (Object) this)) {
			return;
		}
		try {
			if (BehindMinecraft.wanted()) {
				GuiGraphics graphics = GuiGraphics.of(pose);
				if (BehindMinecraft.paint(Frame.of(graphics), width, height, com.flintclient.client.ui.Backdrop.PAGE)) {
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

	/** After the dirt: Flint Live fades in over it (250 ms) when it was only just ready. */
	@Inject(method = "renderDirtBackground(I)V", at = @At("TAIL"))
	private void flint$overDirt(int vOffset, CallbackInfo callback) {
		if (!flint$over) {
			return;
		}
		flint$over = false;
		PoseStack pose = ScreenFrame.pose();
		if (pose == null) {
			return;
		}
		try {
			GuiGraphics graphics = GuiGraphics.of(pose);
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
