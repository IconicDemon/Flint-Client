package com.flintclient.client.clips;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.clips.Clips;
import com.flintclient.client.control.feature.clips.RecapEngine;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicIntegerArray;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

/**
 * Recap on the OpenGL lines (1.21.11, 1.21.10, 1.21.1, 1.19.2, 1.19): installs the engine and, right before the buffer swap,
 * grabs the finished frame (the window's back buffer, HUD and all) with plain OpenGL: a linear blit (vertically flipped, so
 * rows come top-down) into a capture-size framebuffer (two steps when the window is much bigger), {@code glReadPixels} into
 * one of three pixel-pack buffers, and a fence. Later frames poll the fence without waiting ({@code glClientWaitSync} with a
 * zero timeout); when it's done the buffer is mapped and the memory handed to the encoder thread; it is unmapped on a later
 * frame once the encoder released it. All three busy = this frame isn't captured; the game's frame is never held. Every GL
 * binding touched is restored, so Minecraft's state cache stays right.
 */
public final class RecapHooks {
	private static final int RING = 3;

	private static @Nullable RecapEngine engine;
	private static boolean keyWasDown;
	private static boolean failed;
	private static int fbo;
	private static int tex;
	private static int halfFbo;
	private static int halfTex;
	private static int outW;
	private static int outH;
	private static final int[] pbo = new int[RING];
	private static final long[] fence = new long[RING];
	private static final boolean[] mapped = new boolean[RING];
	private static final long[] stamp = new long[RING];
	private static final AtomicIntegerArray released = new AtomicIntegerArray(RING);
	private static int next;
	private static boolean halfReady;

	private static int exportReadFbo;
	private static int exportFbo;
	private static int exportTex;
	private static int exportW;
	private static int exportH;
	private static @Nullable ByteBuffer exportPixels;

	private RecapHooks() {
	}

	/**
	 * POV export (offline, never the live game): copies the main render target as drawn so far, scaled to {@code w x h}
	 * (a flipped linear blit, so rows come top-down), into {@code sink}; {@code glReadPixels} into client memory waits for the
	 * GPU, which export may. False when the target isn't there. POV sets it: {@code PovExport.grabber = RecapHooks::grabInto}.
	 */
	public static boolean grabInto(com.flintclient.client.control.feature.clips.FrameSink sink, int w, int h) {
		com.mojang.blaze3d.pipeline.RenderTarget main = com.flintclient.client.compat.McCompat.mainRenderTarget();
		int color = main == null ? 0 : RecapGl.colorTexture(main);
		if (color == 0 || w <= 0 || h <= 0) {
			return false;
		}
		int readFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
		int drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
		int packBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
		int packAlign = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
		// The rest of the pack state: a row length or skip Minecraft (or a mod) left set would make glReadPixels write past
		// the end of the client buffer (the 1.21.x export crash); the live capture reads into a buffer object, so it never could.
		int packRowLength = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
		int packSkipRows = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
		int packSkipPixels = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
		int unpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
		boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
		if (exportFbo == 0) {
			com.flintclient.client.FlintClient.LOGGER.info("Flint: POV export frame copy: pack row length {}, skip rows {}, skip pixels {}, align {}, pack buffer {}, unpack buffer {}, target {}x{}",
				packRowLength, packSkipRows, packSkipPixels, packAlign, packBuffer, unpackBuffer, main.width, main.height);
		}
		try {
			// No unpack buffer while the export texture is (re)allocated from no data.
			GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
			if (exportFbo == 0) {
				exportReadFbo = GL30.glGenFramebuffers();
				exportFbo = GL30.glGenFramebuffers();
				exportTex = GL11.glGenTextures();
			}
			if (exportW != w || exportH != h) {
				int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
				target(exportFbo, exportTex, w, h);
				GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
				exportPixels = org.lwjgl.system.MemoryUtil.memRealloc(exportPixels, w * h * 4);
				exportW = w;
				exportH = h;
			}
			if (scissor) {
				GL11.glDisable(GL11.GL_SCISSOR_TEST);
			}
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, exportReadFbo);
			GL30.glFramebufferTexture2D(GL30.GL_READ_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, color, 0);
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, exportFbo);
			GL30.glBlitFramebuffer(0, 0, main.width, main.height, 0, h, w, 0, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, exportFbo);
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
			GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
			GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
			GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
			GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
			ByteBuffer pixels = exportPixels;
			if (pixels == null || pixels.capacity() < w * h * 4) {
				return false;
			}
			pixels.clear();
			GL11.glReadPixels(0, 0, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
		} finally {
			GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, packAlign);
			GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, packRowLength);
			GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, packSkipRows);
			GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, packSkipPixels);
			GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, packBuffer);
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
			if (scissor) {
				GL11.glEnable(GL11.GL_SCISSOR_TEST);
			}
		}
		try {
			sink.pushFrame(exportPixels, false);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	/** The window size last seen, and since when (a resize or mode change pauses capture until the size has settled). */
	private static int seenW;
	private static int seenH;
	private static long settledAt;
	private static final long SETTLE_NS = 500_000_000L;

	/**
	 * Right before the window changes display mode (RecapModeChangeMixin). A screen mode change may invalidate mapped GPU memory
	 * (the OpenGL spec names it as a reason an unmap fails), and a pixel buffer still being read on the encoder thread or a
	 * readback still pending across it was the 1.21.11 F11 crash at 1440p (the game and the display driver went down). So:
	 * pending readbacks finish, the encoder lets go of what it holds (it copies a frame in a few ms), every buffer is unmapped,
	 * and capture pauses until the new size has settled. Render thread.
	 */
	public static void beforeModeChange() {
		settledAt = Long.MAX_VALUE; // nothing captured until the size has been seen settled again (beforePresent)
		seenW = -1;
		if (engine == null || failed || fbo == 0) {
			return;
		}
		try {
			GL.getCapabilities();
		} catch (IllegalStateException noContext) {
			return;
		}
		int prev = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
		try {
			for (int i = 0; i < RING; i++) {
				if (fence[i] != 0) {
					GL32.glClientWaitSync(fence[i], GL32.GL_SYNC_FLUSH_COMMANDS_BIT, 200_000_000L);
					GL32.glDeleteSync(fence[i]);
					fence[i] = 0;
				}
			}
			long until = System.nanoTime() + 500_000_000L;
			for (int i = 0; i < RING; i++) {
				while (mapped[i] && released.get(i) == 0 && System.nanoTime() < until) {
					java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
				}
				if (mapped[i] && released.get(i) == 1) {
					GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo[i]);
					GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
					mapped[i] = false;
					released.set(i, 0);
				}
			}
			int still = 0;
			for (int i = 0; i < RING; i++) {
				if (mapped[i]) {
					still++;
				}
			}
			FlintLog.LOGGER.info("Recap: display mode change: capture paused, readbacks drained ({} still held by the encoder)", still);
		} finally {
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prev);
		}
	}

	/** From client start-up. */
	public static void install() {
		try {
			engine = RecapEngine.install(FabricLoader.getInstance().getGameDir(), FabricLoader.getInstance().getConfigDir().resolve("flintclient"),
				com.flintclient.client.util.FlintInfo.minecraftVersion(), RecapHooks::server);
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Recap: couldn't start", e);
		}
	}

	private static String server() {
		Minecraft mc = Minecraft.getInstance();
		ServerData data = mc.getCurrentServer();
		if (data != null) {
			return data.ip;
		}
		return mc.hasSingleplayerServer() ? "singleplayer" : "";
	}

	/** Render thread, right before glfwSwapBuffers. */
	public static void beforePresent() {
		RecapEngine e = engine;
		if (e == null || failed) {
			return;
		}
		try {
			Minecraft mc = Minecraft.getInstance();
			e.tick(mc.level != null && !Clips.povExporting());
			watchKey(e);
			try {
				GL.getCapabilities();
			} catch (IllegalStateException noContext) {
				e.unsupported("no OpenGL context on the render thread");
				failed = true;
				return;
			}
			reclaim();
			poll(e);
			int sw = mc.getWindow().getWidth();
			int sh = mc.getWindow().getHeight();
			long now = System.nanoTime();
			if (sw != seenW || sh != seenH) {
				// A resize (F11, a dragged window, a new resolution): nothing captured, and the engine isn't told the new size,
				// until it has held for SETTLE_NS; the capture buffers are then made again at the new size (ensure).
				seenW = sw;
				seenH = sh;
				settledAt = now + SETTLE_NS;
				return;
			}
			if (now < settledAt) {
				return;
			}
			if (sw <= 0 || sh <= 0 || !e.due(now, sw, sh)) {
				return;
			}
			capture(e, sw, sh);
		} catch (RuntimeException | LinkageError ex) {
			failed = true;
			FlintLog.LOGGER.warn("Recap: frame capture turned off", ex);
			e.unsupported("Frame capture failed: " + ex);
		}
	}

	private static void watchKey(RecapEngine e) {
		if (Clips.keyHandledByUi) {
			return;
		}
		int key = Clips.saveKey >= 0 ? Clips.saveKey : GLFW.GLFW_KEY_F8;
		boolean down = Minecraft.getInstance().isWindowActive() && com.flintclient.client.compat.McCompat.keyDown(key);
		if (down && !keyWasDown) {
			e.saveLast().whenComplete((clip, err) -> {
				if (err == null) {
					FlintLog.LOGGER.info("Recap: clip saved: {}", clip.video());
				}
			});
		}
		keyWasDown = down;
	}

	/** Unmaps buffers the encoder is done with. */
	private static void reclaim() {
		int prev = -1;
		for (int i = 0; i < RING; i++) {
			if (mapped[i] && released.get(i) == 1) {
				if (prev < 0) {
					prev = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
				}
				GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo[i]);
				GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
				mapped[i] = false;
				released.set(i, 0);
			}
		}
		if (prev >= 0) {
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prev);
		}
	}

	/** Readbacks the GPU has finished: mapped and handed to the encoder. */
	private static void poll(RecapEngine e) {
		int prev = -1;
		for (int i = 0; i < RING; i++) {
			if (fence[i] == 0) {
				continue;
			}
			int r = GL32.glClientWaitSync(fence[i], 0, 0L);
			if (r != GL32.GL_ALREADY_SIGNALED && r != GL32.GL_CONDITION_SATISFIED) {
				continue;
			}
			GL32.glDeleteSync(fence[i]);
			fence[i] = 0;
			if (prev < 0) {
				prev = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
			}
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo[i]);
			ByteBuffer data = GL30.glMapBufferRange(GL21.GL_PIXEL_PACK_BUFFER, 0, (long) outW * outH * 4, GL30.GL_MAP_READ_BIT);
			if (data == null) {
				continue;
			}
			mapped[i] = true;
			released.set(i, 0);
			int slot = i;
			e.submit(data, outW, outH, false, stamp[i], () -> released.set(slot, 1));
		}
		if (prev >= 0) {
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prev);
		}
	}

	private static void capture(RecapEngine e, int sw, int sh) {
		int w = e.width();
		int h = e.height();
		int slot = -1;
		for (int i = 0; i < RING; i++) {
			int s = (next + i) % RING;
			if (fence[s] == 0 && !mapped[s]) {
				slot = s;
				break;
			}
		}
		if (slot < 0) {
			return;
		}
		int readFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
		int drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
		int packBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
		int packAlign = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
		// The rest of the pack state, as the export path does: Minecraft leaves a row length set (1920 seen), which fits a 1080p
		// capture but makes a 2560-wide readback write past the end of its buffer (the 1.21.x crash at 1440p after F11).
		int packRowLength = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
		int packSkipRows = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
		int packSkipPixels = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
		boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
		try {
			if (!ensure(w, h)) {
				return;
			}
			next = (slot + 1) % RING;
			if (scissor) {
				GL11.glDisable(GL11.GL_SCISSOR_TEST);
			}
			int srcFbo = 0;
			int srcW = sw;
			int srcH = sh;
			if (sw >= w * 3 && sh >= h * 3) {
				if (!halfReady) {
					int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
					target(halfFbo, halfTex, w * 2, h * 2);
					GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
					halfReady = true;
				}
				GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, 0);
				GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, halfFbo);
				GL30.glBlitFramebuffer(0, 0, sw, sh, 0, 0, w * 2, h * 2, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
				srcFbo = halfFbo;
				srcW = w * 2;
				srcH = h * 2;
			}
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, srcFbo);
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, fbo);
			// flipped: row 0 of the capture is the top of the screen
			GL30.glBlitFramebuffer(0, 0, srcW, srcH, 0, h, w, 0, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, fbo);
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo[slot]);
			GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
			GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
			GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
			GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
			GL11.glReadPixels(0, 0, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
			fence[slot] = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
			stamp[slot] = System.nanoTime();
		} finally {
			GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, packAlign);
			GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, packRowLength);
			GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, packSkipRows);
			GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, packSkipPixels);
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, packBuffer);
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
			if (scissor) {
				GL11.glEnable(GL11.GL_SCISSOR_TEST);
			}
		}
	}

	/** Capture targets and buffers at {@code w x h}; false while old buffers are still in flight. */
	private static boolean ensure(int w, int h) {
		if (fbo != 0 && outW == w && outH == h) {
			return true;
		}
		for (int i = 0; i < RING; i++) {
			if (fence[i] != 0 || mapped[i]) {
				return false;
			}
		}
		int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
		if (fbo == 0) {
			fbo = GL30.glGenFramebuffers();
			tex = GL11.glGenTextures();
			halfFbo = GL30.glGenFramebuffers();
			halfTex = GL11.glGenTextures();
			for (int i = 0; i < RING; i++) {
				pbo[i] = GL15.glGenBuffers();
			}
		}
		target(fbo, tex, w, h);
		halfReady = false;
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
		for (int i = 0; i < RING; i++) {
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo[i]);
			GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, (long) w * h * 4, GL15.GL_STREAM_READ);
		}
		outW = w;
		outH = h;
		return true;
	}

	private static void target(int framebuffer, int texture, int w, int h) {
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
		GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
		GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
	}
}
