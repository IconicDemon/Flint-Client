package com.flintclient.legacy.cosmetics;

import com.flintclient.client.cosmetics.EmoteWheel;
import com.flintclient.client.cosmetics.ModelItem;
import com.flintclient.client.platform.KeyInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.KeyBinding;
import org.jspecify.annotations.Nullable;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * The emote wheel on 1.8.9: the shared wheel ({@link EmoteWheel}, drawn by the kit, the same as every other line's) with your
 * 8 emote slots ({@link Emotes189#slots()}), playing the one picked. Letting go of the wheel key is read from LWJGL 2 every
 * tick (a key or a mouse button), as before. Not a pause screen: the game keeps running behind it.
 */
public final class EmoteWheelScreen189 extends EmoteWheel {
	private final ModelItem[] slots;
	private final @Nullable KeyBinding key;

	EmoteWheelScreen189(@Nullable KeyBinding key) {
		this.slots = Emotes189.slots();
		this.key = key;
	}

	@Override
	protected @Nullable String slotName(int slot) {
		ModelItem item = slots[slot];
		return item == null ? null : Emotes189.name(item);
	}

	@Override
	protected void playSlot(int slot) {
		ModelItem item = slots[slot];
		if (item != null) {
			Emotes189.play(item);
		}
	}

	/** The release is read every tick instead ({@link #wheelKeyHeld}). */
	@Override
	protected boolean isWheelKey(KeyInput event) {
		return false;
	}

	@Override
	protected int wheelKeyHeld() {
		if (key == null) {
			return -1;
		}
		int code = key.getKeyCode();
		boolean down = code > 0 ? Keyboard.isKeyDown(code) : code < 0 && Mouse.isButtonDown(code + 100);
		return down ? 1 : 0;
	}

	@Override
	protected String wheelKeyName() {
		if (key == null) {
			return "B";
		}
		int code = key.getKeyCode();
		String name = code > 0 ? Keyboard.getKeyName(code) : code < 0 ? "Mouse " + (code + 101) : null;
		return name == null || name.isEmpty() ? "B" : name.length() == 1 ? name : name.charAt(0) + name.substring(1).toLowerCase(java.util.Locale.ROOT);
	}

	/** QA tours: opens the wheel with your slots, as the wheel key does (no key held: a click or Esc closes it). */
	public static String qaOpen() {
		Emotes189.refreshWheel();
		Minecraft.getInstance().openScreen(new EmoteWheelScreen189(null));
		return "emote wheel open";
	}
}
