package com.flintclient.legacy.recap;

import com.flintclient.client.clips.pov.PovExport;
import com.flintclient.client.control.feature.clips.FrameSink;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.pipeline.RenderTarget;
import net.minecraft.client.render.platform.GLX;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * POV export's frame copy on 1.8.9 ({@link PovExport.Grabber}): Minecraft's main framebuffer as drawn so far (the world, before
 * Flint's own controls), scaled on the GPU to the export's size (a linear blit into Recap's export framebuffer) and read back
 * at once into a reusable direct buffer, then handed to the engine's offline encoder ({@link FrameSink#pushFrame}, rows
 * bottom-up). Synchronous: export only, never during live play (the live grab is {@link RecapGrab189}). Without framebuffer
 * objects (an old card, Minecraft's "Use VBOs/FBOs" off) the back buffer is read instead. Render thread.
 */
public final class PovGrab189 implements PovExport.Grabber {
	private static int fbo;
	private static int rbo;
	private static int fboW;
	private static int fboH;
	private static @Nullable ByteBuffer pixels;

	private PovGrab189() {
	}

	/** Makes this the POV export's frame copy (at start-up). */
	public static void install() {
		PovExport.grabber = new PovGrab189();
	}

	@Override
	public boolean grab(FrameSink sink, int width, int height) throws InterruptedException {
		if (width < 2 || height < 2) {
			return false;
		}
		Minecraft mc = Minecraft.getInstance();
		RenderTarget main = mc.getRenderTarget();
		boolean fromFbo = GLX.useFbo() && main != null;
		int srcFbo = fromFbo ? main.frameBufferId : 0;
		int srcW = fromFbo ? main.width : mc.width;
		int srcH = fromFbo ? main.height : mc.height;
		if (srcW <= 0 || srcH <= 0) {
			return false;
		}
		try {
			ensure(width, height);
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, srcFbo);
			if (srcFbo == 0) {
				GL11.glReadBuffer(GL11.GL_BACK);
			}
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, fbo);
			GL30.glBlitFramebuffer(0, 0, srcW, srcH, 0, 0, width, height, GL11.GL_COLOR_BUFFER_BIT,
				srcW == width && srcH == height ? GL11.GL_NEAREST : GL11.GL_LINEAR);
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, fbo);
			ByteBuffer out = pixels;
			out.clear();
			GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
			GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, out);
			out.position(0).limit(width * height * 4);
		} catch (RuntimeException | LinkageError e) {
			org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint Recap: POV export couldn't read a frame", e);
			return false;
		} finally {
			// Back to Minecraft's framebuffer for what is drawn after the world.
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, srcFbo);
		}
		sink.pushFrame(pixels, true);
		return true;
	}

	private static void ensure(int w, int h) {
		if (fbo != 0 && fboW == w && fboH == h) {
			return;
		}
		if (fbo != 0) {
			GL30.glDeleteFramebuffers(fbo);
			GL30.glDeleteRenderbuffers(rbo);
		}
		rbo = GL30.glGenRenderbuffers();
		GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, rbo);
		GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, w, h);
		GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, 0);
		fbo = GL30.glGenFramebuffers();
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
		GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL30.GL_RENDERBUFFER, rbo);
		fboW = w;
		fboH = h;
		pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
	}
}
