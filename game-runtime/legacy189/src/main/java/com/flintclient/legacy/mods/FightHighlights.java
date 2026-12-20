package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.mods.TrainingMods;
import com.flintclient.legacy.module.Module;

/**
 * Fight Highlights on 1.8.9, the shared card's backend: the shared {@code control.recap.AutoHighlights} hears the shared fight log
 * (fed by {@code Combat}, as on every line) and has Recap keep a fight worth keeping; every setting is the card's shared one.
 */
public final class FightHighlights extends Module {
	public FightHighlights() {
		super(TrainingMods.FightHighlights.ID, TrainingMods.FightHighlights.ID);
		for (SettingDescriptor<?> s : descriptor.settings()) {
			reads(s);
		}
	}
}
