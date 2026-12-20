package com.flintclient.qa;

import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLEvents;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.system.MemoryStack;

/**
 * The mouse as the window system hands it to the game (SDL lines, 26.3 and newer): a real SDL event pushed on SDL's queue, so
 * it goes through Minecraft's event loop as a real click does, and every layer that hooked that loop (another mod's ImGui
 * editor) sees it first. The real pointer never moves and the window never comes to the front.
 *
 * <p>{@code call com.flintclient.qa.QaOsMouse.move X Y} (window pixels), {@code call com.flintclient.qa.QaOsMouse.button right true}.
 */
public final class QaOsMouse {
	/** Where the last move put the pointer (a button event carries it). */
	private static float lastX;
	private static float lastY;

	private QaOsMouse() {
	}

	private static int windowId() {
		return SDLVideo.SDL_GetWindowID(Minecraft.getInstance().getWindow().handle());
	}

	public static String move(int x, int y) {
		lastX = x;
		lastY = y;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			SDL_Event event = SDL_Event.calloc(stack);
			event.motion().type(SDLEvents.SDL_EVENT_MOUSE_MOTION).windowID(windowId()).x(x).y(y);
			return "sdl move " + x + "," + y + " pushed=" + SDLEvents.SDL_PushEvent(event);
		}
	}

	/** A key through the window system: {@code name} rshift (only that one is needed so far); pressed (true) or let go. */
	public static String key(String name, boolean down) {
		if (!name.equals("rshift")) {
			throw new IllegalArgumentException("key " + name);
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			SDL_Event event = SDL_Event.calloc(stack);
			event.key().set(down ? SDLEvents.SDL_EVENT_KEY_DOWN : SDLEvents.SDL_EVENT_KEY_UP, 0L, windowId(), 0, 229, org.lwjgl.sdl.SDLKeycode.SDLK_RSHIFT,
				down ? (short) org.lwjgl.sdl.SDLKeycode.SDL_KMOD_RSHIFT : (short) 0, (short) 0, down, false);
			return "sdl key " + name + (down ? " down" : " up") + " pushed=" + SDLEvents.SDL_PushEvent(event);
		}
	}

	/** {@code which}: left, right or middle; {@code down}: pressed (true) or let go. */
	public static String button(String which, boolean down) {
		byte button = switch (which) {
			case "left" -> 1;
			case "right" -> 3;
			default -> 2;
		};
		try (MemoryStack stack = MemoryStack.stackPush()) {
			SDL_Event event = SDL_Event.calloc(stack);
			event.button().type(down ? SDLEvents.SDL_EVENT_MOUSE_BUTTON_DOWN : SDLEvents.SDL_EVENT_MOUSE_BUTTON_UP).windowID(windowId())
				.button(button).down(down).clicks((byte) 1).x(lastX).y(lastY);
			return "sdl button " + which + (down ? " down" : " up") + " pushed=" + SDLEvents.SDL_PushEvent(event);
		}
	}
}
