package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryLocalArtTest {
	@TempDir
	Path game;

	@Test
	void aModsIconIsTheOneItsMetadataNames() {
		assertEquals("assets/sodium/icon.png", LibraryLocalArt.iconPath("{\"id\":\"sodium\",\"icon\":\"assets/sodium/icon.png\"}"));
		assertEquals("big.png", LibraryLocalArt.iconPath("{\"icon\": {\"16\": \"small.png\", \"128\": \"big.png\", \"32\": \"mid.png\"}}"));
		assertNull(LibraryLocalArt.iconPath("{\"id\":\"x\"}"));
		assertNull(LibraryLocalArt.iconPath("{\"icon\":\"../../evil.png\"}"), "never outside the jar");
		assertNull(LibraryLocalArt.iconPath("{\"icon\":\"icon.svg\"}"), "PNG only");
	}

	@Test
	void aPacksPictureIsItsPackPng() throws IOException {
		byte[] png = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
		Path packs = Files.createDirectories(game.resolve("resourcepacks"));
		zip(packs.resolve("Faithful.zip"), "pack.png", png);
		assertArrayEquals(png, LibraryLocalArt.read(game, "resourcepack", "Faithful.zip"));
		Path folder = Files.createDirectories(packs.resolve("Mine"));
		Files.write(folder.resolve("pack.png"), png);
		assertArrayEquals(png, LibraryLocalArt.read(game, "resourcepack", "Mine"));
		assertNull(LibraryLocalArt.read(game, "resourcepack", "Missing.zip"));
		assertNull(LibraryLocalArt.read(game, "resourcepack", "../resourcepacks/Faithful.zip"), "a plain file name only");
	}

	@Test
	void aModsPictureComesFromItsJar() throws IOException {
		byte[] png = {(byte) 0x89, 'P', 'N', 'G', 9};
		Path mods = Files.createDirectories(game.resolve("mods"));
		Path jar = mods.resolve("sodium.jar");
		try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
			put(out, "fabric.mod.json", "{\"icon\":\"assets/sodium/icon.png\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
			put(out, "assets/sodium/icon.png", png);
		}
		assertArrayEquals(png, LibraryLocalArt.read(game, "mod", "sodium.jar"));
		assertNull(LibraryLocalArt.read(game, "shader", "sodium.jar"), "shaders have no picture in their file");
	}

	private static void zip(Path file, String name, byte[] bytes) throws IOException {
		try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file))) {
			put(out, name, bytes);
		}
	}

	private static void put(ZipOutputStream out, String name, byte[] bytes) throws IOException {
		out.putNextEntry(new ZipEntry(name));
		((OutputStream) out).write(bytes);
		out.closeEntry();
	}
}
