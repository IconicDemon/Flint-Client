/*
 * Based on TierTagger (https://github.com/mctiers-dev/TierTagger), Copyright (c) 2025 MCTiers, mctiers.com.
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.tiers.TierLists;
import com.flintclient.client.control.feature.tiers.TierLists.Highest;
import com.flintclient.client.control.feature.tiers.TierLists.Named;
import com.flintclient.client.control.feature.tiers.TierLists.Ranking;
import com.flintclient.client.control.feature.tiers.TierLists.TierList;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.OptionSetting;
import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.Tiers189;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import com.flintclient.legacy.shared.Shared;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Tier Tagger on 1.8.9, as on every line: a player's tier ("HT3", with its gamemode's icon) before their name on nametags and in
 * the player list, from the same tier lists ({@link TierLists}: MCTiers or SubTiers, by online-mode UUID, looked up once each
 * off the game's thread, at most a few at a time, failures asked again after a minute); the key that cycles the gamemode. A
 * name is never held up: until the list answers, it is drawn as it is. 1.8.9's text can't hold colours of its own or
 * pictures, so the tag rides in the name as a marked run {@link Tiers189} draws in its colour, with the gamemode's picture.
 */
public final class TierTagger extends Module {
	public final Setting.Choice list = option(PlayerMods.TierTagger.LIST);
	public final Setting.Choice mode = option(PlayerMods.TierTagger.MODE);
	public final Setting.Choice subMode = option(PlayerMods.TierTagger.SUB_MODE);
	public final Setting.Choice highest = option(PlayerMods.TierTagger.HIGHEST);
	public final Setting.Key cycle = key(PlayerMods.TierTagger.CYCLE);
	public final Setting.Choice display = option(PlayerMods.TierTagger.DISPLAY);
	public final Setting.Bool nametag = bool(PlayerMods.TierTagger.NAMETAG);
	public final Setting.Bool playerList = bool(PlayerMods.TierTagger.PLAYER_LIST);
	public final Setting.Bool retired = bool(PlayerMods.TierTagger.RETIRED);
	private final Setting.Color[] colors = new Setting.Color[PlayerMods.TierTagger.COLORS.length];
	public final Setting.Color retiredColor;

	/** Each player's tag as last worked out, for the rankings and settings it came from (names ask every frame). */
	private static final class Cached {
		final Optional<Map<String, Ranking>> rankings;
		final ModuleState state;
		final int revision;
		final String prefix;

		Cached(Optional<Map<String, Ranking>> rankings, ModuleState state, int revision, String prefix) {
			this.rankings = rankings;
			this.state = state;
			this.revision = revision;
			this.prefix = prefix;
		}
	}

	private static final int MAX_TAGS = 1024;
	private final Map<UUID, Cached> tags = new HashMap<UUID, Cached>();
	private boolean cycleWas;

	public TierTagger() {
		super(PlayerMods.TierTagger.ID, "tiertagger");
		for (int i = 0; i < colors.length; i++) {
			colors[i] = color(PlayerMods.TierTagger.COLORS[i]);
		}
		retiredColor = color(PlayerMods.TierTagger.RETIRED_COLOR);
	}

	@Override
	protected void onDisable() {
		tags.clear();
		cycleWas = false;
	}

	/** Each client tick while it's on: the tier list in use, and the cycle key (only while playing, nothing on screen). */
	@Override
	public void tick() {
		ModuleState state = state();
		TierLists.use(TierList.values()[Math.max(0, Math.min(TierList.values().length - 1, state.option(PlayerMods.TierTagger.LIST)))]);
		Minecraft mc = Minecraft.getInstance();
		int code = cycle.code();
		boolean down = mc.player != null && mc.screen == null && code != 0 && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
		if (down && !cycleWas) {
			cycle(state, mc);
		}
		cycleWas = down;
	}

	private void cycle(ModuleState state, Minecraft mc) {
		OptionSetting setting = modeSetting(state);
		int next = (state.option(setting) + 1) % setting.size();
		if (state.set(setting, next)) {
			Shared.settings().recordChange(id);
		}
		mc.gui.setOverlayMessage("Displayed gamemode: §f" + setting.labels().get(next), false);
	}

	private static OptionSetting modeSetting(ModuleState state) {
		return state.option(PlayerMods.TierTagger.LIST) == 1 ? PlayerMods.TierTagger.SUB_MODE : PlayerMods.TierTagger.MODE;
	}

	/**
	 * The tag before {@code player}'s name on a nametag ({@code tab} false) or in the player list: the marked tier run and a grey
	 * " | ", or "" while it's off there, the player is unknown to the list (or not looked up yet) or unranked.
	 */
	public String prefix(UUID player, boolean tab) {
		if (player == null || !enabled() || !(tab ? playerList : nametag).on()) {
			return "";
		}
		Optional<Map<String, Ranking>> rankings = TierLists.rankings(player);
		if (!rankings.isPresent()) {
			return "";
		}
		ModuleState state = state();
		Cached cached = tags.get(player);
		if (cached != null && cached.rankings == rankings && cached.state == state && cached.revision == state.revision()) {
			return cached.prefix;
		}
		String prefix = prefix(rankings.get(), state);
		if (tags.size() >= MAX_TAGS) {
			tags.clear();
		}
		tags.put(player, new Cached(rankings, state, state.revision(), prefix));
		return prefix;
	}

	/** The tag for {@code rankings} as the settings are now (shared with the other lines: TierLists picks the ranking). */
	static String prefix(Map<String, Ranking> rankings, ModuleState state) {
		Map<String, Ranking> shown = rankings;
		if (!state.bool(PlayerMods.TierTagger.RETIRED)) {
			shown = new HashMap<String, Ranking>(shown);
			shown.values().removeIf(Ranking::retired);
		}
		OptionSetting modes = modeSetting(state);
		Highest highest = Highest.values()[Math.max(0, Math.min(Highest.values().length - 1, state.option(PlayerMods.TierTagger.HIGHEST)))];
		Optional<Named> named = TierLists.shown(shown, modes.keys().get(state.option(modes)), highest);
		if (!named.isPresent()) {
			return "";
		}
		return Tiers189.tag(TierLists.label(named.get().ranking()), named.get().mode(), state.option(PlayerMods.TierTagger.DISPLAY));
	}

	/** The colour of tier {@code label} ("HT3"; a retired peak "RHT2" in the retired colour), as set on this card. */
	public int tierColor(String label) {
		if (label.startsWith("R")) {
			return retiredColor.rgb();
		}
		for (int i = 0; i < Tiers189.TIERS.length; i++) {
			if (Tiers189.TIERS[i].equals(label)) {
				return colors[i].rgb();
			}
		}
		return 0xD3D3D3;
	}
}
