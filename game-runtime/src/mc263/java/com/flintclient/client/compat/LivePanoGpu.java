package com.flintclient.client.compat;

import com.flintclient.client.mixin.feature.GuiGraphicsStateAccessor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.joml.Matrix3x2f;
import org.jspecify.annotations.Nullable;

/**
 * Minecraft 26.3's side of Flint Live's turning title view: a mesh of textured quads (each with its own four corners, the
 * exact projections of a cube face's points) as one GUI element per face, through the GUI's own textured pipeline, sampled
 * linearly and clamped. No raw GL (26.4 may run on Vulkan) and no pass of its own: it sits in the GUI exactly where the
 * still is blitted. The quads' arrays are the caller's, reused frame to frame (read when the GUI draws, later this frame).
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
		GuiGraphicsExtractor g = (GuiGraphicsExtractor) graphics;
		AbstractTexture tex = Minecraft.getInstance().getTextureManager().getTexture(texture.id());
		TextureSetup setup = TextureSetup.singleTexture(tex.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		Matrix3x2f pose = new Matrix3x2f(g.pose());
		ScreenRectangle bounds = bounds(pose, xy, n);
		if (bounds == null) {
			return;
		}
		((GuiGraphicsStateAccessor) g).flint$guiRenderState().addGuiElement(new Quads(RenderPipelines.GUI_TEXTURED, setup, pose, xy, uv, n, argb, bounds));
	}

	private static @Nullable ScreenRectangle bounds(Matrix3x2f pose, float[] xy, int n) {
		float minX = Float.MAX_VALUE;
		float minY = Float.MAX_VALUE;
		float maxX = -Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;
		for (int i = 0; i < n * 4; i++) {
			float x = xy[2 * i];
			float y = xy[2 * i + 1];
			minX = Math.min(minX, x);
			minY = Math.min(minY, y);
			maxX = Math.max(maxX, x);
			maxY = Math.max(maxY, y);
		}
		// The pose is a scale and a move here (Flint's pixel units): its corners bound the box.
		float ax = pose.m00() * minX + pose.m10() * minY + pose.m20();
		float ay = pose.m01() * minX + pose.m11() * minY + pose.m21();
		float bx = pose.m00() * maxX + pose.m10() * maxY + pose.m20();
		float by = pose.m01() * maxX + pose.m11() * maxY + pose.m21();
		int x0 = (int) Math.floor(Math.min(ax, bx));
		int y0 = (int) Math.floor(Math.min(ay, by));
		int x1 = (int) Math.ceil(Math.max(ax, bx));
		int y1 = (int) Math.ceil(Math.max(ay, by));
		if (x1 <= x0 || y1 <= y0) {
			return null;
		}
		return new ScreenRectangle(x0, y0, x1 - x0, y1 - y0);
	}

	private record Quads(RenderPipeline pipeline, TextureSetup textureSetup, Matrix3x2f pose, float[] xy, float[] uv, int n, int color,
		ScreenRectangle bounds) implements GuiElementRenderState {
		@Override
		public @Nullable ScreenRectangle scissorArea() {
			return null;
		}

		@Override
		public void buildVertices(VertexConsumer consumer) {
			for (int i = 0; i < n * 4; i++) {
				consumer.addVertexWith2DPose(pose, xy[2 * i], xy[2 * i + 1]).setUv(uv[2 * i], uv[2 * i + 1]).setColor(color);
			}
		}
	}
}
