package com.flintclient.client.control.feature.clips;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import org.bytedeco.ffmpeg.global.avcodec;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameRecorder;
import org.jspecify.annotations.Nullable;

/**
 * The live replay buffer: one in-process FFmpeg encoder (hardware first) writing one-second MPEG-TS segments (a keyframe each)
 * with the game's sound into {@code dir}, and the index of what is on disk ({@link #ring}). All encoding runs on its own
 * low-priority thread; the render thread only {@link #offer}s finished readbacks (never waits: a full queue drops that
 * capture frame). Memory: the queue holds at most {@link #QUEUE} frames (mapped GPU memory the grabber owns) plus one buffer for turning bottom-up frames.
 */
final class FfLive implements AutoCloseable {
	static final int QUEUE = 3;
	static final int RATE = 48_000;
	private static final long AUDIO_LATENCY_NANOS = 200_000_000L;

	record VFrame(ByteBuffer rgba, int width, int height, boolean bottomUp, long nanos, Runnable release) {
	}

	final Path dir;
	final int width;
	final int height;
	final int fps;
	final String encoder;
	final boolean audio;
	final long startNanos;
	final long startEpochMs;
	final SegmentRing ring = new SegmentRing();
	/** Saves in progress: while above zero no segment is deleted. */
	final java.util.concurrent.atomic.AtomicInteger holds = new java.util.concurrent.atomic.AtomicInteger();

	private final ArrayBlockingQueue<VFrame> frames = new ArrayBlockingQueue<>(QUEUE);
	private final ConcurrentLinkedQueue<short[]> pcm = new ConcurrentLinkedQueue<>();
	private final ConcurrentLinkedQueue<Long> pcmNanos = new ConcurrentLinkedQueue<>();
	private final FFmpegFrameRecorder recorder;
	private final Thread thread;
	private volatile boolean running = true;
	private volatile @Nullable String error;
	private volatile long keepSeconds;
	private volatile float volume = 1;
	volatile long framesEncoded;
	volatile long dropped;
	volatile long offered;
	private long lastPts = -1;
	private long audioFrames;
	private @Nullable ByteBuffer flip;
	private volatile int @Nullable [] thumb;
	private volatile int thumbW;
	private volatile int thumbH;
	private long lastThumb;

	private FfLive(Path dir, int width, int height, int fps, String encoder, long bitrate, boolean audio, int keepSeconds) throws IOException {
		this.dir = dir;
		this.width = width;
		this.height = height;
		this.fps = fps;
		this.encoder = encoder;
		this.audio = audio;
		this.keepSeconds = keepSeconds;
		Files.createDirectories(dir);
		recorder = new FFmpegFrameRecorder(dir.resolve("seg%06d.ts").toString(), width, height, audio ? 2 : 0);
		recorder.setFormat("segment");
		FfCodecs.configureVideo(recorder, encoder, fps, bitrate, true);
		if (audio) {
			recorder.setAudioCodec(avcodec.AV_CODEC_ID_AAC);
			recorder.setSampleRate(RATE);
			recorder.setAudioChannels(2);
			recorder.setAudioBitrate(160_000);
		}
		recorder.setOption("segment_time", "1");
		recorder.setOption("segment_format", "mpegts");
		recorder.setOption("segment_list", dir.resolve("segments.csv").toString());
		recorder.setOption("segment_list_type", "csv");
		recorder.setOption("reset_timestamps", "0");
		recorder.start();
		startNanos = System.nanoTime();
		startEpochMs = System.currentTimeMillis();
		thread = new Thread(this::run, "Flint Recap encoder");
		thread.setDaemon(true);
		// below the render thread, but not at the bottom: at MIN_PRIORITY a busy computer starved the encoder for seconds (no frame
		// encoded, the stall watchdog restarted the buffer and F8 saved nothing: owner's 26.2 server and R15 1.21.1 at 95% CPU)
		thread.setPriority(Thread.NORM_PRIORITY - 1);
		thread.start();
	}

	static FfLive start(Path dir, int width, int height, int fps, String encoder, long bitrate, boolean audio, int keepSeconds) throws IOException {
		return new FfLive(dir, width, height, fps, encoder, bitrate, audio, keepSeconds);
	}

	void keep(int seconds, float volume) {
		keepSeconds = seconds;
		this.volume = volume;
	}

	/** Render thread: hands a finished readback over, or returns false (queue full: the caller releases it now). */
	boolean offer(VFrame f) {
		if (!running) {
			return false;
		}
		offered++;
		boolean ok = frames.offer(f);
		if (!ok) {
			dropped++;
		}
		return ok;
	}

	/** Free room for one more frame. */
	boolean hasRoom() {
		return running && frames.remainingCapacity() > 0;
	}

	/** Audio thread: interleaved stereo s16 at 48 kHz, captured just now. */
	void offerPcm(short[] interleaved) {
		if (running && audio) {
			pcmNanos.add(System.nanoTime());
			pcm.add(interleaved);
		}
	}

	@Nullable String error() {
		return error;
	}

	boolean running() {
		return running && thread.isAlive();
	}

	/** Seconds of video since the start (the video clock) for a {@link System#nanoTime}. */
	double videoSeconds(long nanos) {
		return (nanos - startNanos) / 1e9;
	}

	/** The latest small picture of the game (ARGB, about 320 px wide) for thumbnails, or null before the first frame. */
	int @Nullable [] thumb() {
		return thumb;
	}

	int thumbWidth() {
		return thumbW;
	}

	int thumbHeight() {
		return thumbH;
	}

	private void run() {
		long lastIndex = 0;
		long lastReport = System.nanoTime();
		try {
			while (running) {
				VFrame f = frames.poll(20, TimeUnit.MILLISECONDS);
				if (f != null) {
					try {
						encode(f);
					} finally {
						f.release.run();
					}
				}
				writeAudio(System.nanoTime());
				long now = System.nanoTime();
				if (now - lastIndex > 400_000_000L) {
					lastIndex = now;
					index();
				}
				if (now - lastReport > 10_000_000_000L && now - startNanos < 65_000_000_000L) {
					lastReport = now;
					com.flintclient.client.FlintLog.LOGGER.info("Recap: {} s in: {} frames offered, {} encoded, {} dropped, {} queued, {} s of sound, {} segments",
						(now - startNanos) / 1_000_000_000L, offered, framesEncoded, dropped, frames.size(), audioFrames / RATE, ring.size());
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Throwable e) {
			error = e.toString();
			com.flintclient.client.FlintLog.LOGGER.warn("Recap: the encoder stopped", e);
		} finally {
			running = false;
			VFrame f;
			while ((f = frames.poll()) != null) {
				f.release.run();
			}
			try {
				recorder.stop();
				recorder.release();
			} catch (Exception e) {
				com.flintclient.client.FlintLog.LOGGER.debug("Recap: closing the encoder", e);
			}
			index();
		}
	}

	private void encode(VFrame f) throws Exception {
		long pts = Math.round((f.nanos - startNanos) * (double) fps / 1e9);
		if (pts <= lastPts) {
			return;
		}
		ByteBuffer src = f.rgba.duplicate().order(ByteOrder.nativeOrder());
		int row = f.width * 4;
		thumbnail(src, f.width, f.height, f.bottomUp);
		recorder.setTimestamp(pts * 1_000_000L / fps);
		if (f.bottomUp && recorder.getPixelFormat() == avutil.AV_PIX_FMT_RGBA) {
			// rows bottom-up, and the encoder takes RGBA as it is (NVENC): no flip copy. The frame is handed over starting at its
			// last row with a negative stride, so the encoder's own upload copy reads it top-down (R15 perf: the 8 MB flip a frame
			// on the processor is gone). javacv points the frame at the buffer's first byte, hence the slice that starts there.
			// (The black frames 26.3 once gave came from a negative stride with the pointer still on the first row.)
			int base = src.position();
			ByteBuffer last = src.duplicate();
			last.position(base + (f.height - 1) * row).limit(base + f.height * row);
			recorder.recordImage(f.width, f.height, org.bytedeco.javacv.Frame.DEPTH_UBYTE, 4, -row, avutil.AV_PIX_FMT_RGBA, last.slice());
		} else if (f.bottomUp) {
			// rows bottom-up for an encoder that converts (swscale): copied top-down into Recap's own buffer first (~1 ms).
			ByteBuffer out = flip;
			int size = row * f.height;
			if (out == null || out.capacity() < size) {
				out = ByteBuffer.allocateDirect(size);
				flip = out;
			}
			out.clear();
			int base = src.position();
			for (int y = f.height - 1; y >= 0; y--) {
				ByteBuffer line = src.duplicate();
				line.position(base + y * row).limit(base + y * row + row);
				out.put(line);
			}
			out.flip();
			recorder.recordImage(f.width, f.height, org.bytedeco.javacv.Frame.DEPTH_UBYTE, 4, row, avutil.AV_PIX_FMT_RGBA, out);
		} else {
			recorder.recordImage(f.width, f.height, org.bytedeco.javacv.Frame.DEPTH_UBYTE, 4, row, avutil.AV_PIX_FMT_RGBA, src);
		}
		lastPts = pts;
		framesEncoded++;
	}

	private void thumbnail(ByteBuffer rgba, int w, int h, boolean bottomUp) {
		long now = System.nanoTime();
		if (now - lastThumb < 1_000_000_000L && thumb != null) {
			return;
		}
		lastThumb = now;
		int tw = Math.min(320, w);
		int th = Math.max(1, Math.round(h * (tw / (float) w)));
		int[] px = new int[tw * th];
		int base = rgba.position();
		for (int y = 0; y < th; y++) {
			int sy = Math.min(h - 1, (int) ((y + 0.5f) * h / th));
			for (int x = 0; x < tw; x++) {
				int sx = Math.min(w - 1, (int) ((x + 0.5f) * w / tw));
				int i = base + ((bottomUp ? h - 1 - sy : sy) * w + sx) * 4;
				px[y * tw + x] = 0xFF000000 | (rgba.get(i) & 0xFF) << 16 | (rgba.get(i + 1) & 0xFF) << 8 | rgba.get(i + 2) & 0xFF;
			}
		}
		thumbW = tw;
		thumbH = th;
		thumb = px;
	}

	/** Sound up to the video clock: captured chunks in place, silence where the game played nothing. */
	private void writeAudio(long now) throws Exception {
		if (!audio || lastPts < 0) {
			pcm.clear();
			pcmNanos.clear();
			return;
		}
		short[] chunk;
		while ((chunk = pcm.poll()) != null) {
			Long at = pcmNanos.poll();
			long frames = chunk.length / 2;
			long intended = Math.round(((at == null ? now : at) - startNanos) / 1e9 * RATE) - frames;
			if (intended > audioFrames + RATE / 50) {
				silence(intended - audioFrames);
			}
			long skip = Math.max(0, audioFrames - intended);
			if (skip >= frames) {
				continue;
			}
			short[] use = chunk;
			if (skip > 0 || volume != 1f) {
				use = new short[(int) (frames - skip) * 2];
				for (int i = 0; i < use.length; i++) {
					use[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(chunk[(int) skip * 2 + i] * volume)));
				}
			}
			recorder.recordSamples(RATE, 2, ShortBuffer.wrap(use));
			audioFrames += use.length / 2;
		}
		long due = Math.round((now - AUDIO_LATENCY_NANOS - startNanos) / 1e9 * RATE);
		if (due > audioFrames) {
			silence(due - audioFrames);
		}
	}

	private void silence(long frames) throws Exception {
		while (frames > 0) {
			int n = (int) Math.min(frames, RATE / 10);
			recorder.recordSamples(RATE, 2, ShortBuffer.wrap(new short[n * 2]));
			audioFrames += n;
			frames -= n;
		}
	}

	/** Reads the segment list and deletes segments older than the longest clip can need. */
	void index() {
		try {
			Path csv = dir.resolve("segments.csv");
			if (Files.isRegularFile(csv)) {
				ring.addFromCsv(Files.readString(csv, StandardCharsets.UTF_8));
			}
			if (holds.get() > 0) {
				return;
			}
			for (SegmentRing.Segment old : ring.prune(keepSeconds + 3)) {
				Files.deleteIfExists(dir.resolve(old.file()));
			}
		} catch (IOException | RuntimeException e) {
			com.flintclient.client.FlintLog.LOGGER.debug("Recap: segment list", e);
		}
	}

	/** Stops encoding (the last segment is finished and indexed); waits up to two seconds. */
	@Override
	public void close() {
		running = false;
		try {
			thread.join(2000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
