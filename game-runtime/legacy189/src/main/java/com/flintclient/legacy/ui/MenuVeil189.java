package com.flintclient.legacy.ui;

import com.flintclient.legacy.Flint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;

/**
 * Minecraft 1.8.9's title screen words, faded for the menu switch (1.8.9's title has no fade of its own; newer Minecraft fades
 * its words apart from its panorama, and the switch uses that): a copy of the window taken just before the title draws its words
 * ({@link #keep}: its panorama, with Flint's artwork crossing it), laid back over the finished title at {@code 1 - words}
 * ({@link #veil}), so its words show at exactly {@code words} whatever they are made of. One texture the window's size, kept
 * between switches; RGB only, so the copy is opaque. If a step fails, the words are not faded for the session (they show at
 * once, as before). Render thread.
 */
public final class MenuVeil189 {
	private static int texture;
	private static int texWidth;
	private static int texHeight;
	private static boolean failed;

	private MenuVeil189() {
	}

	/** Copies the window as drawn so far. True if there is a copy to lay back. */
	public static boolean keep() {
		if (failed) {
			return false;
		}
		try {
			Minecraft mc = Minecraft.getInstance();
			int w = mc.width;
			int h = mc.height;
			if (w < 2 || h < 2) {
				return false;
			}
			if (texture == 0 || texWidth != w || texHeight != h) {
				if (texture != 0) {
					GL11.glDeleteTextures(texture);
				}
				texture = GL11.glGenTextures();
				GlStateManager.bindTexture(texture);
				GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
				GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
				GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, 0x812F);
				GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, 0x812F);
				GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGB8, w, h, 0, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
				texWidth = w;
				texHeight = h;
			}
			GlStateManager.bindTexture(texture);
			GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
			return true;
		} catch (RuntimeException | LinkageError e) {
			fail(e);
			return false;
		}
	}

	/** Lays the copy {@link #keep} took back over the whole window at {@code alpha} (0..1), in its own pixel projection. */
	public static void veil(float alpha) {
		if (failed || texture == 0 || alpha <= 0.0F) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		int w = texWidth;
		int h = texHeight;
		GL11.glMatrixMode(GL11.GL_PROJECTION);
		GL11.glPushMatrix();
		GL11.glLoadIdentity();
		GL11.glOrtho(0, mc.width, mc.height, 0, -1, 1);
		GL11.glMatrixMode(GL11.GL_MODELVIEW);
		GL11.glPushMatrix();
		GL11.glLoadIdentity();
		boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
		try {
			GlStateManager.disableDepthTest();
			GlStateManager.disableAlphaTest();
			GlStateManager.enableTexture();
			GlStateManager.enableBlend();
			GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
			GlStateManager.color4f(1.0F, 1.0F, 1.0F, Math.min(1.0F, alpha));
			GlStateManager.bindTexture(texture);
			// The copy's rows run from the bottom of the window.
			GL11.glBegin(GL11.GL_QUADS);
			GL11.glTexCoord2f(0, 0);
			GL11.glVertex3f(0, h, 0);
			GL11.glTexCoord2f(1, 0);
			GL11.glVertex3f(w, h, 0);
			GL11.glTexCoord2f(1, 1);
			GL11.glVertex3f(w, 0, 0);
			GL11.glTexCoord2f(0, 1);
			GL11.glVertex3f(0, 0, 0);
			GL11.glEnd();
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		} finally {
			GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
			GlStateManager.disableBlend();
			GlStateManager.enableAlphaTest();
			if (depth) {
				GlStateManager.enableDepthTest();
			}
			GL11.glMatrixMode(GL11.GL_PROJECTION);
			GL11.glPopMatrix();
			GL11.glMatrixMode(GL11.GL_MODELVIEW);
			GL11.glPopMatrix();
		}
	}

	/** The GL state 1.8.9's title screen has before its words (as its gradients leave it), after Flint drew between. */
	public static void titleState() {
		GlStateManager.enableTexture();
		GlStateManager.disableBlend();
		GlStateManager.enableAlphaTest();
		GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
	}

	private static void fail(Throwable e) {
		failed = true;
		Flint.LOG.warn("Flint: the main menu switch can't fade Minecraft's words this session", e);
	}
}
