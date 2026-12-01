package com.flintclient.client.control.feature.clips;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * Game sound on Linux: the default output's monitor ({@code @DEFAULT_MONITOR@}, what the speakers or headset play) recorded
 * through libpulse-simple with JNA's oldest API (Function, Memory), so it runs on every Minecraft line's JNA. Works with
 * PulseAudio and with PipeWire (pipewire-pulse serves the same protocol and the same special name). Linux has no per-process
 * loopback like Windows', so this is the whole output mix. Interleaved stereo s16 at 48 kHz (the server converts) goes to the
 * consumer on Recap's audio thread in 20 ms packets. FFmpeg's own "pulse" input needs the same libpulse.so.0, so it would not
 * reach a computer this can't.
 */
public final class PulseMonitor implements AudioCapture {
	private static final int PA_STREAM_RECORD = 2;
	private static final int PA_SAMPLE_S16LE = 3;
	private static final int RATE = 48_000;
	/** 20 ms of stereo s16. */
	private static final int PACKET_BYTES = RATE / 50 * 4;

	private final Consumer<short[]> sink;
	private final Thread thread;
	private final CountDownLatch started = new CountDownLatch(1);
	private volatile boolean running = true;
	private volatile String failure = "";

	private PulseMonitor(Consumer<short[]> sink) {
		this.sink = sink;
		thread = new Thread(this::run, "Flint Recap audio");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY + 1);
	}

	static PulseMonitor start(Consumer<short[]> sink) throws Exception {
		PulseMonitor m = new PulseMonitor(sink);
		m.thread.start();
		if (!m.started.await(8, TimeUnit.SECONDS)) {
			m.close();
			throw new IllegalStateException("the sound server didn't answer in time");
		}
		if (!m.failure.isEmpty()) {
			throw new IllegalStateException(m.failure);
		}
		return m;
	}

	@Override
	public void close() {
		running = false;
		try {
			thread.join(1000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** libpulse-simple: the versioned name first (no -dev package needed), then JNA's own lookup. */
	static @Nullable NativeLibrary library() {
		for (String name : new String[] {"libpulse-simple.so.0", "pulse-simple"}) {
			try {
				return NativeLibrary.getInstance(name);
			} catch (UnsatisfiedLinkError | RuntimeException ignored) {
				// next
			}
		}
		return null;
	}

	private void run() {
		Pointer stream = null;
		Function read = null;
		Function free = null;
		try {
			NativeLibrary lib = library();
			if (lib == null) {
				failure = "PulseAudio's libpulse-simple.so.0 isn't installed";
				return;
			}
			Function open = lib.getFunction("pa_simple_new");
			read = lib.getFunction("pa_simple_read");
			free = lib.getFunction("pa_simple_free");
			Memory spec = new Memory(12); // pa_sample_spec {format, rate, channels}
			spec.setInt(8, 0);
			spec.setInt(0, PA_SAMPLE_S16LE);
			spec.setInt(4, RATE);
			spec.setByte(8, (byte) 2);
			Memory attr = new Memory(20); // pa_buffer_attr: maxlength, tlength, prebuf, minreq, fragsize
			for (int i = 0; i < 5; i++) {
				attr.setInt(i * 4, -1);
			}
			attr.setInt(16, PACKET_BYTES);
			Memory error = new Memory(4);
			error.setInt(0, 0);
			stream = (Pointer) open.invoke(Pointer.class,
				new Object[] {null, "Flint", PA_STREAM_RECORD, "@DEFAULT_MONITOR@", "Recap game sound", spec, null, attr, error});
			if (stream == null) {
				failure = "the sound server refused the recording (" + error.getInt(0) + ")";
				return;
			}
			started.countDown();
			Memory buf = new Memory(PACKET_BYTES);
			while (running) {
				if (read.invokeInt(new Object[] {stream, buf, (long) PACKET_BYTES, error}) < 0) {
					com.flintclient.client.FlintLog.LOGGER.warn("Recap: game sound stopped (PulseAudio error {})", error.getInt(0));
					break;
				}
				short[] pcm = new short[PACKET_BYTES / 2];
				buf.read(0, pcm, 0, pcm.length);
				sink.accept(pcm);
			}
		} catch (Throwable e) {
			if (failure.isEmpty()) {
				failure = String.valueOf(e.getMessage());
			}
			com.flintclient.client.FlintLog.LOGGER.debug("Recap: PulseAudio capture", e);
		} finally {
			if (stream != null && free != null) {
				try {
					free.invoke(new Object[] {stream});
				} catch (Throwable ignored) {
					// closing
				}
			}
			started.countDown();
		}
	}
}
