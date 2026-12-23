package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.feature.CosmeticKinds;
import com.flintclient.client.control.feature.CosmeticKinds.Category;
import com.flintclient.client.control.feature.Outfits;
import com.flintclient.client.control.rshift.WardrobeModel.Filter;
import com.flintclient.client.control.rshift.WardrobeModel.Sort;
import com.flintclient.client.module.social.SocialLink.Cosmetics;
import com.flintclient.client.module.social.SocialLink.Item;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WardrobeModelTest {
	private static Item item(int n, String kind, String name, boolean owned, long price, long addedAt) {
		return new Item(String.format("00000000-0000-4000-8000-%012d", n), name, kind, false, null, false, 1, null, owned, price, addedAt, null);
	}

	private static List<String> names(List<Item> items) {
		return items.stream().map(Item::name).toList();
	}

	private final Item ember = item(1, "cape", "Ember Cape", true, -1, 300);
	private final Item frost = item(2, "cape", "Frost Cape", true, -1, 200);
	private final Item aurora = item(3, "cape", "Aurora Cape", false, 500, 0);
	private final Item copper = item(4, "cape", "Copper Cape", false, 350, 0);
	private final Item wings = item(5, "wings", "Glass Wings", true, -1, 100);
	private final Item jet = item(6, "jetpack", "Jet Pack", true, -1, 50);
	private final Cosmetics c = new Cosmetics("https://store.flintclient.com", List.of(ember, frost, wings, jet), Map.of("cape", frost.id()), false, null, 3,
		List.of(aurora, copper, frost), List.of("", "", "", "", "", "", "", ""));

	@Test
	void aCategoryShowsWhatIsWornFirstThenOwnedThenTheStoresOthersLocked() {
		List<Item> shown = WardrobeModel.items(c, Category.CAPES, "", Sort.EQUIPPED, Filter.ALL, i -> i.id().equals(c.worn("cape")));
		assertEquals(List.of("Frost Cape", "Ember Cape", "Aurora Cape", "Copper Cape"), names(shown), "an owned item listed in the shop too is shown once");
		assertEquals(List.of("Ember Cape", "Frost Cape", "Aurora Cape", "Copper Cape"),
			names(WardrobeModel.items(c, Category.CAPES, "", Sort.NEWEST, Filter.ALL, i -> i.id().equals(c.worn("cape")))), "owned first, newest first");
		assertTrue(WardrobeModel.items(c, Category.CAPES, "", Sort.NAME, Filter.ANIMATED, i -> false).isEmpty(), "none of these is animated");
		assertEquals(List.of("Aurora Cape", "Copper Cape"), names(WardrobeModel.items(c, Category.CAPES, "", Sort.NAME, Filter.LOCKED, i -> false)));
		assertEquals(List.of("Ember Cape", "Frost Cape"), names(WardrobeModel.items(c, Category.CAPES, "", Sort.NAME, Filter.OWNED, i -> false)));
		assertEquals(List.of("Frost Cape"), names(WardrobeModel.items(c, Category.CAPES, "FRO", Sort.NAME, Filter.ALL, i -> false)), "the search ignores case");
		assertEquals(List.of("Jet Pack"), names(WardrobeModel.items(c, Category.MORE, "", Sort.NAME, Filter.ALL, i -> false)), "a kind Flint doesn't know yet");
		assertTrue(WardrobeModel.items(c, Category.OUTFITS, "", Sort.NAME, Filter.ALL, i -> false).isEmpty());
		assertTrue(WardrobeModel.items(null, Category.CAPES, "", Sort.NAME, Filter.ALL, i -> false).isEmpty());
	}

	@Test
	void theSidebarCountsOwnedItemsAndDotsWhatIsWorn() {
		assertEquals(2, WardrobeModel.count(c, Category.CAPES), "the Store's others aren't counted");
		assertEquals(1, WardrobeModel.count(c, Category.WINGS));
		assertTrue(WardrobeModel.wearsAny(c, Category.CAPES, Map.of()));
		assertFalse(WardrobeModel.wearsAny(c, Category.CAPES, Map.of("cape", "")), "a take-off on its way");
		assertTrue(WardrobeModel.wearsAny(c, Category.WINGS, Map.of("back", wings.id())), "a pick on its way");
		assertFalse(WardrobeModel.wearsAny(c, Category.EMOTES, Map.of()), "an empty wheel");
		assertNull(WardrobeModel.owned(c, aurora.id()));
	}

	@Test
	void everyKindHasOneSlotAndCategoryAndOlderNamesReadAsTodays() {
		for (String slot : CosmeticKinds.SLOTS) {
			assertEquals(slot, CosmeticKinds.ofSlot(slot).slot());
		}
		assertEquals("back", CosmeticKinds.slotOf("wings"));
		assertEquals("back", CosmeticKinds.slotOf("back"), "the Store's older name");
		assertEquals("head", CosmeticKinds.slotOf("head"));
		assertEquals("hands", CosmeticKinds.slotOf("gloves"));
		assertNull(CosmeticKinds.slotOf("emote"));
		assertNull(CosmeticKinds.slotOf("jetpack"));
		assertEquals(Category.MORE, CosmeticKinds.categoryOf("jetpack"));
		assertEquals(Category.BODYWEAR, CosmeticKinds.categoryOf("bodywear"));
		assertNull(CosmeticKinds.slotOf("bodywear"), "coming: nothing of it is worn yet");
		assertEquals("Hats", Category.HEADWEAR.title);
		assertTrue(Category.EMOTES.main() && !Category.BODYWEAR.main() && !Category.OUTFITS.main());
		assertEquals(Category.HEADWEAR, CosmeticKinds.categoryOf("head"));
		assertNull(CosmeticKinds.normalize("Boots"));
		assertNull(CosmeticKinds.normalize("x".repeat(33)));
		assertEquals("Jetpack v2", CosmeticKinds.label("jetpack_v2"));
		for (Category cat : Category.values()) {
			if (cat.store() && cat != Category.MORE && cat != Category.BODYWEAR) {
				assertEquals(cat, CosmeticKinds.categoryOf(CosmeticKinds.kindOf(cat)), cat.name());
			}
		}
	}

	@Test
	void theWardrobeIsOnFor263AndEveryNewerMinecraft() {
		for (String v : List.of("26.3", "26.3.1", "26.4", "26.4-snapshot-6", "27.1")) {
			assertTrue(CosmeticKinds.wardrobeOn(v), v);
		}
		for (String v : List.of("26.2", "26.1.2", "1.21.11", "1.8.9", "1.19", "", "x")) {
			assertFalse(CosmeticKinds.wardrobeOn(v), v);
		}
	}

	@Test
	void anOldSkinIsMadeModernWithItsRightLegAndArmMirroredIntoTheLeftOnes() {
		int[] old = new int[64 * 32];
		old[20 * 64 + 0] = 0xFF112233; // the right leg's outer side, top left
		old[20 * 64 + 44] = 0xFF445566; // the right arm's front, top left
		int[] modern = WardrobeModel.modernSkin(old, 64, 32);
		assertEquals(64 * 64, modern.length);
		assertEquals(0xFF112233, modern[52 * 64 + 24 + 3], "mirrored into the left leg's outer side");
		assertEquals(0xFF445566, modern[52 * 64 + 36 + 3], "mirrored into the left arm's front");
		int[] already = new int[64 * 64];
		assertArrayEquals(already, WardrobeModel.modernSkin(already, 64, 64));
	}

	@Test
	void outfitsAreSavedNewestFirstAndCapped() {
		Outfits o = new Outfits(null);
		String me = "0123456789abcdef0123456789abcdef";
		assertEquals("Outfit 1", o.nextName(me));
		assertTrue(o.save(me, "Outfit 1", Map.of("cape", ember.id()), 1));
		assertTrue(o.save(me, "Red§l night", Map.of("cape", frost.id(), "back", wings.id()), 2));
		assertEquals("Outfit 2", o.nextName(me));
		assertEquals("Redl night", o.of(me).get(0).name(), "no formatting codes");
		assertEquals("", o.of(me).get(0).slots().get("head"), "a slot it doesn't wear is left empty");
		for (int i = 0; i < Outfits.MAX; i++) {
			o.save(me, "x", Map.of(), 3);
		}
		assertEquals(Outfits.MAX, o.of(me).size());
		assertFalse(o.save(me, "one more", Map.of(), 4));
		o.remove(me, o.of(me).get(0));
		assertEquals(Outfits.MAX - 1, o.of(me).size());
	}

	/** The window block for a pxW × pxH game window, as WindowScreen lays it out for the Cosmetics window (1500 × 840 at most). */
	private static float[] block(int pxW, int pxH) {
		int s = MenuStyle.apply(pxW, pxH);
		float w = pxW / (float) s;
		float h = pxH / (float) s;
		float side = MenuStyle.d(44) + MenuStyle.d(14);
		float winW = Math.min(w - 2 * MenuStyle.d(24) - 2 * side, MenuStyle.d(1500));
		float winH = Math.max(Math.min(MenuStyle.d(460), h - 2 * MenuStyle.d(24)), Math.min(MenuStyle.d(840), h - 2 * MenuStyle.d(24)));
		return new float[] {winW, winH, s, w, h};
	}

	@Test
	void theWardrobeWindowFitsEveryWindowFromSmallToUltrawideAndFourK() {
		int[][] sizes = {{854, 480}, {1280, 720}, {1366, 768}, {1600, 900}, {1920, 1080}, {2560, 1080}, {2560, 1440}, {3440, 1440}, {3840, 2160}, {5120, 2880},
			{1024, 768}, {800, 600}};
		for (int[] size : sizes) {
			int s = MenuStyle.apply(size[0], size[1]);
			float w = size[0] / (float) s;
			float h = size[1] / (float) s;
			String at = size[0] + "x" + size[1];
			WardrobePage.Frame f = WardrobePage.frame(0, 0, w, h);
			assertTrue(f.s() > 0 && f.s() <= 1.1F, at + ": scale " + f.s());
			assertTrue(f.x() >= 0 && f.x() + f.w() <= w + 0.01F, at + ": the window is inside the screen across");
			assertTrue(f.y() >= 0 && f.contentY() + f.contentH() <= h + 0.01F, at + ": the window is inside the screen down");
			float used = 2 * f.u(24) + f.leftW() + f.u(24) + f.previewW();
			assertTrue(Math.abs(used - f.w()) < 0.01F, at + ": the list and the preview fill the content exactly (" + used + " of " + f.w() + ")");
			assertTrue(f.previewW() > 0.5F * f.leftW(), at + ": the preview keeps the reference design's share");
			assertTrue(f.tabsY() > f.y() && f.contentY() > f.tabsY(), at + ": title, tabs, content in order");
		}
	}

	@Test
	void fourTilesToARowAsTheReferenceGrid() {
		for (int[] size : new int[][] {{854, 480}, {1280, 720}, {1920, 1080}, {3440, 1440}, {3840, 2160}}) {
			int s = MenuStyle.apply(size[0], size[1]);
			WardrobePage.Frame f = WardrobePage.frame(0, 0, size[0] / (float) s, size[1] / (float) s);
			assertEquals(4, WardrobePage.tilesPerRow(f), size[0] + "x" + size[1]);
			// With the scroll bar beside the grid (it took a row of four down to three: owner, 1.0.5 round 6).
			assertEquals(4, WardrobePage.tilesPerRow(f, f.leftW() - f.u(16)), size[0] + "x" + size[1] + " with the scroll bar");
		}
	}

	@Test
	void theStoreHasFiveCardsToARowAt1080pAndFewerWhenNarrow() {
		// v2 (10-store-v2): the Store's page (frameA) at GUI scale 2, 1 unit = 2 px; its grid is the content's width less the
		// grid's inset and the scroll bar. Five product cards to a row at 1080p, four at 720p.
		for (int[] at : new int[][] {{1920, 1080, 5}, {1280, 720, 4}}) {
			MenuStyle.apply(at[0], at[1]);
			WardrobePage.Frame f = WardrobePage.frameA(0, 0, at[0] / 2F, at[1] / 2F, true);
			int px = Math.round((f.w() - 2 * com.flintclient.client.ui.kit.ds.Ds.S8) * 2) - 16;
			assertEquals(at[2], WardrobePage.storePerRow(px), at[0] + "x" + at[1] + " (" + px + " px)");
		}
		assertEquals(5, WardrobePage.storePerRow(1400));
		assertEquals(4, WardrobePage.storePerRow(1000));
		assertEquals(3, WardrobePage.storePerRow(800));
		assertEquals(2, WardrobePage.storePerRow(500));
		assertEquals(1, WardrobePage.storePerRow(300));
	}

	@Test
	void aDiscordRewardSaysHowItUnlocksNeverTheStore() {
		Item member = new Item("00000000-0000-4000-8000-000000000901", "Flint Bound", "cape", false, null, false, 1, null, false, -1, 0, null, "discord_member");
		Item booster = new Item("00000000-0000-4000-8000-000000000902", "Overcharged", "cape", false, null, false, 1, null, false, -1, 0, null, "discord_booster");
		WardrobeModel.Unlock m = WardrobeModel.unlock(member);
		WardrobeModel.Unlock b = WardrobeModel.unlock(booster);
		assertTrue(m != null && m.body().startsWith("Join the Flint Discord to unlock") && "Join the Flint Discord".equals(m.button()));
		assertTrue(b != null && b.body().startsWith("Boost the Flint Discord to unlock") && "Boost the Flint Discord".equals(b.button()));
		assertNull(WardrobeModel.unlock(new Item("00000000-0000-4000-8000-000000000903", "Frost", "cape", false, null, false, 1, null, false, 400, 0, null)),
			"an item for sale is the Store's");
		assertNull(WardrobeModel.unlock(new Item("00000000-0000-4000-8000-000000000904", "Mine", "cape", false, null, false, 1, null, true, -1, 0, null, "discord_member")),
			"an owned reward has nothing to unlock");
	}
	private static Item priced(int n, String name, long merit, long minor, String currency) {
		return new Item(String.format("00000000-0000-4000-8000-%012d", n), name, "cape", false, null, false, 1, null, false, merit, 0, null, null, null,
			minor, currency);
	}

	@Test
	void theSidebarHasTheStoresEightKindsAndOwnedCosmeticsCountsEverythingOwned() {
		assertEquals(List.of(Category.CAPES, Category.WINGS, Category.HEADWEAR, Category.AURAS, Category.PETS, Category.SHIELDS, Category.GLOVES,
			Category.EMOTES), WardrobeModel.KINDS, "no Bodywear anywhere");
		assertEquals(3, WardrobeModel.ownedTotal(c), "two capes and the wings; a kind Flint doesn't know isn't counted");
		assertEquals(0, WardrobeModel.ownedTotal(null));
	}

	@Test
	void theOwnedViewListsWhatIsOwnedAndAKindOnlyWhatIsntNothingTwice() {
		assertEquals(List.of("Ember Cape", "Frost Cape"), names(WardrobeModel.items(c, Category.CAPES, true, "", Sort.NEWEST, Filter.ALL, i -> false)),
			"no locked items in the Owned view");
		assertTrue(WardrobeModel.items(c, Category.CAPES, true, "", Sort.NEWEST, Filter.ANIMATED, i -> false).isEmpty(), "none animated");
		assertEquals(List.of("Frost Cape"), names(WardrobeModel.items(c, Category.CAPES, true, "fro", Sort.NAME, Filter.ALL, i -> false)));
		assertEquals(List.of("Glass Wings"), names(WardrobeModel.items(c, Category.WINGS, true, "", Sort.NAME, Filter.ALL, i -> false)));
		assertEquals(List.of("Aurora Cape", "Copper Cape"), names(WardrobeModel.items(c, Category.CAPES, false, "", Sort.NEWEST, Filter.ALL, i -> false)),
			"a kind lists only what isn't owned (Frost, owned and in the shop too, isn't listed twice)");
		assertTrue(WardrobeModel.items(c, Category.WINGS, false, "", Sort.NAME, Filter.ALL, i -> false).isEmpty(), "every wing owned: nothing to get");
		assertEquals(2, WardrobeModel.count(c, Category.CAPES), "Owned counts what the account owns");
		assertEquals(2, WardrobeModel.forSale(c, Category.CAPES), "a kind counts what it lists: the Store's, not owned");
		assertEquals(0, WardrobeModel.forSale(c, Category.WINGS));
		assertEquals(0, WardrobeModel.forSale(null, Category.CAPES));
	}

	@Test
	void aLockedItemShowsItsMoneyInThePlayersLocaleThenItsMerit() {
		Item monarch = priced(10, "Monarch's Cape", 1615, 594, "USD");
		assertEquals("$5.94 · 1,615 Merits", WardrobeModel.priceText(monarch, java.util.Locale.US));
		assertEquals("$4.99 · 1,615 Merits", WardrobeModel.priceText(priced(11, "x", 1615, 499, "USD"), WardrobeModel.locale("en_us")));
		assertEquals("350 Merits", WardrobeModel.priceText(priced(12, "x", 350, -1, null), java.util.Locale.US), "Merit only without a money price");
		assertEquals("$9.99", WardrobeModel.priceText(priced(13, "x", -1, 999, "USD"), java.util.Locale.US), "money only");
		assertNull(WardrobeModel.priceText(priced(14, "x", -1, -1, null), java.util.Locale.US), "neither: In the Store");
		assertNull(WardrobeModel.priceText(ember, java.util.Locale.US), "owned: no price");
		String fr = WardrobeModel.priceText(monarch, WardrobeModel.locale("fr_fr"));
		assertTrue(fr.startsWith("5,94") && fr.contains("$") && fr.endsWith(" · 1,615 Merits"), fr);
		assertTrue(fr.chars().noneMatch(ch -> ch == 0xA0 || ch == 0x202F), "plain spaces only (Minecraft's font): " + fr);
		assertTrue(WardrobeModel.priceText(monarch, WardrobeModel.locale("en_gb")).startsWith("US$5.94"), "another country's dollars say so");
		assertEquals("€4.99", WardrobeModel.money(499, "EUR", java.util.Locale.US));
		assertEquals("¥500", WardrobeModel.money(500, "JPY", java.util.Locale.US), "a currency without minor units");
		assertNull(WardrobeModel.money(499, "XYZ1", java.util.Locale.US));
		assertEquals("$5.94 · 1,615 Merits", WardrobePage.lockedLine(monarch, java.util.Locale.US));
		assertEquals("In the Store", WardrobePage.lockedLine(priced(15, "x", -1, -1, null), java.util.Locale.US));
		assertEquals("1 Merit", WardrobeModel.merits(1), "one: the singular");
		assertEquals("0 Merits", WardrobeModel.merits(0));
		assertEquals("12,500 Merits", WardrobeModel.merits(12500), "grouped");
	}

	@Test
	void minecraftsLanguageCodesBecomeJavaLocales() {
		assertEquals(java.util.Locale.US, WardrobeModel.locale("en_us"));
		assertEquals("pt-BR", WardrobeModel.locale("pt_br").toLanguageTag());
		assertEquals("de-DE", WardrobeModel.locale("de_de").toLanguageTag());
		assertEquals(java.util.Locale.US, WardrobeModel.locale("lol_us"), "Minecraft's own LOLCAT: US English");
		assertEquals(java.util.Locale.US, WardrobeModel.locale(null));
		assertEquals(java.util.Locale.US, WardrobeModel.locale("not a code"));
	}
}
