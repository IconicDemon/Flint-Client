package com.flintclient.legacy.mixin;

import com.flintclient.client.backdrop.BehindMinecraft;
import com.flintclient.client.platform.Frame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft 1.8.9's own menu screens (options, the server list, packs, joining) draw the menu background (Flint Live, or the
 * season's Village with Winter) where they would draw their dirt, under Flint's page veil (1.8.9 has no menu blur or shade of
 * its own to keep its text readable over a picture). Classic keeps the dirt; so does a screen over a world. Their lists' dirt:
 * ListBackground189Mixin.
 */
@Mixin(Screen.class)
public abstract class MenuBackground189Mixin {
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

	/**
	 * A screen Flint draws itself (its menu, its pages, its windows), which draws its own background; Flint's thin stand-ins for
	 * Minecraft's screens (mc.SelectWorldScreen and the like) are Minecraft's own and get the menu background.
	 */
	@Unique
	private static boolean flint$own(Object screen) {
		return screen instanceof com.flintclient.client.platform.HostScreen || screen instanceof com.flintclient.client.mc.Screen;
	}

	@Inject(method = "drawBackgroundTexture(I)V", at = @At("HEAD"), cancellable = true)
	private void flint$liveDirt(int offset, CallbackInfo callback) {
		if (minecraft == null || minecraft.world != null || flint$own(this)) {
			return;
		}
		try {
			if (BehindMinecraft.wanted()) {
				if (BehindMinecraft.paint(Frame.get(), width, height, com.flintclient.client.ui.Backdrop.PAGE)) {
					callback.cancel();
				} else {
					flint$over = true;
				}
			}
		} catch (RuntimeException | LinkageError e) {
			if (!flint$warned) {
				flint$warned = true;
				com.flintclient.client.FlintLog.LOGGER.warn("Flint: the menu background couldn't draw behind {}", getClass().getSimpleName(), e);
			}
		}
	}

	/** After the dirt: Flint Live fades in over it (250 ms) when it was only just ready. */
	@Inject(method = "drawBackgroundTexture(I)V", at = @At("TAIL"))
	private void flint$overDirt(int offset, CallbackInfo callback) {
		if (!flint$over) {
			return;
		}
		flint$over = false;
		try {
			BehindMinecraft.over(Frame.get(), width, height);
		} catch (RuntimeException | LinkageError e) {
			if (!flint$warned) {
				flint$warned = true;
				com.flintclient.client.FlintLog.LOGGER.warn("Flint: the menu background couldn't fade in behind {}", getClass().getSimpleName(), e);
			}
		}
	}
}
