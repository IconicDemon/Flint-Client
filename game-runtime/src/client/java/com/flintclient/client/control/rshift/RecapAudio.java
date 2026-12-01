package com.flintclient.client.control.rshift;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.clips.ClipPlayer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.DoubleSupplier;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import org.jspecify.annotations.Nullable;

/**
 * The player's sound: the clip's PCM ({@link ClipPlayer#audioAt}, 48 kHz stereo s16) to the system's default output through Java
 * Sound, on a thread of its own, at the player's volume (scaled here, so the game's own sound settings are untouched). A short
 * line buffer (about 80 ms) keeps it in step with the picture; a seek flushes it. When no output can be opened the clip plays
 * silent.
 */
final class RecapAudio implements Runnable {
	private static final AudioFormat FORMAT = new AudioFormat(48_000, 16, 2, true, false);
	private final ClipPlayer player;
	private final DoubleSupplier volume;
	private final SourceDataLine line;
	private final Thread thread;
	private volatile boolean running = true;
	private volatile boolean flush;
	private long played;

	private RecapAudio(ClipPlayer player, DoubleSupplier volume, SourceDataLine line) {
		this.player = player;
		this.volume = volume;
		this.line = line;
		this.thread = new Thread(this, "Flint Recap sound");
		thread.setDaemon(true);
	}

	/** Starts the clip's sound, or null when there's no output to play it on. */
	static @Nullable RecapAudio start(ClipPlayer player, DoubleSupplier volume) {
		try {
			SourceDataLine line = AudioSystem.getSourceDataLine(FORMAT);
			line.open(FORMAT, 48_000 * 4 * 80 / 1000);
			line.start();
			RecapAudio audio = new RecapAudio(player, volume, line);
			audio.thread.start();
			return audio;
		} catch (Exception | LinkageError e) {
			FlintLog.LOGGER.info("Flint: Recap plays this clip without sound ({})", e.toString());
			return null;
		}
	}

	void flush() {
		flush = true;
	}

	void stop() {
		running = false;
	}

	@Override
	public void run() {
		ByteBuffer buffer = ByteBuffer.allocateDirect(48_000 * 4 / 50).order(ByteOrder.LITTLE_ENDIAN);
		byte[] bytes = new byte[buffer.capacity()];
		try {
			while (running) {
				if (flush) {
					flush = false;
					line.flush();
				}
				if (!player.playing()) {
					Thread.sleep(10);
					continue;
				}
				buffer.clear();
				int n = player.audioAt(buffer);
				if (n <= 0) {
					Thread.sleep(n < 0 ? 40 : 5);
					continue;
				}
				float gain = (float) Math.max(0, Math.min(1, volume.getAsDouble()));
				buffer.position(0).limit(n);
				int samples = n / 2;
				for (int i = 0; i < samples; i++) {
					int s = Math.round(buffer.getShort(i * 2) * gain);
					bytes[i * 2] = (byte) s;
					bytes[i * 2 + 1] = (byte) (s >> 8);
				}
				line.write(bytes, 0, samples * 2);
				played += samples * 2L;
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (RuntimeException e) {
			FlintLog.LOGGER.warn("Flint: Recap's sound stopped", e);
		} finally {
			FlintLog.LOGGER.info("Recap player: {} ms of the clip's sound played", played / (48_000L * 4 / 1000));
			line.stop();
			line.close();
		}
	}
}
