package com.flintclient.client.control.fx;

import com.flintclient.client.platform.GuiSharp;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

/**
 * Sharp half-step GUI scaling's GL work on this line ({@link GuiSharp}), asking GL nothing each frame (every query stalls the
 * driver): the area filter ({@link SuperSampleGl#filterProgram}) laid over the window, and the larger target cleared. Every
 * state goes through Minecraft's own state manager, so its caches stay right, and the command encoder is told to bind its
 * program and pipeline again before its next draw ({@link Forgetful}). It runs only between Minecraft's render passes, each of
 * which binds its own framebuffer, viewport and scissor. Render thread, OpenGL.
 */
public final class SharpGuiGl {
	/** Minecraft's command encoder (its constructor notes it: {@code mixin.feature.GlEncoderSharpMixin}). */
	public static Object encoder;
	private static final float[] CLEAR = new float[4];

	/** Minecraft's command encoder, told its program and pipeline are no longer bound. */
	public interface Forgetful {
		void flint$forgetBindings();

		/** Its OpenGL state cache (26.4: one per device, no longer static). */
		GlStateManager flint$stateManager();
	}

	private SharpGuiGl() {
	}

	/** {@code srcTex} ({@code sw} x {@code sh}, premultiplied) shrunk over {@code dstTex} ({@code dw} x {@code dh}). */
	public static boolean composite(int srcTex, int sw, int sh, int dstTex, int dw, int dh) {
		long t0 = GuiSharp.timing() ? System.nanoTime() : 0;
		int program = SuperSampleGl.filterProgram();
		if (program == 0 || srcTex == 0 || dstTex == 0 || !(encoder instanceof Forgetful forgetful)) {
			return false;
		}
		GlStateManager gsm = forgetful.flint$stateManager();
		try {
			// Each state the filter depends on is set through the state manager (its cache then holds it) and straight on GL too:
			// a mod that changed GL behind the state manager's back would make the cached setter a no-op, and the GUI would come
			// out opaque (a black world) or clipped. Nothing is put back afterwards: GL and the cache agree, and Minecraft's next
			// render pass sets its framebuffer, viewport, scissor and (forgotten, below) pipeline state through the same cache.
			int fbo = SuperSampleGl.filterFbo();
			gsm._glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			if (!SuperSampleGl.attach(dstTex, dw, dh)) {
				return false;
			}
			GL11.glViewport(0, 0, dw, dh); // 26.4 sets the viewport straight on GL for every pass (no cache)
			gsm._disableDepthTest();
			GL11.glDisable(GL11.GL_DEPTH_TEST);
			gsm._disableCull();
			GL11.glDisable(GL11.GL_CULL_FACE);
			gsm._disableScissorTest();
			GL11.glDisable(GL11.GL_SCISSOR_TEST);
			gsm._colorMask(0, 15);
			GL30.glColorMaski(0, true, true, true, true);
			gsm._enableBlend(0);
			GL30.glEnablei(GL11.GL_BLEND, 0);
			gsm._blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
			GL14.glBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
			gsm._blendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
			GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
			GL20.glUseProgram(program); // 26.4 binds the program with its pipeline (forgotten below)
			SuperSampleGl.filterUniforms(sw, sh, dw, dh);
			gsm._activeTexture(GL13.GL_TEXTURE0);
			GL13.glActiveTexture(GL13.GL_TEXTURE0);
			gsm._bindTexture(srcTex);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, srcTex);
			GL33.glBindSampler(0, 0); // the texture's own filtering (Minecraft binds its sampler again for each draw)
			GL30.glBindVertexArray(SuperSampleGl.filterVao());
			GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
			return true;
		} finally {
			GL30.glBindVertexArray(0);
			GL20.glUseProgram(0);
			forget();
			if (t0 != 0) {
				GuiSharp.timed(System.nanoTime() - t0);
			}
		}
	}

	/** Clears {@code tex} ({@code w} x {@code h}) to transparent black. */
	public static boolean clear(int tex, int w, int h) {
		long t0 = GuiSharp.timing() ? System.nanoTime() : 0;
		try {
			if (SuperSampleGl.clearsTextures()) {
				SuperSampleGl.clearTexture(tex);
				return true;
			}
			if (SuperSampleGl.filterProgram() == 0 || !(encoder instanceof Forgetful forgetful)) {
				return false;
			}
			GlStateManager gsm = forgetful.flint$stateManager();
			// Its own framebuffer (the filter's keeps the window attached), state set both ways as in composite.
			int fbo = SuperSampleGl.clearFbo();
			gsm._glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			if (!SuperSampleGl.attachClear(tex, w, h)) {
				return false;
			}
			gsm._disableScissorTest();
			GL11.glDisable(GL11.GL_SCISSOR_TEST);
			gsm._colorMask(0, 15);
			GL30.glColorMaski(0, true, true, true, true);
			GL30.glClearBufferfv(GL11.GL_COLOR, 0, CLEAR);
			return true;
		} finally {
			if (t0 != 0) {
				GuiSharp.timed(System.nanoTime() - t0);
			}
		}
	}

	private static void forget() {
		if (encoder instanceof Forgetful forgetful) {
			forgetful.flint$forgetBindings();
		}
	}
}
