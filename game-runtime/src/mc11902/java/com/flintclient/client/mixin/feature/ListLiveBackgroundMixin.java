package com.flintclient.client.mixin.feature;

import com.flintclient.client.backdrop.BehindMinecraft;
import com.flintclient.client.compat.GuiGraphics;
import com.flintclient.client.compat.ScreenFrame;
import com.flintclient.client.platform.Frame;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A list on Minecraft 1.19's own menu screens (the world list, the server list, options lists) covers its part of the screen
 * with dirt, and its header and footer bars with more (which hide the rows scrolled past them). While the menu background is
 * drawn behind Minecraft's screens (ScreenLiveBackgroundMixin), each of those rectangles gets the same background instead of
 * the dirt, so the rows sit on one picture and still never show past the list. Flint's own lists and screens are left alone.
 */
@Mixin(AbstractSelectionList.class)
abstract class ListLiveBackgroundMixin {
	@Unique
	private static boolean flint$warned;

	@Shadow
	protected int width;
	@Shadow
	protected int height;
	@Shadow
	protected int x0;
	@Shadow
	protected int x1;
	@Shadow
	protected int y0;
	@Shadow
	protected int y1;

	/** The pose this frame's list is drawn with, while the menu background replaces its dirt (null: the dirt as it is). */
	@Unique
	private @Nullable PoseStack flint$pose;

	@Inject(method = "render", at = @At("HEAD"))
	private void flint$begin(PoseStack pose, int mouseX, int mouseY, float partialTick, CallbackInfo callback) {
		Minecraft mc = Minecraft.getInstance();
		Screen screen = mc.screen;
		flint$pose = screen != null && mc.level == null && !ScreenFrame.flintScreen(screen) && !getClass().getName().startsWith("com.flintclient.")
			&& BehindMinecraft.wanted() ? pose : null;
	}

	/** The dirt under the rows: the menu background there instead. */
	@ModifyExpressionValue(method = "render", at = @At(value = "FIELD",
		target = "Lnet/minecraft/client/gui/components/AbstractSelectionList;renderBackground:Z"))
	private boolean flint$listDirt(boolean dirt) {
		return dirt && !flint$paint(x0, y0, x1, y1);
	}

	/** The header and footer bars (read once the rows are drawn): the menu background over them instead. */
	@ModifyExpressionValue(method = "render", at = @At(value = "FIELD",
		target = "Lnet/minecraft/client/gui/components/AbstractSelectionList;renderTopAndBottom:Z"))
	private boolean flint$barDirt(boolean dirt) {
		if (!dirt || flint$pose == null) {
			return dirt;
		}
		boolean top = flint$paint(x0, 0, x0 + width, y0);
		boolean bottom = flint$paint(x0, y1, x0 + width, height);
		return !(top && bottom);
	}

	@Unique
	private boolean flint$paint(int left, int top, int right, int bottom) {
		PoseStack pose = flint$pose;
		Screen screen = Minecraft.getInstance().screen;
		if (pose == null || screen == null) {
			return false;
		}
		try {
			GuiGraphics graphics = GuiGraphics.of(pose);
			boolean drawn = BehindMinecraft.paintPart(Frame.of(graphics), screen.width, screen.height, com.flintclient.client.ui.Backdrop.PAGE,
				left, top, right, bottom);
			graphics.flush();
			return drawn;
		} catch (RuntimeException | LinkageError e) {
			flint$pose = null;
			if (!flint$warned) {
				flint$warned = true;
				com.flintclient.client.FlintClient.LOGGER.warn("Flint: the menu background couldn't draw behind a list", e);
			}
			return false;
		}
	}
}
