package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.SkyClock;
import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.time.LocalTime;
import net.minecraft.client.Minecraft;

/**
 * Time Changer on 1.8.9, as on the other lines: the time of day your sky, sun, moon, stars, light and fog are drawn at (fixed to
 * an hour, the real-world clock, or a clock running at a speed of its own), moved by the time keys, and the moon phase (the
 * world's own, or one chosen). Only the client world's clock as the sky and the moon read it changes ({@code
 * mixin/TimeChanger189Mixin}: the celestial angle and the moon phase); the world's real time (crops, mobs, beds) and the
 * server's are untouched, and nothing is sent.
 */
public final class TimeChanger extends Module {
	public final Setting.Choice mode = option(VisualMods.TimeChanger.MODE);
	public final Setting.Int hour = integer(VisualMods.TimeChanger.HOUR);
	public final Setting.Int speed = integer(VisualMods.TimeChanger.SPEED);
	public final Setting.Choice moon = option(VisualMods.TimeChanger.MOON);
	public final Setting.Key forwardKey = key(VisualMods.TimeChanger.FORWARD_KEY);
	public final Setting.Key backKey = key(VisualMods.TimeChanger.BACK_KEY);

	private final SkyClock clock = new SkyClock();

	public TimeChanger() {
		super(VisualMods.TimeChanger.ID, "timechanger");
	}

	/** The world clock the sky and moon read now, from the world's own {@code vanilla} (the real one when off). */
	public long skyTicks(long vanilla) {
		if (!enabled()) {
			return vanilla;
		}
		boolean playing = Minecraft.getInstance().screen == null;
		clock.keys(playing && AutoText.held(forwardKey.code()), playing && AutoText.held(backKey.code()), System.nanoTime());
		long timeOfDay = SkyClock.timeOfDay(mode.index(), hour.value(), LocalTime.now(), speed.value(), System.currentTimeMillis())
			+ clock.offset();
		return SkyClock.ticks(vanilla, timeOfDay, moon.index());
	}

	/**
	 * The world clock {@code vanilla} moved to {@code hour}:{@code minute} of its own day (tick 0 is 6:00, 6000 noon): the day,
	 * and with it the moon phase, is kept.
	 */
	public static long skyTicks(long vanilla, int hour, int minute) {
		long timeOfDay = Math.floorMod((hour - 6) * 1000L + minute * 1000L / 60, 24000L);
		return SkyClock.ticks(vanilla, timeOfDay, 0);
	}
}
