package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.entity.living.attribute.EntityAttributes;
import net.minecraft.item.Items;

/**
 * FOV Changer on 1.8.9: {@code ClientPlayerEntity.getFovModifier} with each of Minecraft's own modifiers (flying, sprint and
 * speed, drawing a bow) scaled by its percentage. The same arithmetic as 1.8.9's, so 100% everywhere is vanilla exactly.
 * 1.8.9 has no spyglass, so that row isn't offered.
 */
public final class FovChanger extends Module {
	public final Setting.Int bow = integer(VisualMods.FovChanger.BOW);
	public final Setting.Int flying = integer(VisualMods.FovChanger.FLYING);
	public final Setting.Int speed = integer(VisualMods.FovChanger.SPEED);

	public FovChanger() {
		super(VisualMods.FovChanger.ID, "fovchanger");
	}

	/** {@code player}'s FOV modifier as 1.8.9 works it out, each part scaled. */
	public float modifier(ClientPlayerEntity player) {
		float f = 1.0F;
		if (player.abilities.flying) {
			f *= 1 + 0.1F * flying.value() / 100.0F;
		}
		float walk = player.abilities.getWalkSpeed();
		float vanilla = (float) ((player.getAttribute(EntityAttributes.MOVEMENT_SPEED).get() / walk + 1.0D) / 2.0D);
		if (walk == 0.0F || Float.isNaN(vanilla) || Float.isInfinite(vanilla)) {
			vanilla = 1.0F;
		}
		f *= 1 + (vanilla - 1) * speed.value() / 100.0F;
		if (player.hasItemInUse() && player.getItemInUse().getItem() == Items.BOW) {
			float draw = player.getRemainingItemUseDuration() / 20.0F;
			draw = draw > 1.0F ? 1.0F : draw * draw;
			f *= 1.0F - draw * 0.15F * bow.value() / 100.0F;
		}
		return f;
	}
}
