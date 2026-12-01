package com.flintclient.qa;

import java.lang.reflect.Method;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * A simple fighter for server tours: faces the nearest other player every 100 ms, walks to them when out of reach, swings
 * every ~0.5 s, and respawns after a death. {@code call com.flintclient.qa.QaFight.start} / {@code stop}. Plus the Recap
 * library's newest clip: who its POV lists ({@code menuLatest}) and Inspect on one of them ({@code inspectLatest NAME}).
 * Dev-only.
 */
public final class QaFight {
	private static volatile boolean on;
	private static int swings;
	private static int deaths;

	private QaFight() {
	}

	public static String start() {
		if (on) {
			return "already";
		}
		on = true;
		Thread t = new Thread(() -> {
			int n = 0;
			while (on) {
				int k = n++;
				Minecraft.getInstance().execute(() -> tick(k % 5 == 0));
				try {
					Thread.sleep(100);
				} catch (InterruptedException e) {
					return;
				}
			}
			Minecraft.getInstance().execute(() -> Minecraft.getInstance().options.keyUp.setDown(false));
		}, "QA fight");
		t.setDaemon(true);
		t.start();
		return "fighting";
	}

	/** One left click now (Minecraft's own startAttack: hits what the crosshair is on, else swings at the air). */
	public static String swing() {
		Minecraft mc = Minecraft.getInstance();
		try {
			QaNames.method(Minecraft.class, "startAttack").invoke(mc);
			swings++;
			return "swing " + swings;
		} catch (ReflectiveOperationException | RuntimeException e) {
			return "swing failed " + e;
		}
	}

	public static String stop() {
		on = false;
		return "stopped swings=" + swings + " deaths=" + deaths;
	}

	private static void tick(boolean swing) {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer you = mc.player;
		if (you == null || mc.level == null) {
			return;
		}
		if (you.isDeadOrDying()) {
			if (swing) {
				deaths++;
				you.respawn();
				QaGame.setScreen(mc, null);
				FlintQa.log("fight: died, respawning (" + deaths + ")");
			}
			return;
		}
		if (QaGame.screen(mc) != null) {
			return;
		}
		Player target = mc.level.players().stream().filter(p -> p != you && p.isAlive()).min(Comparator.comparingDouble(you::distanceToSqr))
			.orElse(null);
		if (target == null) {
			mc.options.keyUp.setDown(false);
			return;
		}
		double dx = target.getX() - you.getX();
		double dz = target.getZ() - you.getZ();
		double dy = target.getEyeY() - 0.3 - you.getEyeY();
		double flat = Math.sqrt(dx * dx + dz * dz);
		float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
		float pitch = (float) -Math.toDegrees(Math.atan2(dy, flat));
		you.setYRot(yaw);
		you.setXRot(pitch);
		you.setYHeadRot(yaw);
		mc.options.keyUp.setDown(flat > 2.6);
		if (swing && flat < 4.5) {
			try {
				Method m = QaNames.method(Minecraft.class, "startAttack");
				m.invoke(mc);
				swings++;
			} catch (ReflectiveOperationException | RuntimeException e) {
				FlintQa.log("fight: swing failed " + e);
			}
		}
	}

	// The client classes by name: the QA mod compiles without them.
	private static Object call(Object on, String name) throws Exception {
		Method m = on.getClass().getMethod(name);
		m.setAccessible(true);
		return m.invoke(on);
	}

	private static Object newest() throws Exception {
		Class<?> recaps = Class.forName("com.flintclient.client.control.recap.Recaps");
		List<?> clips = (List<?>) ((java.util.concurrent.CompletableFuture<?>) recaps.getMethod("list").invoke(null)).get(10, TimeUnit.SECONDS);
		Object best = null;
		long at = Long.MIN_VALUE;
		for (Object c : clips) {
			long t = (Long) call(c, "createdEpochMs");
			if (t > at) {
				at = t;
				best = c;
			}
		}
		if (best == null) {
			throw new IllegalStateException("no clips");
		}
		return best;
	}

	private static Class<?> povLink() throws Exception {
		return Class.forName("com.flintclient.client.control.recap.PovLink");
	}

	private static Object players(Object clip) throws Exception {
		Class<?> info = Class.forName("com.flintclient.client.control.feature.clips.ClipInfo");
		return povLink().getMethod("players", info).invoke(null, clip);
	}

	/** Who the newest clip's POV lists (what its right-click menu offers). */
	public static String menuLatest() throws Exception {
		Object clip = newest();
		Object players = players(clip);
		return "clip " + call(clip, "id") + " " + call(clip, "durationMs") + " ms; players=" + call(players, "list") + " why=" + call(players, "why");
	}

	/** Inspect on {@code who} in the newest clip, as the clip menu's Inspect does, 10 s before the clip's end. */
	public static String inspectLatest(String who) throws Exception {
		Object clip = newest();
		Class<?> info = Class.forName("com.flintclient.client.control.feature.clips.ClipInfo");
		for (Object w : (List<?>) call(players(clip), "list")) {
			String name = String.valueOf(call(w, "name"));
			String key = String.valueOf(call(w, "key"));
			if (name.equals(who) || key.equals(who)) {
				double at = Math.max(0, (Long) call(clip, "durationMs") / 1000.0 - 10);
				java.util.function.DoubleConsumer back = t -> FlintQa.log("POV back at " + t);
				Object opened = povLink().getMethod("onInspect", info, String.class, double.class, java.util.function.DoubleConsumer.class)
					.invoke(null, clip, key, at, back);
				return "inspect " + name + " at " + at + " s -> " + opened;
			}
		}
		return "nobody named " + who + " in " + call(clip, "id");
	}
}
