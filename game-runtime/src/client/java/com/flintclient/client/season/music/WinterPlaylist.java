package com.flintclient.client.season.music;

/**
 * Which winter track plays next: the player's favourite again and again, or all of them in a shuffled round, every track once
 * per round and never the same one twice in a row across rounds. Allocation-free after it is made. Platform-free.
 */
public final class WinterPlaylist {
	private final int count;
	private final int[] order;
	private int position;
	private int last;
	private long seed;

	/** {@code count} tracks, numbered 1 to {@code count}; {@code seed} picks the shuffle (non-zero). */
	public WinterPlaylist(int count, long seed) {
		if (count < 1) {
			throw new IllegalArgumentException("no tracks");
		}
		this.count = count;
		this.order = new int[count];
		this.position = count;
		this.seed = seed == 0 ? 0x9E3779B97F4A7C15L : seed;
	}

	public int count() {
		return count;
	}

	/** The track after the one playing: {@code favourite} (1 to count) when one is chosen, else the next of the shuffled round. */
	public int next(int favourite) {
		if (favourite >= 1 && favourite <= count) {
			last = favourite;
			return favourite;
		}
		if (position >= count) {
			shuffle();
		}
		last = order[position++];
		return last;
	}

	/** The track {@link #next} gave last, 0 before the first. */
	public int last() {
		return last;
	}

	private void shuffle() {
		for (int i = 0; i < count; i++) {
			order[i] = i + 1;
		}
		for (int i = count - 1; i > 0; i--) {
			int j = (int) Long.remainderUnsigned(random(), i + 1);
			int swap = order[i];
			order[i] = order[j];
			order[j] = swap;
		}
		// A new round never opens with the track the last one closed on (no repeat at the seam).
		if (count > 1 && order[0] == last) {
			int swap = order[0];
			order[0] = order[count - 1];
			order[count - 1] = swap;
		}
		position = 0;
	}

	private long random() {
		long x = seed;
		x ^= x << 13;
		x ^= x >>> 7;
		x ^= x << 17;
		seed = x;
		return x;
	}
}
