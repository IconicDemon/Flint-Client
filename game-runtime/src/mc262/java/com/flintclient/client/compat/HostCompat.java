package com.flintclient.client.compat;

import net.minecraft.client.server.IntegratedServer;

/**
 * Host with friends' per-version calls (platform.WorldHost): opening the player's world to other players on a port, guests
 * without commands, and closing it again. 26.2: the multiplayer scope (LAN) with the game mode, and Minecraft's own unpublish.
 */
public final class HostCompat {
	private HostCompat() {
	}
	public static boolean publish(IntegratedServer server, int port) {
		return server.publishServer(net.minecraft.server.MinecraftServer.MultiplayerScope.LAN, server.getDefaultGameType(), false, port);
	}

	/** Closes it as World Options' Off does (other players leave, the port closes); true when done. */
	public static boolean unpublish(IntegratedServer server) {
		return server.unpublishServer();
	}
}