package com.flintclient.client.clips.pov;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * A clip's match data (the {@code .flintpov} sidecar): who was there, and per game tick where each of them stood, looked,
 * swung and was hurt, with their equipment as it changed. The POV viewer re-renders a clip from any of them with it.
 *
 * <p>Same idea as Flashback's per-tick {@code ActionMoveEntities} and ReplayMod's spectate (the camera put on the
 * recorded entity), but only what a fight needs: no packets and no chunks, so it records for free and a 30 s clip's
 * file is a few tens of KB. Blocks come from the live world when the viewer is still there (the viewer says so when not).
 *
 * <p>Platform-free (pure JDK), so every line, 1.8.9 included, reads and writes the same file. Stored struct-of-arrays:
 * one array per field per actor, indexed by tick; sampling between two ticks allocates nothing.
 */
public final class PovTimeline {
	static final int MAGIC = 0x464C5056; // "FLPV"
	static final int VERSION = 1;
	/** After the actors: each one's camera keys (older readers stop before it, so old Flint still opens new clips). */
	static final int CAMERA_MAGIC = 0x464C4341; // "FLCA"
	/** Another player's view lead when the clip doesn't say (Minecraft's 3-tick easing and the update interval, no ping). */
	public static final int DEFAULT_LEAD_MS = 125;
	/**
	 * Recorded slots: 0-5 the equipment (main hand, off hand, feet, legs, chest, head); for the recording player also 6-14 the
	 * hotbar and 15 its HUD state ({@link #hud}). Stored as equipment entries, so the file format is unchanged: older clips
	 * simply have none of the extra slots, and an older Flint ignores them.
	 */
	public static final int SLOTS = 16;
	/** The first hotbar slot (hotbar slot i is HOTBAR + i). */
	public static final int HOTBAR = 6;
	/** The recording player's food, saturation, XP level, XP progress and selected hotbar slot ({@link #hud}). */
	public static final int HUD = 15;

	/** The HUD slot's value: "food,saturation,level,progress,selected". */
	public static String hud(int food, float saturation, int level, float progress, int selected) {
		return food + "," + saturation + "," + level + "," + progress + "," + selected;
	}

	/** The HUD slot's value with the game mode's id: "food,saturation,level,progress,selected,mode". */
	public static String hud(int food, float saturation, int level, float progress, int selected, int mode) {
		return hud(food, saturation, level, progress, selected) + "," + mode;
	}

	/** {@link #hud} parsed: {food, saturation, level, progress, selected[, mode]}, or null when not recorded. */
	public static float[] hud(String value) {
		if (value == null || value.isEmpty()) {
			return null;
		}
		String[] p = value.split(",");
		if (p.length != 5 && p.length != 6) {
			return null;
		}
		try {
			float[] out = new float[p.length];
			for (int i = 0; i < p.length; i++) {
				out[i] = Float.parseFloat(p[i]);
			}
			return out;
		} catch (NumberFormatException e) {
			return null;
		}
	}
	public static final int MAINHAND = 0;
	public static final int OFFHAND = 1;
	public static final int FEET = 2;
	public static final int LEGS = 3;
	public static final int CHEST = 4;
	public static final int HEAD = 5;
	/** Flag bits per tick. */
	public static final int CROUCHING = 1;
	public static final int SPRINTING = 2;
	public static final int FALL_FLYING = 4;
	public static final int SWIMMING = 8;
	public static final int ON_GROUND = 16;
	public static final int INVISIBLE = 32;
	/** A living entity (has a POV worth watching); items, projectiles and the like don't. */
	public static final int LIVING = 64;

	/** Someone recorded: a player (type "minecraft:player") or a living mob. */
	public static final class Actor {
		/** Stable within the file: "p:" + UUID for players, "e:" + entity id otherwise. */
		public final String key;
		public final String name;
		/** The entity type's id, e.g. "minecraft:player", "minecraft:zombie". */
		public final String type;
		public final long uuidMost;
		public final long uuidLeast;
		/** The recording player. */
		public final boolean local;
		final boolean[] present;
		final double[] x;
		final double[] y;
		final double[] z;
		final float[] yaw;
		final float[] pitch;
		final float[] headYaw;
		final float[] bodyYaw;
		final float[] eye;
		final float[] attack;
		final byte[] hurt;
		final byte[] flags;
		/** Equipment changes, sorted by tick: tick, slot, item id ("" = empty). */
		final List<int[]> equipTicks = new ArrayList<>();
		final List<String> equipItems = new ArrayList<>();
		/** Entity metadata keyframes, sorted by tick: the line's encoded full non-default values (opaque here). */
		final List<Integer> metaTicks = new ArrayList<>();
		final List<String> metaValues = new ArrayList<>();

		public Actor(String key, String name, String type, long uuidMost, long uuidLeast, boolean local, int ticks) {
			this.key = key;
			this.name = name;
			this.type = type;
			this.uuidMost = uuidMost;
			this.uuidLeast = uuidLeast;
			this.local = local;
			present = new boolean[ticks];
			x = new double[ticks];
			y = new double[ticks];
			z = new double[ticks];
			yaw = new float[ticks];
			pitch = new float[ticks];
			headYaw = new float[ticks];
			bodyYaw = new float[ticks];
			eye = new float[ticks];
			attack = new float[ticks];
			hurt = new byte[ticks];
			flags = new byte[ticks];
		}

		public boolean player() {
			return "minecraft:player".equals(type);
		}

		/** Whether it is a living entity (flag {@link #LIVING} on its ticks). */
		public boolean living() {
			for (int t = 0; t < present.length; t++) {
				if (present[t]) {
					return (flags[t] & LIVING) != 0;
				}
			}
			return false;
		}

		/** One tick's state; the equipment goes through {@link #equip}. */
		public void set(int tick, double x, double y, double z, float yaw, float pitch, float headYaw, float bodyYaw, float eye,
			float attack, int hurt, int flags) {
			present[tick] = true;
			this.x[tick] = x;
			this.y[tick] = y;
			this.z[tick] = z;
			this.yaw[tick] = yaw;
			this.pitch[tick] = pitch;
			this.headYaw[tick] = headYaw;
			this.bodyYaw[tick] = bodyYaw;
			this.eye[tick] = eye;
			this.attack[tick] = attack;
			this.hurt[tick] = (byte) Math.max(0, Math.min(127, hurt));
			this.flags[tick] = (byte) flags;
		}

		/** A slot's item from this tick on (call in tick order). */
		public void equip(int tick, int slot, String item) {
			equipTicks.add(new int[] {tick, slot});
			equipItems.add(item == null ? "" : item);
		}

		/** A metadata keyframe from this tick on (call in tick order); the encoding is the Minecraft line's. */
		public void meta(int tick, String encoded) {
			metaTicks.add(tick);
			metaValues.add(encoded == null ? "" : encoded);
		}

		/** The latest metadata keyframe at or before a tick ("" when none). */
		public String metaAt(int tick) {
			String found = "";
			for (int i = 0; i < metaTicks.size() && metaTicks.get(i) <= tick; i++) {
				found = metaValues.get(i);
			}
			return found;
		}

		/** The item in a slot at a tick ("" when empty or never seen). */
		public String item(int tick, int slot) {
			String found = "";
			for (int i = 0; i < equipTicks.size(); i++) {
				int[] e = equipTicks.get(i);
				if (e[0] > tick) {
					break;
				}
				if (e[1] == slot) {
					found = equipItems.get(i);
				}
			}
			return found;
		}

		/** A tick's recorded position (for walk cycles and the like). */
		public double x(int tick) {
			return x[tick];
		}

		public double y(int tick) {
			return y[tick];
		}

		public double z(int tick) {
			return z[tick];
		}

		/** The server's targets for this actor, each from the tick it arrived: {tick, x, y, z, yaw, pitch}. */
		final List<double[]> camKeys = new ArrayList<>();

		public void cameraKey(int tick, double x, double y, double z, float yaw, float pitch) {
			camKeys.add(new double[] {tick, x, y, z, yaw, pitch});
		}

		/**
		 * How far behind this player's own screen the recording client saw them, ms: Minecraft eases a remote player over 3
		 * ticks toward each update (about 100 ms), the server sends player updates every other tick (about 25 ms on average),
		 * plus half of each side's ping. Their POV camera plays this much ahead (0 = unknown: {@link #DEFAULT_LEAD_MS}).
		 */
		public int leadMs;

		public int cameraKeys() {
			return camKeys.size();
		}

		public float yaw(int tick) {
			return yaw[tick];
		}

		public float pitch(int tick) {
			return pitch[tick];
		}

		public int flags(int tick) {
			return flags[tick];
		}

		public boolean presentAt(int tick) {
			return tick >= 0 && tick < present.length && present[tick];
		}
	}

	/** One actor's state at a moment, filled by {@link #sample}; reuse one per actor. */
	/**
	 * Ticks since the actor's last swing began at or before {@code tick} (a click restarts the attack cooldown there, so the
	 * HUD's attack indicator and the lowered hand refill from it as they did on the player's screen), or -1 if none is in reach.
	 */
	public static int ticksSinceSwing(Actor a, int tick) {
		if (a == null || a.attack.length == 0) {
			return -1;
		}
		int t = Math.min(tick, a.attack.length - 1);
		for (int back = 0; t >= 0 && back < 200; back++, t--) {
			if (!a.present[t] || a.attack[t] <= 0) {
				continue;
			}
			boolean began = t == 0 || !a.present[t - 1] || a.attack[t - 1] <= 0 || a.attack[t] < a.attack[t - 1];
			if (began) {
				return Math.max(0, tick - t);
			}
		}
		return -1;
	}

	public static final class Pose {
		public boolean present;
		public double x;
		public double y;
		public double z;
		public float yaw;
		public float pitch;
		public float headYaw;
		public float bodyYaw;
		public float eye;
		/** Minecraft's attack animation, 0..1. */
		public float attack;
		/** Ticks of red hurt flash left (Minecraft's hurtTime). */
		public int hurt;
		public int flags;
		/** The tick the moment falls in (the earlier of the two sampled). */
		public int tick;

		public boolean has(int flag) {
			return (flags & flag) != 0;
		}
	}

	public final String dimension;
	public final long startEpochMs;
	/** Each tick's time after the start, ms (ticks follow the game, so a laggy tick is longer). */
	final int[] tickMs;
	/** The ticks' playback times: one recorded tick per 50 ms game tick, exactly as recorded (no smoothing). */
	final double[] playMs;
	public final List<Actor> actors = new ArrayList<>();

	public PovTimeline(String dimension, long startEpochMs, int[] tickMs) {
		this.dimension = dimension == null ? "" : dimension;
		this.startEpochMs = startEpochMs;
		this.tickMs = tickMs;
		this.playMs = smooth(tickMs);
	}

	static double[] smooth(int[] ms) {
		// Each tick's play time is a straight-line fit of the recorded stamps around it (FIT ticks each side): evenly spaced
		// locally (a client stamps ticks in bursts, two in one frame then a long gap, which jerked), yet following the real
		// pace, so a slow stretch plays slowly and the clip ends when it really ended (exactly 50 ms a tick ran about 2% fast
		// on a loaded game and drifted 0.4 s from the video by a 20 s clip's end). Strictly increasing.
		int n = ms.length;
		double[] out = new double[n];
		for (int i = 0; i < n; i++) {
			int lo = Math.max(0, i - FIT);
			int hi = Math.min(n - 1, i + FIT);
			double sx = 0;
			double sy = 0;
			double sxx = 0;
			double sxy = 0;
			int k = hi - lo + 1;
			for (int j = lo; j <= hi; j++) {
				sx += j;
				sy += ms[j];
				sxx += (double) j * j;
				sxy += (double) j * ms[j];
			}
			double den = k * sxx - sx * sx;
			double slope = den == 0 ? 50 : (k * sxy - sx * sy) / den;
			double v = (sy - slope * sx) / k + slope * i;
			out[i] = i == 0 ? Math.max(0, v) : Math.max(v, out[i - 1] + 1);
		}
		return out;
	}

	/** Recorded ticks each side of a tick in its play-time fit (about a second in all). */
	static final int FIT = 10;

	/** How far a playback moment is into its tick (0 at the tick, 1 at the next), for what Minecraft draws per tick. */
	public float fraction(int tick, double ms) {
		int n = playMs.length;
		if (n == 0 || tick < 0 || tick >= n) {
			return 0F;
		}
		double span = tick + 1 < n ? playMs[tick + 1] - playMs[tick] : 50;
		return span <= 0 ? 0F : (float) Math.max(0, Math.min(1, (ms - playMs[tick]) / span));
	}

	public int ticks() {
		return tickMs.length;
	}

	/** The recording's length, seconds. */
	public double seconds() {
		return playMs.length == 0 ? 0 : playMs[playMs.length - 1] / 1000.0;
	}

	/** A tick's playback time, ms after the start (smoothed, see {@link #playMs}). */
	public double tickMs(int tick) {
		return playMs[tick];
	}

	public Actor actor(String key) {
		for (Actor a : actors) {
			if (a.key.equals(key)) {
				return a;
			}
		}
		return null;
	}

	/** The recorded tick nearest to {@code tick} where the actor was present (an earlier one first), or -1 when never. */
	public int nearestPresent(Actor a, int tick) {
		int n = a.present.length;
		for (int d = 1; d < n; d++) {
			if (tick - d >= 0 && tick - d < n && a.present[tick - d]) {
				return tick - d;
			}
			if (tick + d >= 0 && tick + d < n && a.present[tick + d]) {
				return tick + d;
			}
		}
		return -1;
	}

	/** A playback moment (ms after the start, by tick) as the wall-clock time it was recorded at. */
	public long wallMs(double ms) {
		int n = tickMs.length;
		if (n == 0) {
			return startEpochMs;
		}
		int t0 = tickAt(ms);
		int t1 = Math.min(n - 1, t0 + 1);
		double span = playMs[t1] - playMs[t0];
		double f = span <= 0 ? 0 : Math.max(0, Math.min(1, (ms - playMs[t0]) / span));
		return startEpochMs + Math.round(tickMs[t0] + (tickMs[t1] - tickMs[t0]) * f);
	}

	/**
	 * The inverse of {@link #wallMs}: a wall-clock moment (a sound, an event) as playback time, ms after the start by tick, so
	 * it lands with the motion recorded around it even when the server's ticks were uneven (the export's sound mix).
	 */
	public double playMsAt(long wallEpochMs) {
		int n = tickMs.length;
		double rel = wallEpochMs - startEpochMs;
		if (n == 0) {
			return rel;
		}
		if (rel <= tickMs[0]) {
			return playMs[0] + (rel - tickMs[0]);
		}
		if (rel >= tickMs[n - 1]) {
			return playMs[n - 1] + (rel - tickMs[n - 1]);
		}
		int lo = 0;
		int hi = n - 1;
		while (hi - lo > 1) {
			int mid = (lo + hi) >>> 1;
			if (tickMs[mid] <= rel) {
				lo = mid;
			} else {
				hi = mid;
			}
		}
		double span = tickMs[hi] - tickMs[lo];
		double f = span <= 0 ? 0 : (rel - tickMs[lo]) / span;
		return playMs[lo] + (playMs[hi] - playMs[lo]) * f;
	}

	/**
	 * Another player's view at a playback moment, from the server's own targets (camera keys) instead of the pose as the
	 * recording client smoothed it (Minecraft eases a remote player toward each update over 3 ticks, which lags and rounds
	 * off every flick). A cubic Hermite curve runs through the keys in time (tangents from the neighbouring keys, so it
	 * reaches each value when it arrived and never trails it), angles the short way round; a jump of more than 8 blocks
	 * (a teleport) is a cut. Sets x/y/z, yaw, pitch and head yaw on {@code out}; false when the actor has under 2 keys.
	 */
	public boolean camera(Actor a, double ms, Pose out) {
		List<double[]> k = a.camKeys;
		int n = k.size();
		if (n < 2) {
			return false;
		}
		int i = n - 2;
		for (int j = 0; j < n - 1; j++) {
			if (keyMs(k.get(j + 1)) > ms) {
				i = j;
				break;
			}
		}
		double[] p1 = k.get(i);
		double[] p2 = k.get(i + 1);
		double t1 = keyMs(p1);
		double t2 = keyMs(p2);
		if (ms <= t1) {
			set(out, p1);
			return true;
		}
		if (ms >= t2) {
			set(out, p2);
			return true;
		}
		double dx = p2[1] - p1[1];
		double dy = p2[2] - p1[2];
		double dz = p2[3] - p1[3];
		if (dx * dx + dy * dy + dz * dz > 64) {
			set(out, p1); // a teleport: no curve across it
			return true;
		}
		double[] p0 = i > 0 ? k.get(i - 1) : p1;
		double[] p3 = i + 2 < n ? k.get(i + 2) : p2;
		double t0 = i > 0 ? keyMs(p0) : t1;
		double t3 = i + 2 < n ? keyMs(p3) : t2;
		double h = t2 - t1;
		double u = (ms - t1) / h;
		for (int c = 1; c <= 5; c++) {
			boolean angle = c >= 4;
			double v1 = p1[c];
			double v2 = v1 + (angle ? wrapDeg(p2[c] - v1) : p2[c] - v1);
			double v0 = v1 + (angle ? wrapDeg(p0[c] - v1) : p0[c] - v1);
			double v3 = v2 + (angle ? wrapDeg(p3[c] - p2[c]) : p3[c] - p2[c]);
			double m1 = t2 > t0 ? (v2 - v0) / (t2 - t0) * h : v2 - v1;
			double m2 = t3 > t1 ? (v3 - v1) / (t3 - t1) * h : v2 - v1;
			double u2 = u * u;
			double u3 = u2 * u;
			double v = (2 * u3 - 3 * u2 + 1) * v1 + (u3 - 2 * u2 + u) * m1 + (-2 * u3 + 3 * u2) * v2 + (u3 - u2) * m2;
			switch (c) {
				case 1 -> out.x = v;
				case 2 -> out.y = v;
				case 3 -> out.z = v;
				case 4 -> {
					out.yaw = (float) v;
					out.headYaw = (float) v;
				}
				default -> out.pitch = (float) Math.max(-90, Math.min(90, v));
			}
		}
		return true;
	}

	private double keyMs(double[] key) {
		int t = (int) key[0];
		return t < playMs.length ? playMs[t] : playMs[playMs.length - 1];
	}

	private static void set(Pose out, double[] key) {
		out.x = key[1];
		out.y = key[2];
		out.z = key[3];
		out.yaw = (float) key[4];
		out.headYaw = (float) key[4];
		out.pitch = (float) key[5];
	}

	private static double wrapDeg(double d) {
		d %= 360;
		if (d >= 180) {
			d -= 360;
		} else if (d < -180) {
			d += 360;
		}
		return d;
	}

	public Actor local() {
		for (Actor a : actors) {
			if (a.local) {
				return a;
			}
		}
		return null;
	}

	/** The last tick at or before a time (ms after the start), clamped to the recording. */
	public int tickAt(double ms) {
		int i = Arrays.binarySearch(playMs, ms);
		if (i < 0) {
			i = -i - 2;
		}
		return Math.max(0, Math.min(playMs.length - 1, i));
	}

	/**
	 * Where an actor was at a time (ms after the start): positions and angles interpolated between the two ticks around
	 * it (angles the short way round, the swing across its wrap as Minecraft's own getAttackAnim does); off ticks
	 * (gone, not yet there) give {@code present = false}. Allocation-free.
	 */
	public void sample(Actor a, double ms, Pose out) {
		int n = tickMs.length;
		if (n == 0) {
			out.present = false;
			return;
		}
		int t0 = tickAt(ms);
		int t1 = Math.min(n - 1, t0 + 1);
		out.tick = t0;
		if (!a.present[t0]) {
			out.present = false;
			return;
		}
		if (!a.present[t1]) {
			t1 = t0;
		}
		double span = playMs[t1] - playMs[t0];
		float f = span <= 0 ? 0F : (float) Math.max(0, Math.min(1, (ms - playMs[t0]) / span));
		out.present = true;
		out.x = a.x[t0] + (a.x[t1] - a.x[t0]) * f;
		out.y = a.y[t0] + (a.y[t1] - a.y[t0]) * f;
		out.z = a.z[t0] + (a.z[t1] - a.z[t0]) * f;
		out.yaw = lerpDegrees(a.yaw[t0], a.yaw[t1], f);
		out.pitch = a.pitch[t0] + (a.pitch[t1] - a.pitch[t0]) * f;
		out.headYaw = lerpDegrees(a.headYaw[t0], a.headYaw[t1], f);
		out.bodyYaw = lerpDegrees(a.bodyYaw[t0], a.bodyYaw[t1], f);
		out.eye = a.eye[t0] + (a.eye[t1] - a.eye[t0]) * f;
		float s0 = a.attack[t0];
		float s1 = a.attack[t1];
		if (s1 < s0) {
			s1 += 1F;
		}
		float s = s0 + (s1 - s0) * f;
		out.attack = s >= 1F ? s - 1F : s;
		out.hurt = a.hurt[t0];
		out.flags = a.flags[t0];
	}

	/** From {@code a} to {@code b} the short way round, degrees. */
	public static float lerpDegrees(float a, float b, float f) {
		float d = (b - a) % 360F;
		if (d >= 180F) {
			d -= 360F;
		} else if (d < -180F) {
			d += 360F;
		}
		return a + d * f;
	}

	// ---- file ----

	/** Writes the file (deflated) through a temporary file, so a reader never sees half of it. */
	public void write(Path file) throws IOException {
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (OutputStream raw = Files.newOutputStream(tmp)) {
			write(raw);
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
	}

	public void write(OutputStream raw) throws IOException {
		DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(raw, new Deflater(6)) {
			@Override
			public void close() throws IOException {
				super.close();
				def.end();
			}
		}));
		out.writeInt(MAGIC);
		out.writeByte(VERSION);
		out.writeUTF(dimension);
		out.writeLong(startEpochMs);
		int n = tickMs.length;
		out.writeInt(n);
		int prev = 0;
		for (int ms : tickMs) {
			out.writeShort(Math.min(65535, ms - prev));
			prev = ms;
		}
		out.writeShort(actors.size());
		for (Actor a : actors) {
			out.writeUTF(a.key);
			out.writeUTF(a.name);
			out.writeUTF(a.type);
			out.writeLong(a.uuidMost);
			out.writeLong(a.uuidLeast);
			out.writeBoolean(a.local);
			for (int t = 0; t < n; t++) {
				out.writeBoolean(a.present[t]);
				if (!a.present[t]) {
					continue;
				}
				out.writeDouble(a.x[t]);
				out.writeDouble(a.y[t]);
				out.writeDouble(a.z[t]);
				out.writeFloat(a.yaw[t]);
				out.writeFloat(a.pitch[t]);
				out.writeFloat(a.headYaw[t]);
				out.writeFloat(a.bodyYaw[t]);
				out.writeFloat(a.eye[t]);
				out.writeFloat(a.attack[t]);
				out.writeByte(a.hurt[t]);
				out.writeByte(a.flags[t]);
			}
			out.writeInt(a.equipTicks.size());
			for (int i = 0; i < a.equipTicks.size(); i++) {
				out.writeInt(a.equipTicks.get(i)[0]);
				out.writeByte(a.equipTicks.get(i)[1]);
				writeLong(out, a.equipItems.get(i));
			}
			out.writeInt(a.metaTicks.size());
			for (int i = 0; i < a.metaTicks.size(); i++) {
				out.writeInt(a.metaTicks.get(i));
				writeLong(out, a.metaValues.get(i));
			}
		}
		out.writeInt(CAMERA_MAGIC);
		for (Actor a : actors) {
			out.writeInt(a.camKeys.size());
			for (double[] k : a.camKeys) {
				out.writeInt((int) k[0]);
				out.writeDouble(k[1]);
				out.writeDouble(k[2]);
				out.writeDouble(k[3]);
				out.writeFloat((float) k[4]);
				out.writeFloat((float) k[5]);
			}
			out.writeInt(a.leadMs);
		}
		out.close();
	}

	/** A string of any length (writeUTF stops at 64 KB; encoded items and metadata can be longer). */
	private static void writeLong(DataOutputStream out, String s) throws IOException {
		byte[] b = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		out.writeInt(b.length);
		out.write(b);
	}

	private static String readLong(DataInputStream in) throws IOException {
		int n = in.readInt();
		if (n < 0 || n > (16 << 20)) {
			throw new IOException("bad string length " + n);
		}
		byte[] b = new byte[n];
		in.readFully(b);
		return new String(b, java.nio.charset.StandardCharsets.UTF_8);
	}

	public static PovTimeline read(Path file) throws IOException {
		try (InputStream raw = Files.newInputStream(file)) {
			return read(raw);
		}
	}

	public static PovTimeline read(InputStream raw) throws IOException {
		InflaterInputStream inflater = new InflaterInputStream(raw);
		try {
			DataInputStream in = new DataInputStream(new BufferedInputStream(inflater));
			if (in.readInt() != MAGIC) {
				throw new IOException("not a Flint POV timeline");
			}
			int version = in.readUnsignedByte();
			if (version != VERSION) {
				throw new IOException("POV timeline version " + version + " (this Flint reads " + VERSION + ")");
			}
			String dimension = in.readUTF();
			long start = in.readLong();
			int n = in.readInt();
			if (n < 0 || n > 20 * 60 * 30) {
				throw new IOException("bad tick count " + n);
			}
			int[] tickMs = new int[n];
			int at = 0;
			for (int t = 0; t < n; t++) {
				at += in.readUnsignedShort();
				tickMs[t] = at;
			}
			PovTimeline tl = new PovTimeline(dimension, start, tickMs);
			int actors = in.readUnsignedShort();
			for (int i = 0; i < actors; i++) {
				Actor a = new Actor(in.readUTF(), in.readUTF(), in.readUTF(), in.readLong(), in.readLong(), in.readBoolean(), n);
				for (int t = 0; t < n; t++) {
					if (in.readBoolean()) {
						a.set(t, in.readDouble(), in.readDouble(), in.readDouble(), in.readFloat(), in.readFloat(), in.readFloat(),
							in.readFloat(), in.readFloat(), in.readFloat(), in.readByte(), in.readByte());
					}
				}
				int changes = in.readInt();
				for (int c = 0; c < changes; c++) {
					a.equip(in.readInt(), in.readUnsignedByte(), readLong(in));
				}
				int metas = in.readInt();
				for (int c = 0; c < metas; c++) {
					a.meta(in.readInt(), readLong(in));
				}
				tl.actors.add(a);
			}
			try {
				if (in.readInt() == CAMERA_MAGIC) {
					for (Actor a : tl.actors) {
						int keys = in.readInt();
						for (int k = 0; k < keys; k++) {
							a.cameraKey(in.readInt(), in.readDouble(), in.readDouble(), in.readDouble(), in.readFloat(), in.readFloat());
						}
						a.leadMs = in.readInt();
					}
				}
			} catch (java.io.EOFException olderClip) {
				// recorded before camera keys: the camera follows the recorded pose
			}
			return tl;
		} finally {
			inflater.close();
		}
	}
}
