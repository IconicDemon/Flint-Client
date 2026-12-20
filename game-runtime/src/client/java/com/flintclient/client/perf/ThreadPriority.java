package com.flintclient.client.perf;

/**
 * The priority of Flint's background threads (loaders, decoders, watchers, writers): below the game's own threads, never at the
 * bottom.
 *
 * <p>On Windows, Java's lowest priorities ({@link Thread#MIN_PRIORITY}, and {@code MIN_PRIORITY + 1}) become the system's lowest
 * thread priority, which a busy computer can leave without the processor for seconds (Windows only lifts a starved thread after
 * about four). A thread left like that in the middle of its Java work holds up the whole game: every garbage collection pause
 * (a JVM safepoint) waits until all threads reach it, and a lock that thread holds (a class being loaded, say) waits with it.
 * {@code NORM_PRIORITY - 1} is the system's "below normal": still below the render thread and the game's other threads, but
 * never starved by the other programs on the computer. Linux and macOS ignore Java thread priorities by default.
 */
public final class ThreadPriority {
	/** For every Flint background thread. */
	public static final int BACKGROUND = Thread.NORM_PRIORITY - 1;

	private ThreadPriority() {
	}
}
