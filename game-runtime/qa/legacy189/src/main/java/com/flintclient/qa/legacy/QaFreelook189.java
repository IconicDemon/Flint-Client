package com.flintclient.qa.legacy;

import java.io.BufferedOutputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.pipeline.RenderTarget;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * Freelook's smoothness on 1.8.9, frame by frame (dev only), as the newer lines' QaFreelook:
 * <ul>
 * <li>{@code call com.flintclient.qa.legacy.QaFreelook189.begin NAME VIDEO}: every frame's camera (the render dispatcher's camera
 * angles, which nametags face: Freelook's while it is on), the player's own angles, the view and the freelook key, read at the
 * head of the next frame; with VIDEO 1 every finished frame too, raw RGB to {@code fl-NAME.rgb} (ffmpeg makes the MP4).</li>
 * <li>{@code hold true|false}: Freelook's key held for the runtime (PvpQa189.freelookKey: LWJGL 2 reads only the real keyboard).</li>
 * <li>{@code path HZ SECONDS}: the same hand on a mouse as the newer lines' (y up positive here), each frame's counts handed to
 * GameRenderer.render right after its own Mouse.tick (the hidden window counts as active and the game as focused meanwhile;
 * nothing grabs the cursor).</li>
 * <li>{@code end}: writes {@code freelook-NAME.csv}.</li>
 * </ul>
 */
public final class QaFreelook189 {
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
	private static String name = "run";
	private static long start;
	private static int count;
	private static boolean held;
	private static int pendingDx;
	private static int pendingDy;
	private static int lastDx;
	private static int lastDy;
	private static boolean moving;
	private static long pathStart;
	private static double pathSeconds;
	private static int hz;
	private static int reportsSent;
	private static long sentX;
	private static long sentY;
	private static boolean focusedBefore;
	private static boolean restoreFocus;
	// The video: finished frames read back from Minecraft's framebuffer, written raw by a thread of their own.
	private static boolean video;
	private static int width;
	private static int height;
	private static ByteBuffer pixels;
	private static BlockingQueue<byte[]> queue;
	private static BlockingQueue<byte[]> free;
	private static Thread writer;
	private static volatile int written;
	private static volatile int dropped;

	private QaFreelook189() {
	}

	public static boolean running() {
		return moving || restoreFocus;
	}

	public static String begin(String run, int withVideo) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		name = run;
		count = 0;
		written = 0;
		dropped = 0;
		video = withVideo == 1;
		if (video) {
			RenderTarget target = mc.getRenderTarget();
			width = target.viewWidth;
			height = target.viewHeight;
			pixels = BufferUtils.createByteBuffer(width * height * 3);
			queue = new ArrayBlockingQueue<>(48);
			free = new ArrayBlockingQueue<>(48);
			for (int i = 0; i < 48; i++) {
				free.add(new byte[width * height * 3]);
			}
			Path file = out().resolve("fl-" + run + ".rgb");
			OutputStream stream = new BufferedOutputStream(new FileOutputStream(file.toFile()), 1 << 22);
			writer = new Thread(() -> {
				try {
					while (true) {
						byte[] frame = queue.take();
						if (frame.length == 0) {
							break;
						}
						stream.write(frame);
						written++;
						free.offer(frame);
					}
					stream.close();
				} catch (Exception e) {
					FlintQa.log("QA FAIL freelook video: " + e);
				}
			}, "QA freelook video");
			writer.setDaemon(true);
			writer.start();
		}
		start = System.nanoTime();
		recording = true;
		return "freelook begin " + run + " video=" + video + " " + width + "x" + height;
	}

	public static String hold(boolean down) throws Exception {
		held = down;
		Object result = Class.forName("com.flintclient.legacy.PvpQa189").getMethod("freelookKey", String.class).invoke(null, String.valueOf(down));
		return "freelook " + result + " at frame " + count;
	}

	public static String path(int reportsPerSecond, String seconds) {
		Minecraft mc = Minecraft.getInstance();
		hz = reportsPerSecond;
		pathSeconds = Double.parseDouble(seconds);
		reportsSent = 0;
		sentX = 0;
		sentY = 0;
		pathStart = System.nanoTime();
		focusedBefore = mc.focused;
		mc.focused = true;
		moving = true;
		return "freelook path " + hz + " Hz for " + seconds + " s from frame " + count;
	}

	/** GameRendererMixin (the head of render): the frame just drawn, and this frame's counts from the hand. */
	public static void frame(Minecraft mc) {
		if (restoreFocus) {
			restoreFocus = false;
			mc.focused = focusedBefore;
		}
		if (!recording || mc.player == null) {
			return;
		}
		if (count < MAX) {
			T[count] = System.nanoTime() - start;
			CAM_YAW[count] = mc.getEntityRenderDispatcher().cameraYaw;
			CAM_PITCH[count] = mc.getEntityRenderDispatcher().cameraPitch;
			YAW[count] = mc.player.yaw;
			PITCH[count] = mc.player.pitch;
			VIEW[count] = (byte) mc.options.perspective;
			HELD[count] = held;
			DX[count] = lastDx;
			DY[count] = lastDy;
			count++;
		}
		lastDx = 0;
		lastDy = 0;
		pendingDx = 0;
		pendingDy = 0;
		if (!moving) {
			return;
		}
		double t = (System.nanoTime() - pathStart) / 1e9;
		int due = (int) Math.min(Math.floor(t * hz), Math.ceil(pathSeconds * hz));
		long x = 0;
		long y = 0;
		for (; reportsSent < due; reportsSent++) {
			double at = (reportsSent + 1) / (double) hz;
			long wantX = Math.round(Path189.x(at));
			long wantY = Math.round(Path189.y(at));
			x += wantX - sentX;
			y += wantY - sentY;
			sentX = wantX;
			sentY = wantY;
		}
		// 1.8.9 counts up as positive.
		pendingDx = (int) x;
		pendingDy = (int) -y;
		if (t >= pathSeconds) {
			// This frame still takes its counts (focused, active); the next one gives the focus back.
			moving = false;
			restoreFocus = true;
		}
	}

	/** GameRendererMixin, right after the frame's Mouse.tick: the hand's counts replace the (empty) real movement. */
	public static void afterMouseTick(Minecraft mc) {
		if (!recording || pendingDx == 0 && pendingDy == 0) {
			return;
		}
		mc.mouse.x = pendingDx;
		mc.mouse.y = pendingDy;
		lastDx = pendingDx;
		lastDy = -pendingDy;
		pendingDx = 0;
		pendingDy = 0;
	}

	/** UpdateDisplayMixin (just before the frame is shown): the finished frame, from Minecraft's framebuffer. */
	public static void beforePresent() {
		if (!recording || !video) {
			return;
		}
		byte[] frame = free.poll();
		if (frame == null) {
			dropped++;
			return;
		}
		RenderTarget target = Minecraft.getInstance().getRenderTarget();
		if (target.viewWidth != width || target.viewHeight != height) {
			free.offer(frame);
			dropped++;
			return;
		}
		int id = target.frameBufferId;
		if (id >= 0) {
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, id);
		}
		GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
		pixels.clear();
		GL11.glReadPixels(0, 0, width, height, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, pixels);
		if (id >= 0) {
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, 0);
		}
		pixels.get(frame);
		queue.offer(frame);
	}

	public static String end() throws Exception {
		recording = false;
		moving = false;
		if (video) {
			queue.put(new byte[0]);
			writer.join(30_000);
		}
		StringBuilder csv = new StringBuilder("frame,t_ms,cam_yaw,cam_pitch,player_yaw,player_pitch,view,held,counts_x,counts_y\n");
		for (int i = 0; i < count; i++) {
			csv.append(String.format(Locale.ROOT, "%d,%.4f,%.5f,%.5f,%.5f,%.5f,%d,%d,%d,%d%n", i, T[i] / 1e6, CAM_YAW[i], CAM_PITCH[i], YAW[i],
				PITCH[i], VIEW[i], HELD[i] ? 1 : 0, DX[i], DY[i]));
		}
		Path file = out().resolve("freelook-" + name + ".csv");
		Files.write(file, csv.toString().getBytes(StandardCharsets.UTF_8));
		return "freelook end " + name + " frames=" + count + " video frames=" + written + " dropped=" + dropped + " size=" + width + "x" + height
			+ " -> " + file;
	}

	private static Path out() {
		return Path.of(System.getProperty("flintqa.out", "."));
	}

	/** The newer lines' hand (QaFreelook.MousePath), counts moved by t seconds, y down positive. */
	static final class Path189 {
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
