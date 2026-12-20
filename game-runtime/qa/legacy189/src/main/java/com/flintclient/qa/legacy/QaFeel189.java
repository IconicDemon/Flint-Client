package com.flintclient.qa.legacy;

import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.KeyBinding;

/**
 * "Feels like vanilla" checks on 1.8.9 (dev only), as the newer lines' QaFeel:
 * <ul>
 * <li>{@code call com.flintclient.qa.legacy.QaFeel189.mouse DX DY}: the next frame's mouse movement is DX, DY (handed to
 * GameRenderer.render right after its own Mouse.tick, so sensitivity, smoothing and every mod hook on the path apply; the
 * hidden window counts as active for that one frame), then {@code result} logs the yaw and pitch change beside vanilla's
 * formula.</li>
 * <li>{@code walkStart} / {@code walkMark} / {@code walkEnd}: the forward key held, the steady walking speed (blocks a tick).</li>
 * </ul>
 */
public final class QaFeel189 {
	private static boolean pending;
	private static boolean applied;
	private static int dx;
	private static int dy;
	private static float yaw;
	private static float pitch;
	private static String last = "none";
	private static boolean focusedBefore;
	private static double markX;
	private static double markZ;
	private static int markTick;

	private QaFeel189() {
	}

	/**
	 * {@code call com.flintclient.qa.legacy.QaFeel189.tap sneak} (or {@code sprint}): a press as short as a quick tap, counted by
	 * Minecraft as its keyboard loop counts one, the key never seen held at a tick; {@code toggles} then says what Toggle
	 * Sneak/Sprint holds.
	 */
	public static String tap(String which) {
		Minecraft mc = Minecraft.getInstance();
		KeyBinding key = "sprint".equals(which) ? mc.options.sprintKey : mc.options.sneakKey;
		KeyBinding.click(key.getKeyCode());
		return "feel tap " + which;
	}

	/** {@code call com.flintclient.qa.legacy.QaFeel189.fpsLimit N}: the frame rate cap (Max Framerate; 260 is unlimited), vsync off. */
	public static String fpsLimit(int fps) {
		Minecraft mc = Minecraft.getInstance();
		mc.options.vsync = false;
		org.lwjgl.opengl.Display.setVSyncEnabled(false);
		mc.options.fpsLimit = fps;
		return "feel fpsLimit " + fps;
	}

	public static String toggles() throws Exception {
		// Flint's own classes through reflection, as everywhere in QA.
		Object m = Class.forName("com.flintclient.client.control.feature.Features").getField("MOVEMENT").get(null);
		return "feel toggles sprint=" + m.getClass().getMethod("holdSprint").invoke(m) + " sneak=" + m.getClass().getMethod("holdSneak").invoke(m);
	}

	public static String mouse(int x, int y) {
		dx = x;
		dy = y;
		applied = false;
		// The hidden window never has the game's focus (1.8.9 only gives it to an active window): for this one frame it does.
		Minecraft mc = Minecraft.getInstance();
		focusedBefore = mc.focused;
		mc.focused = true;
		pending = true;
		return "feel mouse queued " + x + " " + y;
	}

	public static String result() {
		return last;
	}

	/** GameRendererMixin: the frame's Display.isActive (true while a QA movement waits for its frame). */
	public static boolean active(boolean real) {
		return pending || real;
	}

	/** GameRendererMixin: right after the frame's Mouse.tick: the QA movement replaces the (empty) real one. */
	public static void afterMouseTick(Minecraft mc) {
		if (!pending || mc.player == null) {
			return;
		}
		yaw = mc.player.yaw;
		pitch = mc.player.pitch;
		mc.mouse.x = dx;
		mc.mouse.y = dy;
		applied = true;
	}

	/** GameRendererMixin: the end of render: the change the movement made. */
	public static void afterRender(Minecraft mc) {
		if (!pending || !applied || mc.player == null) {
			return;
		}
		pending = false;
		mc.focused = focusedBefore;
		applied = false;
		float dYaw = mc.player.yaw - yaw;
		float dPitch = mc.player.pitch - pitch;
		float sens = mc.options.mouseSensitivity;
		float f = sens * 0.6F + 0.2F;
		float f1 = f * f * f * 8.0F;
		int invert = mc.options.invertMouseY ? -1 : 1;
		// 1.8.9: updateLocalPlayerCamera(dx * f1, dy * f1 * invert), Entity: yaw += x * 0.15, pitch -= y * 0.15.
		float wantYaw = (float) (yaw + (dx * f1) * 0.15) - yaw;
		float wantPitch = (float) (pitch - (dy * f1 * invert) * 0.15) - pitch;
		boolean same = Float.compare(dYaw, wantYaw) == 0 && Float.compare(dPitch, wantPitch) == 0;
		last = String.format(Locale.ROOT, "feel mouse dx=%d dy=%d sens=%.6f smooth=%s dYaw=%.6f dPitch=%.6f vanilla dYaw=%.6f dPitch=%.6f %s", dx, dy,
			sens, mc.options.smoothCamera, dYaw, dPitch, wantYaw, wantPitch, same ? "SAME" : "DIFFERENT");
		FlintQa.log(last);
		// Where the crosshair aims (the look the block outline and hits use) against the camera, in the same frame as the turn,
		// before the next tick: 1.8.9 took it from the head turn, which follows the mouse only once a tick.
		net.minecraft.util.math.Vec3d look = mc.player.getRotationVector(1.0F);
		float lookYaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
		float lookPitch = (float) Math.toDegrees(-Math.asin(Math.max(-1.0, Math.min(1.0, look.y))));
		float yawErr = Math.abs(((lookYaw - mc.player.yaw) % 360.0F + 540.0F) % 360.0F - 180.0F);
		float pitchErr = Math.abs(lookPitch - mc.player.pitch);
		FlintQa.log(String.format(Locale.ROOT, "feel look dx=%d dy=%d yawErr=%.4f pitchErr=%.4f %s", dx, dy, yawErr, pitchErr,
			yawErr < 0.05F && pitchErr < 0.05F ? "MATCHES" : "LAGS"));
	}

	public static String walkStart() {
		Minecraft mc = Minecraft.getInstance();
		KeyBinding.set(mc.options.forwardKey.getKeyCode(), true);
		return "feel walk start at " + pos(mc);
	}

	public static String walkMark() {
		Minecraft mc = Minecraft.getInstance();
		markX = mc.player.x;
		markZ = mc.player.z;
		markTick = mc.player.ticks;
		return "feel walk mark at " + pos(mc) + " tick " + markTick;
	}

	public static String walkEnd() {
		Minecraft mc = Minecraft.getInstance();
		double dist = Math.hypot(mc.player.x - markX, mc.player.z - markZ);
		int ticks = mc.player.ticks - markTick;
		KeyBinding.set(mc.options.forwardKey.getKeyCode(), false);
		return String.format(Locale.ROOT, "feel walk ticks=%d dist=%.6f perTick=%.6f at %s", ticks, dist, ticks > 0 ? dist / ticks : 0, pos(mc));
	}

	private static String pos(Minecraft mc) {
		return mc.player == null ? "-" : String.format(Locale.ROOT, "%.4f %.4f %.4f", mc.player.x, mc.player.y, mc.player.z);
	}
}
