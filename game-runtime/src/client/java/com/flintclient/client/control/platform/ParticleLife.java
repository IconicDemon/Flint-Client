package com.flintclient.client.control.platform;

/** What Flint keeps on each particle (mixin.feature.ParticleLifeMixin): whether its kind fades out, and how much life it has left. */
public interface ParticleLife {
	boolean flint$fades();

	void flint$setFades(boolean fades);

	/** The share of its life left (1 just made, 0 gone). */
	float flint$lifeLeft();
}
