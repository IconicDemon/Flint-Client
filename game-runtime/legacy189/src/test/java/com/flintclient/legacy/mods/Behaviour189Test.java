package com.flintclient.legacy.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The 1.8.9 behaviour mods' rules, the same as 26.x's (Item Despawn's flash, Cull Logs and Backups' files, Death Info's text). */
class Behaviour189Test {
	@TempDir
	Path dir;

	@Test
	void itemDespawnFlashesOnlyInItsLastSeconds() {
		// 300 s lifetime, flash from 20 s, every 10 ticks, not dynamic.
		assertFalse(ItemDespawn.hidden(0, 300, 20, 10, false, 5));
		assertFalse(ItemDespawn.hidden(279 * 20, 300, 20, 10, false, 5));
		int start = 281 * 20;
		boolean any = false;
		boolean shown = false;
		for (int age = start; age < start + 40; age++) {
			boolean hidden = ItemDespawn.hidden(age, 300, 20, 10, false, 5);
			any |= hidden;
			shown |= !hidden;
		}
		assertTrue(any && shown, "flashes");
		assertFalse(ItemDespawn.hidden(300 * 20, 300, 20, 10, false, 5), "gone");
		assertEquals(ItemDespawn.hidden(5915, 300, 20, 10, false, 5), 5915 / 10 % 2 == 1);
	}

	@Test
	void cullKeepsTheNewestAndTheLogInUse() throws Exception {
		long day = 24 * 3600_000L;
		long now = System.currentTimeMillis();
		for (int i = 0; i < 6; i++) {
			Path p = dir.resolve("2026-01-0" + (i + 1) + "-1.log.gz");
			Files.write(p, new byte[] {1});
			Files.setLastModifiedTime(p, FileTime.fromMillis(now - (10 - i) * day));
		}
		Path latest = dir.resolve("latest.log");
		Files.write(latest, new byte[] {1});
		Files.setLastModifiedTime(latest, FileTime.fromMillis(now - 30 * day));
		int removed = CullLogs.cull(dir, p -> p.getFileName().toString().endsWith(".log.gz"), 3, 3 * day);
		assertEquals(3, removed);
		assertTrue(Files.exists(latest));
		assertTrue(Files.exists(dir.resolve("2026-01-06-1.log.gz")));
		assertFalse(Files.exists(dir.resolve("2026-01-01-1.log.gz")));
	}

	@Test
	void backupZipHasTheWorldAtItsRootWithoutTheLock() throws Exception {
		Path world = Files.createDirectories(dir.resolve("New World"));
		Files.write(world.resolve("level.dat"), new byte[] {1, 2});
		Files.write(world.resolve("session.lock"), new byte[] {3});
		Files.createDirectories(world.resolve("region"));
		Files.write(world.resolve("region").resolve("r.0.0.mca"), new byte[] {4});
		Path out = dir.resolve("out.zip");
		Backups.zip(world, out, "New World");
		Set<String> names = new HashSet<String>();
		try (ZipInputStream in = new ZipInputStream(Files.newInputStream(out))) {
			for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
				names.add(e.getName());
			}
		}
		assertEquals(Set.of("New World/level.dat", "New World/region/r.0.0.mca"), names);
	}

	@Test
	void betterSoundsPutsOldSoundNamesInNewerCategories() {
		java.util.List<String> c = java.util.Arrays.asList(com.flintclient.client.control.feature.SoundMixer.CATEGORIES);
		assertEquals(c.indexOf("entity"), BetterSounds.category("mob.zombie.say"));
		assertEquals(c.indexOf("block"), BetterSounds.category("dig.stone"));
		assertEquals(c.indexOf("block"), BetterSounds.category("step.grass"));
		assertEquals(c.indexOf("weather"), BetterSounds.category("ambient.weather.rain"));
		assertEquals(c.indexOf("ambient"), BetterSounds.category("ambient.cave.cave"));
		assertEquals(c.indexOf("music"), BetterSounds.category("music.game"));
		assertEquals(c.indexOf("music_disc"), BetterSounds.category("records.cat"));
		assertEquals(c.indexOf("ui"), BetterSounds.category("gui.button.press"));
		assertEquals(c.indexOf("item"), BetterSounds.category("random.pop"));
		assertEquals(c.indexOf("entity"), BetterSounds.category("random.explode"));
		assertEquals(com.flintclient.client.control.feature.SoundMixer.OTHER, BetterSounds.category("something.else"));
	}

	@Test
	void discordReportIsTheOneEveryLineWrites() {
		Discord.Report r = new Discord.Report();
		r.version = "1.8.9";
		r.place = "singleplayer";
		r.world = "New World";
		r.dimension = "Overworld";
		r.biome = "Plains";
		r.riding = "Horse";
		assertEquals("{\"version\":\"1.8.9\",\"state\":\"Singleplayer\",\"world\":\"New World\",\"dimension\":\"Overworld\",\"biome\":\"Plains\",\"riding\":\"Horse\"}",
			r.json());
		Discord.Report m = new Discord.Report();
		m.place = "multiplayer";
		m.address = "power-1.mantranodes.fun:19195";
		m.showServer = true;
		m.status = "In Overworld";
		assertEquals("{\"state\":\"Multiplayer\",\"status\":\"In Overworld\"}", m.json(), "a private server's address never shows");
		m.address = "mc.hypixel.net";
		m.status = null;
		assertEquals("{\"state\":\"Multiplayer\",\"server\":\"Hypixel\"}", m.json());
		m.showServer = false;
		m.hypixel = false;
		assertEquals("{\"state\":\"Multiplayer\"}", m.json());
		m.hypixel = true;
		assertEquals("{\"state\":\"Multiplayer\",\"server\":\"Hypixel\"}", m.json(), "Hypixel gamemodes name Hypixel alone");
		Discord.Report menus = new Discord.Report();
		menus.place = "menus";
		menus.button1Label = "Site";
		menus.button1Url = "https://example.org";
		menus.button2Label = "Bad";
		menus.button2Url = "ftp://x";
		assertEquals("{\"state\":\"In the menus\",\"buttons\":[{\"label\":\"Site\",\"url\":\"https://example.org\"}]}", menus.json());
		assertEquals("Minemen Club", Discord.publicServerName("eu.minemen.club:25565"));
		assertEquals(null, Discord.publicServerName("192.168.1.2"));
		assertEquals("In Nether", Discord.dimensionMessage("{{dimension.name}}", true, -1, "Steve", "u"));
		assertEquals("minecraft:the_end Steve", Discord.dimensionMessage("{{dimension.identifier}} {{player.name}}", false, 1, "Steve", "u"));
	}

	@Test
	void tooltipsArePlacedAs189PlacesThem() {
		// Right of the pointer, 12 up; flipped left when it would leave the window; held above the bottom edge.
		assertEquals(52, ScrollableTooltips.place(40, 100, 480, true));
		assertEquals(400 + 12 - 28 - 100, ScrollableTooltips.place(400, 100, 480, true));
		assertEquals(28, ScrollableTooltips.place(40, 50, 270, false));
		assertEquals(270 - 600 - 6, ScrollableTooltips.place(40, 600, 270, false), "a tall one runs off the top in 1.8.9");
	}

	@Test
	void deathInfoNamesTheDimension() {
		assertEquals("overworld", DeathInfo.dimension(0));
		assertEquals("nether", DeathInfo.dimension(-1));
		assertEquals("end", DeathInfo.dimension(1));
	}
}
