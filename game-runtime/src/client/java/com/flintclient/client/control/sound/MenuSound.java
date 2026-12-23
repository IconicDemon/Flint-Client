package com.flintclient.client.control.sound;

/**
 * Flint's six interface sounds, one family made by {@code tools/ui_sounds/make_ui_sounds.mjs} (short, dry taps over a small
 * tonal body; no beeps, no tails), shipped as {@code assets/flintclient/sounds/ui/*.ogg} under the sound events of Flint's
 * sounds.json. A sound marks a moment, never an input: hovering, ordinary buttons, switches, sliders, lists, typing and
 * scrolling are silent.
 * <ul>
 * <li>{@link #OPEN} and {@link #CLOSE}: one of Flint's menus appearing over the game, the title or the pause menu, and leaving;</li>
 * <li>{@link #PAGE}: another page within the menu (a tab, a mod's page, from one of Flint's menu screens to another);</li>
 * <li>{@link #CONFIRM} and {@link #ERROR}: something the player asked for worked (bought, claimed, worn, hosting, installed)
 * or didn't;</li>
 * <li>{@link #NOTIFY}: a new friend card in game.</li>
 * </ul>
 * {@link #rank()} decides which of two sounds close together plays ({@link MenuSounds}): only one is ever heard at a time.
 */
public enum MenuSound {
	OPEN("ui.open", 3),
	CLOSE("ui.close", 3),
	PAGE("ui.page", 2),
	CONFIRM("ui.confirm", 5),
	ERROR("ui.error", 6),
	NOTIFY("ui.notify", 4);

	private final String event;
	private final int rank;

	MenuSound(String event, int rank) {
		this.event = event;
		this.rank = rank;
	}

	/** The sound event in Flint's namespace (sounds.json), as "ui.open". */
	public String event() {
		return event;
	}

	/** How much this sound matters next to another one close by: an outcome outranks the menu opening, the menu a page. */
	public int rank() {
		return rank;
	}

	/** Whether the "Open and close sound" setting governs this sound (the others follow only "Interface sounds"). */
	public boolean openOrClose() {
		return this == OPEN || this == CLOSE;
	}
}
