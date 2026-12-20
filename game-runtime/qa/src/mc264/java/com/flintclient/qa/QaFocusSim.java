package com.flintclient.qa;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLEvents;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_Event;

/**
 * QaFocusSim on the SDL lines (26.3 and newer, dev only): the window's focus-lost and focus-gained events pushed on SDL's
 * event queue, which Minecraft's event loop takes as from an Alt+Tab. SDL's own handling of a real focus change (its
 * minimise-on-focus-loss for exclusive fullscreen) isn't reached this way; the minimise check reads the window's flags. The
 * PC's foreground window, cursor and screen are never touched.
 */
public final class QaFocusSim {
	private static volatile double outAt;
	private static volatile double inAt;
	private static volatile boolean minimised;
	private static volatile String error;

	private QaFocusSim() {
	}

	public static String cycle(String name, int holdMs) {
		long handle = Minecraft.getInstance().getWindow().handle();
		int id = SDLVideo.SDL_GetWindowID(handle);
		outAt = 0;
		inAt = 0;
		minimised = false;
		error = null;
		Thread t = new Thread(() -> {
			SDL_Event event = SDL_Event.calloc();
			try {
				outAt = QaFocus.now();
				event.window().type(SDLEvents.SDL_EVENT_WINDOW_FOCUS_LOST).timestamp(0L).windowID(id).data1(0).data2(0);
				SDLEvents.SDL_PushEvent(event);
				long end = System.nanoTime() + holdMs * 1_000_000L;
				while (System.nanoTime() < end) {
					minimised |= (SDLVideo.SDL_GetWindowFlags(handle) & SDLVideo.SDL_WINDOW_MINIMIZED) != 0;
					Thread.sleep(5);
				}
				inAt = QaFocus.now();
				event.window().type(SDLEvents.SDL_EVENT_WINDOW_FOCUS_GAINED).timestamp(0L).windowID(id).data1(0).data2(0);
				SDLEvents.SDL_PushEvent(event);
			} catch (Exception e) {
				error = e.toString();
			} finally {
				event.free();
			}
		}, "flintqa-focus-sim");
		t.setDaemon(true);
		t.start();
		return "focus sim " + name + ": SDL focus lost now, focus gained in " + holdMs + " ms (window " + id + ")";
	}

	public static String report(String name) throws Exception {
		String line = String.format(Locale.ROOT, "focus-sim %s out=%.3f in=%.3f minimised=%s%s", name, outAt, inAt, minimised,
			error == null ? "" : " error=" + error);
		Files.writeString(Path.of(System.getProperty("flintqa.out", ".")).resolve("focus-sim-" + name + ".txt"), line + "\n",
			StandardCharsets.UTF_8);
		return line;
	}
}
