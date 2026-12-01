package com.flintclient.legacy.mods;

import com.flintclient.legacy.module.HudBackend;

/**
 * The server you are on ("Singleplayer" in your own world) and, with its setting, how long you have been on it (the shared world clock the client tick feeds): the 1.8.9 backend of the shared module, drawn by the shared HUD as on every line (its view reads
 * {@code platform.HudData}).
 */
public final class ServerAddress extends HudBackend {
	public ServerAddress() {
		super("server_address", "serveraddress");
	}
}
