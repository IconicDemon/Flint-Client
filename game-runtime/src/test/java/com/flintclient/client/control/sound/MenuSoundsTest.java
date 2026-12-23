package com.flintclient.client.control.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
		assertEquals("ui.page", MenuSound.PAGE.event());
		assertEquals("ui.confirm", MenuSound.CONFIRM.event());
		assertEquals("ui.error", MenuSound.ERROR.event());
		assertEquals("ui.notify", MenuSound.NOTIFY.event());
		assertEquals(6, MenuSound.values().length, "only these few moments sound (sliders are silent: no tick)");
		for (MenuSound sound : MenuSound.values()) {
			assertEquals(sound == MenuSound.OPEN || sound == MenuSound.CLOSE, sound.openOrClose(), sound.event());
		}
	}

	/** An outcome outranks a friend card, which outranks the menu opening or closing, then a page. */
	@Test
	void ranksPutOutcomesFirst() {
		assertTrue(MenuSound.ERROR.rank() > MenuSound.CONFIRM.rank());
		assertTrue(MenuSound.CONFIRM.rank() > MenuSound.NOTIFY.rank());
		assertTrue(MenuSound.NOTIFY.rank() > MenuSound.OPEN.rank());
		assertEquals(MenuSound.OPEN.rank(), MenuSound.CLOSE.rank());
		assertTrue(MenuSound.OPEN.rank() > MenuSound.PAGE.rank());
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
	void movingWithinTheMenuIsAPageChange() {
		assertEquals(MenuSound.OPEN, MenuSounds.openCue(false), "over the game, the title or the pause menu");
		assertEquals(MenuSound.PAGE, MenuSounds.openCue(true), "from the HUD page or the window");
		assertEquals(MenuSound.CLOSE, MenuSounds.closeCue(false), "to the game, the title or the pause menu");
		assertEquals(MenuSound.PAGE, MenuSounds.closeCue(true), "back to the HUD page or the window");
	}

	@Test
	void aCloseTurnedRoundAnswersItsOwnSound() {
		assertEquals(MenuSound.OPEN, MenuSounds.reopenCue(MenuSound.CLOSE));
		assertEquals(MenuSound.PAGE, MenuSounds.reopenCue(MenuSound.PAGE));
	}

	@Test
	void onePageChangeSoundsOnce() {
		assertTrue(MenuSounds.allowed(MenuSound.PAGE, true, true, 1.0F, 5_000));
		assertFalse(MenuSounds.allowed(MenuSound.PAGE, true, true, 1.0F, 5_000 + MenuSounds.PAGE_GAP_MILLIS - 1), "the same action");
		assertFalse(MenuSounds.allowed(MenuSound.PAGE, true, true, 1.0F, 5_000 + MenuSounds.TOGETHER_MILLIS - 1), "still one moment");
		assertTrue(MenuSounds.allowed(MenuSound.PAGE, true, true, 1.0F, 5_000 + MenuSounds.TOGETHER_MILLIS), "the next action");
	}

	@Test
	void thePageTheMenuOpensOnIsSilent() {
		assertTrue(MenuSounds.allowed(MenuSound.OPEN, true, true, 1.0F, 9_000));
		assertFalse(MenuSounds.allowed(MenuSound.PAGE, true, true, 1.0F, 9_000 + SoundGate.QUIET_MILLIS - 1));
		assertTrue(MenuSounds.allowed(MenuSound.PAGE, true, true, 1.0F, 9_000 + SoundGate.QUIET_MILLIS));
	}

	/** Never two sounds in one frame, whatever they are: the first is the one heard. */
	@Test
	void neverTwoSoundsInOneFrame() {
		for (MenuSound first : MenuSound.values()) {
			for (MenuSound second : MenuSound.values()) {
				MenuSounds.reset();
				assertTrue(MenuSounds.allowed(first, true, true, 1.0F, 20_000), first.event());
				assertFalse(MenuSounds.allowed(second, true, true, 1.0F, 20_000), second.event() + " in the same frame as " + first.event());
				assertFalse(MenuSounds.allowed(second, true, true, 1.0F, 20_000 + MenuSounds.FRAME_MILLIS - 1),
					second.event() + " the frame after " + first.event());
			}
		}
	}

	/** A purchase right after a page change is heard; nothing that follows closely covers it but an error. */
	@Test
	void anOutcomeIsNeverCovered() {
		assertTrue(MenuSounds.allowed(MenuSound.PAGE, true, true, 1.0F, 1_000));
		assertTrue(MenuSounds.allowed(MenuSound.CONFIRM, true, true, 1.0F, 1_050), "confirm outranks the page");
		assertFalse(MenuSounds.allowed(MenuSound.PAGE, true, true, 1.0F, 1_100), "a page under the confirm");
		assertFalse(MenuSounds.allowed(MenuSound.CLOSE, true, true, 1.0F, 1_140), "the menu closing on the purchase");
		assertFalse(MenuSounds.allowed(MenuSound.NOTIFY, true, true, 1.0F, 1_150), "a friend card under the confirm");
		assertTrue(MenuSounds.allowed(MenuSound.ERROR, true, true, 1.0F, 1_160), "an error outranks it");
	}

	@Test
	void aBurstOfFriendCardsSoundsOnce() {
		assertTrue(MenuSounds.allowed(MenuSound.NOTIFY, true, true, 1.0F, 1_000));
		assertFalse(MenuSounds.allowed(MenuSound.NOTIFY, true, true, 1.0F, 1_000 + MenuSounds.NOTIFY_GAP_MILLIS - 1));
		assertTrue(MenuSounds.allowed(MenuSound.NOTIFY, true, true, 1.0F, 1_000 + MenuSounds.NOTIFY_GAP_MILLIS));
	}

	@Test
	void outcomesAreNotThrottledBeyondOneAtATime() {
		assertTrue(MenuSounds.allowed(MenuSound.CONFIRM, true, true, 1.0F, 1_000));
		assertTrue(MenuSounds.allowed(MenuSound.CONFIRM, true, true, 1.0F, 1_000 + MenuSounds.TOGETHER_MILLIS), "the next purchase");
		assertTrue(MenuSounds.allowed(MenuSound.ERROR, true, true, 1.0F, 2_000));
		assertTrue(MenuSounds.allowed(MenuSound.ERROR, true, true, 1.0F, 2_000 + MenuSounds.TOGETHER_MILLIS));
	}

	/** Every line ships the same six files under the same sound events (1.8.9 from its own sounds.json); no click, no tick. */
	@Test
	void everySoundShipsWithItsEvent() throws IOException {
		JsonObject shared = json(getClass().getResourceAsStream("/assets/flintclient/sounds.json"));
		Path legacy = List.of(Path.of("legacy189"), Path.of("../legacy189")).stream()
			.map(p -> p.resolve("src/main/resources/assets/flintclient/sounds.json")).filter(Files::isRegularFile).findFirst().orElse(null);
		JsonObject old = legacy == null ? null : json(Files.newInputStream(legacy));
		for (MenuSound sound : MenuSound.values()) {
			String file = "flintclient:ui/" + sound.event().substring("ui.".length());
			assertEquals(file, shared.getAsJsonObject(sound.event()).getAsJsonArray("sounds").get(0).getAsString(), sound.event());
			try (InputStream ogg = getClass().getResourceAsStream("/assets/flintclient/sounds/ui/" + file.substring(file.indexOf('/') + 1) + ".ogg")) {
				assertNotNull(ogg, file + ".ogg ships");
				byte[] head = ogg.readNBytes(4);
				assertEquals("OggS", new String(head, StandardCharsets.US_ASCII), file + " is Ogg");
			}
			if (old != null) {
				assertEquals(file, old.getAsJsonObject(sound.event()).getAsJsonArray("sounds").get(0).getAsString(), "1.8.9 " + sound.event());
			}
		}
		for (String file : List.of("click", "tick")) {
			assertNull(getClass().getResource("/assets/flintclient/sounds/ui/" + file + ".ogg"), file + ".ogg no longer ships");
		}
		for (String gone : List.of("ui.click", "ui.tick")) {
			assertNull(shared.get(gone), gone + ": no sound on every button or slider step");
			if (old != null) {
				assertNull(old.get(gone), "1.8.9 " + gone);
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
