package com.flintclient.client.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The live background's place for a screen by its name, and when a world or a server counts as there. */
class ServicesPlaceTest {
	@Test
	void transfersAndDisconnectsAreNoPlace() {
		assertEquals("", Services.placeByName("ServerReconfigScreen"));
		assertEquals("", Services.placeByName("DisconnectedScreen"));
		assertEquals("", Services.placeByName("TransferScreen"));
	}

	@Test
	void menusKeepTheirPlaces() {
		assertEquals("multiplayer", Services.placeByName("FlintServersScreen"));
		assertEquals("join", Services.placeByName("ConnectScreen"));
		assertEquals("title", Services.placeByName("FlintTitleScreen"));
		assertEquals("store", Services.placeByName("StoreScreen"));
	}

	@Test
	void loadingAndSavingScreensAreTheJoin() {
		// A world load starts at these: Live holds its still under them, no glide.
		assertEquals("join", Services.placeByName("LevelLoadingScreen"));
		assertEquals("join", Services.placeByName("ProgressScreen"));
		assertEquals("join", Services.placeByName("ReceivingLevelScreen"));
		assertEquals("join", Services.placeByName("SavingWorldScreen189"));
	}

	@Test
	void startUpWithNoWorldIsNotConnected() {
		// Launch: no world, no connection, no session yet: Live builds and paints, whatever menu or loading screen shows.
		assertFalse(Services.session(false, false, ""));
		assertFalse(Services.session(false, false, "title"));
		assertFalse(Services.session(false, false, "join"));
	}

	@Test
	void aWorldOrAConnectionIsConnected() {
		assertTrue(Services.session(true, false, "title"));
		assertTrue(Services.session(true, false, ""));
	}

	@Test
	void theSessionHoldsThroughTransfersAndLoadsAndEndsAtAMenu() {
		assertTrue(Services.session(false, true, ""));
		assertTrue(Services.session(false, true, "join"));
		assertFalse(Services.session(false, true, "title"));
		assertFalse(Services.session(false, true, "multiplayer"));
		assertFalse(Services.session(false, false, ""));
	}
}
