package com.flintclient.client.control.platform;

import com.flintclient.client.control.feature.HypixelStats;
import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.MoreMods.Hypixel;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/**
 * The Hypixel module's Player stats on names (nametags and the player list): the stats line before the name, gold, while the
 * module and its stats are on, a key is given and you are on Hypixel ({@link HypixelStats} looks them up). Render thread;
 * fault-isolated.
 */
public final class Mc263HypixelStats {
	private static final int MODULE = Mods.index(Hypixel.ID);
	private static final HookGuard GUARD = new HookGuard("Hypixel stats",
		(path, error) -> com.flintclient.client.FlintClient.LOGGER.warn("Flint: the {} failed; they're off for this session", path, error));

	private Mc263HypixelStats() {
	}

	/** {@code name} with {@code player}'s stats before it, for a nametag ({@code tab} false) or the player list. */
	public static Component withStats(UUID player, Component name, boolean tab) {
		if (!GUARD.on() || !Mods.on(MODULE)) {
			return name;
		}
		try {
			ModuleState s = Mods.state(MODULE);
			if (!s.bool(Hypixel.STATS) || !s.bool(tab ? Hypixel.STATS_TAB : Hypixel.STATS_NAMETAGS) || !Mc263MoreMods.onHypixel()) {
				return name;
			}
			HypixelStats.Stats stats = HypixelStats.get(player, s.text(Hypixel.API_KEY));
			if (stats == null) {
				return name;
			}
			String line = HypixelStats.line(stats, s.bool(Hypixel.STATS_LEVEL), s.bool(Hypixel.STATS_BEDWARS), s.bool(Hypixel.STATS_SKYWARS),
				s.bool(Hypixel.STATS_DUELS));
			if (line.isEmpty()) {
				return name;
			}
			return Component.empty().append(Component.literal(line).withStyle(ChatFormatting.GOLD))
				.append(Component.literal(" | ").withStyle(ChatFormatting.GRAY)).append(name);
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			return name;
		}
	}
}
