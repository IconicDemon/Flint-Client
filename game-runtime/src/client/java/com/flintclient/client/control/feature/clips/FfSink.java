package com.flintclient.client.control.feature.clips;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.bytedeco.ffmpeg.global.avcodec;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameRecorder;
import org.bytedeco.javacv.Frame;

/** {@link FrameSink} on FFmpeg: an offline encode (POV export) on the same hardware encoder as the live buffer. */
final class FfSink implements FrameSink {
	private static final ByteBuffer END = ByteBuffer.allocate(0);

	private final Spec spec;
	private final String encoder;
	private final Path part;
	private final ArrayBlockingQueue<ByteBuffer> queue = new ArrayBlockingQueue<>(QUEUE);
	private final ArrayBlockingQueue<ByteBuffer> free = new ArrayBlockingQueue<>(QUEUE + 2);
	private final CompletableFuture<Path> done = new CompletableFuture<>();
	private final Thread thread;
	private volatile boolean cancelled;
	private volatile long pushed;
	private volatile long encoded;
	private volatile long expected;
	private volatile boolean ending;

	FfSink(Spec spec, String encoder) {
		this.spec = spec;
		this.encoder = encoder;
		this.part = spec.output().resolveSibling(spec.output().getFileName() + ".part");
		thread = new Thread(this::run, "Flint Recap export");
		thread.setDaemon(true);
		thread.start();
	}

	@Override
	public void pushFrame(ByteBuffer rgba, boolean bottomUp) throws InterruptedException {
		if (cancelled || ending) {
			throw new IllegalStateException("the export has ended");
		}
		int row = spec.width() * 4;
		int size = row * spec.height();
		ByteBuffer copy = free.poll();
		if (copy == null || copy.capacity() < size) {
			copy = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
		}
		copy.clear();
		ByteBuffer src = rgba.duplicate();
		int base = src.position();
		if (bottomUp) {
			for (int y = spec.height() - 1; y >= 0; y--) {
				ByteBuffer line = src.duplicate();
				line.position(base + y * row).limit(base + y * row + row);
				copy.put(line);
			}
		} else {
			ByteBuffer all = src.duplicate();
			all.limit(base + size);
			copy.put(all);
		}
		copy.flip();
		while (!queue.offer(copy, 100, TimeUnit.MILLISECONDS)) {
			if (cancelled || done.isDone()) {
				throw new IllegalStateException("the export has ended");
			}
		}
		pushed++;
	}

	@Override
	public long framesPushed() {
		return pushed;
	}

	@Override
	public CompletableFuture<Path> end() {
		if (!ending) {
			ending = true;
			expected = pushed;
			queue.offer(END);
		}
		return done;
	}

	@Override
	public double progress() {
		long total = Math.max(1, ending ? expected : pushed);
		return done.isDone() ? 1 : Math.min(0.99, encoded / (double) total);
	}

	@Override
	public void cancel() {
		cancelled = true;
		queue.clear();
		queue.offer(END);
	}

	private void run() {
		InputStream audioIn = null;
		try (FFmpegFrameRecorder rec = open(encoder)) {
			if (spec.audioPcm() != null) {
				audioIn = Files.newInputStream(spec.audioPcm());
			}
			long audioFrames = 0;
			int row = spec.width() * 4;
			while (true) {
				ByteBuffer f = queue.poll(50, TimeUnit.MILLISECONDS);
				if (f == null) {
					if (ending || cancelled) {
						break;
					}
					continue;
				}
				if (f == END || cancelled) {
					break;
				}
				rec.recordImage(spec.width(), spec.height(), Frame.DEPTH_UBYTE, 4, row, avutil.AV_PIX_FMT_RGBA, f);
				free.offer(f);
				encoded++;
				if (audioIn != null) {
					long want = Math.round(encoded * (double) FfLive.RATE / spec.fps());
					audioFrames += pcm(rec, audioIn, want - audioFrames);
				}
			}
			if (cancelled) {
				throw new IOException("cancelled");
			}
			rec.stop();
			Files.move(part, spec.output(), StandardCopyOption.REPLACE_EXISTING);
			done.complete(spec.output());
		} catch (Throwable e) {
			done.completeExceptionally(e);
		} finally {
			if (audioIn != null) {
				try {
					audioIn.close();
				} catch (IOException ignored) {
					// read-only
				}
			}
			try {
				Files.deleteIfExists(part);
			} catch (IOException ignored) {
				// best effort
			}
		}
	}

	/** The recorder, started; the GPU encoder can be busy (other programs share its sessions): x264 then. */
	private FFmpegFrameRecorder open(String name) throws Exception {
		FFmpegFrameRecorder rec = recorder(name);
		try {
			rec.start();
			return rec;
		} catch (Exception busy) {
			rec.release();
			if (!FfCodecs.hardware(name)) {
				throw busy;
			}
			com.flintclient.client.FlintLog.LOGGER.warn("Recap: {} didn't start for an export ({}); using x264", name, busy.toString());
			FFmpegFrameRecorder soft = recorder("libx264");
			soft.start();
			return soft;
		}
	}

	private FFmpegFrameRecorder recorder(String name) {
		FFmpegFrameRecorder rec = new FFmpegFrameRecorder(part.toFile(), spec.width(), spec.height(), spec.audioPcm() != null ? 2 : 0);
		rec.setFormat("mp4");
		rec.setOption("movflags", "+faststart");
		FfCodecs.configureVideo(rec, name, spec.fps(), spec.quality().bitrate(spec.width(), spec.height(), spec.fps()), false);
		if (spec.audioPcm() != null) {
			rec.setAudioCodec(avcodec.AV_CODEC_ID_AAC);
			rec.setSampleRate(FfLive.RATE);
			rec.setAudioChannels(2);
			rec.setAudioBitrate(320_000); // headroom for the AAC encoder: less quantisation overshoot on loud hits
		}
		return rec;
	}

	private static long pcm(FFmpegFrameRecorder rec, InputStream in, long frames) throws Exception {
		if (frames <= 0) {
			return 0;
		}
		byte[] bytes = in.readNBytes((int) frames * 4);
		if (bytes.length < 4) {
			return 0;
		}
		short[] s = new short[bytes.length / 2];
		ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
		rec.recordSamples(FfLive.RATE, 2, ShortBuffer.wrap(s));
		return s.length / 2;
	}
}
