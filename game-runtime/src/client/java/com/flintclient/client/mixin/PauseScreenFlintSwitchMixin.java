package com.flintclient.client.mixin;

import com.flintclient.client.FlintClient;
import com.flintclient.client.platform.PauseHost;
import com.flintclient.client.ui.screen.VanillaPauseExtras;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft's own pause menu, when the player chose it over Flint's pause screen: the Flint | Vanilla switch at its top right
 * ({@link VanillaPauseExtras}) to go back to Flint's. Not while Flint lays the menu out out of sight to press its buttons, and
 * not on the pause without a menu (F3 + Esc: no buttons).
 */
@Mixin(PauseScreen.class)
abstract class PauseScreenFlintSwitchMixin extends Screen {
	protected PauseScreenFlintSwitchMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void flint$addSwitch(CallbackInfo callback) {
		if (PauseHost.probing() || ((Object) this).getClass() != PauseScreen.class || children().isEmpty()) {
			return;
		}
		try {
			addRenderableWidget(VanillaPauseExtras.build(this));
		} catch (RuntimeException | LinkageError e) {
			FlintClient.LOGGER.warn("Flint: couldn't add Flint's pause screen switch to Minecraft's pause menu", e);
		}
	}
}
