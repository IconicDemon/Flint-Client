package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.model.GuiScaleChoice;
import com.flintclient.client.control.platform.Mc263Features;
import com.flintclient.client.platform.GuiScaleState;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * GUI Scale: the scale Minecraft fits to the window, the module's while on (your own setting is never changed), with the half
 * steps 1.5/2.5/3.5 (see the 26.x MinecraftFeatureMixin). Titles' Clear on disconnect: leaving a world or server wipes a title
 * that would otherwise stay on screen. Minecraft 1.19.2 fits the scale in resizeDisplay and leaves a world in clearLevel(Screen)
 * (later versions' disconnect): the pause menu, the death screen, a lost connection and quitting all go through it, as does
 * loading another world.
 */
@Mixin(Minecraft.class)
abstract class MinecraftFeatureMixin {
	@WrapOperation(method = "resizeDisplay", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;calculateScale(IZ)I"))
	private int flint$guiScale(Window window, int guiScaleOption, boolean forceUnicode, Operation<Integer> original) {
		if (!Mc263Features.guiScaleModOn()) {
			GuiScaleState.setFractional(0);
			return original.call(window, guiScaleOption, forceUnicode);
		}
		double applied = Mc263Features.guiScaleApplied(window.getWidth(), window.getHeight());
		if (GuiScaleChoice.whole(applied)) {
			GuiScaleState.setFractional(0);
			return Math.max(1, (int) Math.round(applied));
		}
		GuiScaleState.setFractional(applied);
		return Math.max(1, (int) Math.ceil(applied));
	}

	@Inject(method = "clearLevel(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"))
	private void flint$clearTitles(Screen screen, CallbackInfo callback) {
		Mc263Features.titlesDisconnect();
	}

	/** Chat's Keep unsent text: a second Escape straight after the one that closed chat discards the text and opens nothing. */
	@Inject(method = "pauseGame", at = @At("HEAD"), cancellable = true)
	private void flint$draftEscape(boolean pauseOnly, CallbackInfo callback) {
		if (com.flintclient.client.control.platform.Mc263ChatScreen.secondEscape()) {
			callback.cancel();
		}
	}
}
