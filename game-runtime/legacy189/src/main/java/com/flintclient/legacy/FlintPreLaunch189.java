package com.flintclient.legacy;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/**
 * Before Minecraft 1.8.9 starts: Flint's mod settings and HUD layouts are read on a worker while the game loads, as on every
 * other line ({@code FlintPreLaunch}), so {@link FlintLegacy}'s start-up only takes them (it read them on the game's thread,
 * about a second before the title screen).
 */
public final class FlintPreLaunch189 implements PreLaunchEntrypoint {
	@Override
	public void onPreLaunch() {
		// Work out the launch attestation now (off any hot path) so its verdict is logged early and ready for init.
		try {
			com.flintclient.client.integrity.Integrity.evaluate();
		} catch (RuntimeException | LinkageError e) {
			org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint: couldn't run the launch check ahead of start-up", e);
		}
		try {
			com.flintclient.client.control.ControlState.readAhead(FabricLoader.getInstance().getConfigDir());
		} catch (RuntimeException | LinkageError e) {
			org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint: couldn't start reading the settings ahead; they're read at start-up instead", e);
		}
	}
}
