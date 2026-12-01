package com.flintclient.legacy.recap;

import com.flintclient.client.control.feature.clips.FrameIntake;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicIntegerArray;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

/**
 * Recap's frame grab on 1.8.9 (LWJGL 2): right before the buffer swap ({@code Minecraft.updateDisplay}, the back buffer then holds
 * the finished frame, HUD and Flint's screens included) a video frame the engine says is due ({@link FrameIntake#due}: its video
 * clock, at most the clip's frame rate whatever the game's) is scaled down on the GPU (a linear {@code glBlitFramebuffer} into
 * Recap's own renderbuffer at the clip's size) and read into a pixel buffer object ({@code glReadPixels} into a PBO returns at
 * once; the copy runs on the GPU), with a fence after it. Later frames only ask the fence ({@code glClientWaitSync} with no
 * wait): once the GPU is done the PBO is mapped and the mapped memory goes to the encoder thread as it is
 * ({@link FrameIntake#submit}: no copy on the render thread); it is unmapped on the first frame after the encoder released it. A
 * ring of {@link #SLOTS} buffers: when every one is busy (the GPU or the encoder behind) that video frame is skipped and counted
 * ({@link #dropped}); the game's own frame never waits. A mapped buffer is never unmapped or deleted before the encoder released
 * it (Recap switched off or resized waits for that). Render thread only.
 */
public final class RecapGrab189 {
	private static final Logger LOG = LogManager.getLogger("Flint");
	/**
	 * PBOs in flight: one being written by the GPU and up to three with the encoder (its queue and the one it encodes); with three
	 * the grab starved whenever the encoder was a frame behind (1.8.9 QA 11-20, a loaded computer: 282 of 800 skipped).
	 */
	public static final int SLOTS = 4;

	private static final int FREE = 0;
	private static final int PENDING = 1;
	private static final int MAPPED = 2;

	private static volatile @Nullable FrameIntake intake;
	private static boolean unsupported;
	private static @Nullable String unsupportedReason;
	private static boolean useSync;
	private static boolean checked;
	private static boolean grabbedOnce;

	private static int fbo;
	private static int rbo;
	private static final int[] pbo = new int[SLOTS];
	private static final int[] state = new int[SLOTS];
	private static final @Nullable Object[] fence = new Object[SLOTS];
	/** 1 once the encoder let go of the slot's mapped memory (any thread). */
	private static final AtomicIntegerArray released = new AtomicIntegerArray(SLOTS);
	private static final Runnable[] releasers = new Runnable[SLOTS];
	private static final long[] grabbedAt = new long[SLOTS];
	/** Frames since the grab when there is no fence (GL older than 3.2): the map then comes this many frames later. */
	private static final int[] age = new int[SLOTS];
	private static final int NO_SYNC_DELAY = 3;
	/** Submission order of pending slots (a ring of slot numbers). */
	private static final int[] order = new int[SLOTS];
	private static int orderHead;
	private static int orderCount;

	private static int capW;
	private static int capH;
	private static int srcW;
	private static int srcH;

	static {
		for (int i = 0; i < SLOTS; i++) {
			int slot = i;
			releasers[i] = () -> released.set(slot, 1);
		}
	}

	/** Video frames skipped because every buffer was busy. */
	public static volatile long dropped;
	/** Video frames handed to the engine. */
	public static volatile long delivered;
	/** Nanoseconds spent in {@link #beforePresent} while grabbing (summed), its calls, and the longest. */
	public static volatile long cpuNanos;
	public static volatile long calls;
	public static volatile long maxNanos;

	private RecapGrab189() {
	}

	/** Starts (the engine's intake) or stops (null) grabbing. Any thread; takes effect on the next frame. */
	public static void intake(@Nullable FrameIntake next) {
		intake = next;
	}

	public static @Nullable FrameIntake intake() {
		return intake;
	}

	/** Why grabbing can't run on this computer, or null. */
	public static @Nullable String unsupported() {
		return unsupported ? unsupportedReason : null;
	}

	/** The size frames are grabbed at now (0 before the first). */
	public static int width() {
		return capW;
	}

	public static int height() {
		return capH;
	}

	/** From {@code Minecraft.updateDisplay}'s head (render thread): the back buffer holds the finished frame. */
	public static void beforePresent(int windowW, int windowH) {
		FrameIntake in = intake;
		if (in == null || unsupported) {
			if (pbo[0] != 0 || fbo != 0) {
				drain();
			}
			return;
		}
		if (windowW <= 0 || windowH <= 0) {
			return;
		}
		long t0 = System.nanoTime();
		try {
			if (!checked && !check(in)) {
				return;
			}
			collect(in);
			long now = System.nanoTime();
			if (!in.due(now, windowW, windowH)) {
				return;
			}
			int w = in.width();
			int h = in.height();
			if (w < 2 || h < 2 || w > windowW || h > windowH) {
				return;
			}
			if (w != capW || h != capH || windowW != srcW || windowH != srcH) {
				if (busy()) {
					// The old size's frames are still out; the new size starts once they are back.
					dropped++;
					return;
				}
				allocate(w, h, windowW, windowH);
				if (unsupported) {
					return;
				}
			}
			int slot = freeSlot();
			if (slot < 0) {
				dropped++;
				return;
			}
			grab(slot, now);
		} catch (RuntimeException | LinkageError e) {
			fail(in, "the frame grab failed: " + e, e);
		} finally {
			long spent = System.nanoTime() - t0;
			cpuNanos += spent;
			calls++;
			if (spent > maxNanos) {
				maxNanos = spent;
			}
		}
	}

	private static boolean check(FrameIntake in) {
		checked = true;
		ContextCapabilities caps = GLContext.getCapabilities();
		if (!(caps.OpenGL30 || caps.GL_ARB_framebuffer_object)) {
			fail(in, "OpenGL 3.0 framebuffers are missing", null);
			return false;
		}
		if (!caps.OpenGL21) {
			fail(in, "OpenGL 2.1 pixel buffers are missing", null);
			return false;
		}
		useSync = (caps.OpenGL32 || caps.GL_ARB_sync) && GlFence189.available();
		LOG.info("Flint Recap: frame grab on {} ({}), fences {}", GL11.glGetString(GL11.GL_RENDERER), GL11.glGetString(GL11.GL_VERSION),
			useSync ? "on" : "off (delayed map)");
		return true;
	}

	/** Gives back what the encoder released, and hands over what the GPU finished (in the order they were grabbed). */
	private static void collect(@Nullable FrameIntake in) {
		unmapReleased();
		boolean bound = false;
		while (orderCount > 0) {
			int i = order[orderHead];
			if (!ready(i)) {
				break;
			}
			orderHead = (orderHead + 1) % SLOTS;
			orderCount--;
			if (in == null) {
				// Stopping: the frame isn't wanted any more.
				state[i] = FREE;
				continue;
			}
			bound = true;
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo[i]);
			ByteBuffer mapped = GL30.glMapBufferRange(GL21.GL_PIXEL_PACK_BUFFER, 0, (long) capW * capH * 4, GL30.GL_MAP_READ_BIT, null);
			if (mapped == null) {
				state[i] = FREE;
				continue;
			}
			released.set(i, 0);
			state[i] = MAPPED;
			delivered++;
			try {
				in.submit(mapped, capW, capH, false, grabbedAt[i], releasers[i]);
			} catch (RuntimeException e) {
				released.set(i, 1);
				LOG.warn("Flint Recap: the encoder refused a frame", e);
			}
		}
		if (bound) {
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
		}
	}

	private static void unmapReleased() {
		for (int i = 0; i < SLOTS; i++) {
			if (state[i] == MAPPED && released.get(i) == 1) {
				GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo[i]);
				GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
				GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
				state[i] = FREE;
			}
		}
	}

	/** Recap off (or failed): lets the GPU and the encoder finish with every buffer, then frees them all. */
	private static void drain() {
		try {
			collect(null);
			if (!busy()) {
				free();
			}
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("Flint Recap: couldn't free the frame grab's buffers", e);
			fbo = 0;
			rbo = 0;
			java.util.Arrays.fill(pbo, 0);
		}
	}

	private static boolean ready(int i) {
		if (state[i] != PENDING) {
			return false;
		}
		if (!useSync) {
			return ++age[i] >= NO_SYNC_DELAY;
		}
		Object f = fence[i];
		if (f == null) {
			// No fence was made: mapped a few frames late instead.
			return ++age[i] >= NO_SYNC_DELAY;
		}
		if (GlFence189.signalled(f)) {
			fence[i] = null;
			return true;
		}
		return false;
	}

	private static void grab(int slot, long now) {
		boolean first = !grabbedOnce;
		if (first) {
			// Clears what Minecraft's own calls left, so the check after the first grab sees only Recap's.
			for (int i = 0; i < 16 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) {
				// Drained.
			}
		}
		GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, 0);
		GL11.glReadBuffer(GL11.GL_BACK);
		// Always through Recap's renderbuffer, flipped (destination rows reversed), so the encoder gets rows top-down and never
		// flips 8 MB a frame on the processor (R15 perf). A same-size copy is exact (nearest).
		GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, fbo);
		GL30.glBlitFramebuffer(0, 0, srcW, srcH, 0, capH, capW, 0, GL11.GL_COLOR_BUFFER_BIT,
			capW == srcW && capH == srcH ? GL11.GL_NEAREST : GL11.GL_LINEAR);
		GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, fbo);
		GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo[slot]);
		GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
		GL11.glReadPixels(0, 0, capW, capH, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
		GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
		if (useSync) {
			fence[slot] = GlFence189.fence();
		}
		age[slot] = 0;
		grabbedAt[slot] = now;
		state[slot] = PENDING;
		order[(orderHead + orderCount) % SLOTS] = slot;
		orderCount++;
		int error = first ? GL11.glGetError() : GL11.GL_NO_ERROR;
		grabbedOnce = true;
		if (error != GL11.GL_NO_ERROR) {
			// Once, on the first grab: a context that can't blit or read its back buffer (a multisampled window, an odd driver).
			FrameIntake in = intake;
			if (in != null) {
				fail(in, "OpenGL refused the frame grab (error " + error + ")", null);
			}
		}
	}

	private static int freeSlot() {
		for (int i = 0; i < SLOTS; i++) {
			if (state[i] == FREE) {
				return i;
			}
		}
		return -1;
	}

	private static boolean busy() {
		for (int i = 0; i < SLOTS; i++) {
			if (state[i] != FREE) {
				return true;
			}
		}
		return false;
	}

	private static void allocate(int w, int h, int windowW, int windowH) {
		free();
		capW = w;
		capH = h;
		srcW = windowW;
		srcH = windowH;
		{
			// Always: the grab blits (and flips) into it even when the clip's size is the window's.
			rbo = GL30.glGenRenderbuffers();
			GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, rbo);
			GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, w, h);
			GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, 0);
			fbo = GL30.glGenFramebuffers();
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL30.GL_RENDERBUFFER, rbo);
			int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
			if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
				FrameIntake in = intake;
				if (in != null) {
					fail(in, "Recap's framebuffer is incomplete (" + status + ")", null);
				}
				return;
			}
		}
		for (int i = 0; i < SLOTS; i++) {
			pbo[i] = GL15.glGenBuffers();
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo[i]);
			GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, (long) w * h * 4, GL15.GL_STREAM_READ);
			state[i] = FREE;
		}
		GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
		LOG.info("Flint Recap: grabbing {}x{} from a {}x{} window", w, h, windowW, windowH);
	}

	/** Deletes every GL object; only when no buffer is out ({@link #busy} false). */
	private static void free() {
		for (int i = 0; i < SLOTS; i++) {
			if (fence[i] != null) {
				GlFence189.delete(fence[i]);
				fence[i] = null;
			}
			if (pbo[i] != 0) {
				GL15.glDeleteBuffers(pbo[i]);
				pbo[i] = 0;
			}
			state[i] = FREE;
		}
		orderHead = 0;
		orderCount = 0;
		if (fbo != 0) {
			GL30.glDeleteFramebuffers(fbo);
			fbo = 0;
		}
		if (rbo != 0) {
			GL30.glDeleteRenderbuffers(rbo);
			rbo = 0;
		}
		capW = capH = srcW = srcH = 0;
	}

	private static void fail(FrameIntake in, String why, @Nullable Throwable e) {
		unsupported = true;
		unsupportedReason = why;
		LOG.warn("Flint Recap: no frame grab on this computer: {}", why, e);
		try {
			in.unsupported(why);
		} catch (RuntimeException ignored) {
			// Reported in the log already.
		}
	}
}
