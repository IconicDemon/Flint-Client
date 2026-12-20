package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.gui.GameGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Armor Bar: Minecraft's armor icons (the status bars' first three pictures: full, half and empty) in their pieces' colours. */
@Mixin(GameGui.class)
public abstract class ArmorBar189Mixin {
	@Redirect(method = "renderStatusBars", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V", ordinal = 0))
	private void flint$armorFull(GameGui gui, int x, int y, int u, int v, int w, int h) {
		flint$armor(gui, x, y, u, v, w, h);
	}

	@Redirect(method = "renderStatusBars", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V", ordinal = 1))
	private void flint$armorHalf(GameGui gui, int x, int y, int u, int v, int w, int h) {
		flint$armor(gui, x, y, u, v, w, h);
	}

	@Redirect(method = "renderStatusBars", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V", ordinal = 2))
	private void flint$armorEmpty(GameGui gui, int x, int y, int u, int v, int w, int h) {
		flint$armor(gui, x, y, u, v, w, h);
	}

	@org.spongepowered.asm.mixin.Unique
	private static void flint$armor(GameGui gui, int x, int y, int u, int v, int w, int h) {
		if (Flint.ready() && Flint.modules().armorBar.enabled()) {
			try {
				Flint.modules().armorBar.icon(gui, x, y, u, v, w, h);
				return;
			} catch (RuntimeException e) {
				Flint.fault(Flint.modules().armorBar, e);
			}
		}
		gui.drawTexture(x, y, u, v, w, h);
	}
}
