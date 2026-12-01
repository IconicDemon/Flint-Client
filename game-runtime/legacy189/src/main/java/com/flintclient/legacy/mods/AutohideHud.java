package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.AutoHide;
import com.flintclient.client.control.feature.Features;
import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.client.platform.HudData;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.item.ItemStack;

/**
 * Autohide HUD on 1.8.9: health and armor, food and air, the hotbar and experience slide away once nothing about them has changed
 * for the delay, and come back at once when something does. The shared {@link AutoHide} keeps the timing, as on every line.
 */
public final class AutohideHud extends Module {
	/** How far a part slides down before it is gone, in GUI pixels (as on every line). */
	private static final float SLIDE = 60;
	/** {@link #shift}: not drawn at all. */
	public static final float GONE = -1;
	public final Setting.Int delay = integer(VisualMods.AutohideHud.DELAY);
	public final Setting.Bool animate = bool(VisualMods.AutohideHud.ANIMATE);
	public final Setting.Int duration = integer(VisualMods.AutohideHud.DURATION);
	public final Setting.Bool separately = bool(VisualMods.AutohideHud.SEPARATELY);
	public final Setting.Bool health = bool(VisualMods.AutohideHud.HEALTH);
	public final Setting.Bool food = bool(VisualMods.AutohideHud.FOOD);
	public final Setting.Bool hotbar = bool(VisualMods.AutohideHud.HOTBAR);

	public AutohideHud() {
		super(VisualMods.AutohideHud.ID, "autohidehud");
	}

	@Override
	protected void onEnable() {
		Features.AUTO_HIDE.reset();
	}

	@Override
	public void tick() {
		LocalClientPlayerEntity player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
		long h = Float.floatToIntBits(player.getHealth());
		h = h * 31 + Float.floatToIntBits(player.getAbsorption());
		h = h * 31 + Float.floatToIntBits(player.getMaxHealth());
		h = h * 31 + player.getArmorProtection();
		long f = player.getHungerManager().getFoodLevel() * 31L + player.getBreath();
		long bar = player.inventory.selectedSlot;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = player.inventory.items[i];
			bar = bar * 31 + (stack == null ? 0 : System.identityHashCode(stack.getItem()) * 64L + stack.size);
		}
		bar = bar * 31 + player.xpLevel;
		bar = bar * 31 + Float.floatToIntBits(player.xpProgress);
		Features.AUTO_HIDE.tick(h, f, bar);
	}

	/** How far down to draw {@code part} ({@link AutoHide#HEALTH}...), in GUI pixels: 0 as usual, {@link #GONE} not at all. */
	public float shift(int part) {
		if (!enabled()) {
			return 0;
		}
		boolean chosen = part == AutoHide.HEALTH ? health.on() : part == AutoHide.FOOD ? food.on() : hotbar.on();
		if (!chosen) {
			return 0;
		}
		boolean slides = animate.on() && !com.flintclient.client.ui.kit.Kit.reduced();
		float hidden = Features.AUTO_HIDE.hidden(part, separately.on(), delay.value(), slides ? duration.value() : 0, HudData.partialTick());
		return hidden >= 1 ? GONE : hidden * SLIDE;
	}
}
