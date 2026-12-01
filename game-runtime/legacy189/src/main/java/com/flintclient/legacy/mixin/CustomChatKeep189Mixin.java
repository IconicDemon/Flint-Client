package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.chat.ChatGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Custom Chat's Keep chat history on 1.8.9: going back to the title screen leaves chat as it was (until you quit). */
@Mixin(Minecraft.class)
public abstract class CustomChatKeep189Mixin {
	@Redirect(method = "openScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/chat/ChatGui;clear()V"))
	private void flint$keep(ChatGui chat) {
		if (Flint.ready() && Flint.modules().chat.keepHistory()) {
			return;
		}
		chat.clear();
	}
}
