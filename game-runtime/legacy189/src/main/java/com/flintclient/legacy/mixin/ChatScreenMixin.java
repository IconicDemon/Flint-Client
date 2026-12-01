package com.flintclient.legacy.mixin;

import com.flintclient.client.control.hud.render.HudRenderer;
import com.flintclient.legacy.Flint;
import net.minecraft.client.gui.screen.game.ChatScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Chat's "Keep unsent text" on 1.8.9 (as on the other lines), and the shared HUD's own buttons with chat open (Music Player's previous, play/pause and next, and its bar), as on every line:
 * chat reports the pointer each frame so they light up under it, and a left click on one presses it instead of reaching chat.
 */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin {
	@Shadow
	protected TextFieldWidget chatField;

	/** Chat's "Keep unsent text": the text kept when chat last closed goes back in the box as it opens the plain way. */
	@Inject(method = "init()V", at = @At("TAIL"))
	private void flint$restoreDraft(CallbackInfo ci) {
		if (!Flint.ready() || chatField == null) {
			return;
		}
		try {
			String text = Flint.modules().chat.chatOpened(chatField.getText());
			if (text != null) {
				chatField.setText(text);
			}
		} catch (RuntimeException e) {
			Flint.fault(Flint.modules().chat, e);
		}
	}

	/** ...and what is in the box as chat closes is kept (unless it was just sent). */
	@Inject(method = "removed()V", at = @At("HEAD"))
	private void flint$keepDraft(CallbackInfo ci) {
		if (!Flint.ready() || chatField == null) {
			return;
		}
		try {
			Flint.modules().chat.chatClosed(chatField.getText());
		} catch (RuntimeException e) {
			Flint.fault(Flint.modules().chat, e);
		}
	}

	/** Escape in chat: a second one right after throws the kept text away. */
	@Inject(method = "keyPressed(CI)V", at = @At("HEAD"))
	private void flint$escape(char c, int key, CallbackInfo ci) {
		if (key == 1 && Flint.ready()) {
			Flint.modules().chat.chatEscape();
		}
	}

	@Inject(method = "render", at = @At("HEAD"))
	private void flint$pointer(int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && Flint.hudOn()) {
			HudRenderer.chatPointer(mouseX, mouseY);
		}
	}

	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void flint$click(int mouseX, int mouseY, int button, CallbackInfo ci) {
		if (Flint.ready() && Flint.hudOn() && HudRenderer.chatClick(mouseX, mouseY, button)) {
			ci.cancel();
		}
	}
}
