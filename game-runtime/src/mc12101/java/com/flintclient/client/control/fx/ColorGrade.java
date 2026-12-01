package com.flintclient.client.control.fx;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.platform.HookGuard;
import com.flintclient.client.mixin.fx.ColorGradeChainAccessor;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EffectInstance;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import org.jspecify.annotations.Nullable;

/**
 * Color Saturation's grading on Minecraft 1.21.1 and 1.19: these have no GPU post passes of the newer kind (1.21.5), so the
 * grading runs as a post chain of their own kind ({@code shaders/post/flint_color_grade.json}: the grade into a swap target,
 * then back onto the main target), the same maths as the newer versions' pass. Called once per world frame from
 * {@code mixin/fx/ColorGradeMixin}, after the world and before the GUI, so menus and HUD keep their colours. Nothing runs (and
 * the chain is let go) while every setting is at its neutral value. If a step throws, the grading is off for the session.
 * Render thread.
 */
public final class ColorGrade {
	private static final HookGuard GUARD = new HookGuard("color grade",
		(path, error) -> FlintClient.LOGGER.warn("Flint: the {} failed; Color Saturation is off for this session", path, error));
	private static boolean enabled;
	private static float hue;
	private static float saturation;
	private static float brightness;
	private static float contrast;
	private static boolean grayscale;
	private static @Nullable PostChain chain;
	private static int chainWidth;
	private static int chainHeight;

	private ColorGrade() {
	}

	/** The grading: hue in degrees (-180 to 180), the others from -1 to 1. All 0 and not grey is no change at all. */
	public static void set(boolean on, float hueDegrees, float saturationAmount, float brightnessAmount, float contrastAmount, boolean grey) {
		enabled = on;
		hue = (float) Math.toRadians(hueDegrees);
		saturation = clamp(saturationAmount);
		brightness = clamp(brightnessAmount);
		contrast = clamp(contrastAmount);
		grayscale = grey;
	}

	static float clamp(float v) {
		return Float.isNaN(v) ? 0 : Math.max(-1, Math.min(1, v));
	}

	/** Whether the settings change anything. */
	public static boolean active() {
		return enabled && (hue != 0 || saturation != 0 || brightness != 0 || contrast != 0 || grayscale);
	}

	public static boolean available() {
		return GUARD.on();
	}

	/** After the world is drawn, before the GUI. */
	public static void afterWorld(RenderTarget main) {
		if (!active() || !GUARD.on()) {
			if (chain != null) {
				release();
			}
			return;
		}
		try {
			apply(main);
		} catch (RuntimeException | LinkageError | java.io.IOException e) {
			GUARD.fail(e);
			release();
		}
	}

	private static void apply(RenderTarget main) throws java.io.IOException {
		Minecraft mc = Minecraft.getInstance();
		PostChain effect = chain;
		if (effect == null) {
			effect = new PostChain(mc.getTextureManager(), mc.getResourceManager(), main,
				net.minecraft.resources.ResourceLocation.tryParse("minecraft:shaders/post/flint_color_grade.json"));
			chain = effect;
			chainWidth = -1;
		}
		if (chainWidth != main.width || chainHeight != main.height) {
			effect.resize(main.width, main.height);
			chainWidth = main.width;
			chainHeight = main.height;
		}
		for (PostPass pass : ((ColorGradeChainAccessor) effect).flint$gradePasses()) {
			EffectInstance program = pass.getEffect();
			program.safeGetUniform("Hue").set(hue);
			program.safeGetUniform("Saturation").set(saturation);
			program.safeGetUniform("Brightness").set(brightness);
			program.safeGetUniform("Contrast").set(contrast);
			program.safeGetUniform("Grayscale").set(grayscale ? 1.0F : 0.0F);
		}
		RenderSystem.disableBlend();
		RenderSystem.disableDepthTest();
		RenderSystem.resetTextureMatrix();
		effect.process(0);
		main.bindWrite(true);
	}

	public static void release() {
		PostChain effect = chain;
		chain = null;
		if (effect != null) {
			try {
				effect.close();
			} catch (RuntimeException e) {
				FlintClient.LOGGER.debug("Flint: closing the color grade chain", e);
			}
		}
	}
}
