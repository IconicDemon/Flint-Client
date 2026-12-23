package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * A Flint key that still has its default (the player never chose it) gives that key up when another mod's key is on it, so the
 * other mod's key works exactly as without Flint. Example: Flint's Emote wheel and a minimap mod's waypoint key both default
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
		return yieldDefault(mc, flint, false);
	}

	/**
	 * As {@link #yieldDefault(Minecraft, KeyMapping)}; {@code modsOnly}: only another mod's mapping counts, never one of the
	 * game's own (Sneak the player put on Right Shift, say: Controls shows that clash, and no other mod is involved).
	 */
	public static String yieldDefault(Minecraft mc, KeyMapping flint, boolean modsOnly) {
		try {
			if (flint == null || !flint.isDefault() || flint.isUnbound()) {
				return null;
			}
			String key = flint.saveString();
			java.util.Set<Object> game = modsOnly ? gameKeys(mc.options) : java.util.Set.of();
			for (KeyMapping other : mc.options.keyMappings) {
				if (other == flint || other.isUnbound() || other.getName().startsWith("key.flintclient.") || isDebugCombo(other)
						|| !key.equals(other.saveString()) || game.contains(other)) {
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

	/**
	 * The game's own key mappings: those its options object holds in its own fields (Attack, Sneak, the hotbar slots...). Other
	 * mods' mappings are only in the options' list. Read by type, so it works whatever a line names the fields.
	 */
	public static java.util.Set<Object> gameKeys(Object options) {
		java.util.Set<Object> found = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for (Class<?> k = options.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
			for (java.lang.reflect.Field f : k.getDeclaredFields()) {
				if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
					continue;
				}
				boolean one = KeyMapping.class.isAssignableFrom(f.getType());
				boolean many = f.getType().isArray() && KeyMapping.class.isAssignableFrom(f.getType().getComponentType());
				if (!one && !many) {
					continue;
				}
				try {
					f.setAccessible(true);
					Object v = f.get(options);
					if (one && v != null) {
						found.add(v);
					} else if (many && v != null && !"keyMappings".equals(f.getName()) && java.lang.reflect.Array.getLength(v) <= 9) {
						// The hotbar slots (nine); the whole list (every mod's keys too) is never taken as the game's.
						for (int i = 0; i < java.lang.reflect.Array.getLength(v); i++) {
							Object e = java.lang.reflect.Array.get(v, i);
							if (e != null) {
								found.add(e);
							}
						}
					}
				} catch (RuntimeException | IllegalAccessException e) {
					// A field that can't be read: not counted.
				}
			}
		}
		return found;
	}
}
