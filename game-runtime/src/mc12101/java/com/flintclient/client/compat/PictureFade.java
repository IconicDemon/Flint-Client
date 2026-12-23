package com.flintclient.client.compat;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * The game's own pictures (an item, the player, the wardrobe's model) fading with the Flint layer they are on, on Minecraft
 * 1.21.1 (review 12-22, round 3: they popped in once their page was 90 % there and vanished on a close's first frame). This GUI
 * draws a picture straight to the screen with its own colour and blending, and a model's parts overlap, so no tint fades one
 * whole. So while its layer is fading a picture is drawn into a target of its own (cleared, the viewport's size, with depth),
 * which is then laid over the screen at the layer's alpha: the whole picture fades as one, as on 1.21.6 and newer
 * ({@link com.flintclient.client.render.GuiFade}). At full alpha (nearly always) nothing changes. After a failure pictures wait
 * for their layer as before ({@link #works}). Render thread; the target is made once and remade when the window's size changes.
 */
public final class PictureFade {
	/** Under this the layer is too faint for a picture to be drawn at all. */
	private static final float MIN = 0.01F;
	private static final Matrix4f IDENTITY = new Matrix4f();
	private static final int[] VIEWPORT = new int[4];
	private static final float[] CLEAR = new float[4];
	private static RenderTarget target;
	private static boolean failed;
	private static boolean active;
	/** Pictures begun inside the one being drawn (they go into the same target). */
	private static int nested;
	private static float alpha = 1.0F;
	private static int prevRead;
	private static int prevDraw;
	/** QA: pictures faded through the target since start. */
	public static int qaFaded;

	private PictureFade() {
	}

	/** Whether a picture can fade here through its own target (else it waits for its layer). */
	public static boolean works() {
		return !failed;
	}

	/** Before a picture on a layer {@code reveal} of the way in: while it fades the drawing goes to the picture's own target. */
	public static void begin(float reveal) {
		if (active) {
			nested++;
			return;
		}
		if (failed || reveal >= 0.999F || reveal <= MIN) {
			return;
		}
		try {
			Minecraft mc = Minecraft.getInstance();
			// What the GUI holds so far goes to the screen, not into the picture.
			mc.renderBuffers().bufferSource().endBatch();
			GL11.glGetIntegerv(GL11.GL_VIEWPORT, VIEWPORT);
			int vw = VIEWPORT[0] + VIEWPORT[2];
			int vh = VIEWPORT[1] + VIEWPORT[3];
			if (vw <= 0 || vh <= 0) {
				return;
			}
			prevRead = GlStateManager._getInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
			prevDraw = GlStateManager._getInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
			if (target == null) {
				target = new TextureTarget(vw, vh, true, Minecraft.ON_OSX);
			} else if (target.width != vw || target.height != vh) {
				target.resize(vw, vh, Minecraft.ON_OSX);
			}
			GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, target.frameBufferId);
			// Cleared to nothing (only inside an open clip, as the picture and its laying-over are clipped too).
			RenderSystem.depthMask(true);
			GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, CLEAR);
			GlStateManager._clearColor(0.0F, 0.0F, 0.0F, 0.0F);
			GlStateManager._clearDepth(1.0);
			GlStateManager._clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT, false);
			GlStateManager._clearColor(CLEAR[0], CLEAR[1], CLEAR[2], CLEAR[3]);
			active = true;
			nested = 0;
			alpha = reveal;
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		}
	}

	/** After the picture: back to the screen, and the picture laid over it at its layer's alpha. */
	public static void end() {
		if (!active) {
			return;
		}
		if (nested > 0) {
			nested--;
			return;
		}
		active = false;
		try {
			Minecraft mc = Minecraft.getInstance();
			mc.renderBuffers().bufferSource().endBatch();
			GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
			GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
			Window window = mc.getWindow();
			// The GUI's own projection spans the viewport with these: the target lies over exactly what it was drawn over.
			float gw = (float) (window.getWidth() / window.getGuiScale());
			float gh = (float) (window.getHeight() / window.getGuiScale());
			float a = Math.max(0.0F, Math.min(1.0F, alpha));
			float[] shaderColor = RenderSystem.getShaderColor();
			float r = shaderColor[0];
			float g = shaderColor[1];
			float b = shaderColor[2];
			float sa = shaderColor[3];
			RenderSystem.setShaderColor(a, a, a, a);
			RenderSystem.setShaderTexture(0, target.getColorTextureId());
			RenderSystem.setShader(GameRenderer::getPositionTexShader);
			RenderSystem.enableBlend();
			// The target holds the picture over nothing: its colour is already weighted by its coverage (premultiplied).
			RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE,
				GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
			RenderSystem.disableDepthTest();
			BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
			// The target's rows run from the bottom.
			buffer.addVertex(IDENTITY, 0, 0, 0).setUv(0, 1);
			buffer.addVertex(IDENTITY, 0, gh, 0).setUv(0, 0);
			buffer.addVertex(IDENTITY, gw, gh, 0).setUv(1, 0);
			buffer.addVertex(IDENTITY, gw, 0, 0).setUv(1, 1);
			BufferUploader.drawWithShader(buffer.buildOrThrow());
			RenderSystem.defaultBlendFunc();
			RenderSystem.disableBlend();
			RenderSystem.enableDepthTest();
			RenderSystem.setShaderColor(r, g, b, sa);
			qaFaded++;
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		}
	}

	private static void fail(Throwable e) {
		failed = true;
		active = false;
		try {
			GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
			GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
		} catch (RuntimeException | LinkageError ignored) {
			// Nothing more to put back.
		}
		com.flintclient.client.FlintLog.LOGGER.warn("Flint: fading pictures are off for this session (they wait for their page)", e);
	}
}
