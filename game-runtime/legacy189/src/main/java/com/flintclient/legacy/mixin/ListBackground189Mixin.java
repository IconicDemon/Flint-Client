package com.flintclient.legacy.mixin;

import com.flintclient.client.backdrop.BehindMinecraft;
import com.flintclient.client.platform.Frame;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ListWidget;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A list on Minecraft 1.8.9's own menu screens (the world list, the server list, options lists) covers its part of the screen
 * with dirt, and the bars above and below it with more (which hide the rows scrolled past them). While the menu background is
 * drawn behind Minecraft's screens (MenuBackground189Mixin), each of those rectangles gets the same background instead, so the
 * rows sit on one picture and still never show past the list. Flint's own lists and screens are left alone.
 */
@Mixin(ListWidget.class)
public abstract class ListBackground189Mixin {
	@Unique
	private static boolean flint$warned;

	@Shadow
	@Final
	protected Minecraft minecraft;
	@Shadow
	protected int width;
	@Shadow
	protected int height;
	@Shadow
	protected int minY;
	@Shadow
	protected int maxY;
	@Shadow
	protected int minX;
	@Shadow
	protected int maxX;

	/** This frame's list draws on the menu background (decided as it starts drawing). */
	@Unique
	private boolean flint$live;

	@Inject(method = "render(IIF)V", at = @At("HEAD"))
	private void flint$begin(int mouseX, int mouseY, float tickDelta, CallbackInfo callback) {
		Screen screen = minecraft == null ? null : minecraft.screen;
		flint$live = screen != null && minecraft.world == null && !(screen instanceof com.flintclient.client.platform.HostScreen)
			&& !(screen instanceof com.flintclient.client.mc.Screen)
			&& !getClass().getName().startsWith("com.flintclient.") && BehindMinecraft.wanted();
	}

	/** The dirt under the rows (drawn just now): the menu background over it, before the rows. */
	@Inject(method = "render(IIF)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/vertex/Tesselator;end()V", ordinal = 0,
		shift = At.Shift.AFTER))
	private void flint$listDirt(int mouseX, int mouseY, float tickDelta, CallbackInfo callback) {
		if (flint$live) {
			flint$paint(minX, minY, maxX, maxY);
		}
	}

	/** The bars above and below the list (after the rows): the menu background there instead of dirt. */
	@WrapOperation(method = "render(IIF)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/widget/ListWidget;renderHoleBackground(IIII)V"))
	private void flint$barDirt(ListWidget list, int top, int bottom, int topAlpha, int bottomAlpha, Operation<Void> original) {
		if (!flint$live || !flint$paint(minX, top, minX + width, bottom)) {
			original.call(list, top, bottom, topAlpha, bottomAlpha);
		}
	}

	@Unique
	private boolean flint$paint(int left, int top, int right, int bottom) {
		Screen screen = minecraft.screen;
		if (screen == null) {
			return false;
		}
		try {
			return BehindMinecraft.paintPart(Frame.get(), screen.width, screen.height, com.flintclient.client.ui.Backdrop.PAGE, left, top, right, bottom);
		} catch (RuntimeException | LinkageError e) {
			flint$live = false;
			if (!flint$warned) {
				flint$warned = true;
				com.flintclient.client.FlintLog.LOGGER.warn("Flint: the menu background couldn't draw behind a list", e);
			}
			return false;
		}
	}
}
