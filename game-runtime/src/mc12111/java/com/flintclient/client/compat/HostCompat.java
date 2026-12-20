package com.flintclient.client.compat;

import net.minecraft.client.server.IntegratedServer;

/**
 * Host with friends' per-version calls (platform.WorldHost): opening the player's world to other players on a port, guests
 * without commands, and closing it again. 26.1, 1.21.x and 1.19.x: Open to LAN's call; these can't close a world again (WorldHost closes it by hand).
 */
public final class HostCompat {
	private HostCompat() {
	}
	public static boolean publish(IntegratedServer server, int port) {
		return server.publishServer(server.getDefaultGameType(), false, port);
	}

	/** False: no unpublish before 26.2 (WorldHost closes the port by hand). */
	public static boolean unpublish(IntegratedServer server) {
		return false;
	}
}