package com.flintclient.qa;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.opengl.GLDebugMessageCallback;
import org.lwjgl.opengl.KHRDebug;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code -Dflintqa.glPin=true}: an OpenGL debug callback with synchronous output, installed at the first rendered frame (the
 * GL context is current on this thread then), so every GL error is reported inside the call that caused it, on the render
 * thread, with the Java stack that made it. The first time each distinct (error id, caller stack) pair appears its stack is
 * logged ("QA gl-pin first"); every error is counted ("QA gl-pin errors=N": at most once a second while the count grows, and every 20 s).
 * Replaces the game's own callback for the run (1.19.x logs high-severity messages from a driver thread, with no stack;
 * 1.21.x and 26.x log none by default). Dev only: the QA mod is never shipped.
 */
public final class QaGlPin {
	private static final Logger LOG = LoggerFactory.getLogger("FlintQA");
	private static final boolean ON = Boolean.getBoolean("flintqa.glPin");
	/** Distinct (id, stack) pairs logged with their stack; past this many, errors are only counted. */
	private static final int STACKS_MAX = 40;
	private static final AtomicInteger ERRORS = new AtomicInteger();
	private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();
	private static boolean installed;
	private static GLDebugMessageCallback callback;
	private static int reported;
	private static long reportedAt;

	private QaGlPin() {
	}

	/** From the head of {@code Minecraft.runTick}: installs the callback once, then reports the count when it grew. */
	public static void frame() {
		if (!ON) {
			return;
		}
		if (!installed) {
			installed = true;
			install();
			return;
		}
		int n = ERRORS.get();
		long now = System.nanoTime();
		// When it grew (at most once a second), and every 20 s regardless, so a clean run shows its 0.
		if (n != reported && now - reportedAt > 1_000_000_000L || now - reportedAt > 20_000_000_000L) {
			reported = n;
			reportedAt = now;
			LOG.info("QA gl-pin errors=" + n);
		}
	}

	/** Errors counted so far (the {@code mem} and DONE lines can show it). */
	public static int errors() {
		return ERRORS.get();
	}

	private static void install() {
		try {
			GLCapabilities caps;
			try {
				caps = GL.getCapabilities();
			} catch (IllegalStateException noGl) {
				LOG.info("QA gl-pin off: no OpenGL on the render thread (26.4 draws with Vulkan by default)");
				return;
			}
			callback = GLDebugMessageCallback.create(QaGlPin::message);
			if (caps.OpenGL43) {
				GL43C.glDebugMessageCallback(callback, 0L);
				GL11C.glEnable(GL43C.GL_DEBUG_OUTPUT);
				GL11C.glEnable(GL43C.GL_DEBUG_OUTPUT_SYNCHRONOUS);
				GL43C.glDebugMessageControl(GL11C.GL_DONT_CARE, GL11C.GL_DONT_CARE, GL11C.GL_DONT_CARE, (int[]) null, false);
				GL43C.glDebugMessageControl(GL11C.GL_DONT_CARE, GL43C.GL_DEBUG_TYPE_ERROR, GL11C.GL_DONT_CARE, (int[]) null, true);
			} else if (caps.GL_KHR_debug) {
				KHRDebug.glDebugMessageCallback(callback, 0L);
				GL11C.glEnable(KHRDebug.GL_DEBUG_OUTPUT);
				GL11C.glEnable(KHRDebug.GL_DEBUG_OUTPUT_SYNCHRONOUS);
				KHRDebug.glDebugMessageControl(GL11C.GL_DONT_CARE, GL11C.GL_DONT_CARE, GL11C.GL_DONT_CARE, (int[]) null, false);
				KHRDebug.glDebugMessageControl(GL11C.GL_DONT_CARE, KHRDebug.GL_DEBUG_TYPE_ERROR, GL11C.GL_DONT_CARE, (int[]) null, true);
			} else {
				LOG.info("QA gl-pin off: no GL 4.3 or KHR_debug here (" + GL11C.glGetString(GL11C.GL_VERSION) + ")");
				return;
			}
			LOG.info("QA gl-pin on: synchronous debug output, errors only (" + GL11C.glGetString(GL11C.GL_RENDERER) + ", "
				+ GL11C.glGetString(GL11C.GL_VERSION) + ")");
			selfTest();
		} catch (Throwable t) {
			LOG.info("QA gl-pin could not install: " + t);
		}
	}

	/** Set while {@link #selfTest} provokes its one error: that one is not counted. */
	private static boolean testing;
	private static int testCaught;

	/**
	 * Proves the callback hears this error: binds a texture name OpenGL never made (in a core profile that is the finding's
	 * GL_INVALID_OPERATION, "Texture name does not refer to a texture object"), then binds back what was bound. Logs whether it
	 * was caught; it is not counted.
	 */
	private static void selfTest() {
		int was = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
		testing = true;
		try {
			GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, 0x3FFF_FFF1);
			GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, was);
		} finally {
			testing = false;
		}
		while (GL11C.glGetError() != GL11C.GL_NO_ERROR) {
			// the provoked error, off the error flag
		}
		LOG.info("QA gl-pin self-test: " + (testCaught > 0 ? "caught" : "NOT caught (the callback hears nothing: no proof)")
			+ " the bind of a name OpenGL never made");
	}

	private static void message(int source, int type, int id, int severity, int length, long message, long user) {
		if (testing) {
			if (testCaught++ == 0) {
				LOG.info("QA gl-pin self-test message id=" + id + " '" + GLDebugMessageCallback.getMessage(length, message) + "'");
			}
			return;
		}
		int n = ERRORS.incrementAndGet();
		StackTraceElement[] stack = new Throwable().getStackTrace();
		StringBuilder sig = new StringBuilder().append(id);
		StringBuilder text = new StringBuilder();
		int shown = 0;
		for (StackTraceElement e : stack) {
			String cls = e.getClassName();
			if (cls.startsWith("com.flintclient.qa.QaGlPin") || cls.startsWith("org.lwjgl.")) {
				continue;
			}
			if (shown < 14) {
				sig.append('|').append(cls).append('.').append(e.getMethodName()).append(':').append(e.getLineNumber());
			}
			if (shown < 40) {
				text.append("\n\tat ").append(e);
			}
			shown++;
		}
		if (SEEN.size() < STACKS_MAX && SEEN.add(sig.toString())) {
			String msg;
			try {
				msg = GLDebugMessageCallback.getMessage(length, message);
			} catch (Throwable t) {
				msg = "?";
			}
			LOG.info("QA gl-pin first #" + SEEN.size() + " (error " + n + ") id=" + id + " type=0x" + Integer.toHexString(type)
				+ " severity=0x" + Integer.toHexString(severity) + " thread=" + Thread.currentThread().getName() + " message='" + msg
				+ "'" + text);
		}
	}
}
