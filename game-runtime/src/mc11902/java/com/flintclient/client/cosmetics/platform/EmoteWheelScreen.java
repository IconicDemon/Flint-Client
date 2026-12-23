package com.flintclient.client.cosmetics.platform;

import com.flintclient.client.cosmetics.EmoteWheel;
import com.flintclient.client.cosmetics.ModelItem;
import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.platform.Keys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

/**
 * The emote wheel on this line: the shared wheel ({@link EmoteWheel}, drawn by the kit) with your 8 emote slots
 * ({@link Mc263Emotes#slots()}), playing the one picked ({@link Mc263Emotes#play}), the wheel key's release heard through
 * Minecraft's key event. Not a pause screen: the game keeps running behind it.
 */
public final class EmoteWheelScreen extends EmoteWheel {
	private final ModelItem[] slots;
	private final @Nullable KeyMapping key;

	EmoteWheelScreen(@Nullable KeyMapping key) {
		this.slots = Mc263Emotes.slots();
		this.key = key;
	}

	@Override
	protected @Nullable String slotName(int slot) {
		ModelItem item = slots[slot];
		return item == null ? null : Mc263Emotes.name(item);
	}

	@Override
	protected void playSlot(int slot) {
		ModelItem item = slots[slot];
		if (item != null) {
			Mc263Emotes.play(item);
		}
	}

	@Override
	protected boolean isWheelKey(KeyInput event) {
		// 1.19: a key mapping matches a key code and scan code.
		return key != null && key.matches(event.event().key(), event.event().scancode());
	}

	@Override
	protected String wheelKeyName() {
		return key == null ? "B" : Keys.displayName(key.saveString());
	}

	/** QA tours: opens the wheel with your slots, as the wheel key does (no key held: a click or Esc closes it). */
	public static String qaOpen() {
		Minecraft mc = Minecraft.getInstance();
		Mc263Emotes.refreshWheel();
		mc.setScreen(new EmoteWheelScreen(null));
		return "emote wheel open";
	}
}
