package com.flintclient.qa;

/**
 * Black-box look at Dear ImGui (the UI Axiom's and Flashback's editors draw with), through imgui-java's public API only:
 * how many ImGui windows the last frame drew and whether ImGui wants the mouse and keyboard. An editor that opened shows as
 * windows drawn. For {@code call} steps; "no imgui" without it.
 */
public final class QaImGui {
	private QaImGui() {
	}

	/** Every key binding (any mod's) on Right Shift, as Minecraft's Controls keeps them. */
	public static String rightShift() {
		StringBuilder sb = new StringBuilder("right shift bindings:");
		for (net.minecraft.client.KeyMapping m : net.minecraft.client.Minecraft.getInstance().options.keyMappings) {
			if (m.saveString().equals("key.keyboard.right.shift")) {
				sb.append(' ').append(m.getName());
			}
		}
		return sb.toString();
	}

	public static String state() {
		try {
			Class<?> imgui = Class.forName("imgui.ImGui");
			Object context = imgui.getMethod("getCurrentContext").invoke(null);
			if (context == null || context.getClass().getField("ptr").getLong(context) == 0L) {
				return "imgui: no context";
			}
			Object io = imgui.getMethod("getIO").invoke(null);
			Class<?> type = io.getClass();
			return "imgui: windows=" + type.getMethod("getMetricsRenderWindows").invoke(io) + " wantMouse=" + type.getMethod("getWantCaptureMouse").invoke(io)
				+ " wantKeys=" + type.getMethod("getWantCaptureKeyboard").invoke(io) + " grabbed="
				+ net.minecraft.client.Minecraft.getInstance().mouseHandler.isMouseGrabbed();
		} catch (ClassNotFoundException e) {
			return "no imgui";
		} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
			return "imgui: " + e;
		}
	}
}
