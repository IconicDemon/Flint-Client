package com.flintclient.legacy.mixin;

import com.flintclient.client.control.feature.FogPlan;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.FogCustomizer;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.effect.StatusEffect;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fog Customizer: notes the fog 1.8.9's {@code setupFog} sets (linear start and end, exponential density) and, once it is set
 * up, puts the mod's in its place; the fog colour in the open after {@code setupClearColor}. Off: nothing but the notes.
 */
@Mixin(GameRenderer.class)
public abstract class FogMixin {
	@Shadow
	private Minecraft minecraft;
	@Shadow
	private float fogRed;
	@Shadow
	private float fogGreen;
	@Shadow
	private float fogBlue;
	@Unique
	private float flint$start;
	@Unique
	private float flint$end;
	@Unique
	private float flint$density;

	@ModifyArg(method = "setupFog(IF)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GlStateManager;fogStart(F)V"))
	private float flint$noteStart(float start) {
		flint$start = start;
		return start;
	}

	@ModifyArg(method = "setupFog(IF)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GlStateManager;fogEnd(F)V"))
	private float flint$noteEnd(float end) {
		flint$end = end;
		return end;
	}

	@ModifyArg(method = "setupFog(IF)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GlStateManager;fogDensity(F)V"))
	private float flint$noteDensity(float density) {
		flint$density = density;
		return density;
	}

	@Inject(method = "setupFog(IF)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GlStateManager;enableColorMaterial()V"))
	private void flint$fog(int pass, float tickDelta, CallbackInfo ci) {
		if (pass == -1 || !Flint.ready() || !Flint.modules().fogCustomizer.enabled() || minecraft.world == null) {
			return;
		}
		FogCustomizer mod = Flint.modules().fogCustomizer;
		try {
			Entity camera = minecraft.getCamera();
			boolean blind = camera instanceof LivingEntity && ((LivingEntity) camera).hasStatusEffect(StatusEffect.BLINDNESS);
			float[] fog = mod.plan(flint$medium(camera, tickDelta), blind, minecraft.world.dimension.getId(), flint$start, flint$end,
				flint$density);
			if (fog != null) {
				GlStateManager.fogMode(9729);
				GlStateManager.fogStart(fog[0]);
				GlStateManager.fogEnd(fog[1]);
			}
		} catch (RuntimeException e) {
			Flint.fault(mod, e);
		}
	}

	@Inject(method = "setupClearColor(F)V", at = @At("TAIL"))
	private void flint$fogColor(float tickDelta, CallbackInfo ci) {
		if (!Flint.ready() || !Flint.modules().fogCustomizer.enabled() || minecraft.world == null) {
			return;
		}
		FogCustomizer mod = Flint.modules().fogCustomizer;
		try {
			if (mod.overridesColor(flint$medium(minecraft.getCamera(), tickDelta))) {
				int rgb = mod.color.rgb();
				fogRed = ((rgb >> 16) & 255) / 255F;
				fogGreen = ((rgb >> 8) & 255) / 255F;
				fogBlue = (rgb & 255) / 255F;
				GlStateManager.clearColor(fogRed, fogGreen, fogBlue, 0.0F);
			}
		} catch (RuntimeException e) {
			Flint.fault(mod, e);
		}
	}

	@Unique
	private FogPlan.Medium flint$medium(Entity camera, float tickDelta) {
		Block block = net.minecraft.client.render.Camera.getBlockInside(minecraft.world, camera, tickDelta);
		Material material = block.getMaterial();
		return material == Material.WATER ? FogPlan.Medium.WATER : material == Material.LAVA ? FogPlan.Medium.LAVA : FogPlan.Medium.AIR;
	}
}
