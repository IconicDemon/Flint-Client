package com.flintclient.legacy.mods;

import com.flintclient.client.control.hud.render.HudRenderer;
import com.flintclient.client.control.model.mods.UtilityMods;
import com.flintclient.client.platform.HudData;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;

/**
 * Boss Bar on 1.8.9: Minecraft's one boss bar drawn where the shared HUD placed the module (it holds the bar's place and size, as on
 * every line, so the HUD editor moves and sizes it), or hidden; its name with or without its shadow, in its own colour or yours.
 */
public final class BossBar extends Module {
	public final Setting.Bool hide = bool(UtilityMods.BossBar.HIDE);
	public final Setting.Bool shadow = bool(UtilityMods.BossBar.SHADOW);
	public final Setting.Bool overwrite = bool(UtilityMods.BossBar.OVERWRITE);
	public final Setting.Color color = color(UtilityMods.BossBar.COLOR);
	private final float[] rect = new float[4];

	public BossBar() {
		super(UtilityMods.BossBar.ID, "bossbar");
	}

	/** Starts drawing the bar at its placed spot; false when it stays where Minecraft puts it (nothing pushed). */
	public boolean begin() {
		if (!HudRenderer.lastRect(id, rect)) {
			return false;
		}
		float k = rect[2] / 182.0F;
		GlStateManager.pushMatrix();
		GlStateManager.translatef(rect[0], rect[1], 0);
		GlStateManager.scalef(k, k, 1);
		GlStateManager.translatef(-(HudData.guiWidth() / 2 - 91), -2, 0);
		return true;
	}

	/** The bar's name, as Minecraft draws it with its shadow in white. */
	public int name(TextRenderer font, String text, float x, float y, int vanilla) {
		return font.draw(text, x, y, overwrite.on() ? 0xFF000000 | color.rgb() : vanilla, shadow.on());
	}
}
