package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Chunk Borders: drawn in the world after the translucent blocks, before the hand (where Waypoints draws its blocks). */
@Mixin(GameRenderer.class)
public abstract class ChunkBordersMixin {
	@Inject(method = "render(IFJ)V", at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiler/Profiler;swap(Ljava/lang/String;)V",
		args = "ldc=hand"))
	private void flint$chunkBorders(int pass, float tickDelta, long limit, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().chunkBorders.enabled()) {
			try {
				Flint.modules().chunkBorders.draw(tickDelta);
			} catch (RuntimeException e) {
				Flint.fault(Flint.modules().chunkBorders, e);
			}
		}
	}
}
