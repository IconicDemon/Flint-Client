package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.Chat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.game.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Custom Chat's Copy on click in 1.8.9's open chat: right click (or Ctrl + right click) copies the message under the pointer. */
@Mixin(ChatScreen.class)
public abstract class CustomChatScreen189Mixin {
	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void flint$copy(int mouseX, int mouseY, int button, CallbackInfo ci) {
		if (!Flint.ready() || button != 1) {
			return;
		}
		Chat chat = Flint.modules().chat;
		try {
			Chat.Lines lines = (Chat.Lines) Minecraft.getInstance().gui.getChat();
			if (chat.click(button, Screen.isControlDown(), lines.flint$lineAt(mouseX, mouseY))) {
				ci.cancel();
			}
		} catch (RuntimeException e) {
			Flint.fault(chat, e);
		}
	}
}
