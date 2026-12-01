package com.flintclient.client.control.feature.clips;

import static org.bytedeco.ffmpeg.global.avcodec.av_packet_clone;
import static org.bytedeco.ffmpeg.global.avcodec.av_packet_free;
import static org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_AUDIO;
import static org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_VIDEO;
import static org.bytedeco.ffmpeg.global.avutil.AV_NOPTS_VALUE;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import org.bytedeco.ffmpeg.avcodec.AVPacket;
import org.bytedeco.ffmpeg.avformat.AVFormatContext;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.FFmpegFrameRecorder;

/**
 * Joins buffered segments into one MP4 without re-encoding, in one pass. The segments are MPEG-TS from one encoder session,
 * so their bytes simply follow each other (one stream, one clock): they are appended into one file, which is opened once
 * (stream info read once instead of per segment, which was most of a save's time), and its packets copied into the MP4
 * (faststart) with the clock shifted so the first video frame is at zero: the clip's start time in the buffer (and so the
 * epoch Recap and the POV sidecars give the clip) is that frame's, and sound from before it (the muxer interleaves sound a
 * little ahead of the keyframe a segment starts at, ~40 ms) is left out. A packet that wouldn't move its stream forward is left out, and sound past the
 * last video frame (the muxer interleaves a little ahead) is held back and dropped at the end, so both tracks end together.
 */
final class FfSave {
	private FfSave() {
	}

	/** Result: the video's span in the buffer's time (seconds), size, and whether it has sound. */
	record Joined(double start, double end, int width, int height, boolean audio) {
	}

	static Joined join(List<SegmentRing.Segment> picked, Path segmentDir, Path out) throws IOException {
		return join(picked, segmentDir, out, Double.MAX_VALUE);
	}

	/** As {@link #join}, ending at {@code cutSeconds} (buffer time: video frames from then on are left out). */
	static Joined join(List<SegmentRing.Segment> picked, Path segmentDir, Path out, double cutSeconds) throws IOException {
		if (picked.isEmpty()) {
			throw new IOException("nothing recorded yet");
		}
		Path part = out.resolveSibling(out.getFileName() + ".part");
		Path ts = out.resolveSibling(out.getFileName() + ".ts.part");
		try (OutputStream o = Files.newOutputStream(ts)) {
			for (SegmentRing.Segment s : picked) {
				Files.copy(segmentDir.resolve(s.file()), o);
			}
		}
		ArrayDeque<AVPacket> heldAudio = new ArrayDeque<>();
		try (FFmpegFrameGrabber in = new FFmpegFrameGrabber(ts.toFile())) {
			in.setFormat("mpegts");
			// long enough to find the video stream even when the oldest seconds hold sound only (an encoder restart): without
			// it a 2-minute clip came out with no video track; the probe stops as soon as both streams are known
			in.setOption("analyzeduration", "150000000");
			in.setOption("probesize", "400000000");
			in.start();
			AVFormatContext ctx = in.getFormatContext();
			int streams = ctx.nb_streams();
			int[] types = new int[streams];
			for (int i = 0; i < streams; i++) {
				// MPEG-TS stream tags (0x1b for H.264, 0x0f for AAC) mean nothing in MP4: the MP4 muxer picks its own.
				ctx.streams(i).codecpar().codec_tag(0);
				types[i] = ctx.streams(i).codecpar().codec_type();
			}
			int w = in.getImageWidth();
			int h = in.getImageHeight();
			boolean audio = in.getAudioChannels() > 0;
			long[] last = new long[streams];
			Arrays.fill(last, Long.MIN_VALUE);
			long offset = AV_NOPTS_VALUE;
			int videoStream = -1;
			long videoEnd = Long.MIN_VALUE;
			try (FFmpegFrameRecorder rec = new FFmpegFrameRecorder(part.toFile(), w, h, in.getAudioChannels())) {
				rec.setFormat("mp4");
				rec.setOption("movflags", "+faststart");
				rec.start(ctx);
				AVPacket p;
				while ((p = in.grabPacket()) != null) {
					int i = p.stream_index();
					long dts = p.dts() != AV_NOPTS_VALUE ? p.dts() : p.pts();
					if (i < 0 || i >= streams || dts == AV_NOPTS_VALUE || dts <= last[i]) {
						continue;
					}
					last[i] = dts;
					if (types[i] == AVMEDIA_TYPE_AUDIO) {
						// held until a video frame reaches it (sound past the last frame is dropped at the end)
						heldAudio.add(av_packet_clone(p));
						continue;
					}
					if (types[i] == AVMEDIA_TYPE_VIDEO && p.pts() != AV_NOPTS_VALUE
						&& p.pts() * (double) ctx.streams(i).time_base().num() / ctx.streams(i).time_base().den() > cutSeconds + 0.001) {
						continue;
					}
					if (types[i] != AVMEDIA_TYPE_VIDEO) {
						continue;
					}
					if (offset == AV_NOPTS_VALUE) {
						// the clip's time zero: its first video frame
						offset = dts;
						videoStream = i;
					}
					if (p.pts() != AV_NOPTS_VALUE) {
						videoEnd = Math.max(videoEnd, p.pts() + Math.max(1, p.duration()));
					}
					write(rec, p, offset);
					writeHeldAudio(rec, heldAudio, offset, videoEnd);
				}
				writeHeldAudio(rec, heldAudio, offset, videoEnd);
				rec.stop();
			}
			Files.move(part, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			// The start is the first video frame's own time on the buffer's clock (the segments keep the encoder's timestamps), so
			// the clip's epoch and its time zero are the same moment. The segment list says the same to the frame; it is the
			// fallback should the stream's time ever not be the buffer's (more than a second apart).
			double start = picked.get(0).start();
			if (videoStream >= 0) {
				double first = offset * (double) ctx.streams(videoStream).time_base().num() / ctx.streams(videoStream).time_base().den();
				if (Math.abs(first - start) < 1) {
					start = first;
				}
			}
			return new Joined(start, Math.min(cutSeconds, picked.get(picked.size() - 1).end()), w, h, audio);
		} catch (IOException e) {
			throw e;
		} catch (Exception e) {
			throw new IOException("joining the clip failed: " + e, e);
		} finally {
			for (AVPacket a : heldAudio) {
				av_packet_free(a);
			}
			Files.deleteIfExists(ts);
			Files.deleteIfExists(part);
		}
	}

	/** Held sound up to {@code videoEnd}; sound from before the first video frame ({@code offset}) is dropped. */
	private static void writeHeldAudio(FFmpegFrameRecorder rec, ArrayDeque<AVPacket> heldAudio, long offset, long videoEnd) throws Exception {
		while (!heldAudio.isEmpty() && heldAudio.peekFirst().pts() < videoEnd) {
			AVPacket a = heldAudio.pollFirst();
			try {
				long at = a.dts() != AV_NOPTS_VALUE ? a.dts() : a.pts();
				if (at >= offset) {
					write(rec, a, offset);
				}
			} finally {
				av_packet_free(a);
			}
		}
	}

	private static void write(FFmpegFrameRecorder rec, AVPacket p, long offset) throws Exception {
		long dts = p.dts() != AV_NOPTS_VALUE ? p.dts() : p.pts();
		if (p.pts() != AV_NOPTS_VALUE) {
			p.pts(p.pts() - offset);
		}
		p.dts(dts - offset);
		rec.recordPacket(p);
	}
}
