package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.flintclient.client.control.model.mods.LookMods;
import org.junit.jupiter.api.Test;

/** Glint's numbers for enchantment levels: off by default; only the level key turns into a number. */
class EnchantLevelsTest {
	@Test
	void offByDefault() {
		assertFalse(LookMods.Glint.NUMERIC_LEVELS.defaultValue());
	}

	@Test
	void onlyLevelKeys() {
		assertEquals("5", EnchantLevels.levelOf("enchantment.level.5"));
		assertEquals("12", EnchantLevels.levelOf("enchantment.level.12"));
		assertNull(EnchantLevels.levelOf("enchantment.minecraft.sharpness"));
		assertNull(EnchantLevels.levelOf("enchantment.level."));
		assertNull(EnchantLevels.levelOf("enchantment.level.x"));
		assertNull(EnchantLevels.levelOf(null));
	}

	@Test
	void legacyNames() {
		assertEquals("Sharpness 5", EnchantLevels.numericName("Sharpness V", 5));
		assertEquals("Bane of Arthropods 4", EnchantLevels.numericName("Bane of Arthropods IV", 4));
		assertEquals("Efficiency 12", EnchantLevels.numericName("Efficiency enchantment.level.12", 12));
	}
}
