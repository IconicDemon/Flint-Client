package com.flintclient.qa;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWCursorPosCallback;
import org.lwjgl.glfw.GLFWMouseButtonCallback;

/**
 * The mouse as the window system hands it to the game (GLFW lines): an event goes through the window's installed callbacks, the
 * same chain a real click runs, so every layer that hooked them (another mod's ImGui editor, then Minecraft's handler) sees it.
 * The real pointer never moves and the window never comes to the front.
 *
 * <p>{@code call com.flintclient.qa.QaOsMouse.move X Y} (window pixels), {@code call com.flintclient.qa.QaOsMouse.button right true}.
 */
public final class QaOsMouse {
	private QaOsMouse() {
	}

	public static String move(int x, int y) {
		long window = GLFW.glfwGetCurrentContext();
		GLFWCursorPosCallback callback = GLFW.glfwSetCursorPosCallback(window, null);
		GLFW.glfwSetCursorPosCallback(window, callback);
		if (callback == null) {
			return "glfw: no cursor callback";
		}
		callback.invoke(window, x, y);
		return "glfw move " + x + "," + y + hoverByPosition();
	}

	/**
	 * The hidden QA desktop never has the real pointer over the game window, so GLFW says the window isn't hovered and Dear
	 * ImGui (Flashback's editor, Axiom's), which asks GLFW which of its windows the pointer is over, would see no window under
	 * the pointer whatever events arrive. QA only: ImGui is told to find that window from the pointer's position instead (as it
	 * does on a backend that can't say), so a moved pointer is over what it is over. Nothing without ImGui.
	 */
	private static String hoverByPosition() {
		try {
			Class<?> imgui = Class.forName("imgui.ImGui");
			Object context = imgui.getMethod("getCurrentContext").invoke(null);
			if (context == null || context.getClass().getField("ptr").getLong(context) == 0L) {
				return "";
			}
			Object io = imgui.getMethod("getIO").invoke(null);
			int flag = Class.forName("imgui.flag.ImGuiBackendFlags").getField("HasMouseHoveredViewport").getInt(null);
			int flags = (int) io.getClass().getMethod("getBackendFlags").invoke(io);
			io.getClass().getMethod("setBackendFlags", int.class).invoke(io, flags & ~flag);
			return (flags & flag) != 0 ? " (imgui: hover by position)" : "";
		} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
			return " (imgui: " + e + ")";
		}
	}

	/** A key through the window's key callback: {@code name} rshift (only that one is needed so far); pressed (true) or let go. */
	public static String key(String name, boolean down) {
		if (!name.equals("rshift")) {
			throw new IllegalArgumentException("key " + name);
		}
		long window = GLFW.glfwGetCurrentContext();
		org.lwjgl.glfw.GLFWKeyCallback callback = GLFW.glfwSetKeyCallback(window, null);
		GLFW.glfwSetKeyCallback(window, callback);
		if (callback == null) {
			return "glfw: no key callback";
		}
		callback.invoke(window, GLFW.GLFW_KEY_RIGHT_SHIFT, 0x36, down ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE, down ? GLFW.GLFW_MOD_SHIFT : 0);
		return "glfw key " + name + (down ? " down" : " up");
	}

	/** {@code which}: left, right or middle; {@code down}: pressed (true) or let go. */
	public static String button(String which, boolean down) {
		long window = GLFW.glfwGetCurrentContext();
		GLFWMouseButtonCallback callback = GLFW.glfwSetMouseButtonCallback(window, null);
		GLFW.glfwSetMouseButtonCallback(window, callback);
		if (callback == null) {
			return "glfw: no button callback";
		}
		int button = switch (which) {
			case "left" -> GLFW.GLFW_MOUSE_BUTTON_LEFT;
			case "right" -> GLFW.GLFW_MOUSE_BUTTON_RIGHT;
			default -> GLFW.GLFW_MOUSE_BUTTON_MIDDLE;
		};
		callback.invoke(window, button, down ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE, 0);
		return "glfw button " + which + (down ? " down" : " up");
	}
}
