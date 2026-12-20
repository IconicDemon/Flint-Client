package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.texture.Texture;
import net.minecraft.client.render.texture.TextureAtlas;
import org.lwjgl.opengl.GL11;

/**
 * Visual Polish on Minecraft 1.8.9 (the rules: {@link com.flintclient.client.control.fx.VisualPolish}): sharp textures at a
 * slant is the block atlas texture's own anisotropy (OpenGL's GL_TEXTURE_MAX_ANISOTROPY), the filtering OptiFine's Anisotropic
 * Filtering sets. Minecraft's filter calls never touch it. Set before a frame only when it changed or the atlas is a new
 * texture (a resource reload); off, it goes back to 1 (none). Render thread only.
 */
public final class VisualPolish extends Module {
	private static final int MAX_ANISOTROPY = 0x84FE;
	private static final int MAX_ANISOTROPY_LIMIT = 0x84FF;
	public final Setting.Bool sharp = bool(VisualMods.VisualPolish.SHARP);
	public final Setting.Choice sharpness = option(VisualMods.VisualPolish.SHARPNESS);
	public final Setting.Bool crisp = bool(VisualMods.VisualPolish.CRISP);
	public final Setting.Bool clarity = bool(VisualMods.VisualPolish.CLARITY);
	public final Setting.Int clarityStrength = integer(VisualMods.VisualPolish.CLARITY_STRENGTH);
	public final Setting.Bool antiAliasing = bool(VisualMods.VisualPolish.ANTI_ALIASING);
	public final Setting.Choice renderQuality = option(VisualMods.VisualPolish.RENDER_QUALITY);
	public final Setting.Bool pacing = bool(VisualMods.VisualPolish.PACING);
	/** Render quality's fixed scales, in the option's order (index 0 is Auto). */
	private static final float[] SCALES = {0F, 1.25F, 1.5F, 2F};
	private final com.flintclient.client.control.fx.AutoScale auto = new com.flintclient.client.control.fx.AutoScale();
	private boolean wasAuto;
	private float scale = 1F;
	/** The graphics card's limit (0: not asked yet, 1: none). */
	private float limit;
	/** The atlas texture set last (-1: none) and the anisotropy set on it. */
	private int atlas = -1;
	private int applied = 1;
	/** The mipmap bias set on it (Crisper distance). */
	private float bias;

	public VisualPolish() {
		super(VisualMods.VisualPolish.ID, "visualpolish");
	}

	/** Clarity's amount now, 0..1 (0: off): the whole frame sharpened ({@link ClarityGl189}). */
	public float clarityAmount() {
		return enabled() && clarity.on() ? Math.max(0, Math.min(100, clarityStrength.value())) / 100F : 0;
	}

	/** Whether Anti-aliasing is on now (the same pass as Clarity smooths geometric edges; not needed on a supersampled world). */
	public boolean antiAliasing() {
		return enabled() && antiAliasing.on() && renderScale() <= 1F;
	}

	/** Render quality's scale now (1: native; {@link SuperSample189}). */
	public float renderScale() {
		return enabled() ? scale : 1F;
	}

	/** Whether Visual Polish draws the world larger at all now (on, Auto or a fixed scale); off frees the 2x target. */
	public boolean renderScaleWanted() {
		return enabled();
	}

	/**
	 * Before each drawn world frame ({@link SuperSample189}): this frame's scale. Auto follows the frame rate ({@code frameNanos}
	 * since the last world frame, {@code gpuNanos} the card's last world pass) against the Max Framerate, or the display's
	 * refresh up to 144 when it is unlimited; the card shows it live ("Auto 1.5x").
	 */
	public float frameScale(long now, long frameNanos, long gpuNanos, int targetFps, float yaw, float pitch) {
		int index = Math.max(0, Math.min(SCALES.length - 1, renderQuality.index()));
		boolean isAuto = enabled() && index == 0;
		if (isAuto && !wasAuto) {
			auto.reset();
		}
		wasAuto = isAuto;
		scale = !enabled() ? 1F : isAuto ? auto.update(now, frameNanos, targetFps, gpuNanos, yaw, pitch) : SCALES[index];
		com.flintclient.client.control.fx.VisualPolish.reportScale(isAuto, scale);
		return scale;
	}

	/**
	 * Whether the frame cap waits evenly now (Even frame pacing, {@code FramePacing189Mixin}): its own switch, on by default,
	 * whether Visual Polish is on or not (a precise frame cap is not a look; the rules: the shared VisualPolish).
	 */
	public boolean evenPacing() {
		return pacing.on();
	}

	/** Whether Render quality Auto is on now (Visual Polish on, Auto chosen): only then are the frame rate to keep and the card's timing asked for. */
	public boolean autoQuality() {
		return enabled() && renderQuality.index() <= 0;
	}

	/** The scale Render quality draws at next: Auto's coming change (its target made ahead), else the scale now. */
	public float upcomingScale() {
		return enabled() && wasAuto ? auto.upcoming() : renderScale();
	}

	/** The anisotropy wanted now (1: off). */
	public int wanted() {
		return enabled() && sharp.on() ? com.flintclient.client.control.fx.VisualPolish.levelOf(sharpness.index()) : 1;
	}

	/** Before a frame: brings the block atlas's anisotropy up to date (nothing to do on almost every frame). */
	public void frame(Minecraft mc) {
		if (mc.getTextureManager() == null) {
			return;
		}
		Texture texture = mc.getTextureManager().get(TextureAtlas.BLOCKS_LOCATION);
		if (texture == null) {
			return;
		}
		int wanted = wanted();
		int id = texture.getGlId();
		float wantBias = enabled() && crisp.on() ? com.flintclient.client.control.fx.VisualPolish.CRISP_BIAS : 0;
		// Render quality: the same mip levels as at the window's size (log2 of the scale), so the resolve has no extra detail to alias.
		float scale = renderScale();
		if (scale > 1F) {
			wantBias += (float) (Math.log(scale) / Math.log(2));
		}
		if (id == atlas && wanted == applied && wantBias == bias) {
			return;
		}
		if (limit == 0) {
			limit = org.lwjgl.opengl.GLContext.getCapabilities().GL_EXT_texture_filter_anisotropic ? Math.max(1, GL11.glGetFloat(MAX_ANISOTROPY_LIMIT)) : 1;
		}
		atlas = id;
		applied = wanted;
		if (limit >= 2) {
			net.minecraft.client.render.platform.GlStateManager.bindTexture(id);
			GL11.glTexParameterf(GL11.GL_TEXTURE_2D, MAX_ANISOTROPY, com.flintclient.client.control.fx.VisualPolish.clamp(wanted, limit));
		}
		// Crisper distance: the atlas's mipmap bias (a sharper texture level a little sooner; 0 puts Minecraft's back).
		bias = wantBias;
		net.minecraft.client.render.platform.GlStateManager.bindTexture(id);
		GL11.glTexParameterf(GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL14.GL_TEXTURE_LOD_BIAS, wantBias);
	}
}
