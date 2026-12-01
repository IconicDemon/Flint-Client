package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.WeatherChanger;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Weather Changer: the rain and snow columns in its colour (white is Minecraft's own). */
@Mixin(GameRenderer.class)
public abstract class WeatherRainMixin {
	@Redirect(method = "renderSnowAndRain(F)V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/vertex/BufferBuilder;color(FFFF)Lnet/minecraft/client/render/vertex/BufferBuilder;"))
	private BufferBuilder flint$rainColor(BufferBuilder buffer, float r, float g, float b, float a) {
		if (Flint.ready() && Flint.modules().weatherChanger.enabled()) {
			WeatherChanger w = Flint.modules().weatherChanger;
			return buffer.color(w.tint(0, r), w.tint(1, g), w.tint(2, b), a);
		}
		return buffer.color(r, g, b, a);
	}
}
