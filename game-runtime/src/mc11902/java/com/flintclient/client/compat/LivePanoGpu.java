package com.flintclient.client.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;

/**
 * Minecraft 1.19.2's side (1.19's too, through its overlay) of Flint Live's turning title view: a mesh of textured quads (each
 * with its own four corners, the exact projections of a cube face's points) in one buffer and one draw call, as
 * {@code GraphicsBridge.blitColumns} draws its columns. 1.19.2 has no Panorama Speed option (1.19.4 added it): the game's
 * own speed, 1.
 */
public final class LivePanoGpu {
	private LivePanoGpu() {
	}

	/** 1.19.x has no Panorama Speed: the title turns at the game's own speed. */
	public static double panoramaSpeed() {
		return 1.0;
	}

	/**
	 * Draws {@code n} quads of {@code texture}: corners (top left, bottom left, bottom right, top right) at {@code xy} (pairs, in
	 * the current pose's units) with texture coordinates {@code uv} (0..1), tinted {@code argb}.
	 */
	public static void quads(Object graphics, com.flintclient.client.platform.Texture texture, float[] xy, float[] uv, int n, int argb) {
		if (n <= 0) {
			return;
		}
		GuiGraphics g = (GuiGraphics) graphics;
		// Whatever the GUI has batched so far is drawn first (it lies under the background's veil and falls, never over them).
		g.flush();
		float[] shaderColor = RenderSystem.getShaderColor();
		float r = shaderColor[0];
		float gr = shaderColor[1];
		float b = shaderColor[2];
		float a = shaderColor[3];
		RenderSystem.setShaderColor(r * (argb >> 16 & 0xFF) / 255.0F, gr * (argb >> 8 & 0xFF) / 255.0F, b * (argb & 0xFF) / 255.0F,
			a * (argb >>> 24) / 255.0F);
		RenderSystem.setShaderTexture(0, texture.id());
		RenderSystem.setShader(GameRenderer::getPositionTexShader);
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		RenderSystem.disableDepthTest();
		com.mojang.math.Matrix4f pose = g.pose().last().pose();
		BufferBuilder buffer = Tesselator.getInstance().getBuilder();
		buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
		for (int i = 0; i < n * 4; i++) {
			buffer.vertex(pose, xy[2 * i], xy[2 * i + 1], 0).uv(uv[2 * i], uv[2 * i + 1]).endVertex();
		}
		BufferUploader.drawWithShader(buffer.end());
		RenderSystem.defaultBlendFunc();
		RenderSystem.disableBlend();
		RenderSystem.enableDepthTest();
		RenderSystem.setShaderColor(r, gr, b, a);
	}
}
