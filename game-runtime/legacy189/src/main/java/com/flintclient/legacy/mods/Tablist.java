package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.UtilityMods.TabEditor;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.TextRenderer;

/**
 * Tablist on 1.8.9, as on the other lines: the header, footer and players' heads hidden when asked, Ping View's numbers (in its
 * colours, with or without "ms") in place of the signal bars, you first in the list, up to 160 players, a tap of the key that
 * keeps the list open, and the list's panels and rows in the chosen colours. The players, their names and order are the
 * server's. Ping texts are made once per value and reused: nothing is allocated per frame.
 */
public final class Tablist extends Module {
	public final Setting.Bool hideHeader = bool(TabEditor.HIDE_HEADER);
	public final Setting.Bool hideFooter = bool(TabEditor.HIDE_FOOTER);
	public final Setting.Bool hideHeads = bool(TabEditor.HIDE_HEADS);
	public final Setting.Bool pingNumber = bool(TabEditor.PING_NUMBER);
	public final Setting.Bool hoist = bool(TabEditor.HOIST);
	public final Setting.Bool extend = bool(TabEditor.EXTEND);
	public final Setting.Bool toggle = bool(TabEditor.TOGGLE);
	public final Setting.Color pingGood = color(TabEditor.PING_GOOD);
	public final Setting.Color pingOk = color(TabEditor.PING_OK);
	public final Setting.Color pingBad = color(TabEditor.PING_BAD);
	public final Setting.Color pingTerrible = color(TabEditor.PING_TERRIBLE);
	public final Setting.Color pingUnknown = color(TabEditor.PING_UNKNOWN);
	public final Setting.Bool pingMs = bool(TabEditor.PING_MS);
	public final Setting.Bool pingShadow = bool(TabEditor.PING_SHADOW);
	public final Setting.Color background = color(TabEditor.BACKGROUND, TabEditor.BACKGROUND_OPACITY, true);
	public final Setting.Color row = color(TabEditor.ROW, TabEditor.ROW_OPACITY, true);

	/** Minecraft's colours for the list's panels and each player's row. */
	public static final int VANILLA_BACKGROUND = Integer.MIN_VALUE;
	public static final int VANILLA_ROW = 553648127;
	private static final int CACHED = 1000;
	private final String[] withMs = new String[CACHED];
	private final String[] plain = new String[CACHED];
	private boolean latched;
	private boolean keyWas;

	public Tablist() {
		super(TabEditor.ID, "tablist");
	}

	@Override
	protected void onDisable() {
		latched = false;
	}

	/** Whether the list shows: the key held (Minecraft), or with Toggle tablist, latched by a tap. */
	public boolean shown(boolean held) {
		if (!enabled() || !toggle.on()) {
			latched = false;
			keyWas = held;
			return held;
		}
		if (held && !keyWas) {
			latched = !latched;
		}
		keyWas = held;
		return latched;
	}

	public boolean hidesHeader() {
		return enabled() && hideHeader.on();
	}

	public boolean hidesFooter() {
		return enabled() && hideFooter.on();
	}

	public boolean hidesHeads() {
		return enabled() && hideHeads.on();
	}

	public int limit(int vanilla) {
		return enabled() && extend.on() ? 160 : vanilla;
	}

	/** A panel's or a row's colour: the module's in place of Minecraft's. */
	public int fill(int color) {
		if (!enabled()) {
			return color;
		}
		if (color == VANILLA_BACKGROUND) {
			return background.argb();
		}
		if (color == VANILLA_ROW) {
			return row.argb();
		}
		return color;
	}

	/** The ping column: Minecraft's 13 for the bars, 23 more for the numbers. */
	public int pingWidth(int vanilla) {
		return enabled() && pingNumber.on() ? vanilla + 23 : vanilla;
	}

	/** The list in the server's order, you moved to the top when asked (in place: the list is Minecraft's copy). */
	public void order(List<PlayerInfo> list) {
		Minecraft mc = Minecraft.getInstance();
		if (!enabled() || !hoist.on() || mc.player == null) {
			return;
		}
		UUID me = mc.player.getUuid();
		for (int i = 1; i < list.size(); i++) {
			PlayerInfo info = list.get(i);
			if (info.getProfile() != null && me.equals(info.getProfile().getId())) {
				list.add(0, list.remove(i));
				return;
			}
		}
	}

	/** Ping as numbers where Minecraft draws its bars (slot {@code width} wide from {@code x}); true when it drew. */
	public boolean drawPing(int width, int x, int y, PlayerInfo info) {
		if (!enabled() || !pingNumber.on()) {
			return false;
		}
		int latency = info.getPing();
		String text = text(latency);
		TextRenderer font = Minecraft.getInstance().textRenderer;
		font.draw(text, x + width - font.getWidth(text), y, color(latency), pingShadow.on());
		return true;
	}

	/** "N/A" for an unknown latency (1.8.9 reports it as negative; 0 or 1 ms is a server hiding pings), else the milliseconds, with "ms" when asked. */
	String text(int latency) {
		if (!TabEditor.pingKnown(latency)) {
			return "N/A";
		}
		boolean ms = pingMs.on();
		if (latency >= CACHED) {
			return ms ? latency + "ms" : Integer.toString(latency);
		}
		String[] cache = ms ? withMs : plain;
		String s = cache[latency];
		if (s == null) {
			s = ms ? latency + "ms" : Integer.toString(latency);
			cache[latency] = s;
		}
		return s;
	}

	/** Ping View's bands: 0 good under 50 ms, 1 ok under 100, 2 bad under 200, 3 terrible from there, 4 unknown. */
	public static int band(int latency) {
		return !TabEditor.pingKnown(latency) ? 4 : latency < 50 ? 0 : latency < 100 ? 1 : latency < 200 ? 2 : 3;
	}

	int color(int latency) {
		Setting.Color c;
		switch (band(latency)) {
			case 0:
				c = pingGood;
				break;
			case 1:
				c = pingOk;
				break;
			case 2:
				c = pingBad;
				break;
			case 3:
				c = pingTerrible;
				break;
			default:
				c = pingUnknown;
		}
		return 0xFF000000 | c.rgb();
	}
}
