package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.mods.TrainingMods;
import com.flintclient.legacy.module.Module;

/**
 * Fight Progress on 1.8.9, the shared card's backend: the shared fight log (fed by {@code Combat}, as on every line) hands each
 * finished fight to the shared {@code FightHistory}, and the shared settings page shows the trend; every setting is the card's
 * shared one.
 */
public final class FightProgress extends Module {
	public FightProgress() {
		super(TrainingMods.FightProgress.ID, TrainingMods.FightProgress.ID);
		for (SettingDescriptor<?> s : descriptor.settings()) {
			reads(s);
		}
	}
}
