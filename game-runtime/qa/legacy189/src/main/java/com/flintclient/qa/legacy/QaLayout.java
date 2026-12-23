package com.flintclient.qa.legacy;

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
	 * The game window's client area as Windows has it (GetClientRect through JNA, the window Flint's swap code knows): what the
	 * player sees. Null off Windows or where it can't be asked.
	 */
	static int[] clientSize() {
		try {
			Object hwnd = Class.forName("com.flintclient.legacy.swap.SwapWindow189").getMethod("hwnd").invoke(null);
			if (hwnd == null) {
				return null;
			}
			Class<?> function = Class.forName("com.sun.jna.Function");
			Class<?> pointer = Class.forName("com.sun.jna.Pointer");
			Class<?> memory = Class.forName("com.sun.jna.Memory");
			Object getClientRect = function.getMethod("getFunction", String.class, String.class).invoke(null, "user32", "GetClientRect");
			Object rect = memory.getConstructor(long.class).newInstance(16L);
			int ok = (int) function.getMethod("invokeInt", Object[].class).invoke(getClientRect, (Object) new Object[] {hwnd, rect});
			if (ok == 0) {
				return null;
			}
			Method getInt = pointer.getMethod("getInt", long.class);
			return new int[] {(int) getInt.invoke(rect, 8L) - (int) getInt.invoke(rect, 0L), (int) getInt.invoke(rect, 12L) - (int) getInt.invoke(rect, 4L)};
		} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
			return null;
		}
	}

	/**
	 * The tour step {@code sizes} on 1.8.9: the GL window ({@code Display}), Minecraft's display size, its main framebuffer, the
	 * scaled GUI size times its scale (it must reach the window's last pixel), the open screen's own size and, on a Flint kit
	 * screen, its size in units times its unit scale all agree; a stale one is a black strip at the window's edge.
	 */
	public static String sizes(Object screen, int sW, int sH, int tW, int tH, int glW, int glH, int mcW, int mcH, int guiW, int guiH,
		double guiScale) throws ReflectiveOperationException {
		// Sizes come in from compiled code: Minecraft's names aren't there at run time.
		List<String> bad = new ArrayList<>();
		if (glW != mcW || glH != mcH) {
			bad.add("minecraft " + mcW + "x" + mcH + " != GL window " + glW + "x" + glH);
		}
		if (tW != glW || tH != glH) {
			bad.add("main target " + tW + "x" + tH + " != window " + glW + "x" + glH);
		}
		// What the player sees: the window's client area on screen must be what Minecraft draws (a stale size leaves an undrawn
		// strip at the right or top edge, which a screenshot of the render target never shows).
		int[] client = clientSize();
		String seen = client == null ? "?" : client[0] + "x" + client[1];
		if (client != null && client[0] > 0 && client[1] > 0 && (client[0] != glW || client[1] != glH)) {
			bad.add("client area " + seen + " != GL window " + glW + "x" + glH);
		}
		int coverW = (int) Math.round(guiW * guiScale);
		int coverH = (int) Math.round(guiH * guiScale);
		if (coverW < glW || coverH < glH) {
			bad.add("gui " + guiW + "x" + guiH + " x " + guiScale + " covers " + coverW + "x" + coverH + " < " + glW + "x" + glH);
		}
		String kit = "";
		if (screen != null) {
			float menu = menuUnits(screen);
			if (menu > 0) {
				// A screen laid out in menu units (Flint's title: MenuScale): its size times the menu scale must reach the edge.
				if (Math.round(sW * menu) < glW - menu || Math.round(sH * menu) < glH - menu) {
					bad.add("menu " + sW + "x" + sH + " x " + menu + " short of " + glW + "x" + glH);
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
				if (Math.round(uw * s) < glW || Math.round(uh * s) < glH) {
					bad.add("kit " + uw + "x" + uh + " x " + s + " short of " + glW + "x" + glH);
				}
			}
		}
		String all = "client " + seen + " GL " + glW + "x" + glH + " minecraft " + mcW + "x" + mcH + " target " + tW + "x" + tH + " gui " + guiW + "x" + guiH + " x " + guiScale + kit;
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
