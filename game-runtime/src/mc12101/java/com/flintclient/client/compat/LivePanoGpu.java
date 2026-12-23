package com.flintclient.client.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;

/**
 * Minecraft 1.21.1's side of Flint Live's turning title view: a mesh of textured quads (each with its own four corners, the
 * exact projections of a cube face's points) in one buffer and one draw call, as {@code GraphicsBridge.blitColumns} draws its
 * columns: the GUI's own position-texture shader, the texture's own linear filter, the shader colour and blend put back after.
 */
public final class LivePanoGpu {
	private LivePanoGpu() {
	}

	/** The game's Panorama Speed (Accessibility settings): 1 by default, 0 stops Minecraft's own panorama. */
	public static double panoramaSpeed() {
		Minecraft minecraft = Minecraft.getInstance();
		return minecraft.options == null ? 1.0 : minecraft.options.panoramaSpeed().get();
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
		Matrix4f pose = g.pose().last().pose();
		BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
		for (int i = 0; i < n * 4; i++) {
			buffer.addVertex(pose, xy[2 * i], xy[2 * i + 1], 0).setUv(uv[2 * i], uv[2 * i + 1]);
		}
		BufferUploader.drawWithShader(buffer.buildOrThrow());
		RenderSystem.defaultBlendFunc();
		RenderSystem.disableBlend();
		RenderSystem.enableDepthTest();
		RenderSystem.setShaderColor(r, gr, b, a);
	}
}
