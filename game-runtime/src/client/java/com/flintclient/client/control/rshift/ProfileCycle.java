package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.store.LayoutInfo;
import com.flintclient.client.control.store.LayoutResult;
import com.flintclient.client.control.store.LayoutStore;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * General › Profiles › Next profile key (1.0.9): a press switches to the next profile by name (after the last, the first), as
 * Settings › Profiles does, skipping any that can't be read. Every line calls {@link #next} on a fresh press of the key while
 * playing and shows what it says above the hotbar. Platform-free; on a key press only, never per frame.
 */
public final class ProfileCycle {
	private ProfileCycle() {
	}

	/** Switches to the next profile; what to say ("Profile: PvP"), or null when there is no other profile to switch to. */
	public static @Nullable String next() {
		LayoutStore store = ControlState.layouts();
		List<LayoutInfo> all = store.list();
		int at = -1;
		for (int i = 0; i < all.size(); i++) {
			if (all.get(i).active()) {
				at = i;
			}
		}
		for (int step = 1; step < all.size(); step++) {
			LayoutInfo next = all.get(Math.floorMod(at + step, all.size()));
			if (next.damaged() || next.active()) {
				continue;
			}
			LayoutResult result = store.switchTo(next.id());
			if (result.succeeded()) {
				return "Profile: " + next.name();
			}
		}
		return null;
	}
}
