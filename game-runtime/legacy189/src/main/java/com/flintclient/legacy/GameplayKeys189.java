package com.flintclient.legacy;

import com.flintclient.client.control.model.GameOptions;
import com.flintclient.legacy.mixin.KeyBindingAccessor;
import com.flintclient.legacy.shared.Shared;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.KeyBinding;
import org.lwjgl.input.Keyboard;

/**
 * General › Gameplay on Minecraft 1.8.9 (1.0.9): Disable hotbar scrolling (the wheel never changes the slot; {@code MinecraftMixin}
 * asks before the hotbar scrolls) and Modern key handling (keys held while a menu was open count as held once it closes, as
 * Minecraft 1.12 and later do: {@code ModernKeys189Mixin} calls {@link #screenClosed} after every screen change). Keyboard keys
 * only: a mouse button held while a menu closes never starts an attack. Fault-isolated: a failure leaves Minecraft's own
 * behaviour.
 */
public final class GameplayKeys189 {
	private static boolean failed;

	private GameplayKeys189() {
	}

	/** Whether the wheel must leave the hotbar slot alone (Disable hotbar scrolling on). */
	public static boolean noHotbarScroll() {
		try {
			return Shared.settings().gameBool(GameOptions.NO_HOTBAR_SCROLLING);
		} catch (RuntimeException e) {
			return false;
		}
	}

	/** After a screen change: with Modern key handling on and back in the world, the keyboard keys still held are pressed again. */
	public static void screenClosed(Minecraft mc) {
		if (failed || mc.screen != null || mc.world == null || mc.options == null) {
			return;
		}
		try {
			if (!Shared.settings().gameBool(GameOptions.MODERN_KEYS)) {
				return;
			}
			for (KeyBinding key : mc.options.keyBindings) {
				int code = key.getKeyCode();
				if (code > 0 && code < Keyboard.KEYBOARD_SIZE && Keyboard.isKeyDown(code)) {
					((KeyBindingAccessor) key).flint$setPressed(true);
				}
			}
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint: Modern key handling failed; it's off for this session", e);
		}
	}
}
