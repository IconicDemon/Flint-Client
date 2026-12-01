package com.flintclient.qa.legacy;

import com.flintclient.qa.legacy.mixin.ClientPlayNetworkHandlerAccessor;
import com.mojang.authlib.GameProfile;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.text.LiteralText;

/**
 * The player list for 1.8.9 Tablist tours, without a server: {@code call com.flintclient.qa.legacy.QaTab.pings} gives every listed
 * player a different ping (one in each of Ping View's bands, and an unknown one), {@code QaTab.texts} a header and footer as
 * servers send them, {@code QaTab.chat N TEXT} N lines of chat at once. Dev-only.
 */
public final class QaTab {
	private static final int[] PINGS = {12, 75, 150, 320, -1, 45, 88, 199};

	private QaTab() {
	}

	/** A player-list entry with a ping (PlayerInfo's setter is Minecraft's own). */
	private static final class Pinged extends PlayerInfo {
		Pinged(GameProfile profile, int ping) {
			super(profile);
			setPing(ping);
		}
	}

	public static String pings() {
		Minecraft mc = Minecraft.getInstance();
		Map<UUID, PlayerInfo> players = ((ClientPlayNetworkHandlerAccessor) mc.getNetworkHandler()).flintqa$onlinePlayers();
		int i = 0;
		StringBuilder out = new StringBuilder();
		for (Map.Entry<UUID, PlayerInfo> e : players.entrySet()) {
			int ping = PINGS[i++ % PINGS.length];
			e.setValue(new Pinged(e.getValue().getProfile(), ping));
			out.append(e.getValue().getProfile().getName()).append('=').append(ping).append(' ');
		}
		return out.toString();
	}

	public static String texts() {
		Minecraft mc = Minecraft.getInstance();
		mc.gui.getPlayerTabOverlay().setHeader(new LiteralText("§6§lFlint QA Network\n§7play.example.test"));
		mc.gui.getPlayerTabOverlay().setFooter(new LiteralText("§bStore: store.example.test"));
		return "header and footer set";
	}

	public static String chat(String count, String text) {
		int n = Integer.parseInt(count);
		for (int i = 0; i < n; i++) {
			Minecraft.getInstance().gui.getChat().addMessage(new LiteralText(text.replace('_', ' ') + (n > 1 ? " #" + i : "")));
		}
		return n + " lines";
	}
}
