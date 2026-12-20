package com.flintclient.client.control.hud.render;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * The computer's battery charge for the Battery HUD module: read on a daemon thread every few seconds while the module asks
 * for it (Windows through the system's power status call, reached by reflection through the JNA library Minecraft ships;
 * Linux from {@code /sys/class/power_supply}). -1 on a computer without a battery or where it can't be read. The render
 * thread only reads two volatile fields.
 */
final class BatteryLevel {
	private static final long READ_MILLIS = 5_000L;
	/** The reader stops after this long without being asked (the module was switched off). */
	private static final long IDLE_NANOS = 15_000_000_000L;
	private static volatile int percent = -1;
	private static volatile boolean charging;
	private static volatile long askedAt;
	private static volatile boolean running;
	/** Reading failed for good (no JNA, an unknown system): never start again. */
	private static volatile boolean unavailable;

	private BatteryLevel() {
	}

	/** The charge in percent, or -1; keeps the reader going. */
	static int percent(long nowNanos) {
		askedAt = nowNanos;
		if (!running && !unavailable) {
			start();
		}
		return percent;
	}

	static boolean charging() {
		return charging;
	}

	private static synchronized void start() {
		if (running) {
			return;
		}
		running = true;
		Thread reader = new Thread(BatteryLevel::loop, "Flint battery");
		reader.setDaemon(true);
		reader.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
		reader.start();
	}

	private static void loop() {
		try {
			while (System.nanoTime() - askedAt < IDLE_NANOS) {
				if (!read()) {
					unavailable = true;
					percent = -1;
					return;
				}
				Thread.sleep(READ_MILLIS);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} finally {
			running = false;
		}
	}

	/** One reading; false when this computer can't be read at all. */
	private static boolean read() {
		String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
		if (os.contains("win")) {
			return readWindows();
		}
		if (os.contains("linux")) {
			return readLinux();
		}
		return false;
	}

	private static Object function;
	private static Object memory;
	private static Method invoke;
	private static Method getByte;

	/** {@code GetSystemPowerStatus}: AC line status, battery flag, charge percent (bytes 0, 1, 2). */
	private static boolean readWindows() {
		try {
			if (function == null) {
				Class<?> functionClass = Class.forName("com.sun.jna.Function");
				Class<?> memoryClass = Class.forName("com.sun.jna.Memory");
				function = functionClass.getMethod("getFunction", String.class, String.class).invoke(null, "kernel32", "GetSystemPowerStatus");
				memory = memoryClass.getConstructor(long.class).newInstance(12L);
				invoke = functionClass.getMethod("invokeInt", Object[].class);
				getByte = memoryClass.getMethod("getByte", long.class);
			}
			int ok = (Integer) invoke.invoke(function, (Object) new Object[] {memory});
			if (ok == 0) {
				percent = -1;
				return true;
			}
			int ac = ((Byte) getByte.invoke(memory, 0L)) & 0xFF;
			int flag = ((Byte) getByte.invoke(memory, 1L)) & 0xFF;
			int life = ((Byte) getByte.invoke(memory, 2L)) & 0xFF;
			if ((flag & 128) != 0 || flag == 255 || life > 100) {
				percent = -1;
				return true;
			}
			charging = ac == 1 && ((flag & 8) != 0 || life < 100);
			percent = life;
			return true;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			return false;
		}
	}

	private static boolean readLinux() {
		Path root = Paths.get("/sys/class/power_supply");
		if (!Files.isDirectory(root)) {
			return false;
		}
		try (DirectoryStream<Path> supplies = Files.newDirectoryStream(root, "BAT*")) {
			for (Path battery : supplies) {
				Path capacity = battery.resolve("capacity");
				if (Files.isReadable(capacity)) {
					percent = Math.max(0, Math.min(100, Integer.parseInt(new String(Files.readAllBytes(capacity), StandardCharsets.US_ASCII).trim())));
					Path status = battery.resolve("status");
					charging = Files.isReadable(status)
						&& new String(Files.readAllBytes(status), StandardCharsets.US_ASCII).trim().equalsIgnoreCase("charging");
					return true;
				}
			}
			percent = -1;
			return true;
		} catch (java.io.IOException | RuntimeException e) {
			return false;
		}
	}
}
