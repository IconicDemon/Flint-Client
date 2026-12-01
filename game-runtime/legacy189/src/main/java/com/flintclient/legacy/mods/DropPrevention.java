package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.ToolMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import com.flintclient.legacy.shared.Shared;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.resource.Identifier;

/**
 * Drop Prevention on 1.8.9, the shared module's backend, as on every line (26.x's {@code Mc263Tools} and
 * {@code Mc263Inventory}): the items on its list (any 1.8.9 item from the picker) can't be dropped with the drop key, nor thrown
 * out of an open inventory (a drop key over the slot, or a click outside with it held) while In inventories too is on; the
 * hotbar marks them with a soft highlight; the mouse wheel takes Scroll resistance notches to move off one; the Protect held
 * item key adds the item in your hand to the list or takes it off, and the Open list key opens this mod's page.
 */
public final class DropPrevention extends Module {
	public final Setting.Key toggleHeldKey = key(ToolMods.DropPrevention.TOGGLE_KEY);
	public final Setting.Key listKey = key(ToolMods.DropPrevention.LIST_KEY);
	public final Setting.Color highlight = color(ToolMods.DropPrevention.HIGHLIGHT);
	public final Setting.Int strength = integer(ToolMods.DropPrevention.HIGHLIGHT_STRENGTH);
	public final Setting.Bool inInventories = bool(ToolMods.DropPrevention.IN_INVENTORY);
	public final Setting.Decimal scroll = decimal(ToolMods.DropPrevention.SCROLL, 2, "");

	private final Map<Item, Boolean> answers = new IdentityHashMap<Item, Boolean>();
	private List<String> answersFor = java.util.Collections.emptyList();
	private boolean toggleDown;
	private boolean listDown;
	private long blockedAt;
	private double scrolled;

	public DropPrevention() {
		super(ToolMods.DropPrevention.ID, "dropprevention");
		reads(ToolMods.DropPrevention.ITEMS);
	}

	private List<String> items() {
		return state().ids(ToolMods.DropPrevention.ITEMS);
	}

	private static String id(ItemStack stack) {
		Identifier id = (Identifier) Item.REGISTRY.getKey(stack.getItem());
		return id == null ? "" : id.toString();
	}

	/** Whether the list has {@code stack}'s kind of item (false when the mod is off). */
	public boolean protects(ItemStack stack) {
		if (!enabled() || stack == null || stack.getItem() == null) {
			return false;
		}
		List<String> items = items();
		if (items != answersFor) {
			answersFor = items;
			answers.clear();
		}
		Boolean known = answers.get(stack.getItem());
		if (known == null) {
			known = items.contains(id(stack));
			answers.put(stack.getItem(), known);
		}
		return known;
	}

	/** The drop key in the world: whether to stop it (the held item is protected). */
	public boolean blockDrop(ItemStack held) {
		if (!protects(held)) {
			return false;
		}
		said("That item is protected from dropping");
		return true;
	}

	/**
	 * A click in an open inventory ({@code action} 4 throws, 0 picks up; slot -999 is outside the window): whether to stop it,
	 * with In inventories too on.
	 */
	public boolean blockThrow(ItemStack inSlot, ItemStack carried, int slotId, int action) {
		if (!enabled() || !inInventories.on()) {
			return false;
		}
		boolean stop = action == 4 && slotId != -999 && protects(inSlot) || slotId == -999 && (action == 0 || action == 4) && protects(carried);
		if (stop) {
			said("That item is protected from dropping");
		}
		return stop;
	}

	/** A wheel notch in the hotbar: whether it is held back (it takes Scroll resistance notches to move off a protected item). */
	public boolean holdScroll() {
		Minecraft mc = Minecraft.getInstance();
		if (!enabled() || mc.player == null || !protects(mc.player.inventory.getSelectedItem())) {
			scrolled = 0;
			return false;
		}
		scrolled += 1;
		if (scrolled + 1e-6 >= scroll.decimal()) {
			scrolled = 0;
			return false;
		}
		return true;
	}

	/** After the hotbar is drawn: a soft highlight on each slot holding a protected item. */
	public void hotbar(int guiWidth, int guiHeight) {
		Minecraft mc = Minecraft.getInstance();
		int k = strength.value();
		if (!enabled() || mc.player == null || k <= 0 || mc.options.hideGui) {
			return;
		}
		int color = Math.round(k * 2.55F) << 24 | highlight.rgb();
		int left = guiWidth / 2 - 91;
		int top = guiHeight - 22;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = mc.player.inventory.getItem(i);
			if (stack != null && protects(stack)) {
				int x = left + 3 + i * 20;
				GuiElement.fill(x, top + 3, x + 16, top + 19, color);
			}
		}
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		boolean playing = mc.screen == null;
		boolean toggle = playing && AutoText.held(toggleHeldKey.code());
		if (toggle && !toggleDown) {
			toggleHeld(mc);
		}
		toggleDown = toggle;
		boolean list = playing && AutoText.held(listKey.code());
		if (list && !listDown) {
			com.flintclient.client.control.rshift.ModMenuScreen.showModule(id);
			com.flintclient.client.control.ControlCenter.requestOpen(null);
		}
		listDown = list;
	}

	private void toggleHeld(Minecraft mc) {
		ItemStack held = mc.player == null ? null : mc.player.inventory.getSelectedItem();
		if (held == null || held.getItem() == null) {
			return;
		}
		String itemId = id(held);
		List<String> next = new ArrayList<String>(items());
		boolean add = !next.remove(itemId);
		if (add) {
			next.add(itemId);
		}
		if (state().set(ToolMods.DropPrevention.ITEMS, java.util.Collections.unmodifiableList(next))) {
			Shared.settings().recordChange(id);
			Shared.save();
			mc.gui.setOverlayMessage(held.getHoverName() + (add ? " protected" : " no longer protected"), false);
		}
	}

	private void said(String why) {
		long now = System.currentTimeMillis();
		if (now - blockedAt > 1000) {
			blockedAt = now;
			Minecraft.getInstance().gui.setOverlayMessage(why, false);
		}
	}
}
