package com.flintclient.client.clips.pov;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The recorder's memory: the last couple of minutes of ticks, each with up to {@link #MAX_ACTORS} actors, in flat
 * preallocated arrays (a tick costs no allocation once an actor has been seen). A saved clip cuts its time range out of
 * it as a {@link PovTimeline}. Platform-free; the game side ({@code PovRecorder}) fills one tick at a time.
 */
public final class PovRing {
	public static final int MAX_ACTORS = 24;
	private static final int S = PovTimeline.SLOTS;

	/** Who has been seen (index = actor id in the ring). */
	static final class Who {
		final String key;
		final String name;
		final String type;
		final long most;
		final long least;
		final boolean local;

		Who(String key, String name, String type, long most, long least, boolean local) {
			this.key = key;
			this.name = name;
			this.type = type;
			this.most = most;
			this.least = least;
			this.local = local;
		}
	}

	private final int capacity;
	private final long[] epoch;
	private final int[] count;
	private final int[] who;
	private final double[] pos;
	private final float[] ang;
	private final byte[] hurt;
	private final byte[] flags;
	private final String[] items;
	private final String[] metas;
	/** Per row: the server's latest target for the actor (x, y, z, yaw, pitch) and whether a new one arrived this tick. */
	private final double[] cam;
	private final boolean[] camNew;
	private final boolean[] camHas;
	private final List<Who> seen = new ArrayList<>();
	private final Map<String, Integer> byKey = new HashMap<>();
	/** The next tick's index, and how many ticks are held. */
	private int head;
	private int held;
	private int open = -1;

	public PovRing(int capacityTicks) {
		capacity = capacityTicks;
		epoch = new long[capacity];
		count = new int[capacity];
		who = new int[capacity * MAX_ACTORS];
		pos = new double[capacity * MAX_ACTORS * 3];
		ang = new float[capacity * MAX_ACTORS * 6];
		hurt = new byte[capacity * MAX_ACTORS];
		flags = new byte[capacity * MAX_ACTORS];
		items = new String[capacity * MAX_ACTORS * S];
		metas = new String[capacity * MAX_ACTORS];
		cam = new double[capacity * MAX_ACTORS * 5];
		camNew = new boolean[capacity * MAX_ACTORS];
		camHas = new boolean[capacity * MAX_ACTORS];
	}

	/** Forgets everything (a new world or server). */
	public void clear() {
		head = 0;
		held = 0;
		open = -1;
		seen.clear();
		byKey.clear();
	}

	public int held() {
		return held;
	}

	/** Starts a tick at a wall-clock time (System.currentTimeMillis). */
	public void beginTick(long epochMs) {
		open = head;
		epoch[open] = epochMs;
		count[open] = 0;
		head = (head + 1) % capacity;
		held = Math.min(capacity, held + 1);
	}

	/** The ring's id for an actor; the strings are kept only the first time a key is seen. */
	public int id(String key, String name, String type, long most, long least, boolean local) {
		Integer id = byKey.get(key);
		if (id != null) {
			return id;
		}
		seen.add(new Who(key, name, type, most, least, local));
		byKey.put(key, seen.size() - 1);
		return seen.size() - 1;
	}

	/** Whether the open tick can take another actor. */
	public boolean full() {
		return open < 0 || count[open] >= MAX_ACTORS;
	}

	/**
	 * One actor in the open tick. {@code slots} are the six item ids (main hand, off hand, feet, legs, chest, head; the
	 * same String instances while unchanged, so the caller should cache them), copied.
	 */
	public void add(int id, double x, double y, double z, float yaw, float pitch, float headYaw, float bodyYaw, float eye,
		float attack, int hurtTime, int flagBits, String[] slots, String meta) {
		if (full()) {
			return;
		}
		int r = open * MAX_ACTORS + count[open]++;
		who[r] = id;
		pos[r * 3] = x;
		pos[r * 3 + 1] = y;
		pos[r * 3 + 2] = z;
		ang[r * 6] = yaw;
		ang[r * 6 + 1] = pitch;
		ang[r * 6 + 2] = headYaw;
		ang[r * 6 + 3] = bodyYaw;
		ang[r * 6 + 4] = eye;
		ang[r * 6 + 5] = attack;
		hurt[r] = (byte) Math.max(0, Math.min(127, hurtTime));
		flags[r] = (byte) flagBits;
		// Callers may pass only the equipment (6 slots); the hotbar and HUD slots are then empty.
		int n = Math.min(S, slots.length);
		System.arraycopy(slots, 0, items, r * S, n);
		java.util.Arrays.fill(items, r * S + n, r * S + S, null);
		metas[r] = meta;
		camHas[r] = false;
		camNew[r] = false;
	}

	/**
	 * The actor just added: the server's latest target for it (another player's position and view as the server sent them,
	 * before the client's smoothing), and whether it arrived this tick.
	 */
	public void camera(int id, double x, double y, double z, float yaw, float pitch, boolean fresh) {
		if (open < 0 || count[open] == 0) {
			return;
		}
		int r = open * MAX_ACTORS + count[open] - 1;
		if (who[r] != id) {
			return; // the actor wasn't added (a full tick)
		}
		cam[r * 5] = x;
		cam[r * 5 + 1] = y;
		cam[r * 5 + 2] = z;
		cam[r * 5 + 3] = yaw;
		cam[r * 5 + 4] = pitch;
		camHas[r] = true;
		camNew[r] = fresh;
	}

	/** An actor's latest metadata keyframe held before the frame {@code frame} (null if none). */
	private String lastMeta(int id, int frame) {
		int age = Math.floorMod(frame - (head - held), capacity);
		for (int i = age - 1; i >= 0; i--) {
			int f = Math.floorMod(head - held + i, capacity);
			for (int k = 0; k < count[f]; k++) {
				int r = f * MAX_ACTORS + k;
				if (who[r] == id && metas[r] != null) {
					return metas[r];
				}
			}
		}
		return null;
	}

	/** The held ticks between two wall-clock times as a timeline (null when none fall in it). */
	public PovTimeline cut(long fromEpochMs, long toEpochMs, String dimension) {
		List<Integer> frames = new ArrayList<>();
		for (int i = 0; i < held; i++) {
			int f = Math.floorMod(head - held + i, capacity);
			if (epoch[f] >= fromEpochMs && epoch[f] <= toEpochMs) {
				frames.add(f);
			}
		}
		if (frames.isEmpty()) {
			return null;
		}
		int n = frames.size();
		// Times count from the clip's start, so a clip's second s is the timeline's s * 1000 ms.
		long start = fromEpochMs;
		int[] tickMs = new int[n];
		for (int t = 0; t < n; t++) {
			tickMs[t] = (int) Math.max(t == 0 ? 0 : tickMs[t - 1], epoch[frames.get(t)] - start);
		}
		PovTimeline tl = new PovTimeline(dimension, start, tickMs);
		Map<Integer, PovTimeline.Actor> made = new HashMap<>();
		Map<Integer, String[]> last = new HashMap<>();
		for (int t = 0; t < n; t++) {
			int f = frames.get(t);
			for (int k = 0; k < count[f]; k++) {
				int r = f * MAX_ACTORS + k;
				int id = who[r];
				PovTimeline.Actor a = made.get(id);
				if (a == null) {
					Who w = seen.get(id);
					a = new PovTimeline.Actor(w.key, w.name, w.type, w.most, w.least, w.local, n);
					made.put(id, a);
					last.put(id, new String[S]);
					tl.actors.add(a);
				}
				a.set(t, pos[r * 3], pos[r * 3 + 1], pos[r * 3 + 2], ang[r * 6], ang[r * 6 + 1], ang[r * 6 + 2], ang[r * 6 + 3],
					ang[r * 6 + 4], ang[r * 6 + 5], hurt[r], flags[r]);
				// Metadata: this tick's keyframe, or at an actor's first tick the latest one before it (so it starts complete).
				String m = metas[r];
				if (m == null && a.metaTicks.isEmpty()) {
					m = lastMeta(id, f);
				}
				if (m != null) {
					a.meta(t, m);
				}
				if (camHas[r] && (camNew[r] || a.cameraKeys() == 0)) {
					a.cameraKey(t, cam[r * 5], cam[r * 5 + 1], cam[r * 5 + 2], (float) cam[r * 5 + 3], (float) cam[r * 5 + 4]);
				}
				String[] before = last.get(id);
				for (int s = 0; s < S; s++) {
					String item = items[r * S + s] == null ? "" : items[r * S + s];
					if (!item.equals(before[s])) {
						a.equip(t, s, item);
						before[s] = item;
					}
				}
			}
		}
		// The local player first, then by name: the order the viewer lists them.
		tl.actors.sort((p, q) -> p.local != q.local ? (p.local ? -1 : 1) : p.name.compareToIgnoreCase(q.name));
		return tl;
	}
}
