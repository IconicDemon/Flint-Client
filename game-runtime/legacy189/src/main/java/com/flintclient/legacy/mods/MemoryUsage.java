package com.flintclient.legacy.mods;

import com.flintclient.legacy.module.HudBackend;

/**
 * Java's memory in use against the most it may use (read from the Java runtime, the same on every line): the 1.8.9 backend of the shared module, drawn by the shared HUD as on every line (its view reads
 * {@code platform.HudData}).
 */
public final class MemoryUsage extends HudBackend {
	public MemoryUsage() {
		super("memory_usage", "systemresources");
	}
}
