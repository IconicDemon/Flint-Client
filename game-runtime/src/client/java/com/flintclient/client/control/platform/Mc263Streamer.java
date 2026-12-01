package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.feature.StreamerMode;
import net.minecraft.client.Minecraft;

/**
 * Streamer Mode's Minecraft side on the newer lines: whether F3 shows reduced info for it ({@code StreamerReducedInfoMixin}), read
 * once a tick so the per-frame check is one field. On 1.21.9 and later F3 keeps its list of lines and works it out again only
 * when asked, so a switch is applied at once by asking. Fault-isolated.
 */
public final class Mc263Streamer {
	private static final HookGuard GUARD = new HookGuard("Streamer Mode",
		(path, error) -> FlintClient.LOGGER.warn("Flint: the {} hook failed; it's off for this session", path, error));
	private static volatile boolean coordinatesHidden;

	private Mc263Streamer() {
	}

	/** Whether F3 hides your position now. */
	public static boolean hideCoordinates() {
		return coordinatesHidden;
	}

	/** Every client tick. */
	static void tick() {
		if (!GUARD.on()) {
			coordinatesHidden = false;
			return;
		}
		try {
			boolean hidden = StreamerMode.hideCoordinates();
			if (hidden != coordinatesHidden) {
				coordinatesHidden = hidden;
				Minecraft mc = Minecraft.getInstance();
				if (mc.debugEntries != null) {
					mc.debugEntries.rebuildCurrentList();
				}
			}
		} catch (RuntimeException | LinkageError e) {
			coordinatesHidden = false;
			GUARD.fail(e);
		}
	}
}
