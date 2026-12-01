package com.flintclient.legacy;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jspecify.annotations.Nullable;

/**
 * The game's window when 1.8.9 runs on Pylon (Enhanced rendering: Pylon puts LWJGL 3 and SDL 3 under Minecraft's LWJGL 2
 * {@code Display}, so Argentum and Cera can load). Pylon's {@code Display} has no LWJGL 2 internals (no {@code display_impl}, no
 * AWT parenting, {@code setDisplayMode} doesn't size the window), so Flint's window code (Borderless fullscreen, Instant Swap's
 * hidden standby window) talks to SDL 3 itself, through the bindings Pylon ships ({@code org.lwjgl.sdl}). Looked up by
 * reflection: Flint builds against Minecraft's own LWJGL 2, and without Pylon none of this exists ({@link #active()} false).
 * Render thread (Minecraft's main thread, SDL's video thread).
 */
public final class Pylon189 {
	private static final Logger LOG = LogManager.getLogger("Flint");
	private static final MethodHandles.Lookup L = MethodHandles.publicLookup();
	private static final @Nullable Api API = load();

	private Pylon189() {
	}

	private record Api(Object display, MethodHandle handle, MethodHandle setSurface, MethodHandle windowProperties, MethodHandle pointerProperty,
			MethodHandle setBordered, MethodHandle setSize, MethodHandle setPosition, MethodHandle raise, MethodHandle setHint,
			Class<?> surfaceType, MethodHandle newGlSurface, String hwndProperty, MethodHandle initVideo) {
	}

	private static @Nullable Api load() {
		try {
			ClassLoader cl = Pylon189.class.getClassLoader();
			Class<?> displaySdl = Class.forName("pl.tomgirl.pylon.window.DisplaySdl", false, cl);
			Class<?> surface = Class.forName("pl.tomgirl.pylon.window.GpuSurface", false, cl);
			Class<?> glSurface = Class.forName("pl.tomgirl.pylon.window.GlSurface", false, cl);
			Class<?> video = Class.forName("org.lwjgl.sdl.SDLVideo", false, cl);
			Class<?> props = Class.forName("org.lwjgl.sdl.SDLProperties", false, cl);
			Class<?> hints = Class.forName("org.lwjgl.sdl.SDLHints", false, cl);
			Object display = L.findStatic(displaySdl, "instance", MethodType.methodType(displaySdl)).invoke();
			return new Api(display,
					L.findVirtual(displaySdl, "getHandle", MethodType.methodType(long.class)),
					L.findVirtual(displaySdl, "setSurface", MethodType.methodType(void.class, surface)),
					L.findStatic(video, "SDL_GetWindowProperties", MethodType.methodType(int.class, long.class)),
					L.findStatic(props, "SDL_GetPointerProperty", MethodType.methodType(long.class, int.class, CharSequence.class, long.class)),
					L.findStatic(video, "SDL_SetWindowBordered", MethodType.methodType(boolean.class, long.class, boolean.class)),
					L.findStatic(video, "SDL_SetWindowSize", MethodType.methodType(boolean.class, long.class, int.class, int.class)),
					L.findStatic(video, "SDL_SetWindowPosition", MethodType.methodType(boolean.class, long.class, int.class, int.class)),
					L.findStatic(video, "SDL_RaiseWindow", MethodType.methodType(boolean.class, long.class)),
					L.findStatic(hints, "SDL_SetHint", MethodType.methodType(boolean.class, CharSequence.class, CharSequence.class)),
					surface,
					L.findConstructor(glSurface, MethodType.methodType(void.class, org.lwjgl.opengl.PixelFormat.class)),
					"SDL.window.win32.hwnd",
					L.findVirtual(displaySdl, "initializeVideo", MethodType.methodType(void.class)));
		} catch (Throwable e) {
			return null;
		}
	}

	/** Whether the game's window is Pylon's SDL 3 window. */
	public static boolean active() {
		return API != null;
	}

	/** SDL's window (an {@code SDL_Window*}), 0 before it exists or without Pylon. */
	public static long window() {
		Api api = API;
		if (api == null) {
			return 0;
		}
		try {
			long h = (long) api.handle.invoke(api.display);
			return h == -1 ? 0 : h;
		} catch (Throwable e) {
			return 0;
		}
	}

	/** The window's HWND on Windows (SDL's {@code SDL.window.win32.hwnd}), 0 if none. */
	public static long hwnd() {
		return hwnd(window());
	}

	private static long hwnd(long window) {
		Api api = API;
		if (api == null || window == 0) {
			return 0;
		}
		try {
			int props = (int) api.windowProperties.invoke(window);
			return props == 0 ? 0 : (long) api.pointerProperty.invoke(props, (CharSequence) api.hwndProperty, 0L);
		} catch (Throwable e) {
			return 0;
		}
	}

	/** SDL_SetWindowBordered. */
	public static void bordered(boolean bordered) {
		call("bordered", api -> api.setBordered.invoke(window(), bordered));
	}

	/** SDL_SetWindowSize (window coordinates). */
	public static void size(int width, int height) {
		call("size", api -> api.setSize.invoke(window(), width, height));
	}

	/** SDL_SetWindowPosition. */
	public static void position(int x, int y) {
		call("position", api -> api.setPosition.invoke(window(), x, y));
	}

	/** SDL_RaiseWindow. */
	public static void raise() {
		call("raise", api -> api.raise.invoke(window()));
	}

	/**
	 * SDL_SetHint, once Pylon has started SDL's video (its own start-up must come first: it sets SDL's memory functions, which SDL
	 * only takes before anything else is called).
	 */
	public static void hint(String name, String value) {
		call("hint", api -> {
			api.initVideo.invoke(api.display);
			api.setHint.invoke((CharSequence) name, (CharSequence) value);
		});
	}

	/**
	 * Before Pylon makes the window: its GL surface is Pylon's own ({@code GlSurface} with Minecraft's pixel format), wrapped so
	 * that {@code created} runs with the new window's HWND while it is still hidden (Pylon shows and raises it right after). False
	 * when that couldn't be set up (the window is then made as usual).
	 */
	public static boolean onWindowMade(org.lwjgl.opengl.PixelFormat format, java.util.function.LongConsumer created) {
		Api api = API;
		if (api == null) {
			return false;
		}
		try {
			Object real = api.newGlSurface.invoke(format);
			Object proxy = java.lang.reflect.Proxy.newProxyInstance(api.surfaceType.getClassLoader(), new Class<?>[] {api.surfaceType}, (self, method, args) -> {
				Object result;
				try {
					result = method.invoke(real, args);
				} catch (java.lang.reflect.InvocationTargetException e) {
					throw e.getCause();
				}
				if (method.getName().equals("createWindow") && result instanceof Long window) {
					try {
						created.accept(hwnd(window));
					} catch (RuntimeException | LinkageError e) {
						LOG.warn("Flint: the new window's set-up failed", e);
					}
				}
				return result;
			});
			api.setSurface.invoke(api.display, proxy);
			return true;
		} catch (Throwable e) {
			LOG.warn("Flint: couldn't wrap Pylon's window surface", e);
			return false;
		}
	}

	private interface Call {
		void run(Api api) throws Throwable;
	}

	private static void call(String what, Call call) {
		Api api = API;
		if (api == null) {
			return;
		}
		try {
			call.run(api);
		} catch (Throwable e) {
			LOG.debug("Flint: SDL {} failed", what, e);
		}
	}
}
