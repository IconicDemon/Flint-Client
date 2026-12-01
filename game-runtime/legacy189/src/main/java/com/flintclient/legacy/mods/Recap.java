package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.mods.ClipMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;

/**
 * Recap on 1.8.9, the shared card's backend: while it is on, the last moments of play are kept (the frame grab before each buffer
 * swap, {@code recap.RecapGrab189}, into the shared clips engine's rolling buffer, with the game's sound); the Save clip key (F8,
 * also in Minecraft's Controls under Flint Client, kept in step with the card's setting) keeps them as a clip. Every other
 * setting (length, resolution, frame rate, quality, encoder, sound, notice, export folder) is the card's shared one, handed to the
 * engine by the shared UI ({@code control.recap.Recaps.sync}, {@code recap.Recap189}).
 */
public final class Recap extends Module {
	public final Setting.Key saveKey = key(ClipMods.Recap.SAVE_KEY);

	public Recap() {
		super(ClipMods.Recap.ID, ClipMods.Recap.ID);
		for (SettingDescriptor<?> s : descriptor.settings()) {
			if (s != ClipMods.Recap.SAVE_KEY) {
				reads(s);
			}
		}
	}
}
