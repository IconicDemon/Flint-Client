package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Camera: 1.8.9 places the third-person camera {@code oldCamPos + (newCamPos - oldCamPos) * tickDelta} blocks back (4, unless
 * debug camera), then pulls it in where a block is in the way. With the mod on, both read the mod's distance; while Freelook eases
 * in or out, the camera is pulled toward the head (Freelook.distance).
 */
@Mixin(GameRenderer.class)
public abstract class CameraMixin {
	@Shadow
	private Minecraft minecraft;

	@Redirect(method = "transformCamera(F)V", at = @At(value = "FIELD", target = "Lnet/minecraft/client/render/GameRenderer;newCamPos:F",
		opcode = org.objectweb.asm.Opcodes.GETFIELD))
	private float flint$newDistance(GameRenderer self) {
		return com.flintclient.legacy.mods.Freelook.distance(Flint.ready() && Flint.modules().camera.applies(minecraft) ? Flint.modules().camera.distance()
			: ((CameraMixin) (Object) self).flint$own(true));
	}

	@Redirect(method = "transformCamera(F)V", at = @At(value = "FIELD", target = "Lnet/minecraft/client/render/GameRenderer;oldCamPos:F",
		opcode = org.objectweb.asm.Opcodes.GETFIELD))
	private float flint$oldDistance(GameRenderer self) {
		return com.flintclient.legacy.mods.Freelook.distance(Flint.ready() && Flint.modules().camera.applies(minecraft) ? Flint.modules().camera.distance()
			: ((CameraMixin) (Object) self).flint$own(false));
	}

	@Shadow
	private float newCamPos;
	@Shadow
	private float oldCamPos;

	@org.spongepowered.asm.mixin.Unique
	private float flint$own(boolean next) {
		return next ? newCamPos : oldCamPos;
	}
}
