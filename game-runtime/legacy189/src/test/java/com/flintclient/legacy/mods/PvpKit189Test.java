package com.flintclient.legacy.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.feature.ServerRules;
import com.flintclient.client.control.feature.tiers.TierLists.Ranking;
import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.Tiers189;
import com.flintclient.legacy.module.Setting;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The PvP kit on 1.8.9 (1.0.8): Kill Sounds plays the shared profile's sounds under 1.8.9's names, Tier Tagger's tag carries the
 * same tier the other lines show, and a server's rules switch a 1.8.9 mod off there as on every line.
 */
class PvpKit189Test {
	@AfterEach
	void leaveServer() {
		ServerRules.reset();
	}

	@Test
	void killSoundsPlayTheProfilesSoundsUnder189Names() {
		// The shared defaults (newer Minecraft's ids) are 1.8.9's level-up and orb.
		assertEquals("minecraft:random.levelup", KillSounds.legacyName(PlayerMods.KillSounds.PLAYER.defaultValue()));
		assertEquals("minecraft:random.orb", KillSounds.legacyName(PlayerMods.KillSounds.MELEE.defaultValue()));
		// A 1.8.9 sound picked on 1.8.9 is kept as it is, and saved under its newer name when newer Minecraft has it.
		assertEquals("minecraft:note.pling", KillSounds.legacyName("minecraft:note.pling"));
		assertEquals("minecraft:block.note_block.pling", KillSounds.modern("minecraft:note.pling"));
		assertEquals("minecraft:entity.experience_orb.pickup", KillSounds.modern("minecraft:random.orb"));
		assertNull(KillSounds.modern("minecraft:mob.pig.say"));
		// None is none.
		assertNull(KillSounds.legacyName(""));
		// The menu's pickers name and preview a saved newer id by its 1.8.9 twin; any other id stays.
		assertEquals("minecraft:random.orb", com.flintclient.client.platform.Ids.sound("minecraft:entity.experience_orb.pickup"));
		assertEquals("minecraft:diamond_sword", com.flintclient.client.platform.Ids.sound("minecraft:diamond_sword"));
		assertEquals("", com.flintclient.client.platform.Ids.sound(""));
	}

	@Test
	void killSoundsHonourTheRows189CanKeep() {
		KillSounds mod = new KillSounds();
		assertTrue(mod.honours(PlayerMods.KillSounds.PLAYER));
		assertTrue(mod.honours(PlayerMods.KillSounds.MELEE));
		assertTrue(mod.honours(PlayerMods.KillSounds.PLAYERS_ONLY));
		// 1.8.9's server never says what dealt a hit: no bow, rod or throwable kills.
		assertFalse(mod.honours(PlayerMods.KillSounds.BOW));
		assertFalse(mod.honours(PlayerMods.KillSounds.ROD));
		assertFalse(mod.honours(PlayerMods.KillSounds.THROWABLE));
	}

	@Test
	void tierTagCarriesTheTierAndPictureTheOtherLinesShow() {
		ModuleState state = new ModuleState(ModuleRegistry.get(PlayerMods.TierTagger.ID));
		Map<String, Ranking> rankings = new LinkedHashMap<String, Ranking>();
		rankings.put("sword", new Ranking(3, 0, null, null, 0, false));
		rankings.put("uhc", new Ranking(1, 1, null, null, 0, false));
		// Default gamemode Crystal (vanilla), not ranked there: the highest tier shows (When not ranked), UHC's LT1.
		String tag = TierTagger.prefix(rankings, state);
		assertEquals(Tiers189.tag("LT1", "uhc", 0), tag);
		assertTrue(tag.endsWith("LT1§r§7 | §r"), tag);
		// Gamemode Sword: its HT3.
		state.set(PlayerMods.TierTagger.MODE, PlayerMods.TierTagger.MODE.keys().indexOf("sword"));
		assertTrue(TierTagger.prefix(rankings, state).contains("  HT3§r"));
		// Tier only, picture only.
		state.set(PlayerMods.TierTagger.DISPLAY, 2);
		assertFalse(TierTagger.prefix(rankings, state).contains("  HT3"));
		state.set(PlayerMods.TierTagger.DISPLAY, 1);
		assertFalse(TierTagger.prefix(rankings, state).contains("HT3"));
		// Highest Never, a gamemode they aren't ranked in: nothing.
		state.set(PlayerMods.TierTagger.MODE, PlayerMods.TierTagger.MODE.keys().indexOf("pot"));
		state.set(PlayerMods.TierTagger.HIGHEST, 0);
		assertEquals("", TierTagger.prefix(rankings, state));
	}

	@Test
	void tierTagTakesNoWidthButItsTextAndRoom() {
		String tag = Tiers189.tag("HT2", "sword", 0);
		// Only the room, the tier and the separator are seen: every other character is a formatting code.
		String seen = tag.replaceAll("§.", "");
		assertEquals("  HT2 | ", seen);
		assertEquals("HT2 | ", Tiers189.tag("HT2", "no_such_mode", 0).replaceAll("§.", ""));
	}

	/** What Module.enabled reads (ServerRules.blocked): Camera, a mod 1.8.9 runs, is off on Hypixel and on again elsewhere. */
	@Test
	void aServerThatDisallowsAModKeepsIts189ModOffThere() {
		int camera = ModuleRegistry.indexOf(new Camera().id);
		assertFalse(ServerRules.blocked(camera));
		ServerRules.update(true, false, "mc.hypixel.net:25565", null);
		assertTrue(ServerRules.blocked(camera), "Camera is off on Hypixel");
		assertEquals("Off on Hypixel: its rules don't allow it", ServerRules.reason("camera"));
		assertEquals("Camera is off on Hypixel: its rules don't allow it", ServerRules.notice(i -> i == camera));
		assertNull(ServerRules.notice(i -> i == camera), "named once while it stays on");
		assertFalse(ServerRules.blocked(ModuleRegistry.indexOf(PlayerMods.KillSounds.ID)));
		assertFalse(ServerRules.blocked(ModuleRegistry.indexOf(PlayerMods.TierTagger.ID)));
		// A server without rules of its own, and your own world: on again.
		ServerRules.update(true, false, "minemen.club", null);
		assertFalse(ServerRules.blocked(camera));
		ServerRules.update(true, true, "mc.hypixel.net", null);
		assertFalse(ServerRules.blocked(camera));
	}

	@Test
	void tierTaggerBindsEverySettingOfItsPage() {
		TierTagger mod = new TierTagger();
		for (Object s : PlayerMods.TierTagger.DESCRIPTOR.settings()) {
			if (s == PlayerMods.TierTagger.DESCRIPTOR.modKey() || s == PlayerMods.TierTagger.DESCRIPTOR.modKeyNotify()) {
				continue;
			}
			assertTrue(mod.honours((com.flintclient.client.control.model.SettingDescriptor<?>) s), String.valueOf(s));
		}
		Setting<?> key = mod.bound(PlayerMods.TierTagger.CYCLE);
		assertTrue(key instanceof Setting.Key);
	}
}
