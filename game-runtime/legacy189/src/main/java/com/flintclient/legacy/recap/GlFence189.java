package com.flintclient.legacy.recap;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GLSync;

/**
 * GL fences for Recap's frame grab on both of 1.8.9's GL bindings: Minecraft's own LWJGL 2 ({@code GLSync} objects) and Pylon's
 * LWJGL 3 under the LWJGL 2 names (Enhanced rendering: {@code GL32.glFenceSync} returns a {@code long} there and there is no
 * {@code GLSync}), reached through method handles. A fence is an opaque handle here. Render thread.
 */
final class GlFence189 {
	private static final boolean LWJGL2 = present("org.lwjgl.opengl.GLSync");
	private static final @Nullable MethodHandle FENCE;
	private static final @Nullable MethodHandle WAIT;
	private static final @Nullable MethodHandle DELETE;

	static {
		MethodHandle fence = null;
		MethodHandle wait = null;
		MethodHandle delete = null;
		if (!LWJGL2) {
			try {
				MethodHandles.Lookup l = MethodHandles.publicLookup();
				fence = l.findStatic(GL32.class, "glFenceSync", MethodType.methodType(long.class, int.class, int.class));
				wait = l.findStatic(GL32.class, "glClientWaitSync", MethodType.methodType(int.class, long.class, int.class, long.class));
				delete = l.findStatic(GL32.class, "glDeleteSync", MethodType.methodType(void.class, long.class));
			} catch (ReflectiveOperationException e) {
				fence = wait = delete = null;
			}
		}
		FENCE = fence;
		WAIT = wait;
		DELETE = delete;
	}

	private GlFence189() {
	}

	private static boolean present(String name) {
		try {
			Class.forName(name, false, GlFence189.class.getClassLoader());
			return true;
		} catch (ClassNotFoundException | LinkageError e) {
			return false;
		}
	}

	/** Whether fences work on this binding (else the grab maps a few frames later instead). */
	static boolean available() {
		return LWJGL2 || FENCE != null;
	}

	static @Nullable Object fence() {
		if (LWJGL2) {
			return Lwjgl2.fence();
		}
		try {
			return FENCE == null ? null : (Object) Long.valueOf((long) FENCE.invokeExact(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0));
		} catch (Throwable e) {
			return null;
		}
	}

	/** True (and the fence deleted) once the GPU passed it; never waits. */
	static boolean signalled(Object f) {
		int r;
		if (LWJGL2) {
			r = Lwjgl2.poll(f);
		} else {
			try {
				r = (int) WAIT.invokeExact(((Long) f).longValue(), 0, 0L);
			} catch (Throwable e) {
				r = GL32.GL_WAIT_FAILED;
			}
		}
		if (r == GL32.GL_ALREADY_SIGNALED || r == GL32.GL_CONDITION_SATISFIED || r == GL32.GL_WAIT_FAILED) {
			delete(f);
			return true;
		}
		return false;
	}

	static void delete(Object f) {
		if (LWJGL2) {
			Lwjgl2.delete(f);
			return;
		}
		try {
			DELETE.invokeExact(((Long) f).longValue());
		} catch (Throwable ignored) {
			// A fence the driver already forgot.
		}
	}

	/** Minecraft's LWJGL 2: only loaded when {@code GLSync} exists. */
	private static final class Lwjgl2 {
		static Object fence() {
			return GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
		}

		static int poll(Object f) {
			return GL32.glClientWaitSync((GLSync) f, 0, 0L);
		}

		static void delete(Object f) {
			GL32.glDeleteSync((GLSync) f);
		}
	}
}
