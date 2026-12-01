package com.flintclient.client.control.feature.clips;

import java.util.Locale;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * The game's own sound for Recap: what this process (and its children) plays, as Windows mixes it, captured with WASAPI
 * process loopback (Windows 10 2004 or later): the real mix (music, HRTF, every mod's sounds), the player's audio device
 * untouched, nothing else on the computer recorded (Discord, browser). On Linux, the default output's monitor through PulseAudio or
 * PipeWire ({@link PulseMonitor}: the whole output mix, Linux has no per-process loopback). Interleaved stereo s16 at 48 kHz goes to the consumer
 * on Recap's audio thread.
 */
public interface AudioCapture extends AutoCloseable {

	@Override
	void close();

	/** Starts capturing this process's sound, or returns null when this system can't ({@link #problem} says why). */
	static @Nullable AudioCapture forThisProcess(Consumer<short[]> sink) {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("linux")) {
			try {
				return PulseMonitor.start(sink);
			} catch (Throwable e) {
				Holder.problem = "Game sound in clips needs PulseAudio or PipeWire (" + e.getMessage() + ").";
				com.flintclient.client.FlintLog.LOGGER.warn("Recap: game sound capture didn't start", e);
				return null;
			}
		}
		if (!os.contains("win")) {
			Holder.problem = "Game sound in clips needs Windows 10 or later.";
			return null;
		}
		try {
			return WasapiLoopback.start(ProcessHandle.current().pid(), sink);
		} catch (Throwable e) {
			Holder.problem = "Game sound isn't available: " + e.getMessage();
			com.flintclient.client.FlintLog.LOGGER.warn("Recap: game sound capture didn't start", e);
			return null;
		}
	}

	static String problem() {
		return Holder.problem;
	}

	/** Why the last start failed. */
	final class Holder {
		static volatile String problem = "";

		private Holder() {
		}
	}
}
