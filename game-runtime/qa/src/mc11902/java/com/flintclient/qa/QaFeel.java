package com.flintclient.qa;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;

/**
 * "Feels like vanilla" checks (dev only), through {@code call} steps:
 * <ul>
 * <li>{@code call com.flintclient.qa.QaFeel.mouse DX DY}: a mouse movement of DX, DY window pixels handed to Minecraft's own
 * {@code MouseHandler.turnPlayer} (the accumulated movement it turns the player by each frame, sensitivity, smoothing and
 * every mod hook on that path included), then the yaw and pitch change, beside what vanilla's formula gives for the
 * sensitivity set.</li>
 * <li>{@code call com.flintclient.qa.QaFeel.walkStart} / {@code walkMark} / {@code walkEnd}: holds the forward key, then the
 * distance walked and the ticks it took between the mark and the end (steady walking speed, blocks a tick).</li>
 * </ul>
 */
public final class QaFeel {
	private static double markX;
	private static double markZ;
	private static int markTick;

	private QaFeel() {
	}

	public static String mouse(int dx, int dy) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer player = mc.player;
		if (player == null) {
			return "no player";
		}
		MouseHandler handler = mc.mouseHandler;
		Field fx = QaNames.field(MouseHandler.class, "accumulatedDX");
		Field fy = QaNames.field(MouseHandler.class, "accumulatedDY");
		// 1.19.x's turnPlayer reads the frame time itself (no argument); later lines pass it in.
		Method turn;
		boolean noArg = false;
		try {
			turn = QaNames.method(MouseHandler.class, "turnPlayer", double.class);
		} catch (NoSuchMethodException e) {
			turn = QaNames.method(MouseHandler.class, "turnPlayer");
			noArg = true;
		}
		float yaw = player.getYRot();
		float pitch = player.getXRot();
		fx.setDouble(handler, dx);
		fy.setDouble(handler, dy);
		if (noArg) {
			// It also turns only while the mouse counts as grabbed, which a no-grab QA game never is: the flag alone, for this
			// call (the cursor itself is never taken).
			Field grabbed = QaNames.field(MouseHandler.class, "mouseGrabbed");
			boolean was = grabbed.getBoolean(handler);
			grabbed.setBoolean(handler, true);
			try {
				turn.invoke(handler);
			} finally {
				grabbed.setBoolean(handler, was);
			}
		} else {
			turn.invoke(handler, 0.0);
		}
		float dYaw = player.getYRot() - yaw;
		float dPitch = player.getXRot() - pitch;
		double sens = mc.options.sensitivity().get();
		double d = sens * 0.6 + 0.2;
		double f = d * d * d * 8.0;
		int invert = mc.options.invertYMouse().get() ? -1 : 1;
		int invertX = 1; // no "invert mouse X" option on this line
		// Entity.turn: 0.15 degrees per unit (pitch clamped to +-90, not reached by the small moves used).
		float wantYaw = (float) (yaw + dx * f * invertX * 0.15) - yaw;
		float wantPitch = (float) (pitch + dy * f * invert * 0.15) - pitch;
		boolean same = Float.compare(dYaw, wantYaw) == 0 && Float.compare(dPitch, wantPitch) == 0;
		return String.format(Locale.ROOT, "feel mouse dx=%d dy=%d sens=%.6f smooth=%s dYaw=%.6f dPitch=%.6f vanilla dYaw=%.6f dPitch=%.6f %s", dx, dy,
			sens, mc.options.smoothCamera, dYaw, dPitch, wantYaw, wantPitch, same ? "SAME" : "DIFFERENT");
	}

	/**
	 * {@code call com.flintclient.qa.QaFeel.tap sneak} (or {@code sprint}): a press as short as a quick tap, counted by Minecraft
	 * as its keyboard handler counts one, the key never seen held at a tick; {@code toggles} then says what Toggle Sneak/Sprint
	 * holds.
	 */
	public static String tap(String which) {
		Minecraft mc = Minecraft.getInstance();
		net.minecraft.client.KeyMapping key = "sprint".equals(which) ? mc.options.keySprint : mc.options.keyShift;
		net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.getKey(key.saveString()));
		return "feel tap " + which;
	}

	public static String toggles() throws Exception {
		// Flint's own classes through reflection, as everywhere in QA.
		Object m = Class.forName("com.flintclient.client.control.feature.Features").getField("MOVEMENT").get(null);
		return "feel toggles sprint=" + m.getClass().getMethod("holdSprint").invoke(m) + " sneak=" + m.getClass().getMethod("holdSneak").invoke(m);
	}

	public static String walkStart() {
		Minecraft mc = Minecraft.getInstance();
		mc.options.keyUp.setDown(true);
		return "feel walk start at " + pos(mc.player);
	}

	public static String walkMark() {
		LocalPlayer p = Minecraft.getInstance().player;
		markX = p.getX();
		markZ = p.getZ();
		markTick = p.tickCount;
		return "feel walk mark at " + pos(p) + " tick " + markTick;
	}

	public static String walkEnd() {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer p = mc.player;
		double dist = Math.hypot(p.getX() - markX, p.getZ() - markZ);
		int ticks = p.tickCount - markTick;
		mc.options.keyUp.setDown(false);
		return String.format(Locale.ROOT, "feel walk ticks=%d dist=%.6f perTick=%.6f at %s", ticks, dist, ticks > 0 ? dist / ticks : 0, pos(p));
	}

	private static String pos(LocalPlayer p) {
		return p == null ? "-" : String.format(Locale.ROOT, "%.4f %.4f %.4f", p.getX(), p.getY(), p.getZ());
	}

	// ---- network: tab-list ping and chat round trip (r22net) ----

	private static String chatToken;
	private static long chatSentAt;
	private static final java.util.List<Double> CHAT_MS = new java.util.ArrayList<>();

	/** The own player's ping as the tab list shows it (the server's keep-alive round trip, ms). */
	public static String ping() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.getConnection() == null || mc.player == null) {
			return "r22net ping no connection";
		}
		var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
		return "r22net ping tab=" + (info == null ? "-" : info.getLatency()) + "ms";
	}

	/** Sends a chat message (as typing it does) and times until it shows in the chat (QaFrames.frame checks each frame). */
	public static String chat(String token) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		chatToken = token + "-" + (System.nanoTime() % 100000);
		Method send = QaNames.method(mc.getConnection().getClass(), "sendChat", String.class);
		chatSentAt = System.nanoTime();
		send.invoke(mc.getConnection(), chatToken);
		return "r22net chat sent " + chatToken;
	}

	public static String chatResult() {
		if (CHAT_MS.isEmpty()) {
			return "r22net chat none";
		}
		double[] v = CHAT_MS.stream().mapToDouble(Double::doubleValue).sorted().toArray();
		double sum = 0;
		for (double x : v) {
			sum += x;
		}
		return String.format(Locale.ROOT, "r22net chat n=%d mean=%.2fms median=%.2fms min=%.2fms max=%.2fms (send to shown in chat)", v.length,
			sum / v.length, v[v.length / 2], v[0], v[v.length - 1]);
	}

	/** From QaFrames.frame (the head of every runTick): has the chat message come back? */
	static void frame(Minecraft mc) {
		if (chatToken == null) {
			return;
		}
		try {
			Method lines = Class.forName("com.flintclient.qa.QaGame").getDeclaredMethod("chatLines", Minecraft.class);
			lines.setAccessible(true);
			for (Object line : (java.util.List<?>) lines.invoke(null, mc)) {
				StringBuilder text = new StringBuilder();
				((net.minecraft.util.FormattedCharSequence) line).accept((index, style, codePoint) -> {
					text.appendCodePoint(codePoint);
					return true;
				});
				if (text.indexOf(chatToken) >= 0) {
					CHAT_MS.add((System.nanoTime() - chatSentAt) / 1e6);
					FlintQa.log(String.format(Locale.ROOT, "r22net chat back %s in %.2fms", chatToken, (System.nanoTime() - chatSentAt) / 1e6));
					chatToken = null;
					return;
				}
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			FlintQa.log("r22net chat check failed " + e);
			chatToken = null;
		}
	}
}
