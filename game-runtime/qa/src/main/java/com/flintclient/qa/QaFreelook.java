package com.flintclient.qa;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;

/**
 * Freelook's smoothness, frame by frame (dev only):
 * <ul>
 * <li>{@code call com.flintclient.qa.QaFreelook.begin NAME VIDEO}: from now, every frame's camera (the angles it was placed with,
 * read at the head of the next frame), the player's own angles, the view and the freelook key, and with VIDEO 1 the frame
 * itself (half size, {@code screenshots/fl-NAME/NNNNN.png}).</li>
 * <li>{@code call com.flintclient.qa.QaFreelook.hold true|false}: the freelook key (Left Alt) down or up, as the press step
 * does it.</li>
 * <li>{@code call com.flintclient.qa.QaFreelook.path HZ SECONDS}: a hand on a mouse reporting HZ times a second (whole counts
 * each report): a sweep right, a pause, a sweep back left past the start while looking up and down, with a tremor. Each
 * frame's counts go through Minecraft's own MouseHandler.turnPlayer (sensitivity and every mod hook on the path).</li>
 * <li>{@code call com.flintclient.qa.QaFreelook.end}: writes {@code freelook-NAME.csv}.</li>
 * </ul>
 */
public final class QaFreelook {
	private static final int MAX = 20_000;
	private static final long[] T = new long[MAX];
	private static final float[] CAM_YAW = new float[MAX];
	private static final float[] CAM_PITCH = new float[MAX];
	private static final float[] YAW = new float[MAX];
	private static final float[] PITCH = new float[MAX];
	private static final byte[] VIEW = new byte[MAX];
	private static final boolean[] HELD = new boolean[MAX];
	private static final int[] DX = new int[MAX];
	private static final int[] DY = new int[MAX];
	private static boolean recording;
	private static boolean video;
	private static String name = "run";
	private static long start;
	private static int count;
	private static boolean held;
	private static int lastDx;
	private static int lastDy;
	// The scripted mouse.
	private static boolean moving;
	private static long pathStart;
	private static double pathSeconds;
	private static int hz;
	private static int reportsSent;
	private static long sentX;
	private static long sentY;
	private static Field yRot;
	private static Field xRot;
	private static Field accX;
	private static Field accY;
	private static Method turn;
	private static Method grab;
	private static int grabbed;

	private QaFreelook() {
	}

	public static String begin(String run, int withVideo) throws Exception {
		yRot = QaNames.field(Camera.class, "yRot");
		xRot = QaNames.field(Camera.class, "xRot");
		accX = QaNames.field(MouseHandler.class, "accumulatedDX");
		accY = QaNames.field(MouseHandler.class, "accumulatedDY");
		try {
			turn = QaNames.method(MouseHandler.class, "turnPlayer", double.class);
		} catch (NoSuchMethodException e) {
			// Before 1.21.2 it takes no argument.
			turn = QaNames.method(MouseHandler.class, "turnPlayer");
		}
		grab = null;
		if (withVideo == 1) {
			for (Method m : net.minecraft.client.Screenshot.class.getMethods()) {
				// 26.x: grab(File, String, RenderTarget, int downscale, Consumer); the frames at half size.
				if (m.getName().equals("grab") && m.getParameterCount() == 5 && m.getParameterTypes()[3] == int.class) {
					grab = m;
				}
			}
			Files.createDirectories(out().resolve("screenshots").resolve("fl-" + run));
		}
		name = run;
		video = grab != null;
		count = 0;
		grabbed = 0;
		start = System.nanoTime();
		recording = true;
		return "freelook begin " + run + " video=" + video;
	}

	public static String hold(boolean down) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		int code = com.mojang.blaze3d.platform.InputConstants.getKey("key.keyboard.left.alt").getValue();
		held = down;
		QaInput.hold(code, held);
		QaInput.keyPress(mc, code, (char) 0, held);
		return "freelook key " + (held ? "down" : "up") + " at frame " + count;
	}

	public static String path(int reportsPerSecond, String seconds) {
		hz = reportsPerSecond;
		pathSeconds = Double.parseDouble(seconds);
		reportsSent = 0;
		sentX = 0;
		sentY = 0;
		pathStart = System.nanoTime();
		moving = true;
		return "freelook path " + hz + " Hz for " + seconds + " s from frame " + count;
	}

	/** QaFrames.frame (the head of every runTick): the frame just drawn, then this frame's mouse. */
	public static void frame(Minecraft mc) {
		if (!recording || mc.player == null) {
			return;
		}
		try {
			if (count < MAX) {
				Camera camera = QaGame.mainCamera(mc);
				T[count] = System.nanoTime() - start;
				CAM_YAW[count] = yRot.getFloat(camera);
				CAM_PITCH[count] = xRot.getFloat(camera);
				YAW[count] = mc.player.getYRot();
				PITCH[count] = mc.player.getXRot();
				VIEW[count] = (byte) mc.options.getCameraType().ordinal();
				HELD[count] = held;
				DX[count] = lastDx;
				DY[count] = lastDy;
				if (video) {
					grab.invoke(null, out().toFile(), "fl-" + name + "/" + String.format(Locale.ROOT, "%05d.png", grabbed++),
						QaGame.mainRenderTarget(mc), 2, (java.util.function.Consumer<Object>) m -> {
						});
				}
				count++;
			}
			lastDx = 0;
			lastDy = 0;
			if (moving) {
				double t = (System.nanoTime() - pathStart) / 1e9;
				int due = (int) Math.min(Math.floor(t * hz), Math.ceil(pathSeconds * hz));
				long x = 0;
				long y = 0;
				for (; reportsSent < due; reportsSent++) {
					double at = (reportsSent + 1) / (double) hz;
					long wantX = Math.round(MousePath.x(at));
					long wantY = Math.round(MousePath.y(at));
					x += wantX - sentX;
					y += wantY - sentY;
					sentX = wantX;
					sentY = wantY;
				}
				if (t >= pathSeconds) {
					moving = false;
				}
				if (x != 0 || y != 0) {
					accX.setDouble(mc.mouseHandler, x);
					accY.setDouble(mc.mouseHandler, y);
					if (turn.getParameterCount() == 1) {
						turn.invoke(mc.mouseHandler, 0.0);
					} else {
						turn.invoke(mc.mouseHandler);
					}
					accX.setDouble(mc.mouseHandler, 0);
					accY.setDouble(mc.mouseHandler, 0);
					lastDx = (int) x;
					lastDy = (int) y;
				}
			}
		} catch (ReflectiveOperationException e) {
			recording = false;
			FlintQa.log("QA FAIL freelook capture: " + e);
		}
	}

	public static String end() throws Exception {
		recording = false;
		moving = false;
		StringBuilder csv = new StringBuilder("frame,t_ms,cam_yaw,cam_pitch,player_yaw,player_pitch,view,held,counts_x,counts_y\n");
		for (int i = 0; i < count; i++) {
			csv.append(String.format(Locale.ROOT, "%d,%.4f,%.5f,%.5f,%.5f,%.5f,%d,%d,%d,%d%n", i, T[i] / 1e6, CAM_YAW[i], CAM_PITCH[i], YAW[i],
				PITCH[i], VIEW[i], HELD[i] ? 1 : 0, DX[i], DY[i]));
		}
		Path file = out().resolve("freelook-" + name + ".csv");
		Files.writeString(file, csv, StandardCharsets.UTF_8);
		return "freelook end " + name + " frames=" + count + " video frames=" + grabbed + " -> " + file;
	}

	private static Path out() {
		return Path.of(System.getProperty("flintqa.out", "."));
	}

	/** The hand: counts moved by t seconds (modern lines: y down is positive). The same path as 1.8.9's QA (QaFreelook189). */
	static final class MousePath {
		private static final double STEP = 0.0005;
		private static double cachedT = -1;
		private static double cachedX;
		private static double cachedY;

		static double x(double t) {
			integrate(t);
			return cachedX;
		}

		static double y(double t) {
			integrate(t);
			return cachedY;
		}

		/** Velocity in counts a second: right 90 degrees, a pause, left 187 degrees while looking up and back down, a tremor. */
		static double vx(double t) {
			double v;
			if (t < 0.8) {
				v = 1180 * Math.sin(Math.PI * t / 0.8);
			} else if (t < 1.1) {
				v = 0;
			} else if (t < 2.1) {
				v = -1960 * Math.sin(Math.PI * (t - 1.1));
			} else {
				return 0;
			}
			return v + 35 * Math.sin(2 * Math.PI * 9 * t) + 20 * Math.sin(2 * Math.PI * 13.7 * t + 1);
		}

		static double vy(double t) {
			if (t < 1.1 || t >= 2.1) {
				return t < 2.1 ? 15 * Math.sin(2 * Math.PI * 7.3 * t) : 0;
			}
			return -420 * Math.sin(2 * Math.PI * (t - 1.1)) + 15 * Math.sin(2 * Math.PI * 7.3 * t);
		}

		private static void integrate(double t) {
			if (t < cachedT || cachedT < 0) {
				cachedT = 0;
				cachedX = 0;
				cachedY = 0;
			}
			while (cachedT + STEP <= t) {
				double mid = cachedT + STEP / 2;
				cachedX += vx(mid) * STEP;
				cachedY += vy(mid) * STEP;
				cachedT += STEP;
			}
		}
	}
}
