package com.flintclient.client.control.feature;

import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.VisualMods.Overlay;
import com.flintclient.client.control.model.mods.VisualMods.ViewModel;

/**
 * The rules of the View Model page's newer rows, the same on every Minecraft line (each line's hooks only ask): the fire's height
 * and opacity and when it hides (Overlay), Night Vision's glow (Overlay), and the shield's height (View Model). Pure arithmetic on
 * a module's state; nothing is allocated.
 */
public final class ViewOverlays {
	/** Night Vision as Minecraft draws it (it flickers in its last 10 seconds). */
	public static final int NIGHT_VISION_NORMAL = 0;
	/** Night Vision at full glow until it ends. */
	public static final int NIGHT_VISION_STEADY = 1;
	/** Night Vision without its glow. */
	public static final int NIGHT_VISION_OFF = 2;

	private ViewOverlays() {
	}

	// ---------- fire (Overlay) ----------

	/** How far the flames move up (positive) or down, in the screen's units (its full height is 2). */
	public static float fireHeight(ModuleState overlay) {
		return overlay.decimal(Overlay.FIRE_HEIGHT);
	}

	/**
	 * Whether the flames are left out: at 0% opacity, or with Hide with Fire Resistance while you have it ({@code fireResistant}; a
	 * hook looks the effect up only when {@link #hidesWithFireResistance} says so).
	 */
	public static boolean fireHidden(ModuleState overlay, boolean fireResistant) {
		return overlay.integer(Overlay.FIRE_OPACITY) <= 0 || overlay.bool(Overlay.FIRE_RESISTANCE) && fireResistant;
	}

	public static boolean hidesWithFireResistance(ModuleState overlay) {
		return overlay.bool(Overlay.FIRE_RESISTANCE);
	}

	/** The flames' alpha (0..1) from Minecraft's {@code vanilla} alpha and the opacity in percent. */
	public static float fireAlpha(float vanilla, int percent) {
		return vanilla * Math.max(0, Math.min(100, percent)) / 100.0F;
	}

	/** The flames' packed ARGB colour from Minecraft's {@code argb} and the opacity in percent (only the alpha changes). */
	public static int fireColor(int argb, int percent) {
		int alpha = argb >>> 24;
		int scaled = Math.round(alpha * Math.max(0, Math.min(100, percent)) / 100.0F);
		return scaled << 24 | argb & 0xFFFFFF;
	}

	// ---------- Night Vision (Overlay) ----------

	/** Night Vision's glow (0..1) for {@code mode} ({@link #NIGHT_VISION_NORMAL}...) from Minecraft's {@code vanilla} glow. */
	public static float nightVision(int mode, float vanilla) {
		return switch (mode) {
			case NIGHT_VISION_STEADY -> 1.0F;
			case NIGHT_VISION_OFF -> 0.0F;
			default -> vanilla;
		};
	}

	// ---------- shield (View Model) ----------

	/**
	 * How far a held shield moves up (positive) or down in view space: its height while {@code blocking} or not; 0 while View
	 * Model's Shield section is off.
	 */
	public static float shieldHeight(ModuleState viewModel, boolean blocking) {
		if (!viewModel.bool(ViewModel.SHIELD)) {
			return 0;
		}
		return viewModel.decimal(blocking ? ViewModel.SHIELD_BLOCKING_HEIGHT : ViewModel.SHIELD_HEIGHT);
	}

	/** Whether the hand not holding the Riptide trident keeps its own pose while you spin (View Model's Riptide shield fix). */
	public static boolean riptideFix(ModuleState viewModel) {
		return viewModel.bool(ViewModel.SHIELD) && viewModel.bool(ViewModel.RIPTIDE_SHIELD);
	}

	/** Whether a held map stays up while you row (View Model's Show map in boat, under First Person Items). */
	public static boolean mapInBoat(ModuleState viewModel) {
		return viewModel.bool(ViewModel.FIRST_PERSON) && viewModel.bool(ViewModel.MAP_IN_BOAT);
	}
}
