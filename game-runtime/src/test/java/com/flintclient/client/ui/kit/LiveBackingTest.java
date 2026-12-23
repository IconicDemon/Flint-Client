package com.flintclient.client.ui.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The live-size lookup by name, with stand-ins for GLFW's public static API (the real one needs a window). */
class LiveBackingTest {
	/** A GLFW with a current window: a Retina Mac, 1470 points wide, 2940 pixels. */
	public static final class RetinaGlfw {
		public static long glfwGetCurrentContext() {
			return 42L;
		}

		public static void glfwGetFramebufferSize(long window, int[] w, int[] h) {
			w[0] = 2940;
			h[0] = 1836;
		}

		public static void glfwGetWindowSize(long window, int[] w, int[] h) {
			w[0] = 1470;
			h[0] = 918;
		}
	}

	/** A GLFW with no current context (a thread with no window, or the Vulkan path). */
	public static final class NoContextGlfw {
		public static long glfwGetCurrentContext() {
			return 0L;
		}

		public static void glfwGetFramebufferSize(long window, int[] w, int[] h) {
			throw new AssertionError("asked with no window");
		}

		public static void glfwGetWindowSize(long window, int[] w, int[] h) {
			throw new AssertionError("asked with no window");
		}
	}

	/** A GLFW that fails when asked (a window being torn down). */
	public static final class ThrowingGlfw {
		public static long glfwGetCurrentContext() {
			return 7L;
		}

		public static void glfwGetFramebufferSize(long window, int[] w, int[] h) {
			throw new IllegalStateException("window gone");
		}

		public static void glfwGetWindowSize(long window, int[] w, int[] h) {
		}
	}

	/** A GLFW whose window has no size yet. */
	public static final class ZeroSizeGlfw {
		public static long glfwGetCurrentContext() {
			return 3L;
		}

		public static void glfwGetFramebufferSize(long window, int[] w, int[] h) {
			w[0] = 0;
		}

		public static void glfwGetWindowSize(long window, int[] w, int[] h) {
			w[0] = 0;
		}
	}

	@Test
	void readsTheLiveSizesThroughThePublicStaticApi() {
		LiveBacking live = new LiveBacking(RetinaGlfw.class.getName());
		assertTrue(live.available());
		assertEquals(2.0F, live.read());
	}

	@Test
	void noGlfwFallsBackToTheGamesOwnSizes() {
		// The SDL lines: no GLFW on the class path. 0 = keep the game's copies.
		LiveBacking live = new LiveBacking("org.example.NoSuchGlfw");
		assertFalse(live.available());
		assertEquals(0.0F, live.read());
	}

	@Test
	void noCurrentContextOrNoSizeOrAFailureFallsBack() {
		assertEquals(0.0F, new LiveBacking(NoContextGlfw.class.getName()).read());
		assertEquals(0.0F, new LiveBacking(ZeroSizeGlfw.class.getName()).read());
		assertEquals(0.0F, new LiveBacking(ThrowingGlfw.class.getName()).read());
	}

	@Test
	void aClassWithoutTheApiFallsBack() {
		// Found, but not GLFW's API (renamed or remapped methods): never half-used.
		assertFalse(new LiveBacking(String.class.getName()).available());
		assertEquals(0.0F, new LiveBacking(String.class.getName()).read());
	}

	@Test
	void theGameLooksUpGlfwByItsLibraryName() {
		assertEquals("org.lwjgl.glfw.GLFW", LiveBacking.GLFW);
	}
}
