package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.LookMods;
import com.flintclient.client.platform.HudData;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ItemStack;

/**
 * Armor Bar on 1.8.9, as on every line: each armor icon in the colour of the piece its points come from (helmet's first, then
 * chestplate, leggings and boots), a piece close to breaking in the low colour, and a dot on pieces with Thorns. 1.8.9 has no
 * netherite and no Mending, so those rows stay out of sight on this line; iron and chain icons keep Minecraft's look.
 */
public final class ArmorBar extends Module {
	public final Setting.Bool material = bool(LookMods.ArmorBar.MATERIAL);
	public final Setting.Color leather = color(LookMods.ArmorBar.LEATHER);
	public final Setting.Color gold = color(LookMods.ArmorBar.GOLD);
	public final Setting.Color diamond = color(LookMods.ArmorBar.DIAMOND);
	public final Setting.Bool low = bool(LookMods.ArmorBar.LOW);
	public final Setting.Int lowAt = integer(LookMods.ArmorBar.LOW_AT);
	public final Setting.Color lowColor = color(LookMods.ArmorBar.LOW_COLOR);
	public final Setting.Bool thorns = bool(LookMods.ArmorBar.THORNS);
	public final Setting.Color thornsColor = color(LookMods.ArmorBar.THORNS_COLOR);
	public final Setting.Bool protection = bool(LookMods.ArmorBar.PROTECTION);
	public final Setting.Color allProtection = color(LookMods.ArmorBar.ALL_PROTECTION);
	public final Setting.Color fireProtection = color(LookMods.ArmorBar.FIRE_PROTECTION);
	public final Setting.Color blastProtection = color(LookMods.ArmorBar.BLAST_PROTECTION);
	public final Setting.Color projectileProtection = color(LookMods.ArmorBar.PROJECTILE_PROTECTION);
	/** Per piece: its protection enchantment's shimmer colour (0: none). */
	private final int[] shimmer = new int[4];
	private static int qaShimmers;
	private static int qaLastShimmer;
	/** Per armor point (up to 20 on 1.8.9): which piece it comes from (0 helmet to 3 boots), or -1. Read each tick. */
	private final int[] owner = new int[20];
	/** Per piece: its icon colour (0: Minecraft's) and whether it has Thorns. */
	private final int[] tint = new int[4];
	private final boolean[] thorny = new boolean[4];
	/** For the dev tour: icons drawn tinted, and Thorns dots. */
	private static int qaTinted;
	private static int qaDots;
	private static int qaLastTint;

	public ArmorBar() {
		super(LookMods.ArmorBar.ID, "armorbar");
	}

	@Override
	public void tick() {
		java.util.Arrays.fill(owner, -1);
		java.util.Arrays.fill(tint, 0);
		java.util.Arrays.fill(thorny, false);
		java.util.Arrays.fill(shimmer, 0);
		PlayerEntity player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
		int point = 0;
		for (int piece = 0; piece < 4; piece++) {
			// 1.8.9 keeps armor boots first: the helmet is slot 3.
			ItemStack stack = player.inventory.armor[3 - piece];
			if (stack == null || !(stack.getItem() instanceof ArmorItem)) {
				continue;
			}
			ArmorItem item = (ArmorItem) stack.getItem();
			for (int i = 0; i < item.protection && point < owner.length; i++) {
				owner[point++] = piece;
			}
			tint[piece] = colorOf(stack, item);
			thorny[piece] = EnchantmentHelper.getLevel(Enchantment.THORNS.id, stack) > 0;
			Enchantment[] kinds = {Enchantment.PROTECTION, Enchantment.FIRE_PROTECTION, Enchantment.BLAST_PROTECTION, Enchantment.PROJECTILE_PROTECTION};
			Setting.Color[] colors = {allProtection, fireProtection, blastProtection, projectileProtection};
			for (int p = 0; p < kinds.length; p++) {
				if (EnchantmentHelper.getLevel(kinds[p].id, stack) > 0) {
					shimmer[piece] = 0xFF000000 | colors[p].rgb();
				}
			}
		}
	}

	private int colorOf(ItemStack stack, ArmorItem item) {
		if (low.on() && stack.isDamageable()) {
			int max = stack.getMaxDamage();
			if (max > 0 && (max - stack.getDamage()) * 100 < max * lowAt.value()) {
				return 0xFF000000 | lowColor.rgb();
			}
		}
		if (!material.on()) {
			return 0;
		}
		switch (item.getTier()) {
			case CLOTH:
				return 0xFF000000 | leather.rgb();
			case GOLD:
				return 0xFF000000 | gold.rgb();
			case DIAMOND:
				return 0xFF000000 | diamond.rgb();
			default:
				return 0;
		}
	}

	/** One armor icon of Minecraft's row ({@code u} 34 full, 25 half, 16 empty), in its piece's colour. */
	public void icon(GameGui gui, int x, int y, int u, int v, int w, int h) {
		int i = (x - (HudData.guiWidth() / 2 - 91)) / 8;
		int piece = u != 16 && i >= 0 && i * 2 < owner.length ? owner[i * 2] : -1;
		int rgb = piece >= 0 ? tint[piece] : 0;
		if (rgb == 0) {
			gui.drawTexture(x, y, u, v, w, h);
		} else {
			GlStateManager.color4f(((rgb >> 16) & 255) / 255F, ((rgb >> 8) & 255) / 255F, (rgb & 255) / 255F, 1);
			gui.drawTexture(x, y, u, v, w, h);
			GlStateManager.color4f(1, 1, 1, 1);
			qaTinted++;
			qaLastTint = rgb & 0xFFFFFF;
		}
		if (piece >= 0 && protection.on() && shimmer[piece] != 0) {
			// A slow wave of colour along the bar, as on every line: the icon again in the protection's colour.
			float wave = 0.5F + 0.5F * (float) Math.sin(net.minecraft.client.Minecraft.getTime() / 420.0 - i * 0.7);
			int s = shimmer[piece];
			GlStateManager.enableBlend();
			GlStateManager.blendFuncSeparate(770, 771, 1, 0);
			GlStateManager.color4f(((s >> 16) & 255) / 255F, ((s >> 8) & 255) / 255F, (s & 255) / 255F, 0.18F + 0.32F * wave);
			gui.drawTexture(x, y, u, v, w, h);
			GlStateManager.color4f(1, 1, 1, 1);
			qaShimmers++;
			qaLastShimmer = s & 0xFFFFFF;
		}
		if (piece >= 0 && thorns.on() && thorny[piece]) {
			GuiElement.fill(x + 6, y + 6, x + 8, y + 8, 0xFF000000 | thornsColor.rgb());
			GlStateManager.color4f(1, 1, 1, 1);
			GlStateManager.enableTexture();
			GlStateManager.enableBlend();
			qaDots++;
		}
	}

	/** Dev tour: fails unless at least {@code tinted} icons were drawn tinted (the last in {@code lastRgb}, -1: any) and {@code dots} Thorns dots. */
	public static String qaExpect(int tinted, int lastRgb, int dots) {
		String state = "tinted=" + qaTinted + " lastTint=" + Integer.toHexString(qaLastTint) + " dots=" + qaDots;
		if (qaTinted < tinted || qaDots < dots || lastRgb >= 0 && qaLastTint != lastRgb) {
			throw new IllegalStateException("armor bar: expected tinted>=" + tinted + " last=" + Integer.toHexString(lastRgb) + " dots>=" + dots + ": " + state);
		}
		return state;
	}

	/** Dev tour: fails unless at least {@code shimmers} shimmer draws were made, the last in {@code rgb}. */
	public static String qaExpectShimmer(int shimmers, int rgb) {
		String state = "shimmers=" + qaShimmers + " lastShimmer=" + Integer.toHexString(qaLastShimmer);
		if (qaShimmers < shimmers || qaLastShimmer != rgb) {
			throw new IllegalStateException("protection shimmer: expected >=" + shimmers + " in " + Integer.toHexString(rgb) + ": " + state);
		}
		return state;
	}

	public static String qaReset() {
		qaShimmers = 0;
		qaLastShimmer = 0;
		qaTinted = 0;
		qaDots = 0;
		qaLastTint = 0;
		return "reset";
	}
}
