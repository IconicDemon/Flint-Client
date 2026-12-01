package com.flintclient.client.clips.pov;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The recorder's log of the client world's block changes and chunk loads, newest kept (preallocated rings; recording a change
 * allocates nothing). A saved clip asks it for the changes since its start in the chunks it saves, and which chunks loaded too
 * late to be rolled back. Render thread only. Platform-free.
 */
public final class PovBlockLog {
	private final int capacity;
	private final long[] pos;
	private final long[] chunk;
	private final int[] before;
	private final int[] after;
	private final long[] epoch;
	private int head;
	private int held;
	/** The newest time a change was pushed out of the ring (0 = never): clips starting before it can't be rolled back. */
	private long lostUntil;

	private final int loadCapacity;
	private final long[] loadChunk;
	private final long[] loadEpoch;
	private int loadHead;
	private int loadHeld;
	private long loadLostUntil;

	public PovBlockLog(int capacity, int loadCapacity) {
		this.capacity = capacity;
		pos = new long[capacity];
		chunk = new long[capacity];
		before = new int[capacity];
		after = new int[capacity];
		epoch = new long[capacity];
		this.loadCapacity = loadCapacity;
		loadChunk = new long[loadCapacity];
		loadEpoch = new long[loadCapacity];
	}

	public void clear() {
		head = held = 0;
		loadHead = loadHeld = 0;
		lostUntil = loadLostUntil = 0;
	}

	public void change(long pos, long chunkKey, int before, int after, long epochMs) {
		if (before == after) {
			return;
		}
		if (held == capacity) {
			lostUntil = Math.max(lostUntil, epoch[head]);
		}
		this.pos[head] = pos;
		chunk[head] = chunkKey;
		this.before[head] = before;
		this.after[head] = after;
		epoch[head] = epochMs;
		head = (head + 1) % capacity;
		held = Math.min(capacity, held + 1);
	}

	public void chunkLoaded(long chunkKey, long epochMs) {
		if (loadHeld == loadCapacity) {
			loadLostUntil = Math.max(loadLostUntil, loadEpoch[loadHead]);
		}
		loadChunk[loadHead] = chunkKey;
		loadEpoch[loadHead] = epochMs;
		loadHead = (loadHead + 1) % loadCapacity;
		loadHeld = Math.min(loadCapacity, loadHeld + 1);
	}

	/** Whether every change and load since {@code fromEpochMs} is still held (else a clip from then can't be exact). */
	public boolean complete(long fromEpochMs) {
		return lostUntil < fromEpochMs && loadLostUntil < fromEpochMs;
	}

	/** Whether a chunk (re)loaded after a time: its state before then is unknown. */
	public boolean loadedAfter(long chunkKey, long fromEpochMs) {
		for (int i = 0; i < loadHeld; i++) {
			int k = Math.floorMod(loadHead - 1 - i, loadCapacity);
			if (loadEpoch[k] <= fromEpochMs) {
				return false;
			}
			if (loadChunk[k] == chunkKey) {
				return true;
			}
		}
		return false;
	}

	/** The changes after a time in the given chunks, oldest first. */
	public List<PovWorld.Change> since(long fromEpochMs, Set<Long> chunks) {
		List<PovWorld.Change> out = new ArrayList<>();
		for (int i = 0; i < held; i++) {
			int k = Math.floorMod(head - held + i, capacity);
			if (epoch[k] > fromEpochMs && chunks.contains(chunk[k])) {
				out.add(new PovWorld.Change(pos[k], chunk[k], before[k], after[k], epoch[k]));
			}
		}
		return out;
	}
}
