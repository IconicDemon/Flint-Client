package com.flintclient.qa;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * The tour step {@code layout} (dev only): checks a Flint kit screen's layout at the window's current size and GUI scale, so
 * a resolution sweep can say which screen breaks at which size without anyone looking at every picture. Read through
 * reflection (the QA jar doesn't compile against the runtime), so the same code serves every line. Problems found:
 * <ul>
 * <li>outside: a shown, named or interactive element that reaches past the screen's edges (and isn't inside a scroll view,
 * which may scroll it into view);</li>
 * <li>sideways: an element inside a scroll view that reaches past the view's left or right edge (scroll views scroll up and
 * down only, so it can never be seen whole);</li>
 * <li>overlap: two interactive elements, neither inside the other, drawn over each other by more than a quarter of the
 * smaller one's area.</li>
 * </ul>
 */
public final class QaLayout {
	/** How far (UI units) something may reach past an edge before it counts: rounding. */
	private static final float SLACK = 1.0F;

	private QaLayout() {
	}

	private record Box(String name, float x, float y, float w, float h, boolean interactive, Object node, Object scroll) {
		float right() {
			return x + w;
		}

		float bottom() {
			return y + h;
		}
	}

	/**
	 * The problems on {@code screen} (a {@code KitScreen}), each one line; empty when it fits. {@code null} when the screen isn't
	 * a Flint kit screen (nothing to check).
	 */
	public static List<String> check(Object screen) throws ReflectiveOperationException {
		Class<?> kit = Class.forName("com.flintclient.client.ui.kit.KitScreen");
		if (screen == null || !kit.isInstance(screen)) {
			return null;
		}
		float uiW = (float) kit.getMethod("uiWidth").invoke(screen);
		float uiH = (float) kit.getMethod("uiHeight").invoke(screen);
		List<Box> boxes = new ArrayList<>();
		walk(kit.getMethod("inputRoot").invoke(screen), null, boxes);
		List<String> out = new ArrayList<>();
		for (Box b : boxes) {
			if (b.w <= 0 || b.h <= 0) {
				continue;
			}
			if (b.scroll == null) {
				if (b.x < -SLACK || b.y < -SLACK || b.right() > uiW + SLACK || b.bottom() > uiH + SLACK) {
					out.add("outside '" + b.name + "' " + rect(b) + " screen " + Math.round(uiW) + "x" + Math.round(uiH));
				}
			} else {
				Class<?> n = b.scroll.getClass();
				float sx = (float) n.getMethod("x").invoke(b.scroll);
				float sw = (float) n.getMethod("width").invoke(b.scroll);
				if (b.x < sx - SLACK || b.right() > sx + sw + SLACK) {
					out.add("sideways '" + b.name + "' " + rect(b) + " in a scroll view " + Math.round(sx) + ".." + Math.round(sx + sw));
				}
			}
		}
		for (int i = 0; i < boxes.size(); i++) {
			Box a = boxes.get(i);
			if (!a.interactive || a.w <= 0 || a.h <= 0) {
				continue;
			}
			for (int j = i + 1; j < boxes.size(); j++) {
				Box b = boxes.get(j);
				if (!b.interactive || b.w <= 0 || b.h <= 0 || inside(a.node, b.node) || inside(b.node, a.node) || a.scroll != b.scroll) {
					continue;
				}
				float ow = Math.min(a.right(), b.right()) - Math.max(a.x, b.x);
				float oh = Math.min(a.bottom(), b.bottom()) - Math.max(a.y, b.y);
				if (ow > 0 && oh > 0 && ow * oh > 0.25F * Math.min(a.w * a.h, b.w * b.h)) {
					out.add("overlap '" + a.name + "' " + rect(a) + " and '" + b.name + "' " + rect(b));
				}
			}
		}
		return out;
	}

	/**
	 * {@code call com.flintclient.qa.QaLayout.minimize true|false}: the game window minimised or restored, as the taskbar does
	 * (GLFW lines through GLFW, 26.3 and later through SDL), so a tour can check that Flint draws again afterwards. Returns what
	 * it did.
	 */
	public static String minimize(Boolean on) throws ReflectiveOperationException {
		long handle = windowHandle();
		if (handle == 0) {
			return "no window handle";
		}
		// SDL first: the lines that have it (26.3 and later) draw their window with it, even where GLFW's classes are still there.
		try {
			Class<?> sdl = Class.forName("org.lwjgl.sdl.SDLVideo");
			sdl.getMethod(on ? "SDL_MinimizeWindow" : "SDL_RestoreWindow", long.class).invoke(null, handle);
			return (on ? "minimised" : "restored") + " (SDL)";
		} catch (ClassNotFoundException | NoSuchMethodException e) {
			Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
			glfw.getMethod(on ? "glfwIconifyWindow" : "glfwRestoreWindow", long.class).invoke(null, handle);
			return (on ? "minimised" : "restored") + " (GLFW)";
		}
	}

	/**
	 * The game window's SDL or GLFW handle: from compiled code, by name on 26.x, else GLFW's current context (the game window on
	 * GLFW lines, whose method names are intermediary at run time). Render thread.
	 */
	private static long windowHandle() {
		com.mojang.blaze3d.platform.Window window = net.minecraft.client.Minecraft.getInstance().getWindow();
		for (String name : new String[] {"handle", "getWindow"}) {
			try {
				return (Long) com.mojang.blaze3d.platform.Window.class.getMethod(name).invoke(window);
			} catch (ReflectiveOperationException | ClassCastException e) {
				// the other name, or intermediary names
			}
		}
		try {
			// GLFW by name: 26.4 has no GLFW classes at all.
			return (long) Class.forName("org.lwjgl.glfw.GLFW").getMethod("glfwGetCurrentContext").invoke(null);
		} catch (ReflectiveOperationException | LinkageError e) {
			return 0;
		}
	}

	/** The game window's HWND for QaPresentWatch and QaWinDrive. */
	static long hwndForWatch() {
		return hwnd();
	}

	/** The game window's Win32 HWND (SDL on 26.3 and later, GLFW before); 0 off Windows or where it can't be had. */
	private static long hwnd() {
		long handle = windowHandle();
		if (handle == 0) {
			return 0;
		}
		Class<?> video;
		try {
			video = Class.forName("org.lwjgl.sdl.SDLVideo");
		} catch (ClassNotFoundException | LinkageError e) {
			video = null;
		}
		if (video != null) {
			// An SDL line: the handle is SDL's (never handed to GLFW, which would read it as its own).
			try {
				int props = (int) video.getMethod("SDL_GetWindowProperties", long.class).invoke(null, handle);
				Class<?> properties = Class.forName("org.lwjgl.sdl.SDLProperties");
				return (long) properties.getMethod("SDL_GetPointerProperty", int.class, CharSequence.class, long.class)
					.invoke(null, props, "SDL.window.win32.hwnd", 0L);
			} catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
				return 0;
			}
		}
		try {
			return (long) Class.forName("org.lwjgl.glfw.GLFWNativeWin32").getMethod("glfwGetWin32Window", long.class).invoke(null, handle);
		} catch (ReflectiveOperationException | LinkageError e) {
			return 0;
		}
	}

	/**
	 * The window's client area as Windows has it (GetClientRect, through JNA): what the player sees, which the picture must fill.
	 * Null off Windows or where it can't be asked.
	 */
	static int[] clientSize(long hwnd) {
		if (hwnd == 0) {
			return null;
		}
		try {
			Class<?> function = Class.forName("com.sun.jna.Function");
			Class<?> pointer = Class.forName("com.sun.jna.Pointer");
			Class<?> memory = Class.forName("com.sun.jna.Memory");
			Object getClientRect = function.getMethod("getFunction", String.class, String.class).invoke(null, "user32", "GetClientRect");
			Object rect = memory.getConstructor(long.class).newInstance(16L);
			Object window = pointer.getConstructor(long.class).newInstance(hwnd);
			int ok = (int) function.getMethod("invokeInt", Object[].class).invoke(getClientRect, (Object) new Object[] {window, rect});
			if (ok == 0) {
				return null;
			}
			java.lang.reflect.Method getInt = pointer.getMethod("getInt", long.class);
			return new int[] {(int) getInt.invoke(rect, 8L) - (int) getInt.invoke(rect, 0L), (int) getInt.invoke(rect, 12L) - (int) getInt.invoke(rect, 4L)};
		} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
			return null;
		}
	}

	/**
	 * The tour step {@code sizes}: everything that must agree after a window change, so a stale size shows as a number rather
	 * than as a black strip at the window's edge: Minecraft's main render target against the window's framebuffer, the GUI size
	 * times its exact scale (it must reach the window's last pixel), the open screen's own size (it must be the GUI size) and,
	 * on a Flint kit screen, its size in units times its unit scale. "SIZES OK ..." or "SIZES BAD: ...".
	 */
	public static String sizes(Object screen, int sW, int sH, int tW, int tH, int fbW, int fbH, int guiW, int guiH, double guiScale)
		throws ReflectiveOperationException {
		// Sizes come in from compiled code (Minecraft's names are only there on 26.x; 1.21.x and 1.19.x run with intermediary ones).
		List<String> bad = new ArrayList<>();
		if (tW != fbW || tH != fbH) {
			bad.add("main target " + tW + "x" + tH + " != window " + fbW + "x" + fbH);
		}
		// What the player sees: the window's client area on screen must be the framebuffer Minecraft draws (a stale size leaves an
		// undrawn strip at the right or top edge, which a screenshot of the render target never shows).
		int[] client = clientSize(hwnd());
		String seen = client == null ? "?" : client[0] + "x" + client[1];
		if (client != null && client[0] > 0 && client[1] > 0 && (client[0] != fbW || client[1] != fbH)) {
			bad.add("client area " + seen + " != framebuffer " + fbW + "x" + fbH);
		}
		float ratio = (float) guiScale;
		try {
			ratio = (float) Class.forName("com.flintclient.client.platform.Frame").getMethod("windowGuiRatio").invoke(null);
		} catch (ReflectiveOperationException | LinkageError e) {
			// no runtime: Minecraft's own scale
		}
		int coverW = Math.round(guiW * ratio);
		int coverH = Math.round(guiH * ratio);
		if (coverW < fbW || coverH < fbH) {
			bad.add("gui " + guiW + "x" + guiH + " x " + ratio + " covers " + coverW + "x" + coverH + " < " + fbW + "x" + fbH);
		}
		String kit = "";
		if (screen != null) {
			float menu = menuUnits(screen);
			if (menu > 0) {
				// A screen laid out in menu units (Flint's title: MenuScale): its size times the menu scale must reach the edge.
				if (Math.round(sW * menu) < fbW - menu || Math.round(sH * menu) < fbH - menu) {
					bad.add("menu " + sW + "x" + sH + " x " + menu + " short of " + fbW + "x" + fbH);
				}
			} else if (sW != guiW || sH != guiH) {
				bad.add("screen " + sW + "x" + sH + " != gui " + guiW + "x" + guiH);
			}
			Method unitScale = method(screen.getClass(), "unitScale");
			if (unitScale == null) {
				unitScale = method(screen.getClass(), "uiScale");
			}
			Method uiWidth = method(screen.getClass(), "uiWidth");
			Method uiHeight = method(screen.getClass(), "uiHeight");
			if (unitScale != null && uiWidth != null && uiHeight != null) {
				float s = ((Number) unitScale.invoke(screen)).floatValue();
				float uw = (float) uiWidth.invoke(screen);
				float uh = (float) uiHeight.invoke(screen);
				kit = " kit " + uw + "x" + uh + " at " + s;
				// No slack: a kit screen must cover the window to the last pixel (1.0.8 floored the units and left up to scale-1 px).
				if (Math.round(uw * s) < fbW || Math.round(uh * s) < fbH) {
					bad.add("kit " + uw + "x" + uh + " x " + s + " = " + Math.round(uw * s) + "x" + Math.round(uh * s) + " short of " + fbW + "x" + fbH);
				}
			}
		}
		String all = "client " + seen + " window " + fbW + "x" + fbH + " target " + tW + "x" + tH + " gui " + guiW + "x" + guiH + " x " + ratio + kit;
		return bad.isEmpty() ? "SIZES OK " + all : "SIZES BAD: " + String.join(" ; ", bad) + " | " + all;
	}

	/** The menu scale (pixels per menu unit) when {@code screen} is laid out in menu units (Flint's title), else 0. */
	private static float menuUnits(Object screen) {
		if (!screen.getClass().getName().startsWith("com.flintclient.") || !screen.getClass().getSimpleName().contains("Title")) {
			return 0;
		}
		try {
			return (float) Class.forName("com.flintclient.client.ui.MenuScale").getMethod("pixels").invoke(null);
		} catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
			return 0;
		}
	}

	private static Method method(Class<?> c, String name) {
		for (; c != null; c = c.getSuperclass()) {
			try {
				Method m = c.getDeclaredMethod(name);
				m.setAccessible(true);
				return m;
			} catch (NoSuchMethodException e) {
				// up the hierarchy
			}
		}
		return null;
	}

	private static String rect(Box b) {
		return Math.round(b.x) + "," + Math.round(b.y) + " " + Math.round(b.w) + "x" + Math.round(b.h);
	}

	private static boolean inside(Object outer, Object node) throws ReflectiveOperationException {
		for (Object n = node; n != null; n = n.getClass().getMethod("parent").invoke(n)) {
			if (n == outer) {
				return true;
			}
		}
		return false;
	}

	private static boolean isScrollView(Class<?> c) {
		for (Class<?> k = c; k != null; k = k.getSuperclass()) {
			if (k.getName().equals("com.flintclient.client.ui.kit.ScrollView")) {
				return true;
			}
		}
		return false;
	}

	private static void walk(Object node, Object scroll, List<Box> out) throws ReflectiveOperationException {
		Class<?> n = node.getClass();
		if (!(boolean) n.getMethod("visible").invoke(node)) {
			return;
		}
		boolean named = (boolean) n.getMethod("hasName").invoke(node);
		boolean interactive = (boolean) n.getMethod("interactive").invoke(node);
		if (named || interactive) {
			String name = named ? String.valueOf(n.getMethod("accessibleName").invoke(node)) : n.getSimpleName();
			out.add(new Box(name, (float) n.getMethod("x").invoke(node), (float) n.getMethod("y").invoke(node), (float) n.getMethod("width").invoke(node),
				(float) n.getMethod("height").invoke(node), interactive, node, scroll));
		}
		Object inner = isScrollView(n) ? node : scroll;
		int count = (int) n.getMethod("childCount").invoke(node);
		for (int i = 0; i < count; i++) {
			walk(n.getMethod("child", int.class).invoke(node, i), inner, out);
		}
	}
}
