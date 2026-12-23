package com.flintclient.client.control.feature;

/**
 * 1.21.1, 1.19.2 and 1.19 (this overlay and those built on it): Minecraft's {@code RenderStateShard.TextureStateShard} calls
 * {@code AbstractTexture.setFilter(false, false)} on the cape texture at every draw, so capes are magnified nearest whatever
 * Flint set; a still HD cape is not uploaded doubled ({@link CapeSampling#doubles}): it would look the same in four times the
 * memory. The shared file (src/client) is the rule everywhere else.
 */
public final class CapeMagnification {
	/** Cape textures are magnified as Flint sampled them (true), or always nearest by Minecraft (false). */
	public static final boolean AS_SAMPLED = false;

	private CapeMagnification() {
	}
}
