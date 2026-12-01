package com.flintclient.qa.legacy;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.resource.Identifier;

/**
 * Minecraft 1.8.9: a test skin with every outer layer drawn (hat, jacket, sleeves, trousers, with holes), worn by every player
 * with a tab-list entry (you and QaBots' players) while it is on ({@code mixin/QaSkinInfoMixin}), so a tour can show 3D Skins on
 * an offline QA player. {@code call com.flintclient.qa.legacy.QaSkin.wear on|off [slim]}. Drawn here, pixel by pixel. Dev-only.
 */
public final class QaSkin {
	private static final Identifier SKIN = new Identifier("flintqa", "layered_skin");
	private static volatile boolean on;
	private static volatile boolean slim;
	private static boolean registered;

	private QaSkin() {
	}

	public static String wear(String state) {
		return wear(state, "wide");
	}

	public static String wear(String state, String arms) {
		on = state.equals("on");
		slim = arms.equals("slim");
		if (on && !registered) {
			DynamicTexture texture = new DynamicTexture(64, 64);
			int[] px = texture.getPixels();
			for (int y = 0; y < 64; y++) {
				for (int x = 0; x < 64; x++) {
					px[y * 64 + x] = pixel(x, y);
				}
			}
			texture.upload();
			Minecraft.getInstance().getTextureManager().register(SKIN, texture);
			registered = true;
		}
		return "layered test skin " + (on ? "on" : "off") + (slim ? " (slim)" : "");
	}

	private static boolean in(int x, int y, int x0, int y0, int x1, int y1) {
		return x >= x0 && y >= y0 && x < x1 && y < y1;
	}

	/** The base body in plain tones; each outer layer a bright pattern with every third pixel left clear. */
	private static int pixel(int x, int y) {
		boolean hole = (x * 7 + y * 3) % 5 == 0;
		if (in(x, y, 32, 0, 64, 16)) {
			return hole ? 0 : ((x + y) & 1) == 0 ? 0xFFE03030 : 0xFFFFD040;
		}
		if (in(x, y, 16, 32, 40, 48)) {
			return hole ? 0 : (y & 2) == 0 ? 0xFF2060E0 : 0xFF60C0FF;
		}
		if (in(x, y, 40, 32, 56, 48) || in(x, y, 48, 48, 64, 64)) {
			return hole ? 0 : (x & 2) == 0 ? 0xFF20B040 : 0xFFB0FF60;
		}
		if (in(x, y, 0, 32, 16, 48) || in(x, y, 0, 48, 16, 64)) {
			return hole ? 0 : ((x / 2 + y / 2) & 1) == 0 ? 0xFF8030C0 : 0xFFE080FF;
		}
		if (in(x, y, 0, 0, 32, 16)) {
			return 0xFFC89870;
		}
		if (in(x, y, 16, 16, 40, 32)) {
			return 0xFF404850;
		}
		if (in(x, y, 40, 16, 56, 32) || in(x, y, 32, 48, 48, 64)) {
			return 0xFFC89870;
		}
		if (in(x, y, 0, 16, 16, 32) || in(x, y, 16, 48, 32, 64)) {
			return 0xFF303040;
		}
		return 0;
	}

	public static Identifier skin(PlayerInfo info, Identifier vanilla) {
		return on ? SKIN : vanilla;
	}

	public static String model(String vanilla) {
		return on ? (slim ? "slim" : "default") : vanilla;
	}

	/**
	 * Every other player shows all its skin layers (a server sends each player's choice; QaBots' players have none set, so
	 * Minecraft would hide their outer layers).
	 */
	public static String layers() {
		Minecraft mc = Minecraft.getInstance();
		int n = 0;
		for (net.minecraft.entity.living.player.PlayerEntity p : mc.world.players) {
			if (p != mc.player) {
				p.getSyncedData().update(10, (byte) 0x7F);
				n++;
			}
		}
		return "layers shown on " + n + " players";
	}

	/** 3D Skins' counters (built skins, kept skins), for the tour's log. */
	public static String stats() throws Exception {
		Class<?> render = Class.forName("com.flintclient.legacy.mods.Skins3dRender");
		return "3d skins built=" + render.getMethod("built").invoke(null) + " kept=" + render.getMethod("kept").invoke(null);
	}
}
