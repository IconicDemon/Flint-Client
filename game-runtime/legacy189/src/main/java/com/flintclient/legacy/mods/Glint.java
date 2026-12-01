package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.LookMods;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.client.render.texture.TextureUtil;
import net.minecraft.resource.Identifier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/**
 * Glint on 1.8.9, as on every line (26.3's {@code Mc263LookMods}): the enchantment glint on items (held, dropped, in menus) and
 * on worn armor, each Off, Default (Minecraft's own), Custom (a colour) or Chroma (round the colour wheel every 6 seconds). As
 * on 26.3, a colour is drawn as the glint's brightness in that colour: Custom and Chroma draw a grey copy of the resource pack's
 * glint picture (made once) tinted with the colour, where Minecraft tints its own with purple. Shiny potions isn't offered:
 * 1.8.9's potions already glint. The tooltip styles are the newer lines' only.
 */
public final class Glint extends Module {
	public static final int OFF = 0;
	public static final int DEFAULT = 1;
	public static final int CUSTOM = 2;
	public static final int CHROMA = 3;
	/** One turn of Chroma's colour wheel (milliseconds), as on 26.3. */
	public static final long CHROMA_MILLIS = 6000;
	private static final Identifier GLINT = new Identifier("textures/misc/enchanted_item_glint.png");
	private static final Identifier GREY = new Identifier("flintclient", "textures/misc/glint_grey");

	public final Setting.Choice armorMode = option(LookMods.Glint.ARMOR_MODE);
	public final Setting.Color armorColor = color(LookMods.Glint.ARMOR_COLOR);
	public final Setting.Choice itemMode = option(LookMods.Glint.ITEM_MODE);
	public final Setting.Color itemColor = color(LookMods.Glint.ITEM_COLOR);
	public final Setting.Bool numericLevels = bool(LookMods.Glint.NUMERIC_LEVELS);
	private boolean greyTried;
	private boolean greyMade;

	public Glint() {
		super(LookMods.Glint.ID, "glint");
	}

	/** The colour (RGB) a glint is drawn in for mode {@code mode} with Custom's {@code rgb}, at {@code millis}; -1: Minecraft's. */
	public static int colorOf(int mode, int rgb, long millis) {
		switch (mode) {
			case CUSTOM:
				return rgb & 0xFFFFFF;
			case CHROMA:
				return java.awt.Color.HSBtoRGB(Math.floorMod(millis, CHROMA_MILLIS) / (float) CHROMA_MILLIS, 0.75F, 1.0F) & 0xFFFFFF;
			default:
				return -1;
		}
	}

	/** A grey copy of a glint picture's pixels (ARGB, in place): each pixel's brightness, its alpha kept (as 26.3 recolours it). */
	public static void grey(int[] argb) {
		for (int i = 0; i < argb.length; i++) {
			int p = argb[i];
			int level = Math.max(p >> 16 & 255, Math.max(p >> 8 & 255, p & 255));
			argb[i] = p & 0xFF000000 | level << 16 | level << 8 | level;
		}
	}

	private static @Nullable Glint on() {
		if (!Flint.ready()) {
			return null;
		}
		Glint g = Flint.modules().glint;
		return g.enabled() ? g : null;
	}

	/** Whether {@code armor}'s (else items') glint is drawn at all. */
	public static boolean drawn(boolean armor) {
		Glint g = on();
		return g == null || (armor ? g.armorMode : g.itemMode).index() != OFF;
	}

	/** The colour (RGB) of the glint now, or -1 for Minecraft's own. */
	public static int color(boolean armor) {
		Glint g = on();
		if (g == null) {
			return -1;
		}
		int mode = (armor ? g.armorMode : g.itemMode).index();
		int c = colorOf(mode, (armor ? g.armorColor : g.itemColor).rgb(), System.currentTimeMillis());
		return c >= 0 && g.grey() ? c : -1;
	}

	/** The glint picture to bind: the grey copy when a colour of Flint's is drawn, else Minecraft's. */
	public static Identifier texture(boolean armor, Identifier vanilla) {
		return color(armor) >= 0 ? GREY : vanilla;
	}

	/** Makes the grey copy of the resource pack's glint once (false if it couldn't be read: Minecraft's glint stays). */
	private boolean grey() {
		if (greyTried) {
			return greyMade;
		}
		greyTried = true;
		try {
			Minecraft mc = Minecraft.getInstance();
			BufferedImage image;
			try (InputStream in = mc.getResourceManager().getResource(GLINT).asStream()) {
				image = TextureUtil.readImage(in);
			}
			DynamicTexture texture = new DynamicTexture(image);
			grey(texture.getPixels());
			mc.getTextureManager().register(GREY, texture);
			texture.upload();
			// Smoothed and repeating, as Minecraft's own glint is.
			GlStateManager.bindTexture(texture.getGlId());
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
			greyMade = true;
		} catch (Exception e) {
			Flint.LOG.warn("Flint: couldn't read the glint picture; Glint's colours draw Minecraft's", e);
		}
		return greyMade;
	}
}
