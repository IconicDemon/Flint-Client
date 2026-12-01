package com.flintclient.client.control.feature;

import com.flintclient.client.control.model.mods.LookMods;
import org.jspecify.annotations.Nullable;

/**
 * Glint's "Numbers for enchantment levels": Sharpness 5 instead of Sharpness V (and Efficiency 12 instead of the untranslated
 * "enchantment.level.12" past X). Off by default, so tooltips read as Minecraft's. No Minecraft classes.
 */
public final class EnchantLevels {
	private static final String KEY = "enchantment.level.";
	private static int glint = -2;

	private EnchantLevels() {
	}

	/** Whether Glint is on with numbers for levels (the newer lines; 1.8.9 asks its own Glint module). */
	public static boolean numeric() {
		if (glint == -2) {
			glint = Mods.index(LookMods.Glint.ID);
		}
		return glint >= 0 && Mods.on(glint) && Mods.state(glint).bool(LookMods.Glint.NUMERIC_LEVELS);
	}

	/** The level of a level's translation key ("enchantment.level.5" gives "5"); null for any other key. */
	public static @Nullable String levelOf(@Nullable String key) {
		if (key == null || !key.startsWith(KEY) || key.length() == KEY.length() || key.length() > KEY.length() + 6) {
			return null;
		}
		for (int i = KEY.length(); i < key.length(); i++) {
			if (!Character.isDigit(key.charAt(i))) {
				return null;
			}
		}
		return key.substring(KEY.length());
	}

	/** An enchantment's full name as 1.8.9 writes it ("Sharpness V") with its level as a number ("Sharpness 5"). */
	public static String numericName(String name, int level) {
		if (name == null) {
			return null;
		}
		int space = name.lastIndexOf(' ');
		return (space < 0 ? name : name.substring(0, space)) + " " + level;
	}
}
