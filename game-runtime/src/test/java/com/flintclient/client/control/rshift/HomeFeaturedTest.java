package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.module.social.SocialLink.Item;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Home's Store card shows the Store's own picks (Flint Admin's Featured list), never an unrelated item called featured. */
final class HomeFeaturedTest {
	private static Item item(String id, String name, boolean owned, long addedAt) {
		return new Item(id, name, "cape", false, null, false, 1, null, owned, 1615, addedAt, null, null, null, 0, null);
	}

	private static SocialLink.StoreHome home(String... featured) {
		return new SocialLink.StoreHome(List.of(), List.of(featured), List.of(), 7000);
	}

	@Test
	void theFirstPickNotOwnedWins() {
		Item a = item("a", "Crimson Bloom", true, 1);
		Item b = item("b", "Monarch", false, 2);
		Item c = item("c", "Winter", false, 3);
		HomeTiles.StoreTile.Featured f = HomeTiles.StoreTile.pick(home("a", "c"), new SocialLink.Catalog(List.of(a, b, c), Set.of("a"), List.of()));
		assertEquals("c", f.item().id());
		assertTrue(f.featured());
		assertFalse(f.owned());
	}

	@Test
	void anOwnedPickStillShowsInsteadOfTheNewestItem() {
		// Production 12-21: only Crimson Bloom featured, and the owner owns it; the card showed Monarch's Cape (the newest).
		Item a = item("a", "Crimson Bloom", true, 1);
		Item b = item("b", "Monarch", false, 2);
		HomeTiles.StoreTile.Featured f = HomeTiles.StoreTile.pick(home("a"), new SocialLink.Catalog(List.of(a, b), Set.of("a"), List.of()));
		assertEquals("a", f.item().id());
		assertTrue(f.featured());
		assertTrue(f.owned());
	}

	@Test
	void nothingFeaturedFallsBackToTheNewestForSaleNotCalledFeatured() {
		Item a = item("a", "Old", false, 1);
		Item b = item("b", "New", false, 2);
		HomeTiles.StoreTile.Featured f = HomeTiles.StoreTile.pick(home(), new SocialLink.Catalog(List.of(a, b), Set.of(), List.of()));
		assertEquals("b", f.item().id());
		assertFalse(f.featured());
		assertNull(HomeTiles.StoreTile.pick(home(), new SocialLink.Catalog(List.of(), Set.of(), List.of())));
	}
}
