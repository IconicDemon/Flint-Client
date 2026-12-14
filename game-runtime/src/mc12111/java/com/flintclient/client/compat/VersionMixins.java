package com.flintclient.client.compat;

/**
 * The shared hooks (flintclient.client.mixins.json) this Minecraft line replaces with hooks of its own, listed in its version
 * mixin json: {@link com.flintclient.client.FlintMixinPlugin} leaves those shared ones out. This line uses every shared hook.
 * Read while mixins load: no Minecraft class here.
 */
public final class VersionMixins {
	private VersionMixins() {
	}

	public static boolean replaced(String mixinClassName) {
		return false;
	}
}
