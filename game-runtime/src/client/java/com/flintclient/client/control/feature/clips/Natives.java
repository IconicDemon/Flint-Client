package com.flintclient.client.control.feature.clips;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * Whether FFmpeg (bytedeco JavaCV/JavaCPP and the Windows natives) is on the game's class path: the Flint app provisions it
 * once and adds it at launch. Nothing here touches a bytedeco class until {@link #load} confirms it is present, so a game
 * without it never fails to start a class; Recap then reports {@link ClipStatus.State#NO_ENCODER}.
 */
final class Natives {
	private static volatile @Nullable Boolean loaded;
	private static volatile String problem = "";

	private Natives() {
	}

	/** True when the classes are on the class path (cheap; nothing is loaded). */
	static boolean present() {
		ClassLoader loader = Natives.class.getClassLoader();
		try {
			Class.forName("org.bytedeco.javacpp.Loader", false, loader);
			Class.forName("org.bytedeco.ffmpeg.global.avcodec", false, loader);
			Class.forName("org.bytedeco.javacv.FFmpegFrameRecorder", false, loader);
			return true;
		} catch (ClassNotFoundException | LinkageError e) {
			return false;
		}
	}

	/**
	 * Loads FFmpeg's natives (JavaCPP unpacks them once into {@code cacheDir}; seconds the first time): call on a worker
	 * thread, never the render thread. True when FFmpeg is usable.
	 */
	static synchronized boolean load(Path cacheDir) {
		Boolean done = loaded;
		if (done != null) {
			return done;
		}
		if (!present()) {
			problem = "Recap's video encoder isn't installed yet (the Flint app adds it).";
			loaded = false;
			return false;
		}
		try {
			// JavaCPP calls System.gc() (a whole-game pause) whenever the process's memory passes its limits; Recap frees what it
			// allocates itself, so those limits are off and nothing of Recap's can pause the game.
			for (String p : new String[] {"org.bytedeco.javacpp.maxBytes", "org.bytedeco.javacpp.maxPhysicalBytes"}) {
				if (System.getProperty(p) == null) {
					System.setProperty(p, "0");
				}
			}
			if (System.getProperty("org.bytedeco.javacpp.noPointerGC") == null) {
				System.setProperty("org.bytedeco.javacpp.noPointerGC", "true");
			}
			if (System.getProperty("org.bytedeco.javacpp.cachedir") == null) {
				System.setProperty("org.bytedeco.javacpp.cachedir", cacheDir.toAbsolutePath().toString());
			}
			// JavaCPP's own log goes through slf4j when it's there; keep it quiet otherwise.
			if (System.getProperty("org.bytedeco.javacpp.logger") == null && hasSlf4j()) {
				System.setProperty("org.bytedeco.javacpp.logger", "slf4j");
			}
			long t0 = System.nanoTime();
			FfLoad.load();
			loaded = true;
			com.flintclient.client.FlintLog.LOGGER.info("Recap: FFmpeg loaded in {} ms (natives cache {})", (System.nanoTime() - t0) / 1_000_000L,
				System.getProperty("org.bytedeco.javacpp.cachedir"));
			return true;
		} catch (Throwable e) {
			problem = "Recap's video encoder couldn't start: " + e;
			com.flintclient.client.FlintLog.LOGGER.warn("Recap: FFmpeg didn't load", e);
			loaded = false;
			return false;
		}
	}

	/** 1.8.9 has no slf4j: JavaCPP then keeps its own logger. */
	private static boolean hasSlf4j() {
		try {
			// spelled in two parts: the 1.8.9 build renames "org.slf4j" in shared sources to its relocated copy, which JavaCPP can't use
			Class.forName("org" + ".slf4j.LoggerFactory", false, Natives.class.getClassLoader());
			return true;
		} catch (ClassNotFoundException | LinkageError e) {
			return false;
		}
	}

	/** True once {@link #load} has succeeded (never loads). */
	static boolean loadedOk() {
		return Boolean.TRUE.equals(loaded);
	}

	static String problem() {
		return problem;
	}
}
