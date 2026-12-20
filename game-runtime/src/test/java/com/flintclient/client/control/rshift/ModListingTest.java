package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.FlintFeatures;
import com.flintclient.client.control.feature.FlintPlayers;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * What a player reads and sees on each Right Shift card, on this line: a name and a one-line description written alike
 * (spelled out, no stray spaces or full stops, never naming another mod), no two cards with one name, a picture of a size
 * the card draws crisply, and search finding every card by its name. Fight Review and Fight Progress stay out of the list
 * while {@link FlintFeatures#FIGHT_TOOLS} is off; Lag Source is in it. The Flint marks: one picture each, all one size.
 * Also writes the line's listing to {@code build/reports/mod-listing.tsv} (key, name, description, picture size), the
 * icons inventory the QA tours compare with.
 */
class ModListingTest {
	private final Catalog catalog = Catalog.get();
	/** Verbs a card's description never starts with: the cards say what to do ("Show", "Display"), not what the mod does. */
	private static final Set<String> THIRD_PERSON = Set.of("Shows", "Displays", "Names", "Clumps", "Adds", "Lets", "Makes", "Gives", "Keeps",
		"Changes", "Hides", "Plays", "Tints", "Counts", "Marks");

	@Test
	void namesAndDescriptionsReadAlike() {
		for (Catalog.Mod mod : catalog.mods()) {
			String name = mod.name();
			String description = mod.description();
			assertEquals(name.strip(), name, mod.key() + ": name has stray spaces");
			assertFalse(name.contains("  "), mod.key() + ": name has a double space");
			assertFalse(name.isEmpty(), mod.key() + ": no name");
			assertTrue(Character.isUpperCase(name.codePointAt(0)) || Character.isDigit(name.codePointAt(0)), mod.key() + ": name starts lower case");
			assertFalse(description.isBlank(), mod.key() + ": no description");
			assertEquals(description.strip(), description, mod.key() + ": description has stray spaces");
			assertFalse(description.contains("  "), mod.key() + ": description has a double space");
			assertTrue(Character.isUpperCase(description.codePointAt(0)), mod.key() + ": description starts lower case: " + description);
			assertFalse(description.endsWith("."), mod.key() + ": a card's description is one line with no full stop: " + description);
			assertFalse(description.toLowerCase(Locale.ROOT).contains("wwaypoints"), mod.key() + ": names another mod: " + description);
			// Said as the others say it: "Show the weather", not "Shows the weather".
			String verb = description.split(" ", 2)[0];
			assertFalse(THIRD_PERSON.contains(verb), mod.key() + ": \"" + verb + "\" where the other cards say it plainly: " + description);
		}
	}

	@Test
	void noTwoCardsShareAName() {
		Map<String, String> seen = new HashMap<>();
		for (Catalog.Mod mod : catalog.mods()) {
			String other = seen.put(mod.name().toLowerCase(Locale.ROOT), mod.key());
			assertNull(other, mod.key() + " and " + other + " are both called " + mod.name());
		}
	}

	@Test
	void searchFindsEveryCardByItsName() {
		for (Catalog.Mod mod : catalog.mods()) {
			SearchMatch match = new SearchMatch(mod.name(), mod.description());
			// Found by its whole name, and by its first word as a name match (never only through its description).
			assertTrue(match.rank(SearchMatch.query(mod.name())) <= SearchMatch.IN_NAME, mod.name() + " isn't found by its own name");
			String firstWord = SearchMatch.query(mod.name())[0];
			assertTrue(match.rank(new String[] {firstWord}) <= SearchMatch.IN_NAME, mod.name() + " isn't found by \"" + firstWord + "\"");
		}
	}

	@Test
	void fightToolsStayHiddenAndLagSourceShows() {
		List<String> modules = catalog.mods().stream().filter(m -> m.module() != null).map(m -> m.module().id()).toList();
		if (!FlintFeatures.FIGHT_TOOLS) {
			assertFalse(modules.contains("fight_review"), "Fight Review is listed");
			assertFalse(modules.contains("fight_progress"), "Fight Progress is listed");
		}
		assertTrue(modules.contains("lag_source"), "Lag Source isn't listed");
	}

	@Test
	void everyPictureIsACardSize() throws IOException {
		// Square art at 128 or 256 (drawn down to the card), or a wide label (Nametags' two states) at the same height.
		Set<String> wide = Set.of("nametags_enabled", "nametags_disabled");
		for (Catalog.Mod mod : catalog.mods()) {
			BufferedImage image = picture(mod.key());
			assertNotNull(image, mod.key() + ".png ships");
			assertTrue(image.getHeight() == 128 || image.getHeight() == 256, mod.key() + ".png is " + image.getWidth() + "x" + image.getHeight());
			assertTrue(image.getWidth() == image.getHeight() || wide.contains(mod.key()), mod.key() + ".png isn't square");
		}
	}

	@Test
	void everyFlintMarkHasItsOwnPictureAtOneSize() throws IOException {
		Map<String, FlintPlayers.Tag> byHash = new HashMap<>();
		for (FlintPlayers.Tag tag : FlintPlayers.Tag.values()) {
			String file = "/assets/flintclient/textures/font/tag_" + tag.key() + ".png";
			try (InputStream in = ModListingTest.class.getResourceAsStream(file)) {
				assertNotNull(in, file + " ships");
				byte[] bytes = in.readAllBytes();
				BufferedImage image = ImageIO.read(new java.io.ByteArrayInputStream(bytes));
				assertEquals(10, image.getWidth(), file);
				assertEquals(16, image.getHeight(), file);
				FlintPlayers.Tag other = byHash.put(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)), tag);
				assertNull(other, tag + " and " + other + " show the same mark");
			} catch (java.security.NoSuchAlgorithmException e) {
				throw new AssertionError(e);
			}
			assertEquals(tag, FlintPlayers.named(tag.key()), tag + " by its Store name");
		}
	}

	@Test
	void writesTheLinesListing() throws IOException {
		Path out = Path.of("build", "reports", "mod-listing.tsv");
		Files.createDirectories(out.getParent());
		try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out, StandardCharsets.UTF_8))) {
			w.println("key\tmodule\tname\tdescription\tpicture\tcategories\textra");
			for (Catalog.Mod mod : catalog.mods()) {
				BufferedImage image = picture(mod.key());
				w.println(String.join("\t", mod.key(), mod.module() == null ? "-" : mod.module().id(), mod.name(), mod.description(),
					image == null ? "MISSING" : image.getWidth() + "x" + image.getHeight(), mod.categories().toString(), String.valueOf(mod.extra())));
			}
		}
		assertTrue(Files.size(out) > 0);
	}

	private static BufferedImage picture(String key) throws IOException {
		try (InputStream in = ModListingTest.class.getResourceAsStream("/assets/flintclient/textures/mods/" + key + ".png")) {
			return in == null ? null : ImageIO.read(in);
		}
	}
}
