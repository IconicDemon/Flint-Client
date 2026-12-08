package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.MusicMods;
import com.flintclient.legacy.module.Module;

/**
 * Winter Music on 1.8.9: its card and settings in the shared menu. The music itself is {@code WinterMusic189} (the shared
 * {@code season.music.WinterMusic} reads this module's state, as on every line).
 */
public final class WinterMusicMod extends Module {
	public WinterMusicMod() {
		super(MusicMods.WinterMusic.ID, "winter_music");
		reads(MusicMods.WinterMusic.VOLUME, MusicMods.WinterMusic.TRACK);
	}
}
