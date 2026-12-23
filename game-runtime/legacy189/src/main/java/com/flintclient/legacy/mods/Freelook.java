package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.FreelookState;
import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Freelook on 1.8.9, as on every line: while its key is held (or toggled on) the view goes to third person (or the front view)
 * and the mouse turns only the camera; you keep facing, and walking, where you were. The camera glides after the mouse and,
 * when you let go, turns back to your view and moves back into your head (Smoothness and Return, the shared
 * {@link FreelookState}, by each frame's real time). The key is read every frame as the camera is placed
 * ({@code FreelookMixin}), the mouse is taken where 1.8.9 turns the player each frame, and the camera is placed with the
 * freelook angles only while the camera is set up, so the body, the head and every hit keep yours.
 */
public final class Freelook extends Module {
	public final Setting.Key key = key(PlayerMods.Freelook.KEY);
	public final Setting.Choice mode = option(PlayerMods.Freelook.MODE);
	public final Setting.Bool invertYaw = bool(PlayerMods.Freelook.INVERT_YAW);
	public final Setting.Bool invertPitch = bool(PlayerMods.Freelook.INVERT_PITCH);
	public final Setting.Choice view = option(PlayerMods.Freelook.VIEW);
	public final Setting.Choice smoothness = option(PlayerMods.Freelook.SMOOTHNESS);
	public final Setting.Choice returnStyle = option(PlayerMods.Freelook.RETURN);
	/** A key the dev-only QA tour holds down (LWJGL 2 reads only the real keyboard), or 0. */
	public static int qaHeld;

	private static final FreelookState STATE = new FreelookState();
	/** The view to give back (1.8.9's perspective: 0 first person, 1 behind, 2 in front). */
	private static int ownView;
	private boolean wasDown;
	private boolean toggled;
	private long lastFrame;
	// For the QA tour: frames whose camera used the freelook angles.
	private static volatile int frames;

	public Freelook() {
		super(PlayerMods.Freelook.ID, "perspective");
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		if (!enabled() || mc.player == null) {
			toggled = false;
			wasDown = false;
			stop(mc);
			return;
		}
		if (STATE.active()) {
			mc.options.perspective = freelookView();
		}
	}

	@Override
	protected void onDisable() {
		toggled = false;
		stop(Minecraft.getInstance());
	}

	/** Every frame as the camera is placed: the key, the press and the release, and the glide moved on by the frame's time. */
	private void frame(Minecraft mc) {
		long now = System.nanoTime();
		float seconds = lastFrame == 0 ? 0F : (now - lastFrame) / 1e9F;
		lastFrame = now;
		if (!enabled() || mc.player == null) {
			return;
		}
		boolean down = held();
		boolean live = mc.screen == null;
		boolean holding = STATE.held();
		boolean want;
		if (mode.index() == 1) {
			if (down && !wasDown && live) {
				toggled = !toggled;
			}
			want = toggled;
		} else {
			want = down && (live || holding);
		}
		wasDown = down;
		int smooth = smoothness.index();
		if (want && !holding) {
			// Pressed again during the return: the view to give back stays the one from before freelook.
			if (!STATE.active()) {
				ownView = mc.options.perspective;
			}
			STATE.start(mc.player.yaw, mc.player.pitch, smooth != 0 && ownView == 0);
			mc.options.perspective = freelookView();
		} else if (!want && holding) {
			if (returnStyle.index() == 1) {
				stop(mc);
			} else {
				STATE.release(ownView == 0);
			}
		}
		STATE.frame(seconds, smooth);
		if (STATE.finished()) {
			stop(mc);
		}
	}

	private int freelookView() {
		return view.index() == 1 ? 2 : 1;
	}

	private static void stop(Minecraft mc) {
		if (STATE.active()) {
			STATE.stop();
			mc.options.perspective = ownView;
		}
	}

	/** Whether the camera is freelook's now (held, or turning back to you). */
	public static boolean active() {
		return STATE.active();
	}

	/** Whether the mouse turns the camera now instead of you (not during the return: the mouse is yours again at once). */
	public static boolean takesMouse() {
		return STATE.held();
	}

	/** The mouse's turn this frame (1.8.9's own counts: 0.15 degrees a count; up is positive), to the camera only. */
	public void turn(float dx, float dy) {
		STATE.turn(dx, -dy, invertYaw.on(), invertPitch.on());
	}

	/** The third-person distance 1.8.9 places the camera at: pulled out from (and back into) the head while freelook eases. */
	public static float distance(float full) {
		return STATE.distance(full);
	}

	// The camera entity's own angles while the camera is placed with the freelook ones.
	private static float savedYaw;
	private static float savedPitch;
	private static float savedLastYaw;
	private static float savedLastPitch;
	private static Entity swapped;

	/** Before the camera is placed: the frame's freelook step, then the camera entity looks the freelook way. */
	public void beginCamera(Minecraft mc, Entity camera, float tickDelta) {
		frame(mc);
		if (!STATE.active() || camera == null) {
			return;
		}
		swapped = camera;
		savedYaw = camera.yaw;
		savedPitch = camera.pitch;
		savedLastYaw = camera.lastYaw;
		savedLastPitch = camera.lastPitch;
		// Your own view this frame (the return's goal), as 1.8.9 interpolates it.
		float yaw = STATE.yaw(savedLastYaw + (savedYaw - savedLastYaw) * tickDelta);
		float pitch = STATE.pitch(savedLastPitch + (savedPitch - savedLastPitch) * tickDelta);
		camera.yaw = yaw;
		camera.lastYaw = yaw;
		camera.pitch = pitch;
		camera.lastPitch = pitch;
		frames++;
	}

	/** After: its own angles back (the body, the head and every hit keep them). */
	public static void endCamera() {
		Entity camera = swapped;
		if (camera == null) {
			return;
		}
		swapped = null;
		camera.yaw = savedYaw;
		camera.pitch = savedPitch;
		camera.lastYaw = savedLastYaw;
		camera.lastPitch = savedLastPitch;
	}

	private boolean held() {
		int code = key.code();
		return code != 0 && code == qaHeld || code != 0 && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
	}

	/** QA: whether freelook is on, the camera's angles, and the frames placed with them. */
	public static String qaState() {
		return "active=" + STATE.active() + " held=" + STATE.held() + " yaw=" + STATE.yaw() + " pitch=" + STATE.pitch() + " frames=" + frames;
	}

	public static int qaFrames() {
		return frames;
	}

	/** The freelook camera's pitch, as last shown. */
	public static float cameraPitch() {
		return STATE.pitch();
	}

	/** The freelook camera's yaw, as last shown. */
	public static float qaYaw() {
		return STATE.yaw();
	}
}
