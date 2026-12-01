package com.flintclient.client.control.feature.clips;

import static org.bytedeco.ffmpeg.global.avcodec.avcodec_alloc_context3;
import static org.bytedeco.ffmpeg.global.avcodec.avcodec_find_encoder_by_name;
import static org.bytedeco.ffmpeg.global.avcodec.avcodec_free_context;
import static org.bytedeco.ffmpeg.global.avcodec.avcodec_open2;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.bytedeco.ffmpeg.avcodec.AVCodec;
import org.bytedeco.ffmpeg.avcodec.AVCodecContext;
import org.bytedeco.ffmpeg.avutil.AVDictionary;
import org.bytedeco.ffmpeg.avutil.AVRational;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameRecorder;

/**
 * Which H.264 encoders this computer can open, hardware first (NVIDIA NVENC, AMD AMF, Intel Quick Sync), then x264. Each is
 * really opened once (a 256x256 context) on a worker thread; the answer is cached for the session. Only touched after
 * {@link Natives#available}.
 */
final class FfCodecs {
	private static final Map<String, Boolean> OPENS = new ConcurrentHashMap<>();
	private static final boolean ON_WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

	private FfCodecs() {
	}

	/** The encoders to try for a choice, in order. */
	static List<String> candidates(ClipSettings.EncoderChoice choice) {
		if (!ON_WINDOWS) {
			// Linux: NVENC (NVIDIA's driver ships it), then x264. AMF, Quick Sync (Windows' oneVPL) and Media Foundation are
			// Windows-only. h264_vaapi (AMD/Intel) needs VAAPI surfaces uploaded through a hw frames context, which the recorder
			// doesn't do yet, so AMD/Intel encode on the processor here.
			return switch (choice) {
				case NVIDIA, AUTO -> List.of("h264_nvenc", "libx264");
				default -> List.of("libx264");
			};
		}
		List<String> hw = List.of("h264_nvenc", "h264_amf", "h264_qsv");
		return switch (choice) {
			case NVIDIA -> List.of("h264_nvenc", "libx264");
			case AMD -> List.of("h264_amf", "libx264");
			case INTEL -> List.of("h264_qsv", "libx264");
			case WINDOWS -> List.of("h264_mf", "libx264");
			case SOFTWARE -> List.of("libx264");
			default -> {
				List<String> all = new ArrayList<>(hw);
				all.add("libx264");
				yield all;
			}
		};
	}

	/** The first encoder in {@code candidates(choice)} that opens here, or null. */
	static String pick(ClipSettings.EncoderChoice choice) {
		for (String name : candidates(choice)) {
			if (opens(name)) {
				return name;
			}
		}
		return null;
	}

	/** {@link #pick} after {@link Natives#load} succeeded; never throws (a warm-up at game start). */
	static void pickQuietly(ClipSettings.EncoderChoice choice) {
		try {
			if (Natives.loadedOk()) {
				pick(choice);
			}
		} catch (RuntimeException | LinkageError e) {
			com.flintclient.client.FlintLog.LOGGER.debug("Recap: encoder probe", e);
		}
	}

	static boolean opens(String name) {
		return OPENS.computeIfAbsent(name, FfCodecs::tryOpen);
	}

	private static boolean tryOpen(String name) {
		AVCodec codec = avcodec_find_encoder_by_name(name);
		if (codec == null || codec.isNull()) {
			return false;
		}
		AVCodecContext c = avcodec_alloc_context3(codec);
		try {
			c.width(256);
			c.height(256);
			c.pix_fmt(name.equals("libx264") ? avutil.AV_PIX_FMT_YUV420P : avutil.AV_PIX_FMT_NV12);
			c.time_base(new AVRational().num(1).den(60));
			c.framerate(new AVRational().num(60).den(1));
			c.bit_rate(2_000_000);
			return avcodec_open2(c, codec, (AVDictionary) null) >= 0;
		} catch (RuntimeException | LinkageError e) {
			return false;
		} finally {
			avcodec_free_context(c);
		}
	}

	/** Players' names for an encoder. */
	static String describe(String name) {
		if (name == null) {
			return "";
		}
		return switch (name) {
			case "h264_nvenc", "hevc_nvenc" -> "NVIDIA NVENC";
			case "h264_amf", "hevc_amf" -> "AMD AMF";
			case "h264_qsv", "hevc_qsv" -> "Intel Quick Sync";
			case "h264_mf" -> "Media Foundation";
			case "libx264" -> "x264 (processor)";
			default -> name;
		};
	}

	static boolean hardware(String name) {
		return name != null && !name.startsWith("lib");
	}

	/** Sets the encoder's options for a low-latency, constant-rate, keyframe-every-second live stream. */
	static void configureVideo(FFmpegFrameRecorder r, String encoder, int fps, long bitrate, boolean live) {
		r.setVideoCodecName(encoder);
		r.setFrameRate(fps);
		r.setVideoBitrate((int) Math.min(Integer.MAX_VALUE, bitrate));
		// live: a keyframe every half second of frames, so the segment holding the key press closes within about a second
		// even when the game draws fewer frames than the video rate (a save waits for it)
		r.setGopSize(live ? Math.max(1, fps / 2) : fps * 2);
		r.setMaxBFrames(0);
		// NVENC takes the frames as they are grabbed (RGBA) and converts them to YUV on the GPU, so the recorder hands them over
		// without a swscale pass on the processor. RGBA to NV12 at 1080p60 on the encoder thread was about half a core and streamed
		// ~11 MB a frame through the cache, which cost the game 10-35% FPS on a loaded 6-core PC (R14 perf, 11-21). The other
		// encoders keep NV12 or YUV420P.
		r.setPixelFormat(encoder.equals("libx264") ? avutil.AV_PIX_FMT_YUV420P
			: encoder.endsWith("_nvenc") ? avutil.AV_PIX_FMT_RGBA : avutil.AV_PIX_FMT_NV12);
		String rate = Long.toString(bitrate);
		r.setVideoOption("maxrate", rate);
		r.setVideoOption("bufsize", rate);
		switch (encoder.toLowerCase(Locale.ROOT)) {
			case "h264_nvenc" -> {
				r.setVideoOption("preset", live ? "p2" : "p4");
				r.setVideoOption("tune", live ? "ll" : "hq");
				r.setVideoOption("rc", "cbr");
				r.setVideoOption("forced-idr", "1");
				r.setVideoOption("zerolatency", live ? "1" : "0");
			}
			case "h264_amf" -> {
				r.setVideoOption("usage", live ? "lowlatency" : "transcoding");
				r.setVideoOption("quality", live ? "speed" : "balanced");
				r.setVideoOption("rc", "cbr");
			}
			case "h264_qsv" -> {
				r.setVideoOption("preset", live ? "veryfast" : "medium");
				r.setVideoOption("look_ahead", "0");
			}
			case "libx264" -> {
				r.setVideoOption("preset", live ? "ultrafast" : "veryfast");
				r.setVideoOption("tune", "zerolatency");
				r.setVideoOption("threads", live ? "2" : "0");
			}
			default -> {
			}
		}
	}
}
