package com.flintclient.client.control.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MenuSoundsTest {
	@BeforeEach
	void forget() {
		MenuSounds.reset();
	}

	@Test
	void eachSoundHasItsOwnEvent() {
		assertEquals("ui.open", MenuSound.OPEN.event());
		assertEquals("ui.close", MenuSound.CLOSE.event());
		assertEquals("ui.click", MenuSound.CLICK.event());
		assertEquals("ui.tick", MenuSound.TICK.event());
		assertEquals(4, MenuSound.values().length, "only these few actions sound");
		assertTrue(MenuSound.OPEN.openOrClose());
		assertTrue(MenuSound.CLOSE.openOrClose());
		assertFalse(MenuSound.CLICK.openOrClose());
		assertFalse(MenuSound.TICK.openOrClose());
	}

	@Test
	void interfaceSoundsOffSilencesEverything() {
		for (MenuSound sound : MenuSound.values()) {
			assertFalse(MenuSounds.allowed(sound, false, true, 1.0F, 1_000), sound + " with Interface sounds off");
		}
	}

	@Test
	void volumeZeroSilencesEverything() {
		for (MenuSound sound : MenuSound.values()) {
			assertFalse(MenuSounds.allowed(sound, true, true, 0.0F, 1_000), sound + " at volume 0");
			assertFalse(MenuSounds.allowed(sound, true, true, Float.NaN, 1_000), sound + " at no volume");
		}
	}

	@Test
	void openAndCloseFollowTheirOwnSetting() {
		assertFalse(MenuSounds.allowed(MenuSound.OPEN, true, false, 1.0F, 1_000), "open with Open and close sound off");
		assertTrue(MenuSounds.allowed(MenuSound.OPEN, true, true, 1.0F, 2_000));
		assertTrue(MenuSounds.allowed(MenuSound.CLOSE, true, true, 1.0F, 3_000));
	}

	@Test
	void oneOpeningSoundsOnce() {
		assertTrue(MenuSounds.allowed(MenuSound.OPEN, true, true, 1.0F, 1_000));
		assertFalse(MenuSounds.allowed(MenuSound.OPEN, true, true, 1.0F, 1_000 + SoundGate.QUIET_MILLIS - 1), "reported twice");
		assertTrue(MenuSounds.allowed(MenuSound.OPEN, true, true, 1.0F, 1_000 + SoundGate.QUIET_MILLIS));
	}

	/**
	 * The open/close bug: Right Shift tapped twice quickly opened the menu with its sound and closed it in silence, and a menu
	 * opened again just as it had gone (or turned round mid-close) came back without its open sound.
	 */
	@Test
	void aQuickCloseOrReopenIsHeard() {
		assertTrue(MenuSounds.allowed(MenuSound.OPEN, true, true, 1.0F, 1_000));
		assertTrue(MenuSounds.allowed(MenuSound.CLOSE, true, true, 1.0F, 1_090), "closed 90 ms after opening");
		assertTrue(MenuSounds.allowed(MenuSound.OPEN, true, true, 1.0F, 1_210), "opened again 120 ms after that");
		assertFalse(MenuSounds.allowed(MenuSound.CLOSE, true, false, 1.0F, 5_000), "but never with Open and close sound off");
	}

	/** The menu open already (the HUD page): moving to the window, a Flint window or back is moving to another page. */
	@Test
	void movingWithinTheMenuClicksInsteadOfOpeningOrClosing() {
		assertEquals(MenuSound.OPEN, MenuSounds.openCue(false), "over the game, the title or the pause menu");
		assertEquals(MenuSound.CLICK, MenuSounds.openCue(true), "from the HUD page or the window");
		assertEquals(MenuSound.CLOSE, MenuSounds.closeCue(false), "to the game, the title or the pause menu");
		assertEquals(MenuSound.CLICK, MenuSounds.closeCue(true), "back to the HUD page or the window");
	}

	@Test
	void aCloseTurnedRoundAnswersItsOwnSound() {
		assertEquals(MenuSound.OPEN, MenuSounds.reopenCue(MenuSound.CLOSE));
		assertEquals(MenuSound.CLICK, MenuSounds.reopenCue(MenuSound.CLICK));
	}

	@Test
	void sliderTicksAtMostEvery70Ms() {
		assertTrue(MenuSounds.allowed(MenuSound.TICK, true, true, 1.0F, 1_000));
		assertFalse(MenuSounds.allowed(MenuSound.TICK, true, true, 1.0F, 1_000 + MenuSounds.TICK_GAP_MILLIS - 1));
		assertTrue(MenuSounds.allowed(MenuSound.TICK, true, true, 1.0F, 1_000 + MenuSounds.TICK_GAP_MILLIS));
		assertEquals(70, MenuSounds.TICK_GAP_MILLIS);
	}

	@Test
	void oneActionClicksOnce() {
		assertTrue(MenuSounds.allowed(MenuSound.CLICK, true, true, 1.0F, 5_000));
		assertFalse(MenuSounds.allowed(MenuSound.CLICK, true, true, 1.0F, 5_000 + MenuSounds.CLICK_GAP_MILLIS - 1), "the same action");
		assertTrue(MenuSounds.allowed(MenuSound.CLICK, true, true, 1.0F, 5_000 + MenuSounds.CLICK_GAP_MILLIS), "the next action");
	}

	@Test
	void thePageTheMenuOpensOnDoesNotClick() {
		assertTrue(MenuSounds.allowed(MenuSound.OPEN, true, true, 1.0F, 9_000));
		assertFalse(MenuSounds.allowed(MenuSound.CLICK, true, true, 1.0F, 9_000 + SoundGate.QUIET_MILLIS - 1));
		assertTrue(MenuSounds.allowed(MenuSound.CLICK, true, true, 1.0F, 9_000 + SoundGate.QUIET_MILLIS));
	}

	@Test
	void ticksAndClicksDoNotHoldEachOtherBack() {
		assertTrue(MenuSounds.allowed(MenuSound.CLICK, true, true, 1.0F, 1_000));
		assertTrue(MenuSounds.allowed(MenuSound.TICK, true, true, 1.0F, 1_001));
		assertTrue(MenuSounds.allowed(MenuSound.CLOSE, true, true, 1.0F, 1_002));
	}

	/** Every line ships the same four files under the same sound events (1.8.9 from its own sounds.json). */
	@Test
	void everySoundShipsWithItsEvent() throws IOException {
		JsonObject shared = json(getClass().getResourceAsStream("/assets/flintclient/sounds.json"));
		Path legacy = List.of(Path.of("legacy189"), Path.of("../legacy189")).stream()
			.map(p -> p.resolve("src/main/resources/assets/flintclient/sounds.json")).filter(Files::isRegularFile).findFirst().orElse(null);
		for (MenuSound sound : MenuSound.values()) {
			String file = "flintclient:ui/" + sound.event().substring("ui.".length());
			assertEquals(file, shared.getAsJsonObject(sound.event()).getAsJsonArray("sounds").get(0).getAsString(), sound.event());
			try (InputStream ogg = getClass().getResourceAsStream("/assets/flintclient/sounds/ui/" + file.substring(file.indexOf('/') + 1) + ".ogg")) {
				assertNotNull(ogg, file + ".ogg ships");
				byte[] head = ogg.readNBytes(4);
				assertEquals("OggS", new String(head, StandardCharsets.US_ASCII), file + " is Ogg");
			}
			if (legacy != null) {
				JsonObject old = json(Files.newInputStream(legacy));
				assertEquals(file, old.getAsJsonObject(sound.event()).getAsJsonArray("sounds").get(0).getAsString(), "1.8.9 " + sound.event());
			}
		}
	}

	private static JsonObject json(InputStream in) throws IOException {
		assertNotNull(in);
		try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
			return JsonParser.parseReader(reader).getAsJsonObject();
		}
	}
}
