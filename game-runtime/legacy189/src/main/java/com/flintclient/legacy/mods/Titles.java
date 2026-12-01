package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.UtilityMods;
import com.flintclient.client.platform.HudData;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import net.minecraft.text.Formatting;

/**
 * Titles on 1.8.9: Title Tweaks' rules (adapted from Title Tweaks by Microcontrollers and Wyvest, LGPL-3.0, as on every line) on
 * 1.8.9's title and subtitle: disable, scale, automatic scale to the screen's width, vertical offsets, opacity and no shadow; and
 * titles, subtitles and action bar messages printed to your own chat, marked as such. Clear on disconnect waits out of sight.
 */
public final class Titles extends Module {
	public final Setting.Bool disable = bool(UtilityMods.Titles.DISABLE);
	public final Setting.Int scale = integer(UtilityMods.Titles.SCALE);
	public final Setting.Bool autoScale = bool(UtilityMods.Titles.AUTO_SCALE);
	public final Setting.Int titleOffset = integer(UtilityMods.Titles.TITLE_OFFSET);
	public final Setting.Int subtitleOffset = integer(UtilityMods.Titles.SUBTITLE_OFFSET);
	public final Setting.Int opacity = integer(UtilityMods.Titles.OPACITY);
	public final Setting.Bool noShadow = bool(UtilityMods.Titles.NO_SHADOW);
	public final Setting.Bool print = bool(UtilityMods.Titles.PRINT);
	public final Setting.Bool printActionbar = bool(UtilityMods.Titles.PRINT_ACTIONBAR);
	public final Setting.Bool actionBarHide = bool(UtilityMods.Titles.ACTION_BAR_HIDE);
	public final Setting.Int actionBarScale = integer(UtilityMods.Titles.ACTION_BAR_SCALE);
	public final Setting.Int actionBarX = integer(UtilityMods.Titles.ACTION_BAR_X);
	public final Setting.Int actionBarY = integer(UtilityMods.Titles.ACTION_BAR_Y);
	private String lastActionbar = "";

	public Titles() {
		super(UtilityMods.Titles.ID, "titletweaker");
	}

	/** Draws the title ({@code subtitle} false, at 4x) or subtitle (2x) as 1.8.9 would at ({@code x}, {@code y}), tweaked. */
	public int draw(TextRenderer font, String text, float x, float y, int color, boolean shadow, boolean subtitle) {
		if (!enabled()) {
			return font.draw(text, x, y, color, shadow);
		}
		if (disable.on()) {
			return 0;
		}
		float k = scale.value() / 100.0F;
		if (autoScale.on() && (subtitle || normal(text))) {
			float width = font.getWidth(text) * (subtitle ? 2.0F : 4.0F) + 50.0F;
			int screen = HudData.guiWidth();
			if (width > screen) {
				k = screen / width * scale.value() / 100.0F;
			}
		}
		int most = (int) (opacity.value() / 100.0F * 255.0F);
		int alpha = Math.min(color >>> 24, most);
		if (alpha <= 8) {
			// 1.8.9's font draws an alpha this low as opaque.
			return 0;
		}
		int ink = alpha << 24 | color & 0xFFFFFF;
		float at = y - (subtitle ? subtitleOffset.value() : titleOffset.value());
		GlStateManager.pushMatrix();
		GlStateManager.scalef(k, k, 1.0F);
		try {
			return font.draw(text, x, at, ink, shadow && !noShadow.on());
		} finally {
			GlStateManager.popMatrix();
		}
	}

	/**
	 * Draws the action bar's text as 1.8.9 would at ({@code x}, {@code y}) on a pose already at the bar's centre: hidden, or moved
	 * and scaled from that centre by the Action Bar settings.
	 */
	public int drawActionBar(TextRenderer font, String text, int x, int y, int color) {
		if (!enabled()) {
			return font.draw(text, x, y, color);
		}
		if (actionBarHide.on()) {
			return 0;
		}
		int size = actionBarScale.value();
		int dx = actionBarX.value();
		int dy = actionBarY.value();
		if (size == 100 && dx == 0 && dy == 0) {
			return font.draw(text, x, y, color);
		}
		float k = size / 100.0F;
		GlStateManager.pushMatrix();
		try {
			GlStateManager.translatef(dx, dy, 0.0F);
			GlStateManager.scalef(k, k, 1.0F);
			return font.draw(text, x, y, color);
		} finally {
			GlStateManager.popMatrix();
		}
	}

	/** Whether a title is text, not one or two private-use characters (an icon from a server's font). */
	private static boolean normal(String text) {
		if (text.isEmpty()) {
			return true;
		}
		char c = text.charAt(0);
		return !(c >= '' && c <= '') || text.length() > 2;
	}

	/** A title or subtitle arrived: printed to your chat when asked. */
	public void title(String text, boolean subtitle) {
		if (enabled() && print.on() && text != null && !text.trim().isEmpty()) {
			say(subtitle ? "Subtitle" : "Title", text);
		}
	}

	/** An action bar message arrived: printed once per distinct text when asked. */
	public void actionbar(String text) {
		if (!enabled() || !printActionbar.on() || text == null || text.trim().isEmpty() || text.equals(lastActionbar)) {
			return;
		}
		lastActionbar = text;
		say("Action bar", text);
	}

	private static void say(String kind, String text) {
		Text line = new LiteralText("[" + kind + "] ");
		line.getStyle().setColor(Formatting.DARK_GRAY);
		line.append(new LiteralText(text));
		Minecraft.getInstance().gui.getChat().addMessage(line);
	}
}
