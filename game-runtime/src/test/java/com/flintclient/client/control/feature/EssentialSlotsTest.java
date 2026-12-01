package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.flintclient.client.cosmetics.CosmeticKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EssentialSlotsTest {
	/** Essential's slot key as its Kotlin data class prints it. */
	private record Slot(String id) {
		@Override
		public String toString() {
			return "CosmeticSlot(id=" + id + ")";
		}
	}

	private static Map<Object, Object> outfit(String... slots) {
		Map<Object, Object> m = new LinkedHashMap<>();
		for (String s : slots) {
			m.put(new Slot(s), "item-" + s);
		}
		return m;
	}

	private static int kind(CosmeticKind k) {
		return List.of(CosmeticKind.WORN).indexOf(k);
	}

	private static List<String> slots(Map<Object, Object> m) {
		List<String> out = new ArrayList<>();
		for (Object k : m.keySet()) {
			out.add(EssentialSlots.slotId(k));
		}
		return out;
	}

	@Test
	void slotIdsAreReadFromTheKeysText() {
		assertEquals("CAPE", EssentialSlots.slotId(new Slot("CAPE")));
		assertEquals("WINGS", EssentialSlots.slotId("WINGS"));
		assertNull(EssentialSlots.slotId(new Object() {
			@Override
			public String toString() {
				return "something else";
			}
		}));
		assertNull(EssentialSlots.slotId(null));
	}

	@Test
	void eachFlintItemTakesTheSlotsInItsPlace() {
		assertEquals(EssentialSlots.CAPE, EssentialSlots.flintItemFor("CAPE"));
		assertEquals(kind(CosmeticKind.WINGS), EssentialSlots.flintItemFor("WINGS"));
		assertEquals(kind(CosmeticKind.WINGS), EssentialSlots.flintItemFor("BACK"));
		assertEquals(kind(CosmeticKind.HEADWEAR), EssentialSlots.flintItemFor("HAT"));
		assertEquals(kind(CosmeticKind.PET), EssentialSlots.flintItemFor("PET"));
		assertEquals(kind(CosmeticKind.PET), EssentialSlots.flintItemFor("SHOULDERS"));
		assertEquals(kind(CosmeticKind.AURA), EssentialSlots.flintItemFor("EFFECT"));
		for (String essentialOnly : List.of("EMOTE", "ICON", "FACE", "EARS", "TAIL", "SHOES", "PANTS", "FULL_BODY", "SKIRT", "ACCESSORY")) {
			assertEquals(-1, EssentialSlots.flintItemFor(essentialOnly), essentialOnly);
		}
	}

	@Test
	void aPlayerWithoutFlintItemsKeepsEssentialsMapAsItIs() {
		Map<Object, Object> m = outfit("CAPE", "WINGS", "HAT", "EMOTE", "ICON");
		assertSame(m, EssentialSlots.without(m, item -> false));
	}

	@Test
	void aFlintCapeTakesOnlyTheCapeSlot() {
		Map<Object, Object> m = outfit("HAT", "CAPE", "WINGS", "ICON");
		Map<Object, Object> kept = EssentialSlots.without(m, item -> item == EssentialSlots.CAPE);
		assertEquals(List.of("HAT", "WINGS", "ICON"), slots(kept));
		assertEquals("item-WINGS", kept.get(new Slot("WINGS")));
		assertEquals(4, m.size(), "Essential's own map is never changed");
	}

	@Test
	void flintWingsTakeTheWingsAndBackSlotsAndEachItemIsAskedAboutOnce() {
		Map<Object, Object> m = outfit("WINGS", "BACK", "CAPE", "PET");
		List<Integer> asked = new ArrayList<>();
		Map<Object, Object> kept = EssentialSlots.without(m, item -> {
			asked.add(item);
			return item == kind(CosmeticKind.WINGS);
		});
		assertEquals(List.of("CAPE", "PET"), slots(kept));
		assertEquals(Set.of(kind(CosmeticKind.WINGS), EssentialSlots.CAPE, kind(CosmeticKind.PET)), Set.copyOf(asked));
		assertEquals(3, asked.size());
	}
}
