package com.flintclient.legacy.mods;

import com.flintclient.client.control.hud.render.HudLooks;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.MoreHudMods;
import com.flintclient.legacy.module.HudBackend;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.text.Formatting;

/**
 * The item just taken in hand, listed as 26.x's Item Info lists it: its name (in its rarity's colour), its count, enchantments,
 * durability (red when low, with Low durability alert) and the item's own text lines; rebuilt only when the item in hand, its
 * count or the settings change. It takes the place of Minecraft's item name over the hotbar ({@code GameGuiMixin}). The shared
 * view draws it. The 1.8.9 backend of Item Info (1.8.9 has no shulker boxes or bundles, and no alert sound yet).
 */
public final class ItemInfo extends HudBackend {
	/** Rarity colours as Minecraft's own: common, uncommon, rare, epic. */
	private static final int[] RARITY = {0xFFFFFF, 0xFFFF55, 0x55FFFF, 0xFF55FF};
	private static final HudLooks.Held HELD = new HudLooks.Held();
	private static ItemStack stack;
	private static int heldSlot = -1;
	private static int heldRevision = -1;

	public ItemInfo() {
		super("item_info", "iteminfo", "container", "durabilityAlertSound", "durabilityAlertVolume");
	}

	@Override
	public void tick() {
		LocalClientPlayerEntity p = Minecraft.getInstance().player;
		if (p == null) {
			heldSlot = -1;
			stack = null;
			return;
		}
		ItemStack now = p.inventory.getSelectedItem();
		int slot = p.inventory.selectedSlot;
		ModuleState s = state();
		boolean changed = slot != heldSlot || !same(now, stack);
		boolean recount = !changed && now != null && stack != null && now.size != stack.size;
		if (changed || recount || s.revision() != heldRevision) {
			if (changed) {
				HELD.since = System.nanoTime();
			}
			heldSlot = slot;
			heldRevision = s.revision();
			stack = now == null ? null : now.copy();
			describe(s);
		}
	}

	@Override
	protected void onDisable() {
		heldSlot = -1;
		stack = null;
	}

	private static boolean same(ItemStack a, ItemStack b) {
		if (a == null || b == null) {
			return a == b;
		}
		return ItemStack.matchesItem(a, b) && ItemStack.matchesNbt(a, b);
	}

	/** What to show, or null with nothing in hand (or the mod off). */
	public static HudLooks.Held look() {
		return stack == null || stack.size <= 0 ? null : HELD;
	}

	private static void describe(ModuleState s) {
		HELD.lines.clear();
		HELD.colors.clear();
		HELD.count = "";
		HELD.revision++;
		if (stack == null || stack.size <= 0) {
			return;
		}
		String hover = stack.getHoverName();
		String name = Formatting.strip(hover);
		int color = RARITY[Math.max(0, Math.min(3, stack.getRarity().ordinal()))];
		// A name with its own colour code first (a renamed item, a server's item) keeps that colour.
		if (hover.length() > 1 && hover.charAt(0) == '§') {
			int code = "0123456789abcdef".indexOf(Character.toLowerCase(hover.charAt(1)));
			if (code >= 0) {
				color = colorCode(code);
			}
		}
		if (s.bool(MoreHudMods.ItemInfo.COUNT) && stack.size >= s.integer(MoreHudMods.ItemInfo.MIN_COUNT)) {
			HELD.count = (s.bool(MoreHudMods.ItemInfo.NO_PREFIX) ? "  " : "  x") + stack.size;
			HELD.countColor = s.rgb(MoreHudMods.ItemInfo.COUNT_COLOR) & 0xFFFFFF;
		}
		add(name, color);
		if (s.bool(MoreHudMods.ItemInfo.ENCHANTS)) {
			Map<Integer, Integer> enchantments = EnchantmentHelper.getEnchantments(stack);
			int shown = 0;
			for (Map.Entry<Integer, Integer> entry : enchantments.entrySet()) {
				if (shown == 6) {
					add("+" + (enchantments.size() - shown) + " more", s.rgb(MoreHudMods.ItemInfo.ENCHANTS_COLOR));
					break;
				}
				Enchantment e = Enchantment.byId(entry.getKey());
				if (e != null) {
					add(e.getName(entry.getValue()), s.rgb(MoreHudMods.ItemInfo.ENCHANTS_COLOR));
					shown++;
				}
			}
		}
		if (s.bool(MoreHudMods.ItemInfo.DURABILITY) && stack.isDamageable()) {
			int max = stack.getMaxDamage();
			int left = max - stack.getDamage();
			boolean low = s.bool(MoreHudMods.ItemInfo.ALERT) && left * 100 < max * s.integer(MoreHudMods.ItemInfo.ALERT_AT);
			add(left + " / " + max, low ? s.rgb(MoreHudMods.ItemInfo.ALERT_COLOR) : s.rgb(MoreHudMods.ItemInfo.DURABILITY_COLOR));
		}
		if (s.bool(MoreHudMods.ItemInfo.LORE) && stack.hasNbt()) {
			NbtCompound display = stack.getNbt().getCompound("display");
			NbtList lore = display.getList("Lore", 8);
			for (int i = 0; i < lore.size() && i < 4; i++) {
				add(Formatting.strip(lore.getString(i)), s.rgb(MoreHudMods.ItemInfo.LORE_COLOR));
			}
		}
	}

	/** Minecraft's colour for format code {@code code} (0-15). */
	private static int colorCode(int code) {
		int base = (code >> 3 & 1) * 85;
		int r = (code >> 2 & 1) * 170 + base;
		int g = (code >> 1 & 1) * 170 + base;
		int b = (code & 1) * 170 + base;
		if (code == 6) {
			r += 85;
		}
		return r << 16 | g << 8 | b;
	}

	private static void add(String line, int rgb) {
		HELD.lines.add(line);
		HELD.colors.add(rgb & 0xFFFFFF);
	}
}
