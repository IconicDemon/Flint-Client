package com.flintclient.client.control.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MenuHintTest {
	@TempDir
	Path data;

	@AfterEach
	void clearProperty() {
		System.clearProperty("flint.onboardingFile");
	}

	/** A launch of the game in {@code <data>/profiles/<profile>}: its settings read, the hint's state read. */
	private Path launch(String profile) {
		Path config = data.resolve("profiles").resolve(profile).resolve("config");
		ControlSettings settings = new ControlSettings(config, JsonStoreTest.CLOCK);
		settings.load();
		MenuHint.init(config, settings);
		return config;
	}

	/** Plays one launch: the first ticks on the title screen, then in a world. */
	private boolean playOnce(String profile) {
		launch(profile);
		boolean shown = MenuHint.poll(false, true);
		for (int tick = 0; tick < 5; tick++) {
			shown |= MenuHint.poll(true, true);
		}
		return shown;
	}

	private JsonObject shared() throws IOException {
		return JsonParser.parseString(Files.readString(data.resolve(MenuHint.SHARED_FILE), StandardCharsets.UTF_8)).getAsJsonObject();
	}

	@Test
	void theRule() {
		assertTrue(MenuHint.due(0, false));
		assertTrue(MenuHint.due(2, false));
		assertFalse(MenuHint.due(3, false), "at most three launches");
		assertFalse(MenuHint.due(0, true), "never once the menu was opened");
	}

	@Test
	void showsOnTheFirstThreeLaunchesOnlyOnceEach() throws IOException {
		assertTrue(playOnce("Survival-26.3"));
		assertEquals(1, MenuHint.shows(), "once in a session, however many ticks");
		assertTrue(playOnce("Survival-26.3"));
		assertTrue(playOnce("Survival-26.3"));
		assertFalse(playOnce("Survival-26.3"), "never a fourth time");
		assertFalse(playOnce("PvP-1.8.9"), "nor in another profile: the count is shared");
		assertEquals(3, shared().get("hintShows").getAsInt());
	}

	@Test
	void openingTheMenuEndsItForEveryProfile() throws IOException {
		assertTrue(playOnce("Survival-26.3"));
		MenuHint.opened();
		assertFalse(MenuHint.due());
		assertFalse(playOnce("Survival-26.3"));
		assertFalse(playOnce("Fresh-1.21.11"), "a new profile knows from the shared file");
		assertTrue(shared().get("menuOpened").getAsBoolean());
		ControlSettings saved = new ControlSettings(data.resolve("profiles").resolve("Survival-26.3").resolve("config"), JsonStoreTest.CLOCK);
		assertTrue(saved.menuOpened(), "and the profile itself remembers");
	}

	@Test
	void openedBeforeEverShownMeansNever() {
		launch("Survival-26.3");
		MenuHint.opened();
		assertFalse(playOnce("Survival-26.3"));
	}

	@Test
	void waitsWhileTheKeyIsUnbound() {
		launch("Survival-26.3");
		assertFalse(MenuHint.poll(true, false), "\"Not bound\" would help no one");
		assertFalse(MenuHint.settled());
		assertTrue(MenuHint.poll(true, true));
		assertTrue(MenuHint.settled());
	}

	@Test
	void aProfileThatShowedItBefore105IsDone() throws IOException {
		Path config = data.resolve("profiles").resolve("Old-26.3").resolve("config");
		Files.createDirectories(config.resolve("flintclient"));
		Files.writeString(config.resolve("flintclient").resolve("control-center.json"), "{\"schema\": 1, \"onboarding\": {\"hintShown\": true}}");
		assertFalse(playOnce("Old-26.3"));
	}

	@Test
	void theSharedFileOnlyForTheAppsProfiles() {
		Path root = data.resolve("Flint Client");
		assertEquals(root.resolve(MenuHint.SHARED_FILE).toAbsolutePath().normalize(),
			MenuHint.sharedFileFor(root.resolve("profiles").resolve("Survival-26.3").resolve("config")));
		assertNull(MenuHint.sharedFileFor(data.resolve("FlintQA").resolve("games").resolve("tour").resolve("config")));
	}

	@Test
	void aNamedFileWins() {
		Path named = data.resolve("elsewhere.json");
		System.setProperty("flint.onboardingFile", named.toString());
		assertEquals(named, MenuHint.sharedFile(data.resolve("x").resolve("config")));
	}

	@Test
	void theSharedFileKeepsTheLargerCountAndUnknownKeys() throws IOException {
		Path file = data.resolve(MenuHint.SHARED_FILE);
		Files.writeString(file, "{\"hintShows\": 2, \"note\": \"kept\"}");
		MenuHint.write(file, 1, false);
		JsonObject root = shared();
		assertEquals(2, root.get("hintShows").getAsInt());
		assertFalse(root.get("menuOpened").getAsBoolean());
		assertEquals("kept", root.get("note").getAsString());
		MenuHint.write(file, 0, true);
		assertTrue(shared().get("menuOpened").getAsBoolean());
		assertFalse(Files.exists(file.resolveSibling(MenuHint.SHARED_FILE + ".tmp")));
	}
}
