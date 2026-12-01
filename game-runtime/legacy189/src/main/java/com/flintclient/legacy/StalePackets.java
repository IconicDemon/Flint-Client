package com.flintclient.legacy;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The client-thread tasks that apply a received packet (PacketUtils.ensureOnSameThread). When the world goes away, the ones still
 * queued would run against no world and fail; only those are dropped, not Flint's own queued work.
 */
public final class StalePackets {
	private static final Set<Object> TASKS = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

	private StalePackets() {
	}

	public static void track(Object task) {
		if (task != null) {
			TASKS.add(task);
		}
	}

	public static boolean isPacket(Object task) {
		return TASKS.contains(task);
	}
}
