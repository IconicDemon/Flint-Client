package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.CameraViews;
import com.flintclient.client.control.feature.Features;
import com.flintclient.client.control.model.mods.CameraMods;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Snaplook on 1.8.9: a key switches to a chosen third-person view, held or toggled, and your own view comes back after; pressing
 * F5 yourself keeps your choice. The shared {@link CameraViews} decides, with Auto Perspective's wish after Snaplook's, exactly
 * as on every line; {@link #views} is that one step, run once a tick by whichever of the two is on.
 */
public final class Snaplook extends Module {
	public final Setting.Bool hold = bool(CameraMods.Snaplook.HOLD);
	public final Setting.Key key = key(CameraMods.Snaplook.KEY);
	public final Setting.Choice view = option(CameraMods.Snaplook.VIEW);
	public final Setting.Key secondKey = key(CameraMods.Snaplook.SECOND_KEY);
	public final Setting.Choice secondView = option(CameraMods.Snaplook.SECOND_VIEW);
	private static long lastStep = Long.MIN_VALUE;
	/** A key the dev-only QA tour holds down (LWJGL 2 reads only the real keyboard), or 0. */
	public static int qaHeld;

	public Snaplook() {
		super(CameraMods.Snaplook.ID, "snaplook");
	}

	@Override
	public void tick() {
		views(false);
	}

	@Override
	protected void onDisable() {
		views(true);
	}

	/** The camera views' step (once a tick; {@code force} also after a switch-off, to give the view back). */
	static void views(boolean force) {
		Minecraft mc = Minecraft.getInstance();
		long tick = mc.world != null ? mc.world.getTime() : Long.MIN_VALUE + 1;
		if (!force && tick == lastStep) {
			return;
		}
		lastStep = tick;
		int current = mc.options.perspective;
		if (mc.player == null) {
			apply(mc, Features.VIEWS.release(current));
			return;
		}
		int wanted = CameraViews.NONE;
		Snaplook snap = Flint.modules().snaplook;
		if (snap.enabled()) {
			boolean holdMode = snap.hold.on();
			boolean live = mc.screen == null || holdMode && Features.VIEWS.holding();
			wanted = Features.VIEWS.snaplook(holdMode, live && held(snap.key), snap.view.index() + 1, live && held(snap.secondKey),
				snap.secondView.index() + 1);
		} else {
			Features.VIEWS.snaplook(true, false, 0, false, 0);
		}
		AutoPerspective auto = Flint.modules().autoPerspective;
		if (wanted == CameraViews.NONE && auto.enabled()) {
			wanted = auto.view(mc);
		}
		apply(mc, Features.VIEWS.update(wanted, current));
	}

	private static void apply(Minecraft mc, int view) {
		if (view >= 0 && view <= 2) {
			mc.options.perspective = view;
		}
	}

	private static boolean held(Setting.Key key) {
		int code = key.code();
		return code != 0 && code == qaHeld || code != 0 && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
	}
}
