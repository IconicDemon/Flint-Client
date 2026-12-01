package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.Features;
import com.flintclient.client.control.model.KeySetting;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.HudMods;
import com.flintclient.legacy.module.HudBackend;
import com.flintclient.legacy.shared.KeyNames189;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * A stopwatch run by three keys of your choice (start/stop, pause, reset) on the shared {@code StopwatchState}, as 26.x's
 * {@code ModKeys} runs it: a fresh press while you play (no screen open) counts; a key still held when a screen closes doesn't.
 * The shared view draws it. The 1.8.9 backend of Stopwatch.
 */
public final class Stopwatch extends HudBackend {
	private static final KeySetting[] KEYS = {HudMods.Stopwatch.START_STOP, HudMods.Stopwatch.PAUSE, HudMods.Stopwatch.RESET};
	private final boolean[] held = new boolean[KEYS.length];

	public Stopwatch() {
		super("stopwatch", "stopwatch");
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		ModuleState s = state();
		long now = Features.nowMs();
		for (int i = 0; i < KEYS.length; i++) {
			int code = KeyNames189.code(s.text(KEYS[i]));
			boolean down = code != 0 && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
			if (down && !held[i] && mc.screen == null) {
				switch (i) {
					case 0:
						Features.STOPWATCH.startStop(now);
						break;
					case 1:
						Features.STOPWATCH.pause(now);
						break;
					default:
						Features.STOPWATCH.reset();
						break;
				}
			}
			held[i] = down;
		}
	}

	/** QA: presses key {@code which} (0 start/stop, 1 pause, 2 reset) as the keys do. */
	public static void qaPress(String which) {
		long now = Features.nowMs();
		switch (Integer.parseInt(which.trim())) {
			case 0:
				Features.STOPWATCH.startStop(now);
				break;
			case 1:
				Features.STOPWATCH.pause(now);
				break;
			default:
				Features.STOPWATCH.reset();
				break;
		}
	}
}
