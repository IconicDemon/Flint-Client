package com.flintclient.client.control.feature.clips;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayDeque;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.jspecify.annotations.Nullable;

/**
 * {@link ClipPlayer} on FFmpeg: a worker thread decodes ahead (at most {@link #AHEAD} frames and about a second of sound held),
 * the render thread only takes what is ready. Opening returns at once; the file is opened on the worker.
 */
final class FfPlayer implements ClipPlayer {
	private static final int AUDIO_AHEAD_BYTES = 48_000 * 4;
	/** Sound held at most while no picture has been decoded yet (a clip whose sound starts first): ten seconds. */
	private static final int AUDIO_BEFORE_PICTURE_BYTES = AUDIO_AHEAD_BYTES * 10;

	private final ClipInfo clip;
	private final Thread thread;
	private final Object lock = new Object();
	private final ArrayDeque<VideoFrame> ahead = new ArrayDeque<>();
	private final ArrayDeque<ByteBuffer> pool = new ArrayDeque<>();
	private final ArrayDeque<byte[]> sound = new ArrayDeque<>();
	private int soundBytes;
	private int soundHeadOffset;
	private volatile boolean open = true;
	private volatile boolean playing = true;
	private volatile @Nullable String error;
	private volatile boolean decodedAll;
	private volatile long seekTo = -1;
	private long generation;
	private @Nullable VideoFrame shown;
	// play clock: position = basePos + (now - baseNanos) while playing
	private long basePos;
	private long baseNanos = System.nanoTime();
	private volatile int width;
	private volatile int height;

	FfPlayer(ClipInfo clip) {
		this.clip = clip;
		this.width = clip.width();
		this.height = clip.height();
		thread = new Thread(this::run, "Flint Recap player");
		thread.setDaemon(true);
		thread.start();
	}

	@Override
	public ClipInfo clip() {
		return clip;
	}

	@Override
	public int width() {
		return width;
	}

	@Override
	public int height() {
		return height;
	}

	@Override
	public long durationMs() {
		return clip.durationMs();
	}

	@Override
	public void seek(long positionMs) {
		long p = Math.max(0, Math.min(durationMs(), positionMs));
		synchronized (lock) {
			basePos = p;
			baseNanos = System.nanoTime();
			seekTo = p;
			generation++;
			clearLocked();
			lock.notifyAll();
		}
	}

	@Override
	public void setPlaying(boolean play) {
		synchronized (lock) {
			if (play == playing) {
				return;
			}
			basePos = positionLocked();
			baseNanos = System.nanoTime();
			playing = play;
			lock.notifyAll();
		}
	}

	@Override
	public boolean playing() {
		return playing;
	}

	@Override
	public long positionMs() {
		synchronized (lock) {
			return positionLocked();
		}
	}

	private long positionLocked() {
		long p = playing ? basePos + (System.nanoTime() - baseNanos) / 1_000_000L : basePos;
		return Math.min(p, durationMs());
	}

	@Override
	public @Nullable VideoFrame frameAt() {
		synchronized (lock) {
			long pos = positionLocked();
			VideoFrame next = ahead.peekFirst();
			if (shown == null && next != null && seekTo < 0) {
				// first frame after open/seek: show it at once
				shown = ahead.pollFirst();
				lock.notifyAll();
				return shown;
			}
			while (next != null && next.ptsMs() <= pos) {
				ahead.pollFirst();
				if (shown != null) {
					pool.add(shown.rgba());
				}
				shown = next;
				next = ahead.peekFirst();
				lock.notifyAll();
			}
			return shown;
		}
	}

	/**
	 * Under the lock: enough sound is held to stop decoding ahead. Until the first picture is decoded, sound doesn't stop the
	 * decoder (up to ten seconds of it): a caller waiting for that picture before it takes sound (the clip view opening, the
	 * tests) would otherwise wait forever on a clip whose sound starts before its first frame.
	 */
	private boolean soundFull() {
		boolean pictured = shown != null || !ahead.isEmpty();
		return soundBytes >= (pictured ? AUDIO_AHEAD_BYTES : AUDIO_BEFORE_PICTURE_BYTES);
	}

	@Override
	public int audioAt(ByteBuffer out) {
		synchronized (lock) {
			if (sound.isEmpty()) {
				return decodedAll ? -1 : 0;
			}
			int written = 0;
			while (out.hasRemaining() && !sound.isEmpty()) {
				byte[] head = sound.peekFirst();
				int n = Math.min(out.remaining(), head.length - soundHeadOffset);
				out.put(head, soundHeadOffset, n);
				soundHeadOffset += n;
				written += n;
				soundBytes -= n;
				if (soundHeadOffset >= head.length) {
					sound.pollFirst();
					soundHeadOffset = 0;
				}
			}
			lock.notifyAll();
			return written;
		}
	}

	@Override
	public boolean finished() {
		return error != null || decodedAll && positionMs() >= durationMs() - 1;
	}

	@Override
	public @Nullable String error() {
		return error;
	}

	@Override
	public void close() {
		open = false;
		synchronized (lock) {
			lock.notifyAll();
		}
	}

	/** Waits for the decoder to let go of the file (tests; the UI never waits). */
	boolean awaitClosed(long millis) throws InterruptedException {
		thread.join(millis);
		return !thread.isAlive();
	}

	private void clearLocked() {
		for (VideoFrame f : ahead) {
			pool.add(f.rgba());
		}
		ahead.clear();
		if (shown != null) {
			pool.add(shown.rgba());
			shown = null;
		}
		sound.clear();
		soundBytes = 0;
		soundHeadOffset = 0;
		decodedAll = false;
	}

	private void run() {
		try (FFmpegFrameGrabber g = new FFmpegFrameGrabber(clip.video().toFile())) {
			// Recap's own MP4s (faststart, two known streams): a short probe opens them at once
			g.setOption("probesize", "262144");
			g.setOption("analyzeduration", "0");
			g.setPixelFormat(avutil.AV_PIX_FMT_RGBA);
			g.setSampleFormat(avutil.AV_SAMPLE_FMT_S16);
			g.setSampleRate(48_000);
			g.setAudioChannels(2);
			g.start();
			width = g.getImageWidth();
			height = g.getImageHeight();
			long gen = -1;
			while (open) {
				long target = seekTo;
				synchronized (lock) {
					if (gen != generation) {
						gen = generation;
					}
				}
				if (target >= 0) {
					g.setTimestamp(target * 1000L);
					synchronized (lock) {
						if (seekTo == target) {
							seekTo = -1;
						}
					}
				}
				synchronized (lock) {
					while (open && seekTo < 0 && (ahead.size() >= AHEAD || soundFull() || decodedAll)) {
						lock.wait(50);
					}
				}
				if (!open) {
					break;
				}
				if (seekTo >= 0) {
					continue;
				}
				Frame f = g.grab();
				if (f == null) {
					synchronized (lock) {
						decodedAll = true;
					}
					continue;
				}
				long pts = g.getTimestamp() / 1000L;
				if (f.image != null && f.image[0] instanceof ByteBuffer src) {
					int w = f.imageWidth;
					int h = f.imageHeight;
					int row = w * 4;
					ByteBuffer dst;
					synchronized (lock) {
						dst = pool.pollFirst();
					}
					if (dst == null || dst.capacity() < row * h) {
						dst = ByteBuffer.allocateDirect(row * h);
					}
					dst.clear();
					for (int y = 0; y < h; y++) {
						ByteBuffer line = src.duplicate();
						line.position(y * f.imageStride).limit(y * f.imageStride + row);
						dst.put(line);
					}
					dst.flip();
					synchronized (lock) {
						if (gen == generation && seekTo < 0) {
							ahead.add(new VideoFrame(pts, w, h, dst));
						} else {
							pool.add(dst);
						}
					}
				} else if (f.samples != null && f.samples[0] instanceof ShortBuffer s) {
					ShortBuffer d = s.duplicate();
					byte[] bytes = new byte[d.remaining() * 2];
					for (int i = 0; d.hasRemaining(); i += 2) {
						short v = d.get();
						bytes[i] = (byte) v;
						bytes[i + 1] = (byte) (v >> 8);
					}
					synchronized (lock) {
						if (gen == generation && seekTo < 0) {
							sound.add(bytes);
							soundBytes += bytes.length;
						}
					}
				}
			}
			g.stop();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception | LinkageError e) {
			error = "Couldn't play this clip: " + e.getMessage();
			com.flintclient.client.FlintLog.LOGGER.warn("Recap: playback", e);
		}
	}
}
