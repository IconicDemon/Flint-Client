package com.flintclient.legacy.mods;

import com.flintclient.legacy.module.HudBackend;

/**
 * The server's ticks per second, measured by the shared {@code ServerTicks} from the game time the server sends about once a
 * second ({@code ClientPlayNetworkHandlerMixin}), as on every line; the shared view shows it. The 1.8.9 backend of TPS.
 */
public final class Tps extends HudBackend {
	public Tps() {
		super("tps", "tps");
	}
}
