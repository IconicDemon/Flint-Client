package com.flintclient.client.control.feature;

import com.flintclient.client.control.model.ModuleId;
import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.StreamerMods;
import org.jspecify.annotations.Nullable;

/**
 * Streamer Mode as the hooks read it (every line): whether it is on and which of its parts apply, your name as shown, and text
 * with the server and addresses hidden ({@link StreamerMask}). Reads a few booleans; allocation-free unless text changes.
 */
public final class StreamerMode {
	private static final int INDEX = Mods.index(StreamerMods.StreamerMode.ID);
	private static final int COORDINATES = ModuleRegistry.indexOf(ModuleId.COORDINATES);

	private StreamerMode() {
	}

	public static boolean on() {
		return Mods.on(INDEX);
	}

	private static boolean part(com.flintclient.client.control.model.BoolSetting setting) {
		try {
			return Mods.on(INDEX) && Mods.state(INDEX).bool(setting);
		} catch (RuntimeException e) {
			// No settings yet (start-up, tools without a game): nothing is hidden.
			return false;
		}
	}

	public static boolean hideName() {
		return part(StreamerMods.StreamerMode.HIDE_NAME);
	}

	/** What your name shows as while hidden ("You" when the setting is blank). */
	public static String shownName() {
		String shown = Mods.state(INDEX).text(StreamerMods.StreamerMode.SHOWN_NAME).strip();
		return shown.isEmpty() ? "You" : shown;
	}

	public static boolean hideServer() {
		return part(StreamerMods.StreamerMode.HIDE_SERVER);
	}

	public static boolean maskChat() {
		return part(StreamerMods.StreamerMode.MASK_CHAT);
	}

	public static boolean hideCoordinates() {
		return part(StreamerMods.StreamerMode.HIDE_COORDS);
	}

	public static boolean hideFriendPopups() {
		return part(StreamerMods.StreamerMode.HIDE_FRIENDS);
	}

	/** Whether the HUD leaves module {@code index} out now (the Coordinates HUD while coordinates are hidden). */
	public static boolean hidesModule(int index) {
		return index == COORDINATES && hideCoordinates();
	}

	/** {@code text} as Streamer Mode shows it ({@code server}: the address you're on, or null); the same string when unchanged. */
	public static String mask(String text, @Nullable String server, boolean chat) {
		boolean hideServer = hideServer();
		boolean any = chat ? maskChat() : hideServer;
		if (!hideServer && !any) {
			return text;
		}
		return StreamerMask.apply(text, hideServer ? server : null, any);
	}

	/** The state, for the 1.8.9 backend's view of it. */
	public static ModuleState state() {
		return Mods.state(INDEX);
	}
}
