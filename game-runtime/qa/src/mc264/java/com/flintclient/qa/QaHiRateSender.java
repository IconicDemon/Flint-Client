package com.flintclient.qa;

import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLEvents;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_Event;

/**
 * QaHiRate's mouse reports on the SDL lines (26.3 and newer): one mouse-motion event per report pushed on SDL's event queue from
 * the sender thread, as SDL's raw-input thread queues one per report of a captured mouse (relative xrel, as a captured mouse's
 * events carry); Minecraft's event loop takes them as any. The real pointer never moves.
 */
final class QaHiRateSender {
	static final int X0 = 100;
	static final int Y0 = 300;
	private static int windowId;
	/** The sender thread's event (calloc, freed by done). */
	private static SDL_Event event;

	private QaHiRateSender() {
	}

	static String prepare(Minecraft mc) {
		windowId = SDLVideo.SDL_GetWindowID(mc.getWindow().handle());
		return "SDL motion events on SDL's queue (window " + windowId + ")";
	}

	static boolean send(int dx, int pos) {
		if (event == null) {
			event = SDL_Event.calloc();
		}
		event.motion().type(SDLEvents.SDL_EVENT_MOUSE_MOTION).timestamp(0L).windowID(windowId).x(X0 + pos).y(Y0).xrel(dx).yrel(0);
		return SDLEvents.SDL_PushEvent(event);
	}

	static void done() {
		if (event != null) {
			event.free();
			event = null;
		}
	}
}
