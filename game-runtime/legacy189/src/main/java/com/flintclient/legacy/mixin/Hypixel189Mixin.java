package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.ChatMessageS2CPacket;
import net.minecraft.text.Formatting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Hypixel helpers on 1.8.9 ({@code mods.Hypixel}): a server chat line, on the game thread, right before it goes into your chat
 * window: hidden (Anti GG, Anti Lobby Join, friend messages) or acted on (Auto GG, Auto Friend, Oof). Action-bar lines are left
 * alone.
 */
@Mixin(ClientPlayNetworkHandler.class)
abstract class Hypixel189Mixin {
	@Inject(method = "handleChatMessage", cancellable = true,
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/chat/ChatGui;addMessage(Lnet/minecraft/text/Text;)V"))
	private void flint$hypixel(ChatMessageS2CPacket packet, CallbackInfo ci) {
		if (!Flint.ready() || packet.getMessage() == null || !Flint.modules().hypixel.enabled()) {
			return;
		}
		try {
			if (Flint.modules().hypixel.incoming(Formatting.strip(packet.getMessage().getString()))) {
				ci.cancel();
			}
		} catch (RuntimeException e) {
			Flint.fault(Flint.modules().hypixel, e);
		}
	}
}
