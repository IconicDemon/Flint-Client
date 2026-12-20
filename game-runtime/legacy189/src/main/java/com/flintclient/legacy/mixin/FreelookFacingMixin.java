package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.Freelook;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Freelook: nametags (and other camera-facing things) face the freelook camera, not the way you face. */
@Mixin(EntityRenderDispatcher.class)
public abstract class FreelookFacingMixin {
	@Shadow
	public float cameraYaw;
	@Shadow
	public float cameraPitch;

	@Inject(method = "prepare", at = @At("RETURN"))
	private void flint$freelookFacing(World world, TextRenderer font, Entity camera, Entity target, GameOptions options, float tickDelta,
		CallbackInfo ci) {
		if (Freelook.active()) {
			cameraYaw = Freelook.qaYaw() + (options.perspective == 2 ? 180.0F : 0.0F);
			cameraPitch = Freelook.cameraPitch();
		}
	}
}
