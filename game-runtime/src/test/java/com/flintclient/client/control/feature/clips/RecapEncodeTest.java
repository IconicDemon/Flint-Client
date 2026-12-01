package com.flintclient.client.control.feature.clips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Recap really encoding (FFmpeg in-process, the natives the Flint app provisions; Windows x86-64): the live segment ring with
 * sound, a save joined without re-encoding, playback decoding ahead, and the offline FrameSink.
 */
class RecapEncodeTest {
	private static final int W = 320;
	private static final int H = 180;
	/** Outside the tests' temp folders: Windows keeps loaded DLLs locked, so JUnit couldn't delete them afterwards. */
	private static final Path NATIVES = Path.of(System.getProperty("java.io.tmpdir"), "flint-recap-test-natives");

	@Test
	void liveBufferSaveAndPlayBack(@TempDir Path dir) throws Exception {
		assumeTrue(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).matches(".*(win|linux).*") && "amd64".equals(System.getProperty("os.arch")));
		assertTrue(Natives.load(NATIVES), Natives.problem());
		String encoder = FfCodecs.pick(ClipSettings.EncoderChoice.AUTO);
		assertNotNull(encoder, "x264 at least opens");
		System.out.println("Recap test encoder: " + encoder);

		FfLive live;
		try {
			live = FfLive.start(dir.resolve("buf"), W, H, 30, encoder, 1_000_000, true, 30);
		} catch (Exception busy) {
			// the GPU encoder can be busy (other games on this PC): the engine falls back to x264, and so does the test
			System.out.println("Recap test: " + encoder + " busy (" + busy + "), x264 instead");
			encoder = "libx264";
			live = FfLive.start(dir.resolve("buf2"), W, H, 30, encoder, 1_000_000, true, 30);
		}
		AtomicInteger released = new AtomicInteger();
		ByteBuffer frame = ByteBuffer.allocateDirect(W * H * 4);
		// Frames are stamped with the real time they're handed over, as the game's grabber does, so video and sound share the
		// wall clock even when the encoder is starved (other games on the PC using the GPU encoder): then fewer frames get in,
		// never a stream that drifts from its sound. 120 frames (four keyframes) or 30 s, whichever comes first.
		long t0 = System.nanoTime();
		long period = 1_000_000_000L / 30;
		int frames = 0;
		while (frames < 120 && System.nanoTime() - t0 < 30_000_000_000L) {
			// one buffer: the previous frame's memory must be handed back before it's rewritten (as the grabber's PBOs are)
			while (released.get() < frames) {
				Thread.sleep(1);
			}
			frame.clear();
			for (int p = 0; p < W * H; p++) {
				frame.put((byte) (frames * 2)).put((byte) (p % W)).put((byte) 80).put((byte) 255);
			}
			frame.flip();
			while (!live.hasRoom()) {
				Thread.sleep(1);
			}
			assertTrue(live.offer(new FfLive.VFrame(frame, W, H, frames % 2 == 0, System.nanoTime(), released::incrementAndGet)));
			if (frames % 3 == 0) {
				live.offerPcm(new short[1600 * 2]);
			}
			frames++;
			long next = t0 + frames * period;
			while (System.nanoTime() < next) {
				Thread.sleep(1);
			}
		}
		live.close();
		assertEquals(frames, released.get(), "every frame's memory was handed back");
		live.index();
		assertTrue(live.ring.size() >= 2, "one-second segments: " + live.ring.size());

		Path out = dir.resolve("clip.mp4");
		List<SegmentRing.Segment> picked = live.ring.pick(live.ring.end() - 2, live.ring.end());
		long began = System.nanoTime();
		FfSave.Joined joined = FfSave.join(picked, live.dir, out);
		long joinMs = (System.nanoTime() - began) / 1_000_000L;
		System.out.println("Recap test join: " + joinMs + " ms, " + Files.size(out) + " bytes");
		assertTrue(joined.audio());
		// The clip's time zero is its first video frame, and its start on the buffer's clock is that frame's (the epoch the
		// clip and its POV sidecars get): the first segment starts there, to the frame.
		assertEquals(picked.get(0).start(), joined.start(), 1.0 / 30, "the clip starts at its first segment's first frame");
		try (FFmpegFrameGrabber g = new FFmpegFrameGrabber(out.toFile())) {
			g.start();
			org.bytedeco.ffmpeg.avformat.AVFormatContext mp4 = g.getFormatContext();
			for (int i = 0; i < mp4.nb_streams(); i++) {
				org.bytedeco.ffmpeg.avformat.AVStream st = mp4.streams(i);
				double startsAt = st.start_time() * (double) st.time_base().num() / st.time_base().den();
				if (st.codecpar().codec_type() == org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_VIDEO) {
					assertEquals(0, startsAt, 0.001, "video starts at the clip's zero");
				} else {
					assertTrue(startsAt >= -0.001, "no sound before the first frame: " + startsAt);
				}
			}
			assertEquals("mov,mp4,m4a,3gp,3g2,mj2", g.getFormat());
			assertEquals(W, g.getImageWidth());
			assertEquals(H, g.getImageHeight());
			assertEquals(2, g.getAudioChannels());
			double seconds = g.getLengthInTime() / 1e6;
			assertTrue(seconds >= 0.9 && seconds <= 31, "whole segments covering the last two seconds: " + seconds);
			g.stop();
		}

		// play it back: frames come ahead, in order
		ClipInfo info = new ClipInfo("t", "", 0, 0, 2000, Files.size(out), W, H, 30, true, "test", "", out, null, null);
		FfPlayer player = new FfPlayer(info);
		try {
			// Polls for up to 20 s: the decoder thread starts late on a loaded machine (a fixed 5 s failed under parallel builds).
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
			ClipPlayer.VideoFrame f = null;
			while (f == null && System.nanoTime() < deadline) {
				f = player.frameAt();
				Thread.sleep(5);
			}
			assertNotNull(f, "a first frame within moments: " + player.error());
			assertEquals(W, f.width());
			assertEquals(W * H * 4, f.rgba().remaining());
			ByteBuffer pcm = ByteBuffer.allocate(48_000);
			int got = 0;
			while (got <= 0 && System.nanoTime() < deadline) {
				got = player.audioAt(pcm);
				Thread.sleep(5);
			}
			assertTrue(got > 0, "sound decoded too");
		} finally {
			player.close();
			assertTrue(player.awaitClosed(5000), "the decoder let go of the file");
		}
	}

	/**
	 * A clip whose sound starts well before its first picture (two seconds): the player still shows the picture without anyone
	 * taking the sound first. It used to stop decoding once a second of sound was held, so a viewer waiting for the first frame
	 * waited forever (RecapEncodeTest under load: "a first frame within moments: null").
	 */
	@Test
	void playerShowsThePictureOfAClipWhoseSoundStartsFirst(@TempDir Path dir) throws Exception {
		assumeTrue(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).matches(".*(win|linux).*") && "amd64".equals(System.getProperty("os.arch")));
		assertTrue(Natives.load(NATIVES), Natives.problem());
		Path out = dir.resolve("late-picture.mp4");
		try (org.bytedeco.javacv.FFmpegFrameRecorder r = new org.bytedeco.javacv.FFmpegFrameRecorder(out.toFile(), W, H, 2)) {
			r.setFormat("mp4");
			r.setVideoCodecName("libx264");
			r.setPixelFormat(org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_YUV420P);
			r.setFrameRate(30);
			r.setAudioCodec(org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_AAC);
			r.setSampleRate(48_000);
			r.setAudioChannels(2);
			r.start();
			for (int i = 0; i < 30; i++) {
				r.recordSamples(48_000, 2, java.nio.ShortBuffer.wrap(new short[4800 * 2]));
			}
			ByteBuffer px = ByteBuffer.allocateDirect(W * H * 4);
			for (int i = 0; i < 15; i++) {
				r.setTimestamp(2_000_000L + i * 1_000_000L / 30);
				px.clear();
				r.recordImage(W, H, org.bytedeco.javacv.Frame.DEPTH_UBYTE, 4, W * 4, org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_RGBA, px);
			}
			r.stop();
		}
		ClipInfo info = new ClipInfo("late", "", 0, 0, 3000, Files.size(out), W, H, 30, true, "test", "", out, null, null);
		FfPlayer player = new FfPlayer(info);
		try {
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
			ClipPlayer.VideoFrame f = null;
			while (f == null && System.nanoTime() < deadline && player.error() == null) {
				f = player.frameAt();
				Thread.sleep(5);
			}
			assertNotNull(f, "the picture, though nobody took the sound: " + player.error());
		} finally {
			player.close();
			assertTrue(player.awaitClosed(5000), "the decoder let go of the file");
		}
	}

	@Test
	void frameSinkEncodesOffline(@TempDir Path dir) throws Exception {
		assumeTrue(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).matches(".*(win|linux).*") && "amd64".equals(System.getProperty("os.arch")));
		assertTrue(Natives.load(NATIVES), Natives.problem());
		String encoder = FfCodecs.pick(ClipSettings.EncoderChoice.AUTO);
		Path pcm = dir.resolve("a.pcm");
		Files.write(pcm, new byte[48_000 * 4 * 2]);
		Path out = dir.resolve("pov.mp4");
		FfSink sink = new FfSink(new FrameSink.Spec(W, H, 60, out, ClipSettings.Quality.MEDIUM, pcm), encoder);
		ByteBuffer frame = ByteBuffer.allocateDirect(W * H * 4);
		long began = System.nanoTime();
		for (int i = 0; i < 120; i++) {
			frame.clear();
			while (frame.hasRemaining()) {
				frame.put((byte) i);
			}
			frame.flip();
			sink.pushFrame(frame, true);
		}
		Path done = sink.end().get(30, TimeUnit.SECONDS);
		long ms = (System.nanoTime() - began) / 1_000_000L;
		System.out.println("Recap test sink: 2 s of 60 fps in " + ms + " ms with " + encoder);
		assertEquals(out, done);
		assertEquals(120, sink.framesPushed());
		try (FFmpegFrameGrabber g = new FFmpegFrameGrabber(out.toFile())) {
			g.start();
			assertEquals(2, g.getAudioChannels());
			double seconds = g.getLengthInTime() / 1e6;
			assertTrue(seconds > 1.8 && seconds < 2.3, "two seconds: " + seconds);
			g.stop();
		}
	}
}
