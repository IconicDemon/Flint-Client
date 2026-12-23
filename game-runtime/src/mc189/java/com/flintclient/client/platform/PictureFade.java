package com.flintclient.client.platform;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

/**
 * The game's own pictures (an item, the player, the wardrobe's model) fading with the Flint layer they are on, on 1.8.9 (review
 * 12-22, round 3: they popped in once their page was 90 % there and vanished on a close's first frame). 1.8.9 draws them straight
 * to the screen with their own colour and blending, and a model's parts overlap, so no colour or blend trick fades one whole. So
 * while its layer is fading a picture is drawn into a target of its own (cleared, window sized, with depth) and that target is
 * then laid over the screen at the layer's alpha: the whole picture fades as one, as on the newer lines. At full alpha (nearly
 * always) nothing changes: the picture is drawn straight as before. Without framebuffers (OpenGL 3.0) or after a failure the
 * picture waits for its layer as before ({@link #shows}).
 *
 * <p>Pair {@link #begin(Frame)} (before {@code Frame.pushGame}) with {@link #end} (after {@code Frame.popGame}). Render thread; nothing
 * allocated per frame (the target is made once and remade when the window's size changes).
 */
public final class PictureFade {
	/** Under this the layer is too faint for a picture to be drawn at all. */
	private static final float MIN = 0.01F;
	private static int fbo;
	private static int colorTex;
	private static int depthBuffer;
	private static int w;
	private static int h;
	private static boolean failed;
	private static boolean active;
	private static float alpha = 1.0F;
	private static int prevRead;
	private static int prevDraw;
	private static final IntBuffer VIEWPORT = BufferUtils.createIntBuffer(16);
	private static final FloatBuffer CLEAR = BufferUtils.createFloatBuffer(16);
	/** QA: pictures drawn through the target since start. */
	public static int qaFaded;

	private PictureFade() {
	}

	/** Whether framebuffers are there to fade with. */
	private static boolean usable() {
		if (failed) {
			return false;
		}
		try {
			ContextCapabilities caps = GLContext.getCapabilities();
			return caps != null && caps.OpenGL30;
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			return false;
		}
	}

	/**
	 * Whether a game picture is drawn on the layer now: whenever the layer shows at all where it can fade ({@link #begin}), else
	 * once the layer is all but there ({@link Frame#revealed}).
	 */
	public static boolean shows() {
		float reveal = Frame.reveal();
		if (reveal >= 0.999F) {
			return true;
		}
		return usable() ? reveal > MIN : Frame.revealed();
	}

	/**
	 * Before a game picture: while its layer is fading ({@link Frame#reveal} under 1) the drawing goes to the picture's own target
	 * (true: {@link #end} lays it over at the layer's alpha). False: draw it straight (full alpha, silent, or no framebuffers).
	 */
	public static boolean begin(Frame frame) {
		float reveal = Frame.reveal();
		if (active || Frame.silent() || reveal >= 0.999F || reveal <= MIN || !usable()) {
			return false;
		}
		try {
			// What the frame holds so far goes to the screen, not into the picture.
			frame.drawPending();
			GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT);
			int vw = VIEWPORT.get(0) + VIEWPORT.get(2);
			int vh = VIEWPORT.get(1) + VIEWPORT.get(3);
			if (vw <= 0 || vh <= 0) {
				return false;
			}
			prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
			prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
			make(vw, vh);
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			// Cleared to nothing (only inside an open clip, as the picture and its laying-over are clipped too).
			GlStateManager.depthMask(true);
			GL11.glGetFloat(GL11.GL_COLOR_CLEAR_VALUE, CLEAR);
			GL11.glClearColor(0, 0, 0, 0);
			GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
			GL11.glClearColor(CLEAR.get(0), CLEAR.get(1), CLEAR.get(2), CLEAR.get(3));
			active = true;
			alpha = reveal;
			return true;
		} catch (RuntimeException | LinkageError e) {
			fail(e);
			return false;
		}
	}

	/** After the picture ({@link #begin} said true): back to the screen, and the picture laid over it at its layer's alpha. */
	public static void end() {
		if (!active) {
			return;
		}
		active = false;
		try {
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
			float a = Math.max(0.0F, Math.min(1.0F, alpha));
			GlStateManager.enableTexture();
			GlStateManager.bindTexture(colorTex);
			GlStateManager.disableDepthTest();
			GlStateManager.disableAlphaTest();
			GlStateManager.disableLighting();
			GlStateManager.enableBlend();
			// The target holds the picture over nothing: its colour is already weighted by its coverage (premultiplied).
			GlStateManager.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
			Tesselator t = Tesselator.getInstance();
			BufferBuilder b = t.getBuffer();
			b.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
			int c = Math.round(a * 255);
			// Window pixels from the top left (Flint's projection); the target's rows run from the bottom.
			b.vertex(0, 0, 0).texture(0, 1).color(c, c, c, c).nextVertex();
			b.vertex(0, h, 0).texture(0, 0).color(c, c, c, c).nextVertex();
			b.vertex(w, h, 0).texture(1, 0).color(c, c, c, c).nextVertex();
			b.vertex(w, 0, 0).texture(1, 1).color(c, c, c, c).nextVertex();
			t.end();
			GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
			GlStateManager.color4f(1, 1, 1, 1);
			qaFaded++;
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		}
	}

	/** The target at {@code width × height} (made once, remade when the window's size changes). */
	private static void make(int width, int height) {
		if (fbo != 0 && width == w && height == h) {
			return;
		}
		if (fbo == 0) {
			fbo = GL30.glGenFramebuffers();
			colorTex = GL11.glGenTextures();
			depthBuffer = GL30.glGenRenderbuffers();
		}
		int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, colorTex);
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
		GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, depthBuffer);
		GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL14.GL_DEPTH_COMPONENT24, width, height);
		GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, 0);
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
		GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colorTex, 0);
		GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL30.GL_RENDERBUFFER, depthBuffer);
		int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
		GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
		GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
		if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
			throw new IllegalStateException("picture target incomplete: " + status);
		}
		w = width;
		h = height;
	}

	private static void fail(Throwable e) {
		failed = true;
		active = false;
		try {
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
		} catch (RuntimeException | LinkageError ignored) {
			// Nothing more to put back.
		}
		com.flintclient.client.FlintLog.LOGGER.warn("Flint: fading pictures are off for this session (they wait for their page)", e);
	}
}
