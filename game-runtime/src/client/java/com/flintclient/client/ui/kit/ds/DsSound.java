package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.control.sound.MenuSound;
import com.flintclient.client.control.sound.MenuSounds;
import org.jspecify.annotations.Nullable;

/**
 * The kit's one way to sound: the sound map's cues ({@code redesign-109/sounds/sound-map.md}), played by the sound code
 * ({@link MenuSounds}: settings, rate limits, one sound at a time). Controls are silent: no click on buttons, switches,
 * dropdowns, typing or hover, and never Minecraft's own click. A cue the sound code doesn't have (yet) plays nothing.
 *
 * <p>Only two moments sound, as the owner asked (owner-eye checklist 27): the menu opening ({@link Cue#OPEN}) and a mod
 * clicked on its card ({@link Cue#CLICK}), both quiet. Every other cue (page and tab changes, slider detents, closing,
 * confirm, error, a new friend card) plays nothing; their calls stay, so the map can turn one back on here. Platform-free. Render thread.
 */
public final class DsSound {
	/** The cues a screen may ask for. */
	public enum Cue {
		OPEN(true, "OPEN"),
		/** Silent in the menu (only opening and a mod click sound). */
		CLOSE(false, "CLOSE"),
		/** Moving to another page or tab: silent in the menu. */
		PAGE(false, "PAGE", "CLICK"),
		/** A mod clicked on its card (opened, or turned on or off): the menu's quiet click where the sound set has one, else its page sound. */
		CLICK(true, "CLICK", "PAGE"),
		/** A slider's detent while dragging: silent in the menu. */
		TICK(false, "TICK"),
		/** Purchase, claim, equip or save, hosting live, install: silent (only opening and a mod click sound). */
		CONFIRM(false, "CONFIRM"),
		/** Silent (only opening and a mod click sound). */
		ERROR(false, "ERROR"),
		/** A new friend card: silent (only opening and a mod click sound). */
		NOTIFY(false, "NOTIFY");

		private final @Nullable MenuSound sound;
		private final boolean plays;

		Cue(boolean plays, String... names) {
			this.plays = plays;
			MenuSound found = null;
			for (String name : names) {
				for (MenuSound s : MenuSound.values()) {
					if (s.name().equals(name)) {
						found = s;
						break;
					}
				}
				if (found != null) {
					break;
				}
			}
			this.sound = found;
		}
	}

	private static boolean muted;

	private DsSound() {
	}

	/** Plays {@code cue} (nothing while {@link #mute} is on, as in the gallery's captures). */
	public static void play(@Nullable Cue cue) {
		if (cue != null && cue.plays && cue.sound != null && !muted) {
			MenuSounds.play(cue.sound);
		}
	}

	public static void page() {
		play(Cue.PAGE);
	}

	/** A mod clicked on its card: its page opened, or turned on or off with its state pill. */
	public static void click() {
		play(Cue.CLICK);
	}

	public static void tick() {
		play(Cue.TICK);
	}

	public static void confirm() {
		play(Cue.CONFIRM);
	}

	public static void error() {
		play(Cue.ERROR);
	}

	public static void notifyCue() {
		play(Cue.NOTIFY);
	}

	public static void open() {
		play(Cue.OPEN);
	}

	public static void close() {
		play(Cue.CLOSE);
	}

	/** Silences the kit's cues (QA captures). */
	public static void mute(boolean on) {
		muted = on;
	}
}
