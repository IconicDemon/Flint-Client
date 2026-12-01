package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.gui.chat.ChatGui;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Streamer Mode in 1.8.9's chat: a message on its way into your chat window with your name, the server's address and (with its
 * chat filter) IPs and emails hidden. Only a message that changes is replaced (by its formatted text: colours stay, its click
 * actions go); nothing reaches the network.
 */
@Mixin(ChatGui.class)
public abstract class StreamerChatMixin {
	@ModifyVariable(method = "addMessage(Lnet/minecraft/text/Text;I)V", at = @At("HEAD"), argsOnly = true)
	private Text flint$streamer(Text message) {
		if (!Flint.ready() || message == null) {
			return message;
		}
		try {
			String formatted = message.getFormattedString();
			String shown = Flint.modules().streamerMode.chat(formatted);
			return shown.equals(formatted) ? message : new LiteralText(shown);
		} catch (RuntimeException e) {
			Flint.fault(Flint.modules().streamerMode, e);
			return message;
		}
	}
}
