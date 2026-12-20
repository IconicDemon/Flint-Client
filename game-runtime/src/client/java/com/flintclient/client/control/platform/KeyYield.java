package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * A Flint key that still has its default (the player never chose it) gives that key up when another mod's key is on it, so the
 * other mod's key works exactly as without Flint. Example: Flint's Emote wheel and Xaero's Minimap's New Waypoint both default
 * to B; on 1.19.x Minecraft keeps one key mapping per key, so the one registered last (Flint's) took every B press, and on newer
 * lines one B opened both screens at once. After the yield Flint's key is unbound (shown so in Controls, where the player can
 * give it any key, B too: a key the player chose is never taken away). Render thread.
 */
public final class KeyYield {
	private KeyYield() {
	}

	/**
	 * Unbinds {@code flint} when it is at its default key and another mod's mapping is bound to that same key. Returns the
	 * other mapping's name when it yielded, else null.
	 */
	public static String yieldDefault(Minecraft mc, KeyMapping flint) {
		try {
			if (flint == null || !flint.isDefault() || flint.isUnbound()) {
				return null;
			}
			String key = flint.saveString();
			for (KeyMapping other : mc.options.keyMappings) {
				if (other == flint || other.isUnbound() || other.getName().startsWith("key.flintclient.") || isDebugCombo(other)
						|| !key.equals(other.saveString())) {
					continue;
				}
				flint.setKey(InputConstants.UNKNOWN);
				KeyMapping.resetMapping();
				FlintClient.LOGGER.info("Flint: {} leaves {} to {} (another mod's key); bind it in Controls", flint.getName(), key, other.getName());
				return other.getName();
			}
		} catch (RuntimeException | LinkageError e) {
			FlintClient.LOGGER.warn("Flint: couldn't check {} against other mods' keys", flint == null ? "a key" : flint.getName(), e);
		}
		return null;
	}

	/**
	 * Minecraft's own debug keys (26.x lists F3+B, F3+H and the rest as key mappings named key.debug.*, bound to the bare
	 * letter): they only act while F3 is held, so they never compete with a Flint key on that letter alone. Without this the
	 * Emote wheel gave B up to F3+B in every 26.x game, with no other mod in it (QA 26.4, 8:37 AM).
	 */
	static boolean isDebugCombo(KeyMapping other) {
		return other.getName().startsWith("key.debug.");
	}
}
