package com.flintclient.client.control.sound;

/**
 * The Right Shift menu's four interface sounds, one family made by {@code tools/ui_sounds/make_ui_sounds.mjs} (soft filtered
 * air and a low rounded body; no beeps), shipped as {@code assets/flintclient/sounds/ui/*.ogg} under the sound events of
 * Flint's sounds.json. Only a few actions sound, never hovering and never every button:
 * <ul>
 * <li>{@link #OPEN} and {@link #CLOSE}: the menu (and Flint's other menu screens) opening and closing;</li>
 * <li>{@link #CLICK}: moving to another page (a tab, a mod's page), opening a list to pick from, claiming a reward;</li>
 * <li>{@link #TICK}: a slider's value stepping while it is dragged, at most one every {@link MenuSounds#TICK_GAP_MILLIS} ms.</li>
 * </ul>
 * Switches and checkboxes stay silent.
 */
public enum MenuSound {
	OPEN("ui.open"),
	CLOSE("ui.close"),
	CLICK("ui.click"),
	TICK("ui.tick");

	private final String event;

	MenuSound(String event) {
		this.event = event;
	}

	/** The sound event in Flint's namespace (sounds.json), as "ui.open". */
	public String event() {
		return event;
	}

	/** Whether the "Open and close sound" setting governs this sound (the others follow only "Interface sounds"). */
	public boolean openOrClose() {
		return this == OPEN || this == CLOSE;
	}
}
