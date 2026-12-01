package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.UtilityMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.text.LiteralText;
import net.minecraft.util.math.MathHelper;

/**
 * Death Info on 1.8.9, the shared module's backend, as on every line: where you died ("12, 64, -40 in the overworld"), as a
 * grey chat line only you see the moment you die (In chat), and one line under the score on the death screen (On the death
 * screen, drawn by DeathScreenInfoMixin).
 */
public final class DeathInfo extends Module {
	public final Setting.Bool chat = bool(UtilityMods.DeathInfo.CHAT);
	public final Setting.Bool screen = bool(UtilityMods.DeathInfo.SCREEN);
	private boolean wasDead;

	public DeathInfo() {
		super(UtilityMods.DeathInfo.ID, "deathinfo");
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		PlayerEntity player = mc.player;
		boolean dead = player != null && player.getHealth() <= 0;
		if (dead && !wasDead && chat.on()) {
			mc.gui.getChat().addMessage(new LiteralText("§7You died at " + where(player)));
		}
		wasDead = dead;
	}

	@Override
	protected void onDisable() {
		wasDead = false;
	}

	/** The death screen's line, or null when it is off. */
	public String screenLine(PlayerEntity player) {
		return enabled() && screen.on() && player != null ? where(player) : null;
	}

	/** "12, 64, -40 in the overworld": the block you are at and its dimension (1.8.9 numbers them -1, 0, 1). */
	public static String where(PlayerEntity player) {
		return MathHelper.floor(player.x) + ", " + MathHelper.floor(player.y) + ", " + MathHelper.floor(player.z) + " in the " + dimension(player.dimension);
	}

	static String dimension(int id) {
		switch (id) {
			case -1:
				return "nether";
			case 1:
				return "end";
			default:
				return "overworld";
		}
	}
}
