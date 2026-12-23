package com.flintclient.client.control.model;

/**
 * Settings › Keybinds › "Right Shift opens" (1.0.9): who gets Right Shift when another mod in the game answers it too. Other
 * mods first (the default): the first time another mod opens its own screen on Right Shift, Flint steps aside, remembers that for
 * the profile and opens from the pause menu (or a key the player sets in Controls). Flint menu: Right Shift is Flint's, as before
 * 1.0.9, whatever else answers it. Saved by lower-case name ({@code "auto"}). Pure.
 */
public enum MenuKeyChoice implements Labelled {
	AUTO("Other mods first"),
	FLINT("Flint menu");

	private final String label;

	MenuKeyChoice(String label) {
		this.label = label;
	}

	@Override
	public String label() {
		return label;
	}
}
