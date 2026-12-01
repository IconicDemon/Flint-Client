package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.ZoomifyZoom;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Zoom on 1.8.9, the same zoom as every other line (the shared {@link ZoomifyZoom}): the zoom key (C by default, in Minecraft's
 * Controls too; hold or toggle) eases the field of view in and out over the set times along the chosen curves; the wheel zooms
 * further in steps that glide (and can be remembered); the mouse slows with the zoom and can glide (the cinematic camera, with its
 * strength); view bobbing calms with the zoom; the hand can zoom with the world; and the separate secondary zoom (its own key,
 * toggle only) zooms slowly with the cinematic camera and can hide the HUD. Zoomify's presets apply at once. 1.8.9 has no
 * spyglass, so the spyglass rows wait out of sight.
 */
public final class Zoom extends Module {
	public final Setting.Key key = key(PlayerMods.Zoom.KEY);
	public final Setting.Choice mode = option(PlayerMods.Zoom.MODE);
	public final Setting.Int level = integer(PlayerMods.Zoom.LEVEL);
	public final Setting.Decimal inTime = decimal(PlayerMods.Zoom.IN_TIME, 10, " s");
	public final Setting.Decimal outTime = decimal(PlayerMods.Zoom.OUT_TIME, 10, " s");
	public final Setting.Choice transition = option(PlayerMods.Zoom.IN_TRANSITION);
	public final Setting.Choice outTransition = option(PlayerMods.Zoom.OUT_TRANSITION);
	public final Setting.Bool affectHand = bool(PlayerMods.Zoom.AFFECT_HAND);
	public final Setting.Bool scroll = bool(PlayerMods.Zoom.SCROLL);
	public final Setting.Int scrollSteps = integer(PlayerMods.Zoom.SCROLL_STEPS);
	public final Setting.Decimal perStep = decimal(PlayerMods.Zoom.PER_STEP, 10, "×");
	public final Setting.Int scrollSmoothness = integer(PlayerMods.Zoom.SCROLL_SMOOTHNESS);
	public final Setting.Bool retain = bool(PlayerMods.Zoom.RETAIN);
	public final Setting.Int relative = integer(PlayerMods.Zoom.RELATIVE_SENSITIVITY);
	public final Setting.Bool relativeBobbing = bool(PlayerMods.Zoom.RELATIVE_BOBBING);
	public final Setting.Int cinematic = integer(PlayerMods.Zoom.CINEMATIC);
	public final Setting.Key secondaryKey = key(PlayerMods.Zoom.SECONDARY_KEY);
	public final Setting.Int secondaryAmount = integer(PlayerMods.Zoom.SECONDARY_AMOUNT);
	public final Setting.Decimal secondaryIn = decimal(PlayerMods.Zoom.SECONDARY_IN, 1, " s");
	public final Setting.Decimal secondaryOut = decimal(PlayerMods.Zoom.SECONDARY_OUT, 4, " s");
	public final Setting.Bool secondaryHideHud = bool(PlayerMods.Zoom.SECONDARY_HIDE_HUD);
	public final Setting.Choice preset = option(PlayerMods.Zoom.PRESET);

	/** Both zooms, made on first use (they read their settings as they're made, which needs the profile loaded). */
	private ZoomifyZoom main;
	private ZoomifyZoom secondary;

	private void zooms() {
		if (main == null) {
			main = new ZoomifyZoom(
				new ZoomifyZoom.Transitioned(() -> ZoomifyZoom.Transition.of(transition.index()), () -> ZoomifyZoom.Transition.of(outTransition.index()),
					() -> inTime.decimal(), () -> outTime.decimal()),
				new ZoomifyZoom.Smooth(() -> 1.0 + scrollSmoothness.value() / 100.0 * (0.1 - 1.0)), () -> level.value(),
				() -> Math.round(perStep.decimal() * 100), () -> scrollSteps.value());
			secondary = new ZoomifyZoom(new ZoomifyZoom.Timed(() -> secondaryIn.decimal(), () -> secondaryOut.decimal()), ZoomifyZoom.INSTANT,
				() -> secondaryAmount.value(), () -> 100, () -> 0);
		}
	}

	private boolean zooming;
	private boolean secondaryZooming;
	private boolean keyWasDown;
	private boolean secondaryWas;
	private int steps;
	/** The main zoom's divisor the last world frame drew (for the mouse and bobbing). */
	private double divisor = 1;
	/** The world's whole divisor last frame (both zooms), for {@link #recull}. */
	private float lastWorldFactor = 1;
	private static int recullsQa;
	private boolean cinematicSet;
	private boolean cinematicBefore;
	private boolean hudSet;
	private boolean hudBefore;

	public Zoom() {
		super("zoom", "zoom");
	}

	/** For the dev tour: both zooms' state and this frame's divisors. */
	public static String qaState() {
		Zoom z = Flint.modules().zoom;
		return "zooming=" + z.zooming + " secondary=" + z.secondaryZooming + " steps=" + z.steps + " divisor=" + z.divisor + " smooth="
			+ Minecraft.getInstance().options.smoothCamera + " hideGui=" + Minecraft.getInstance().options.hideGui;
	}

	/** For the dev tour (whose key presses can't reach a key no binding has): toggles the secondary zoom as its key does. */
	public static String qaSecondary() {
		Zoom z = Flint.modules().zoom;
		z.secondaryZooming = !z.secondaryZooming;
		return qaState();
	}

	/** For the dev tour: wheel notches while zoomed, as the mouse wheel sends them. */
	public static String qaScroll(int notches) {
		Zoom z = Flint.modules().zoom;
		for (int i = 0; i < Math.abs(notches); i++) {
			z.scrolled(notches > 0 ? 120 : -120);
		}
		return qaState();
	}

	/** Whether the zoom key is zooming now. */
	public boolean active() {
		return enabled() && zooming;
	}

	/** Whether either zoom is zooming now. */
	private boolean any() {
		return enabled() && (zooming || secondaryZooming);
	}

	private static boolean down(int code) {
		return code != 0 && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		zooms();
		applyPreset();
		boolean playing = mc.screen == null;
		boolean held = Flint.physicallyDown(Flint.zoomKey());
		if (mode.index() == 0) {
			// Hold: as a key binding, which reads nothing while a screen is open.
			zooming = held && playing;
		} else if (held && !keyWasDown && playing) {
			zooming = !zooming;
		}
		keyWasDown = held;
		boolean secondaryHeld = down(secondaryKey.code());
		if (secondaryHeld && !secondaryWas && playing) {
			secondaryZooming = !secondaryZooming;
		}
		secondaryWas = secondaryHeld;
		main.tick(zooming, steps, 0.05);
		secondary.tick(secondaryZooming, steps, 0.05);
		// The cinematic camera while zooming with it (or the secondary zoom), Minecraft's own setting kept to put back.
		boolean glide = secondaryZooming || zooming && cinematic.value() > 0;
		if (glide && !cinematicSet) {
			cinematicBefore = mc.options.smoothCamera;
			mc.options.smoothCamera = true;
			cinematicSet = true;
		} else if (!glide && cinematicSet) {
			mc.options.smoothCamera = cinematicBefore;
			cinematicSet = false;
		}
		// The secondary zoom hides the HUD while it zooms, as F1 does, when asked.
		boolean hide = secondaryZooming && secondaryHideHud.on();
		if (hide && !hudSet) {
			hudBefore = mc.options.hideGui;
			mc.options.hideGui = true;
			hudSet = true;
		} else if (!hide && hudSet) {
			if (mc.options.hideGui) {
				// Unless the player pressed F1 meanwhile: their choice stays.
				mc.options.hideGui = hudBefore;
			}
			hudSet = false;
		}
	}

	/**
	 * Leaving the world: a toggled zoom (and the secondary zoom's hidden HUD and cinematic camera) ends with it, as on the other
	 * lines, so the next world or server doesn't start zoomed in.
	 */
	public void leaveWorld() {
		onDisable();
	}

	@Override
	protected void onDisable() {
		zooming = false;
		secondaryZooming = false;
		steps = 0;
		if (main != null) {
			main.setToZero();
			secondary.setToZero();
		}
		divisor = 1;
		Minecraft mc = Minecraft.getInstance();
		if (cinematicSet) {
			mc.options.smoothCamera = cinematicBefore;
			cinematicSet = false;
		}
		if (hudSet) {
			if (mc.options.hideGui) {
				// Unless the player pressed F1 meanwhile: their choice stays.
				mc.options.hideGui = hudBefore;
			}
			hudSet = false;
		}
	}

	/** Zoomify's presets: a choice applied at once, then the row goes back to "Choose…". */
	private void applyPreset() {
		ModuleState s = state();
		int chosen = s.option(PlayerMods.Zoom.PRESET);
		if (chosen == 0) {
			return;
		}
		for (SettingDescriptor<?> setting : s.descriptor().settings()) {
			if (setting != PlayerMods.Zoom.KEY && setting != PlayerMods.Zoom.SECONDARY_KEY) {
				s.resetSetting(setting);
			}
		}
		if (chosen == 2) {
			s.set(PlayerMods.Zoom.IN_TRANSITION, 0);
			s.set(PlayerMods.Zoom.OUT_TRANSITION, 0);
			s.set(PlayerMods.Zoom.SCROLL, false);
			s.set(PlayerMods.Zoom.RELATIVE_SENSITIVITY, 0);
			s.set(PlayerMods.Zoom.RELATIVE_BOBBING, false);
			s.set(PlayerMods.Zoom.CINEMATIC, 100);
		} else if (chosen == 3) {
			s.set(PlayerMods.Zoom.IN_TIME, 0.25F);
			s.set(PlayerMods.Zoom.OUT_TIME, 0.25F);
			s.set(PlayerMods.Zoom.RELATIVE_SENSITIVITY, 50);
			s.set(PlayerMods.Zoom.RELATIVE_BOBBING, false);
			s.set(PlayerMods.Zoom.SCROLL_SMOOTHNESS, 25);
		}
		s.set(PlayerMods.Zoom.PRESET, 0);
		com.flintclient.client.control.ControlState.settings().recordChange(s.id());
		com.flintclient.client.control.ControlState.saveAll();
		String name = chosen == 2 ? "OptiFine" : chosen == 3 ? "OK Zoomer" : "Default";
		Minecraft.getInstance().gui.setOverlayMessage("Zoom applied the " + name + " preset.", false);
	}

	/** A wheel notch while zoomed: true when the zoom took it (so the hotbar doesn't scroll). */
	public boolean scrolled(int amount) {
		if (!active() || !scroll.on() || amount == 0) {
			return false;
		}
		zooms();
		steps = Math.max(main.minScrollTiers(), Math.min(main.maxScrollTiers(), steps + (amount > 0 ? 1 : -1)));
		return true;
	}

	/** The field of view's divisor for this frame (1 = none), both zooms; {@code world} false is the hand's. */
	public float factor(float tickDelta, boolean world) {
		if (!enabled()) {
			if (world) {
				recull(1);
			}
			return 1;
		}
		zooms();
		if (world && !zooming) {
			if (!retain.on()) {
				steps = 0;
			}
			main.reset();
		}
		double m = main.divisor(tickDelta);
		if (world) {
			divisor = m;
		} else if (!affectHand.on()) {
			return 1;
		}
		float f = (float) ZoomifyZoom.combined(m, secondary.divisor(tickDelta));
		if (world) {
			recull(f);
		}
		return f;
	}

	/**
	 * The world's divisor this frame: when it drops (the view widens, zooming out), 1.8.9's list of chunks in view is worked out
	 * again, as a turn of the camera would, so the newly visible edges aren't empty sky until you move. Zooming in needs none.
	 */
	private void recull(float worldFactor) {
		if (worldFactor < lastWorldFactor) {
			Minecraft mc = Minecraft.getInstance();
			if (mc.worldRenderer != null) {
				((com.flintclient.legacy.mixin.ZoomWorldRendererAccess) mc.worldRenderer).flint$setViewChanged(true);
				recullsQa++;
			}
		}
		lastWorldFactor = worldFactor;
	}

	/** QA: how many times zooming out asked for the chunks in view again. */
	public static String qaReculls() {
		return "reculls=" + recullsQa;
	}

	/** The mouse sensitivity to use (Minecraft's 0..1 slider value) while zoomed: relative sensitivity, as the other lines. */
	public float sensitivity(float original) {
		if (!enabled() || divisor <= 1.0) {
			return original;
		}
		return (float) (original / (1.0 + relative.value() / 100.0 * (divisor - 1.0)));
	}

	/** View bobbing's strength, calmer while zoomed with relative view bobbing. */
	public float bob(float bob) {
		if (!enabled() || !relativeBobbing.on() || divisor <= 1.0) {
			return bob;
		}
		return (float) (bob / (1.0 + 0.2 * (divisor - 1.0)));
	}

	/** The cinematic camera's smoothing while zooming: more glide the higher the cinematic percentage (as the other lines). */
	public float smoother(float smoother) {
		if (!enabled() || !zooming || secondaryZooming || cinematic.value() <= 0) {
			return smoother;
		}
		double wanted = smoother / (cinematic.value() / 100.0);
		return (float) (wanted <= smoother ? wanted : Math.min(wanted, Math.max(smoother, 1.0)));
	}
}
