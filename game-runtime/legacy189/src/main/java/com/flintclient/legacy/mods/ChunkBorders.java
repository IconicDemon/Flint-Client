package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.entity.Entity;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * Chunk Borders on 1.8.9: the 16 by 16 chunk you stand in, as F3+G draws it on newer Minecraft: the grid across its four walls
 * (level lines over 32 blocks above and below you), the inner corners of your chunk and the outer corners of the chunks around it,
 * each with its colour and thickness. Drawn in the world after the translucent blocks, before the hand; the toggle key shows and
 * hides it (None: shown whenever the mod is on).
 */
public final class ChunkBorders extends Module {
	public final Setting.Key toggle = key(VisualMods.ChunkBorders.TOGGLE_KEY);
	public final Setting.Bool grid = bool(VisualMods.ChunkBorders.GRID);
	public final Setting.Int gridSize = integer(VisualMods.ChunkBorders.GRID_SIZE);
	public final Setting.Int gridThickness = integer(VisualMods.ChunkBorders.GRID_THICKNESS);
	public final Setting.Color gridColor = color(VisualMods.ChunkBorders.GRID_COLOR);
	public final Setting.Bool inner = bool(VisualMods.ChunkBorders.INNER);
	public final Setting.Int innerThickness = integer(VisualMods.ChunkBorders.INNER_THICKNESS);
	public final Setting.Color innerColor = color(VisualMods.ChunkBorders.INNER_COLOR);
	public final Setting.Bool outer = bool(VisualMods.ChunkBorders.OUTER);
	public final Setting.Int outerThickness = integer(VisualMods.ChunkBorders.OUTER_THICKNESS);
	public final Setting.Color outerColor = color(VisualMods.ChunkBorders.OUTER_COLOR);
	private boolean hidden;
	private boolean toggleWas;

	public ChunkBorders() {
		super(VisualMods.ChunkBorders.ID, "chunk_borders");
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		int code = toggle.code();
		boolean down = mc.screen == null && code != 0 && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
		if (down && !toggleWas) {
			hidden = !hidden;
		}
		toggleWas = down;
	}

	/** In the world, the camera's matrices set (from the render pass, before the hand). */
	public void draw(float tickDelta) {
		Minecraft mc = Minecraft.getInstance();
		Entity camera = mc.getCamera();
		if (camera == null || mc.world == null || hidden && toggle.code() != 0) {
			return;
		}
		double cx = camera.prevX + (camera.x - camera.prevX) * tickDelta;
		double cy = camera.prevY + (camera.y - camera.prevY) * tickDelta;
		double cz = camera.prevZ + (camera.z - camera.prevZ) * tickDelta;
		double x0 = Math.floor(camera.x / 16) * 16 - cx;
		double z0 = Math.floor(camera.z / 16) * 16 - cz;
		double bottom = -cy;
		double top = 256 - cy;
		GlStateManager.enableBlend();
		GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
		GlStateManager.disableTexture();
		GlStateManager.disableLighting();
		GlStateManager.disableAlphaTest();
		GlStateManager.depthMask(false);
		Tesselator tesselator = Tesselator.getInstance();
		BufferBuilder buffer = tesselator.getBuffer();
		try {
			if (outer.on()) {
				GL11.glLineWidth(outerThickness.value());
				buffer.begin(GL11.GL_LINES, DefaultVertexFormat.POSITION_COLOR);
				int rgb = outerColor.rgb();
				for (int i = -16; i <= 32; i += 16) {
					for (int j = -16; j <= 32; j += 16) {
						if ((i == 0 || i == 16) && (j == 0 || j == 16)) {
							continue;
						}
						line(buffer, x0 + i, bottom, z0 + j, x0 + i, top, z0 + j, rgb);
					}
				}
				tesselator.end();
			}
			if (inner.on()) {
				GL11.glLineWidth(innerThickness.value());
				buffer.begin(GL11.GL_LINES, DefaultVertexFormat.POSITION_COLOR);
				int rgb = innerColor.rgb();
				for (int i = 0; i <= 16; i += 16) {
					for (int j = 0; j <= 16; j += 16) {
						line(buffer, x0 + i, bottom, z0 + j, x0 + i, top, z0 + j, rgb);
					}
				}
				tesselator.end();
			}
			if (grid.on()) {
				GL11.glLineWidth(gridThickness.value());
				buffer.begin(GL11.GL_LINES, DefaultVertexFormat.POSITION_COLOR);
				int rgb = gridColor.rgb();
				int step = Math.max(1, gridSize.value());
				// Columns along the four walls (the corners are the inner lines).
				for (int k = step; k < 16; k += step) {
					line(buffer, x0 + k, bottom, z0, x0 + k, top, z0, rgb);
					line(buffer, x0 + k, bottom, z0 + 16, x0 + k, top, z0 + 16, rgb);
					line(buffer, x0, bottom, z0 + k, x0, top, z0 + k, rgb);
					line(buffer, x0 + 16, bottom, z0 + k, x0 + 16, top, z0 + k, rgb);
				}
				// Level lines around the chunk, 32 blocks above and below you.
				int from = Math.max(0, (int) Math.floor((camera.y - 32) / step) * step);
				int to = Math.min(256, (int) Math.ceil((camera.y + 32) / step) * step);
				for (int y = from; y <= to; y += step) {
					double ly = y - cy;
					line(buffer, x0, ly, z0, x0 + 16, ly, z0, rgb);
					line(buffer, x0 + 16, ly, z0, x0 + 16, ly, z0 + 16, rgb);
					line(buffer, x0 + 16, ly, z0 + 16, x0, ly, z0 + 16, rgb);
					line(buffer, x0, ly, z0 + 16, x0, ly, z0, rgb);
				}
				tesselator.end();
			}
		} finally {
			GL11.glLineWidth(1);
			GlStateManager.depthMask(true);
			GlStateManager.enableAlphaTest();
			GlStateManager.enableTexture();
			GlStateManager.disableBlend();
			GlStateManager.color4f(1, 1, 1, 1);
		}
	}

	private static void line(BufferBuilder buffer, double x1, double y1, double z1, double x2, double y2, double z2, int rgb) {
		int r = (rgb >> 16) & 255;
		int g = (rgb >> 8) & 255;
		int b = rgb & 255;
		buffer.vertex(x1, y1, z1).color(r, g, b, 255).nextVertex();
		buffer.vertex(x2, y2, z2).color(r, g, b, 255).nextVertex();
	}
}
