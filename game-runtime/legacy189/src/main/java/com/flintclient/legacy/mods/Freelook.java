package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Freelook on 1.8.9, as on every line: while its key is held (or toggled on) the view goes to third person (or the front view)
 * and the mouse turns only the camera; you keep facing, and walking, where you were. Let go and the camera snaps back behind
 * your head, in the view you had. The mouse is taken where 1.8.9 turns the player each frame ({@code FreelookMixin}), and the
 * camera is placed with the freelook angles only while the camera is set up, so the body, the head and every hit keep yours.
 */
public final class Freelook extends Module {
	public final Setting.Key key = key(PlayerMods.Freelook.KEY);
	public final Setting.Choice mode = option(PlayerMods.Freelook.MODE);
	public final Setting.Bool invertYaw = bool(PlayerMods.Freelook.INVERT_YAW);
	public final Setting.Bool invertPitch = bool(PlayerMods.Freelook.INVERT_PITCH);
	public final Setting.Choice view = option(PlayerMods.Freelook.VIEW);
	/** A key the dev-only QA tour holds down (LWJGL 2 reads only the real keyboard), or 0. */
	public static int qaHeld;

	private static boolean active;
	private static float yaw;
	private static float pitch;
	private static int ownView;
	private boolean wasDown;
	private boolean toggled;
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
		boolean down = held();
		boolean live = mc.screen == null;
		boolean want;
		if (mode.index() == 1) {
			if (down && !wasDown && live) {
				toggled = !toggled;
			}
			want = toggled;
		} else {
			want = down && (live || active);
		}
		wasDown = down;
		if (want && !active) {
			yaw = mc.player.yaw;
			pitch = mc.player.pitch;
			ownView = mc.options.perspective;
			active = true;
		}
		if (!want) {
			stop(mc);
		}
		if (active) {
			mc.options.perspective = view.index() == 1 ? 2 : 1;
		}
	}

	@Override
	protected void onDisable() {
		toggled = false;
		stop(Minecraft.getInstance());
	}

	private static void stop(Minecraft mc) {
		if (active) {
			active = false;
			mc.options.perspective = ownView;
		}
	}

	/** Whether the mouse turns the camera now instead of you. */
	public static boolean active() {
		return active;
	}

	/** The mouse's turn this frame (1.8.9's own: 0.15 degrees a count, pitch held to straight up and down), to the camera only. */
	public void turn(float dx, float dy) {
		yaw += (invertYaw.on() ? -dx : dx) * 0.15F;
		pitch -= (invertPitch.on() ? -dy : dy) * 0.15F;
		pitch = Math.max(-90.0F, Math.min(90.0F, pitch));
	}

	// The camera entity's own angles while the camera is placed with the freelook ones.
	private static float savedYaw;
	private static float savedPitch;
	private static float savedLastYaw;
	private static float savedLastPitch;
	private static Entity swapped;

	/** Before the camera is placed: the camera entity looks the freelook way. */
	public static void beginCamera(Entity camera) {
		if (!active || camera == null) {
			return;
		}
		swapped = camera;
		savedYaw = camera.yaw;
		savedPitch = camera.pitch;
		savedLastYaw = camera.lastYaw;
		savedLastPitch = camera.lastPitch;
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
		return "active=" + active + " yaw=" + yaw + " pitch=" + pitch + " frames=" + frames;
	}

	public static int qaFrames() {
		return frames;
	}

	/** The freelook camera's pitch. */
	public static float cameraPitch() {
		return pitch;
	}

	public static float qaYaw() {
		return yaw;
	}
}
