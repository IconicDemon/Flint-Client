package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.Chat;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.game.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Custom Chat on 1.8.9, as a line is sent from chat: its shortcuts grown into their text, and the calculator (a line typed as
 * =2+2*3 is worked out on your screen and never sent).
 */
@Mixin(Screen.class)
public abstract class CustomChatSend189Mixin {
	/** Chat Shortcuts: the typed shortcuts grown into their text before anything else sees the line (chat only). */
	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "sendChatMessage(Ljava/lang/String;Z)V", at = @At("HEAD"), argsOnly = true,
		ordinal = 0)
	private String flint$shortcuts(String text) {
		if (!((Object) this instanceof ChatScreen) || !Flint.ready() || text == null) {
			return text;
		}
		Chat chat = Flint.modules().chat;
		try {
			// Keep unsent text: the line as typed (before its shortcuts) is the one sent, so it isn't kept for next time.
			chat.chatSent(text);
			return chat.shortcuts(text);
		} catch (RuntimeException e) {
			Flint.fault(chat, e);
			return text;
		}
	}

	@Inject(method = "sendChatMessage(Ljava/lang/String;Z)V", at = @At("HEAD"), cancellable = true)
	private void flint$calculator(String text, boolean toHistory, CallbackInfo ci) {
		if (!((Object) this instanceof ChatScreen) || !Flint.ready() || text == null) {
			return;
		}
		Chat chat = Flint.modules().chat;
		try {
			if (chat.submit(text, toHistory)) {
				ci.cancel();
			}
		} catch (RuntimeException e) {
			Flint.fault(chat, e);
		}
	}
}
