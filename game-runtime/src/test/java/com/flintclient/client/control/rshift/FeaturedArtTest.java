package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.store.StoreEndpoint;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.module.social.SocialLink.Item;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The Store's featured picture for Home's card: read only when whole, its frames timed and sized as the card shows them. */
final class FeaturedArtTest {
	private static final StoreEndpoint STORE = StoreEndpoint.parse("https://store.flintclient.com/", "test");

	/** The game's {@code featuredArt} as the Flint app sends it, {@code n} frames of {@code ms} each. */
	static JsonObject json(int n, int ms, String host) {
		JsonObject o = new JsonObject();
		o.addProperty("frame_width", 960);
		o.addProperty("frame_height", 1280);
		o.addProperty("frame_count", n);
		o.addProperty("version", 3);
		o.addProperty("something_new", true);
		JsonArray d = new JsonArray();
		JsonArray s = new JsonArray();
		for (int i = 0; i < n; i++) {
			d.add(ms);
			JsonObject f = new JsonObject();
			f.addProperty("url", "https://" + host + "/featured/" + i + ".webp");
			f.addProperty("sha256", "ab".repeat(32));
			f.addProperty("bytes", 1234);
			f.addProperty("frames", 1);
			s.add(f);
		}
		o.add("durations_ms", d);
		o.add("strips", s);
		return o;
	}

	@Test
	void aWholePictureReadsAndPlaysOnTheWallClock() {
		FeaturedArt art = FeaturedArt.parse("x", json(81, 33, "assets.flintclient.com"), STORE);
		assertNotNull(art);
		assertEquals(960, art.frameW);
		assertEquals(81, art.strips.size());
		assertEquals(0, art.frameAt(0));
		assertEquals(1, art.frameAt(33));
		assertEquals(80, art.frameAt(81 * 33 - 1));
		assertEquals(0, art.frameAt(81 * 33));
		FeaturedArt still = FeaturedArt.parse("x", json(1, 0, "assets.flintclient.com"), STORE);
		assertNotNull(still);
		assertEquals(0, still.frameAt(123456));
		// The Store's storage before the CDN has the file: allowed under its public cosmetics folder only.
		assertNotNull(FeaturedArt.parse("x", json(2, 33, "abcdefghijklmnopqrst.supabase.co/storage/v1/object/public/cosmetic-assets"), STORE));
	}

	@Test
	void anythingNotWholeIsNotReadSoTheCardCropsTheCape() {
		assertNull(FeaturedArt.parse("x", json(2, 33, "evil.example.com"), STORE), "a host the Store doesn't use");
		JsonObject short1 = json(3, 33, "assets.flintclient.com");
		short1.getAsJsonArray("durations_ms").remove(0);
		assertNull(FeaturedArt.parse("x", short1, STORE));
		JsonObject noHash = json(2, 33, "assets.flintclient.com");
		noHash.getAsJsonArray("strips").get(1).getAsJsonObject().remove("sha256");
		assertNull(FeaturedArt.parse("x", noHash, STORE));
		JsonObject big = json(1, 0, "assets.flintclient.com");
		big.addProperty("frame_height", 4096);
		assertNull(FeaturedArt.parse("x", big, STORE));
		assertNull(FeaturedArt.parse("x", new JsonObject(), STORE));
		assertNull(FeaturedArt.parse("x", null, STORE));
	}

	@Test
	void framesAreMadeAtTheCardsSizeCrispAndWithinBudget() {
		// 960x1280 in a 1080p card's 404x330 picture: 8/32 = 240x320 (each skin pixel 8 px).
		assertArrayEquals(new int[] {240, 320}, FeaturedArt.fit(960, 1280, 404, 330));
		// Room for it twice over: a whole factor larger, never stretched.
		assertArrayEquals(new int[] {64, 64}, FeaturedArt.fit(32, 32, 100, 70));
		int[] made = FeaturedArt.made(960, 1280, 81, 2000, 2000);
		assertTrue(81L * made[0] * made[1] * 4 <= FeaturedArt.ATLAS_BYTES);
		int[] px = {1, 2, 3, 4};
		assertArrayEquals(new int[] {1, 1, 2, 2, 1, 1, 2, 2, 3, 3, 4, 4, 3, 3, 4, 4}, FeaturedArt.sized(px, 2, 2, 4, 4));
	}

	@Test
	void theStoresPickCarriesItsPicture() {
		Item a = new Item("a", "Monarch", "cape", false, null, false, 1, null, false, 1615, 1, null, null, null, 0, null);
		JsonObject art = json(1, 0, "assets.flintclient.com");
		SocialLink.Catalog catalog = new SocialLink.Catalog(List.of(a), Set.of(), List.of(), Map.of("a", art));
		HomeTiles.StoreTile.Featured f = HomeTiles.StoreTile.pick(new SocialLink.StoreHome(List.of(), List.of("a"), List.of(), 7000), catalog);
		assertEquals(art, f.art());
		HomeTiles.StoreTile.Featured none = HomeTiles.StoreTile.pick(new SocialLink.StoreHome(List.of(), List.of("a"), List.of(), 7000),
			new SocialLink.Catalog(List.of(a), Set.of(), List.of()));
		assertNull(none.art());
	}

	@Test
	void aNewCardSizeIsMadeOnlyOnceItHasHeld() {
		FeaturedArt.Settle settle = new FeaturedArt.Settle();
		long ms = 1_000_000L;
		assertFalse(settle.due(240, 320, 0), "a new size: not yet");
		assertFalse(settle.due(240, 320, 200 * ms));
		assertTrue(settle.due(240, 320, 300 * ms), "held 300 ms: made again");
		// A window edge dragged: the size keeps changing, so nothing is made until it stops.
		assertFalse(settle.due(250, 333, 310 * ms));
		assertFalse(settle.due(260, 346, 320 * ms));
		assertFalse(settle.due(260, 346, 600 * ms));
		assertTrue(settle.due(260, 346, 620 * ms));
		settle.clear();
		assertFalse(settle.due(260, 346, 700 * ms), "cleared: counted afresh");
		assertEquals(300_000_000L, FeaturedArt.SETTLE_NANOS);
	}
}
