package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.MoreMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Auto Text on 1.8.9, the shared module's backend, as on every line: eight macros, each a key and a text; pressing a macro's
 * key in game (no screen open, not while typing) sends its text, a command when it starts with "/" (1.8.9 sends commands as chat
 * starting with a slash), at most once a second per macro.
 */
public final class AutoText extends Module {
	private final Setting.Key[] keys = new Setting.Key[MoreMods.AutoText.SLOTS];
	private final boolean[] down = new boolean[MoreMods.AutoText.SLOTS];
	private final long[] sent = new long[MoreMods.AutoText.SLOTS];

	public AutoText() {
		super(MoreMods.AutoText.ID, "autotext");
		for (int i = 0; i < keys.length; i++) {
			keys[i] = key(MoreMods.AutoText.KEYS[i]);
		}
		reads(MoreMods.AutoText.TEXTS);
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		boolean playing = mc.screen == null && mc.player != null && mc.getNetworkHandler() != null;
		long now = System.currentTimeMillis();
		for (int i = 0; i < keys.length; i++) {
			boolean held = playing && held(keys[i].code());
			if (held && !down[i] && now - sent[i] >= 1000 && send(mc, i)) {
				sent[i] = now;
			}
			down[i] = held;
		}
	}

	/** Sends macro {@code slot}'s text (a command when it starts with "/"); false when it has none. */
	public boolean send(Minecraft mc, int slot) {
		String text = state().text(MoreMods.AutoText.TEXTS[slot]).trim();
		if (text.isEmpty() || mc.player == null) {
			return false;
		}
		mc.player.sendChat(text);
		return true;
	}

	@Override
	protected void onDisable() {
		java.util.Arrays.fill(down, false);
	}

	/** Whether 1.8.9 key code {@code code} (a mouse button as its number minus 100) is held; 0 is no key. */
	static boolean held(int code) {
		if (code == 0) {
			return false;
		}
		if (code > 0) {
			return code < Keyboard.KEYBOARD_SIZE && Keyboard.isKeyDown(code);
		}
		int button = code + 100;
		return button >= 0 && button < Mouse.getButtonCount() && Mouse.isButtonDown(button);
	}
}
