package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.ViewOverlays;
import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.entity.living.effect.StatusEffect;
import net.minecraft.entity.particle.ParticleType;

/**
 * Overlay on 1.8.9: the fire overlay moved up or down, faded or hidden (also while Fire Resistance protects you); the pumpkin blur,
 * the underwater tint, the portal swirl and the Elder Guardian curse hidden when asked; Night Vision steady or off. Only what is
 * drawn on your own screen. 1.8.9 has no powder snow and no spyglass; its nausea wobble is the camera's own warp (shared with the
 * portal's), so those rows aren't offered.
 */
public final class Overlay extends Module {
	/** The particle that draws the Elder Guardian's face (1.8.9 numbers its particles). */
	private static final int ELDER_GUARDIAN_ID = ParticleType.MOB_APPEARANCE.getId();

	public final Setting.Decimal fireHeight = decimal(VisualMods.Overlay.FIRE_HEIGHT, 100, "");
	public final Setting.Int fireOpacity = integer(VisualMods.Overlay.FIRE_OPACITY);
	public final Setting.Bool fireResistance = bool(VisualMods.Overlay.FIRE_RESISTANCE);
	public final Setting.Bool pumpkin = bool(VisualMods.Overlay.PUMPKIN);
	public final Setting.Bool underwater = bool(VisualMods.Overlay.UNDERWATER);
	public final Setting.Bool portal = bool(VisualMods.Overlay.PORTAL);
	public final Setting.Bool elderGuardian = bool(VisualMods.Overlay.ELDER_GUARDIAN);
	public final Setting.Choice nightVision = option(VisualMods.Overlay.NIGHT_VISION);

	public Overlay() {
		super(VisualMods.Overlay.ID, "overlay");
	}

	/** Whether the flames are left out: at 0% opacity, or while Fire Resistance protects you and that hides them. */
	public boolean fireHidden() {
		if (!enabled()) {
			return false;
		}
		if (fireOpacity.value() <= 0) {
			return true;
		}
		if (!fireResistance.on()) {
			return false;
		}
		ClientPlayerEntity player = Minecraft.getInstance().player;
		return player != null && player.hasStatusEffect(StatusEffect.FIRE_RESISTANCE);
	}

	/** How far the flames move up (positive) or down; 0 while Overlay is off. */
	public float fireHeight() {
		return enabled() ? fireHeight.decimal() : 0;
	}

	/** The flames' alpha from Minecraft's. */
	public float fireAlpha(float vanilla) {
		return enabled() ? ViewOverlays.fireAlpha(vanilla, fireOpacity.value()) : vanilla;
	}

	public boolean hidePumpkin() {
		return enabled() && pumpkin.on();
	}

	public boolean hideUnderwater() {
		return enabled() && underwater.on();
	}

	public boolean hidePortal() {
		return enabled() && portal.on();
	}

	/** Whether this particle (its 1.8.9 id) is the Elder Guardian curse and that is hidden. */
	public boolean hideParticle(int type) {
		return type == ELDER_GUARDIAN_ID && enabled() && elderGuardian.on();
	}

	/** Night Vision's glow from Minecraft's. */
	public float nightVision(float vanilla) {
		return enabled() ? ViewOverlays.nightVision(nightVision.index(), vanilla) : vanilla;
	}
}
