package com.flintclient.legacy.recap;

import com.flintclient.client.control.feature.clips.FrameIntake;
import com.flintclient.client.control.feature.clips.AudioCapture;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import javax.imageio.ImageIO;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jspecify.annotations.Nullable;

/**
 * A stand-in for the clips engine's intake, for measuring and checking Recap's 1.8.9 capture on its own: the same video clock
 * (frames at {@code fps}), a worker thread that reads every frame the way an encoder does (a full copy out of the mapped
 * memory) and releases it, an optional PNG of one frame (to see what was grabbed), and the game's sound through
 * {@link AudioCapture} (the engine's process loopback: counted, peak level). Dev and QA only ({@code call com.flintclient.legacy.recap.RecapProbe189.on 60 1080}).
 */
public final class RecapProbe189 implements FrameIntake {
	private static final Logger LOG = LogManager.getLogger("Flint");
	private static @Nullable RecapProbe189 current;

	private record Job(ByteBuffer rgba, int w, int h, Runnable release) {
	}

	private final int fps;
	private final int wantH;
	private final ArrayBlockingQueue<Job> queue = new ArrayBlockingQueue<>(RecapGrab189.SLOTS);
	private final Thread worker;
	private final @Nullable AudioCapture audio;
	private volatile long chunks;
	private volatile long loud;
	private volatile int peak;
	private volatile boolean running = true;
	private volatile @Nullable String dumpTo;
	private int capW;
	private int capH;
	private long nextDue;
	private volatile long frames;
	private volatile long bytes;
	private volatile long copyNanos;
	private volatile long audioFrames;
	private volatile long dueCount;

	private RecapProbe189(int fps, int height, boolean sound) {
		this.fps = fps;
		this.wantH = height;
		worker = new Thread(this::work, "Flint Recap probe");
		worker.setDaemon(true);
		worker.setPriority(Thread.MIN_PRIORITY);
		worker.start();
		audio = sound ? AudioCapture.forThisProcess(this::pcm) : null;
	}

	/** Audio thread: one chunk of the game's sound (interleaved stereo s16 at 48 kHz). */
	private void pcm(short[] interleaved) {
		chunks++;
		audioFrames += interleaved.length / 2;
		int max = 0;
		for (short s : interleaved) {
			max = Math.max(max, Math.abs(s));
		}
		if (max > 0) {
			loud++;
			peak = Math.max(peak, max);
		}
	}

	/** Starts the probe: {@code fps} video frames a second at {@code height} (0: the window's). */
	public static String on(int fps, int height) {
		off();
		current = new RecapProbe189(fps, height, true);
		RecapGrab189.intake(current);
		return "probe on " + fps + " fps, height " + height;
	}

	public static String off() {
		RecapProbe189 p = current;
		current = null;
		if (RecapGrab189.intake() == p) {
			RecapGrab189.intake(null);
		}
		if (p != null) {
			p.running = false;
			p.worker.interrupt();
			if (p.audio != null) {
				p.audio.close();
			}
			return p.summary();
		}
		return "probe off";
	}

	/** Writes the next frame the worker reads to {@code path} (PNG, rows flipped to top-down). */
	public static String dump(String path) {
		RecapProbe189 p = current;
		if (p == null) {
			return "probe not running";
		}
		p.dumpTo = path;
		return "dumping to " + path;
	}

	public static String report() {
		RecapProbe189 p = current;
		return p == null ? "probe not running" : p.summary();
	}

	private String summary() {
		long calls = Math.max(1, RecapGrab189.calls);
		String sound = audio == null ? "problem: " + AudioCapture.problem()
			: "chunks=" + chunks + " loud=" + loud + " peak=" + peak + " seconds=" + String.format(java.util.Locale.ROOT, "%.1f", audioFrames / 48000.0);
		return String.format(java.util.Locale.ROOT,
			"Recap probe: %dx%d due=%d delivered=%d read=%d dropped=%d grab avg=%.3f ms max=%.3f ms over %d frames; worker copy avg=%.3f ms; "
				+ "unsupported=%s; sound %s",
			capW, capH, dueCount, RecapGrab189.delivered, frames, RecapGrab189.dropped, RecapGrab189.cpuNanos / 1e6 / calls,
			RecapGrab189.maxNanos / 1e6, RecapGrab189.calls, frames == 0 ? 0.0 : copyNanos / 1e6 / frames, RecapGrab189.unsupported(), sound);
	}

	/** Zeroes the grab's counters (before a measured stretch). */
	public static String reset() {
		RecapGrab189.cpuNanos = 0;
		RecapGrab189.calls = 0;
		RecapGrab189.maxNanos = 0;
		RecapGrab189.dropped = 0;
		RecapGrab189.delivered = 0;
		return "counters reset";
	}

	@Override
	public boolean due(long nowNanos, int sourceWidth, int sourceHeight) {
		int h = Math.max(2, (wantH <= 0 ? sourceHeight : Math.min(wantH, sourceHeight)) & ~1);
		capH = h;
		capW = Math.max(2, (int) Math.round(sourceWidth * (h / (double) sourceHeight)) & ~1);
		if (nowNanos < nextDue) {
			return false;
		}
		long period = 1_000_000_000L / fps;
		nextDue = Math.max(nextDue + period, nowNanos - period / 2);
		dueCount++;
		return queue.remainingCapacity() > 0;
	}

	@Override
	public int width() {
		return capW;
	}

	@Override
	public int height() {
		return capH;
	}

	@Override
	public void submit(ByteBuffer rgba, int width, int height, boolean bottomUp, long captureNanos, Runnable release) {
		if (!running || !queue.offer(new Job(rgba, width, height, release))) {
			release.run();
		}
	}

	@Override
	public void unsupported(String why) {
		LOG.warn("Flint Recap probe: unsupported: {}", why);
	}

	private void work() {
		byte[] copy = new byte[0];
		while (running) {
			Job j;
			try {
				j = queue.take();
			} catch (InterruptedException e) {
				break;
			}
			try {
				long t0 = System.nanoTime();
				int n = j.w * j.h * 4;
				if (copy.length != n) {
					copy = new byte[n];
				}
				ByteBuffer b = j.rgba.duplicate();
				b.position(0);
				b.get(copy, 0, n);
				copyNanos += System.nanoTime() - t0;
				frames++;
				bytes += n;
				j.release.run();
				String path = dumpTo;
				if (path != null) {
					dumpTo = null;
					BufferedImage img = new BufferedImage(j.w, j.h, BufferedImage.TYPE_INT_RGB);
					for (int y = 0; y < j.h; y++) {
						int row = (j.h - 1 - y) * j.w * 4;
						for (int x = 0; x < j.w; x++) {
							int o = row + x * 4;
							img.setRGB(x, y, (copy[o] & 0xFF) << 16 | (copy[o + 1] & 0xFF) << 8 | copy[o + 2] & 0xFF);
						}
					}
					File f = new File(path);
					f.getParentFile().mkdirs();
					ImageIO.write(img, "png", f);
					LOG.info("Flint Recap probe: wrote {}", path);
				}
			} catch (Exception e) {
				j.release.run();
				LOG.warn("Flint Recap probe: worker failed", e);
			}
		}
		Job j;
		while ((j = queue.poll()) != null) {
			j.release.run();
		}
	}
}
