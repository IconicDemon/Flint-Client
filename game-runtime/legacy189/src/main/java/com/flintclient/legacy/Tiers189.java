/*
 * Based on TierTagger (https://github.com/mctiers-dev/TierTagger), Copyright (c) 2025 MCTiers, mctiers.com.
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.flintclient.legacy;

import com.flintclient.legacy.mods.TierTagger;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.UUID;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.resource.Identifier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/**
 * Tier Tagger's tag before a name on Minecraft 1.8.9 (nametags and the player list), as the other lines show it: the
 * gamemode's picture and the tier ("HT3") in its colour, then a grey " | ". 1.8.9's text can only take its sixteen colours and
 * no pictures, so the tag rides in the name as a marked run Minecraft's measuring sees at its real width: a start marker
 * ({@code §3§2§1}, then the picture's number as two colour codes, all of no width), two spaces for the picture, the tier, and
 * {@code §r}. Where the name is drawn, {@link #draw} takes the markers out, draws the picture in its room and the tier in its
 * own colour, and hands the rest to {@link Marks#draw} (the Flint mark). The pictures are the other lines' gamemode icons
 * ({@code assets/flintclient/textures/font/tiers/<mode>.png}), read from this jar into dynamic textures on first use (1.8.9's
 * Fabric has no resource loader). Render thread.
 */
public final class Tiers189 {
	static final String START = "§3§2§1";
	private static final String END = "§r";
	/** The picture's room: two spaces (8 pixels in Minecraft's font), the picture drawn 8 by 8 in it. */
	private static final String ROOM = "  ";
	private static final String SEPARATOR = "§7 | §r";
	private static final int NO_ICON = 0xFF;
	private static final String HEX = "0123456789abcdef";
	/** The tiers in TierTagger's colour order (HT1 is the highest). */
	public static final String[] TIERS = {"HT1", "LT1", "HT2", "LT2", "HT3", "LT3", "HT4", "LT4", "HT5", "LT5"};
	/** The gamemodes with a picture (TierTagger's), by picture number; the file is the mode's name. */
	private static final String[] ICONS = {"axe", "mace", "nethop", "pot", "smp", "sword", "uhc", "vanilla", "bed", "bow", "creeper", "debuff",
		"dia_crystal", "dia_smp", "elytra", "manhunt", "minecart", "og_vanilla", "speed", "trident"};
	private static final Identifier[] PICTURES = new Identifier[ICONS.length];
	private static final boolean[] TRIED = new boolean[ICONS.length];

	private Tiers189() {
	}

	/** {@code name} with {@code player}'s tier tag before it, or as it is (Tier Tagger off there, or no tier to show). */
	public static String withTier(@Nullable UUID player, String name, boolean tab) {
		if (player == null || name.contains(START) || !Flint.ready()) {
			return name;
		}
		try {
			String prefix = Flint.modules().tierTagger.prefix(player, tab);
			return prefix.isEmpty() ? name : prefix + name;
		} catch (RuntimeException | LinkageError e) {
			Flint.fault(Flint.modules().tierTagger, e);
			return name;
		}
	}

	/**
	 * The marked tag for tier {@code label} in gamemode {@code mode}: {@code display} 0 picture and tier, 1 picture only, 2 tier
	 * only (as Display type; a mode without a picture shows its tier).
	 */
	public static String tag(String label, String mode, int display) {
		int icon = icon(mode);
		boolean picture = display != 2 && icon >= 0;
		boolean text = display != 1 || icon < 0;
		int code = icon >= 0 ? icon : NO_ICON;
		return START + "§" + HEX.charAt(code >> 4 & 15) + "§" + HEX.charAt(code & 15) + (picture ? ROOM : "") + (text ? label : "") + END + SEPARATOR;
	}

	/** A gamemode's picture number, or -1 (TierTagger's NethOP picture stands for neth_pot too). */
	static int icon(String mode) {
		String m = mode.equals("neth_pot") ? "nethop" : mode;
		for (int i = 0; i < ICONS.length; i++) {
			if (ICONS[i].equals(m)) {
				return i;
			}
		}
		return -1;
	}

	/**
	 * Draws {@code text} at ({@code x}, {@code y}) as {@code font} would; a tier tag in it gets its picture and its colour (as
	 * see-through as the text: the faint pass behind walls stays faint) and its markers taken out; the rest is drawn by
	 * {@link Marks#draw}.
	 */
	public static int draw(TextRenderer font, String text, float x, float y, int color, boolean shadow) {
		int at = text.indexOf(START);
		int body = at + START.length() + 4;
		int end = at < 0 || body > text.length() ? -1 : text.indexOf(END, body);
		if (end < 0 || text.charAt(at + START.length()) != '§' || text.charAt(at + START.length() + 2) != '§') {
			return Marks.draw(font, text, x, y, color, shadow);
		}
		int hi = HEX.indexOf(text.charAt(at + START.length() + 1));
		int lo = HEX.indexOf(text.charAt(at + START.length() + 3));
		int icon = hi < 0 || lo < 0 ? NO_ICON : hi << 4 | lo;
		String before = text.substring(0, at);
		String run = text.substring(body, end);
		String after = text.substring(end + END.length());
		float left = x;
		if (!before.isEmpty()) {
			Marks.draw(font, before, left, y, color, shadow);
			left += font.getWidth(before);
		}
		String label = run;
		if (icon != NO_ICON && run.startsWith(ROOM)) {
			label = run.substring(ROOM.length());
			Identifier picture = icon < PICTURES.length ? picture(icon) : null;
			if (picture != null) {
				int alpha = color >>> 24;
				float a = alpha == 0 ? 1.0F : alpha / 255.0F;
				Minecraft.getInstance().getTextureManager().bind(picture);
				GlStateManager.color4f(1.0F, 1.0F, 1.0F, a);
				GlStateManager.enableBlend();
				GuiElement.drawTexture(Math.round(left), Math.round(y) - 1, 0.0F, 0.0F, 32, 32, 8, 8, 32.0F, 32.0F);
				GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
			}
		}
		if (!label.isEmpty()) {
			TierTagger tiers = Flint.ready() ? Flint.modules().tierTagger : null;
			int rgb = tiers != null ? tiers.tierColor(label) : 0xD3D3D3;
			int alpha = color >>> 24;
			font.draw(label, left + font.getWidth(run.substring(0, run.length() - label.length())), y, (alpha == 0 ? 0xFF000000 : color & 0xFF000000) | rgb,
				shadow);
		}
		left += font.getWidth(run);
		return Marks.draw(font, after, left, y, color, shadow);
	}

	/** Picture {@code index}, read from this jar once (null when it can't be: the tag keeps its room without it). */
	private static @Nullable Identifier picture(int index) {
		if (!TRIED[index]) {
			TRIED[index] = true;
			String name = ICONS[index];
			try (InputStream in = Tiers189.class.getResourceAsStream("/assets/flintclient/textures/font/tiers/" + name + ".png")) {
				if (in == null) {
					throw new IllegalStateException("not in the jar");
				}
				BufferedImage image = ImageIO.read(in);
				int w = image.getWidth();
				int h = image.getHeight();
				DynamicTexture texture = new DynamicTexture(w, h);
				image.getRGB(0, 0, w, h, texture.getPixels(), 0, w);
				texture.upload();
				Identifier id = new Identifier("flintclient", "tiers/" + name);
				Minecraft.getInstance().getTextureManager().register(id, texture);
				// Drawn at a quarter of its size: smoothed, not every fourth pixel.
				Minecraft.getInstance().getTextureManager().bind(id);
				GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
				GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
				PICTURES[index] = id;
			} catch (Exception e) {
				Flint.LOG.warn("Flint: Tier Tagger's " + name + " picture couldn't be read; tags keep their room without it", e);
			}
		}
		return PICTURES[index];
	}
}
