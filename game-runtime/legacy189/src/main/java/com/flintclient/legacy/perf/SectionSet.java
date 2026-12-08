package com.flintclient.legacy.perf;

/**
 * A set of chunk sections (chunk x, section y 0-15, chunk z) for one frame: open addressing over a reused {@code long[]}, so
 * filling and asking it allocates nothing once it has grown to the world's entity count. Render thread only.
 *
 * <p>It is asked once per visible section per frame (thousands at view distance 12), and nearly every answer is no: the
 * sections holding entities sit near the player. So it also keeps the box around what it holds, and a section outside that
 * box is a no from a few comparisons instead of a probe (the probe was 6 % of the render thread at view distance 12, JFR
 * perf189 12-05).
 */
public final class SectionSet {
	private static final long EMPTY = Long.MIN_VALUE;
	private long[] slots = new long[64];
	private int size;
	private int minX, maxX, minY, maxY, minZ, maxZ;

	/** Empties the set (keeps its room). */
	public void clear() {
		java.util.Arrays.fill(slots, EMPTY);
		size = 0;
		noBox();
	}

	public int size() {
		return size;
	}

	public void add(int chunkX, int sectionY, int chunkZ) {
		if ((size + 1) * 2 > slots.length) {
			grow();
		}
		insert(key(chunkX, sectionY, chunkZ));
		minX = Math.min(minX, chunkX);
		maxX = Math.max(maxX, chunkX);
		minY = Math.min(minY, sectionY);
		maxY = Math.max(maxY, sectionY);
		minZ = Math.min(minZ, chunkZ);
		maxZ = Math.max(maxZ, chunkZ);
	}

	public boolean contains(int chunkX, int sectionY, int chunkZ) {
		if (chunkX < minX || chunkX > maxX || chunkZ < minZ || chunkZ > maxZ || sectionY < minY || sectionY > maxY) {
			return false;
		}
		long k = key(chunkX, sectionY, chunkZ);
		int mask = slots.length - 1;
		for (int i = mix(k) & mask;; i = i + 1 & mask) {
			long s = slots[i];
			if (s == k) {
				return true;
			}
			if (s == EMPTY) {
				return false;
			}
		}
	}

	/** Chunk coordinates fit in 22 bits each (±30 million blocks / 16), the section in 4. */
	static long key(int chunkX, int sectionY, int chunkZ) {
		return ((long) chunkX & 0x3FFFFFL) << 26 | ((long) chunkZ & 0x3FFFFFL) << 4 | sectionY & 0xFL;
	}

	private static int mix(long k) {
		long h = k * 0x9E3779B97F4A7C15L;
		return (int) (h ^ h >>> 32);
	}

	/** An empty box: every section is outside it. */
	private void noBox() {
		minX = minY = minZ = Integer.MAX_VALUE;
		maxX = maxY = maxZ = Integer.MIN_VALUE;
	}

	private void insert(long k) {
		int mask = slots.length - 1;
		for (int i = mix(k) & mask;; i = i + 1 & mask) {
			long s = slots[i];
			if (s == k) {
				return;
			}
			if (s == EMPTY) {
				slots[i] = k;
				size++;
				return;
			}
		}
	}

	private void grow() {
		long[] old = slots;
		slots = new long[old.length * 2];
		java.util.Arrays.fill(slots, EMPTY);
		size = 0;
		for (long k : old) {
			if (k != EMPTY) {
				insert(k);
			}
		}
	}

	public SectionSet() {
		java.util.Arrays.fill(slots, EMPTY);
		noBox();
	}
}
