package com.flintclient.client.control.feature;

/**
 * How this line's Minecraft magnifies a Store cape's texture up close. Shared: as Flint samples it ({@link CapeSampling}: HD
 * art linear, pixel art nearest), so a still HD cape is uploaded {@link CapeSampling#doubled doubled} to keep its edges crisp.
 * A line whose entity render types reset every cape texture to nearest at each draw replaces this file in its overlay
 * (src/mc12101: 1.21.1, 1.19.2 and 1.19, whose {@code RenderStateShard.TextureStateShard} calls {@code setFilter(false, false)}):
 * doubling would change nothing there but take four times the texture memory.
 */
public final class CapeMagnification {
	/** Cape textures are magnified as Flint sampled them (true), or always nearest by Minecraft (false). */
	public static final boolean AS_SAMPLED = true;

	private CapeMagnification() {
	}
}
