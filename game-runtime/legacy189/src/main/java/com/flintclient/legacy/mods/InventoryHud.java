package com.flintclient.legacy.mods;

import com.flintclient.legacy.module.HudBackend;

/**
 * Inventory on 1.8.9: its HUD (your 27 main slots as a grid), drawn by the shared HUD as on every line. The screen tweaks the newer
 * lines have (search, slot locking and binding, drop protection, hotbar keys, enchantment summaries, animations, rarity borders)
 * wait out of sight with their values kept.
 */
public final class InventoryHud extends HudBackend {
	public InventoryHud() {
		super("inventory", "inventory", "search", "highlight", "slotLocking", "lock", "dropProtection", "protect", "hotbarKeys", "keepCursor",
			"cursor", "slotBinding", "bind", "bound", "enchantSummaries", "inventoryOpenCloseAnimations", "openClose", "moveScreen",
			"scaleScreen", "rarityBorder", "durabilityText", "hotbarSelected");
	}
}
