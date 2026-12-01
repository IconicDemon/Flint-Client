package com.flintclient.legacy.mods;

import com.flintclient.client.control.hud.render.HudLooks;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.HudMods;
import com.flintclient.legacy.module.HudBackend;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.entity.living.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.PotionItem;

/**
 * Your splash potions as uku's PotionCounter lists them: grouped by their first effect (or, with Show potion upgrades, by the
 * exact potion, with redstone for longer and glowstone for stronger ones), in the order they first appear in your inventory,
 * leaving out effects switched off. On 1.8.9 a splash potion is a potion item with the splash bit in its data: bit 6 makes it
 * longer, bit 5 stronger. The shared view draws the rows. The 1.8.9 backend of Potion Counter.
 */
public final class PotionCounter extends HudBackend {
	/** 1.8.9's effect ids (1-23) by newer Minecraft's names, as "Toggle individual potions" names them. */
	private static final String[] NAMES = {null, "speed", "slowness", "haste", "mining_fatigue", "strength", "instant_health",
		"instant_damage", "jump_boost", "nausea", "regeneration", "resistance", "fire_resistance", "water_breathing", "invisibility",
		"blindness", "night_vision", "hunger", "weakness", "poison", "wither", "health_boost", "absorption", "saturation"};

	public PotionCounter() {
		// Luck, Slow Falling and the 1.21 potions aren't in Minecraft 1.8.9.
		super("potion_counter", "potion_counter", "showLuck", "showSlowFalling", "showWindCharged", "showWeaving", "showOozing", "showInfested");
	}

	/** The rows to show (allocates a short list; the view asks once per HUD frame, as on 26.x). */
	public static List<HudLooks.PotionRow> rows(ModuleState s) {
		List<HudLooks.PotionRow> out = new ArrayList<HudLooks.PotionRow>();
		LocalClientPlayerEntity p = Minecraft.getInstance().player;
		if (p == null) {
			return out;
		}
		boolean upgrades = s.bool(HudMods.PotionCounter.SHOW_UPGRADES);
		List<Integer> keys = new ArrayList<Integer>();
		List<int[]> counts = new ArrayList<int[]>();
		ItemStack[] items = p.inventory.items;
		for (ItemStack stack : items) {
			if (stack == null || stack.getItem() != Items.POTION || !PotionItem.isSplashPotion(stack.getMetadata())) {
				continue;
			}
			List<StatusEffectInstance> effects = Items.POTION.getPotionEffects(stack);
			if (effects == null || effects.isEmpty()) {
				continue;
			}
			int key;
			if (upgrades) {
				key = stack.getMetadata();
				boolean shown = true;
				for (StatusEffectInstance e : effects) {
					shown &= shown(s, e.getId());
				}
				if (!shown) {
					continue;
				}
			} else {
				key = effects.get(0).getId();
				if (!shown(s, key)) {
					continue;
				}
			}
			int at = keys.indexOf(key);
			if (at < 0) {
				keys.add(key);
				// {count, the first potion's data: its icon}
				counts.add(new int[] {stack.size, stack.getMetadata()});
			} else {
				counts.get(at)[0] += stack.size;
			}
		}
		for (int i = 0; i < keys.size(); i++) {
			int[] c = counts.get(i);
			int data = c[1];
			ItemStack icon = new ItemStack(Items.POTION, c[0], data);
			out.add(new HudLooks.PotionRow(icon, c[0], upgrades && (data & 64) != 0, upgrades && (data & 32) != 0));
		}
		return out;
	}

	/** Whether "Toggle individual potions" leaves effect {@code id} on (an effect it doesn't list always is). */
	private static boolean shown(ModuleState s, int id) {
		String name = id > 0 && id < NAMES.length ? NAMES[id] : null;
		if (name == null) {
			return true;
		}
		for (int i = 0; i < HudMods.PotionCounter.EFFECTS.length; i++) {
			if (HudMods.PotionCounter.EFFECTS[i].equals(name)) {
				return s.bool(HudMods.PotionCounter.SHOWN[i]);
			}
		}
		return true;
	}
}
