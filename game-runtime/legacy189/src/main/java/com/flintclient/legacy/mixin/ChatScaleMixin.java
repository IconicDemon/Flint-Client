package com.flintclient.legacy.mixin;

import com.flintclient.legacy.GuiScale189;
import net.minecraft.client.gui.chat.ChatGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Chat at a half-step GUI scale ({@link GuiScale189}): 1.8.9 finds the chat line under the mouse (hover text, clickable links)
 * by dividing the mouse's window pixels by the whole GUI scale. At 1.5, 2.5 or 3.5 that field holds the whole scale above, so
 * the position is handed in re-expressed for it ({@link GuiScale189#pixelsForWhole}) and lands on the line drawn there.
 */
@Mixin(ChatGui.class)
abstract class ChatScaleMixin {
	@ModifyVariable(method = "getMessageAt", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int flint$chatMouseX(int x) {
		double f = GuiScale189.fractional();
		return f > 0 ? GuiScale189.pixelsForWhole(x, f) : x;
	}

	@ModifyVariable(method = "getMessageAt", at = @At("HEAD"), argsOnly = true, ordinal = 1)
	private int flint$chatMouseY(int y) {
		double f = GuiScale189.fractional();
		return f > 0 ? GuiScale189.pixelsForWhole(y, f) : y;
	}
}
