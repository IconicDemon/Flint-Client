package com.flintclient.qa.legacy;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.Display;

/**
 * The game's real window for tours (Windows), on LWJGL 2 or Pylon's SDL 3 alike: {@code call com.flintclient.qa.legacy.QaWindow189.resize 1280 720}
 * sizes the window's client area through user32 (as a player dragging its edge: the window system tells the game, which resizes
 * itself), {@code ...state} logs the window's client size against Minecraft's and the display's, and which window system runs.
 * Dev-only.
 */
public final class QaWindow189 {
	private QaWindow189() {
	}

	private static Pointer hwnd() throws ReflectiveOperationException {
		Object h = Class.forName("com.flintclient.legacy.swap.SwapWindow189").getMethod("hwnd").invoke(null);
		if (h == null) {
			throw new IllegalStateException("no window handle");
		}
		return (Pointer) h;
	}

	public static String resize(int width, int height) throws ReflectiveOperationException {
		Pointer h = hwnd();
		Memory client = new Memory(16);
		Memory outer = new Memory(16);
		Function.getFunction("user32", "GetClientRect").invokeInt(new Object[] {h, client});
		Function.getFunction("user32", "GetWindowRect").invokeInt(new Object[] {h, outer});
		int cw = client.getInt(8) - client.getInt(0);
		int ch = client.getInt(12) - client.getInt(4);
		int ow = outer.getInt(8) - outer.getInt(0);
		int oh = outer.getInt(12) - outer.getInt(4);
		// SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE
		Function.getFunction("user32", "SetWindowPos").invokeInt(new Object[] {h, Pointer.NULL, 0, 0, width + ow - cw, height + oh - ch, 0x2 | 0x4 | 0x10});
		return "resize " + cw + "x" + ch + " -> " + width + "x" + height;
	}

	public static String state() throws ReflectiveOperationException {
		Pointer h = hwnd();
		Memory client = new Memory(16);
		Function.getFunction("user32", "GetClientRect").invokeInt(new Object[] {h, client});
		int cw = client.getInt(8) - client.getInt(0);
		int ch = client.getInt(12) - client.getInt(4);
		long style = Function.getFunction("user32", "GetWindowLongPtrW").invokeLong(new Object[] {h, -16});
		boolean pylon = (Boolean) Class.forName("com.flintclient.legacy.Pylon189").getMethod("active").invoke(null);
		Minecraft mc = Minecraft.getInstance();
		boolean match = mc.width == Display.getWidth() && mc.height == Display.getHeight() && cw == mc.width && ch == mc.height;
		long ex = Function.getFunction("user32", "GetWindowLongPtrW").invokeLong(new Object[] {h, -20});
		Memory cloaked = new Memory(4);
		cloaked.setInt(0, 0);
		// DWMWA_CLOAKED
		Function.getFunction("dwmapi", "DwmGetWindowAttribute").invokeInt(new Object[] {h, 14, cloaked, 4});
		boolean visible = Function.getFunction("user32", "IsWindowVisible").invokeInt(new Object[] {h}) != 0;
		Pointer fg = Function.getFunction("user32", "GetForegroundWindow").invokePointer(new Object[0]);
		Memory outer = new Memory(16);
		Function.getFunction("user32", "GetWindowRect").invokeInt(new Object[] {h, outer});
		return "WINDOW " + (pylon ? "pylon-sdl3" : "lwjgl2") + " client " + cw + "x" + ch + " at " + outer.getInt(0) + "," + outer.getInt(4)
			+ " caption " + ((style & 0xC00000L) == 0xC00000L) + " visible " + visible + " cloaked " + cloaked.getInt(0) + " toolwindow "
			+ ((ex & 0x80L) != 0) + " foreground " + h.equals(fg) + " | display " + Display.getWidth() + "x" + Display.getHeight() + " | minecraft "
			+ mc.width + "x" + mc.height + " | " + (match ? "MATCH" : "MISMATCH");
	}
}
