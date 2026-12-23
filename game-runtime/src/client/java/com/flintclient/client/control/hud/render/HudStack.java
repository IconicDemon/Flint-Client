package com.flintclient.client.control.hud.render;

/**
 * Where the HUD mods still at their default spots go, so none meets another (fit review 12-22): one column per side of the
 * screen, one edge, the same small gap between their real bounds (their background and anything they draw past their box, as
 * the minimap's compass letters), and the same order at every window size and GUI scale.
 *
 * <ul>
 * <li>Mods anchored at the top, and those centred on a side (Keystrokes), go down from their spots: in the order of their
 * default spots (the top ones first, then the centred ones), each moved under any it meets.</li>
 * <li>Mods anchored at the bottom go up from theirs, nearest the bottom first, each moved over any it meets.</li>
 * <li>A column that runs past the bottom of a short screen is pulled up from its foot, keeping its order and its gaps.</li>
 * <li>A mod at a side's default inset (within a unit of it) takes the side's one edge, {@code inset} from it.</li>
 * </ul>
 *
 * A mod the player has placed never comes here: it stays exactly where it was put. GUI units throughout. Pure; allocation-free
 * once made.
 */
final class HudStack {
	/** The side of the screen an anchor holds to, across and down. */
	static final int START = 0;
	static final int MIDDLE = 1;
	static final int END = 2;

	private final int capacity;
	private final int[] module;
	private final float[] left;
	private final float[] top;
	private final float[] w;
	private final float[] h;
	private final float[] out;
	private final int[] across;
	private final int[] down;
	private final float[] offsetX;
	private final float[] key;
	private final int[] order;
	private int count;

	HudStack(int capacity) {
		this.capacity = capacity;
		module = new int[capacity];
		left = new float[capacity];
		top = new float[capacity];
		w = new float[capacity];
		h = new float[capacity];
		out = new float[capacity];
		across = new int[capacity];
		down = new int[capacity];
		offsetX = new float[capacity];
		key = new float[capacity];
		order = new int[capacity];
	}

	void clear() {
		count = 0;
	}

	int count() {
		return count;
	}

	/**
	 * Adds module {@code index} at its default spot: its box ({@code x, y, width, height}), what it draws past the box on every
	 * side ({@code outset}), its anchor's sides across and down ({@link #START}, {@link #MIDDLE}, {@link #END}), the anchor's
	 * offsets from them ({@code offsetX}, {@code offsetY}). Returns its slot, or -1 when full.
	 */
	int add(int index, float x, float y, float width, float height, float outset, int sideAcross, int sideDown, float offX, float offY) {
		if (count >= capacity) {
			return -1;
		}
		int k = count++;
		module[k] = index;
		left[k] = x;
		top[k] = y;
		w[k] = width;
		h[k] = height;
		out[k] = Math.max(0, outset);
		across[k] = sideAcross;
		down[k] = sideDown;
		offsetX[k] = offX;
		// Top ones by their distance from the top, then the ones centred on a side; bottom ones by their distance from the bottom.
		key[k] = sideDown == MIDDLE ? 100_000 + offY : offY;
		return k;
	}

	/** Module index of slot {@code k}. */
	int module(int k) {
		return module[k];
	}

	float left(int k) {
		return left[k];
	}

	float top(int k) {
		return top[k];
	}

	/** Lays the column out on a {@code screenW × screenH} screen, {@code gap} between real bounds, edges {@code inset} in. */
	void solve(float screenW, float screenH, float gap, float inset) {
		// One edge per side.
		for (int k = 0; k < count; k++) {
			if (across[k] == START && Math.abs(offsetX[k] - inset) <= 1) {
				left[k] = inset + out[k];
			} else if (across[k] == END && Math.abs(offsetX[k] - inset) <= 1) {
				left[k] = screenW - inset - out[k] - w[k];
			}
		}
		// The order: bottom ones first (they hold to the hotbar's side), nearest the bottom first; then the rest down the screen.
		int n = 0;
		for (int pass = 0; pass < 2; pass++) {
			int from = n;
			for (int k = 0; k < count; k++) {
				if ((down[k] == END) == (pass == 0)) {
					order[n++] = k;
				}
			}
			// Insertion sort by key, then module index (a few mods: no allocation, stable).
			for (int i = from + 1; i < n; i++) {
				int v = order[i];
				int j = i - 1;
				while (j >= from && (key[order[j]] > key[v] || key[order[j]] == key[v] && module[order[j]] > module[v])) {
					order[j + 1] = order[j];
					j--;
				}
				order[j + 1] = v;
			}
		}
		int ups = 0;
		while (ups < n && down[order[ups]] == END) {
			ups++;
		}
		// Bottom ones up from their spots, each over any placed before it that it meets.
		for (int i = 0; i < ups; i++) {
			int k = order[i];
			for (int round = 0; round <= i; round++) {
				int hit = meets(k, i, gap);
				if (hit < 0) {
					break;
				}
				top[k] = top[hit] - out[hit] - gap - out[k] - h[k];
			}
		}
		// The others down from theirs, each under every one before it in its column: the order never changes with the size.
		for (int i = ups; i < n; i++) {
			int k = order[i];
			for (int j = ups; j < i; j++) {
				int o = order[j];
				if (across(k, o, gap)) {
					top[k] = Math.max(top[k], top[o] + h[o] + out[o] + gap + out[k]);
				}
			}
		}
		// A column past the foot of the screen, or into a bottom one: pulled up from its foot, order and gaps kept.
		for (int i = n - 1; i >= ups; i--) {
			int k = order[i];
			float limit = screenH - out[k] - h[k];
			for (int j = 0; j < n; j++) {
				int o = order[j];
				if ((j < ups || j > i) && across(k, o, gap)) {
					limit = Math.min(limit, top[o] - out[o] - gap - out[k] - h[k]);
				}
			}
			if (top[k] > limit) {
				top[k] = Math.max(out[k], limit);
			}
		}
		for (int i = 0; i < n; i++) {
			int k = order[i];
			top[k] = Math.max(0, Math.min(top[k], screenH - h[k]));
		}
	}

	/** The first slot placed before position {@code i} of the order that {@code k} meets ({@code gap} apart), or -1. */
	private int meets(int k, int i, float gap) {
		for (int j = 0; j < i; j++) {
			int o = order[j];
			if (across(k, o, gap) && top[k] - out[k] < top[o] + h[o] + out[o] + gap && top[o] - out[o] < top[k] + h[k] + out[k] + gap) {
				return o;
			}
		}
		return -1;
	}

	/** Whether {@code a} and {@code b} share any of the screen's width ({@code gap} apart). */
	private boolean across(int a, int b, float gap) {
		return left[a] - out[a] < left[b] + w[b] + out[b] + gap && left[b] - out[b] < left[a] + w[a] + out[a] + gap;
	}
}
