package com.flintclient.legacy.mixin;

import java.util.List;
import net.minecraft.client.gui.ChatMessage;
import net.minecraft.client.gui.chat.ChatGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The chat's lines, newest first (the dev-only QA tour reads them through QaBehave189). */
@Mixin(ChatGui.class)
public interface ChatGuiAccessor {
	@Accessor("messages")
	List<ChatMessage> flint$messages();
}
