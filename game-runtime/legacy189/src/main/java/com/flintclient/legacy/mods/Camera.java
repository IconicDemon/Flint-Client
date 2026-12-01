package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.CameraDistance;
import com.flintclient.client.control.feature.ZoomState;
import com.flintclient.client.control.model.mods.CameraMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.ServerListEntry;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Camera on 1.8.9: the third-person distance (Minecraft's is 4 blocks) in place of 1.8.9's own in {@code transformCamera}, so
 * walls still stop the camera as in Minecraft; Distance up and down step it by the increment and say so above the hotbar; the
 * change glides with the chosen easing (the shared {@link CameraDistance}). Off on Hypixel, as on every line. 1.8.9 has the
 * distance so far: the offsets, the rotations and the scroll key wait out of sight.
 */
public final class Camera extends Module {
	private final CameraDistance glide = new CameraDistance();
	public final Setting.Decimal distance = decimal(CameraMods.Camera.DISTANCE, 100, " blocks");
	public final Setting.Decimal increment = decimal(CameraMods.Camera.INCREMENT, 100, " blocks");
	public final Setting.Key up = key(CameraMods.Camera.DISTANCE_UP);
	public final Setting.Key down = key(CameraMods.Camera.DISTANCE_DOWN);
	public final Setting.Bool smooth = bool(CameraMods.Camera.SMOOTH);
	public final Setting.Choice easing = option(CameraMods.Camera.EASING);
	private boolean upWas;
	private boolean downWas;

	public Camera() {
		super(CameraMods.Camera.ID, "camera");
	}

	/** Whether the distance applies here (not on Hypixel, whose rules don't allow seeing over or around things). */
	public boolean applies(Minecraft mc) {
		if (!enabled()) {
			return false;
		}
		ServerListEntry server = mc.getCurrentServerEntry();
		if (server != null && server.ip != null) {
			String ip = server.ip.toLowerCase(Locale.ROOT);
			int colon = ip.indexOf(':');
			String host = colon >= 0 ? ip.substring(0, colon) : ip;
			if (host.equals("hypixel.net") || host.endsWith(".hypixel.net")) {
				return false;
			}
		}
		return true;
	}

	/** The third-person distance this frame. */
	public float distance() {
		boolean glides = smooth.on() && !com.flintclient.client.ui.kit.Kit.reduced();
		return glide.at(distance.decimal(), System.nanoTime(), glides, ZoomState.Easing.of(easing.index()));
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		boolean u = held(mc, up);
		if (u && !upWas) {
			nudge(mc, 1);
		}
		upWas = u;
		boolean d = held(mc, down);
		if (d && !downWas) {
			nudge(mc, -1);
		}
		downWas = d;
	}

	private void nudge(Minecraft mc, int steps) {
		float next = CameraDistance.stepped(distance.decimal(), increment.decimal(), steps, CameraMods.Camera.DISTANCE.min(),
			CameraMods.Camera.DISTANCE.max());
		distance.set(Math.round(next * 100));
		mc.gui.setOverlayMessage(String.format(Locale.ROOT, "Camera distance %.2f", distance.decimal()), false);
	}

	private static boolean held(Minecraft mc, Setting.Key key) {
		int code = key.code();
		return mc.screen == null && code != 0 && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
	}
}
