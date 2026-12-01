package com.flintclient.client.control.feature.clips;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Screen-share and streaming apps encoding on the NVIDIA GPU right now (Discord Go Live, OBS, Streamlabs, Medal...), from the
 * driver's NVML ({@code nvml.dll}, {@code libnvidia-ml.so.1} on Linux, {@code nvmlDeviceGetEncoderSessions}: every NVENC session with its process id) through the
 * JNA that Minecraft ships, called by reflection so lines without JNA simply report "unknown". Only the apps in
 * {@link #SHARE_APPS} count: NVIDIA's own Instant Replay / ShadowPlay (nvcontainer, NVIDIA Share), any other encoder and
 * this game's own session (Recap) never do. Never on the render thread: the first call loads the library. -1 = unknown (no
 * NVIDIA GPU, no NVML, no JNA, or a call failed); after a failure it stays unknown.
 */
final class GpuEncoders {
	/** Executable names (lower case) of apps that share the screen or stream. QA adds its own with -Dflint.recap.shareApps=a.exe,b.exe. */
	static final Set<String> SHARE_APPS = Set.of("discord.exe", "discordptb.exe", "discordcanary.exe", "obs64.exe", "obs32.exe", "obs.exe",
		"streamlabs obs.exe", "streamlabs desktop.exe", "medal.exe", "medalencoder.exe", "twitchstudio.exe", "xsplit.core.exe",
		"prismlivestudio.exe", "teams.exe", "ms-teams.exe", "zoom.exe", "slack.exe",
		// Linux: /proc/<pid>/comm names (the kernel keeps the first 15 characters)
		"discord", "discordptb", "discordcanary", "vesktop", "obs", "teams-for-linux", "zoom", "slack");
	private static final int MAX_SESSIONS = 32;
	/** nvmlEncoderSessionInfo_t: 8 unsigned ints (session id, pid, vGPU instance, codec, width, height, fps, latency). */
	private static final int INFO_INTS = 8;
	private static final boolean LINUX = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");

	private static boolean broken;
	private static @Nullable Object getSessions;
	private static @Nullable Method invokeInt;
	private static long device;

	private GpuEncoders() {
	}

	/** Sessions on GPU 0 that belong to a screen-share or streaming app (not this game), or -1 when unknown. */
	static synchronized int sharing() {
		if (broken) {
			return -1;
		}
		try {
			if (getSessions == null) {
				Class<?> libClass = Class.forName("com.sun.jna.NativeLibrary");
				Class<?> fnClass = Class.forName("com.sun.jna.Function");
				Object lib = libClass.getMethod("getInstance", String.class).invoke(null, LINUX ? "libnvidia-ml.so.1" : "nvml");
				Method fn = libClass.getMethod("getFunction", String.class);
				Method call = fnClass.getMethod("invokeInt", Object[].class);
				if ((int) call.invoke(fn.invoke(lib, "nvmlInit_v2"), (Object) new Object[0]) != 0) {
					broken = true;
					return -1;
				}
				long[] handle = new long[1];
				if ((int) call.invoke(fn.invoke(lib, "nvmlDeviceGetHandleByIndex_v2"), (Object) new Object[] {0, handle}) != 0 || handle[0] == 0) {
					broken = true;
					return -1;
				}
				device = handle[0];
				invokeInt = call;
				getSessions = fn.invoke(lib, "nvmlDeviceGetEncoderSessions");
			}
			int[] count = {MAX_SESSIONS};
			int[] infos = new int[MAX_SESSIONS * INFO_INTS];
			int rc = (int) invokeInt.invoke(getSessions, (Object) new Object[] {device, count, infos});
			if (rc != 0) {
				return -1;
			}
			long self = ProcessHandle.current().pid();
			Set<String> extra = extraApps();
			int found = 0;
			for (int i = 0; i < Math.min(count[0], MAX_SESSIONS); i++) {
				long pid = Integer.toUnsignedLong(infos[i * INFO_INTS + 1]);
				if (pid == self) {
					continue;
				}
				String name = processName(pid);
				if (name != null && (SHARE_APPS.contains(name) || extra.contains(name))) {
					found++;
				}
			}
			return found;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			broken = true;
			return -1;
		}
	}

	/** A process's executable name in lower case ("discord.exe"; on Linux its /proc/<pid>/comm, "discord"), or null when it can't be read. */
	static @Nullable String processName(long pid) {
		if (LINUX) {
			try {
				return java.nio.file.Files.readString(java.nio.file.Path.of("/proc", Long.toString(pid), "comm")).strip().toLowerCase(Locale.ROOT);
			} catch (java.io.IOException | RuntimeException e) {
				return null;
			}
		}
		return ProcessHandle.of(pid).flatMap(p -> p.info().command()).map(c -> {
			String n = c.replace('\\', '/');
			return n.substring(n.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
		}).orElse(null);
	}

	private static Set<String> extraApps() {
		String p = System.getProperty("flint.recap.shareApps", "");
		if (p.isBlank()) {
			return Set.of();
		}
		return Set.of(p.toLowerCase(Locale.ROOT).split(","));
	}
}
