package com.flintclient.legacy.mixin;

import com.flintclient.legacy.GuiScale189;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.game.inventory.EnchantingTableScreen;
import net.minecraft.client.render.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The enchanting table's 3D book at a half-step GUI scale ({@link GuiScale189}): 1.8.9 sets its viewport to the 320×240 GUI-unit
 * box in the screen's middle by multiplying with the whole GUI scale; at 1.5, 2.5 or 3.5 the box is placed at the exact scale,
 * so the book sits where the screen draws its slot.
 */
@Mixin(EnchantingTableScreen.class)
abstract class EnchantingScaleMixin {
	@Redirect(method = "renderMenuBackground", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/platform/GlStateManager;viewport(IIII)V"))
	private void flint$bookViewport(int x, int y, int w, int h) {
		double f = GuiScale189.fractional();
		if (f > 0) {
			Screen screen = (Screen) (Object) this;
			x = GuiScale189.pixels((screen.width - 320) / 2, f);
			y = GuiScale189.pixels((screen.height - 240) / 2, f);
			w = GuiScale189.pixels(320, f);
			h = GuiScale189.pixels(240, f);
		}
		GlStateManager.viewport(x, y, w, h);
	}
}
