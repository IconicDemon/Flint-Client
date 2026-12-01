package com.flintclient.legacy.mods;

import com.flintclient.legacy.module.HudBackend;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.stat.Stat;
import net.minecraft.stat.Stats;

/**
 * Your Play Time statistic (ptdisplay): asked of the server a second after you arrive, then every second in your own world and
 * once a minute on a server (as 26.x asks; Minecraft itself asks only when its Statistics screen opens), and counted on between
 * a server's answers. The shared view shows it. The 1.8.9 backend of Playtime.
 */
public final class Playtime extends HudBackend {
	static final int ASK_LOCAL = 20;
	static final int ASK_SERVER = 1200;
	private static int statValue = Integer.MIN_VALUE;
	private static long statAt;

	public Playtime() {
		super("playtime", "playtime");
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		ClientPlayNetworkHandler handler = mc.getNetworkHandler();
		LocalClientPlayerEntity p = mc.player;
		if (handler == null || p == null) {
			return;
		}
		int every = mc.isIntegratedServerRunning() ? ASK_LOCAL : ASK_SERVER;
		if (p.ticks == ASK_LOCAL || p.ticks % every == 0) {
			handler.sendPacket(new ClientStatusC2SPacket(ClientStatusC2SPacket.Status.REQUEST_STATS));
		}
	}

	/** The statistic in ticks as last sent, counted on between a server's answers; -1 without a player. */
	public static int ticks() {
		Minecraft mc = Minecraft.getInstance();
		LocalClientPlayerEntity p = mc.player;
		if (p == null || mc.world == null) {
			return -1;
		}
		int value = p.getStats().get(Stats.MINUTES_PLAYED);
		long now = System.nanoTime() / 1_000_000L;
		if (value != statValue) {
			statValue = value;
			statAt = now;
		}
		if (mc.isIntegratedServerRunning()) {
			return value;
		}
		long since = Math.max(0, Math.min((now - statAt) / 50, ASK_SERVER * 2L));
		return (int) Math.min(Integer.MAX_VALUE, value + since);
	}

	/** Ticks in the Statistics screen's time format (like "1.25 h"). */
	public static String format(int ticks) {
		return Stat.TIME_FORMATTER.format(ticks);
	}
}
