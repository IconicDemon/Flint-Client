package com.flintclient.legacy.mixin.pov;

import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** POV on 1.8.9: the camera state the renderer keeps between frames (fog brightness, FOV, the light map), set for a POV frame. */
@Mixin(GameRenderer.class)
public interface PovGameRendererAccess {
	@Accessor("lightMapDirty")
	void flint$povLightMapDirty(boolean dirty);

	@Accessor("fogBrightness")
	float flint$povFogBrightness();

	@Accessor("fogBrightness")
	void flint$povSetFogBrightness(float v);

	@Accessor("lastFogBrightness")
	float flint$povLastFogBrightness();

	@Accessor("lastFogBrightness")
	void flint$povSetLastFogBrightness(float v);

	@Accessor("fov")
	float flint$povFov();

	@Accessor("fov")
	void flint$povSetFov(float v);

	@Accessor("lastFov")
	float flint$povLastFov();

	@Accessor("lastFov")
	void flint$povSetLastFov(float v);
}
