package com.flintclient.client.control.feature.clips;

import org.bytedeco.ffmpeg.global.avcodec;
import org.bytedeco.ffmpeg.global.avformat;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.ffmpeg.global.swresample;
import org.bytedeco.ffmpeg.global.swscale;
import org.bytedeco.javacpp.Loader;

/** Loads FFmpeg's natives (only reached once {@link Natives#present} found the classes). */
final class FfLoad {
	private FfLoad() {
	}

	static void load() {
		Loader.load(avutil.class);
		Loader.load(swresample.class);
		Loader.load(avcodec.class);
		Loader.load(avformat.class);
		Loader.load(swscale.class);
		avutil.av_log_set_level(avutil.AV_LOG_ERROR);
	}
}
